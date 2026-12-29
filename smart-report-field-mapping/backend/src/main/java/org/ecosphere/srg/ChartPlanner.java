package org.ecosphere.srg;

import static org.ecosphere.srg.ChartData.*;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;
import org.ecosphere.srg.Visuals.*;

/**
 * Decides which line and bar charts the active tables support and which figures each one plots.
 *
 * <p>Participants are never dropped silently. A chart holds every participant it can compare, and
 * its note names the others with the reason. Limits on the number of measures are separate, and
 * the catalog states them.
 */
final class ChartPlanner {
  /** More lines than this for one participant's own figures are an explicit choice. */
  static final int MAX_OWN_LINES = 6;

  static final int MAX_BREAKDOWN = 10;
  static final int MAX_PERIOD_MEASURES = 4;

  /** The derived results every graph export names the same way, in reading order. */
  private static final List<String> MAIN_RESULTS =
      List.of("TOTAL_REVENUE", "TOTAL_EXPENSES", "NET_VALUE");

  /** Dated results bring their own chart data. Each of these charts belongs to one section. */
  static final Map<String, String> CASH =
      Map.of(
          "statement-bars", "statement",
          "timeline-lanes", "timeline",
          "balances-line", "balances",
          "rates-curve", "rates",
          "comparison-bars", "comparison");

  private ChartPlanner() {}

  static List<Table> active(Data d, String block) {
    if (!d.blockOrder().contains(block)) return List.of();
    return d.active().getOrDefault(block, List.of());
  }

  static String suffix(String unit) {
    return unit == null || unit.isBlank() ? "" : " (" + unit + ")";
  }

  private static String people(int count) {
    return count == 1 ? "1 participant" : count + " participants";
  }

  static void noMeasures(List<String> measures) {
    Problem.require(measures == null, "This visualization has no measure setting.");
  }

  /** Validates a requested measure list against the options, or returns the defaults. */
  static List<String> choose(
      List<String> requested, List<Option> options, List<String> defaults, int min, int max) {
    if (requested == null) return defaults.size() > max ? defaults.subList(0, max) : defaults;
    Problem.require(
        !options.isEmpty() && requested.size() >= min && requested.size() <= max,
        min == max
            ? "Choose " + min + (min == 1 ? " measure" : " measures") + " for this visualization."
            : "Choose between " + min + " and " + max + " measures for this visualization.");
    var wanted = new LinkedHashSet<String>();
    for (String r : requested)
      wanted.add(
          options.stream()
              .filter(o -> o.key().equals(r) || !o.alias().isEmpty() && o.alias().equals(r))
              .map(Option::key)
              .findFirst()
              .orElseThrow(
                  () ->
                      Problem.input(
                          "A chosen measure is not available for this visualization with the current"
                              + " sections, figures and participants.")));
    Problem.require(wanted.size() == requested.size(), "Choose each measure once.");
    // Keep the option order so output does not depend on click order.
    return options.stream().map(Option::key).filter(wanted::contains).toList();
  }

  /** Names participants of the section that this chart cannot compare. */
  private static String leftOut(List<Table> tables, Collection<String> shownOwners, String why) {
    var names = new LinkedHashMap<String, String>();
    for (var t : tables) if (!shownOwners.contains(ownerOf(t))) names.put(ownerOf(t), t.title());
    return names.isEmpty()
        ? ""
        : "Not in this chart: " + String.join(", ", names.values()) + " (" + why + ").";
  }

  private static String join(String... notes) {
    return Arrays.stream(notes).filter(n -> !n.isEmpty()).collect(Collectors.joining(" "));
  }

  private static final String GAPS = "A gap or \"n/a\" marks a figure the file does not hold.";

  private static String gaps(Collection<SeriesData> series) {
    boolean any =
        series.stream().flatMap(s -> s.cells().stream()).anyMatch(c -> c.value() == null);
    return any ? GAPS : "";
  }

  private static SeriesData series(String name, Row r, String unit) {
    return new SeriesData(name, plotted(r.cells()), unit, r.cells());
  }

  private static BarItem bar(String key, String name, Cell c, Data d) {
    return new BarItem(
        key, name, plotted(c), ChartFormatting.value(shown(c), d.format()), c);
  }

  // ---------------------------------------------------------------------------
  // Series sections of the VPP profile
  // ---------------------------------------------------------------------------

