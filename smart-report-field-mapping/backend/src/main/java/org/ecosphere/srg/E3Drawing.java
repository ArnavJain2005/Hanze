package org.ecosphere.srg;

import static org.ecosphere.srg.E3Plan.*;
import static org.ecosphere.srg.E3Text.*;

import java.util.*;
import org.ecosphere.srg.E3Scene.Bounds;
import org.ecosphere.srg.E3Scene.Item;

/** Turns an arranged plan into the shapes that the screen and the printed picture share. */
final class E3Drawing {
  static final String INK = "#18302b", MUTED = "#546a63", PAPER = "#ffffff";
  static final String SERVICE = "#1c6758", MONEY = "#b06514", EDGE = "#2b5f8a";
  static final String ACTOR_FILL = "#f4f8fb", SEGMENT_FILL = "#e8f0f6", ACTIVITY_FILL = "#ffffff";
  static final String PATH = "#7a5a86", OTHER_FILL = "#f6f6f4", OTHER_EDGE = "#8a948f";

  private final E3Plan plan;
  private final E3Diagram source;
  private final Map<String, Box> boxes;
  private final List<Line> lines;
  private final Map<String, double[]> marks = new HashMap<>();
  final List<Item> items = new ArrayList<>();
  /** Where each participant, activity, exchange and mark stands, by id. */
  final Map<String, Bounds> parts = new LinkedHashMap<>();
  Bounds bounds;

  E3Drawing(E3Plan plan) {
    this.plan = plan;
    source = plan.source;
    boxes = plan.boxes;
    lines = plan.lines;
    draw();
  }

  private void draw() {
    boxes.values().forEach(this::participant);
    var tips = new ArrayList<Runnable>();
    for (var l : lines) {
      if (l.inside) internal(l, tips);
      else exchange(l, tips);
    }
    tips.forEach(Runnable::run);
    for (var b : boxes.values()) for (var k : b.blocks) markers(b, k);
    paths();
    double x0 = 0, y0 = 0, x1 = 0, y1 = 0;
    boolean first = true;
    for (var i : items) {
      double[] r = extent(i);
      x0 = first ? r[0] : Math.min(x0, r[0]);
      y0 = first ? r[1] : Math.min(y0, r[1]);
      x1 = first ? r[2] : Math.max(x1, r[2]);
      y1 = first ? r[3] : Math.max(y1, r[3]);
      first = false;
    }
    x0 -= 18;
    y0 -= 18;
    x1 += 18;
    y1 += 18;
    if (x1 - x0 < WIDTH) {
      double c = (x0 + x1) / 2;
      x0 = c - WIDTH / 2.0;
      x1 = c + WIDTH / 2.0;
    }
    bounds = new Bounds(x0, y0, x1 - x0, y1 - y0);
  }

  private static double[] extent(Item i) {
    var p = i.p();
    return switch (i.t()) {
      case "rect" -> new double[] {p[0], p[1], p[0] + p[2], p[1] + p[3]};
      case "circle" -> new double[] {p[0] - p[2], p[1] - p[2], p[0] + p[2], p[1] + p[2]};
      case "text" -> {
        double x = i.anchor().equals("end") ? p[0] - p[2] : i.anchor().equals("start") ? p[0] : p[0] - p[2] / 2;
        yield new double[] {x, p[1] - i.size(), x + p[2], p[1] + 4};
      }
      default -> {
        double[] r = {p[0], p[1], p[0], p[1]};
        for (int k = 0; k < p.length; k += 2) {
          r[0] = Math.min(r[0], p[k]);
          r[1] = Math.min(r[1], p[k + 1]);
          r[2] = Math.max(r[2], p[k]);
          r[3] = Math.max(r[3], p[k + 1]);
        }
        yield r;
      }
    };
  }

