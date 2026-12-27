package org.ecosphere.srg;

import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.util.*;
import java.util.List;
import javax.imageio.ImageIO;

/**
 * Deterministic, server-owned report visualization engine.
 *
 * <p>The engine is the single source of truth for which visualizations the current data supports.
 * It inspects only the report blocks that are active in the layout (after actor filtering and
 * measure selection), never calculates new figures, and only plots values that are already present
 * in those tables. Each visualization type is analysed into a {@link Plan}; the catalog lists the
 * plans that exist for the current data, and rendering turns a plan into a PNG data URI using
 * Java2D and the bundled fonts, so the sandboxed HTML preview and the PDF show identical images.
 */
final class Visuals {
  /** Every supported type, in catalog order. Layout files refer to these names. */
  static final List<String> TYPES =
      List.of(
          "trend-line",
          "cash-line",
          "metrics-line",
          "npv-bars",
          "period-bars",
          "period-breakdown",
          "metrics-bars",
          "metrics-breakdown",
          "statement-bars",
          "timeline-lanes",
          "balances-line",
          "rates-curve",
          "comparison-bars",
          "financials-pie",
          "period-pie",
          "statement-pie",
          "metrics-pie",
          "diagram");

  /** Dated results bring their own chart data. Each of these charts belongs to one section. */
  private static final Map<String, String> CASH =
      Map.of(
          "statement-bars", "statement",
          "timeline-lanes", "timeline",
          "balances-line", "balances",
          "rates-curve", "rates",
          "comparison-bars", "comparison");

  private static final List<String> TIME_SERIES = List.of("trend-line", "cash-line", "metrics-line");
  private static final List<String> COMPARISONS =
      List.of("npv-bars", "period-bars", "period-breakdown", "metrics-bars", "metrics-breakdown");

  record Option(String key, String label) {}

  /** The data a visualization may read: the projected view and its active, filtered blocks. */
  record Data(
      ReportView view,
      Map<String, List<Table>> active,
      List<String> blockOrder,
      DecimalFormat format) {}

  /** One catalog entry: a visualization the current data supports and the settings it allows. */
  record Candidate(
      String type,
      String kind,
      String source,
      String title,
      String caption,
      String description,
      boolean recommended,
      List<Option> measureOptions,
      List<String> defaultMeasures,
      int maxMeasures,
      boolean participantChoice,
      int minParticipants) {}

  /** A rendered visualization and the model cells it plots, for its source references. */
  record Visual(
      String id,
      String type,
      String title,
      String caption,
      String image,
      String alt,
      List<Cell> cells) {}

  enum Kind {
    LINE,
    GROUPED,
    BARS,
    TIMELINE,
    PIE,
    DIAGRAM
  }

  /** What one visualization will draw. Holds only values copied from active table cells. */
  record Plan(
      String type,
      Kind kind,
      String source,
      String title,
      String caption,
      String description,
      List<String> axis,
      List<SeriesData> series,
      List<BarItem> bars,
      String unit,
      ValueGraph graph,
      List<Option> measureOptions,
      List<String> chosen,
      int maxMeasures,
      boolean participantChoice,
      int minParticipants,
      CashChart cash,
      Cell whole,
      DecimalFormat format) {
    Plan(
        String type,
        Kind kind,
        String source,
        String title,
        String caption,
        String description,
        List<String> axis,
        List<SeriesData> series,
        List<BarItem> bars,
        String unit,
        ValueGraph graph,
        List<Option> measureOptions,
        List<String> chosen,
        int maxMeasures,
        boolean participantChoice,
        int minParticipants) {
      this(
          type, kind, source, title, caption, description, axis, series, bars, unit, graph,
          measureOptions, chosen, maxMeasures, participantChoice, minParticipants, null, null, null);
    }
  }

  private record DirKey(String from, String to) {}

  record SeriesData(String name, double[] values, String unit, List<Cell> cells) {}

  record BarItem(String key, String label, double value, String formatted, Cell cell) {}

  static final int WIDTH = 1120;
  static final Color BG = Color.WHITE;
  static final Color PANEL_BG = new Color(247, 250, 249);
  static final Color BORDER = new Color(205, 220, 214);
  static final Color GRID = new Color(224, 234, 230);
  static final Color AXIS = new Color(128, 148, 141);
  static final Color INK = new Color(24, 48, 43);
  static final Color MUTED = new Color(84, 106, 99);
  private static final Color TEAL = new Color(28, 103, 88);
  private static final Color TEAL_DARK = new Color(17, 60, 51);
  private static final Color TEAL_SOFT = new Color(233, 243, 239);
  private static final Color SEG_BACK = new Color(218, 232, 226);
  private static final Color SEG_MID = new Color(236, 245, 241);
  private static final Color AMBER = new Color(176, 101, 20);
  private static final Color AMBER_SOFT = new Color(253, 244, 231);
  private static final Color NEGATIVE = new Color(184, 74, 57);
  private static final Color[] PALETTE = {
    new Color(28, 103, 88), // deep teal
    new Color(194, 125, 46), // warm amber
    new Color(43, 95, 138), // slate blue
    new Color(168, 72, 60), // terracotta
    new Color(108, 86, 148), // muted plum
    new Color(62, 136, 114), // sage green
    new Color(138, 104, 62), // bronze
    new Color(74, 124, 155) // steel blue
  };

  private static final Font BASE_REGULAR = loadFont("/fonts/DejaVuSans.ttf", Font.PLAIN);
  private static final Font BASE_BOLD = loadFont("/fonts/DejaVuSans-Bold.ttf", Font.BOLD);

  private Visuals() {}

  private static Font loadFont(String resource, int fallbackStyle) {
    try (var in = Visuals.class.getResourceAsStream(resource)) {
      if (in != null) return Font.createFont(Font.TRUETYPE_FONT, in);
    } catch (Exception ignored) {
    }
    return new Font(Font.SANS_SERIF, fallbackStyle, 14);
  }

  static Font regular(float size) {
    return BASE_REGULAR.deriveFont(Font.PLAIN, size);
  }

  static Font bold(float size) {
    return BASE_BOLD.deriveFont(Font.BOLD, size);
  }

  // ---------------------------------------------------------------------------
  // 1. Catalog, recommendation and rendering entry points
  // ---------------------------------------------------------------------------

  /** Every visualization the active data supports, with the recommended ones marked. */
  static List<Candidate> catalog(Data d) {
    var plans = new LinkedHashMap<String, Plan>();
    for (String type : TYPES) {
      var p = plan(type, d, null);
      if (p != null) plans.put(type, p);
    }
    var recommended = recommended(plans);
    var out = new ArrayList<Candidate>();
    for (var p : plans.values())
      out.add(
          new Candidate(
              p.type(),
              p.kind().name().toLowerCase(Locale.ROOT),
              p.source(),
              p.title(),
              p.caption(),
              p.description(),
              recommended.contains(p.type()),
              p.measureOptions(),
              p.chosen(),
              p.maxMeasures(),
              p.participantChoice(),
              p.minParticipants()));
    return List.copyOf(out);
  }

  /**
   * The archive's automatic selection, kept for one-click defaults and version 1 layouts: one
   * time series and one comparison when the data supports them, and every cash flow chart whose
   * section is in the report. Pie charts and the e3value diagram are never
   * recommended; they stay an explicit choice (see docs/VISUALIZATIONS.md).
   */
  static List<String> recommended(Map<String, Plan> plans) {
    var out = new ArrayList<String>();
    TIME_SERIES.stream().filter(plans::containsKey).findFirst().ifPresent(out::add);
    COMPARISONS.stream().filter(plans::containsKey).findFirst().ifPresent(out::add);
    TYPES.stream().filter(t -> CASH.containsKey(t) && plans.containsKey(t)).forEach(out::add);
    return out;
  }

  /** Recommended visualizations rendered with default settings, for version 1 layouts. */
  static List<Visual> automatic(Data d) {
    var plans = new LinkedHashMap<String, Plan>();
    for (String type : TYPES) {
      var p = plan(type, d, null);
      if (p != null) plans.put(type, p);
    }
    var out = new ArrayList<Visual>();
    for (String type : recommended(plans)) out.add(render(type, plans.get(type), "", ""));
    return List.copyOf(out);
  }

  /**
   * Analyses one visualization type against the active data. Returns null when the data does not
   * support it. A non-null {@code measures} list must name options of this type for this data.
   */
  static Plan plan(String type, Data d, List<String> measures) {
    return switch (type) {
      case "trend-line" -> seriesBlock(d, "trend", type, measures);
      case "cash-line" -> seriesBlock(d, "cash", type, measures);
      case "metrics-line" -> metricsLine(d, measures);
      case "npv-bars" -> npvBars(d, measures);
      case "period-bars" -> periodBars(d, measures);
      case "period-breakdown" -> periodBreakdown(d, measures);
      case "metrics-bars" -> metricsBars(d, measures);
      case "metrics-breakdown" -> metricsBreakdown(d, measures);
      case "statement-bars", "timeline-lanes", "balances-line", "rates-curve", "comparison-bars" ->
          cash(d, type, measures);
      case "financials-pie" -> pie(type, "financials", financialSplits(d), d, measures);
      case "period-pie" -> pie(type, "period", periodSplits(d), d, measures);
      case "statement-pie" -> pie(type, "statement", statementSplits(d), d, measures);
      case "metrics-pie" -> pie(type, "metrics", metricSplits(d), d, measures);
      case "diagram" -> diagram(d, measures);
      default -> throw Problem.input("Unknown visualization type.");
    };
  }

