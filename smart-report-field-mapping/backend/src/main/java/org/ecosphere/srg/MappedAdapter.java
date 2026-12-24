package org.ecosphere.srg;

import static org.ecosphere.srg.Inputs.*;
import static org.ecosphere.srg.Problem.require;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;

/** Turns confirmed semantic roles into actor-owned, source-addressable observations. */
final class MappedAdapter implements ModelAdapter {
  private record Measure(String key, String label, String unit, String unitField, String scale) {}

  private record Series(String field, String dimension, String unit, boolean variableUnit) {
    /** Readable and stable: the value field, the measure name and the unit when several occur. */
    String measureKey() {
      String key = field;
      if (!dimension.isEmpty()) key += " · " + dimension;
      if (variableUnit && !unit.isEmpty()) key += " · " + unit;
      return key;
    }
  }

  private static final class Person {
    final Actor actor;
    final Map<Series, LinkedHashMap<String, Cell>> series = new LinkedHashMap<>();
    final Map<Series, String> labels = new HashMap<>();

    Person(String id, String name) {
      actor = new Actor(id, name, "Participant", "");
    }
  }

  private final Map<String, Person> people = new LinkedHashMap<>();
  private final String title;
  private final List<Measure> measures;
  private int count;

  MappedAdapter(JsonNode root, JsonNode spec) {
    require(
        "srg-map/1".equals(spec.path("schema").textValue()), "Choose a saved srg-map/1 mapping.");
    title = str(spec, "title");
    String path = str(spec, "collection"),
        owner = str(spec, "owner"),
        name = optional(spec, "name"),
        period = optional(spec, "period"),
        dimension = optional(spec, "dimension");
    var rows = new RecordDiscovery(root).groups.get(path);
    require(rows != null, "The mapped collection is missing. Review the field mapping.");
    // A plan made by the app may leave a unit blank on purpose; a saved mapping may not.
    boolean auto = spec.path("auto").asBoolean(false);
    boolean columnsPeriod = period.equals("@columns"), columnsOwner = owner.equals("@columns");
    require(
        !(columnsPeriod && columnsOwner),
        "Choose either column names as periods or column names as participants, not both.");
    var parsed = new ArrayList<Measure>();
    Set<String> keys = new HashSet<>();
    for (var m : array(spec, "measures", 24)) {
      String key = str(m, "field"),
          label = str(m, "label"),
          unit = optional(m, "unit"),
          unitField = optional(m, "unitField"),
          scale = str(m, "scale");
      require(
          key.startsWith("/")
              && keys.add(key)
              && !List.of(owner, name, period, dimension).contains(key),
          "Each measure needs its own value field.");
      require(
          auto || !unitField.isEmpty() || !unit.isEmpty(),
          "Choose a unit field or enter a unit, such as EUR or items.");
      require(Set.of("asStored", "fraction").contains(scale), "Choose the percentage convention.");
      parsed.add(new Measure(key, label, unit, unitField, scale));
    }
    require(
        !parsed.isEmpty() || columnsPeriod || columnsOwner, "Choose at least one measure.");
    measures = List.copyOf(parsed);
    int rowNumber = 0;
    for (var row : rows) {
      rowNumber++;
      boolean whole = owner.equals("@dataset"), byRow = owner.equals("@row");
      require(
          !whole || name.isEmpty(), "For a whole-dataset report, leave participant name empty.");
      if (columnsOwner) {
        readColumns(row);
        continue;
      }
      String id =
              whole
                  ? "dataset"
                  : byRow ? "row-" + rowNumber : scalar(required(row, owner).value()),
          n =
              whole
                  ? "Whole dataset"
                  : byRow
                      ? "Row " + rowNumber
                      : name.isEmpty() ? id : scalar(required(row, name).value());
      var person = people.computeIfAbsent(id, k -> new Person(id, n));
      require(
          people.size() <= 32 && person.actor.name().equals(n),
          "Each participant ID needs one consistent name (up to 32 participants).");
      if (columnsPeriod) {
        readAcross(row, person);
      } else {
        String dim = dimension.isEmpty() ? "" : scalar(required(row, dimension).value());
        for (var m : measures) read(row, person, dim, period, m);
      }
    }
  }

  /** Column names are the periods: one row is one participant. */
  private void readAcross(RecordDiscovery.Item row, Person person) {
    addColumns(row, person, "Reported value");
  }

  /** Column names are the participants: the key of each row is the period. */
  private void readColumns(RecordDiscovery.Item row) {
    String time = scalar(required(row, "@key").value());
    for (var entry : row.local().entrySet()) {
      if (!entry.getKey().startsWith("/")) continue;
      var leaf = entry.getValue();
      if (!decimalNode(leaf.value())) continue;
      String name = leafName(entry.getKey());
      var person = people.computeIfAbsent(name, k -> new Person(k, k));
      require(people.size() <= 32, "Too many participants (up to 32).");
      person.labels.putIfAbsent(columnSeries(), "Reported value");
      addCell(person, time, leaf);
    }
  }

  private void addColumns(RecordDiscovery.Item row, Person person, String label) {
    var key = columnSeries();
    person.labels.put(key, label);
    for (var entry : row.local().entrySet()) {
      if (!entry.getKey().startsWith("/")) continue;
      var leaf = entry.getValue();
      if (!decimalNode(leaf.value())) continue;
      addCell(person, leafName(entry.getKey()), leaf);
    }
  }

