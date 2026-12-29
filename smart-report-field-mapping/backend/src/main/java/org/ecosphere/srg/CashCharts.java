package org.ecosphere.srg;

import static org.ecosphere.srg.ChartTheme.*;

import java.awt.*;
import java.awt.geom.*;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.List;

/**
 * Draws the dated cash flow charts in the same self-contained PNG style as the other charts. Every
 * loop runs over supplied points or over a fixed number of ticks, never over a range of values.
 */
final class CashCharts {
  private static final Color NOMINAL = new Color(0x23, 0x69, 0xb8);
  private static final Color DISCOUNTED = new Color(0xc9, 0x6a, 0x12);
  private static final Color GAP_FILL = new Color(0xc9, 0x6a, 0x12, 38);
  private static final Color[] LANES = {
    new Color(0xd3, 0xe3, 0xf5), new Color(0xfa, 0xdf, 0xc2), new Color(0xcf, 0xe9, 0xdd),
    new Color(0xe4, 0xdc, 0xf2), new Color(0xf3, 0xd6, 0xd2), new Color(0xe3, 0xe5, 0xc8)
  };
  private static final DateTimeFormatter DAY =
      DateTimeFormatter.ofPattern("d MMM uuuu", Locale.UK);
  private static final DateTimeFormatter MONTH =
      DateTimeFormatter.ofPattern("MMM uuuu", Locale.UK);
  private static final Stroke SOLID =
      new BasicStroke(3f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND);
  private static final Stroke DASHED =
      new BasicStroke(
          3f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1f, new float[] {10f, 6f}, 0f);
  private static final Stroke DOTTED =
      new BasicStroke(
          1.6f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1f, new float[] {3f, 4f}, 0f);

  /** At most this many ticks on a date axis, however long the period is. */
  static final int MAX_DATE_TICKS = 14;

  private static final int LANES_PER_IMAGE = 20;
  private static final int MAX_LEGEND = 40;

  private CashCharts() {}

  static List<String> draw(CashChart chart, DecimalFormat format) {
    return switch (chart) {
      case CashChart.Balance c -> List.of(balance(c, format));
      case CashChart.Profile c -> List.of(profile(c, format));
      case CashChart.Timeline c -> timeline(c);
      case CashChart.Groups c ->
          BarChart.grouped(
              c.categories(),
              c.series().stream().map(s -> new BarChart.Group(s.name(), s.values())).toList(),
              c.unit(),
              format);
      case CashChart.Bars c ->
          BarChart.horizontal(
              c.bars().stream().map(CashChart.Bars.Bar::label).toList(),
              c.bars().stream().map(CashChart.Bars.Bar::value).toList(),
              c.unit(),
              format);
    };
  }

  /**
   * Names every label drawn into the image, so readers and the disclosure check both see them, and
   * gives the figures that the picture shows.
   */
  static String alt(String title, CashChart chart, DecimalFormat format) {
    String figures =
        switch (chart) {
          case CashChart.Balance c -> {
            var first = c.points().getFirst();
            var last = c.points().getLast();
            yield "Lines ("
                + c.unit()
                + "): Nominal from "
                + ChartFormatting.value(first.nominal(), format)
                + " on "
                + DAY.format(first.date())
                + " to "
                + ChartFormatting.value(last.nominal(), format)
                + " on "
                + DAY.format(last.date())
                + "; Discounted at "
                + c.rate()
                + " from "
                + ChartFormatting.value(first.discounted(), format)
                + " to "
                + ChartFormatting.value(last.discounted(), format)
                + "; Gap at the end "
                + ChartFormatting.value(last.gap(), format);
          }
          case CashChart.Profile c ->
              "Interest rate per year from "
                  + percent(c.points().getFirst().rate(), format)
                  + " to "
                  + percent(c.points().getLast().rate(), format)
                  + ". Net present value ("
                  + c.unit()
                  + ") from "
                  + ChartFormatting.value(c.points().getFirst().npv(), format)
                  + " to "
                  + ChartFormatting.value(c.points().getLast().npv(), format)
                  + ", and "
                  + ChartFormatting.value(c.chosen().npv(), format)
                  + " at "
                  + percent(c.chosen().rate(), format);
          case CashChart.Timeline c ->
              "Lanes: "
                  + String.join(
                      "; ",
                      c.lanes().stream()
                          .map(
                              l ->
                                  l.name()
                                      + ": "
                                      + String.join(
                                          ", ",
                                          l.spans().stream()
                                              .map(
                                                  s ->
                                                      s.variant()
                                                          + " from "
                                                          + DAY.format(s.start())
                                                          + " until "
                                                          + DAY.format(s.end()))
                                              .toList()))
                          .toList());
          case CashChart.Groups c ->
              "Bars ("
                  + c.unit()
                  + "): "
                  + Visuals.spoken(
                      c.series().stream()
                          .map(
                              s ->
                                  new Visuals.SeriesData(
                                      s.name(),
                                      s.values().stream()
                                          .mapToDouble(v -> v == null ? Double.NaN : v.doubleValue())
                                          .toArray(),
                                      c.unit(),
                                      List.of()))
                          .toList(),
                      c.categories(),
                      format)
                  + ". Groups: "
                  + String.join("; ", c.categories());
          case CashChart.Bars c ->
              "Bars ("
                  + c.unit()
                  + "): "
                  + String.join(
                      "; ",
                      c.bars().stream()
                          .map(b -> b.label() + " " + ChartFormatting.value(b.value(), format))
                          .toList());
        };
    return title + ". " + chart.caption() + " " + figures + ".";
  }

