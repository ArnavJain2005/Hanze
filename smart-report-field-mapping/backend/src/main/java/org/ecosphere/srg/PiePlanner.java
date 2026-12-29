package org.ecosphere.srg;

import static org.ecosphere.srg.ChartData.*;
import static org.ecosphere.srg.ChartPlanner.*;

import java.math.BigDecimal;
import java.util.*;
import org.ecosphere.srg.Visuals.*;

/**
 * Decides which figures form a whole and its parts. Known profiles say so themselves. For other
 * files the relation can only be inferred from the figures, and such a pie is marked as inferred.
 */
final class PiePlanner {
  private PiePlanner() {}

  /** One whole and its parts. {@code whole} is null when the parts are percentages of 100. */
  record Split(
      String key, String label, String title, String caption, List<BarItem> parts, Cell whole, boolean inferred) {}

  /** More slices than this cannot be told apart. Merging small ones would invent a figure. */
  static final int MAX_SLICES = 6;

  private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

  /**
   * A pie chart states that its slices make up a whole, so it exists only when the file itself
   * shows that. Each analyser below pairs parts with a total from the same table, and {@link
   * #addSplit} keeps the pairs that really add up. Each remaining split is one choice for the user.
   */
  static Plan plan(
      String type, String source, List<Split> splits, Data d, List<String> measures) {
    if (splits.isEmpty()) return null;
    var options = splits.stream().map(s -> new Option(s.key(), s.label())).toList();
    // Suggest the split with the most slices; the first one wins a tie.
    var best = splits.getFirst();
    for (var s : splits) if (s.parts().size() > best.parts().size()) best = s;
    var chosen = choose(measures, options, List.of(best.key()), 1, 1);
    var split =
        splits.stream().filter(s -> s.key().equals(chosen.getFirst())).findFirst().orElseThrow();
    String unit = unit(split.parts().getFirst().cell());
    return Plan.of(type, Kind.PIE, source)
        .title(split.title())
        .caption(split.caption() + suffix(unit) + ".")
        .description(
            "Pie chart of how one total in the file is made up. Offered only when the parts add up"
                + " to that total and none is negative.")
        .bars(split.parts(), unit)
        .whole(split.whole())
        .choice(options, chosen, 1, 1)
        .inferred(split.inferred())
        .format(d.format())
        .build();
  }

  /** Adds a split when its parts are comparable, not negative and add up to the whole. */
  private static void addSplit(
      List<Split> out, Data d, String key, String label, String title, String caption,
      List<Row> parts, Cell whole, boolean inferred) {
    if (parts.isEmpty()) return;
    String unit = unit(whole == null ? parts.getFirst().cells().getFirst() : whole);
    var total = whole == null ? HUNDRED : shown(whole);
    if (total == null || total.signum() <= 0) return;
    var sum = BigDecimal.ZERO;
    var slices = new ArrayList<BarItem>();
    for (var r : parts) {
      var c = r.cells().getFirst();
      var v = shown(c);
      if (v == null || v.signum() < 0 || !unit(c).equals(unit)) return;
      sum = sum.add(v);
      if (v.signum() > 0)
        slices.add(
            new BarItem(r.label(), r.label(), v.doubleValue(), ChartFormatting.value(v, d.format()), c));
    }
    // Room for rounding in the file: 0.1% of the total.
    if (sum.subtract(total).abs().compareTo(total.movePointLeft(3)) > 0) return;
    if (slices.size() < 2 || slices.size() > MAX_SLICES) return;
    out.add(new Split(key, label, title, caption, List.copyOf(slices), whole, inferred));
  }

  /** Each year's revenue, expense and investment lines, checked against that year's total. */
  static List<Split> financialSplits(Data d) {
    var out = new ArrayList<Split>();
    var kinds = new LinkedHashMap<String, String>();
    kinds.put("cashFlow.expenses", "expense");
    kinds.put("cashFlow.revenue", "revenue");
    kinds.put("cashFlow.investment", "investment");
    for (var t : active(d, "financials")) {
      String who = t.title().replaceFirst(" · [^·]*$", "");
      for (var kind : kinds.entrySet())
        for (var total : t.rows()) {
          if (!total.measureKey().equals(kind.getKey())) continue;
          for (int i = 0; i < t.columns().size(); i++) {
            var parts = new ArrayList<Row>();
            for (var r : t.rows())
              if (r.kind().equals(kind.getValue()))
                parts.add(new Row(r.item(), List.of(r.cells().get(i))));
            String when = t.columns().get(i);
            addSplit(
                out, d, Table.digest("financials", t.owner(), kind.getKey() + "\0" + when),
                who + " · " + total.label() + " · " + when,
                total.label() + " by item — " + who + ", " + when,
                "Items that make up the " + total.label().toLowerCase(Locale.ROOT) + " of " + who
                    + " in " + when,
                parts, total.cells().get(i), false);
          }
        }
    }
    return out;
  }

