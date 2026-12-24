package org.ecosphere.srg;

import static org.ecosphere.srg.Visuals.*;

import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.List;

/** Draws the dated cash flow charts in the same self-contained PNG style as {@link Visuals}. */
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

  private CashCharts() {}

  static String draw(CashChart chart, DecimalFormat format) {
    return switch (chart) {
      case CashChart.Balance c -> balance(c, format);
      case CashChart.Profile c -> profile(c, format);
      case CashChart.Timeline c -> timeline(c);
      case CashChart.Groups c ->
          renderGroupedBars(
              c.categories(),
              c.series().stream()
                  .map(
                      s ->
                          new SeriesData(
                              s.name(),
                              s.values().stream()
                                  .mapToDouble(v -> v == null ? Double.NaN : v.doubleValue())
                                  .toArray(),
                              c.unit(),
                              List.of()))
                  .toList(),
              c.unit());
      case CashChart.Bars c ->
          renderHorizontalBars(
              c.bars().stream()
                  .map(
                      b ->
                          new BarItem(
                              b.label(), b.label(), b.value().doubleValue(),
                              format.format(b.value()), null))
                  .toList(),
              c.unit());
    };
  }

  /** Names every label drawn into the image, so readers and the disclosure check both see them. */
  static String alt(String title, CashChart chart) {
    var labels = new LinkedHashSet<String>();
    switch (chart) {
      case CashChart.Balance c -> labels.addAll(List.of("Nominal", "Discounted at " + c.rate()));
      case CashChart.Profile c -> labels.add("Interest rate per year");
      case CashChart.Timeline c ->
          c.lanes()
              .forEach(
                  l -> {
                    labels.add(l.name());
                    l.spans().forEach(s -> labels.add(s.variant()));
                  });
      case CashChart.Groups c -> {
        labels.addAll(c.categories());
        c.series().forEach(s -> labels.add(s.name()));
      }
      case CashChart.Bars c -> c.bars().forEach(b -> labels.add(b.label()));
    }
    return title + ". " + chart.caption() + " Labels: " + String.join("; ", labels) + ".";
  }

  /** A plot rectangle with its value range. */
  private record Plot(int left, int top, int width, int height, double min, double max) {
    static Plot of(int left, int top, int width, int height, double[] values) {
      double min = 0, max = 0;
      for (double v : values) {
        min = Math.min(min, v);
        max = Math.max(max, v);
      }
      double pad = max == min ? 1 : (max - min) * 0.08;
      if (max > 0 || max == min) max += pad;
      if (min < 0) min -= pad;
      return new Plot(left, top, width, height, min, max);
    }

    int y(double v) {
      return mapY(v, min, max, top, height);
    }

    int right() {
      return left + width;
    }

    int bottom() {
      return top + height;
    }
  }

  /** Background, round-numbered gridlines, zero line and unit. */
  private static void frame(Graphics2D g, Plot p, int ticks, String unit) {
    g.setColor(PANEL_BG);
    g.fillRect(p.left, p.top, p.width, p.height);
    double step = niceStep((p.max - p.min) / ticks);
    g.setFont(regular(11.5f));
    for (double v = Math.ceil(p.min / step) * step; v <= p.max; v += step) {
      int y = p.y(v);
      boolean zero = Math.abs(v) < step / 1000;
      g.setColor(zero ? AXIS : GRID);
      g.setStroke(new BasicStroke(zero ? 1.5f : 1f));
      g.drawLine(p.left, y, p.right(), y);
      g.setColor(MUTED);
      String tick = formatCompact(zero ? 0 : v);
      g.drawString(tick, p.left - g.getFontMetrics().stringWidth(tick) - 10, y + 4);
    }
    g.setFont(bold(11f));
    g.setColor(MUTED);
    g.drawString(unit, 16, p.top + 4);
  }

  private static double niceStep(double rough) {
    double power = Math.pow(10, Math.floor(Math.log10(rough)));
    for (double m : new double[] {1, 2, 2.5, 5}) if (rough <= m * power) return m * power;
    return 10 * power;
  }

  // ---------------------------------------------------------------------------
  // Running balance
  // ---------------------------------------------------------------------------

  private static String balance(CashChart.Balance c, DecimalFormat format) {
    int height = 640;
    var img = new BufferedImage(WIDTH, height, BufferedImage.TYPE_INT_RGB);
    var g = createGraphics(img);
    try {
      g.setColor(BG);
      g.fillRect(0, 0, WIDTH, height);
      var pts = c.points();
      double[] both = new double[pts.size() * 2], gaps = new double[pts.size()];
      for (int i = 0; i < pts.size(); i++) {
        both[2 * i] = pts.get(i).nominal().doubleValue();
        both[2 * i + 1] = pts.get(i).discounted().doubleValue();
        gaps[i] = pts.get(i).gap().doubleValue();
      }
      int left = 100, width = WIDTH - left - 170;
      var main = Plot.of(left, 78, width, 330, both);
      var low = Plot.of(left, 478, width, 104, gaps);
      LocalDate from = pts.getFirst().date(), to = pts.getLast().date();
      long days = Math.max(1, ChronoUnit.DAYS.between(from, to));

      legend(g, left, 22, "Nominal", NOMINAL, SOLID);
      legend(g, left + 130, 22, "Discounted at " + c.rate(), DISCOUNTED, DASHED);
      frame(g, main, 6, c.unit());
      frame(g, low, 2, c.unit());
      g.setFont(bold(12f));
      g.setColor(INK);
      g.drawString("Gap: nominal minus discounted", left, low.top - 12);
      dateAxis(g, main, low, from, to, days);

      int[] x = new int[pts.size()];
      for (int i = 0; i < x.length; i++)
        x[i] = x(main, from, pts.get(i).date(), days);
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

      paybacks(g, c, main, from, days);

      int last = pts.size() - 1;
      endLabels(
          g, main, x[last], both[2 * last], both[2 * last + 1],
          format.format(pts.get(last).nominal()), format.format(pts.get(last).discounted()));
      dot(g, x[last], low.y(gaps[last]), DISCOUNTED);
      g.setColor(INK);
      g.setFont(bold(12f));
      g.drawString(format.format(pts.get(last).gap()), x[last] + 14, low.y(gaps[last]) + 5);
    } finally {
      g.dispose();
    }
    return toDataUri(img);
  }

  private static int x(Plot p, LocalDate from, LocalDate day, long days) {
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

  private static void dateAxis(
      Graphics2D g, Plot main, Plot low, LocalDate from, LocalDate to, long days) {
    int months = days > 365 * 12 ? 24 : days > 365 * 3 ? 12 : days > 365 ? 3 : 1;
    int lastLabel = -1000;
    for (LocalDate d = from; !d.isAfter(to); d = d.plusMonths(months)) {
      int at = x(main, from, d, days);
      g.setColor(GRID);
      g.setStroke(new BasicStroke(1f));
      g.drawLine(at, main.top, at, main.bottom());
      g.drawLine(at, low.top, at, low.bottom());
      if (at - lastLabel < 78) continue;
      lastLabel = at;
      g.setFont(regular(11.5f));
      g.setColor(MUTED);
      drawCenteredString(g, MONTH.format(d), at, main.bottom() + 20);
      drawCenteredString(g, MONTH.format(d), at, low.bottom() + 20);
    }
  }

  private static void paybacks(
      Graphics2D g, CashChart.Balance c, Plot p, LocalDate from, long days) {
    LocalDate a = c.payback(), b = c.discountedPayback();
    if (a != null && a.equals(b)) {
      marker(g, p, x(p, from, a, days), "Both paid back " + DAY.format(a), INK, 0);
      return;
    }
    if (a != null)
      marker(g, p, x(p, from, a, days), "Nominal paid back " + DAY.format(a), NOMINAL, 0);
    if (b != null)
      marker(g, p, x(p, from, b, days), "Discounted paid back " + DAY.format(b), DISCOUNTED, 1);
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

  private static String profile(CashChart.Profile c, DecimalFormat format) {
    int height = 450;
    var img = new BufferedImage(WIDTH, height, BufferedImage.TYPE_INT_RGB);
    var g = createGraphics(img);
    try {
      g.setColor(BG);
      g.fillRect(0, 0, WIDTH, height);
      var pts = c.points();
      double[] values = pts.stream().mapToDouble(p -> p.npv().doubleValue()).toArray();
      var plot = Plot.of(100, 34, WIDTH - 150, height - 110, values);
      double min = pts.getFirst().rate().doubleValue(), max = pts.getLast().rate().doubleValue();
      frame(g, plot, 6, c.unit());
      double step = niceStep((max - min) / 10);
      g.setFont(regular(11.5f));
      g.setColor(MUTED);
      for (double r = Math.ceil(min / step) * step; r <= max + step / 1000; r += step)
        drawCenteredString(
            g, percent(BigDecimal.valueOf(r), format), at(plot, r, min, max), plot.bottom() + 20);
      drawCenteredString(
          g, "Interest rate per year", plot.left + plot.width / 2, plot.bottom() + 44);

      var path = new Path2D.Double();
      for (int i = 0; i < values.length; i++) {
        double x = plot.left + (pts.get(i).rate().doubleValue() - min) / (max - min) * plot.width;
        double y = plot.top + (plot.max - values[i]) / (plot.max - plot.min) * plot.height;
        if (i == 0) path.moveTo(x, y);
        else path.lineTo(x, y);
      }
      g.setColor(NOMINAL);
      g.setStroke(new BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      g.draw(path);

      double chosen = c.chosen().rate().doubleValue();
      if (chosen >= min && chosen <= max) {
        int x = at(plot, chosen, min, max), y = plot.y(c.chosen().npv().doubleValue());
        dot(g, x, y, NOMINAL);
        // Write on the empty side of the curve: above it when it falls, below when it rises.
        boolean falls = values[values.length - 1] <= values[0];
        callout(
            g, x + 16, falls ? y - 8 : y + 24,
            "At " + percent(c.chosen().rate(), format) + ": " + format.format(c.chosen().npv()));
      }
      if (c.irr() != null) {
        double irr = c.irr().doubleValue();
        if (irr >= min && irr <= max) {
          int x = at(plot, irr, min, max);
          dot(g, x, plot.y(0), DISCOUNTED);
          callout(g, x + 14, plot.y(0) - 14, "Break-even (IRR): " + percent(c.irr(), format));
        }
      }
    } finally {
      g.dispose();
    }
    return toDataUri(img);
  }

  private static int at(Plot p, double rate, double min, double max) {
    return mapX(rate, min, max, p.left, p.width);
  }

  private static String percent(BigDecimal rate, DecimalFormat format) {
    return format.format(rate.movePointRight(2)) + "%";
  }

  private static void callout(Graphics2D g, int x, int y, String text) {
    g.setFont(bold(12.5f));
    int w = g.getFontMetrics().stringWidth(text);
    int tx = Math.min(x, WIDTH - w - 20);
    g.setColor(PANEL_BG);
    g.fillRect(tx - 3, y - 13, w + 6, 18);
    g.setColor(INK);
    g.drawString(text, tx, y);
  }

  // ---------------------------------------------------------------------------
  // Variant timeline
  // ---------------------------------------------------------------------------

  private static String timeline(CashChart.Timeline c) {
    int left = 250, laneH = 64, top = 24, height = top + c.lanes().size() * laneH + 46;
    var img = new BufferedImage(WIDTH, height, BufferedImage.TYPE_INT_RGB);
    var g = createGraphics(img);
    try {
      g.setColor(BG);
      g.fillRect(0, 0, WIDTH, height);
      var spans = c.lanes().stream().flatMap(l -> l.spans().stream()).toList();
      LocalDate from = spans.stream().map(CashChart.Timeline.Span::start).min(naturalOrder()).get();
      LocalDate to = spans.stream().map(CashChart.Timeline.Span::end).max(naturalOrder()).get();
      long days = Math.max(1, ChronoUnit.DAYS.between(from, to));
      var plot =
          new Plot(left, top, WIDTH - left - 50, c.lanes().size() * laneH, 0, 1);
      var colors = new LinkedHashMap<String, Color>();
      for (var s : spans) colors.computeIfAbsent(s.key(), k -> LANES[colors.size() % LANES.length]);

      var edges = new TreeSet<LocalDate>();
      for (int i = 0; i < c.lanes().size(); i++) {
        var lane = c.lanes().get(i);
        int y = top + i * laneH;
        g.setColor(INK);
        g.setFont(bold(12f));
        var name = wrapText(g.getFontMetrics(), lane.name(), left - 36, 2);
        for (int n = 0; n < name.size(); n++)
          g.drawString(name.get(n), 16, y + laneH / 2 + 4 + n * 16 - (name.size() - 1) * 8);
        for (var s : lane.spans()) {
          edges.add(s.start());
          edges.add(s.end());
          int a = x(plot, from, s.start(), days) + 1, b = x(plot, from, s.end(), days) - 1;
          g.setColor(colors.get(s.key()));
          g.fillRoundRect(a, y + 8, b - a, laneH - 16, 6, 6);
          g.setColor(INK);
          g.setFont(regular(11.5f));
          var text = wrapText(g.getFontMetrics(), s.variant(), b - a - 10, 2);
          for (int n = 0; n < text.size(); n++)
            drawCenteredString(
                g, text.get(n), (a + b) / 2, y + laneH / 2 + 4 + n * 15 - (text.size() - 1) * 7);
        }
      }
      int last = -1000;
      g.setFont(regular(11.5f));
      for (var d : edges) {
        int at = x(plot, from, d, days);
        g.setColor(AXIS);
        g.setStroke(new BasicStroke(1f));
        g.drawLine(at, plot.bottom(), at, plot.bottom() + 6);
        if (at - last < 84) continue;
        last = at;
        g.setColor(MUTED);
        drawCenteredString(g, DAY.format(d), at, plot.bottom() + 24);
      }
    } finally {
      g.dispose();
    }
    return toDataUri(img);
  }

  private static Comparator<LocalDate> naturalOrder() {
    return (a, b) -> a.compareTo(b);
  }
}
