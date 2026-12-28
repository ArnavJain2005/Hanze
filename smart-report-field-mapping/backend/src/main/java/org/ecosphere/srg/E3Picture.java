package org.ecosphere.srg;

import static org.ecosphere.srg.E3Drawing.*;
import static org.ecosphere.srg.E3Plan.WIDTH;
import static org.ecosphere.srg.E3Text.*;

import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.util.LinkedHashMap;
import java.util.List;
import org.ecosphere.srg.E3Scene.Item;

/** Paints the shapes of a diagram, with a legend of the signs it uses, for HTML and PDF. */
final class E3Picture {
  private final E3Plan plan;
  private final E3Drawing drawing;

  E3Picture(E3Plan plan, E3Drawing drawing) {
    this.plan = plan;
    this.drawing = drawing;
  }

  /** The diagram with a legend of the signs it uses, as a picture for the HTML page and the PDF. */
  String image() {
    double legend = legend(null, 0);
    double high = drawing.bounds.h() + legend;
    // A very tall diagram gets white margins, so that it still fits on one printed page.
    double wide = Math.max(drawing.bounds.w(), high / 1.25);
    double scale = 2.0 * WIDTH / wide;
    var img =
        new BufferedImage(
            (int) Math.ceil(wide * scale),
            (int) Math.ceil(high * scale),
            BufferedImage.TYPE_INT_RGB);
    var g = ChartTheme.createGraphics(img);
    g.setColor(Color.WHITE);
    g.fillRect(0, 0, img.getWidth(), img.getHeight());
    g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    g.scale(scale, scale);
    g.translate((wide - drawing.bounds.w()) / 2, 0);
    var base = g.getTransform();
    g.translate(-drawing.bounds.x(), -drawing.bounds.y());
    drawing.items.forEach(i -> paint(g, i));
    g.setTransform(base);
    legend(g, drawing.bounds.h());
    g.dispose();
    return ChartTheme.toDataUri(img);
  }

  private static void paint(Graphics2D g, Item i) {
    var p = i.p();
    if (i.t().equals("text")) {
      g.setFont(font(i.size(), i.bold()));
      double x = i.anchor().equals("end") ? p[0] - p[2] : i.anchor().equals("start") ? p[0] : p[0] - p[2] / 2;
      if (i.stroke() != null) {
        g.setColor(Color.decode(i.stroke()));
        g.fill(new Rectangle2D.Double(x - i.width(), p[1] - i.size() + 1, p[2] + 2 * i.width(), i.size() + 3));
      }
      g.setColor(Color.decode(i.fill()));
      g.drawString(i.text(), (float) x, (float) p[1]);
      return;
    }
    Shape s =
        switch (i.t()) {
          case "rect" -> new RoundRectangle2D.Double(p[0], p[1], p[2], p[3], i.round(), i.round());
          case "circle" -> new Ellipse2D.Double(p[0] - p[2], p[1] - p[2], 2 * p[2], 2 * p[2]);
          default -> {
            var path = new Path2D.Double();
            path.moveTo(p[0], p[1]);
            for (int k = 2; k < p.length; k += 2) path.lineTo(p[k], p[k + 1]);
            if (i.t().equals("area")) path.closePath();
            yield path;
          }
        };
    if (i.fill() != null) {
      g.setColor(Color.decode(i.fill()));
      g.fill(s);
    }
    if (i.stroke() == null) return;
    g.setColor(Color.decode(i.stroke()));
    float w = (float) i.width();
    g.setStroke(
        i.dash() == 0
            ? new BasicStroke(w, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND)
            : new BasicStroke(
                w, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 10, new float[] {(float) i.dash()}, 0));
    g.draw(s);
  }

