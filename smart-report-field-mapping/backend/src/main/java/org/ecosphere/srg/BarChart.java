package org.ecosphere.srg;

import static org.ecosphere.srg.ChartTheme.*;

import java.awt.*;
import java.awt.geom.AffineTransform;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.List;

/**
 * Bars on a scale that includes zero. A figure of exactly zero has no bar, only its label. A
 * figure too small to see keeps a hairline, and a missing figure is marked "n/a".
 */
final class BarChart {
  /** Named groups of bars. A null amount is a missing figure. */
  record Group(String name, List<BigDecimal> amounts) {}

  private static final int LEFT = 112, RIGHT = WIDTH - 36, PLOT = 290;
  private static final int BAR_GAP = 6;

  /** The zero line covers one pixel on each side, so this is the least that stays visible. */
  private static final int HAIRLINE = 3;

  private BarChart() {}

  // ---------------------------------------------------------------------------
  // Upright bars in groups
  // ---------------------------------------------------------------------------

  /**
   * One group per category, one colour per series. Labels and names are measured first. When they
   * would not fit on two images, the bars become narrow, their figures stay in the table, and the
   * names are written at an angle.
   */
  static List<String> grouped(
      List<String> categories, List<Group> series, String unit, DecimalFormat style) {
    double low = 0, high = 0;
    int widest = 0;
    var fm = metrics(regular(10.5f));
    for (var s : series)
      for (var v : s.amounts()) {
        if (v == null) continue;
        low = Math.min(low, v.doubleValue());
        high = Math.max(high, v.doubleValue());
        widest = Math.max(widest, fm.stringWidth(ChartFormatting.compact(v, style)));
      }
    var axis = ChartFormatting.axis(low, high, 6, style);
    int width = RIGHT - LEFT, bar = Math.max(24, widest + 4);
    int labelled = Math.max(1, width / Math.max(96, series.size() * (bar + BAR_GAP) + 18));
    boolean dense = categories.size() > 2 * labelled;
    int perImage = dense ? width / Math.max(24, series.size() * 8 + 10) : labelled;
    var out = new ArrayList<String>();
    for (int[] page : pages(categories.size(), Math.max(1, perImage)))
      out.add(group(categories, series, unit, style, axis, page[0], page[1], dense, bar));
    return out;
  }

  private static String group(
      List<String> categories,
      List<Group> series,
      String unit,
      DecimalFormat style,
      ChartFormatting.Axis axis,
      int from,
      int to,
      boolean dense,
      int minimumBar) {
    var legend = new Legend(series.stream().map(Group::name).toList(), RIGHT - LEFT);
    int top = 18 + legend.height + 26, bottom = top + PLOT, count = to - from;
    double slot = (double) (RIGHT - LEFT) / count;
    var names = metrics(bold(11.5f));
    int slanted = 0;
    if (dense)
      for (String c : categories.subList(from, to))
        slanted = Math.max(slanted, names.stringWidth(fit(names, c, 190)));
    int below = dense ? 26 + (int) (slanted * Math.sin(ANGLE)) : 74;
    return image(
        bottom + below,
        g -> {
          legend.paint(g, LEFT, 14);
          LineChart.grid(g, axis, LEFT, RIGHT, top, PLOT, unit);
          int zero = axis.y(0, top, PLOT), n = series.size();
          double gap = dense ? 1 : BAR_GAP;
          double groupW = dense ? slot * 0.8 : Math.min(slot - 12, Math.max(n * 58.0, n * (minimumBar + gap)));
          double barW = (groupW - (n - 1) * gap) / n;
          for (int c = from; c < to; c++) {
            double start = LEFT + (c - from) * slot + (slot - groupW) / 2;
            int center = (int) Math.round(LEFT + (c - from + 0.5) * slot);
            for (int s = 0; s < n; s++) {
              var v = series.get(s).amounts().get(c);
              int x = (int) Math.round(start + s * (barW + gap));
              int w = Math.max(1, (int) Math.round(barW)), middle = x + w / 2;
              g.setFont(regular(10.5f));
              if (v == null) {
                g.setColor(MUTED);
                if (!dense) drawCentered(g, "n/a", middle, zero - 5);
                continue;
              }
              int y = axis.y(v.doubleValue(), top, PLOT);
              if (v.signum() != 0) {
                int h = Math.max(HAIRLINE, Math.abs(y - zero));
                g.setColor(color(s));
                g.fillRect(x, v.signum() > 0 ? zero - h : zero, w, h);
              }
              if (dense) continue;
              g.setColor(INK);
              drawCentered(
                  g, ChartFormatting.compact(v, style), middle, v.signum() >= 0 ? y - 5 : y + 13);
            }
            g.setColor(INK);
            g.setFont(bold(11.5f));
            if (dense) slanted(g, fit(g.getFontMetrics(), categories.get(c), 190), center, bottom + 16);
            else {
              int ly = bottom + 22;
              for (String line : wrap(g.getFontMetrics(), categories.get(c), (int) slot - 12, 3)) {
                drawCentered(g, line, center, ly);
                ly += 15;
              }
            }
          }
          g.setColor(AXIS);
          g.setStroke(new BasicStroke(1.6f));
          g.drawLine(LEFT, zero, RIGHT, zero);
        });
  }