  /** Revenue that covers the expenses splits into those expenses and what is left over. */
  static List<Split> periodSplits(Data d) {
    var out = new ArrayList<Split>();
    for (var t : active(d, "period")) {
      var cells = new HashMap<String, Cell>();
      for (var r : t.rows()) if (r.cells().size() == 1) cells.put(r.measureKey(), r.cells().getFirst());
      revenueSplit(
          out, d, Table.digest("period", t.owner(), "revenue"), t.title(), cells, "TOTAL_REVENUE",
          Map.of("TOTAL_EXPENSES", "Expenses", "NET_VALUE", "Net value"));
    }
    return out;
  }

  /**
   * Several contract periods: a row's periods, checked against its Total column. One contract
   * period: each participant's revenue, as in {@link #periodSplits}.
   */
  static List<Split> statementSplits(Data d) {
    var out = new ArrayList<Split>();
    for (var t : active(d, "statement"))
      for (var r : t.rows()) {
        if (r.cells().size() != t.columns().size() || r.cells().size() < 3) continue;
        var first = r.cells().getFirst();
        if (r.cells().stream().allMatch(c -> c.property().equals(first.property()))) {
          int last = t.columns().size() - 1;
          if (t.total() != last) continue;
          var parts = new ArrayList<Row>();
          for (int i = 0; i < last; i++)
            parts.add(new Row(t.columns().get(i), List.of(r.cells().get(i))));
          String what = r.label().replaceFirst(" \\([^()]*\\)$", "");
          addSplit(
              out, d, Table.digest("statement", first.element(), first.property()),
              t.title() + " · " + what,
              what + " by contract period — " + t.title(),
              "How the total is spread over the contract periods, which can differ in length",
              parts, r.cells().get(last), false);
        } else {
          var cells = new HashMap<String, Cell>();
          for (var c : r.cells()) cells.put(c.property(), c);
          revenueSplit(
              out, d, Table.digest("statement", first.element(), "revenue"), r.label(), cells,
              "revenue",
              Map.of(
                  "operatingExpenses", "Operating expenses",
                  "investment", "Investment",
                  "netValue", "Net value"));
        }
      }
    return out;
  }

  private static void revenueSplit(
      List<Split> out, Data d, String key, String who, Map<String, Cell> cells, String revenue,
      Map<String, String> labels) {
    if (!cells.containsKey(revenue) || !cells.keySet().containsAll(labels.keySet())) return;
    var parts =
        labels.entrySet().stream()
            .sorted(Map.Entry.comparingByValue(Comparator.comparing(l -> SPLIT_ORDER.indexOf(l))))
            .map(e -> new Row(e.getValue(), List.of(cells.get(e.getKey()))))
            .toList();
    addSplit(
        out, d, key, who + " · Revenue", "Where the revenue goes — " + who,
        "Revenue of " + who + ", split into costs and the net value that is left", parts,
        cells.get(revenue), false);
  }

  private static final List<String> SPLIT_ORDER =
      List.of("Expenses", "Operating expenses", "Investment", "Net value");

  /**
   * Any other file does not say which figures belong together. A participant's figures in one unit
   * count as parts when one of them is the sum of all the others, or when percentages make 100, in
   * every period. A match in one period only could be a coincidence.
   */
  static List<Split> metricSplits(Data d) {
    var out = new ArrayList<Split>();
    for (var t : active(d, "metrics")) {
      // A missing figure could be one of the parts.
      if (t.rows().stream().flatMap(r -> r.cells().stream()).anyMatch(c -> c.value() == null))
        continue;
      var byUnit = new LinkedHashMap<String, List<Row>>();
      for (var r : t.rows())
        if (r.cells().size() == t.columns().size() && !r.cells().isEmpty())
          byUnit.computeIfAbsent(unit(r.cells().getFirst()), k -> new ArrayList<>()).add(r);
      for (var group : byUnit.entrySet()) {
        var totals = new ArrayList<Row>(group.getValue());
        if (group.getKey().equals("%")) totals.add(null);
        for (var total : totals) {
          var parts = group.getValue().stream().filter(r -> r != total).toList();
          var found = new ArrayList<Split>();
          boolean always = true;
          for (int i = 0; i < t.columns().size() && always; i++) {
            int at = i, before = found.size();
            String when = t.columns().get(i);
            String what =
                total == null
                    ? "Shares of 100%"
                    : total.label().replaceFirst(" \\([^()]*\\)$", "");
            addSplit(
                found, d,
                Table.digest(
                    "metrics", t.owner(),
                    (total == null ? "%" : total.measureKey()) + "\0" + t.part() + "\0" + when),
                t.title() + " · " + what + " · " + when,
                what + " — " + t.title() + ", " + when,
                total == null
                    ? "Percentages that make up 100% together"
                    : "Figures that add up to " + what,
                parts.stream().map(r -> new Row(r.label(), List.of(r.cells().get(at)))).toList(),
                total == null ? null : total.cells().get(i), true);
            always = found.size() > before;
          }
          if (!always) continue;
          out.addAll(found);
          break;
        }
      }
    }
    return out;
  }
}
