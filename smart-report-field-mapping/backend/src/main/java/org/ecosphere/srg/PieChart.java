package org.ecosphere.srg;

import static org.ecosphere.srg.ChartTheme.*;

import java.awt.*;
import java.awt.geom.*;
import java.util.List;

/** Draws one whole and its parts. {@link PiePlanner} decides which figures may form a whole. */
final class PieChart {
  private PieChart() {}

  /** Neighbouring slices, including the last and the first, stay apart for colour-blind readers. */
  private static final Color[] SLICES = {
    color(1), color(0), color(4), color(3), color(2), color(5)
  };

  /**
   * Slices run clockwise from the top in table order. Numbers link each slice to its row in the
   * list, so the chart also works without colour. The list shows the file's own amounts and never a
   * calculated percentage.
   */
  static String draw(List<Visuals.BarItem> parts, String unit, String total) {
    int rowH = 54, d = 330, top = 22;
    int rows = parts.size() + (total.isEmpty() ? 0 : 1);
    int height = Math.max(d + 2 * top, rows * rowH + 2 * top);
    return image(height, g -> paint(g, height, d, rowH, rows, parts, unit, total));
  }

  private static void paint(
      Graphics2D g,
      int height,
      int d,
      int rowH,
      int rows,
      List<Visuals.BarItem> parts,
      String unit,
      String total) {
    double sum = parts.stream().mapToDouble(Visuals.BarItem::value).sum();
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
        drawCentered(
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
      drawCentered(g, String.valueOf(i + 1), left + 17, mid + 7);
      g.setColor(INK);
      g.setFont(regular(20f));
      String amount = ChartFormatting.withUnit(parts.get(i).formatted(), unit);
      int room = right - left - 70 - g.getFontMetrics(bold(20f)).stringWidth(amount);
      g.drawString(fit(g.getFontMetrics(), parts.get(i).label(), room), left + 48, mid + 7);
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
      drawRight(g, ChartFormatting.withUnit(total, unit), right, mid + 7);
    }
  }
}
