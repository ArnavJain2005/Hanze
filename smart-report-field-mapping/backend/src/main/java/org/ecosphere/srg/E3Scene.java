package org.ecosphere.srg;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.awt.*;
import java.awt.font.FontRenderContext;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.List;

/**
 * Turns an {@link E3Diagram} into shapes, in the notation of The Value Engineers: a rectangle per
 * actor, stacked rectangles per market segment, rounded boxes for value activities, a pill-shaped
 * value interface with one triangle per value port, and one line per value transfer.
 *
 * <p>The report draws these shapes into a picture and the e3value mode draws the same shapes on
 * screen, so what the reader edits is what the report prints. Lines carry arrowheads as well as
 * port triangles, because readers who do not know e3value look for arrows.
 */
final class E3Scene {
  /**
   * One shape. {@code t} is rect, circle, line, area or text; {@code id} is the part of the
   * diagram it belongs to. {@code p} holds x, y, width, height for a rect; x, y, radius for a
   * circle; x, y, printed width for a text; and x, y pairs otherwise.
   */
  @JsonInclude(JsonInclude.Include.NON_DEFAULT)
  record Item(
      String t,
      String id,
      double[] p,
      String fill,
      String stroke,
      double width,
      double dash,
      double round,
      String text,
      double size,
      boolean bold,
      String anchor) {}

  record Bounds(double x, double y, double w, double h) {}

  static final int WIDTH = 1120;
  private static final String INK = "#18302b", MUTED = "#546a63", PAPER = "#ffffff";
  private static final String SERVICE = "#1c6758", MONEY = "#b06514", EDGE = "#2b5f8a";
  private static final String ACTOR_FILL = "#f4f8fb", SEGMENT_FILL = "#e8f0f6", ACTIVITY_FILL = "#ffffff";
  private static final String PATH = "#7a5a86", OTHER_FILL = "#f6f6f4", OTHER_EDGE = "#8a948f";
  private static final double SIDE_W = 230, HUB_W = 270, MARGIN = 24, INSET = 36, CAP = 15;
  private static final double LABEL = 11, LABEL_W = 118;
  private static final FontRenderContext FRC = new FontRenderContext(null, true, true);

  private enum Side {
    LEFT,
    RIGHT,
    TOP,
    BOTTOM;

    boolean flat() {
      return this == LEFT || this == RIGHT;
    }
  }

  private enum Route {
    DIRECT,
    AROUND
  }

  /** A participant's box while it is being arranged. */
  private static final class Box {
    final E3Diagram.Node node;
    final List<Block> blocks = new ArrayList<>();
    double x, y, w, h, header;
    boolean fixed;
    List<String> title = List.of();
    String role = "";

    Box(E3Diagram.Node node) {
      this.node = node;
    }

    double cx() {
      return x + w / 2;
    }

    double cy() {
      return y + h / 2;
    }

    double right() {
      return x + w;
    }

    double bottom() {
      return y + h;
    }
  }

  /** A value activity, or the free space of a participant for what belongs to no activity. */
  private static final class Block {
    final E3Diagram.Node activity;
    final List<E3Diagram.Element> marks = new ArrayList<>();
    final List<End> ends = new ArrayList<>();
    List<String> title = List.of();
    double top, h, head;

    Block(E3Diagram.Node activity) {
      this.activity = activity;
    }

    List<End> on(Side s) {
      return ends.stream().filter(e -> e.side == s).toList();
    }
  }

  /** One end of an exchange: a value interface on the edge of a participant. */
  private static final class End {
    final Line line;
    final Box box;
    final Block block;
    Side side = Side.RIGHT;
    double at; // y on a left or right edge, x on a top or bottom edge

    End(Line line, Box box, Block block) {
      this.line = line;
      this.box = box;
      this.block = block;
    }

    End other() {
      return line.a == this ? line.b : line.a;
    }

    double partner() {
      return side.flat() ? other().box.cy() : other().box.cx();
    }
  }

  private static final class Line {
    final E3Diagram.Exchange x;
    End a, b;
    Route route = Route.DIRECT;
    boolean inside;
    double lane;
    List<List<String>> labels = new ArrayList<>();
    double pitch;

    Line(E3Diagram.Exchange x) {
      this.x = x;
      int rows = 1;
      for (var f : x.flows()) {
        var l = wrap(f.label(), LABEL, false, LABEL_W, 2);
        labels.add(l);
        rows = Math.max(rows, l.size());
      }
      pitch = rows == 1 ? 24 : 34;
    }

    int count() {
      return x.flows().size();
    }

    double span() {
      return count() * pitch;
    }

    double offset(int i) {
      return (i - (count() - 1) / 2.0) * pitch;
    }
  }

  private final E3Diagram source;
  private final Map<String, Box> boxes = new LinkedHashMap<>();
  private final Map<String, Block> activities = new LinkedHashMap<>();
  private final List<Line> lines = new ArrayList<>();
  private final List<Item> items = new ArrayList<>();
  private final Map<String, double[]> marks = new HashMap<>();
  private final Map<String, Bounds> parts = new LinkedHashMap<>();
  private Bounds bounds;

