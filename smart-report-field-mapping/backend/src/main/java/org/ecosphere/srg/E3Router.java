package org.ecosphere.srg;

import static org.ecosphere.srg.E3Plan.*;
import static org.ecosphere.srg.E3Text.*;

import java.awt.geom.Line2D;
import java.util.*;

/** Leads the exchanges: which edge each one leaves from, where on that edge, and around what. */
final class E3Router {
  private final Map<String, Box> boxes;
  private final List<Line> lines;

  E3Router(E3Plan plan) {
    boxes = plan.boxes;
    lines = plan.lines;
  }

  /** Picks the edge each exchange leaves from, given where the boxes stand. */
  void route() {
    for (var l : lines) {
      if (l.inside) continue;
      Box a = l.a.box, b = l.b.box;
      double across = Math.max(b.x - a.right(), a.x - b.right());
      double down = Math.max(b.y - a.bottom(), a.y - b.bottom());
      boolean flat = across >= 30 || across >= down;
      l.route = blocked(a, b) ? Route.AROUND : Route.DIRECT;
      if (l.route == Route.AROUND) {
        // Over the top of what stands between, or past the side of a column.
        Side s = flat ? Side.TOP : (a.cx() + b.cx()) / 2 < WIDTH / 2.0 ? Side.LEFT : Side.RIGHT;
        l.a.side = l.b.side = s;
      } else if (flat) {
        l.a.side = a.cx() <= b.cx() ? Side.RIGHT : Side.LEFT;
        l.b.side = a.cx() <= b.cx() ? Side.LEFT : Side.RIGHT;
      } else {
        l.a.side = a.cy() <= b.cy() ? Side.BOTTOM : Side.TOP;
        l.b.side = a.cy() <= b.cy() ? Side.TOP : Side.BOTTOM;
      }
    }
    // Activities follow their partners: those that deal upwards first, downwards last.
    for (var b : boxes.values()) {
      var rank = new HashMap<Block, Double>();
      for (var k : b.blocks) {
        double sum = 0;
        for (var e : k.ends)
          sum += e.side == Side.TOP ? -1e6 : e.side == Side.BOTTOM ? 1e6 : e.partner();
        rank.put(k, k.ends.isEmpty() ? (k.marks.isEmpty() ? 2e6 : b.cy()) : sum / k.ends.size());
      }
      b.blocks.sort(Comparator.comparingDouble(rank::get));
    }
  }

  private boolean blocked(Box a, Box b) {
    var line = new Line2D.Double(a.cx(), a.cy(), b.cx(), b.cy());
    for (var o : boxes.values())
      if (o != a && o != b && line.intersects(o.x + 6, o.y + 6, o.w - 12, Math.max(1, o.h - 12)))
        return true;
    return false;
  }

  /** Puts every interface on its edge, level with its partner where there is room. */
  void place() {
    for (var b : boxes.values()) for (var s : Side.values()) spread(b, s, false);
    var tall = new ArrayList<>(boxes.values());
    tall.sort(Comparator.comparingDouble((Box b) -> -b.h));
    for (int pass = 0; pass < 2; pass++)
      for (var b : tall) for (var s : Side.values()) spread(b, s, true);
  }

  private void spread(Box b, Side s, boolean level) {
    if (!s.flat()) {
      var ends = new ArrayList<End>();
      b.blocks.forEach(k -> ends.addAll(k.on(s)));
      double lo = s == Side.TOP ? b.right() - 16 - length(ends) : b.x + 16;
      row(ends, lo, b.right() - 16, level);
      return;
    }
    if (loose(b)) {
      row(b.blocks.stream().flatMap(k -> k.on(s).stream()).toList(), b.y + b.header, b.bottom() - 8, level);
      return;
    }
    for (var k : b.blocks) row(k.on(s), k.top + k.head, k.top + k.h - 4, level);
  }

  private static void row(List<End> all, double lo, double hi, boolean level) {
    if (all.isEmpty()) return;
    var ends = new ArrayList<>(all);
    ends.sort(
        Comparator.comparingDouble(
            (End e) -> level && e.line.route == Route.DIRECT ? e.other().at : e.partner()));
    double used = ends.stream().mapToDouble(e -> e.line.span() + 10).sum();
    double gap = Math.max(0, hi - lo - used) / ends.size(), at = lo;
    for (var e : ends) {
      double size = e.line.span() + 10 + (level ? 0 : gap);
      if (!level) e.at = at + size / 2;
      at += size;
    }
    if (!level) return;
    // Take the partner's level, then push apart what overlaps, first down and then back up.
    for (var e : ends) if (e.line.route == Route.DIRECT) e.at = e.other().at;
    double edge = lo;
    for (var e : ends) {
      double half = (e.line.span() + 10) / 2;
      e.at = Math.max(e.at, edge + half);
      edge = e.at + half;
    }
    edge = Math.max(hi, lo + used);
    for (int i = ends.size(); i-- > 0; ) {
      var e = ends.get(i);
      double half = (e.line.span() + 10) / 2;
      e.at = Math.min(e.at, edge - half);
      edge = e.at - half;
    }
  }

  /** Gives each exchange that goes around other boxes its own lane outside them. */
  void lanes() {
    double top = 34, left = 30, right = 30;
    var around = new ArrayList<>(lines.stream().filter(l -> l.route == Route.AROUND && !l.inside).toList());
    around.sort(Comparator.comparingDouble(l -> Math.abs(l.a.at - l.b.at)));
    for (var l : around) {
      double lo = Math.min(l.a.box.x, l.b.box.x), hi = Math.max(l.a.box.right(), l.b.box.right());
      double min = Double.MAX_VALUE, west = Double.MAX_VALUE, east = -Double.MAX_VALUE;
      for (var b : boxes.values()) {
        if (b.right() >= lo && b.x <= hi) min = Math.min(min, b.y);
        west = Math.min(west, b.x);
        east = Math.max(east, b.right());
      }
      double half = l.span() / 2;
      switch (l.a.side) {
        case LEFT -> {
          l.lane = west - left - half;
          left += l.span() + 24;
        }
        case RIGHT -> {
          l.lane = east + right + half;
          right += l.span() + 24;
        }
        default -> {
          l.lane = min - top - half;
          top += l.span() + 8;
        }
      }
    }
  }
}
