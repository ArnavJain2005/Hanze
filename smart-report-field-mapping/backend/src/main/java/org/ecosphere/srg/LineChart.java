package org.ecosphere.srg;

import static org.ecosphere.srg.ChartTheme.*;

import java.awt.*;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.List;

/**
 * Lines over named periods. More than {@link ChartTheme#COLORS} lines continue in further images
 * with the same scale. A missing figure leaves a gap and is never drawn as zero.
 */
final class LineChart {
  private static final int LEFT = 112, RIGHT = WIDTH - 38, TOP = 30, PLOT = 300;

  private LineChart() {}

  static List<String> draw(
      List<String> periods, List<Visuals.SeriesData> series, String unit, DecimalFormat style) {
    double low = 0, high = 0;
    for (var s : series)
      for (double v : s.values())
        if (!Double.isNaN(v)) {
          low = Math.min(low, v);
          high = Math.max(high, v);
        }
    var axis = ChartFormatting.axis(low, high, 6, style);
    var out = new ArrayList<String>();
    for (int[] page : pages(series.size(), COLORS))
      out.add(one(periods, series.subList(page[0], page[1]), unit, axis));
    return out;
  }

  private static String one(
      List<String> periods, List<Visuals.SeriesData> series, String unit, ChartFormatting.Axis axis) {
    var legend = new Legend(series.stream().map(Visuals.SeriesData::name).toList(), RIGHT - LEFT);
    int bottom = TOP + PLOT;
    return image(
        bottom + 44 + legend.height + 10,
        g -> {
          grid(g, axis, LEFT, RIGHT, TOP, PLOT, unit);
          periodLabels(g, periods, bottom + 22);
          for (int s = 0; s < series.size(); s++) line(g, series.get(s).values(), color(s), axis);
          legend.paint(g, LEFT, bottom + 44);
        });
  }

  /** Plot background, gridlines with their labels, the zero line and the unit. */
  static void grid(
      Graphics2D g, ChartFormatting.Axis axis, int left, int right, int top, int height, String unit) {
    g.setColor(PANEL_BG);
    g.fillRect(left, top, right - left, height);
    g.setFont(regular(11.5f));
    for (var tick : axis.ticks()) {
      int y = axis.y(tick.at(), top, height);
      boolean zero = tick.at() == 0;
      g.setColor(zero ? AXIS : GRID);
      g.setStroke(new BasicStroke(zero ? 1.5f : 1f));
      g.drawLine(left, y, right, y);
      g.setColor(MUTED);
      drawRight(g, tick.label(), left - 10, y + 4);
    }
    if (unit == null || unit.isBlank()) return;
    g.setFont(bold(11f));
    g.setColor(MUTED);
    g.drawString(fit(g.getFontMetrics(), unit, left), 16, top - 12);
  }

  private static int x(int i, int n) {
    int width = RIGHT - LEFT;
    return n == 1 ? LEFT + width / 2 : LEFT + (int) Math.round((double) width * i / (n - 1));
  }

  /** As many period names as fit beside each other. The last period always has its name. */
  private static void periodLabels(Graphics2D g, List<String> periods, int y) {
    g.setFont(regular(11.5f));
    g.setColor(MUTED);
    var fm = g.getFontMetrics();
    int n = periods.size(), widest = 0;
    var names = periods.stream().map(p -> fit(fm, p, 200)).toList();
    for (String s : names) widest = Math.max(widest, fm.stringWidth(s));
    double gap = n == 1 ? RIGHT - LEFT : (double) (RIGHT - LEFT) / (n - 1);
    int step = Math.max(1, (int) Math.ceil((widest + 14) / gap));
    for (int i = n - 1; i >= 0; i -= step) {
      int half = fm.stringWidth(names.get(i)) / 2;
      drawCentered(g, names.get(i), Math.min(x(i, n), WIDTH - 6 - half), y);
    }
  }

  private static void line(Graphics2D g, double[] values, Color color, ChartFormatting.Axis axis) {
    int n = values.length;
    g.setColor(color);
    g.setStroke(new BasicStroke(2.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    for (int i = 1; i < n; i++)
      if (!Double.isNaN(values[i - 1]) && !Double.isNaN(values[i]))
        g.drawLine(
            x(i - 1, n), axis.y(values[i - 1], TOP, PLOT), x(i, n), axis.y(values[i], TOP, PLOT));
    for (int i = 0; i < n; i++) {
      if (Double.isNaN(values[i])) continue;
      int x = x(i, n), y = axis.y(values[i], TOP, PLOT);
      g.setColor(Color.WHITE);
      g.fillOval(x - 5, y - 5, 10, 10);
      g.setColor(color);
      g.setStroke(new BasicStroke(2.2f));
      g.drawOval(x - 5, y - 5, 10, 10);
    }
  }
}