  static Visual render(String id, Plan p, String title, String caption) {
    String t = title == null || title.isBlank() ? p.title() : title;
    String c = caption == null || caption.isBlank() ? p.caption() : caption;
    if (p.cash() != null)
      return new Visual(
          id, p.type(), t, c, CashCharts.draw(p.cash(), p.format()), CashCharts.alt(t, p.cash()),
          p.cash().cells());
    String image =
        switch (p.kind()) {
          case TIMELINE -> throw new IllegalStateException("A timeline needs dated results.");
          case LINE -> renderLineChart(p.axis(), p.series(), p.unit());
          case GROUPED -> renderGroupedBars(p.axis(), p.series(), p.unit());
          case BARS -> renderHorizontalBars(p.bars(), p.unit());
          case PIE ->
              renderPie(
                  p.bars(),
                  p.unit(),
                  p.whole() == null ? "" : formatCell(p.whole(), p.format()));
          case DIAGRAM ->
              p.graph().edges().isEmpty()
                  ? renderParticipantOverview(p.graph())
                  : renderExchangeDiagram(p.graph());
        };
    var cells = new ArrayList<Cell>();
    for (var s : p.series()) cells.addAll(s.cells());
    for (var b : p.bars()) cells.add(b.cell());
    if (p.whole() != null) cells.add(p.whole());
    return new Visual(id, p.type(), t, c, image, alt(t, p), List.copyOf(cells));
  }

  // ---------------------------------------------------------------------------
  // 2. Type analysers (inspect only active report blocks)
  // ---------------------------------------------------------------------------

  private static void noMeasures(List<String> measures) {
    Problem.require(measures == null, "This visualization has no measure setting.");
  }

  private static List<Table> active(Data d, String block) {
    if (!d.blockOrder().contains(block)) return List.of();
    return d.active().getOrDefault(block, List.of());
  }

  private static Plan seriesBlock(Data d, String block, String type, List<String> measures) {
    noMeasures(measures);
    var tables = active(d, block);
    if (tables.isEmpty()) return null;
    var t = tables.getFirst();
    if (t.columns().size() < 2 || t.rows().isEmpty()) return null;
    var all = extractSeriesFromTable(t, 8);
    if (all.isEmpty()) return null;
    String unit = all.getFirst().unit();
    var series = all.stream().filter(s -> s.unit().equals(unit)).toList();
    boolean trend = block.equals("trend");
    String title = trend ? "Cumulative value trajectory" : "Annual net cash flow over time";
    String caption =
        series.size() == 1
            ? "Multi-period trajectory for " + series.getFirst().name() + unitSuffix(unit) + "."
            : "Multi-period comparison across "
                + series.size()
                + " participants"
                + unitSuffix(unit)
                + ".";
    String description =
        trend
            ? "Line chart of each participant's cumulative value per year."
            : "Line chart of each participant's net cash flow per year.";
    return new Plan(
        type, Kind.LINE, block, title, caption, description, t.columns(), series, List.of(), unit,
        null, List.of(), List.of(), 0, true, 1);
  }

  private static Plan metricsLine(Data d, List<String> measures) {
    var multi =
        active(d, "metrics").stream()
            .filter(t -> t.columns().size() >= 2 && !t.rows().isEmpty())
            .toList();
    if (multi.isEmpty()) return null;
    if (multi.size() >= 2) {
      var axis = multi.getFirst().columns();
      if (multi.stream().allMatch(t -> t.columns().equals(axis))) {
        var buckets = new LinkedHashMap<String, List<SeriesData>>();
        var labels = new LinkedHashMap<String, String>();
        var units = new LinkedHashMap<String, String>();
        for (var t : multi)
          for (var r : t.rows()) {
            if (r.cells().size() != axis.size()) continue;
            String unit = cellUnit(r.cells().getFirst());
            if (!units.getOrDefault(r.measureKey(), unit).equals(unit)) continue;
            double[] vals = toDoubles(r.cells());
            if (vals == null || !sameUnit(r.cells(), unit)) continue;
            units.putIfAbsent(r.measureKey(), unit);
            labels.putIfAbsent(r.measureKey(), r.label());
            buckets
                .computeIfAbsent(r.measureKey(), k -> new ArrayList<>())
                .add(new SeriesData(t.title(), vals, unit, r.cells()));
          }
        var options = new ArrayList<Option>();
        String best = null;
        for (var e : buckets.entrySet()) {
          if (e.getValue().size() < 2) continue;
          options.add(new Option(e.getKey(), labels.get(e.getKey())));
          if (best == null || e.getValue().size() > buckets.get(best).size()) best = e.getKey();
        }
        if (best != null) {
          var chosen = choose(measures, options, List.of(best), 1);
          String key = chosen.getFirst();
          var series = buckets.get(key);
          if (series.size() > 8) series = series.subList(0, 8);
          String unit = units.get(key);
          String title = labels.get(key) + " over time";
          String caption =
              "Comparing "
                  + series.size()
                  + " participants across "
                  + axis.size()
                  + " periods"
                  + unitSuffix(unit)
                  + ".";
          return new Plan(
              "metrics-line", Kind.LINE, "metrics", title, caption,
              "Line chart comparing one measure across participants over the periods in the file.",
              axis, series, List.of(), unit, null, options, chosen, 1, true, 2);
        }
      }
    }
    // A single participant's multi-period table: same-unit rows as lines.
    var t = multi.getFirst();
    var best = largestUnitGroup(groupRowsByUnit(t.rows(), t.columns().size()), 1);
    if (best == null || best.isEmpty()) return null;
    var options = new ArrayList<Option>();
    var byKey = new LinkedHashMap<String, SeriesData>();
    for (int i = 0; i < t.rows().size(); i++) {
      var r = t.rows().get(i);
      for (var s : best)
        if (s.cells() == r.cells() && !byKey.containsKey(r.measureKey())) {
          byKey.put(r.measureKey(), s);
          options.add(new Option(r.measureKey(), r.label()));
        }
    }
    var defaults = options.stream().limit(6).map(Option::key).toList();
    var chosen = choose(measures, options, defaults, 6);
    var series = chosen.stream().map(byKey::get).toList();
    String unit = series.getFirst().unit();
    String title = t.title() + " trend";
    String caption =
        "Multi-period series across " + t.columns().size() + " periods" + unitSuffix(unit) + ".";
    return new Plan(
        "metrics-line", Kind.LINE, "metrics", title, caption,
        "Line chart of one participant's same-unit figures over the periods in the file.",
        t.columns(), series, List.of(), unit, null, options, chosen, 6, false, 1);
  }

  private static Plan npvBars(Data d, List<String> measures) {
    noMeasures(measures);
    var tables = active(d, "npv");
    if (tables.isEmpty()) return null;
    var t = tables.getFirst();
    var items = new ArrayList<BarItem>();
    String unit = null;
    for (var r : t.rows()) {
      if (r.cells().isEmpty()) continue;
      var c = r.cells().getFirst();
      if (unit == null) unit = cellUnit(c);
      if (!cellUnit(c).equals(unit)) continue;
      double v = displayDouble(c);
      if (Double.isFinite(v))
        items.add(new BarItem(r.label(), r.label(), v, formatCell(c, d.format()), c));
    }
    if (items.size() < 2) return null;
    String title = "Full-period value by participant";
    String caption = "Net value comparison across selected participants" + unitSuffix(unit) + ".";
    return new Plan(
        "npv-bars", Kind.BARS, "npv", title, caption,
        "Diverging bar chart of each participant's full-period value.",
        List.of(), List.of(), items, unit, null, List.of(), List.of(), 0, true, 2);
  }

  private static final List<String> PREFERRED_PERIOD =
      List.of("TOTAL REVENUE", "TOTAL EXPENSES", "NET VALUE");

  private static Plan periodBars(Data d, List<String> measures) {
    var tables = active(d, "period");
    if (tables.size() < 2) return null;
    var common = findCommonSinglePeriodMeasures(tables);
    if (common.isEmpty()) return null;
    var options = common.keySet().stream().map(k -> new Option(k, k)).toList();
    var defaults = new ArrayList<String>();
    for (String p : PREFERRED_PERIOD) if (common.containsKey(p)) defaults.add(p);
    if (defaults.isEmpty()) common.keySet().stream().limit(3).forEach(defaults::add);
    String firstUnit = common.get(defaults.getFirst());
    var sameUnitDefaults = defaults.stream().filter(l -> firstUnit.equals(common.get(l))).toList();
    var chosen = choose(measures, options, sameUnitDefaults, 4);
    String unit = common.get(chosen.getFirst());
    Problem.require(
        chosen.stream().allMatch(l -> unit.equals(common.get(l))),
        "Choose measures that share one unit for this chart.");
    int limit = Math.min(tables.size(), 8);
    var actors = new ArrayList<String>();
    for (int i = 0; i < limit; i++) actors.add(tables.get(i).title());
    var series = new ArrayList<SeriesData>();
    for (String label : chosen) {
      double[] vals = new double[limit];
      var cells = new ArrayList<Cell>();
      for (int i = 0; i < limit; i++) {
        var c = findRowCell(tables.get(i), label);
        if (c == null || !Double.isFinite(displayDouble(c))) return null;
        vals[i] = displayDouble(c);
        cells.add(c);
      }
      series.add(new SeriesData(label, vals, unit, cells));
    }
    String title = "Financial results by participant";
    String caption =
        "Grouped comparison of "
            + String.join(", ", chosen)
            + " across "
            + limit
            + " participants"
            + unitSuffix(unit)
            + ".";
    return new Plan(
        "period-bars", Kind.GROUPED, "period", title, caption,
        "Grouped bar chart comparing contract-period results across participants.",
        actors, series, List.of(), unit, null, options, chosen, 4, true, 2);
  }