  /** One line per row. The rows are participants, so none may be dropped without a word. */
  static Plan rows(Data d, String block, String type, List<String> measures) {
    noMeasures(measures);
    var tables = active(d, block);
    if (tables.isEmpty()) return null;
    var t = tables.getFirst();
    if (t.columns().size() < 2) return null;
    var rows = largestUnit(t.rows());
    if (rows.isEmpty()) return null;
    String unit = unit(rows.getFirst());
    var series = rows.stream().map(r -> series(r.label(), r, unit)).toList();
    var others = t.rows().stream().filter(r -> !rows.contains(r)).map(Row::label).toList();
    boolean trend = block.equals("trend");
    return Plan.of(type, Kind.LINE, block)
        .title(trend ? "Cumulative value trajectory" : "Annual net cash flow over time")
        .caption(
            (series.size() == 1
                    ? "Multi-period trajectory for " + series.getFirst().name()
                    : "Multi-period comparison across " + people(series.size()))
                + suffix(unit)
                + ".")
        .description(
            trend
                ? "Line chart of each participant's cumulative value per year."
                : "Line chart of each participant's net cash flow per year.")
        .lines(t.columns(), series, unit)
        .participants(1)
        .note(
            join(
                others.isEmpty()
                    ? ""
                    : "Not in this chart: " + String.join(", ", others) + " (another unit).",
                gaps(series)))
        .format(d.format())
        .build();
  }

  static Plan npvBars(Data d, List<String> measures) {
    noMeasures(measures);
    var tables = active(d, "npv");
    if (tables.isEmpty()) return null;
    var t = tables.getFirst();
    var usable = largestUnit(t.rows()).stream().filter(r -> r.cells().getFirst().value() != null).toList();
    if (usable.size() < 2) return null;
    String unit = unit(usable.getFirst());
    var others = t.rows().stream().filter(r -> !usable.contains(r)).map(Row::label).toList();
    return Plan.of("npv-bars", Kind.BARS, "npv")
        .title("Full-period value by participant")
        .caption("Net value comparison across selected participants" + suffix(unit) + ".")
        .description("Diverging bar chart of each participant's full-period value.")
        .bars(usable.stream().map(r -> bar(r.label(), r.label(), r.cells().getFirst(), d)).toList(), unit)
        .participants(2)
        .note(
            others.isEmpty()
                ? ""
                : "Not in this chart: "
                    + String.join(", ", others)
                    + " (no figure in the same unit).")
        .format(d.format())
        .build();
  }

  // ---------------------------------------------------------------------------
  // Metrics of mapped and labelled files
  // ---------------------------------------------------------------------------

  /**
   * Options for groups that several participants share. The plain measure key names a group while
   * it is the only one for that measure. When the file has the measure for other periods or units
   * too, each group has a key and a label of its own, so none can stand in for another.
   */
  private static Map<String, Group> shared(List<Group> groups, List<Option> options) {
    var usable = groups.stream().filter(g -> g.entries().size() >= 2).toList();
    var out = new LinkedHashMap<String, Group>();
    for (var g : usable) {
      boolean only = groups.stream().filter(o -> o.measure().equals(g.measure()) && o.entries().size() >= 2).count() == 1;
      String span = span(g.periods());
      String key =
          only
              ? g.measure()
              : Table.digest("group", g.measure(), g.unit() + "\0" + String.join("\n", g.periods()));
      out.put(key, g);
      options.add(new Option(key, only ? g.label() : g.label() + " · " + span + suffixOnce(g)));
    }
    return out;
  }

  private static String suffixOnce(Group g) {
    return g.unit().isBlank() || g.label().contains(g.unit()) ? "" : suffix(g.unit());
  }

  private static String span(List<String> periods) {
    return periods.size() == 1 ? periods.getFirst() : periods.getFirst() + "–" + periods.getLast();
  }

  private static String largest(Map<String, Group> groups) {
    String best = null;
    for (var e : groups.entrySet())
      if (best == null || e.getValue().entries().size() > groups.get(best).entries().size())
        best = e.getKey();
    return best;
  }

  private static final String NOT_COMPARABLE = "no figure for the same measure, unit and periods";