  private E3Scene(E3Diagram d) {
    source = d;
    var byId = d.byId();
    for (var n : d.nodes()) if (n.top()) boxes.put(n.id(), new Box(n));
    boxes.values().forEach(b -> b.blocks.add(new Block(null)));
    for (var n : d.nodes())
      if (!n.top()) {
        var block = new Block(n);
        activities.put(n.id(), block);
        boxes.get(n.parent()).blocks.add(block);
      }
    for (var m : d.elements()) block(byId, m.parent()).marks.add(m);
    for (var e : d.exchanges()) {
      var line = new Line(e);
      line.a = end(line, byId, e.from());
      line.b = end(line, byId, e.to());
      line.inside = line.a.box == line.b.box;
      lines.add(line);
      if (line.inside) continue;
      line.a.block.ends.add(line.a);
      line.b.block.ends.add(line.b);
    }
    arrange();
    draw();
  }

  static E3Scene of(E3Diagram d) {
    return new E3Scene(d);
  }

  List<Item> items() {
    return List.copyOf(items);
  }

  Bounds bounds() {
    return bounds;
  }

  /** Where each participant, activity, exchange and mark stands, by id. */
  Map<String, Bounds> parts() {
    return Collections.unmodifiableMap(parts);
  }

  /** The same diagram with the position of every participant filled in. */
  E3Diagram placed() {
    var nodes =
        source.nodes().stream()
            .map(
                n -> {
                  if (!n.top()) return n;
                  var b = boxes.get(n.id());
                  return n.at(round(b.x), round(b.y), round(b.w), round(b.h));
                })
            .toList();
    return new E3Diagram(nodes, source.exchanges(), source.elements(), source.links());
  }

  private static int round(double v) {
    return (int) Math.round(v);
  }

  private Block block(Map<String, E3Diagram.Node> byId, String id) {
    return byId.get(id).top() ? boxes.get(id).blocks.getFirst() : activities.get(id);
  }

  private End end(Line line, Map<String, E3Diagram.Node> byId, String id) {
    return new End(line, boxes.get(E3Diagram.holder(byId, id)), block(byId, id));
  }

  // ---------------------------------------------------------------------------
  // Arranging
  // ---------------------------------------------------------------------------

  private void arrange() {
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
      route();
      for (var b : boxes.values()) b.h = Math.max(b.h, need(b));
      route();
      for (var b : boxes.values()) b.h = Math.max(b.h, need(b));
    }
    for (var b : boxes.values()) fill(b);
    place();
    lanes();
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
      route();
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
    route();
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

  /** Picks the edge each exchange leaves from, given where the boxes stand. */
  private void route() {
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

  private boolean topped(Box b) {
    return b.blocks.stream().anyMatch(k -> !k.on(Side.TOP).isEmpty());
  }

  /** The room for a name, which gives way to interfaces on the top edge. */
  private static double room(Box b) {
    double used = b.blocks.stream().mapToDouble(k -> length(k.on(Side.TOP))).sum();
    return Math.max(70, b.w - 24 - (used == 0 ? 0 : used + 12));
  }

  /** Interfaces of the participant itself may stand beside its activities when those have none. */
  private static boolean loose(Box b) {
    return b.blocks.stream()
        .allMatch(k -> k.activity == null ? k.marks.isEmpty() : k.ends.stream().noneMatch(e -> e.side.flat()));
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
      double inner = Math.max(sides, columns(k).stream().mapToDouble(c -> c.size() * 50).max().orElse(0));
      boolean empty = k.activity == null && inner == 0;
      k.h = empty ? (alone ? 14 : 0) : k.head + Math.max(inner, k.activity == null ? 0 : 8) + 8;
      h += k.h + (k.h == 0 ? 0 : 12);
      beside += k.h + 12;
    }
    for (var l : lines) if (l.inside && l.a.box == b) h += 34;
    return Math.max(h, 74);
  }