  /** A plot rectangle with its value axis. */
  private record Plot(int left, int top, int width, int height, ChartFormatting.Axis axis) {
    static Plot of(
        int left, int top, int width, int height, int ticks, double[] values, DecimalFormat format) {
      double min = 0, max = 0;
      for (double v : values) {
        min = Math.min(min, v);
        max = Math.max(max, v);
      }
      return new Plot(left, top, width, height, ChartFormatting.axis(min, max, ticks, format));
    }

    void frame(Graphics2D g, String unit) {
      LineChart.grid(g, axis, left, right(), top, height, unit);
    }

    int y(double v) {
      return axis.y(v, top, height);
    }

    int right() {
      return left + width;
    }

    int bottom() {
      return top + height;
    }
  }

  // ---------------------------------------------------------------------------
  // Running balance
  // ---------------------------------------------------------------------------

  private static String balance(CashChart.Balance c, DecimalFormat format) {
    return image(640, g -> balance(g, c, format));
  }

  private static void balance(Graphics2D g, CashChart.Balance c, DecimalFormat format) {
    var pts = c.points();
    double[] both = new double[pts.size() * 2], gaps = new double[pts.size()];
    for (int i = 0; i < pts.size(); i++) {
      both[2 * i] = pts.get(i).nominal().doubleValue();
      both[2 * i + 1] = pts.get(i).discounted().doubleValue();
      gaps[i] = pts.get(i).gap().doubleValue();
    }
    int left = 100, width = WIDTH - left - 170;
    var main = Plot.of(left, 78, width, 330, 6, both, format);
    var low = Plot.of(left, 478, width, 104, 3, gaps, format);
    LocalDate from = pts.getFirst().date(), to = pts.getLast().date();

    legend(g, left, 22, "Nominal", NOMINAL, SOLID);
    legend(g, left + 130, 22, "Discounted at " + c.rate(), DISCOUNTED, DASHED);
    main.frame(g, c.unit());
    low.frame(g, "");
    g.setFont(bold(12f));
    g.setColor(INK);
    g.drawString("Gap: nominal minus discounted", left, low.top - 12);
    dateAxis(g, main, low, from, to);

    int[] x = new int[pts.size()];
    for (int i = 0; i < x.length; i++) x[i] = x(main, from, to, pts.get(i).date());
    g.setColor(GAP_FILL);
    for (int i = 0; i + 1 < x.length; i++) {
      int a = main.y(both[2 * i]), b = main.y(both[2 * i + 1]);
      g.fillRect(x[i], Math.min(a, b), x[i + 1] - x[i], Math.abs(a - b));
      int z = low.y(0), v = low.y(gaps[i]);
      g.fillRect(x[i], Math.min(z, v), x[i + 1] - x[i], Math.abs(z - v));
    }
    g.setColor(NOMINAL);
    g.setStroke(SOLID);
    g.draw(steps(main, x, i -> both[2 * i]));
    g.setColor(DISCOUNTED);
    g.setStroke(DASHED);
    g.draw(steps(main, x, i -> both[2 * i + 1]));
    g.setStroke(new BasicStroke(2.4f));
    g.draw(steps(low, x, i -> gaps[i]));

    paybacks(g, c, main, from, to);

    int last = pts.size() - 1;
    endLabels(
        g, main, x[last], both[2 * last], both[2 * last + 1],
        endText(pts.get(last).nominal(), format), endText(pts.get(last).discounted(), format));
    dot(g, x[last], low.y(gaps[last]), DISCOUNTED);
    g.setColor(INK);
    g.setFont(bold(12f));
    g.drawString(endText(pts.get(last).gap(), format), x[last] + 14, low.y(gaps[last]) + 5);
  }