  private static Plan periodBreakdown(Data d, List<String> measures) {
    var tables = active(d, "period");
    if (tables.size() != 1) return null;
    var t = tables.getFirst();
    return breakdown(
        d, t, measures, "period-breakdown", "period",
        "Financial breakdown — " + t.title(),
        "Contract-period results for " + t.title(),
        "Bar chart of one participant's contract-period results in one unit.",
        true);
  }

  private static Plan metricsBars(Data d, List<String> measures) {
    var single =
        active(d, "metrics").stream()
            .filter(t -> t.columns().size() == 1 && !t.rows().isEmpty())
            .toList();
    if (single.size() < 2) return null;
    var buckets = new LinkedHashMap<String, List<BarItem>>();
    var labels = new LinkedHashMap<String, String>();
    var units = new LinkedHashMap<String, String>();
    for (var t : single)
      for (var r : t.rows()) {
        if (r.cells().size() != 1) continue;
        var c = r.cells().getFirst();
        String unit = cellUnit(c);
        if (!units.getOrDefault(r.measureKey(), unit).equals(unit)) continue;
        double v = displayDouble(c);
        if (!Double.isFinite(v)) continue;
        units.putIfAbsent(r.measureKey(), unit);
        labels.putIfAbsent(r.measureKey(), r.label());
        buckets
            .computeIfAbsent(r.measureKey(), k -> new ArrayList<>())
            .add(new BarItem(t.title(), t.title(), v, formatCell(c, d.format()), c));
      }
    var options = new ArrayList<Option>();
    String best = null;
    for (var e : buckets.entrySet()) {
      if (e.getValue().size() < 2) continue;
      options.add(new Option(e.getKey(), labels.get(e.getKey())));
      if (best == null || e.getValue().size() > buckets.get(best).size()) best = e.getKey();
    }
    if (best == null) return null;
    String key = choose(measures, options, List.of(best), 1).getFirst();
    var items = buckets.get(key);
    if (items.size() > 10) items = items.subList(0, 10);
    String unit = units.get(key);
    return new Plan(
        "metrics-bars", Kind.BARS, "metrics",
        labels.get(key) + " by participant",
        "Comparison across " + items.size() + " participants" + unitSuffix(unit) + ".",
        "Bar chart comparing one measure across participants.",
        List.of(), List.of(), items, unit, null, options, List.of(key), 1, true, 2);
  }

  private static Plan metricsBreakdown(Data d, List<String> measures) {
    var single =
        active(d, "metrics").stream()
            .filter(t -> t.columns().size() == 1 && !t.rows().isEmpty())
            .toList();
    if (single.size() != 1) return null;
    var t = single.getFirst();
    return breakdown(
        d, t, measures, "metrics-breakdown", "metrics",
        "Key figures — " + t.title(),
        "Comparable figures for " + t.title(),
        "Bar chart of one participant's same-unit figures.",
        false);
  }

  private static Plan breakdown(
      Data d,
      Table t,
      List<String> measures,
      String type,
      String source,
      String title,
      String captionStem,
      String description,
      boolean labelKeys) {
    var items = singleColumnBarItems(t, d.format(), labelKeys);
    if (items.size() < 2) return null;
    var options = items.stream().map(i -> new Option(i.key(), i.label())).toList();
    var chosen = choose(measures, options, options.stream().map(Option::key).toList(), 10);
    Problem.require(chosen.size() >= 2, "Choose at least two figures for this chart.");
    var picked = items.stream().filter(i -> chosen.contains(i.key())).toList();
    String unit = cellUnit(picked.getFirst().cell());
    return new Plan(
        type, Kind.BARS, source, title, captionStem + unitSuffix(unit) + ".", description,
        List.of(), List.of(), picked, unit, null, options, chosen, 10, false, 1);
  }

