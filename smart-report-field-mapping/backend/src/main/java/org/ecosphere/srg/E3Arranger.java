package org.ecosphere.srg;

import static org.ecosphere.srg.E3Plan.*;
import static org.ecosphere.srg.E3Text.*;

import java.util.*;

/**
 * Gives every participant a size and a place. A diagram without places gets columns around its
 * busiest participant; one that the author arranged keeps the places it has.
 */
final class E3Arranger {
  private final E3Plan plan;
  private final Map<String, Box> boxes;
  private final List<Line> lines;
  private final E3Router router;

  E3Arranger(E3Plan plan) {
    this.plan = plan;
    boxes = plan.boxes;
    lines = plan.lines;
    router = new E3Router(plan);
  }

  void arrange() {
    boolean automatic = boxes.values().stream().noneMatch(b -> b.node.placed());
    if (automatic) columns();
    else {
      double below = 0;
      for (var b : boxes.values())
        if (b.node.placed()) {
          b.fixed = true;
          b.x = b.node.x();
          b.y = b.node.y();
          b.w = b.node.w() == null ? SIDE_W : b.node.w();
          b.h = b.node.h() == null ? 0 : b.node.h();
          below = Math.max(below, b.y + Math.max(b.h, 90));
        }
      double x = MARGIN;
      for (var b : boxes.values())
        if (!b.fixed) {
          b.w = SIDE_W;
          b.x = x;
          b.y = below + 90;
          x += b.w + 130;
        }
      router.route();
      for (var b : boxes.values()) b.h = Math.max(b.h, need(b));
      router.route();
      for (var b : boxes.values()) b.h = Math.max(b.h, need(b));
    }
    for (var b : boxes.values()) fill(b);
    router.place();
    router.lanes();
  }

  /** The busiest participant in the middle, the others on both sides of it. */
  private void columns() {
    var all = new ArrayList<>(boxes.values());
    var links = new HashMap<Box, Integer>();
    for (var l : lines)
      if (!l.inside) {
        links.merge(l.a.box, 1, Integer::sum);
        links.merge(l.b.box, 1, Integer::sum);
      }
    if (links.isEmpty()) {
      grid(all);
      return;
    }
    var left = new ArrayList<Box>();
    var middle = new ArrayList<Box>();
    var right = new ArrayList<Box>();
    if (all.size() == 2) {
      left.add(all.get(0));
      right.add(all.get(1));
    } else {
      var hub = all.getFirst();
      for (var b : all) if (links.getOrDefault(b, 0) > links.getOrDefault(hub, 0)) hub = b;
      middle.add(hub);
      var near = new LinkedHashSet<Box>();
      for (var b : all) if (b != hub && linked(b, hub)) near.add(b);
      int l = 0, r = 0;
      for (var b : near) {
        int load = links.get(b);
        if (l <= r) {
          left.add(b);
          l += load;
        } else {
          right.add(b);
          r += load;
        }
      }
      // A participant that only deals with one at the side stands next to it.
      for (var b : all) {
        if (b == hub || near.contains(b)) continue;
        int i = at(left, b), j = at(right, b);
        if (i >= 0) left.add(i + 1, b);
        else if (j >= 0) right.add(j + 1, b);
        else (left.size() <= right.size() ? left : right).add(b);
      }
    }
    left.forEach(b -> b.w = SIDE_W);
    right.forEach(b -> b.w = SIDE_W);
    middle.forEach(b -> b.w = HUB_W);
    if (middle.isEmpty()) {
      left.forEach(b -> b.w = 330);
      right.forEach(b -> b.w = 330);
    }
    for (int pass = 0; pass < 3; pass++) {
      double tall = 0;
      for (var column : List.of(left, middle, right)) tall = Math.max(tall, stack(column, 0));
      for (var column : List.of(left, middle, right)) {
        double h = stack(column, 0);
        // A lone box grows with its neighbours, so that its exchanges run level.
        if (column.size() == 1) column.getFirst().h = Math.max(column.getFirst().h, tall);
        else stack(column, (tall - h) / 2);
      }
      left.forEach(b -> b.x = MARGIN);
      middle.forEach(b -> b.x = (WIDTH - b.w) / 2);
      right.forEach(b -> b.x = WIDTH - MARGIN - b.w);
      router.route();
      for (var b : all) b.h = need(b);
    }
    double tall = 0;
    for (var column : List.of(left, middle, right)) tall = Math.max(tall, stack(column, 0));
    for (var column : List.of(left, middle, right)) {
      double h = stack(column, 0);
      if (column.size() == 1) {
        var b = column.getFirst();
        if (b.node.name() != null && (column == middle || all.size() == 2)) b.h = Math.max(b.h, tall);
        else b.y = (tall - b.h) / 2;
      } else stack(column, (tall - h) / 2);
    }
    router.route();
  }

