package org.ecosphere.srg;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/** Reads chart figures out of the active tables. It copies values and never derives new ones. */
final class ChartData {
  /** Figures that may share one chart: the same measure, unit and periods. */
  record Group(String measure, String unit, List<String> periods, String label, List<Entry> entries) {}

  /** One participant's figures for a group. */
  record Entry(Table table, Row row) {
    String owner() {
      return ownerOf(table);
    }
  }

  private ChartData() {}

  /** The figure as a reader sees it: a stored fraction of 0.08 is 8%. Null when it is missing. */
  static BigDecimal shown(Cell c) {
    if (c.value() == null) return null;
    return c.fractionalPercent() ? c.value().movePointRight(2) : c.value();
  }

  static double plotted(Cell c) {
    var v = shown(c);
    return v == null ? Double.NaN : v.doubleValue();
  }

  static double[] plotted(List<Cell> cells) {
    return cells.stream().mapToDouble(ChartData::plotted).toArray();
  }

  static String unit(Cell c) {
    return c.unit() == null ? "" : c.unit().strip();
  }

  /** The unit of a row, or null when its figures do not share one. Missing figures have none. */
  static String unit(Row r) {
    String unit = null;
    for (var c : r.cells()) {
      if (c.value() == null) continue;
      if (unit == null) unit = unit(c);
      else if (!unit.equals(unit(c))) return null;
    }
    return unit;
  }

  static String ownerOf(Table t) {
    return t.owner().isEmpty() ? t.title() : t.owner();
  }

  /**
   * Groups rows of several tables by what makes them comparable. A participant counts once per
   * group. A measure that one participant reports twice for the same periods is ambiguous, so its
   * group is left out.
   */
  static List<Group> groups(List<Table> tables) {
    record Key(String measure, String unit, List<String> periods) {}
    var found = new LinkedHashMap<Key, List<Entry>>();
    var labels = new LinkedHashMap<Key, String>();
    var ambiguous = new LinkedHashSet<Key>();
    for (var t : tables)
      for (var r : t.rows()) {
        String unit = unit(r);
        if (r.cells().size() != t.columns().size() || unit == null) continue;
        var key = new Key(r.measureKey(), unit, t.columns());
        var entries = found.computeIfAbsent(key, k -> new ArrayList<>());
        if (entries.stream().anyMatch(e -> e.owner().equals(ownerOf(t)))) ambiguous.add(key);
        labels.putIfAbsent(key, r.label());
        entries.add(new Entry(t, r));
      }
    ambiguous.forEach(found::remove);
    return found.entrySet().stream()
        .map(
            e ->
                new Group(
                    e.getKey().measure(), e.getKey().unit(), e.getKey().periods(),
                    labels.get(e.getKey()), List.copyOf(e.getValue())))
        .toList();
  }

  /** Rows that share the unit most rows have, in table order. */
  static List<Row> largestUnit(List<Row> rows) {
    var byUnit = new LinkedHashMap<String, List<Row>>();
    for (var r : rows) {
      String unit = unit(r);
      if (unit != null) byUnit.computeIfAbsent(unit, k -> new ArrayList<>()).add(r);
    }
    List<Row> best = List.of();
    for (var list : byUnit.values()) if (list.size() > best.size()) best = list;
    return best;
  }

  /** Display names that stay apart when two participants share one. */
  static List<String> names(List<Entry> entries) {
    Map<String, Integer> uses = new LinkedHashMap<>();
    for (var e : entries) uses.merge(e.table().title(), 1, Integer::sum);
    return entries.stream()
        .map(
            e ->
                uses.get(e.table().title()) > 1
                    ? e.table().title() + " [" + e.owner() + "]"
                    : e.table().title())
        .toList();
  }
}