  static Plan metricsLine(Data d, List<String> measures) {
    var all = active(d, "metrics");
    var multi = all.stream().filter(t -> t.columns().size() >= 2 && !t.rows().isEmpty()).toList();
    if (multi.isEmpty()) return null;
    var options = new ArrayList<Option>();
    var groups = shared(groups(multi), options);
    if (groups.isEmpty()) return ownLines(d, all, multi, measures);
    var chosen = choose(measures, options, List.of(largest(groups)), 1, 1);
    var g = groups.get(chosen.getFirst());
    var names = names(g.entries());
    var series = new ArrayList<SeriesData>();
    for (int i = 0; i < names.size(); i++)
      series.add(series(names.get(i), g.entries().get(i).row(), g.unit()));
    return Plan.of("metrics-line", Kind.LINE, "metrics")
        .title(g.label() + " over time")
        .caption(
            "Comparing " + people(series.size()) + " across " + g.periods().size() + " periods"
                + suffix(g.unit()) + ".")
        .description(
            "Line chart comparing one measure across participants over the periods in the file.")
        .lines(g.periods(), series, g.unit())
        .choice(options, chosen, 1, 1)
        .participants(2)
        .note(
            join(
                leftOut(all, g.entries().stream().map(Entry::owner).toList(), NOT_COMPARABLE),
                gaps(series)))
        .format(d.format())
        .build();
  }

  /** One participant's figures in one unit, as lines over the same periods. */
  private static Plan ownLines(Data d, List<Table> all, List<Table> multi, List<String> measures) {
    var t = multi.getFirst();
    var rows = distinct(largestUnit(t.rows()));
    if (rows.isEmpty()) return null;
    String unit = unit(rows.getFirst());
    var options = rows.stream().map(r -> new Option(r.measureKey(), r.label())).toList();
    var chosen =
        choose(measures, options, options.stream().map(Option::key).toList(), 1, MAX_OWN_LINES);
    var series =
        rows.stream()
            .filter(r -> chosen.contains(r.measureKey()))
            .map(r -> series(r.label(), r, unit))
            .toList();
    boolean several = multi.stream().map(ChartData::ownerOf).distinct().count() > 1;
    return Plan.of("metrics-line", Kind.LINE, "metrics")
        .title(t.title() + " trend")
        .caption("Multi-period series across " + t.columns().size() + " periods" + suffix(unit) + ".")
        .description(
            "Line chart of one participant's same-unit figures over the periods in the file.")
        .lines(t.columns(), series, unit)
        .choice(options, chosen, 1, MAX_OWN_LINES)
        .participants(several ? 1 : 0)
        .note(
            join(
                series.size() < options.size()
                    ? "Shows " + series.size() + " of " + options.size() + " figures in this unit."
                    : "",
                leftOut(all, List.of(ownerOf(t)), "no measure with the same periods"),
                gaps(series)))
        .format(d.format())
        .build();
  }

  static Plan metricsBars(Data d, List<String> measures) {
    var all = active(d, "metrics");
    var single = all.stream().filter(t -> t.columns().size() == 1 && !t.rows().isEmpty()).toList();
    if (single.size() < 2) return null;
    var options = new ArrayList<Option>();
    var groups =
        shared(
            groups(single).stream()
                .map(
                    g ->
                        new Group(
                            g.measure(), g.unit(), g.periods(), g.label(),
                            g.entries().stream()
                                .filter(e -> e.row().cells().getFirst().value() != null)
                                .toList()))
                .toList(),
            options);
    if (groups.isEmpty()) return null;
    var chosen = choose(measures, options, List.of(largest(groups)), 1, 1);
    var g = groups.get(chosen.getFirst());
    var names = names(g.entries());
    var items = new ArrayList<BarItem>();
    for (int i = 0; i < names.size(); i++) {
      var e = g.entries().get(i);
      items.add(bar(e.owner(), names.get(i), e.row().cells().getFirst(), d));
    }
    return Plan.of("metrics-bars", Kind.BARS, "metrics")
        .title(g.label() + " by participant")
        .caption(
            "Comparison across " + people(items.size()) + suffix(g.unit()) + ". Period: "
                + g.periods().getFirst() + ".")
        .description("Bar chart comparing one measure across participants.")
        .bars(items, g.unit())
        .choice(options, chosen, 1, 1)
        .participants(2)
        .note(leftOut(all, g.entries().stream().map(Entry::owner).toList(), NOT_COMPARABLE))
        .format(d.format())
        .build();
  }