  /** The figure at the end of a line, shortened only when the margin has no room for it. */
  private static String endText(BigDecimal v, DecimalFormat format) {
    String full = ChartFormatting.value(v, format);
    return metrics(bold(12.5f)).stringWidth(full) <= 148 ? full : ChartFormatting.compact(v, format);
  }

  private static int x(Plot p, LocalDate from, LocalDate to, LocalDate day) {
    long days = Math.max(1, ChronoUnit.DAYS.between(from, to));
    return p.left + (int) Math.round((double) p.width * ChronoUnit.DAYS.between(from, day) / days);
  }

  private static Path2D steps(Plot p, int[] x, java.util.function.IntToDoubleFunction value) {
    var path = new Path2D.Double();
    path.moveTo(x[0], p.y(value.applyAsDouble(0)));
    for (int i = 1; i < x.length; i++) {
      path.lineTo(x[i], p.y(value.applyAsDouble(i - 1)));
      path.lineTo(x[i], p.y(value.applyAsDouble(i)));
    }
    return path;
  }

  /** Evenly spaced dates from the first one on, with a step that keeps their number small. */
  static List<LocalDate> dateTicks(LocalDate from, LocalDate to) {
    long months = ChronoUnit.MONTHS.between(from, to);
    long step = 1;
    for (long s : new long[] {1, 2, 3, 6, 12, 24, 60, 120, 240, 600, 1200}) {
      step = s;
      if (months / s < MAX_DATE_TICKS) break;
    }
    var out = new ArrayList<LocalDate>();
    for (int i = 0; i < MAX_DATE_TICKS; i++) {
      var d = from.plusMonths(i * step);
      if (d.isAfter(to)) break;
      out.add(d);
    }
    return out;
  }

  private static void dateAxis(Graphics2D g, Plot main, Plot low, LocalDate from, LocalDate to) {
    int free = Integer.MIN_VALUE;
    for (var d : dateTicks(from, to)) {
      int at = x(main, from, to, d);
      g.setColor(GRID);
      g.setStroke(new BasicStroke(1f));
      g.drawLine(at, main.top, at, main.bottom());
      g.drawLine(at, low.top, at, low.bottom());
      g.setFont(regular(11.5f));
      String text = MONTH.format(d);
      int half = g.getFontMetrics().stringWidth(text) / 2;
      if (at - half < free) continue;
      free = at + half + 12;
      g.setColor(MUTED);
      drawCentered(g, text, at, main.bottom() + 20);
      drawCentered(g, text, at, low.bottom() + 20);
    }
  }

  private static void paybacks(
      Graphics2D g, CashChart.Balance c, Plot p, LocalDate from, LocalDate to) {
    // The caption gives every payback date. A date outside the drawn payments gets no marker.
    LocalDate a = inside(c.payback(), from, to), b = inside(c.discountedPayback(), from, to);
    if (a != null && a.equals(b)) {
      marker(g, p, x(p, from, to, a), "Both paid back " + DAY.format(a), INK, 0);
      return;
    }
    if (a != null)
      marker(g, p, x(p, from, to, a), "Nominal paid back " + DAY.format(a), NOMINAL, 0);
    if (b != null)
      marker(g, p, x(p, from, to, b), "Discounted paid back " + DAY.format(b), DISCOUNTED, 1);
  }

  private static LocalDate inside(LocalDate d, LocalDate from, LocalDate to) {
    return d == null || d.isBefore(from) || d.isAfter(to) ? null : d;
  }

  private static void marker(Graphics2D g, Plot p, int x, String text, Color color, int line) {
    g.setColor(color);
    g.setStroke(DOTTED);
    g.drawLine(x, p.top, x, p.bottom());
    int y = p.y(0);
    g.setColor(Color.WHITE);
    g.fill(new Ellipse2D.Double(x - 7, y - 7, 14, 14));
    g.setColor(color);
    g.setStroke(new BasicStroke(2.6f));
    g.draw(new Ellipse2D.Double(x - 6, y - 6, 12, 12));
    g.setFont(bold(11.5f));
    int w = g.getFontMetrics().stringWidth(text), ty = p.top + 18 + line * 20;
    int tx = x - w - 10 >= p.left ? x - w - 10 : x + 10;
    g.setColor(PANEL_BG);
    g.fillRect(tx - 3, ty - 13, w + 6, 17);
    g.setColor(INK);
    g.drawString(text, tx, ty);
  }