  private void participant(Box b) {
    String id = b.node.id();
    boolean other = id.equals(E3Diagram.OTHER), segment = b.node.kind().equals(E3Diagram.SEGMENT);
    String edge = other ? OTHER_EDGE : EDGE;
    if (segment)
      for (int i = 2; i > 0; i--)
        rect(id, b.x + 5 * i, b.y - 5 * i, b.w, b.h, 0, SEGMENT_FILL, edge, 1.3, 0);
    rect(id, b.x, b.y, b.w, b.h, 0, other ? OTHER_FILL : segment ? SEGMENT_FILL : ACTOR_FILL, edge, 1.6, other ? 5 : 0);
    parts.put(id, new Bounds(b.x, b.y, b.w, b.h));
    double y = b.y + 12;
    boolean left = topped(b);
    double x = left ? b.x + 12 : b.cx();
    for (var t : b.title) text(id, t, x, y += 14, 14, true, left ? "start" : "middle", INK, 3);
    if (!b.role.isEmpty()) text(id, b.role, x, y + 14, 10.5, false, left ? "start" : "middle", MUTED, 0);
    for (var k : b.blocks) {
      if (k.activity == null) continue;
      String v = k.activity.id();
      rect(v, b.x + INSET, k.top, b.w - 2 * INSET, k.h, 14, ACTIVITY_FILL, edge, 1.3, 0);
      parts.put(v, new Bounds(b.x + INSET, k.top, b.w - 2 * INSET, k.h));
      double ty = k.top + 7;
      for (var t : k.title) text(v, t, b.cx(), ty += 14, 12, false, "middle", INK, 1);
    }
  }

  private void exchange(Line l, List<Runnable> tips) {
    String id = l.x.id();
    double midX = 0, midY = 0;
    for (int i = 0; i < l.count(); i++) {
      var f = l.x.flows().get(i);
      String color = f.money() ? MONEY : SERVICE;
      double[] a = port(l.a, l.offset(i)), b = port(l.b, l.offset(i));
      double[] p;
      if (l.route == Route.DIRECT) p = new double[] {a[0], a[1], b[0], b[1]};
      else if (l.a.side == Side.TOP) {
        // Nested arcs: the outer line of one end stays the outer line of the other.
        double turn = l.a.at < l.b.at ? l.offset(i) : -l.offset(i);
        a = port(l.a, l.offset(i));
        b = port(l.b, -l.offset(i));
        double y = l.lane + turn;
        p = new double[] {a[0], a[1], a[0], y, b[0], y, b[0], b[1]};
      } else {
        double turn = (l.a.at < l.b.at) == (l.a.side == Side.LEFT) ? l.offset(i) : -l.offset(i);
        b = port(l.b, -l.offset(i));
        double x = l.lane + turn;
        p = new double[] {a[0], a[1], x, a[1], x, b[1], b[0], b[1]};
      }
      line(id, p, color, 1.8, 0);
      double[] to = f.back() ? reversed(p) : p;
      tips.add(() -> arrow(id, to, color, 1));
      boolean ends = f.back();
      double bo = l.route == Route.DIRECT ? l.offset(i) : -l.offset(i);
      inner(l.a, l.offset(i), id, color, !ends, tips);
      inner(l.b, bo, id, color, ends, tips);
      double[] c = label(l, i, p);
      midX += c[0] / l.count();
      midY += c[1] / l.count();
    }
    parts.put(id, new Bounds(midX, midY, 0, 0));
    tips.add(() -> face(l.a, l, false));
    tips.add(() -> face(l.b, l, true));
  }

  /** The point where a transfer leaves the interface on a participant's edge. */
  private static double[] port(End e, double offset) {
    double d = CAP / 2;
    return switch (e.side) {
      case LEFT -> new double[] {e.box.x - d, e.at + offset};
      case RIGHT -> new double[] {e.box.right() + d, e.at + offset};
      case TOP -> new double[] {e.at + offset, e.box.y - d};
      case BOTTOM -> new double[] {e.at + offset, e.box.bottom() + d};
    };
  }

  /** The transfer goes on from the participant's edge to the activity that takes part in it. */
  private void inner(End e, double offset, String id, String color, boolean out, List<Runnable> tips) {
    if (e.block.activity == null) return;
    double d = CAP / 2;
    double[] at = port(e, offset), p;
    p =
        switch (e.side) {
          case LEFT -> new double[] {e.box.x + d, at[1], e.box.x + INSET - d, at[1]};
          case RIGHT -> new double[] {e.box.right() - d, at[1], e.box.right() - INSET + d, at[1]};
          case TOP -> new double[] {at[0], e.box.y + d, at[0], e.block.top - d};
          case BOTTOM -> new double[] {at[0], e.box.bottom() - d, at[0], e.block.top + e.block.h + d};
        };
    line(id, p, color, 1.6, 0);
    double[] to = out ? reversed(p) : p;
    tips.add(() -> arrow(id, to, color, 0.7));
  }