  static Plan metricsBreakdown(Data d, List<String> measures) {
    var single =
        active(d, "metrics").stream()
            .filter(t -> t.columns().size() == 1 && !t.rows().isEmpty())
            .toList();
    if (single.size() != 1) return null;
    var t = single.getFirst();
    return breakdown(
        d, t, measures, "metrics-breakdown", "metrics", "Key figures — " + t.title(),
        "Comparable figures for " + t.title(), "Bar chart of one participant's same-unit figures.");
  }

  // ---------------------------------------------------------------------------
  // Contract-period results
  // ---------------------------------------------------------------------------

  /** Layouts saved by earlier versions name a result by its label. */
  private static Option result(Row r) {
    return new Option(
        r.measureKey(), r.label(), r.label().equals(r.measureKey()) ? "" : r.label());
  }

  private static List<Row> distinct(List<Row> rows) {
    var seen = new HashSet<String>();
    return rows.stream().filter(r -> seen.add(r.measureKey())).toList();
  }

  static Plan periodBars(Data d, List<String> measures) {
    var tables = active(d, "period");
    if (tables.size() < 2) return null;
    // Only results that every participant has, in one unit and for one period, can be compared.
    var common =
        groups(tables).stream()
            .filter(g -> g.periods().size() == 1 && g.entries().size() == tables.size())
            .filter(
                g ->
                    g.entries().stream()
                            .map(e -> e.row().cells().getFirst().period())
                            .distinct()
                            .count()
                        == 1)
            .toList();
    if (common.isEmpty()) return null;
    var byKey = new LinkedHashMap<String, Group>();
    common.forEach(g -> byKey.putIfAbsent(g.measure(), g));
    var options = byKey.values().stream().map(g -> result(g.entries().getFirst().row())).toList();
    var defaults = new ArrayList<>(MAIN_RESULTS.stream().filter(byKey::containsKey).toList());
    if (defaults.isEmpty()) byKey.keySet().stream().limit(3).forEach(defaults::add);
    String first = byKey.get(defaults.getFirst()).unit();
    defaults.removeIf(k -> !byKey.get(k).unit().equals(first));
    var chosen = choose(measures, options, defaults, 1, MAX_PERIOD_MEASURES);
    String unit = byKey.get(chosen.getFirst()).unit();
    Problem.require(
        chosen.stream().allMatch(k -> byKey.get(k).unit().equals(unit)),
        "Choose measures that share one unit for this chart.");
    var series = new ArrayList<SeriesData>();
    for (String key : chosen) {
      var g = byKey.get(key);
      var cells = g.entries().stream().map(e -> e.row().cells().getFirst()).toList();
      series.add(new SeriesData(g.label(), plotted(cells), unit, cells));
    }
    var names = names(byKey.get(chosen.getFirst()).entries());
    return Plan.of("period-bars", Kind.GROUPED, "period")
        .title("Financial results by participant")
        .caption(
            "Grouped comparison of "
                + String.join(", ", series.stream().map(SeriesData::name).toList())
                + " across " + people(names.size()) + suffix(unit) + ".")
        .description("Grouped bar chart comparing contract-period results across participants.")
        .lines(names, series, unit)
        .choice(options, chosen, 1, MAX_PERIOD_MEASURES)
        .participants(2)
        .note(gaps(series))
        .format(d.format())
        .build();
  }

  static Plan periodBreakdown(Data d, List<String> measures) {
    var tables = active(d, "period");
    if (tables.size() != 1) return null;
    var t = tables.getFirst();
    return breakdown(
        d, t, measures, "period-breakdown", "period", "Financial breakdown — " + t.title(),
        "Contract-period results for " + t.title(),
        "Bar chart of one participant's contract-period results in one unit.");
  }