  private int at(List<Box> column, Box b) {
    for (int i = 0; i < column.size(); i++) if (linked(column.get(i), b)) return i;
    return -1;
  }

  private boolean linked(Box a, Box b) {
    return lines.stream()
        .anyMatch(l -> (l.a.box == a && l.b.box == b) || (l.a.box == b && l.b.box == a));
  }

  private double stack(List<Box> column, double top) {
    double y = top;
    for (int i = 0; i < column.size(); i++) {
      var b = column.get(i);
      if (b.h == 0) b.h = need(b);
      b.y = y;
      y += b.h;
      if (i + 1 < column.size()) y += linked(b, column.get(i + 1)) ? 120 : 34;
    }
    return y - top;
  }

  /** Without exchanges yet. The room between the boxes fits the ones the user may draw. */
  private void grid(List<Box> all) {
    final int ROOM = 130;
    int columns = Math.min(3, all.size());
    double w = columns == 1 ? 420 : (WIDTH - 2 * MARGIN - (columns - 1) * ROOM) / (double) columns;
    double y = 0;
    for (int i = 0; i < all.size(); i += columns) {
      var row = all.subList(i, Math.min(i + columns, all.size()));
      double h = 0;
      for (var b : row) {
        b.w = Math.min(w, 340);
        h = Math.max(h, need(b));
      }
      double left = (WIDTH - row.size() * row.getFirst().w - (row.size() - 1) * ROOM) / 2;
      for (var b : row) {
        b.x = left;
        b.y = y;
        b.h = h;
        left += b.w + ROOM;
      }
      y += h + ROOM;
    }
  }

  /** The room for a name, which gives way to interfaces on the top edge. */
  private static double room(Box b) {
    double used = b.blocks.stream().mapToDouble(k -> length(k.on(Side.TOP))).sum();
    return Math.max(70, b.w - 24 - (used == 0 ? 0 : used + 12));
  }

  /** Measures a box and returns the least height that holds its parts. */
  private double need(Box b) {
    b.title = wrap(b.node.name(), 14, true, room(b), 3);
    String role = b.node.role();
    b.role =
        role.isBlank() || role.equalsIgnoreCase("Actor") || role.equalsIgnoreCase("Market segment")
            ? ""
            : fit(role, 10.5, room(b));
    b.header = 12 + b.title.size() * 17 + (b.role.isEmpty() ? 0 : 15) + 4;
    double h = b.header;
    boolean alone = b.blocks.size() == 1, loose = loose(b);
    double beside = 0;
    var order = new ArrayList<>(b.blocks);
    order.sort(Comparator.comparing(k -> k.activity == null));
    for (var k : order) {
      double sides = Math.max(length(k.on(Side.LEFT)), length(k.on(Side.RIGHT)));
      k.head = 0;
      if (k.activity != null) {
        k.title = wrap(k.activity.name(), 12, false, b.w - 2 * INSET - 2 * CAP - 6, 3);
        k.head = 10 + k.title.size() * 15 + 2;
      }
      if (k.activity == null && loose) sides = Math.max(0, sides - beside);
      double inner = Math.max(sides, plan.columns(k).stream().mapToDouble(c -> c.size() * 50).max().orElse(0));
      boolean empty = k.activity == null && inner == 0;
      k.h = empty ? (alone ? 14 : 0) : k.head + Math.max(inner, k.activity == null ? 0 : 8) + 8;
      h += k.h + (k.h == 0 ? 0 : 12);
      beside += k.h + 12;
    }
    for (var l : lines) if (l.inside && l.a.box == b) h += 34;
    return Math.max(h, 74);
  }

  /** Shares the height of a box among its blocks. */
  private void fill(Box b) {
    double need = need(b);
    var busy = b.blocks.stream().filter(k -> k.h > 0 && !(k.ends.isEmpty() && k.marks.isEmpty())).toList();
    var open = busy.isEmpty() ? b.blocks.stream().filter(k -> k.h > 0).toList() : busy;
    double extra = open.isEmpty() ? 0 : Math.max(0, b.h - need) / open.size();
    double y = b.y + b.header;
    Block before = null;
    for (var k : b.blocks) {
      if (k.h == 0) {
        k.top = y;
        continue;
      }
      if (before != null && before.activity != null && k.activity != null && plan.inside(before, k)) y += 34;
      if (open.contains(k)) k.h += extra;
      k.top = y;
      y += k.h + 12;
      before = k;
    }
  }
}