  /** The value interfaces of one end: on the participant's edge, and on the activity's. */
  private void face(End e, Line l, boolean second) {
    pill(e, l, second, edge(e, false));
    if (e.block.activity != null) pill(e, l, second, edge(e, true));
  }

  private static double edge(End e, boolean activity) {
    return switch (e.side) {
      case LEFT -> e.box.x + (activity ? INSET : 0);
      case RIGHT -> e.box.right() - (activity ? INSET : 0);
      case TOP -> activity ? e.block.top : e.box.y;
      case BOTTOM -> activity ? e.block.top + e.block.h : e.box.bottom();
    };
  }

  private void pill(End e, Line l, boolean second, double edge) {
    double size = l.span() - (l.pitch > 24 ? 12 : 2);
    boolean flat = e.side.flat();
    String id = l.x.id();
    if (flat) rect(id, edge - CAP / 2, e.at - size / 2, CAP, size, CAP, PAPER, INK, 1.2, 0);
    else rect(id, e.at - size / 2, edge - CAP / 2, size, CAP, CAP, PAPER, INK, 1.2, 0);
    for (int i = 0; i < l.count(); i++) {
      var f = l.x.flows().get(i);
      double at = e.at + (second && l.route == Route.AROUND ? -l.offset(i) : l.offset(i));
      boolean out = f.back() == second;
      // Outwards points away from the box.
      double sign = (e.side == Side.RIGHT || e.side == Side.BOTTOM) == out ? 1 : -1;
      double r = 4.6;
      double[] p =
          flat
              ? new double[] {edge + sign * r, at, edge - sign * r, at - r, edge - sign * r, at + r}
              : new double[] {at, edge + sign * r, at - r, edge - sign * r, at + r, edge - sign * r};
      area(id, p, f.money() ? MONEY : SERVICE);
    }
  }

  /** An exchange between two activities of one participant, drawn along its left side. */
  private void internal(Line l, List<Runnable> tips) {
    Block a = l.a.block, b = l.b.block;
    boolean down = a.top <= b.top;
    Block up = down ? a : b, low = down ? b : a;
    double x = l.a.box.x + INSET + (l.a.box.w - 2 * INSET) * 0.3;
    double y0 = up.top + up.h, y1 = low.top;
    String id = l.x.id();
    double size = l.span() - 2;
    for (int i = 0; i < l.count(); i++) {
      var f = l.x.flows().get(i);
      String color = f.money() ? MONEY : SERVICE;
      double at = x + l.offset(i);
      double[] p = {at, y0 + CAP / 2, at, y1 - CAP / 2};
      line(id, p, color, 1.6, 0);
      double[] to = f.back() == down ? reversed(p) : p;
      tips.add(() -> arrow(id, to, color, 0.7));
      text(
          id, fit(f.label(), 10, l.a.box.w * 0.45), x + l.span() / 2 + 6,
          (y0 + y1) / 2 + 3 + (i - (l.count() - 1) / 2.0) * 12, 10, false, "start", color, 2);
    }
    parts.put(id, new Bounds(x, (y0 + y1) / 2, 0, 0));
    tips.add(
        () -> {
          for (double y : new double[] {y0, y1}) {
            rect(id, x - size / 2, y - CAP / 2, size, CAP, CAP, PAPER, INK, 1.2, 0);
            for (int i = 0; i < l.count(); i++) {
              var f = l.x.flows().get(i);
              double at = x + l.offset(i), sign = f.back() == down ? -1 : 1, r = 4.6;
              area(
                  id,
                  new double[] {at, y + sign * r, at - r, y - sign * r, at + r, y - sign * r},
                  f.money() ? MONEY : SERVICE);
            }
          }
        });
  }

