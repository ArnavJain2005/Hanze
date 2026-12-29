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
      if (!dimension.isEmpty()) key += " · " + part(dimension);
      if (variableUnit && !unit.isEmpty()) key += " · " + part(unit);
      return key;
    }

    /** Doubles the separator inside a name, so two different series never share one key. */
    private static String part(String text) {
      return text.replace("·", "··");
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

  static final int MAX_MEASURES = 24, MAX_PEOPLE = ReportLimits.PARTICIPANTS, MAX_PERIODS = 24, MAX_OBSERVATIONS = 2500;

  private final Map<String, Person> people = new LinkedHashMap<>();
  private final String title;
  private final List<Measure> measures;
  private final Set<String> ignoredColumns = new LinkedHashSet<>();
  private int count, repeated;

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
    for (var m : array(spec, "measures", MAX_MEASURES)) {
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
    var columns =
        columnsPeriod || columnsOwner
            ? columns(rows, columnsPeriod, new HashSet<>(List.of(owner, name, period, dimension, unitField())))
            : Map.<String, Column>of();
    int rowNumber = 0;
    for (var row : rows) {
      rowNumber++;
      boolean whole = owner.equals("@dataset"), byRow = owner.equals("@row");
      require(
          !whole || name.isEmpty(), "For a whole-dataset report, leave participant name empty.");
      if (columnsOwner) {
        readParticipants(row, columns);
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
          people.size() <= MAX_PEOPLE && person.actor.name().equals(n),
          "Each participant ID needs one consistent name (up to 32 participants).");
      if (columnsPeriod) {
        readPeriods(row, person, columns);
      } else {
        String dim = dimension.isEmpty() ? "" : scalar(required(row, dimension).value());
        for (var m : measures) read(row, person, dim, period, m);
      }
    }
  }

  /** One column of a matrix: the name it stands for and the series its figures belong to. */
  private record Column(String name, String series) {}

  /**
   * Picks the columns that belong to the matrix. When some names look like periods, only those are
   * periods. IDs, counts and fields with a role of their own are never figures. The rest is listed
   * in the notes, so nothing disappears without a word.
   */
  private Map<String, Column> columns(
      List<RecordDiscovery.Item> rows, boolean periods, Set<String> roles) {
    var numeric = new LinkedHashSet<String>();
    for (var row : rows)
      row.local()
          .forEach(
              (key, leaf) -> {
                if (key.startsWith("/") && !roles.contains(key) && decimalNode(leaf.value()))
                  numeric.add(key);
              });
    boolean shaped = periods && numeric.stream().anyMatch(AutoPlanner::periodShaped);
    var kept = new ArrayList<String>();
    for (String key : numeric)
      if (shaped ? AutoPlanner.periodShaped(key) : !AutoPlanner.describesFile(key)) kept.add(key);
      else ignoredColumns.add(AutoPlanner.leaf(key));
    require(!kept.isEmpty(), "The chosen records have no number columns to read.");
    var out = new LinkedHashMap<String, Column>();
    var parents = new HashSet<String>();
    var leaves = new HashMap<String, Integer>();
    for (String key : kept) {
      parents.add(parent(key));
      leaves.merge(AutoPlanner.leaf(key), 1, Integer::sum);
    }
    for (String key : kept) {
      String leaf = AutoPlanner.leaf(key);
      // Periods below different parents, such as budget and actual, are different measures.
      if (periods) out.put(key, new Column(leaf, parents.size() > 1 ? parent(key) : ""));
      else out.put(key, new Column(leaves.get(leaf) > 1 ? path(key) : leaf, ""));
    }
    return out;
  }

  private static String parent(String key) {
    return key.substring(0, key.lastIndexOf('/'));
  }

  private static String path(String key) {
    return String.join(
        " / ",
        Arrays.stream(key.substring(1).split("/"))
            .map(p -> p.replace("~1", "/").replace("~0", "~"))
            .toList());
  }

  /** Column names are the periods: one row is one participant. */
  private void readPeriods(RecordDiscovery.Item row, Person person, Map<String, Column> columns) {
    columns.forEach(
        (key, column) -> {
          var leaf = row.local().get(key);
          if (leaf != null) addColumn(row, person, column.series(), column.name(), leaf);
        });
  }

  /** Column names are the participants: the key of each row is the period. */
  private void readParticipants(RecordDiscovery.Item row, Map<String, Column> columns) {
    String time = scalar(required(row, "@key").value());
    columns.forEach(
        (key, column) -> {
          var leaf = row.local().get(key);
          if (leaf == null) return;
          var person = people.computeIfAbsent(column.name(), k -> new Person(k, k));
          require(people.size() <= MAX_PEOPLE, "Too many participants (up to 32).");
          addColumn(row, person, "", time, leaf);
        });
  }

  private void addColumn(
      RecordDiscovery.Item row,
      Person person,
      String parent,
      String time,
      RecordDiscovery.Leaf leaf) {
    var m = measures.isEmpty() ? null : measures.getFirst();
    String unit = m == null ? "" : unit(row, m);
    var series = new Series("value" + parent, "", unit, m != null && !m.unitField.isEmpty());
    String label =
        parent.isEmpty()
            ? m == null ? "Reported value" : m.label
            : AutoPlanner.label(parent);
    person.labels.putIfAbsent(series, label);
    add(person, series, "value" + parent, time, leaf.value(), leaf.pointer(), m);
  }

  private String unitField() {
    return measures.isEmpty() ? "" : measures.getFirst().unitField();
  }

  private String unit(RecordDiscovery.Item row, Measure m) {
    String unit = m.unitField.isEmpty() ? m.unit : scalar(required(row, m.unitField).value());
    require(
        !m.scale.equals("fraction") || unit.equals("%"), "Fraction formatting needs the % unit.");
    return unit;
  }

  /**
   * Keeps one figure. The same participant, measure, unit and period may come back with the same
   * value, which is counted and read once. Two different values are never resolved by guessing.
   */
  private void add(
      Person person,
      Series series,
      String property,
      String time,
      JsonNode node,
      String pointer,
      Measure m) {
    var values = person.series.computeIfAbsent(series, k -> new LinkedHashMap<>());
    var value = number(node, node.isTextual());
    var old = values.get(time);
    if (old != null) {
      require(
          old.value().compareTo(value) == 0,
          "Duplicate participant, measure and period with different values. Choose a grouping"
              + " field or a more specific participant ID.");
      repeated++;
      return;
    }
    require(
        ++count <= MAX_OBSERVATIONS && values.size() < MAX_PERIODS,
        "Mapped reports support up to 2,500 observations and 24 periods per series.");
    values.put(
        time,
        new Cell(
            person.actor.id(), property, time, "", "", false, series.unit(), value, pointer,
            m != null && m.scale.equals("fraction"), node.asText()));
  }

  @Override
  public List<String> notes() {
    var out = new ArrayList<String>();
    if (!ignoredColumns.isEmpty())
      out.add(
          "Not read as figures, because they look like IDs or other details: "
              + String.join(", ", ignoredColumns)
              + ".");
    if (repeated > 0)
      out.add(
          repeated == 1
              ? "One record repeats a figure with the same value. It is shown once."
              : repeated + " records repeat a figure with the same value. Each is shown once.");
    return out;
  }

  private static boolean decimalNode(JsonNode v) {
    return v.isNumber()
        || v.isTextual() && v.textValue().matches("-?(0|[1-9][0-9]{0,14})(\\.[0-9]{1,12})?");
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
    var key = new Series(m.key, dim, unit(row, m), !m.unitField.isEmpty());
    person.labels.put(key, dim.isEmpty() ? m.label : dim + " · " + m.label);
    for (int i = 0; i < len; i++) {
      String time = when == null ? "Reported value" : scalar(when.isArray() ? when.get(i) : when);
      add(
          person,
          key,
          m.key + (dim.isEmpty() ? "" : " · " + dim),
          time,
          v.isArray() ? v.get(i) : v,
          src.pointer() + (v.isArray() ? "/" + i : ""),
          m);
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