  /** A chart supplied with dated results. It needs every table figure it plots to be shown. */
  private static Plan cash(Data d, String type, List<String> measures) {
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
      return new Plan(
          type, kind, block, chart.title(), chart.caption(), description, List.of(), List.of(),
          List.of(), "", null, List.of(), List.of(), 0, false, 1, chart, null, d.format());
    }
    return null;
  }

  /** One whole and its parts. {@code whole} is null when the parts are percentages of 100. */
  private record Split(
      String key, String label, String title, String caption, List<BarItem> parts, Cell whole) {}

  /** More slices than this cannot be told apart. Merging small ones would invent a figure. */
  static final int MAX_SLICES = 6;

  private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

  /**
   * A pie chart states that its slices make up a whole, so it exists only when the file itself
   * shows that. Each analyser below pairs parts with a total from the same table, and {@link
   * #addSplit} keeps the pairs that really add up. Each remaining split is one choice for the user.
   */
  private static Plan pie(
      String type, String source, List<Split> splits, Data d, List<String> measures) {
    if (splits.isEmpty()) return null;
    var options = splits.stream().map(s -> new Option(s.key(), s.label())).toList();
    // Suggest the split with the most slices; the first one wins a tie.
    var best = splits.getFirst();
    for (var s : splits) if (s.parts().size() > best.parts().size()) best = s;
    var chosen = choose(measures, options, List.of(best.key()), 1);
    var split =
        splits.stream().filter(s -> s.key().equals(chosen.getFirst())).findFirst().orElseThrow();
    String unit = cellUnit(split.parts().getFirst().cell());
    return new Plan(
        type, Kind.PIE, source, split.title(), split.caption() + unitSuffix(unit) + ".",
        "Pie chart of how one total in the file is made up. Offered only when the parts add up to"
            + " that total and none is negative.",
        List.of(), List.of(), split.parts(), unit, null, options, chosen, 1, false, 1, null,
        split.whole(), d.format());
  }

  /** Adds a split when its parts are comparable, not negative and add up to the whole. */
  private static void addSplit(
      List<Split> out, Data d, String key, String label, String title, String caption,
      List<Row> parts, Cell whole) {
    if (parts.isEmpty()) return;
    String unit = cellUnit(whole == null ? parts.getFirst().cells().getFirst() : whole);
    var total = whole == null ? HUNDRED : displayValue(whole);
    if (total == null || total.signum() <= 0) return;
    var sum = BigDecimal.ZERO;
    var slices = new ArrayList<BarItem>();
    for (var r : parts) {
      var c = r.cells().getFirst();
      var v = displayValue(c);
      if (v == null || v.signum() < 0 || !cellUnit(c).equals(unit)) return;
      sum = sum.add(v);
      if (v.signum() > 0)
        slices.add(
            new BarItem(r.label(), r.label(), v.doubleValue(), formatCell(c, d.format()), c));
    }
    // Room for rounding in the file: 0.1% of the total.
    if (sum.subtract(total).abs().compareTo(total.movePointLeft(3)) > 0) return;
    if (slices.size() < 2 || slices.size() > MAX_SLICES) return;
    out.add(new Split(key, label, title, caption, List.copyOf(slices), whole));
  }

  /** Each year's revenue, expense and investment lines, checked against that year's total. */
  private static List<Split> financialSplits(Data d) {
    var out = new ArrayList<Split>();
    var kinds = new LinkedHashMap<String, String>();
    kinds.put("cashFlow.expenses", " · expense");
    kinds.put("cashFlow.revenue", " · revenue");
    kinds.put("cashFlow.investment", " · investment");
    for (var t : active(d, "financials")) {
      String who = t.title().replaceFirst(" · [^·]*$", "");
      for (var kind : kinds.entrySet())
        for (var total : t.rows()) {
          if (!total.measureKey().equals(kind.getKey())) continue;
          for (int i = 0; i < t.columns().size(); i++) {
            var parts = new ArrayList<Row>();
            for (var r : t.rows())
              if (r != total && r.label().endsWith(kind.getValue()))
                parts.add(
                    new Row(
                        r.label().substring(0, r.label().length() - kind.getValue().length()),
                        List.of(r.cells().get(i))));
            String when = t.columns().get(i);
            addSplit(
                out, d, Table.digest("financials", t.owner(), kind.getKey() + "\0" + when),
                who + " · " + total.label() + " · " + when,
                total.label() + " by item — " + who + ", " + when,
                "Items that make up the " + total.label().toLowerCase(Locale.ROOT) + " of " + who
                    + " in " + when,
                parts, total.cells().get(i));
          }
        }
    }
    return out;
  }

  /** Revenue that covers the expenses splits into those expenses and what is left over. */
  private static List<Split> periodSplits(Data d) {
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
  private static List<Split> statementSplits(Data d) {
    var out = new ArrayList<Split>();
    for (var t : active(d, "statement"))
      for (var r : t.rows()) {
        if (r.cells().size() != t.columns().size() || r.cells().size() < 3) continue;
        var first = r.cells().getFirst();
        if (r.cells().stream().allMatch(c -> c.property().equals(first.property()))) {
          int last = t.columns().size() - 1;
          if (!t.columns().get(last).equals("Total")) continue;
          var parts = new ArrayList<Row>();
          for (int i = 0; i < last; i++)
            parts.add(new Row(t.columns().get(i), List.of(r.cells().get(i))));
          String what = r.label().replaceFirst(" \\([^()]*\\)$", "");
          addSplit(
              out, d, Table.digest("statement", first.element(), first.property()),
              t.title() + " · " + what,
              what + " by contract period — " + t.title(),
              "How the total is spread over the contract periods, which can differ in length",
              parts, r.cells().get(last));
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
        cells.get(revenue));
  }

  private static final List<String> SPLIT_ORDER =
      List.of("Expenses", "Operating expenses", "Investment", "Net value");

  /**
   * Any other file does not say which figures belong together. A participant's figures in one unit
   * count as parts when one of them is the sum of all the others, or when percentages make 100, in
   * every period. A match in one period only could be a coincidence.
   */
  private static List<Split> metricSplits(Data d) {
    var out = new ArrayList<Split>();
    for (var t : active(d, "metrics")) {
      // A missing figure could be one of the parts.
      if (t.rows().stream().flatMap(r -> r.cells().stream()).anyMatch(c -> c.value() == null))
        continue;
      var byUnit = new LinkedHashMap<String, List<Row>>();
      for (var r : t.rows())
        if (r.cells().size() == t.columns().size() && !r.cells().isEmpty())
          byUnit.computeIfAbsent(cellUnit(r.cells().getFirst()), k -> new ArrayList<>()).add(r);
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
                total == null ? null : total.cells().get(i));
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

  private static Plan diagram(Data d, List<String> measures) {
    noMeasures(measures);
    var g = d.view().graph();
    if (g == null || g.nodes().isEmpty()) return null;
    boolean edges = !g.edges().isEmpty();
    String title = edges ? "Value model diagram (e3value)" : "Participant overview (e3value)";
    String caption =
        edges
            ? "Actors (single border), market segments (stacked border), value activities"
                + " (rounded boxes), and value exchanges."
            : "Selected participants and roles represented in this report.";
    return new Plan(
        "diagram", Kind.DIAGRAM, "actors", title, caption,
        edges
            ? "Simplified e3value diagram of the selected actors, their activities and value"
                + " exchanges. Excluded actors appear only as \"Other party\"."
            : "Overview of the selected participants and their roles.",
        List.of(), List.of(), List.of(), "", g, List.of(), List.of(), 0, false, 1);
  }

  /** Validates a requested measure list against the options, or returns the defaults. */
  private static List<String> choose(
      List<String> requested, List<Option> options, List<String> defaults, int max) {
    if (requested == null) return defaults.size() > max ? defaults.subList(0, max) : defaults;
    Problem.require(
        !options.isEmpty() && requested.size() >= 1 && requested.size() <= max,
        "Choose between 1 and " + max + " measures for this visualization.");
    var keys = new HashSet<String>();
    options.forEach(o -> keys.add(o.key()));
    Problem.require(
        keys.containsAll(requested),
        "A chosen measure is not available for this visualization with the current sections,"
            + " figures and participants.");
    // Keep the option order so output does not depend on click order.
    return options.stream().map(Option::key).filter(requested::contains).toList();
  }

  // ---------------------------------------------------------------------------
  // 3. Table helpers (copy values; never derive new ones)
  // ---------------------------------------------------------------------------

  private static Map<String, String> findCommonSinglePeriodMeasures(List<Table> tables) {
    Map<String, Integer> counts = new LinkedHashMap<>();
    Map<String, String> units = new LinkedHashMap<>();
    for (var t : tables) {
      Set<String> seenInTable = new HashSet<>();
      for (var r : t.rows()) {
        if (r.cells().size() != 1) continue;
        if (!seenInTable.add(r.label())) continue;
        String u = cellUnit(r.cells().getFirst());
        counts.merge(r.label(), 1, Integer::sum);
        units.putIfAbsent(r.label(), u);
      }
    }
    var common = new LinkedHashMap<String, String>();
    for (var e : counts.entrySet()) {
      if (e.getValue() == tables.size()) common.put(e.getKey(), units.get(e.getKey()));
    }
    return common;
  }

  /** The cell for a row label, or null when the participant has no such row (never zero). */
  private static Cell findRowCell(Table t, String rowLabel) {
    for (var r : t.rows())
      if (r.label().equals(rowLabel) && r.cells().size() == 1) return r.cells().getFirst();
    return null;
  }

  private static List<BarItem> singleColumnBarItems(
      Table t, DecimalFormat format, boolean labelKeys) {
    Map<String, List<BarItem>> byUnit = new LinkedHashMap<>();
    var seen = new HashSet<String>();
    for (var r : t.rows()) {
      if (r.cells().size() != 1) continue;
      var c = r.cells().getFirst();
      double v = displayDouble(c);
      String key = labelKeys ? r.label() : r.measureKey();
      if (!Double.isFinite(v) || !seen.add(key)) continue;
      byUnit
          .computeIfAbsent(cellUnit(c), k -> new ArrayList<>())
          .add(new BarItem(key, r.label(), v, formatCell(c, format), c));
    }
    List<BarItem> best = List.of();
    for (var list : byUnit.values()) {
      if (list.size() > best.size()) best = list;
    }
    return best.size() > 10 ? best.subList(0, 10) : best;
  }

  private static List<SeriesData> extractSeriesFromTable(Table t, int maxSeries) {
    var out = new ArrayList<SeriesData>();
    int cols = t.columns().size();
    for (var r : t.rows()) {
      if (r.cells().size() != cols) continue;
      double[] vals = toDoubles(r.cells());
      String unit = cellUnit(r.cells().getFirst());
      if (vals == null || !sameUnit(r.cells(), unit)) continue;
      out.add(new SeriesData(r.label(), vals, unit, r.cells()));
      if (out.size() >= maxSeries) break;
    }
    return out;
  }

  private static Map<String, List<SeriesData>> groupRowsByUnit(List<Row> rows, int cols) {
    var map = new LinkedHashMap<String, List<SeriesData>>();
    for (var r : rows) {
      if (r.cells().size() != cols) continue;
      double[] vals = toDoubles(r.cells());
      String u = cellUnit(r.cells().getFirst());
      if (vals == null || !sameUnit(r.cells(), u)) continue;
      map.computeIfAbsent(u, k -> new ArrayList<>()).add(new SeriesData(r.label(), vals, u, r.cells()));
    }
    return map;
  }

  private static List<SeriesData> largestUnitGroup(
      Map<String, List<SeriesData>> grouped, int minSize) {
    List<SeriesData> best = null;
    for (var list : grouped.values()) {
      if (list.size() >= minSize && (best == null || list.size() > best.size())) best = list;
    }
    return best;
  }

  private static boolean sameUnit(List<Cell> cells, String unit) {
    return cells.stream().allMatch(c -> cellUnit(c).equals(unit));
  }

  private static double[] toDoubles(List<Cell> cells) {
    double[] vals = new double[cells.size()];
    for (int i = 0; i < cells.size(); i++) {
      double v = displayDouble(cells.get(i));
      if (!Double.isFinite(v)) return null;
      vals[i] = v;
    }
    return vals;
  }

  private static BigDecimal displayValue(Cell c) {
    if (c.value() == null) return null;
    return c.fractionalPercent() ? c.value().movePointRight(2) : c.value();
  }

  private static double displayDouble(Cell c) {
    if (c.value() == null) return Double.NaN;
    var n = c.fractionalPercent() ? c.value().movePointRight(2) : c.value();
    return n.doubleValue();
  }

  private static String formatCell(Cell c, DecimalFormat format) {
    var n = c.fractionalPercent() ? c.value().movePointRight(2) : c.value();
    return format.format(n);
  }

  private static String cellUnit(Cell c) {
    return c.unit() == null ? "" : c.unit().strip();
  }

  private static String unitSuffix(String unit) {
    return unit == null || unit.isBlank() ? "" : " (" + unit + ")";
  }

  /**
   * A text alternative that names every label drawn into the image. It serves screen readers and
   * puts the image's words into the HTML, so the excluded-actor scan also covers the picture.
   */
  private static String alt(String title, Plan p) {
    var b = new StringBuilder(title).append(". ");
    switch (p.kind()) {
      case LINE ->
          b.append("Line chart")
              .append(unitSuffix(p.unit()))
              .append(" from ")
              .append(p.axis().getFirst())
              .append(" to ")
              .append(p.axis().getLast())
              .append(". Lines: ")
              .append(String.join("; ", p.series().stream().map(SeriesData::name).toList()))
              .append(".");
      case GROUPED ->
          b.append("Grouped bar chart")
              .append(unitSuffix(p.unit()))
              .append(". Participants: ")
              .append(String.join("; ", p.axis()))
              .append(". Bars: ")
              .append(String.join("; ", p.series().stream().map(SeriesData::name).toList()))
              .append(".");
      case BARS ->
          b.append("Bar chart")
              .append(unitSuffix(p.unit()))
              .append(": ")
              .append(
                  String.join(
                      "; ", p.bars().stream().map(i -> i.label() + " " + i.formatted()).toList()))
              .append(".");
      case PIE -> {
        b.append("Pie chart")
            .append(unitSuffix(p.unit()))
            .append(": ")
            .append(
                String.join(
                    "; ", p.bars().stream().map(i -> i.label() + " " + i.formatted()).toList()))
            .append(".");
        if (p.whole() != null)
          b.append(" Total ").append(formatCell(p.whole(), p.format())).append(".");
      }
      case DIAGRAM -> {
        var names = new HashMap<String, String>();
        var parts = new ArrayList<String>();
        for (var n : p.graph().nodes()) {
          names.put(n.id(), n.name());
          parts.add(
              n.name()
                  + " ("
                  + n.role()
                  + (n.activities().isEmpty() ? "" : "; " + String.join(", ", n.activities()))
                  + ")");
        }
        b.append("Diagram. Participants: ").append(String.join("; ", parts)).append(".");
        if (!p.graph().edges().isEmpty())
          b.append(" Exchanges: ")
              .append(
                  String.join(
                      "; ",
                      p.graph().edges().stream()
                          .map(
                              e ->
                                  names.getOrDefault(e.fromId(), "")
                                      + " to "
                                      + names.getOrDefault(e.toId(), "")
                                      + ": "
                                      + e.label())
                          .toList()))
              .append(".");
      }
    }
    return b.toString();
  }

  // ---------------------------------------------------------------------------
  // 4. Simple e3value Diagram Renderer
  // ---------------------------------------------------------------------------

  private static String renderExchangeDiagram(ValueGraph graph) {
    var allNodes = graph.nodes();
    int maxNodes = Math.min(allNodes.size(), 10);
    var nodes = allNodes.subList(0, maxNodes);
    var nodeIds = new LinkedHashSet<String>();
    nodes.forEach(n -> nodeIds.add(n.id()));

    // Group parallel edges with identical (from, to) into a single clean arrow
    var merged = new LinkedHashMap<DirKey, LinkedHashSet<String>>();
    for (var e : graph.edges()) {
      if (!nodeIds.contains(e.fromId()) || !nodeIds.contains(e.toId())) continue;
      if (e.fromId().equals(e.toId())) continue;
      merged
          .computeIfAbsent(new DirKey(e.fromId(), e.toId()), k -> new LinkedHashSet<>())
          .add(e.label());
    }

    int height = nodes.size() <= 2 ? 420 : nodes.size() <= 4 ? 560 : 620;
    var img = new BufferedImage(WIDTH, height, BufferedImage.TYPE_INT_RGB);
    var g = createGraphics(img);
    try {
      g.setColor(BG);
      g.fillRect(0, 0, WIDTH, height);

      int boxW = nodes.size() <= 4 ? 236 : 210;
      Map<String, Rectangle2D.Double> boxes =
          layoutNodes(nodes, merged.keySet(), boxW, height - 64);

      for (var entry : merged.entrySet()) {
        String fromId = entry.getKey().from();
        String toId = entry.getKey().to();
        var fromBox = boxes.get(fromId);
        var toBox = boxes.get(toId);
        if (fromBox == null || toBox == null) continue;
        boolean hasReverse = merged.containsKey(new DirKey(toId, fromId));
        var labels = List.copyOf(entry.getValue());
        boolean monetary = labels.stream().anyMatch(Visuals::isMonetaryLabel);
        drawValueEdge(g, fromBox, toBox, mergeEdgeLabels(labels), monetary, hasReverse);
      }

      for (var node : nodes) {
        var box = boxes.get(node.id());
        if (box != null) drawE3Node(g, node, box);
      }

      drawE3Legend(g, height - 38, true, allNodes.size() - maxNodes);
    } finally {
      g.dispose();
    }
    return toDataUri(img);
  }

  private static String renderParticipantOverview(ValueGraph graph) {
    var allNodes = graph.nodes();
    int maxNodes = Math.min(allNodes.size(), 12);
    var nodes = allNodes.subList(0, maxNodes);
    int cols = Math.min(3, Math.max(1, nodes.size()));
    int rows = (int) Math.ceil(nodes.size() / (double) cols);
    int cardW = cols == 1 ? 340 : cols == 2 ? 320 : 290;
    int cardH = 104;
    int gapX = 36;
    int gapY = 28;
    int topPad = 70;
    int height = Math.max(260, topPad + rows * cardH + (rows - 1) * gapY + 76);

    var img = new BufferedImage(WIDTH, height, BufferedImage.TYPE_INT_RGB);
    var g = createGraphics(img);
    try {
      g.setColor(BG);
      g.fillRect(0, 0, WIDTH, height);

      g.setColor(PANEL_BG);
      g.fillRoundRect(28, 18, WIDTH - 56, height - 74, 16, 16);
      g.setColor(BORDER);
      g.setStroke(new BasicStroke(1.5f));
      g.drawRoundRect(28, 18, WIDTH - 56, height - 74, 16, 16);

      g.setFont(bold(14f));
      g.setColor(TEAL_DARK);
      String header =
          truncate(
              graph.title() == null || graph.title().isBlank() ? "Value model" : graph.title(), 70);
      g.drawString(header, 48, 46);

      for (int i = 0; i < nodes.size(); i++) {
        int r = i / cols;
        int c = i % cols;
        int rowCount = Math.min(cols, nodes.size() - r * cols);
        int rowW = rowCount * cardW + (rowCount - 1) * gapX;
        double startX = (WIDTH - rowW) / 2.0;
        double x = startX + c * (cardW + gapX);
        double y = topPad + r * (cardH + gapY);
        drawE3Node(g, nodes.get(i), new Rectangle2D.Double(x, y, cardW, cardH));
      }

      drawE3Legend(g, height - 34, false, allNodes.size() - maxNodes);
    } finally {
      g.dispose();
    }
    return toDataUri(img);
  }

  private static Map<String, Rectangle2D.Double> layoutNodes(
      List<ValueGraph.Node> nodes, Set<DirKey> edgeKeys, int boxW, int usableH) {
    var boxes = new LinkedHashMap<String, Rectangle2D.Double>();
    int n = nodes.size();

    Map<String, Integer> degree = new LinkedHashMap<>();
    nodes.forEach(node -> degree.put(node.id(), 0));
    for (var k : edgeKeys) {
      degree.merge(k.from(), 1, Integer::sum);
      degree.merge(k.to(), 1, Integer::sum);
    }

    String hubId = null;
    if (n >= 4 && !edgeKeys.isEmpty()) {
      int maxDeg = 0;
      for (var e : degree.entrySet()) {
        if (e.getValue() > maxDeg) {
          maxDeg = e.getValue();
          hubId = e.getKey();
        }
      }
      // Treat as star hub only when one node touches at least 65% of directed edges
      if (maxDeg < 3 || maxDeg < edgeKeys.size() * 0.65) hubId = null;
    }

    double cx = WIDTH / 2.0;
    double cy = usableH / 2.0 + 8;

    if (n == 1) {
      var node = nodes.getFirst();
      double h = nodeHeight(node);
      boxes.put(node.id(), new Rectangle2D.Double(cx - boxW / 2.0, cy - h / 2.0, boxW, h));
    } else if (n == 2) {
      double[] xs = {WIDTH * 0.20, WIDTH * 0.80};
      for (int i = 0; i < 2; i++) {
        var node = nodes.get(i);
        double h = nodeHeight(node);
        boxes.put(node.id(), new Rectangle2D.Double(xs[i] - boxW / 2.0, cy - h / 2.0, boxW, h));
      }
    } else if (n == 3) {
      double[][] pts = {{0.50, 0.22}, {0.20, 0.74}, {0.80, 0.74}};
      for (int i = 0; i < 3; i++) {
        var node = nodes.get(i);
        double h = nodeHeight(node);
        boxes.put(
            node.id(),
            new Rectangle2D.Double(
                WIDTH * pts[i][0] - boxW / 2.0, usableH * pts[i][1] - h / 2.0 + 10, boxW, h));
      }
    } else if (hubId != null) {
      ValueGraph.Node hub = null;
      var sats = new ArrayList<ValueGraph.Node>();
      for (var node : nodes) {
        if (node.id().equals(hubId)) hub = node;
        else sats.add(node);
      }
      if (hub != null) {
        double h = nodeHeight(hub);
        boxes.put(hub.id(), new Rectangle2D.Double(cx - boxW / 2.0, cy - h / 2.0, boxW, h));
      }
      double rx = WIDTH * 0.36;
      double ry = usableH * 0.36;
      for (int i = 0; i < sats.size(); i++) {
        double angle = -Math.PI / 2.0 + (2.0 * Math.PI * i) / sats.size();
        var node = sats.get(i);
        double h = nodeHeight(node);
        double x = cx + rx * Math.cos(angle) - boxW / 2.0;
        double y = cy + ry * Math.sin(angle) - h / 2.0;
        x = Math.max(24, Math.min(WIDTH - boxW - 24, x));
        y = Math.max(22, Math.min(usableH - h - 10, y));
        boxes.put(node.id(), new Rectangle2D.Double(x, y, boxW, h));
      }
    } else if (n == 4) {
      double[][] pts = {{0.21, 0.24}, {0.79, 0.24}, {0.21, 0.76}, {0.79, 0.76}};
      for (int i = 0; i < 4; i++) {
        var node = nodes.get(i);
        double h = nodeHeight(node);
        boxes.put(
            node.id(),
            new Rectangle2D.Double(
                WIDTH * pts[i][0] - boxW / 2.0, usableH * pts[i][1] - h / 2.0 + 8, boxW, h));
      }
    } else {
      double rx = WIDTH * 0.37;
      double ry = usableH * 0.37;
      for (int i = 0; i < n; i++) {
        double angle = -Math.PI / 2.0 + (2.0 * Math.PI * i) / n;
        var node = nodes.get(i);
        double h = nodeHeight(node);
        double x = cx + rx * Math.cos(angle) - boxW / 2.0;
        double y = cy + ry * Math.sin(angle) - h / 2.0;
        x = Math.max(24, Math.min(WIDTH - boxW - 24, x));
        y = Math.max(22, Math.min(usableH - h - 10, y));
        boxes.put(node.id(), new Rectangle2D.Double(x, y, boxW, h));
      }
    }
    return boxes;
  }

  private static double nodeHeight(ValueGraph.Node node) {
    int acts = Math.min(node.activities().size(), 2);
    return acts == 0 ? 84 : 92 + acts * 34;
  }

  private static void drawE3Node(Graphics2D g, ValueGraph.Node node, Rectangle2D.Double box) {
    boolean other = "__other__".equals(node.id());
    int x = (int) Math.round(box.x);
    int y = (int) Math.round(box.y);
    int w = (int) Math.round(box.width);
    int h = (int) Math.round(box.height);

    if (node.segment() && !other) {
      g.setColor(SEG_BACK);
      g.fillRect(x + 10, y - 10, w, h);
      g.setColor(TEAL);
      g.setStroke(new BasicStroke(1.6f));
      g.drawRect(x + 10, y - 10, w, h);

      g.setColor(SEG_MID);
      g.fillRect(x + 5, y - 5, w, h);
      g.setColor(TEAL);
      g.drawRect(x + 5, y - 5, w, h);
    } else {
      g.setColor(new Color(24, 48, 43, 18));
      g.fillRect(x + 3, y + 4, w, h);
    }

    g.setColor(other ? PANEL_BG : Color.WHITE);
    g.fillRect(x, y, w, h);
    if (other) {
      g.setColor(AXIS);
      g.setStroke(
          new BasicStroke(
              1.8f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[] {6f, 4f}, 0f));
    } else {
      g.setColor(TEAL);
      g.setStroke(new BasicStroke(2.2f));
    }
    g.drawRect(x, y, w, h);

    g.setColor(other ? AXIS : TEAL);
    g.fillRect(x, y, w, 5);

    g.setFont(bold(13.5f));
    g.setColor(INK);
    var nameLines = wrapText(g.getFontMetrics(), node.name().replace('\n', ' '), w - 22, 2);
    int textY = y + 25;
    for (String line : nameLines) {
      drawCenteredString(g, line, x + w / 2, textY);
      textY += 17;
    }

    if (node.role() != null && !node.role().isBlank()) {
      g.setFont(regular(11f));
      g.setColor(MUTED);
      drawCenteredString(g, truncate(node.role(), 32), x + w / 2, textY + 1);
      textY += 16;
    }

    int actCount = Math.min(node.activities().size(), 2);
    int actY = Math.max(textY + 4, y + h - actCount * 32 - 8);
    for (int i = 0; i < actCount; i++) {
      String actLabel = truncate(node.activities().get(i), 28);
      int ax = x + 12;
      int aw = w - 24;
      int ah = 26;
      g.setColor(TEAL_SOFT);
      g.fillRoundRect(ax, actY, aw, ah, 12, 12);
      g.setColor(new Color(42, 101, 85));
      g.setStroke(new BasicStroke(1.3f));
      g.drawRoundRect(ax, actY, aw, ah, 12, 12);
      g.setFont(regular(11f));
      g.setColor(TEAL_DARK);
      drawCenteredString(g, actLabel, ax + aw / 2, actY + 17);
      actY += 32;
    }
  }

  private static void drawValueEdge(
      Graphics2D g,
      Rectangle2D.Double from,
      Rectangle2D.Double to,
      String label,
      boolean monetary,
      boolean hasReverse) {
    double fx = from.getCenterX(), fy = from.getCenterY();
    double tx = to.getCenterX(), ty = to.getCenterY();
    double dx = tx - fx, dy = ty - fy;
    double dist = Math.hypot(dx, dy);
    if (dist < 1) return;

    double nx = -dy / dist;
    double ny = dx / dist;
    double curveOffset = hasReverse ? Math.min(54, Math.max(28, dist * 0.13)) : 0;

    double mx = (fx + tx) / 2.0 + nx * curveOffset;
    double my = (fy + ty) / 2.0 + ny * curveOffset;

    Point2D.Double start = borderPoint(from, mx, my);
    Point2D.Double end = borderPoint(to, mx, my);

    Color strokeColor = monetary ? AMBER : TEAL;
    g.setColor(strokeColor);
    g.setStroke(new BasicStroke(2.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    g.draw(new QuadCurve2D.Double(start.x, start.y, mx, my, end.x, end.y));

    g.setColor(Color.WHITE);
    g.fill(new Ellipse2D.Double(start.x - 4.5, start.y - 4.5, 9, 9));
    g.setColor(strokeColor);
    g.setStroke(new BasicStroke(1.8f));
    g.draw(new Ellipse2D.Double(start.x - 4.5, start.y - 4.5, 9, 9));

    double angle = Math.atan2(end.y - my, end.x - mx);
    drawArrowHead(g, end.x, end.y, angle, strokeColor);

    double lx = 0.25 * start.x + 0.5 * mx + 0.25 * end.x;
    double ly = 0.25 * start.y + 0.5 * my + 0.25 * end.y;
    g.setFont(bold(11f));
    var fm = g.getFontMetrics();
    String text = truncate(label, 34);
    int tw = fm.stringWidth(text);
    int padX = 8, pillH = 21;
    int px = (int) Math.round(lx - (tw + padX * 2) / 2.0);
    int py = (int) Math.round(ly - pillH / 2.0);
    px = Math.max(10, Math.min(WIDTH - tw - padX * 2 - 10, px));

    g.setColor(monetary ? AMBER_SOFT : TEAL_SOFT);
    g.fillRoundRect(px, py, tw + padX * 2, pillH, 10, 10);
    g.setColor(strokeColor);
    g.setStroke(new BasicStroke(1.1f));
    g.drawRoundRect(px, py, tw + padX * 2, pillH, 10, 10);
    g.drawString(text, px + padX, py + 14);
  }

  private static Point2D.Double borderPoint(
      Rectangle2D.Double box, double targetX, double targetY) {
    double cx = box.getCenterX(), cy = box.getCenterY();
    double dx = targetX - cx, dy = targetY - cy;
    if (Math.abs(dx) < 1e-6 && Math.abs(dy) < 1e-6) return new Point2D.Double(cx, cy);
    double hw = box.width / 2.0;
    double hh = box.height / 2.0;
    double sx = Math.abs(dx) < 1e-6 ? Double.POSITIVE_INFINITY : hw / Math.abs(dx);
    double sy = Math.abs(dy) < 1e-6 ? Double.POSITIVE_INFINITY : hh / Math.abs(dy);
    double t = Math.min(sx, sy);
    return new Point2D.Double(cx + dx * t, cy + dy * t);
  }

  private static void drawArrowHead(Graphics2D g, double x, double y, double angle, Color color) {
    double size = 10.0;
    var path = new Path2D.Double();
    path.moveTo(x, y);
    path.lineTo(x - size * Math.cos(angle - Math.PI / 6), y - size * Math.sin(angle - Math.PI / 6));
    path.lineTo(x - size * Math.cos(angle + Math.PI / 6), y - size * Math.sin(angle + Math.PI / 6));
    path.closePath();
    g.setColor(color);
    g.fill(path);
  }

  private static void drawE3Legend(Graphics2D g, int y, boolean withFlows, int hiddenCount) {
    g.setColor(GRID);
    g.setStroke(new BasicStroke(1f));
    g.drawLine(28, y - 10, WIDTH - 28, y - 10);

    int x = 36;
    g.setFont(regular(11.5f));
    var fm = g.getFontMetrics();

    g.setColor(Color.WHITE);
    g.fillRect(x, y + 2, 18, 13);
    g.setColor(TEAL);
    g.setStroke(new BasicStroke(1.6f));
    g.drawRect(x, y + 2, 18, 13);
    g.setColor(MUTED);
    g.drawString("Actor", x + 24, y + 13);
    x += 24 + fm.stringWidth("Actor") + 22;

    g.setColor(SEG_BACK);
    g.fillRect(x + 4, y - 1, 16, 12);
    g.setColor(TEAL);
    g.drawRect(x + 4, y - 1, 16, 12);
    g.setColor(Color.WHITE);
    g.fillRect(x, y + 3, 16, 12);
    g.setColor(TEAL);
    g.drawRect(x, y + 3, 16, 12);
    g.setColor(MUTED);
    g.drawString("Market segment", x + 26, y + 13);
    x += 26 + fm.stringWidth("Market segment") + 22;

    g.setColor(TEAL_SOFT);
    g.fillRoundRect(x, y + 2, 18, 13, 8, 8);
    g.setColor(TEAL);
    g.drawRoundRect(x, y + 2, 18, 13, 8, 8);
    g.setColor(MUTED);
    g.drawString("Value activity", x + 24, y + 13);
    x += 24 + fm.stringWidth("Value activity") + 22;

    if (withFlows) {
      g.setColor(AMBER);
      g.setStroke(new BasicStroke(2f));
      g.drawLine(x, y + 8, x + 20, y + 8);
      g.setColor(MUTED);
      g.drawString("Monetary flow", x + 26, y + 13);
      x += 26 + fm.stringWidth("Monetary flow") + 22;

      g.setColor(TEAL);
      g.drawLine(x, y + 8, x + 20, y + 8);
      g.setColor(MUTED);
      g.drawString("Value object", x + 26, y + 13);
      x += 26 + fm.stringWidth("Value object") + 22;
    }

    if (hiddenCount > 0) {
      g.setColor(MUTED);
      g.drawString("+" + hiddenCount + " more participants", x, y + 13);
    }
  }

  private static String mergeEdgeLabels(List<String> labels) {
    if (labels.size() == 1) return labels.getFirst();
    if (labels.size() == 2) return labels.get(0) + " · " + labels.get(1);
    return labels.get(0) + " · " + labels.get(1) + " (+" + (labels.size() - 2) + ")";
  }

  private static boolean isMonetaryLabel(String label) {
    String lower = label.toLowerCase(Locale.ROOT);
    return lower.contains("money")
        || lower.contains("eur")
        || lower.contains("usd")
        || lower.contains("fee")
        || lower.contains("payment")
        || lower.contains("revenue")
        || lower.contains("cost")
        || lower.contains("tariff");
  }

  // ---------------------------------------------------------------------------
  // 5. Multi-Period Line Chart Renderer
  // ---------------------------------------------------------------------------

  private static String renderLineChart(
      List<String> periods, List<SeriesData> series, String unit) {
    int legendRows = (int) Math.ceil(series.size() / 3.0);
    int height = 390 + legendRows * 24;
    var img = new BufferedImage(WIDTH, height, BufferedImage.TYPE_INT_RGB);
    var g = createGraphics(img);
    try {
      g.setColor(BG);
      g.fillRect(0, 0, WIDTH, height);

      double minVal = 0, maxVal = 0;
      for (var s : series) {
        for (double v : s.values()) {
          minVal = Math.min(minVal, v);
          maxVal = Math.max(maxVal, v);
        }
      }
      if (minVal == maxVal) {
        minVal -= 1;
        maxVal += 1;
      } else {
        double pad = (maxVal - minVal) * 0.12;
        if (maxVal > 0) maxVal += pad;
        if (minVal < 0) minVal -= pad;
      }

      int left = 112, right = WIDTH - 38, top = 30, bottom = height - 56 - legendRows * 24;
      int plotW = right - left, plotH = bottom - top;

      g.setColor(PANEL_BG);
      g.fillRect(left, top, plotW, plotH);

      g.setFont(regular(11.5f));
      int ticks = 5;
      for (int i = 0; i <= ticks; i++) {
        double frac = i / (double) ticks;
        double val = maxVal - frac * (maxVal - minVal);
        int y = (int) Math.round(top + frac * plotH);
        g.setColor(GRID);
        g.setStroke(new BasicStroke(1f));
        g.drawLine(left, y, right, y);
        g.setColor(MUTED);
        String tick = formatCompact(val);
        int tw = g.getFontMetrics().stringWidth(tick);
        g.drawString(tick, left - tw - 10, y + 4);
      }

      if (minVal <= 0 && maxVal >= 0) {
        int zeroY = mapY(0, minVal, maxVal, top, plotH);
        g.setColor(AXIS);
        g.setStroke(new BasicStroke(1.5f));
        g.drawLine(left, zeroY, right, zeroY);
      }

      if (unit != null && !unit.isBlank()) {
        g.setFont(bold(11f));
        g.setColor(MUTED);
        g.drawString(unit, 16, top + 12);
      }

      int n = periods.size();
      g.setFont(regular(11.5f));
      int step = Math.max(1, (int) Math.ceil(n / 10.0));
      for (int i = 0; i < n; i++) {
        int x =
            n == 1 ? left + plotW / 2 : left + (int) Math.round((double) plotW * i / (n - 1));
        if (i % step == 0 || i == n - 1) {
          g.setColor(MUTED);
          drawCenteredString(g, truncate(periods.get(i), 14), x, bottom + 22);
        }
      }

      for (int sIdx = 0; sIdx < series.size(); sIdx++) {
        var s = series.get(sIdx);
        Color color = PALETTE[sIdx % PALETTE.length];
        g.setColor(color);
        g.setStroke(new BasicStroke(2.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        int prevX = 0, prevY = 0;
        for (int i = 0; i < n; i++) {
          int x =
              n == 1 ? left + plotW / 2 : left + (int) Math.round((double) plotW * i / (n - 1));
          int y = mapY(s.values()[i], minVal, maxVal, top, plotH);
          if (i > 0) g.drawLine(prevX, prevY, x, y);
          prevX = x;
          prevY = y;
        }
        for (int i = 0; i < n; i++) {
          int x =
              n == 1 ? left + plotW / 2 : left + (int) Math.round((double) plotW * i / (n - 1));
          int y = mapY(s.values()[i], minVal, maxVal, top, plotH);
          g.setColor(Color.WHITE);
          g.fillOval(x - 5, y - 5, 10, 10);
          g.setColor(color);
          g.setStroke(new BasicStroke(2.2f));
          g.drawOval(x - 5, y - 5, 10, 10);
        }
      }

      drawSeriesLegend(g, series, left, bottom + 44, plotW);
    } finally {
      g.dispose();
    }
    return toDataUri(img);
  }

  // ---------------------------------------------------------------------------
  // 6. Grouped Bar Chart Renderer (e.g., HVAC Revenue / Expenses / Net Value)
  // ---------------------------------------------------------------------------

  static String renderGroupedBars(
      List<String> categories, List<SeriesData> series, String unit) {
    int height = 430;
    var img = new BufferedImage(WIDTH, height, BufferedImage.TYPE_INT_RGB);
    var g = createGraphics(img);
    try {
      g.setColor(BG);
      g.fillRect(0, 0, WIDTH, height);

      double minVal = 0, maxVal = 0;
      for (var s : series) {
        for (double v : s.values()) {
          if (Double.isNaN(v)) continue;
          minVal = Math.min(minVal, v);
          maxVal = Math.max(maxVal, v);
        }
      }
      if (minVal == maxVal) {
        minVal -= 1;
        maxVal += 1;
      } else {
        double pad = (maxVal - minVal) * 0.16;
        if (maxVal > 0) maxVal += pad;
        if (minVal < 0) minVal -= pad;
      }

      int left = 112, right = WIDTH - 36, top = 54, bottom = height - 86;
      int plotW = right - left, plotH = bottom - top;

      drawSeriesLegend(g, series, left, 18, plotW);

      g.setColor(PANEL_BG);
      g.fillRect(left, top, plotW, plotH);

      g.setFont(regular(11.5f));
      int ticks = 5;
      for (int i = 0; i <= ticks; i++) {
        double frac = i / (double) ticks;
        double val = maxVal - frac * (maxVal - minVal);
        int y = (int) Math.round(top + frac * plotH);
        g.setColor(GRID);
        g.setStroke(new BasicStroke(1f));
        g.drawLine(left, y, right, y);
        g.setColor(MUTED);
        String tick = formatCompact(val);
        g.drawString(tick, left - g.getFontMetrics().stringWidth(tick) - 10, y + 4);
      }

      if (unit != null && !unit.isBlank()) {
        g.setFont(bold(11f));
        g.setColor(MUTED);
        g.drawString(unit, 16, top + 12);
      }

      int zeroY = mapY(0, minVal, maxVal, top, plotH);
      int catCount = categories.size();
      int serCount = series.size();
      double groupSlot = (double) plotW / catCount;
      double groupW = Math.min(groupSlot * 0.72, serCount * 58.0);
      double barGap = 6.0;
      double barW = Math.max(14.0, (groupW - (serCount - 1) * barGap) / serCount);

      for (int c = 0; c < catCount; c++) {
        double groupStart = left + c * groupSlot + (groupSlot - groupW) / 2.0;
        for (int s = 0; s < serCount; s++) {
          double v = series.get(s).values()[c];
          // A missing result leaves a gap, never a zero bar.
          if (Double.isNaN(v)) continue;
          int valY = mapY(v, minVal, maxVal, top, plotH);
          int bx = (int) Math.round(groupStart + s * (barW + barGap));
          int bw = (int) Math.round(barW);
          int by = Math.min(valY, zeroY);
          int bh = Math.max(2, Math.abs(valY - zeroY));
          g.setColor(PALETTE[s % PALETTE.length]);
          g.fillRect(bx, by, bw, bh);

          g.setFont(regular(10.5f));
          g.setColor(INK);
          String lbl = formatCompact(v);
          int labelY = v >= 0 ? by - 5 : by + bh + 13;
          drawCenteredString(g, lbl, bx + bw / 2, labelY);
        }

        g.setFont(bold(11.5f));
        g.setColor(INK);
        int centerX = (int) Math.round(left + (c + 0.5) * groupSlot);
        var lines = wrapText(g.getFontMetrics(), categories.get(c), (int) (groupSlot - 14), 2);
        int ly = bottom + 22;
        for (String line : lines) {
          drawCenteredString(g, line, centerX, ly);
          ly += 16;
        }
      }

      g.setColor(AXIS);
      g.setStroke(new BasicStroke(1.6f));
      g.drawLine(left, zeroY, right, zeroY);
    } finally {
      g.dispose();
    }
    return toDataUri(img);
  }

  // ---------------------------------------------------------------------------
  // 7. Horizontal Diverging Bar Chart Renderer (NPV, single-actor, mapped)
  // ---------------------------------------------------------------------------

  static String renderHorizontalBars(List<BarItem> items, String unit) {
    int rowH = 44;
    int top = 34, bottomPad = 36;
    int height = Math.max(210, top + items.size() * rowH + bottomPad);
    var img = new BufferedImage(WIDTH, height, BufferedImage.TYPE_INT_RGB);
    var g = createGraphics(img);
    try {
      g.setColor(BG);
      g.fillRect(0, 0, WIDTH, height);

      double minVal = 0, maxVal = 0;
      for (var item : items) {
        minVal = Math.min(minVal, item.value());
        maxVal = Math.max(maxVal, item.value());
      }
      if (minVal == maxVal) {
        minVal -= 1;
        maxVal += 1;
      } else {
        double pad = (maxVal - minVal) * 0.18;
        if (maxVal > 0) maxVal += pad;
        if (minVal < 0) minVal -= pad;
      }

      int left = 260, right = WIDTH - 110;
      int plotW = right - left;
      int plotH = items.size() * rowH;

      g.setColor(PANEL_BG);
      g.fillRect(left, top, plotW, plotH);

      int zeroX = mapX(0, minVal, maxVal, left, plotW);

      g.setFont(regular(11f));
      for (int i = 0; i <= 4; i++) {
        double frac = i / 4.0;
        double val = minVal + frac * (maxVal - minVal);
        int x = left + (int) Math.round(frac * plotW);
        g.setColor(GRID);
        g.setStroke(new BasicStroke(1f));
        g.drawLine(x, top, x, top + plotH);
        g.setColor(MUTED);
        drawCenteredString(g, formatCompact(val), x, top + plotH + 20);
      }

      if (unit != null && !unit.isBlank()) {
        g.setFont(bold(11f));
        g.setColor(MUTED);
        g.drawString(unit, right + 12, top - 8);
      }

      for (int i = 0; i < items.size(); i++) {
        var item = items.get(i);
        int cy = top + i * rowH + rowH / 2;
        int barH = 24;
        int by = cy - barH / 2;

        g.setFont(bold(12f));
        g.setColor(INK);
        String name = truncate(item.label(), 28);
        int nw = g.getFontMetrics().stringWidth(name);
        g.drawString(name, left - nw - 14, cy + 4);

        int valX = mapX(item.value(), minVal, maxVal, left, plotW);
        int bx = Math.min(zeroX, valX);
        int bw = Math.max(2, Math.abs(valX - zeroX));
        g.setColor(item.value() >= 0 ? TEAL : NEGATIVE);
        g.fillRoundRect(bx, by, bw, barH, 4, 4);

        g.setFont(regular(11.5f));
        g.setColor(INK);
        String valText = item.formatted();
        int vw = g.getFontMetrics().stringWidth(valText);
        if (item.value() >= 0) {
          g.drawString(valText, Math.min(WIDTH - vw - 10, bx + bw + 8), cy + 4);
        } else {
          g.drawString(valText, Math.max(left + 4, bx - vw - 8), cy + 4);
        }
      }

      g.setColor(AXIS);
      g.setStroke(new BasicStroke(1.6f));
      g.drawLine(zeroX, top, zeroX, top + plotH);
    } finally {
      g.dispose();
    }
    return toDataUri(img);
  }

  // ---------------------------------------------------------------------------
  // 8. Pie chart renderer
  // ---------------------------------------------------------------------------

  /** Neighbouring slices, including the last and the first, stay apart for colour-blind readers. */
  private static final Color[] SLICES = {
    PALETTE[1], PALETTE[0], PALETTE[4], PALETTE[3], PALETTE[2], PALETTE[5]
  };

  /**
   * Slices run clockwise from the top in table order. Numbers link each slice to its row in the
   * list, so the chart also works without colour. The list shows the file's own amounts and never a
   * calculated percentage.
   */
  static String renderPie(List<BarItem> parts, String unit, String total) {
    int rowH = 54, d = 330, top = 22;
    int rows = parts.size() + (total.isEmpty() ? 0 : 1);
    int height = Math.max(d + 2 * top, rows * rowH + 2 * top);
    var img = new BufferedImage(WIDTH, height, BufferedImage.TYPE_INT_RGB);
    var g = createGraphics(img);
    try {
      g.setColor(BG);
      g.fillRect(0, 0, WIDTH, height);

      double sum = parts.stream().mapToDouble(BarItem::value).sum();
      double cx = 200, cy = height / 2.0, radius = d / 2.0;
      double angle = 90;
      for (int i = 0; i < parts.size(); i++) {
        double sweep = 360 * parts.get(i).value() / sum;
        var slice = new Arc2D.Double(cx - radius, cy - radius, d, d, angle, -sweep, Arc2D.PIE);
        g.setColor(SLICES[i]);
        g.fill(slice);
        angle -= sweep;
      }
      // White lines between slices, drawn last so a thin slice keeps its colour on both sides.
      g.setColor(BG);
      g.setStroke(new BasicStroke(2f));
      angle = 90;
      for (var part : parts) {
        double a = Math.toRadians(angle);
        g.draw(
            new Line2D.Double(cx, cy, cx + radius * Math.cos(a), cy - radius * Math.sin(a)));
        angle -= 360 * part.value() / sum;
      }
      angle = 90;
      g.setFont(bold(21f));
      for (int i = 0; i < parts.size(); i++) {
        double sweep = 360 * parts.get(i).value() / sum;
        // A thinner slice has no room for its number; its colour and place in the list remain.
        if (sweep >= 14) {
          double mid = Math.toRadians(angle - sweep / 2);
          g.setColor(BG);
          drawCenteredString(
              g,
              String.valueOf(i + 1),
              (int) Math.round(cx + radius * 0.72 * Math.cos(mid)),
              (int) Math.round(cy - radius * 0.72 * Math.sin(mid)) + 7);
        }
        angle -= sweep;
      }

      int left = 420, right = WIDTH - 30;
      int y = (height - rows * rowH) / 2;
      for (int i = 0; i < parts.size(); i++, y += rowH) {
        int mid = y + rowH / 2;
        g.setColor(SLICES[i]);
        g.fillRoundRect(left, mid - 17, 34, 34, 8, 8);
        g.setColor(BG);
        g.setFont(bold(19f));
        drawCenteredString(g, String.valueOf(i + 1), left + 17, mid + 7);
        g.setColor(INK);
        g.setFont(regular(20f));
        String amount = withUnit(parts.get(i).formatted(), unit);
        int room = right - left - 70 - g.getFontMetrics(bold(20f)).stringWidth(amount);
        g.drawString(fit(g, parts.get(i).label(), room), left + 48, mid + 7);
        g.setFont(bold(20f));
        drawRight(g, amount, right, mid + 7);
        g.setColor(GRID);
        g.setStroke(new BasicStroke(1f));
        if (i < rows - 1) g.drawLine(left, y + rowH, right, y + rowH);
      }
      if (!total.isEmpty()) {
        int mid = y + rowH / 2;
        g.setColor(INK);
        g.setFont(bold(20f));
        g.drawString("Total", left + 48, mid + 7);
        drawRight(g, withUnit(total, unit), right, mid + 7);
      }
    } finally {
      g.dispose();
    }
    return toDataUri(img);
  }

  /** Shortens a label to the room beside its amount, so the two never overlap. */
  private static String fit(Graphics2D g, String s, int room) {
    var fm = g.getFontMetrics();
    int max = s.length();
    while (max > 4 && fm.stringWidth(truncate(s, max)) > room) max--;
    return truncate(s, max);
  }

  private static String withUnit(String value, String unit) {
    return unit == null || unit.isBlank() ? value : value + " " + unit;
  }

  private static void drawRight(Graphics2D g, String s, int right, int baselineY) {
    g.drawString(s, right - g.getFontMetrics().stringWidth(s), baselineY);
  }

  // ---------------------------------------------------------------------------
  // 9. Shared drawing helpers
  // ---------------------------------------------------------------------------

  static Graphics2D createGraphics(BufferedImage img) {
    var g = img.createGraphics();
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.setRenderingHint(
        RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
    g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    return g;
  }

  private static void drawSeriesLegend(
      Graphics2D g, List<SeriesData> series, int startX, int startY, int maxWidth) {
    g.setFont(regular(12f));
    var fm = g.getFontMetrics();
    int x = startX;
    int y = startY;
    for (int i = 0; i < series.size(); i++) {
      String label = truncate(series.get(i).name(), 28);
      int itemW = 24 + fm.stringWidth(label) + 22;
      if (x > startX && x + itemW > startX + maxWidth) {
        x = startX;
        y += 22;
      }
      g.setColor(PALETTE[i % PALETTE.length]);
      g.fillRoundRect(x, y, 14, 14, 4, 4);
      g.setColor(INK);
      g.drawString(label, x + 20, y + 11);
      x += itemW;
    }
  }

  static int mapY(double v, double minVal, double maxVal, int top, int plotH) {
    double span = maxVal == minVal ? 1.0 : maxVal - minVal;
    return (int) Math.round(top + (maxVal - v) / span * plotH);
  }

  static int mapX(double v, double minVal, double maxVal, int left, int plotW) {
    double span = maxVal == minVal ? 1.0 : maxVal - minVal;
    return (int) Math.round(left + (v - minVal) / span * plotW);
  }

  static void drawCenteredString(Graphics2D g, String s, int centerX, int baselineY) {
    int w = g.getFontMetrics().stringWidth(s);
    g.drawString(s, centerX - w / 2, baselineY);
  }

  static List<String> wrapText(FontMetrics fm, String text, int maxW, int maxLines) {
    String clean = text == null ? "" : text.replaceAll("\\s+", " ").strip();
    if (clean.isEmpty()) return List.of("");
    var words = clean.split(" ");
    var lines = new ArrayList<String>();
    var cur = new StringBuilder();
    for (int i = 0; i < words.length; i++) {
      String w = words[i];
      String next = cur.isEmpty() ? w : cur + " " + w;
      if (lines.size() == maxLines - 1) {
        cur.setLength(0);
        cur.append(next);
      } else if (fm.stringWidth(next) <= maxW || cur.isEmpty()) {
        cur.setLength(0);
        cur.append(next);
      } else {
        lines.add(cur.toString());
        cur.setLength(0);
        cur.append(w);
      }
    }
    if (!cur.isEmpty()) lines.add(cur.toString());
    if (lines.size() > maxLines) {
      lines = new ArrayList<>(lines.subList(0, maxLines));
    }
    if (!lines.isEmpty()) {
      int lastIdx = lines.size() - 1;
      String last = lines.get(lastIdx);
      while (fm.stringWidth(last) > maxW && last.length() > 3) {
        last = last.substring(0, last.length() - 2) + "…";
      }
      lines.set(lastIdx, last);
    }
    return lines;
  }

  static String truncate(String s, int max) {
    if (s == null) return "";
    String clean = s.replaceAll("\\s+", " ").strip();
    return clean.length() <= max ? clean : clean.substring(0, Math.max(1, max - 1)) + "…";
  }

  static String formatCompact(double v) {
    double abs = Math.abs(v);
    String sign = v < 0 ? "-" : "";
    if (abs >= 1_000_000_000d) return sign + stripZero(abs / 1_000_000_000d) + "B";
    if (abs >= 1_000_000d) return sign + stripZero(abs / 1_000_000d) + "M";
    if (abs >= 10_000d) return sign + stripZero(abs / 1_000d) + "K";
    if (abs >= 100d) return sign + String.format(Locale.ROOT, "%.0f", abs);
    if (abs == 0d) return "0";
    return sign + stripZero(abs);
  }

  private static String stripZero(double v) {
    String s = String.format(Locale.ROOT, "%.1f", v);
    return s.endsWith(".0") ? s.substring(0, s.length() - 2) : s;
  }

  static String toDataUri(BufferedImage img) {
    try (var out = new ByteArrayOutputStream()) {
      ImageIO.write(img, "png", out);
      return "data:image/png;base64," + Base64.getEncoder().encodeToString(out.toByteArray());
    } catch (IOException e) {
      throw new IllegalStateException("Visualization could not be rendered.");
    }
  }
}
