package org.ecosphere.srg;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

record Actor(String id, String name, String role, String logo) {}

record ValueGraph(String title, List<Node> nodes, List<Edge> edges) {
  record Node(String id, String name, String role, boolean segment, List<String> activities) {
    Node {
      activities = List.copyOf(activities);
    }
  }

  record Edge(String fromId, String toId, String label) {}

  ValueGraph {
    nodes = List.copyOf(nodes);
    edges = List.copyOf(edges);
  }

  static ValueGraph fromActors(String title, List<Actor> actors) {
    var nodes =
        actors.stream()
            .map(
                a ->
                    new Node(
                        a.id(),
                        a.name(),
                        a.role(),
                        "Market segment".equalsIgnoreCase(a.role()),
                        List.of()))
            .toList();
    return new ValueGraph(title, nodes, List.of());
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
    String raw) {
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

record Row(String label, List<Cell> cells, String measureKey) {
  Row(String label, List<Cell> cells) {
    this(label, cells, cells.isEmpty() ? "" : cells.getFirst().property());
  }

  Row {
    cells = List.copyOf(cells);
  }
}

/**
 * One table of a section. {@code owner} is the actor the table is about, or empty for a shared
 * table; {@code part} separates several tables of one owner. Both only feed {@link #key}.
 */
record Table(String title, List<String> columns, List<Row> rows, String owner, String part) {
  Table(String title, List<String> columns, List<Row> rows) {
    this(title, columns, rows, "", title);
  }

  Table {
    columns = List.copyOf(columns);
    rows = List.copyOf(rows);
  }

  Table withRows(List<Row> kept) {
    return new Table(title, columns, kept, owner, part);
  }

  /**
   * A stable name for this table in a layout file. It does not depend on the table's position, so
   * a different participant selection can never put another table in its place. It is a digest, so
   * a saved layout does not spell out actor IDs. Someone who has the model can still match it.
   */
  String key(String block) {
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
    ValueGraph graph) {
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
  }
}

interface ModelAdapter {
  String name();

  String profile();

  List<Actor> actors();

  ReportView project(Set<String> selected);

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