  private static final double ANGLE = Math.toRadians(48);

  private static void slanted(Graphics2D g, String text, int right, int top) {
    var before = g.getTransform();
    var turned = new AffineTransform(before);
    turned.translate(right + 4, top);
    turned.rotate(-ANGLE);
    g.setTransform(turned);
    g.drawString(text, -g.getFontMetrics().stringWidth(text), 0);
    g.setTransform(before);
  }

  // ---------------------------------------------------------------------------
  // Lying bars, one per row
  // ---------------------------------------------------------------------------

  private static final int ROWS = 32;

  /** One row per item. Names stand left of the plot and figures beside the end of each bar. */
  static List<String> horizontal(
      List<String> names, List<BigDecimal> amounts, String unit, DecimalFormat style) {
    double low = 0, high = 0;
    for (var v : amounts) {
      low = Math.min(low, v.doubleValue());
      high = Math.max(high, v.doubleValue());
    }
    var axis = ChartFormatting.axis(low, high, 5, style);
    var out = new ArrayList<String>();
    for (int[] page : pages(names.size(), ROWS))
      out.add(
          rows(
              names.subList(page[0], page[1]), amounts.subList(page[0], page[1]), unit, style, axis));
    return out;
  }

  private static String rows(
      List<String> names,
      List<BigDecimal> amounts,
      String unit,
      DecimalFormat style,
      ChartFormatting.Axis axis) {
    int row = names.size() > 16 ? 32 : 44, top = 34, plot = names.size() * row;
    var nameFont = metrics(bold(12f));
    var valueFont = metrics(regular(11.5f));
    int nameW = 0, before = 0, after = 0;
    for (String n : names) nameW = Math.max(nameW, nameFont.stringWidth(clean(n)));
    int column = Math.max(150, Math.min(380, nameW));
    for (var v : amounts) {
      int w = valueFont.stringWidth(ChartFormatting.value(v, style)) + 14;
      if (v.signum() < 0) before = Math.max(before, w);
      else after = Math.max(after, w);
    }
    // Room for the figures on both sides keeps them off the names and inside the image.
    int left = 16 + column + 14 + before, right = WIDTH - Math.max(after, 60) - 10;
    return image(
        top + plot + 36,
        g -> {
          g.setColor(PANEL_BG);
          g.fillRect(left, top, right - left, plot);
          ticks(g, axis, left, right, top, plot);
          if (unit != null && !unit.isBlank()) {
            g.setFont(bold(11f));
            g.setColor(MUTED);
            drawRight(g, fit(g.getFontMetrics(), unit, WIDTH / 2), WIDTH - 12, top - 14);
          }
          int zero = axis.x(0, left, right - left);
          for (int i = 0; i < names.size(); i++) {
            var v = amounts.get(i);
            int middle = top + i * row + row / 2, thick = row > 40 ? 24 : 18;
            g.setFont(bold(12f));
            g.setColor(INK);
            var lines = wrap(g.getFontMetrics(), names.get(i), column, 2);
            for (int n = 0; n < lines.size(); n++)
              drawRight(
                  g, lines.get(n), 16 + column, middle + 4 + n * 14 - (lines.size() - 1) * 7);
            int end = axis.x(v.doubleValue(), left, right - left);
            if (v.signum() != 0) {
              int w = Math.max(HAIRLINE, Math.abs(end - zero));
              g.setColor(v.signum() > 0 ? TEAL : NEGATIVE);
              g.fillRoundRect(v.signum() > 0 ? zero : zero - w, middle - thick / 2, w, thick, 4, 4);
            }
            g.setFont(regular(11.5f));
            g.setColor(INK);
            String text = ChartFormatting.value(v, style);
            if (v.signum() >= 0) g.drawString(text, end + 8, middle + 4);
            else drawRight(g, text, end - 8, middle + 4);
          }
          g.setColor(AXIS);
          g.setStroke(new BasicStroke(1.6f));
          g.drawLine(zero, top, zero, top + plot);
        });
  }

  private static void ticks(
      Graphics2D g, ChartFormatting.Axis axis, int left, int right, int top, int plot) {
    g.setFont(regular(11f));
    int last = Integer.MIN_VALUE;
    for (var tick : axis.ticks()) {
      int x = axis.x(tick.at(), left, right - left);
      g.setColor(GRID);
      g.setStroke(new BasicStroke(1f));
      g.drawLine(x, top, x, top + plot);
      int half = g.getFontMetrics().stringWidth(tick.label()) / 2;
      if (last != Integer.MIN_VALUE && x - half < last + 8) continue;
      g.setColor(MUTED);
      drawCentered(g, tick.label(), x, top + plot + 20);
      last = x + half;
    }
  }
}