  /** Draws the legend below the diagram and returns its height; without graphics it only measures. */
  private double legend(Graphics2D g, double top) {
    var signs = new LinkedHashMap<String, String>();
    if (plan.source.nodes().stream().anyMatch(n -> n.kind().equals(E3Diagram.ACTOR))) signs.put("actor", "Actor");
    if (plan.source.nodes().stream().anyMatch(n -> n.kind().equals(E3Diagram.SEGMENT)))
      signs.put("segment", "Market segment");
    if (!plan.activities.isEmpty()) signs.put("activity", "Value activity");
    if (!plan.lines.isEmpty()) signs.put("face", "Value interface with ports");
    var flows = plan.source.exchanges().stream().flatMap(e -> e.flows().stream()).toList();
    if (flows.stream().anyMatch(f -> !f.money())) signs.put("service", "Product or service");
    if (flows.stream().anyMatch(E3Diagram.Flow::money)) signs.put("money", "Money");
    if (plan.source.elements().stream().anyMatch(m -> m.kind().equals(E3Diagram.NEED)))
      signs.put("need", "Customer need");
    if (plan.source.elements().stream().anyMatch(m -> m.kind().equals(E3Diagram.BOUNDARY)))
      signs.put("boundary", "Boundary element");
    if (!plan.source.links().isEmpty()) signs.put("path", "Dependency path");
    double x = 24, y = 24, w = drawing.bounds.w();
    if (g != null) {
      g.setColor(new Color(224, 230, 227));
      g.fill(new Rectangle2D.Double(24, top, w - 48, 1));
    }
    for (var e : signs.entrySet()) {
      double size = 38 + width(e.getValue(), 11, false) + 22;
      if (x + size > w - 10 && x > 24) {
        x = 24;
        y += 24;
      }
      if (g != null) sign(e.getKey(), x, top + y).forEach(i -> paint(g, i));
      if (g != null)
        paint(
            g,
            new Item(
                "text", "", new double[] {x + 36, top + y + 4, 0}, MUTED, null, 0, 0, 0, e.getValue(), 11,
                false, "start"));
      x += size;
    }
    return y + 18;
  }

  private static List<Item> sign(String key, double x, double y) {
    double c = x + 14;
    return switch (key) {
      case "actor" -> List.of(sample("rect", ACTOR_FILL, EDGE, 0, 0, x + 1, y - 7, 26, 14));
      case "segment" ->
          List.of(
              sample("rect", SEGMENT_FILL, EDGE, 0, 0, x + 5, y - 9, 24, 13),
              sample("rect", SEGMENT_FILL, EDGE, 0, 0, x + 1, y - 5, 24, 13));
      case "activity" -> List.of(sample("rect", ACTIVITY_FILL, EDGE, 0, 9, x + 1, y - 7, 26, 14));
      case "face" ->
          List.of(
              sample("rect", PAPER, INK, 0, 12, x + 8, y - 10, 12, 20),
              sample("area", SERVICE, null, 0, 0, c + 3.5, y - 4, c - 3.5, y - 8, c - 3.5, y),
              sample("area", MONEY, null, 0, 0, c - 3.5, y + 4, c + 3.5, y, c + 3.5, y + 8));
      case "service", "money" -> {
        String color = key.equals("money") ? MONEY : SERVICE;
        yield List.of(
            sample("line", null, color, 0, 0, x, y, x + 24, y),
            sample("area", color, null, 0, 0, x + 29, y, x + 19, y - 4.5, x + 19, y + 4.5));
      }
      case "need" ->
          List.of(
              sample("circle", PAPER, INK, 0, 0, c, y, 9), sample("circle", INK, null, 0, 0, c, y, 4));
      case "boundary" ->
          List.of(
              sample("circle", PAPER, INK, 0, 0, c, y, 9),
              sample("line", null, INK, 0, 0, c - 6, y - 6, c + 6, y + 6),
              sample("line", null, INK, 0, 0, c - 6, y + 6, c + 6, y - 6));
      default -> List.of(sample("line", null, PATH, 3, 0, x, y, x + 28, y));
    };
  }

  private static Item sample(
      String t, String fill, String stroke, double dash, double round, double... p) {
    return new Item(t, "", p, fill, stroke, 1.4, dash, round, null, 0, false, null);
  }
}