  private static void endLabels(
      Graphics2D g, Plot p, int x, double top, double bottom, String topText, String bottomText) {
    int a = p.y(top), b = p.y(bottom);
    dot(g, x, a, NOMINAL);
    dot(g, x, b, DISCOUNTED);
    int la = a + 5, lb = b + 5;
    if (Math.abs(la - lb) < 34) {
      int middle = (la + lb) / 2;
      boolean nominalAbove = a <= b;
      la = middle + (nominalAbove ? -17 : 17);
      lb = middle + (nominalAbove ? 17 : -17);
    }
    label(g, x + 14, la, "Nominal", topText);
    label(g, x + 14, lb, "Discounted", bottomText);
  }

  private static void label(Graphics2D g, int x, int y, String name, String value) {
    g.setColor(MUTED);
    g.setFont(regular(11f));
    g.drawString(name, x, y - 7);
    g.setColor(INK);
    g.setFont(bold(12.5f));
    g.drawString(value, x, y + 8);
  }

  private static void dot(Graphics2D g, int x, int y, Color color) {
    g.setColor(Color.WHITE);
    g.fillOval(x - 7, y - 7, 14, 14);
    g.setColor(color);
    g.fillOval(x - 5, y - 5, 10, 10);
  }

  private static void legend(
      Graphics2D g, int x, int y, String text, Color color, Stroke stroke) {
    g.setColor(color);
    g.setStroke(stroke);
    g.drawLine(x, y + 6, x + 30, y + 6);
    g.setColor(INK);
    g.setFont(regular(12f));
    g.drawString(text, x + 38, y + 11);
  }

  // ---------------------------------------------------------------------------
  // Net present value against interest rate
  // ---------------------------------------------------------------------------

  /** Horizontal positions of rates, worked out in decimals so that close rates stay apart. */
  private record Rates(BigDecimal min, BigDecimal max, int left, int width) {
    double x(BigDecimal rate) {
      return left
          + width
              * rate.subtract(min).divide(max.subtract(min), MathContext.DECIMAL64).doubleValue();
    }

    boolean holds(BigDecimal rate) {
      return rate.compareTo(min) >= 0 && rate.compareTo(max) <= 0;
    }
  }

  /** Round rates inside the range, at most a dozen, whose labels all differ. */
  static LinkedHashMap<BigDecimal, String> rateTicks(
      BigDecimal min, BigDecimal max, DecimalFormat format) {
    var step = ChartFormatting.step(max.subtract(min).doubleValue() / 10);
    var first = min.divide(step, 0, RoundingMode.CEILING).multiply(step);
    var ticks = new ArrayList<BigDecimal>();
    for (int i = 0; i < 12; i++) {
      var tick = first.add(step.multiply(BigDecimal.valueOf(i)));
      if (tick.compareTo(max) > 0) break;
      ticks.add(tick);
    }
    var out = new LinkedHashMap<BigDecimal, String>();
    if (ticks.isEmpty()) return out;
    var labels =
        ChartFormatting.labels(
            ticks.stream().map(t -> t.movePointRight(2)).toList(), step.movePointRight(2), format);
    for (int i = 0; i < ticks.size(); i++) out.put(ticks.get(i), labels.get(i) + "%");
    return out;
  }

  private static String profile(CashChart.Profile c, DecimalFormat format) {
    return image(450, g -> profile(g, c, format));
  }

