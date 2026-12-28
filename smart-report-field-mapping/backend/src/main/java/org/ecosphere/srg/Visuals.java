package org.ecosphere.srg;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.util.*;

/**
 * Entry point of the server-owned report visualization engine.
 *
 * <p>The engine is the single source of truth for which visualizations the current data supports.
 * It inspects only the report blocks that are active in the layout (after actor filtering and
 * measure selection), never calculates new figures, and only plots values that are already present
 * in those tables. {@link ChartPlanner} and {@link PiePlanner} turn each supported type into a
 * {@link Plan}; {@link LineChart}, {@link BarChart}, {@link PieChart}, {@link CashCharts} and
 * {@link E3Scene} draw a plan with Java2D and the bundled fonts, so the sandboxed HTML preview and
 * the PDF show identical images.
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

  private static final List<String> TIME_SERIES = List.of("trend-line", "cash-line", "metrics-line");
  private static final List<String> COMPARISONS =
      List.of("npv-bars", "period-bars", "period-breakdown", "metrics-bars", "metrics-breakdown");

  /** One choice. {@code alias} is a name that layouts saved by earlier versions may use. */
  record Option(String key, String label, String alias) {
    Option(String key, String label) {
      this(key, label, "");
    }
  }

  /** The data a visualization may read: the projected view and its active, filtered blocks. */
  record Data(
      ReportView view,
      Map<String, List<Table>> active,
      List<String> blockOrder,
      DecimalFormat format) {}

  /**
   * One catalog entry: a visualization the current data supports and the settings it allows.
   * {@code note} says before the report is made what the chart cannot show.
   */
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
      int minMeasures,
      int maxMeasures,
      boolean participantChoice,
      int minParticipants,
      String note,
      boolean inferred) {}

  /** One PNG and its text alternative. Large comparisons continue over several images. */
  record Image(String src, String alt) {}

  /** A rendered visualization and the model cells it plots, for its source references. */
  record Visual(
      String id,
      String type,
      String title,
      String caption,
      String note,
      List<Image> images,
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
      int minMeasures,
      int maxMeasures,
      int minParticipants,
      CashChart cash,
      Cell whole,
      String note,
      boolean inferred,
      DecimalFormat format) {
    static PlanBuilder of(String type, Kind kind, String source) {
      return new PlanBuilder(type, kind, source);
    }

    /** Zero means that this chart has no participant setting. */
    boolean participantChoice() {
      return minParticipants > 0;
    }
  }

  /** Fills a plan step by step, since each kind of chart uses other parts of it. */
  static final class PlanBuilder {
    private final String type, source;
    private final Kind kind;
    private String title = "", caption = "", description = "", unit = "", note = "";
    private List<String> axis = List.of(), chosen = List.of();
    private List<SeriesData> series = List.of();
    private List<BarItem> bars = List.of();
    private List<Option> options = List.of();
    private ValueGraph graph;
    private CashChart cash;
    private Cell whole;
    private int minMeasures, maxMeasures, minParticipants;
    private boolean inferred;
    private DecimalFormat format;

    private PlanBuilder(String type, Kind kind, String source) {
      this.type = type;
      this.kind = kind;
      this.source = source;
    }

    PlanBuilder title(String v) {
      title = v;
      return this;
    }

    PlanBuilder caption(String v) {
      caption = v;
      return this;
    }

    PlanBuilder description(String v) {
      description = v;
      return this;
    }

    PlanBuilder lines(List<String> axis, List<SeriesData> series, String unit) {
      this.axis = List.copyOf(axis);
      this.series = List.copyOf(series);
      this.unit = unit;
      return this;
    }

    PlanBuilder bars(List<BarItem> v, String unit) {
      bars = List.copyOf(v);
      this.unit = unit;
      return this;
    }

    PlanBuilder choice(List<Option> options, List<String> chosen, int min, int max) {
      this.options = List.copyOf(options);
      this.chosen = List.copyOf(chosen);
      minMeasures = min;
      maxMeasures = max;
      return this;
    }

    PlanBuilder participants(int min) {
      minParticipants = min;
      return this;
    }

    PlanBuilder graph(ValueGraph v) {
      graph = v;
      return this;
    }

    PlanBuilder cash(CashChart v) {
      cash = v;
      return this;
    }

    PlanBuilder whole(Cell v) {
      whole = v;
      return this;
    }

    PlanBuilder note(String v) {
      note = v;
      return this;
    }

    PlanBuilder inferred(boolean v) {
      inferred = v;
      return this;
    }

    PlanBuilder format(DecimalFormat v) {
      format = v;
      return this;
    }

    Plan build() {
      return new Plan(
          type, kind, source, title, caption, description, axis, series, bars, unit, graph, options,
          chosen, minMeasures, maxMeasures, minParticipants, cash, whole, note, inferred, format);
    }
  }

  /** One line or bar colour. A missing figure is NaN in {@code values} and null in its cell. */
  record SeriesData(String name, double[] values, String unit, List<Cell> cells) {
    /** The exact figures as shown, or the plotted ones when no cells are attached. */
    List<BigDecimal> amounts() {
      if (cells.size() == values.length)
        return cells.stream().map(ChartData::shown).toList();
      return Arrays.stream(values)
          .mapToObj(v -> Double.isNaN(v) ? null : BigDecimal.valueOf(v))
          .toList();
    }
  }

  record BarItem(String key, String label, double value, String formatted, Cell cell) {}

  private Visuals() {}

  private static Map<String, Plan> plans(Data d) {
    var plans = new LinkedHashMap<String, Plan>();
    for (String type : TYPES) {
      var p = plan(type, d, null);
      if (p != null) plans.put(type, p);
    }
    return plans;
  }

  /** Every visualization the active data supports, with the recommended ones marked. */
  static List<Candidate> catalog(Data d) {
    var plans = plans(d);
    var recommended = recommended(plans);
    return plans.values().stream()
        .map(
            p ->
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
                    p.minMeasures(),
                    p.maxMeasures(),
                    p.participantChoice(),
                    p.minParticipants(),
                    p.note(),
                    p.inferred()))
        .toList();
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
    TYPES.stream()
        .filter(t -> ChartPlanner.CASH.containsKey(t) && plans.containsKey(t))
        .forEach(out::add);
    return out;
  }

  /** Recommended visualizations rendered with default settings, for version 1 layouts. */
  static List<Visual> automatic(Data d) {
    var plans = plans(d);
    return recommended(plans).stream().map(t -> render(t, plans.get(t), "", "", false)).toList();
  }

  /**
   * Analyses one visualization type against the active data. Returns null when the data does not
   * support it. A non-null {@code measures} list must name options of this type for this data.
   */
  static Plan plan(String type, Data d, List<String> measures) {
    return switch (type) {
      case "trend-line" -> ChartPlanner.rows(d, "trend", type, measures);
      case "cash-line" -> ChartPlanner.rows(d, "cash", type, measures);
      case "metrics-line" -> ChartPlanner.metricsLine(d, measures);
      case "npv-bars" -> ChartPlanner.npvBars(d, measures);
      case "period-bars" -> ChartPlanner.periodBars(d, measures);
      case "period-breakdown" -> ChartPlanner.periodBreakdown(d, measures);
      case "metrics-bars" -> ChartPlanner.metricsBars(d, measures);
      case "metrics-breakdown" -> ChartPlanner.metricsBreakdown(d, measures);
      case "statement-bars", "timeline-lanes", "balances-line", "rates-curve", "comparison-bars" ->
          ChartPlanner.cash(d, type, measures);
      case "financials-pie" ->
          PiePlanner.plan(type, "financials", PiePlanner.financialSplits(d), d, measures);
      case "period-pie" -> PiePlanner.plan(type, "period", PiePlanner.periodSplits(d), d, measures);
      case "statement-pie" ->
          PiePlanner.plan(type, "statement", PiePlanner.statementSplits(d), d, measures);
      case "metrics-pie" ->
          PiePlanner.plan(type, "metrics", PiePlanner.metricSplits(d), d, measures);
      case "diagram" -> ChartPlanner.diagram(d, measures);
      default -> throw Problem.input("Unknown visualization type.");
    };
  }

  static final String INFERRED =
      "Inferred by the app: these figures add up in every period, but the file does not say that"
          + " they form a whole.";
  static final String CONFIRMED =
      "The file does not say that these figures form a whole. The report author confirmed it.";

  /** A custom title or caption replaces the suggested one. The note always stays. */
  static Visual render(String id, Plan p, String title, String caption, boolean confirmed) {
    String t = title == null || title.isBlank() ? p.title() : title;
    String c = caption == null || caption.isBlank() ? p.caption() : caption;
    String note = p.note();
    if (p.inferred()) note = (note.isEmpty() ? "" : note + " ") + (confirmed ? CONFIRMED : INFERRED);
    if (p.cash() != null) {
      String alt = CashCharts.alt(t, p.cash(), p.format());
      return new Visual(
          id, p.type(), t, c, note, numbered(CashCharts.draw(p.cash(), p.format()), alt),
          p.cash().cells());
    }
    var images =
        switch (p.kind()) {
          case TIMELINE -> throw new IllegalStateException("A timeline needs dated results.");
          case LINE -> LineChart.draw(p.axis(), p.series(), p.unit(), p.format());
          case GROUPED -> BarChart.grouped(p.axis(), groups(p.series()), p.unit(), p.format());
          case BARS ->
              BarChart.horizontal(
                  p.bars().stream().map(BarItem::label).toList(),
                  p.bars().stream().map(b -> ChartData.shown(b.cell())).toList(),
                  p.unit(),
                  p.format());
          case PIE ->
              List.of(
                  PieChart.draw(
                      p.bars(),
                      p.unit(),
                      p.whole() == null
                          ? ""
                          : ChartFormatting.value(ChartData.shown(p.whole()), p.format())));
          case DIAGRAM ->
              List.of(E3Scene.of(p.graph().versions().getFirst().diagram()).image());
        };
    var cells = new ArrayList<Cell>();
    for (var s : p.series()) cells.addAll(s.cells());
    for (var b : p.bars()) cells.add(b.cell());
    if (p.whole() != null) cells.add(p.whole());
    return new Visual(id, p.type(), t, c, note, numbered(images, alt(t, p)), List.copyOf(cells));
  }

  /** The first image describes the whole chart; the others say which part they are. */
  private static List<Image> numbered(List<String> images, String alt) {
    var out = new ArrayList<Image>();
    for (int i = 0; i < images.size(); i++)
      out.add(
          new Image(
              images.get(i),
              i == 0
                  ? alt + (images.size() > 1 ? " Image 1 of " + images.size() + "." : "")
                  : "The same chart, continued. Image " + (i + 1) + " of " + images.size() + "."));
    return List.copyOf(out);
  }

  private static List<BarChart.Group> groups(List<SeriesData> series) {
    return series.stream().map(s -> new BarChart.Group(s.name(), s.amounts())).toList();
  }

  static final String EDITED =
      "Edited by the report author, so it may differ from the uploaded model. The figures in this"
          + " report were not recalculated.";

  /**
   * The diagram as the author changed it in e3value mode. Moving parts keeps the model the same.
   * Any other change adds a fixed sentence, which a custom caption cannot remove.
   */
  static Visual edited(String id, Plan p, E3Diagram d, String title, String caption) {
    boolean same = p.graph().versions().stream().anyMatch(v -> v.diagram().sameModel(d));
    boolean blank = title == null || title.isBlank();
    String t =
        !blank
            ? title
            : d.exchanges().isEmpty()
                ? "Participant overview (e3value)"
                : "Value model diagram (e3value)";
    String c = caption == null || caption.isBlank() ? (same ? p.caption() : "") : caption;
    if (!same) c = (c.isBlank() ? "" : c + (c.matches(".*[.!?]") ? " " : ". ")) + EDITED;
    return new Visual(
        id, p.type(), t, c, p.note(),
        List.of(new Image(E3Scene.of(d).image(), t + ". Diagram. " + d.describe())), List.of());
  }

  // ---------------------------------------------------------------------------
  // Text alternatives
  // ---------------------------------------------------------------------------

  /** Above this many figures a text alternative gives each line's ends; the table has them all. */
  private static final int SPOKEN_FIGURES = 60;

  private static String amount(BigDecimal v, DecimalFormat style) {
    return v == null ? "no figure" : ChartFormatting.value(v, style);
  }

  /**
   * A text alternative that names every label drawn into the image. It serves screen readers and
   * puts the image's words into the HTML, so the excluded-actor scan also covers the picture.
   */
  private static String alt(String title, Plan p) {
    var b = new StringBuilder(title).append(". ");
    String unit = ChartPlanner.suffix(p.unit());
    switch (p.kind()) {
      case LINE -> {
        b.append("Line chart").append(unit).append(" from ").append(p.axis().getFirst())
            .append(" to ").append(p.axis().getLast()).append(". Lines: ")
            .append(spoken(p.series(), p.axis(), p.format())).append(".");
      }
      case GROUPED ->
          b.append("Grouped bar chart").append(unit).append(". Participants: ")
              .append(String.join("; ", p.axis())).append(". Bars: ")
              .append(spoken(p.series(), p.axis(), p.format())).append(".");
      case BARS ->
          b.append("Bar chart").append(unit).append(": ").append(items(p)).append(".");
      case PIE -> {
        b.append("Pie chart").append(unit).append(": ").append(items(p)).append(".");
        if (p.whole() != null)
          b.append(" Total ").append(amount(ChartData.shown(p.whole()), p.format())).append(".");
      }
      case DIAGRAM ->
          b.append("Diagram. ").append(p.graph().versions().getFirst().diagram().describe());
      case TIMELINE -> throw new IllegalStateException("A timeline needs dated results.");
    }
    return b.toString();
  }

  private static String items(Plan p) {
    return String.join(
        "; ", p.bars().stream().map(i -> i.label() + " " + i.formatted()).toList());
  }

  static String spoken(List<SeriesData> series, List<String> axis, DecimalFormat style) {
    boolean all = series.size() * axis.size() <= SPOKEN_FIGURES;
    var out = new ArrayList<String>();
    for (var s : series) {
      var v = s.amounts();
      var parts = new ArrayList<String>();
      for (int i = 0; i < v.size(); i++)
        if (all || i == 0 || i == v.size() - 1)
          parts.add(axis.get(i) + " " + amount(v.get(i), style));
      out.add(s.name() + ": " + String.join(all ? ", " : " to ", parts));
    }
    return String.join("; ", out);
  }
}
