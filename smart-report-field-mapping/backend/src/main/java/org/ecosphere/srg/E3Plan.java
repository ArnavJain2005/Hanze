package org.ecosphere.srg;

import static org.ecosphere.srg.E3Text.wrap;

import java.util.*;

/**
 * The parts of an {@link E3Diagram} with their sizes and places: a box per participant, a block per
 * value activity and two ends per exchange. {@link E3Arranger} and {@link E3Router} fill in the
 * places, {@link E3Drawing} reads them.
 */
final class E3Plan {
  static final int WIDTH = 1120;
  static final double SIDE_W = 230, HUB_W = 270, MARGIN = 24, INSET = 36, CAP = 15;
  static final double LABEL = 11, LABEL_W = 118;

  enum Side {
    LEFT,
    RIGHT,
    TOP,
    BOTTOM;

    boolean flat() {
      return this == LEFT || this == RIGHT;
    }
  }

  enum Route {
    DIRECT,
    AROUND
  }

  /** A participant's box while it is being arranged. */
  static final class Box {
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
  static final class Block {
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
  static final class End {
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

  static final class Line {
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

  final E3Diagram source;
  final Map<String, Box> boxes = new LinkedHashMap<>();
  final Map<String, Block> activities = new LinkedHashMap<>();
  final List<Line> lines = new ArrayList<>();

  E3Plan(E3Diagram d) {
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

  /** Interfaces of the participant itself may stand beside its activities when those have none. */
  static boolean loose(Box b) {
    return b.blocks.stream()
        .allMatch(k -> k.activity == null ? k.marks.isEmpty() : k.ends.stream().noneMatch(e -> e.side.flat()));
  }

  static double length(List<End> ends) {
    return ends.stream().mapToDouble(e -> e.line.span() + 10).sum();
  }

  boolean inside(Block a, Block b) {
    return lines.stream()
        .anyMatch(
            l -> l.inside && ((l.a.block == a && l.b.block == b) || (l.a.block == b && l.b.block == a)));
  }

  /** Needs and boundary elements, split into those that belong left and those that belong right. */
  List<List<E3Diagram.Element>> columns(Block k) {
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

  End linkedEnd(E3Diagram.Element m) {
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
}