  private void addCell(Person person, String time, RecordDiscovery.Leaf leaf) {
    var key = columnSeries();
    var values = person.series.computeIfAbsent(key, k -> new LinkedHashMap<>());
    require(
        !columnFraction() || key.unit().equals("%"), "Fraction formatting needs the % unit.");
    require(
        ++count <= 2500 && values.size() < 24,
        "Mapped reports support up to 2,500 observations and 24 periods per series.");
    var node = leaf.value();
    var value = number(node, node.isTextual());
    var cell =
        new Cell(
            person.actor.id(),
            "value",
            time,
            "",
            "",
            false,
            key.unit(),
            value,
            leaf.pointer(),
            columnFraction(),
            node.asText());
    var old = values.putIfAbsent(time, cell);
    require(
        old == null || old.value().compareTo(value) == 0,
        "Duplicate participant, measure and period with different values.");
  }

  private Series columnSeries() {
    return new Series("value", "", columnUnit(), false);
  }

  private String columnUnit() {
    return measures.isEmpty() ? "" : measures.getFirst().unit();
  }

  private boolean columnFraction() {
    return !measures.isEmpty() && measures.getFirst().scale().equals("fraction");
  }

  private static boolean decimalNode(JsonNode v) {
    return v.isNumber()
        || v.isTextual() && v.textValue().matches("-?(0|[1-9][0-9]{0,14})(\\.[0-9]{1,12})?");
  }

  private static String leafName(String field) {
    int slash = field.lastIndexOf('/');
    return (slash < 0 ? field : field.substring(slash + 1)).replace("~1", "/").replace("~0", "~");
  }

  private static String optional(JsonNode n, String key) {
    return n.path(key).asText("").isEmpty() ? "" : str(n, key);
  }

  private static RecordDiscovery.Leaf required(RecordDiscovery.Item row, String path) {
    var leaf = row.lookup(path);
    require(
        leaf != null,
        "A mapped field is missing at record " + row.pointer() + ". Review the mapping.");
    return leaf;
  }

  private static String scalar(JsonNode n) {
    require(
        (n.isTextual() || n.isIntegralNumber())
            && !n.asText().isBlank()
            && n.asText().length() <= 120
            && n.asText()
                .codePoints()
                .allMatch(
                    c -> c >= 32 && c != 0xfffe && c != 0xffff && !(c >= 0xd800 && c <= 0xdfff)),
        "Participant, label, unit and period fields require short text or integer values.");
    return n.asText();
  }

  private void read(RecordDiscovery.Item row, Person person, String dim, String period, Measure m) {
    var src = required(row, m.key);
    var v = src.value();
    var when = period.isEmpty() ? null : required(row, period).value();
    int len = v.isArray() ? v.size() : 1;
    require(
        when == null
            ? !v.isArray()
            : v.isArray() == when.isArray() && (!when.isArray() || when.size() == len),
        "Pair a series with equally long period labels, or pair a scalar with one period.");
    String unit = m.unitField.isEmpty() ? m.unit : scalar(required(row, m.unitField).value());
    require(
        !m.scale.equals("fraction") || unit.equals("%"), "Fraction formatting needs the % unit.");
    var key = new Series(m.key, dim, unit, !m.unitField.isEmpty());
    var values = person.series.computeIfAbsent(key, k -> new LinkedHashMap<>());
    String label = dim.isEmpty() ? m.label : dim + " · " + m.label;
    person.labels.put(key, label);
    for (int i = 0; i < len; i++) {
      var n = v.isArray() ? v.get(i) : v;
      String time = when == null ? "Reported value" : scalar(when.isArray() ? when.get(i) : when);
      require(
          ++count <= 2500 && values.size() < 24,
          "Mapped reports support up to 2,500 observations and 24 periods per series.");
      var value = number(n, n.isTextual());
      String pointer = src.pointer() + (v.isArray() ? "/" + i : "");
      var cell =
          new Cell(
              person.actor.id(),
              m.key + (dim.isEmpty() ? "" : " · " + dim),
              time,
              "",
              "",
              false,
              unit,
              value,
              pointer,
              m.scale.equals("fraction"),
              n.asText());
      var old = values.putIfAbsent(time, cell);
      require(
          old == null || old.value().compareTo(value) == 0,
          "Duplicate participant, measure and period with different values. Choose a grouping"
              + " field or a more specific participant ID.");
    }
  }

  private static String labelled(String label, String unit) {
    if (unit.isBlank()) return label;
    if (label.toUpperCase(java.util.Locale.ROOT).endsWith(unit.toUpperCase(java.util.Locale.ROOT)))
      return label;
    return label + " (" + unit + ")";
  }

  public String profile() {
    return "mapped";
  }

  public String name() {
    return title;
  }

  public List<Actor> actors() {
    return people.values().stream().map(p -> p.actor).toList();
  }

  public ReportView project(Set<String> selected) {
    var tables = new ArrayList<Table>();
    for (var p : people.values())
      if (selected.contains(p.actor.id())) {
        var groups = new LinkedHashMap<List<String>, List<Row>>();
        p.series.forEach(
            (k, values) ->
                groups
                    .computeIfAbsent(List.copyOf(values.keySet()), a -> new ArrayList<>())
                    .add(
                        new Row(
                            labelled(p.labels.get(k), k.unit),
                            List.copyOf(values.values()),
                            k.measureKey())));
        groups.forEach(
            (periods, rows) ->
                tables.add(
                    new Table(
                        p.actor.name(), periods, rows, p.actor.id(), String.join("\n", periods))));
      }
    return new ReportView(
        selected.size() == people.size() ? title : "Selected participant report",
        "See metric units",
        "By period",
        "Results from your file",
        actors().stream().filter(a -> selected.contains(a.id())).toList(),
        Map.of("metrics", tables));
  }
}