  private static void profile(Graphics2D g, CashChart.Profile c, DecimalFormat format) {
    var pts = c.points();
    double[] values = pts.stream().mapToDouble(p -> p.npv().doubleValue()).toArray();
    var plot = Plot.of(100, 34, WIDTH - 150, 340, 6, values, format);
    var rates = new Rates(pts.getFirst().rate(), pts.getLast().rate(), plot.left, plot.width);
    plot.frame(g, c.unit());
    g.setFont(regular(11.5f));
    g.setColor(MUTED);
    int free = Integer.MIN_VALUE;
    for (var tick : rateTicks(rates.min, rates.max, format).entrySet()) {
      int x = (int) Math.round(rates.x(tick.getKey()));
      int half = g.getFontMetrics().stringWidth(tick.getValue()) / 2;
      if (x - half < free) continue;
      free = x + half + 10;
      drawCentered(g, tick.getValue(), x, plot.bottom() + 20);
    }
    drawCentered(g, "Interest rate per year", plot.left + plot.width / 2, plot.bottom() + 44);

    var path = new Path2D.Double();
    for (int i = 0; i < values.length; i++) {
      double x = rates.x(pts.get(i).rate());
      double y = plot.top + (1 - plot.axis.share(values[i])) * plot.height;
      if (i == 0) path.moveTo(x, y);
      else path.lineTo(x, y);
    }
    g.setColor(NOMINAL);
    g.setStroke(new BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    g.draw(path);

    Rectangle first = null;
    if (rates.holds(c.chosen().rate())) {
      int x = (int) Math.round(rates.x(c.chosen().rate()));
      int y = plot.y(c.chosen().npv().doubleValue());
      dot(g, x, y, NOMINAL);
      // Write on the empty side of the curve: above it when it falls, below when it rises.
      boolean falls = values[values.length - 1] <= values[0];
      first =
          callout(
              g, x + 16, falls ? y - 8 : y + 24, null,
              "At "
                  + percent(c.chosen().rate(), format)
                  + ": "
                  + ChartFormatting.value(c.chosen().npv(), format));
    }
    switch (c.breakEven()) {
      case CROSSES -> {
        int x = (int) Math.round(rates.x(c.irr()));
        dot(g, x, plot.y(0), DISCOUNTED);
        callout(
            g, x + 14, plot.y(0) - 14, first, "Break-even (IRR): " + percent(c.irr(), format));
      }
      case NOT_SHOWN -> {
        // The file states this rate, but its points show no crossing there, so no dot on the line.
        int x = (int) Math.round(rates.x(c.irr()));
        g.setColor(DISCOUNTED);
        g.setStroke(DOTTED);
        g.drawLine(x, plot.top, x, plot.bottom());
        callout(
            g, x + 14, plot.top + 18, first,
            "Supplied break-even rate (IRR): " + percent(c.irr(), format));
      }
      case NONE, OUTSIDE -> {}
    }
  }

  static String percent(BigDecimal rate, DecimalFormat format) {
    return ChartFormatting.value(rate.movePointRight(2), format) + "%";
  }

  /** Text beside a point. It moves up when it would cover the text in {@code taken}. */
  private static Rectangle callout(Graphics2D g, int x, int y, Rectangle taken, String text) {
    g.setFont(bold(12.5f));
    int w = g.getFontMetrics().stringWidth(text);
    int tx = Math.max(4, Math.min(x, WIDTH - w - 20));
    var box = new Rectangle(tx - 3, y - 13, w + 6, 18);
    if (taken != null && box.intersects(taken))
      box.y = taken.y - 22 > 0 ? taken.y - 22 : taken.y + 22;
    g.setColor(PANEL_BG);
    g.fill(box);
    g.setColor(INK);
    g.drawString(text, tx, box.y + 13);
    return box;
  }

  // ---------------------------------------------------------------------------
  // Variant timeline
  // ---------------------------------------------------------------------------

  private static List<String> timeline(CashChart.Timeline c) {
    var spans = c.lanes().stream().flatMap(l -> l.spans().stream()).toList();
    LocalDate from =
        spans.stream().map(CashChart.Timeline.Span::start).min(Comparator.naturalOrder()).get();
    LocalDate to =
        spans.stream().map(CashChart.Timeline.Span::end).max(Comparator.naturalOrder()).get();
    int left = 250, width = WIDTH - left - 50;
    // Each variant has a number, for blocks that are too narrow for its name.
    var numbers = new LinkedHashMap<String, Integer>();
    var names = new ArrayList<String>();
    var text = metrics(regular(11.5f));
    boolean narrow = false;
    double days = Math.max(1, ChronoUnit.DAYS.between(from, to));
    for (var s : spans) {
      if (numbers.putIfAbsent(s.key(), numbers.size() + 1) == null) names.add(s.variant());
      double w = width * ChronoUnit.DAYS.between(s.start(), s.end()) / days;
      narrow |= !whole(text, s.variant(), (int) w - 12);
    }
    var legend = narrow ? legend(text, names, WIDTH - 40) : List.<String>of();
    var out = new ArrayList<String>();
    for (int[] page : pages(c.lanes().size(), LANES_PER_IMAGE))
      out.add(
          lanes(c.lanes().subList(page[0], page[1]), from, to, left, width, numbers, narrow, legend));
    return out;
  }

  /** Whether a name fits in a block on two lines without being cut. */
  private static boolean whole(FontMetrics fm, String name, int room) {
    return room > 0 && !wrap(fm, name, room, 2).getLast().endsWith("…");
  }

  private static List<String> legend(FontMetrics fm, List<String> names, int width) {
    var lines = new ArrayList<String>();
    var line = new StringBuilder();
    for (int i = 0; i < Math.min(names.size(), MAX_LEGEND); i++) {
      String entry = (i + 1) + " " + fit(fm, names.get(i), width - 60);
      if (!line.isEmpty() && fm.stringWidth(line + "     " + entry) > width) {
        lines.add(line.toString());
        line.setLength(0);
      }
      line.append(line.isEmpty() ? "" : "     ").append(entry);
    }
    if (names.size() > MAX_LEGEND) line.append("     The table names the other variants.");
    lines.add(line.toString());
    return lines;
  }

  private static String lanes(
      List<CashChart.Timeline.Lane> lanes,
      LocalDate from,
      LocalDate to,
      int left,
      int width,
      Map<String, Integer> numbers,
      boolean narrow,
      List<String> legend) {
    int laneH = 64, top = 24, bottom = top + lanes.size() * laneH;
    var plot = new Plot(left, top, width, lanes.size() * laneH, null);
    return image(
        bottom + 46 + legend.size() * 18 + (legend.isEmpty() ? 0 : 10),
        g -> {
          var edges = new TreeSet<LocalDate>();
          for (int i = 0; i < lanes.size(); i++) {
            var lane = lanes.get(i);
            int y = top + i * laneH;
            g.setColor(INK);
            g.setFont(bold(12f));
            var name = wrap(g.getFontMetrics(), lane.name(), left - 36, 3);
            for (int n = 0; n < name.size(); n++)
              g.drawString(name.get(n), 16, y + laneH / 2 + 4 + n * 16 - (name.size() - 1) * 8);
            for (var s : lane.spans()) {
              edges.add(s.start());
              edges.add(s.end());
              block(g, s, x(plot, from, to, s.start()), x(plot, from, to, s.end()), y, laneH,
                  numbers.get(s.key()), narrow);
            }
          }
          int free = Integer.MIN_VALUE;
          g.setFont(regular(11.5f));
          for (var d : edges) {
            int at = x(plot, from, to, d);
            g.setColor(AXIS);
            g.setStroke(new BasicStroke(1f));
            g.drawLine(at, bottom, at, bottom + 6);
            int half = g.getFontMetrics().stringWidth(DAY.format(d)) / 2;
            if (at - half < free) continue;
            free = at + half + 10;
            g.setColor(MUTED);
            drawCentered(g, DAY.format(d), at, bottom + 24);
          }
          g.setColor(INK);
          for (int i = 0; i < legend.size(); i++) g.drawString(legend.get(i), 16, bottom + 52 + i * 18);
        });
  }

  /** One period. However short it is, it stays at least three pixels wide. */
  private static void block(
      Graphics2D g, CashChart.Timeline.Span s, int from, int to, int y, int laneH, int number,
      boolean numbered) {
    int w = Math.max(3, to - from - 2);
    g.setColor(LANES[(number - 1) % LANES.length]);
    if (w > 12) g.fillRoundRect(from + 1, y + 8, w, laneH - 16, 6, 6);
    else g.fillRect(from + 1, y + 8, w, laneH - 16);
    g.setColor(AXIS);
    g.setStroke(new BasicStroke(1f));
    if (w <= 12) g.drawLine(from + 1, y + 8, from + 1, y + laneH - 9);
    g.setColor(INK);
    g.setFont(regular(11.5f));
    var fm = g.getFontMetrics();
    String label = numbered ? number + " " + s.variant() : s.variant();
    if (!whole(fm, label, w - 8)) label = numbered ? String.valueOf(number) : "";
    if (label.isEmpty() || fm.stringWidth(label) > w - 2 && !whole(fm, label, w - 8)) return;
    var text = wrap(fm, label, w - 8, 2);
    for (int n = 0; n < text.size(); n++)
      drawCentered(
          g, text.get(n), from + 1 + w / 2, y + laneH / 2 + 4 + n * 15 - (text.size() - 1) * 7);
  }
}