  private static double length(List<End> ends) {
    return ends.stream().mapToDouble(e -> e.line.span() + 10).sum();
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
      if (before != null && before.activity != null && k.activity != null && inside(before, k)) y += 34;
      if (open.contains(k)) k.h += extra;
      k.top = y;
      y += k.h + 12;
      before = k;
    }
  }

  private boolean inside(Block a, Block b) {
    return lines.stream()
        .anyMatch(
            l -> l.inside && ((l.a.block == a && l.b.block == b) || (l.a.block == b && l.b.block == a)));
  }

  /** Puts every interface on its edge, level with its partner where there is room. */
  private void place() {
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
  private void lanes() {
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

  // ---------------------------------------------------------------------------
  // Drawing
  // ---------------------------------------------------------------------------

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

  /** Needs and boundary elements, split into those that belong left and those that belong right. */
  private List<List<E3Diagram.Element>> columns(Block k) {
    var left = new ArrayList<E3Diagram.Element>();
    var right = new ArrayList<E3Diagram.Element>();
    for (var m : k.marks) {
      var e = linkedEnd(m);
      boolean toRight =
          e != null ? e.side == Side.RIGHT : k.on(Side.RIGHT).isEmpty() == left.size() > right.size();
      (toRight ? right : left).add(m);
    }
    return left.isEmpty() || right.isEmpty()
        ? List.of(k.marks.size() < 4 ? List.copyOf(k.marks) : left.isEmpty() ? right : left)
        : List.of(left, right);
  }

  private End linkedEnd(E3Diagram.Element m) {
    for (var link : source.links()) {
      if (!link.a().equals(m.id()) && !link.b().equals(m.id())) continue;
      String o = link.a().equals(m.id()) ? link.b() : link.a();
      for (var l : lines) {
        if (o.equals(l.x.id() + ":from")) return l.a;
        if (o.equals(l.x.id() + ":to")) return l.b;
      }
    }
    return null;
  }

  private void markers(Box b, Block k) {
    if (k.marks.isEmpty()) return;
    double room = (k.activity == null ? b.w : b.w - 2 * INSET) - 34;
    var columns = columns(k);
    double wide = room / columns.size();
    double lo = k.top + k.head + 14, hi = Math.max(lo, k.top + k.h - 34);
    for (int c = 0; c < columns.size(); c++) {
      var column = new ArrayList<>(columns.get(c));
      var level = new HashMap<E3Diagram.Element, Double>();
      for (var m : column) {
        var e = linkedEnd(m);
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

  // ---------------------------------------------------------------------------
  // Text
  // ---------------------------------------------------------------------------

  private static Font font(double size, boolean bold) {
    return bold ? ChartTheme.bold((float) size) : ChartTheme.regular((float) size);
  }

  static double width(String s, double size, boolean bold) {
    return font(size, bold).getStringBounds(s, FRC).getWidth();
  }

  private static String fit(String s, double size, double room) {
    if (width(s, size, false) <= room) return s;
    int n = s.length();
    while (n > 1 && width(s.substring(0, n).strip() + "…", size, false) > room) n--;
    return s.substring(0, n).strip() + "…";
  }

  private static List<String> wrap(String s, double size, boolean bold, double room, int max) {
    var out = new ArrayList<String>();
    if (s.isBlank()) return out;
    String line = "";
    for (String word : s.split(" ")) {
      String next = line.isEmpty() ? word : line + " " + word;
      if (line.isEmpty() || width(next, size, bold) <= room) line = next;
      else {
        out.add(line);
        line = word;
      }
    }
    out.add(line);
    if (out.size() > max) {
      String rest = String.join(" ", out.subList(max - 1, out.size()));
      while (out.size() >= max) out.removeLast();
      out.add(rest);
    }
    out.replaceAll(l -> width(l, size, bold) <= room ? l : cut(l, size, bold, room));
    return out;
  }

  private static String cut(String s, double size, boolean bold, double room) {
    int n = s.length();
    while (n > 1 && width(s.substring(0, n).strip() + "…", size, bold) > room) n--;
    return s.substring(0, n).strip() + "…";
  }

  // ---------------------------------------------------------------------------
  // Picture
  // ---------------------------------------------------------------------------

  /** The diagram with a legend of the signs it uses, as a picture for the HTML page and the PDF. */
  String image() {
    double legend = legend(null, 0);
    double high = bounds.h() + legend;
    // A very tall diagram gets white margins, so that it still fits on one printed page.
    double wide = Math.max(bounds.w(), high / 1.25);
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
    g.translate((wide - bounds.w()) / 2, 0);
    var base = g.getTransform();
    g.translate(-bounds.x(), -bounds.y());
    items.forEach(i -> paint(g, i));
    g.setTransform(base);
    legend(g, bounds.h());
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
    if (source.nodes().stream().anyMatch(n -> n.kind().equals(E3Diagram.ACTOR))) signs.put("actor", "Actor");
    if (source.nodes().stream().anyMatch(n -> n.kind().equals(E3Diagram.SEGMENT)))
      signs.put("segment", "Market segment");
    if (!activities.isEmpty()) signs.put("activity", "Value activity");
    if (!lines.isEmpty()) signs.put("face", "Value interface with ports");
    var flows = source.exchanges().stream().flatMap(e -> e.flows().stream()).toList();
    if (flows.stream().anyMatch(f -> !f.money())) signs.put("service", "Product or service");
    if (flows.stream().anyMatch(E3Diagram.Flow::money)) signs.put("money", "Money");
    if (source.elements().stream().anyMatch(m -> m.kind().equals(E3Diagram.NEED)))
      signs.put("need", "Customer need");
    if (source.elements().stream().anyMatch(m -> m.kind().equals(E3Diagram.BOUNDARY)))
      signs.put("boundary", "Boundary element");
    if (!source.links().isEmpty()) signs.put("path", "Dependency path");
    double x = 24, y = 24, w = bounds.w();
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
