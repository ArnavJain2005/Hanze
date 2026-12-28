package org.ecosphere.srg;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

record Actor(String id, String name, String role, String logo) {}

/**
 * The value model behind a report view. {@code nodes} and {@code edges} are the plain lists other
 * code reads; {@code versions} holds the drawings. A result over several contract periods has one
 * drawing per different model variant, and the first one is shown unless the reader picks another.
 */
record ValueGraph(String title, List<Node> nodes, List<Edge> edges, List<Version> versions) {
  record Node(String id, String name, String role, boolean segment, List<String> activities) {
    Node {
      activities = List.copyOf(activities);
    }
  }

  record Edge(String fromId, String toId, String label) {}

  /** {@code note} says what the drawing leaves out, or is empty when it shows everything. */
  record Version(String key, String label, E3Diagram diagram, String note) {
    Version(String key, String label, E3Diagram diagram) {
      this(key, label, diagram, "");
    }
  }

  ValueGraph {
    nodes = List.copyOf(nodes);
    edges = List.copyOf(edges);
    versions = List.copyOf(versions);
  }

  static ValueGraph of(String title, E3Diagram d) {
    return of(title, List.of(new Version("model", "", d)));
  }

  static ValueGraph of(String title, List<Version> versions) {
    var d = versions.getFirst().diagram();
    var byId = d.byId();
    var nodes =
        d.participants().stream()
            .map(
                n ->
                    new Node(
                        n.id(),
                        n.name(),
                        n.role(),
                        n.kind().equals(E3Diagram.SEGMENT),
                        d.nodes().stream()
                            .filter(v -> n.id().equals(v.parent()))
                            .map(E3Diagram.Node::name)
                            .toList()))
            .toList();
    var edges = new LinkedHashSet<Edge>();
    for (var e : d.exchanges()) {
      String from = E3Diagram.holder(byId, e.from()), to = E3Diagram.holder(byId, e.to());
      for (var f : e.flows())
        if (!from.equals(to))
          edges.add(new Edge(f.back() ? to : from, f.back() ? from : to, f.label()));
    }
    return new ValueGraph(title, nodes, List.copyOf(edges), versions);
  }

  static ValueGraph fromActors(String title, List<Actor> actors) {
    return of(title, E3Diagram.ofActors(actors).limited());
  }
}

record Cell(
    String element,
    String property,
    String period,
    String formulaId,
    String formula,
    boolean input,
    String unit,
    BigDecimal value,
    String pointer,
    boolean fractionalPercent,
    String raw,
    int decimals) {
  /** Default formatting: up to two decimals. */
  static final int AUTO = -1;

  Cell(
      String element,
      String property,
      String period,
      String formulaId,
      String formula,
      boolean input,
      String unit,
      BigDecimal value,
      String pointer,
      boolean fractionalPercent,
      String raw) {
    this(
        element, property, period, formulaId, formula, input, unit, value, pointer,
        fractionalPercent, raw, AUTO);
  }

  /** A date, a label or the reason a figure is missing. It has no number, so it is never 0. */
  static Cell text(String element, String property, String period, String text, String pointer) {
    return new Cell(
        element, property, period, "", "", false, "", null, pointer, false, text, AUTO);
  }

  Cell(
      String element,
      String property,
      String period,
      String formulaId,
      String formula,
      boolean input,
      String unit,
      BigDecimal value) {
    this(
        element,
        property,
        period,
        formulaId,
        formula,
        input,
        unit,
        value,
        "",
        unit.equals("%"),
        value.toPlainString());
  }

  Cell restricted() {
    return new Cell(element, property, period, formulaId, "", input, unit, value);
  }
}

/**
 * One table row. {@code measureKey} says what the figures are, independent of the label. A line of
 * an account also has a {@code kind}, such as "expense", and an {@code item} name without it.
 */
record Row(String label, List<Cell> cells, String measureKey, String kind, String item) {
  Row(String label, List<Cell> cells, String measureKey) {
    this(label, cells, measureKey, "", label);
  }

  Row(String label, List<Cell> cells) {
    this(label, cells, cells.isEmpty() ? "" : cells.getFirst().property());
  }

  /** A line of an account: one item of one kind. */
  static Row line(String item, String kind, List<Cell> cells) {
    return new Row(
        item + " · " + kind, cells, cells.isEmpty() ? "" : cells.getFirst().property(), kind, item);
  }

  Row {
    cells = List.copyOf(cells);
  }
}