  private double[] label(Line l, int i, double[] p) {
    var f = l.x.flows().get(i);
    var rows = l.labels.get(i);
    String color = f.money() ? MONEY : SERVICE, id = l.x.id();
    boolean around = l.route == Route.AROUND;
    double x = around ? (p[2] + p[4]) / 2 : (p[0] + p[2]) / 2;
    double y = around ? (p[3] + p[5]) / 2 : (p[1] + p[3]) / 2;
    boolean upright = around ? !(l.a.side == Side.TOP) : !l.a.side.flat();
    if (!upright) {
      double top = y + 4 - (rows.size() - 1) * 6.5;
      for (var r : rows) {
        text(id, r, x, top, LABEL, false, "middle", color, 4);
        top += 13;
      }
      return new double[] {x, y};
    }
    // Beside an upright line: the first half to its left, the others to its right.
    boolean left = l.count() > 1 && p[around ? 2 : 0] < (around ? l.lane : l.a.at);
    int step = l.count() > 2 ? i % 2 : 0;
    double top = y + 4 - (rows.size() - 1) * 6.5 + step * 28;
    for (var r : rows) {
      text(id, r, x + (left ? -8 : 8), top, LABEL, false, left ? "end" : "start", color, 3);
      top += 13;
    }
    return new double[] {x, y};
  }

  private void markers(Box b, Block k) {
    if (k.marks.isEmpty()) return;
    double room = (k.activity == null ? b.w : b.w - 2 * INSET) - 34;
    var columns = plan.columns(k);
    double wide = room / columns.size();
    double lo = k.top + k.head + 14, hi = Math.max(lo, k.top + k.h - 34);
    for (int c = 0; c < columns.size(); c++) {
      var column = new ArrayList<>(columns.get(c));
      var level = new HashMap<E3Diagram.Element, Double>();
      for (var m : column) {
        var e = plan.linkedEnd(m);
        level.put(m, e == null ? (lo + hi) / 2 : e.side == Side.TOP ? lo : e.side == Side.BOTTOM ? hi : e.at);
      }
      column.sort(Comparator.comparingDouble(level::get));
      double[] y = new double[column.size()];
      double edge = lo;
      for (int i = 0; i < y.length; i++) {
        y[i] = Math.max(edge, level.get(column.get(i)));
        edge = y[i] + 50;
      }
      edge = hi;
      for (int i = y.length; i-- > 0; ) {
        y[i] = Math.min(edge, y[i]);
        edge = y[i] - 50;
      }
      double x = b.cx() - room / 2 + wide * (c + 0.5);
      for (int i = 0; i < y.length; i++) marker(column.get(i), x, y[i], Math.min(wide + 24, 130));
    }
  }

  private void marker(E3Diagram.Element m, double x, double y, double room) {
    marks.put(m.id(), new double[] {x, y});
    circle(m.id(), x, y, 10, PAPER, INK, 1.4);
    if (m.kind().equals(E3Diagram.NEED)) circle(m.id(), x, y, 4.5, INK, null, 0);
    else {
      double r = 7;
      line(m.id(), new double[] {x - r, y - r, x + r, y + r}, INK, 1.4, 0);
      line(m.id(), new double[] {x - r, y + r, x + r, y - r}, INK, 1.4, 0);
    }
    double ty = y + 12;
    for (var t : wrap(m.name(), 10, false, room, 2))
      text(m.id(), t, x, ty += 11, 10, false, "middle", INK, 2);
    parts.put(m.id(), new Bounds(x - 10, y - 10, 20, 20));
  }

  /** Dotted dependency paths between needs, interfaces and boundary elements. */
  private void paths() {
    var ends = new HashMap<String, End>();
    for (var l : lines) {
      ends.put(l.x.id() + ":from", l.a);
      ends.put(l.x.id() + ":to", l.b);
    }
    var owner = new HashMap<String, Block>();
    boxes.values().forEach(b -> b.blocks.forEach(k -> k.marks.forEach(m -> owner.put(m.id(), k))));
    for (var link : source.links()) {
      End ea = ends.get(link.a()), eb = ends.get(link.b());
      Block ka = ea != null ? ea.block : owner.get(link.a());
      Block kb = eb != null ? eb.block : owner.get(link.b());
      boolean same = ka == kb;
      double[] a = ea == null ? marks.get(link.a()) : anchor(ea, same);
      double[] b = eb == null ? marks.get(link.b()) : anchor(eb, same);
      if (a == null || b == null) continue;
      double d = Math.hypot(b[0] - a[0], b[1] - a[1]);
      if (d < 1) continue;
      if (ea != null && eb != null && ea.box == eb.box && ea.side == eb.side && ea.side.flat()) {
        // Two interfaces on one edge: the path bends inwards instead of running along the edge.
        double in = a[0] + (ea.side == Side.LEFT ? 20 : -20);
        line("", new double[] {a[0], a[1], in, a[1], in, b[1], b[0], b[1]}, PATH, 1.5, 3);
        circle("", a[0], a[1], 2.6, PATH, null, 0);
        circle("", b[0], b[1], 2.6, PATH, null, 0);
        continue;
      }
      if (ea == null) a = new double[] {a[0] + (b[0] - a[0]) * 11 / d, a[1] + (b[1] - a[1]) * 11 / d};
      if (eb == null) b = new double[] {b[0] + (a[0] - b[0]) * 11 / d, b[1] + (a[1] - b[1]) * 11 / d};
      line("", new double[] {a[0], a[1], b[0], b[1]}, PATH, 1.5, 3);
      if (ea != null) circle("", a[0], a[1], 2.6, PATH, null, 0);
      if (eb != null) circle("", b[0], b[1], 2.6, PATH, null, 0);
    }
  }