  private static Plan breakdown(
      Data d, Table t, List<String> measures, String type, String source, String title,
      String captionStem, String description) {
    var rows =
        distinct(
            largestUnit(
                t.rows().stream()
                    .filter(r -> r.cells().size() == 1 && r.cells().getFirst().value() != null)
                    .toList()));
    if (rows.size() < 2) return null;
    var options = rows.stream().map(ChartPlanner::result).toList();
    var chosen =
        choose(measures, options, options.stream().map(Option::key).toList(), 2, MAX_BREAKDOWN);
    var picked = rows.stream().filter(r -> chosen.contains(r.measureKey())).toList();
    String unit = unit(picked.getFirst());
    return Plan.of(type, Kind.BARS, source)
        .title(title)
        .caption(captionStem + suffix(unit) + ".")
        .description(description)
        .bars(
            picked.stream().map(r -> bar(r.measureKey(), r.label(), r.cells().getFirst(), d)).toList(),
            unit)
        .choice(options, chosen, 2, MAX_BREAKDOWN)
        .note(
            picked.size() < rows.size()
                ? "Shows " + picked.size() + " of " + rows.size() + " figures in this unit."
                : "")
        .format(d.format())
        .build();
  }

  // ---------------------------------------------------------------------------
  // Dated results and the value model
  // ---------------------------------------------------------------------------

  /** A chart supplied with dated results. It needs every table figure it plots to be shown. */
  static Plan cash(Data d, String type, List<String> measures) {
    noMeasures(measures);
    String block = CASH.get(type);
    var shown = new HashSet<Cell>();
    for (var t : active(d, block)) for (var r : t.rows()) shown.addAll(r.cells());
    for (var chart : d.view().charts()) {
      if (!chart.block().equals(block) || !shown.containsAll(chart.tableCells())) continue;
      var kind =
          switch (chart) {
            case CashChart.Balance c -> Kind.LINE;
            case CashChart.Profile c -> Kind.LINE;
            case CashChart.Groups c -> Kind.GROUPED;
            case CashChart.Bars c -> Kind.BARS;
            case CashChart.Timeline c -> Kind.TIMELINE;
          };
      String description =
          switch (chart) {
            case CashChart.Balance c ->
                "Line chart of the running balance on every payment date, with the payback dates.";
            case CashChart.Profile c ->
                "Curve of the net present value at each interest rate, with the break-even rate.";
            case CashChart.Groups c ->
                type.equals("statement-bars")
                    ? "Grouped bars of revenue, expenses and net cash in each contract period."
                    : "Grouped bars of the net present value of each evaluation in the ZIP.";
            case CashChart.Bars c ->
                type.equals("statement-bars")
                    ? "Bar chart of each participant's net value."
                    : "Bar chart of the net value of each variant in the ZIP.";
            case CashChart.Timeline c -> "Shows which model variant applies in each period.";
          };
      return Plan.of(type, kind, block)
          .title(chart.title())
          .caption(chart.caption())
          .description(description)
          .cash(chart)
          .format(d.format())
          .build();
    }
    return null;
  }

  static Plan diagram(Data d, List<String> measures) {
    var g = d.view().graph();
    if (g == null || g.nodes().isEmpty()) return null;
    // A result over several periods has one drawing per model variant to pick from.
    var options =
        g.versions().size() < 2
            ? List.<Option>of()
            : g.versions().stream().map(v -> new Option(v.key(), v.label())).toList();
    if (options.isEmpty()) noMeasures(measures);
    var chosen =
        options.isEmpty()
            ? List.<String>of()
            : choose(measures, options, List.of(options.getFirst().key()), 1, 1);
    var version =
        g.versions().stream()
            .filter(v -> chosen.isEmpty() || v.key().equals(chosen.getFirst()))
            .findFirst()
            .orElseThrow();
    boolean edges = !version.diagram().exchanges().isEmpty();
    return Plan.of("diagram", Kind.DIAGRAM, "actors")
        .title(edges ? "Value model diagram (e3value)" : "Participant overview (e3value)")
        .caption(
            edges
                ? "Who gives what to whom, and what comes back"
                    + (version.label().isEmpty() ? "." : ": " + version.label() + ".")
                : "Participants only: this file has no value exchanges between them to draw.")
        .description(
            edges
                ? "e3value diagram of the selected actors, their activities and value exchanges."
                    + " Excluded actors appear only as \"Other party\"."
                : "Overview of the selected participants. Add the value exchanges in e3value mode.")
        .graph(ValueGraph.of(g.title(), List.of(version)))
        .choice(options, chosen, options.isEmpty() ? 0 : 1, options.isEmpty() ? 0 : 1)
        .note(version.note())
        .format(d.format())
        .build();
  }
}