/**
 * One table of a section. {@code owner} is the actor the table is about, or empty for a shared
 * table; {@code part} separates several tables of one owner. Both only feed {@link #key}. {@code
 * total} is the column that holds the supplied total of the columns before it, or -1.
 */
record Table(
    String title, List<String> columns, List<Row> rows, String owner, String part, int total) {
  Table(String title, List<String> columns, List<Row> rows, String owner, String part) {
    this(title, columns, rows, owner, part, -1);
  }

  Table(String title, List<String> columns, List<Row> rows) {
    this(title, columns, rows, "", title);
  }

  Table {
    columns = List.copyOf(columns);
    rows = List.copyOf(rows);
  }

  Table withRows(List<Row> kept) {
    return new Table(title, columns, kept, owner, part, total);
  }

  /**
   * A stable name for this table in a layout file. It does not depend on the table's position, so
   * a different participant selection can never put another table in its place. It is a digest, so
   * a saved layout does not spell out actor IDs. Someone who has the model can still match it.
   */
  String key(String block) {
    return digest(block, owner, part);
  }

  static String digest(String block, String owner, String part) {
    try {
      var digest =
          MessageDigest.getInstance("SHA-256")
              .digest((block + "\0" + owner + "\0" + part).getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(digest, 0, 6);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}

record ReportView(
    String name,
    String currency,
    String period,
    String note,
    List<Actor> actors,
    Map<String, List<Table>> blocks,
    ValueGraph graph,
    List<CashChart> charts) {
  ReportView(
      String name,
      String currency,
      String period,
      String note,
      List<Actor> actors,
      Map<String, List<Table>> blocks,
      ValueGraph graph) {
    this(name, currency, period, note, actors, blocks, graph, List.of());
  }

  ReportView(
      String name,
      String currency,
      String period,
      String note,
      List<Actor> actors,
      Map<String, List<Table>> blocks) {
    this(name, currency, period, note, actors, blocks, ValueGraph.fromActors(name, actors));
  }

  ReportView {
    actors = List.copyOf(actors);
    var copy = new LinkedHashMap<String, List<Table>>();
    blocks.forEach((k, v) -> copy.put(k, List.copyOf(v)));
    blocks = Collections.unmodifiableMap(copy);
    graph = graph == null ? ValueGraph.fromActors(name, actors) : graph;
    charts = List.copyOf(charts);
  }
}

/** The interest rates one participant can be shown at. An empty key means the own rate. */
record RateChoice(String key, String label) {}

record CashView(String actorId, List<RateChoice> rates) {
  CashView {
    rates = List.copyOf(rates);
  }
}

interface ModelAdapter {
  String name();

  String profile();

  List<Actor> actors();

  ReportView project(Set<String> selected);

  /** Plain sentences about what this file does and does not contain. */
  default List<String> notes() {
    return List.of();
  }

  /** Participants with a dated cash history, the suggested one first. */
  default List<CashView> cashViews() {
    return List.of();
  }

  /** The same file seen through one participant and one supplied interest rate. */
  default ModelAdapter choose(String focus, String rate) {
    Problem.require(
        (focus == null || focus.isBlank()) && (rate == null || rate.isBlank()),
        "This file has no participant or interest rate views to choose from.");
    return this;
  }

  default Set<String> selection(List<String> ids) {
    var valid = new LinkedHashSet<String>();
    actors().forEach(a -> valid.add(a.id()));
    if (ids == null) return valid;
    Problem.require(
        !ids.isEmpty() && new HashSet<>(ids).size() == ids.size() && valid.containsAll(ids),
        "Select at least one actor. Each selected ID must exist and occur once.");
    return Set.copyOf(ids);
  }

  default void checkDisclosure(Set<String> selection, String html) {
    for (var a : actors()) {
      if (selection.contains(a.id())) continue;
      // Short, shared labels can be ordinary words. Unique identifying text fails closed.
      for (String s : List.of(a.id(), a.name(), a.role())) {
        if ((s.equals(a.role()) && Set.of("Actor", "Market segment").contains(s))
            || (profile().equals("mapped") && s.matches("[0-9]+"))
            || s.length() < 3
            || actors().stream()
                .anyMatch(
                    b ->
                        selection.contains(b.id())
                            && (b.name().equalsIgnoreCase(s) || b.role().equalsIgnoreCase(s))))
          continue;
        if (html.toLowerCase(Locale.ROOT).contains(Renderer.escape(s).toLowerCase(Locale.ROOT)))
          throw Problem.input(
              "A template or visible model label identifies an excluded actor. Revise"
                  + " the label or selection.");
      }
    }
  }
}