  private double[] anchor(End e, boolean activity) {
    boolean deep = activity && e.block.activity != null;
    if (e.line.inside) {
      boolean above = e.block.top <= e.other().block.top;
      double x = e.box.x + INSET + (e.box.w - 2 * INSET) * 0.3;
      return new double[] {x, above ? e.block.top + e.block.h - CAP / 2 : e.block.top + CAP / 2};
    }
    double edge = edge(e, deep), d = CAP / 2 + 1;
    return switch (e.side) {
      case LEFT -> new double[] {edge + d, e.at};
      case RIGHT -> new double[] {edge - d, e.at};
      case TOP -> new double[] {e.at, edge + d};
      case BOTTOM -> new double[] {e.at, edge - d};
    };
  }

  private void arrow(String id, double[] p, String color, double scale) {
    int n = p.length;
    double x = p[n - 2], y = p[n - 1];
    double angle = Math.atan2(y - p[n - 3], x - p[n - 4]), size = 12 * scale;
    double[] out = new double[6];
    out[0] = x;
    out[1] = y;
    for (int i = 0; i < 2; i++) {
      double t = angle + (i == 0 ? 0.42 : -0.42);
      out[2 + 2 * i] = x - size * Math.cos(t);
      out[3 + 2 * i] = y - size * Math.sin(t);
    }
    area(id, out, color);
  }

  private static double[] reversed(double[] p) {
    var out = new double[p.length];
    for (int i = 0; i < p.length; i += 2) {
      out[i] = p[p.length - 2 - i];
      out[i + 1] = p[p.length - 1 - i];
    }
    return out;
  }

  private void rect(
      String id, double x, double y, double w, double h, double round, String fill, String stroke,
      double width, double dash) {
    items.add(shape("rect", id, new double[] {x, y, w, h}, fill, stroke, width, dash, round));
  }

  private void circle(String id, double x, double y, double r, String fill, String stroke, double width) {
    items.add(shape("circle", id, new double[] {x, y, r}, fill, stroke, width, 0, 0));
  }

  private void line(String id, double[] p, String stroke, double width, double dash) {
    items.add(shape("line", id, p, null, stroke, width, dash, 0));
  }

  private void area(String id, double[] p, String fill) {
    items.add(shape("area", id, p, fill, null, 0, 0, 0));
  }

  private static Item shape(
      String t, String id, double[] p, String fill, String stroke, double width, double dash,
      double round) {
    return new Item(t, id, tidy(p), fill, stroke, width, dash, round, null, 0, false, null);
  }

  /** Text on a white strip when {@code halo} is set, so that a line never runs through it. */
  private void text(
      String id, String s, double x, double y, double size, boolean bold, String anchor, String color,
      double halo) {
    if (s.isEmpty()) return;
    double w = width(s, size, bold);
    items.add(
        new Item(
            "text", id, tidy(new double[] {x, y, w}), color, halo > 2 && size < 12 ? PAPER : null,
            halo, 0, 0, s, size, bold, anchor));
  }

  private static double[] tidy(double[] p) {
    var out = new double[p.length];
    for (int i = 0; i < p.length; i++) out[i] = Math.round(p[i] * 10) / 10.0;
    return out;
  }

  private boolean topped(Box b) {
    return b.blocks.stream().anyMatch(k -> !k.on(Side.TOP).isEmpty());
  }
}
