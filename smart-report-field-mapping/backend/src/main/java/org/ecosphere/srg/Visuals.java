package org.ecosphere.srg;

import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.text.DecimalFormat;
import java.util.*;
import java.util.List;
import javax.imageio.ImageIO;

/**
 * Automatic, deterministic report visualization engine.
 *
 * <p>Always produces a simple e3value diagram from the projected {@link ValueGraph} and inspects
 * only the active report blocks to select the most relevant chart(s) for the uploaded dataset.
 * Renders crisp, self-contained PNG data URIs so both sandboxed HTML previews and OpenHTMLtoPDF
 * display identical graphics without JavaScript or external resources.
 */
final class Visuals {
  record Visual(String title, String caption, String image, String alt) {}

  private record DirKey(String from, String to) {}

  record SeriesData(String name, double[] values, String unit) {}

  record BarItem(String label, double value, String formatted) {}

  static final int WIDTH = 1120;
  static final Color BG = Color.WHITE;
  static final Color PANEL_BG = new Color(247, 250, 249);
  static final Color BORDER = new Color(205, 220, 214);
  static final Color GRID = new Color(224, 234, 230);
  static final Color AXIS = new Color(128, 148, 141);
  static final Color INK = new Color(24, 48, 43);
  static final Color MUTED = new Color(84, 106, 99);
  private static final Color TEAL = new Color(28, 103, 88);
  private static final Color TEAL_DARK = new Color(17, 60, 51);
  private static final Color TEAL_SOFT = new Color(233, 243, 239);
  private static final Color SEG_BACK = new Color(218, 232, 226);
  private static final Color SEG_MID = new Color(236, 245, 241);
  private static final Color AMBER = new Color(176, 101, 20);
  private static final Color AMBER_SOFT = new Color(253, 244, 231);
  private static final Color NEGATIVE = new Color(184, 74, 57);
  private static final Color[] PALETTE = {
    new Color(28, 103, 88), // deep teal
    new Color(194, 125, 46), // warm amber
    new Color(43, 95, 138), // slate blue
    new Color(168, 72, 60), // terracotta
    new Color(108, 86, 148), // muted plum
    new Color(62, 136, 114), // sage green
    new Color(138, 104, 62), // bronze
    new Color(74, 124, 155) // steel blue
  };

  private static final Font BASE_REGULAR = loadFont("/fonts/DejaVuSans.ttf", Font.PLAIN);
  private static final Font BASE_BOLD = loadFont("/fonts/DejaVuSans-Bold.ttf", Font.BOLD);

  private Visuals() {}

  private static Font loadFont(String resource, int fallbackStyle) {
    try (var in = Visuals.class.getResourceAsStream(resource)) {
      if (in != null) return Font.createFont(Font.TRUETYPE_FONT, in);
    } catch (Exception ignored) {
    }
    return new Font(Font.SANS_SERIF, fallbackStyle, 14);
  }

  static Font regular(float size) {
    return BASE_REGULAR.deriveFont(Font.PLAIN, size);
  }

  static Font bold(float size) {
    return BASE_BOLD.deriveFont(Font.BOLD, size);
  }

  static List<Visual> build(
      ReportView view,
      Map<String, List<Table>> activeBlocks,
      List<String> blockOrder,
      DecimalFormat format) {
    var out = new ArrayList<Visual>();
    if (view.graph() != null && !view.graph().nodes().isEmpty()) {
      out.add(e3valueDiagram(view.graph()));
    }
    out.addAll(selectCharts(activeBlocks, blockOrder, format));
    // Dated results bring their own chart data; a chart appears only with its section.
    for (var chart : view.charts()) {
      if (blockOrder.contains(chart.block())) out.add(CashCharts.draw(chart, format));
    }
    return List.copyOf(out);
  }

  // ---------------------------------------------------------------------------
  // 1. Smart chart selection (inspects only active report blocks)
  // ---------------------------------------------------------------------------

  private static List<Visual> selectCharts(
      Map<String, List<Table>> activeBlocks, List<String> blockOrder, DecimalFormat format) {
    var visuals = new ArrayList<Visual>();
    if (activeBlocks.isEmpty()) return visuals;

    // A) Multi-period time-series chart when temporal series are present
    Visual timeSeries = pickTimeSeries(activeBlocks, blockOrder);
    if (timeSeries != null) visuals.add(timeSeries);

    // B) Cross-participant or financial breakdown bar chart when relevant
    if (visuals.size() < 2) {
      Visual comparison = pickComparisonChart(activeBlocks, blockOrder, format);
      if (comparison != null) visuals.add(comparison);
    }
    return visuals;
  }

  private static Visual pickTimeSeries(
      Map<String, List<Table>> activeBlocks, List<String> blockOrder) {
    for (String key : List.of("trend", "cash")) {
      if (!blockOrder.contains(key)) continue;
      var tables = activeBlocks.getOrDefault(key, List.of());
      if (tables.isEmpty()) continue;
      var t = tables.getFirst();
      if (t.columns().size() < 2 || t.rows().isEmpty()) continue;
      var series = extractSeriesFromTable(t, 8);
      if (series.isEmpty()) continue;
      String unit = series.getFirst().unit();
      String title =
          key.equals("trend")
              ? "Cumulative value trajectory"
              : "Annual net cash flow over time";
      String caption =
          series.size() == 1
              ? "Multi-period trajectory for " + series.getFirst().name() + unitSuffix(unit) + "."
              : "Multi-period comparison across "
                  + series.size()
                  + " participants"
                  + unitSuffix(unit)
                  + ".";
      String img = renderLineChart(t.columns(), series, unit);
      return new Visual(title, caption, img, title);
    }

    if (blockOrder.contains("metrics")) {
      var tables = activeBlocks.getOrDefault("metrics", List.of());
      var multi =
          tables.stream().filter(t -> t.columns().size() >= 2 && !t.rows().isEmpty()).toList();
      if (!multi.isEmpty()) {
        // Case 1: Multiple participants share a common multi-period measure & period axis
        if (multi.size() >= 2) {
          var firstPeriods = multi.getFirst().columns();
          boolean sameAxis = multi.stream().allMatch(t -> t.columns().equals(firstPeriods));
          if (sameAxis) {
            var measureBuckets = new LinkedHashMap<String, List<SeriesData>>();
            var measureLabels = new LinkedHashMap<String, String>();
            for (var t : multi) {
              for (var r : t.rows()) {
                if (r.cells().size() != firstPeriods.size()) continue;
                String unit = cellUnit(r.cells().getFirst());
                String bucketKey = r.measureKey() + "|" + unit;
                double[] vals = toDoubles(r.cells());
                if (vals == null) continue;
                measureBuckets
                    .computeIfAbsent(bucketKey, k -> new ArrayList<>())
                    .add(new SeriesData(t.title(), vals, unit));
                measureLabels.putIfAbsent(bucketKey, r.label());
              }
            }
            String bestKey = null;
            int bestCount = 1;
            for (var entry : measureBuckets.entrySet()) {
              if (entry.getValue().size() > bestCount) {
                bestCount = entry.getValue().size();
                bestKey = entry.getKey();
              }
            }
            if (bestKey != null) {
              var chosen = measureBuckets.get(bestKey);
              if (chosen.size() > 8) chosen = chosen.subList(0, 8);
              String unit = chosen.getFirst().unit();
              String label = measureLabels.get(bestKey);
              String title = label + " over time";
              String caption =
                  "Comparing "
                      + chosen.size()
                      + " participants across "
                      + firstPeriods.size()
                      + " periods"
                      + unitSuffix(unit)
                      + ".";
              return new Visual(title, caption, renderLineChart(firstPeriods, chosen, unit), title);
            }
          }
        }
        // Case 2: Single participant (or first multi-period table) with 1..6 same-unit rows
        var t = multi.getFirst();
        var grouped = groupRowsByUnit(t.rows(), t.columns().size());
        var bestUnitGroup = largestUnitGroup(grouped, 1);
        if (bestUnitGroup != null && !bestUnitGroup.isEmpty()) {
          var chosen = bestUnitGroup.size() > 6 ? bestUnitGroup.subList(0, 6) : bestUnitGroup;
          String unit = chosen.getFirst().unit();
          String title = t.title() + " trend";
          String caption =
              "Multi-period series across "
                  + t.columns().size()
                  + " periods"
                  + unitSuffix(unit)
                  + ".";
          return new Visual(title, caption, renderLineChart(t.columns(), chosen, unit), title);
        }
      }
    }
    return null;
  }

  private static Visual pickComparisonChart(
      Map<String, List<Table>> activeBlocks, List<String> blockOrder, DecimalFormat format) {
    // Case 1: VPP NPV comparison across 2+ actors
    if (blockOrder.contains("npv")) {
      var tables = activeBlocks.getOrDefault("npv", List.of());
      if (!tables.isEmpty()) {
        var t = tables.getFirst();
        if (t.rows().size() >= 2) {
          var items = new ArrayList<BarItem>();
          String unit = "";
          for (var r : t.rows()) {
            if (r.cells().isEmpty()) continue;
            var c = r.cells().getFirst();
            unit = unit.isEmpty() ? cellUnit(c) : unit;
            double v = displayDouble(c);
            if (Double.isFinite(v)) items.add(new BarItem(r.label(), v, formatCell(c, format)));
          }
          if (items.size() >= 2) {
            String title = "Full-period value by participant";
            String caption =
                "Net value comparison across selected participants" + unitSuffix(unit) + ".";
            return new Visual(title, caption, renderHorizontalBars(items, unit), title);
          }
        }
      }
    }

    // Case 2: HVAC / graph contract-period results
    if (blockOrder.contains("period")) {
      var tables = activeBlocks.getOrDefault("period", List.of());
      if (tables.size() >= 2) {
        var common = findCommonSinglePeriodMeasures(tables);
        if (!common.isEmpty()) {
          List<String> preferred = List.of("TOTAL REVENUE", "TOTAL EXPENSES", "NET VALUE");
          var chosenLabels = new ArrayList<String>();
          for (String p : preferred) if (common.containsKey(p)) chosenLabels.add(p);
          if (chosenLabels.isEmpty()) {
            for (String k : common.keySet()) {
              if (chosenLabels.size() < 3) chosenLabels.add(k);
            }
          }
          String unit = common.get(chosenLabels.getFirst());
          var sameUnitLabels =
              chosenLabels.stream().filter(l -> unit.equals(common.get(l))).toList();
          if (!sameUnitLabels.isEmpty()) {
            var actors = new ArrayList<String>();
            var series = new ArrayList<SeriesData>();
            int limit = Math.min(tables.size(), 8);
            for (int i = 0; i < limit; i++) actors.add(tables.get(i).title());
            for (String metricLabel : sameUnitLabels) {
              double[] vals = new double[limit];
              for (int i = 0; i < limit; i++) {
                vals[i] = findRowValue(tables.get(i), metricLabel);
              }
              series.add(new SeriesData(metricLabel, vals, unit));
            }
            String title = "Financial results by participant";
            String caption =
                "Grouped comparison of "
                    + String.join(", ", sameUnitLabels)
                    + " across "
                    + limit
                    + " participants"
                    + unitSuffix(unit)
                    + ".";
            return new Visual(title, caption, renderGroupedBars(actors, series, unit), title);
          }
        }
      } else if (tables.size() == 1) {
        var t = tables.getFirst();
        var items = singleColumnBarItems(t, format);
        if (items.size() >= 2) {
          String unit = t.columns().isEmpty() ? "" : t.columns().getFirst();
          String title = "Financial breakdown — " + t.title();
          String caption = "Contract-period results for " + t.title() + unitSuffix(unit) + ".";
          return new Visual(title, caption, renderHorizontalBars(items, unit), title);
        }
      }
    }

    // Case 3: Mapped / Series single-period comparison
    if (blockOrder.contains("metrics")) {
      var tables = activeBlocks.getOrDefault("metrics", List.of());
      var single =
          tables.stream().filter(t -> t.columns().size() == 1 && !t.rows().isEmpty()).toList();
      if (single.size() >= 2) {
        var buckets = new LinkedHashMap<String, List<BarItem>>();
        var bucketLabels = new LinkedHashMap<String, String>();
        var bucketUnits = new LinkedHashMap<String, String>();
        for (var t : single) {
          for (var r : t.rows()) {
            if (r.cells().size() != 1) continue;
            var c = r.cells().getFirst();
            String unit = cellUnit(c);
            String key = r.measureKey() + "|" + unit;
            double v = displayDouble(c);
            if (!Double.isFinite(v)) continue;
            buckets
                .computeIfAbsent(key, k -> new ArrayList<>())
                .add(new BarItem(t.title(), v, formatCell(c, format)));
            bucketLabels.putIfAbsent(key, r.label());
            bucketUnits.putIfAbsent(key, unit);
          }
        }
        String bestKey = null;
        int bestCount = 1;
        for (var entry : buckets.entrySet()) {
          if (entry.getValue().size() > bestCount) {
            bestCount = entry.getValue().size();
            bestKey = entry.getKey();
          }
        }
        if (bestKey != null) {
          var items = buckets.get(bestKey);
          if (items.size() > 10) items = items.subList(0, 10);
          String unit = bucketUnits.get(bestKey);
          String title = bucketLabels.get(bestKey) + " by participant";
          String caption =
              "Comparison across " + items.size() + " participants" + unitSuffix(unit) + ".";
          return new Visual(title, caption, renderHorizontalBars(items, unit), title);
        }
      } else if (single.size() == 1) {
        var t = single.getFirst();
        var items = singleColumnBarItems(t, format);
        if (items.size() >= 2) {
          String unit = cellUnit(t.rows().getFirst().cells().getFirst());
          String title = "Key figures — " + t.title();
          String caption = "Comparable figures for " + t.title() + unitSuffix(unit) + ".";
          return new Visual(title, caption, renderHorizontalBars(items, unit), title);
        }
      }
    }

    return null;
  }

  private static Map<String, String> findCommonSinglePeriodMeasures(List<Table> tables) {
    Map<String, Integer> counts = new LinkedHashMap<>();
    Map<String, String> units = new LinkedHashMap<>();
    for (var t : tables) {
      Set<String> seenInTable = new HashSet<>();
      for (var r : t.rows()) {
        if (r.cells().size() != 1) continue;
        if (!seenInTable.add(r.label())) continue;
        String u = cellUnit(r.cells().getFirst());
        counts.merge(r.label(), 1, Integer::sum);
        units.putIfAbsent(r.label(), u);
      }
    }
    var common = new LinkedHashMap<String, String>();
    for (var e : counts.entrySet()) {
      if (e.getValue() == tables.size()) common.put(e.getKey(), units.get(e.getKey()));
    }
    return common;
  }

  private static double findRowValue(Table t, String rowLabel) {
    for (var r : t.rows()) {
      if (r.label().equals(rowLabel) && !r.cells().isEmpty()) {
        return displayDouble(r.cells().getFirst());
      }
    }
    return 0.0;
  }

  private static List<BarItem> singleColumnBarItems(Table t, DecimalFormat format) {
    Map<String, List<BarItem>> byUnit = new LinkedHashMap<>();
    for (var r : t.rows()) {
      if (r.cells().size() != 1) continue;
      var c = r.cells().getFirst();
      double v = displayDouble(c);
      if (!Double.isFinite(v)) continue;
      byUnit
          .computeIfAbsent(cellUnit(c), k -> new ArrayList<>())
          .add(new BarItem(r.label(), v, formatCell(c, format)));
    }
    List<BarItem> best = List.of();
    for (var list : byUnit.values()) {
      if (list.size() > best.size()) best = list;
    }
    return best.size() > 10 ? best.subList(0, 10) : best;
  }

  private static List<SeriesData> extractSeriesFromTable(Table t, int maxSeries) {
    var out = new ArrayList<SeriesData>();
    int cols = t.columns().size();
    for (var r : t.rows()) {
      if (r.cells().size() != cols) continue;
      double[] vals = toDoubles(r.cells());
      if (vals == null) continue;
      out.add(new SeriesData(r.label(), vals, cellUnit(r.cells().getFirst())));
      if (out.size() >= maxSeries) break;
    }
    return out;
  }

  private static Map<String, List<SeriesData>> groupRowsByUnit(List<Row> rows, int cols) {
    var map = new LinkedHashMap<String, List<SeriesData>>();
    for (var r : rows) {
      if (r.cells().size() != cols) continue;
      double[] vals = toDoubles(r.cells());
      if (vals == null) continue;
      String u = cellUnit(r.cells().getFirst());
      map.computeIfAbsent(u, k -> new ArrayList<>()).add(new SeriesData(r.label(), vals, u));
    }
    return map;
  }

  private static List<SeriesData> largestUnitGroup(
      Map<String, List<SeriesData>> grouped, int minSize) {
    List<SeriesData> best = null;
    for (var list : grouped.values()) {
      if (list.size() >= minSize && (best == null || list.size() > best.size())) best = list;
    }
    return best;
  }

  private static double[] toDoubles(List<Cell> cells) {
    double[] vals = new double[cells.size()];
    for (int i = 0; i < cells.size(); i++) {
      double v = displayDouble(cells.get(i));
      if (!Double.isFinite(v)) return null;
      vals[i] = v;
    }
    return vals;
  }

  private static double displayDouble(Cell c) {
    if (c.value() == null) return Double.NaN;
    var n = c.fractionalPercent() ? c.value().movePointRight(2) : c.value();
    return n.doubleValue();
  }

  private static String formatCell(Cell c, DecimalFormat format) {
    var n = c.fractionalPercent() ? c.value().movePointRight(2) : c.value();
    return format.format(n);
  }

  private static String cellUnit(Cell c) {
    return c.unit() == null ? "" : c.unit().strip();
  }

  private static String unitSuffix(String unit) {
    return unit == null || unit.isBlank() ? "" : " (" + unit + ")";
  }

  // ---------------------------------------------------------------------------
  // 2. Simple e3value Diagram Renderer
  // ---------------------------------------------------------------------------

  private static Visual e3valueDiagram(ValueGraph graph) {
    boolean hasEdges = !graph.edges().isEmpty();
    String title = hasEdges ? "Value model diagram (e3value)" : "Participant overview (e3value)";
    String caption =
        hasEdges
            ? "Actors (single border), market segments (stacked border), value activities"
                + " (rounded boxes), and value exchanges."
            : "Selected participants and roles represented in this report.";
    String img = hasEdges ? renderExchangeDiagram(graph) : renderParticipantOverview(graph);
    return new Visual(title, caption, img, title);
  }

  private static String renderExchangeDiagram(ValueGraph graph) {
    var allNodes = graph.nodes();
    int maxNodes = Math.min(allNodes.size(), 10);
    var nodes = allNodes.subList(0, maxNodes);
    var nodeIds = new LinkedHashSet<String>();
    nodes.forEach(n -> nodeIds.add(n.id()));

    // Group parallel edges with identical (from, to) into a single clean arrow
    var merged = new LinkedHashMap<DirKey, LinkedHashSet<String>>();
    for (var e : graph.edges()) {
      if (!nodeIds.contains(e.fromId()) || !nodeIds.contains(e.toId())) continue;
      if (e.fromId().equals(e.toId())) continue;
      merged
          .computeIfAbsent(new DirKey(e.fromId(), e.toId()), k -> new LinkedHashSet<>())
          .add(e.label());
    }

    int height = nodes.size() <= 2 ? 420 : nodes.size() <= 4 ? 560 : 620;
    var img = new BufferedImage(WIDTH, height, BufferedImage.TYPE_INT_RGB);
    var g = createGraphics(img);
    try {
      g.setColor(BG);
      g.fillRect(0, 0, WIDTH, height);

      int boxW = nodes.size() <= 4 ? 236 : 210;
      Map<String, Rectangle2D.Double> boxes =
          layoutNodes(nodes, merged.keySet(), boxW, height - 64);

      for (var entry : merged.entrySet()) {
        String fromId = entry.getKey().from();
        String toId = entry.getKey().to();
        var fromBox = boxes.get(fromId);
        var toBox = boxes.get(toId);
        if (fromBox == null || toBox == null) continue;
        boolean hasReverse = merged.containsKey(new DirKey(toId, fromId));
        var labels = List.copyOf(entry.getValue());
        boolean monetary = labels.stream().anyMatch(Visuals::isMonetaryLabel);
        drawValueEdge(g, fromBox, toBox, mergeEdgeLabels(labels), monetary, hasReverse);
      }

      for (var node : nodes) {
        var box = boxes.get(node.id());
        if (box != null) drawE3Node(g, node, box);
      }

      drawE3Legend(g, height - 38, true, allNodes.size() - maxNodes);
    } finally {
      g.dispose();
    }
    return toDataUri(img);
  }

  private static String renderParticipantOverview(ValueGraph graph) {
    var allNodes = graph.nodes();
    int maxNodes = Math.min(allNodes.size(), 12);
    var nodes = allNodes.subList(0, maxNodes);
    int cols = Math.min(3, Math.max(1, nodes.size()));
    int rows = (int) Math.ceil(nodes.size() / (double) cols);
    int cardW = cols == 1 ? 340 : cols == 2 ? 320 : 290;
    int cardH = 104;
    int gapX = 36;
    int gapY = 28;
    int topPad = 70;
    int height = Math.max(260, topPad + rows * cardH + (rows - 1) * gapY + 76);

    var img = new BufferedImage(WIDTH, height, BufferedImage.TYPE_INT_RGB);
    var g = createGraphics(img);
    try {
      g.setColor(BG);
      g.fillRect(0, 0, WIDTH, height);

      g.setColor(PANEL_BG);
      g.fillRoundRect(28, 18, WIDTH - 56, height - 74, 16, 16);
      g.setColor(BORDER);
      g.setStroke(new BasicStroke(1.5f));
      g.drawRoundRect(28, 18, WIDTH - 56, height - 74, 16, 16);

      g.setFont(bold(14f));
      g.setColor(TEAL_DARK);
      String header =
          truncate(
              graph.title() == null || graph.title().isBlank() ? "Value model" : graph.title(), 70);
      g.drawString(header, 48, 46);

      for (int i = 0; i < nodes.size(); i++) {
        int r = i / cols;
        int c = i % cols;
        int rowCount = Math.min(cols, nodes.size() - r * cols);
        int rowW = rowCount * cardW + (rowCount - 1) * gapX;
        double startX = (WIDTH - rowW) / 2.0;
        double x = startX + c * (cardW + gapX);
        double y = topPad + r * (cardH + gapY);
        drawE3Node(g, nodes.get(i), new Rectangle2D.Double(x, y, cardW, cardH));
      }

      drawE3Legend(g, height - 34, false, allNodes.size() - maxNodes);
    } finally {
      g.dispose();
    }
    return toDataUri(img);
  }

  private static Map<String, Rectangle2D.Double> layoutNodes(
      List<ValueGraph.Node> nodes, Set<DirKey> edgeKeys, int boxW, int usableH) {
    var boxes = new LinkedHashMap<String, Rectangle2D.Double>();
    int n = nodes.size();

    Map<String, Integer> degree = new LinkedHashMap<>();
    nodes.forEach(node -> degree.put(node.id(), 0));
    for (var k : edgeKeys) {
      degree.merge(k.from(), 1, Integer::sum);
      degree.merge(k.to(), 1, Integer::sum);
    }

    String hubId = null;
    if (n >= 4 && !edgeKeys.isEmpty()) {
      int maxDeg = 0;
      for (var e : degree.entrySet()) {
        if (e.getValue() > maxDeg) {
          maxDeg = e.getValue();
          hubId = e.getKey();
        }
      }
      // Treat as star hub only when one node touches at least 65% of directed edges
      if (maxDeg < 3 || maxDeg < edgeKeys.size() * 0.65) hubId = null;
    }

    double cx = WIDTH / 2.0;
    double cy = usableH / 2.0 + 8;

    if (n == 1) {
      var node = nodes.getFirst();
      double h = nodeHeight(node);
      boxes.put(node.id(), new Rectangle2D.Double(cx - boxW / 2.0, cy - h / 2.0, boxW, h));
    } else if (n == 2) {
      double[] xs = {WIDTH * 0.20, WIDTH * 0.80};
      for (int i = 0; i < 2; i++) {
        var node = nodes.get(i);
        double h = nodeHeight(node);
        boxes.put(node.id(), new Rectangle2D.Double(xs[i] - boxW / 2.0, cy - h / 2.0, boxW, h));
      }
    } else if (n == 3) {
      double[][] pts = {{0.50, 0.22}, {0.20, 0.74}, {0.80, 0.74}};
      for (int i = 0; i < 3; i++) {
        var node = nodes.get(i);
        double h = nodeHeight(node);
        boxes.put(
            node.id(),
            new Rectangle2D.Double(
                WIDTH * pts[i][0] - boxW / 2.0, usableH * pts[i][1] - h / 2.0 + 10, boxW, h));
      }
    } else if (hubId != null) {
      ValueGraph.Node hub = null;
      var sats = new ArrayList<ValueGraph.Node>();
      for (var node : nodes) {
        if (node.id().equals(hubId)) hub = node;
        else sats.add(node);
      }
      if (hub != null) {
        double h = nodeHeight(hub);
        boxes.put(hub.id(), new Rectangle2D.Double(cx - boxW / 2.0, cy - h / 2.0, boxW, h));
      }
      double rx = WIDTH * 0.36;
      double ry = usableH * 0.36;
      for (int i = 0; i < sats.size(); i++) {
        double angle = -Math.PI / 2.0 + (2.0 * Math.PI * i) / sats.size();
        var node = sats.get(i);
        double h = nodeHeight(node);
        double x = cx + rx * Math.cos(angle) - boxW / 2.0;
        double y = cy + ry * Math.sin(angle) - h / 2.0;
        x = Math.max(24, Math.min(WIDTH - boxW - 24, x));
        y = Math.max(22, Math.min(usableH - h - 10, y));
        boxes.put(node.id(), new Rectangle2D.Double(x, y, boxW, h));
      }
    } else if (n == 4) {
      double[][] pts = {{0.21, 0.24}, {0.79, 0.24}, {0.21, 0.76}, {0.79, 0.76}};
      for (int i = 0; i < 4; i++) {
        var node = nodes.get(i);
        double h = nodeHeight(node);
        boxes.put(
            node.id(),
            new Rectangle2D.Double(
                WIDTH * pts[i][0] - boxW / 2.0, usableH * pts[i][1] - h / 2.0 + 8, boxW, h));
      }
    } else {
      double rx = WIDTH * 0.37;
      double ry = usableH * 0.37;
      for (int i = 0; i < n; i++) {
        double angle = -Math.PI / 2.0 + (2.0 * Math.PI * i) / n;
        var node = nodes.get(i);
        double h = nodeHeight(node);
        double x = cx + rx * Math.cos(angle) - boxW / 2.0;
        double y = cy + ry * Math.sin(angle) - h / 2.0;
        x = Math.max(24, Math.min(WIDTH - boxW - 24, x));
        y = Math.max(22, Math.min(usableH - h - 10, y));
        boxes.put(node.id(), new Rectangle2D.Double(x, y, boxW, h));
      }
    }
    return boxes;
  }

  private static double nodeHeight(ValueGraph.Node node) {
    int acts = Math.min(node.activities().size(), 2);
    return acts == 0 ? 84 : 92 + acts * 34;
  }

  private static void drawE3Node(Graphics2D g, ValueGraph.Node node, Rectangle2D.Double box) {
    boolean other = "__other__".equals(node.id());
    int x = (int) Math.round(box.x);
    int y = (int) Math.round(box.y);
    int w = (int) Math.round(box.width);
    int h = (int) Math.round(box.height);

    if (node.segment() && !other) {
      g.setColor(SEG_BACK);
      g.fillRect(x + 10, y - 10, w, h);
      g.setColor(TEAL);
      g.setStroke(new BasicStroke(1.6f));
      g.drawRect(x + 10, y - 10, w, h);

      g.setColor(SEG_MID);
      g.fillRect(x + 5, y - 5, w, h);
      g.setColor(TEAL);
      g.drawRect(x + 5, y - 5, w, h);
    } else {
      g.setColor(new Color(24, 48, 43, 18));
      g.fillRect(x + 3, y + 4, w, h);
    }

    g.setColor(other ? PANEL_BG : Color.WHITE);
    g.fillRect(x, y, w, h);
    if (other) {
      g.setColor(AXIS);
      g.setStroke(
          new BasicStroke(
              1.8f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[] {6f, 4f}, 0f));
    } else {
      g.setColor(TEAL);
      g.setStroke(new BasicStroke(2.2f));
    }
    g.drawRect(x, y, w, h);

    g.setColor(other ? AXIS : TEAL);
    g.fillRect(x, y, w, 5);

    g.setFont(bold(13.5f));
    g.setColor(INK);
    var nameLines = wrapText(g.getFontMetrics(), node.name().replace('\n', ' '), w - 22, 2);
    int textY = y + 25;
    for (String line : nameLines) {
      drawCenteredString(g, line, x + w / 2, textY);
      textY += 17;
    }

    if (node.role() != null && !node.role().isBlank()) {
      g.setFont(regular(11f));
      g.setColor(MUTED);
      drawCenteredString(g, truncate(node.role(), 32), x + w / 2, textY + 1);
      textY += 16;
    }

    int actCount = Math.min(node.activities().size(), 2);
    int actY = Math.max(textY + 4, y + h - actCount * 32 - 8);
    for (int i = 0; i < actCount; i++) {
      String actLabel = truncate(node.activities().get(i), 28);
      int ax = x + 12;
      int aw = w - 24;
      int ah = 26;
      g.setColor(TEAL_SOFT);
      g.fillRoundRect(ax, actY, aw, ah, 12, 12);
      g.setColor(new Color(42, 101, 85));
      g.setStroke(new BasicStroke(1.3f));
      g.drawRoundRect(ax, actY, aw, ah, 12, 12);
      g.setFont(regular(11f));
      g.setColor(TEAL_DARK);
      drawCenteredString(g, actLabel, ax + aw / 2, actY + 17);
      actY += 32;
    }
  }

  private static void drawValueEdge(
      Graphics2D g,
      Rectangle2D.Double from,
      Rectangle2D.Double to,
      String label,
      boolean monetary,
      boolean hasReverse) {
    double fx = from.getCenterX(), fy = from.getCenterY();
    double tx = to.getCenterX(), ty = to.getCenterY();
    double dx = tx - fx, dy = ty - fy;
    double dist = Math.hypot(dx, dy);
    if (dist < 1) return;

    double nx = -dy / dist;
    double ny = dx / dist;
    double curveOffset = hasReverse ? Math.min(54, Math.max(28, dist * 0.13)) : 0;

    double mx = (fx + tx) / 2.0 + nx * curveOffset;
    double my = (fy + ty) / 2.0 + ny * curveOffset;

    Point2D.Double start = borderPoint(from, mx, my);
    Point2D.Double end = borderPoint(to, mx, my);

    Color strokeColor = monetary ? AMBER : TEAL;
    g.setColor(strokeColor);
    g.setStroke(new BasicStroke(2.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    g.draw(new QuadCurve2D.Double(start.x, start.y, mx, my, end.x, end.y));

    g.setColor(Color.WHITE);
    g.fill(new Ellipse2D.Double(start.x - 4.5, start.y - 4.5, 9, 9));
    g.setColor(strokeColor);
    g.setStroke(new BasicStroke(1.8f));
    g.draw(new Ellipse2D.Double(start.x - 4.5, start.y - 4.5, 9, 9));

    double angle = Math.atan2(end.y - my, end.x - mx);
    drawArrowHead(g, end.x, end.y, angle, strokeColor);

    double lx = 0.25 * start.x + 0.5 * mx + 0.25 * end.x;
    double ly = 0.25 * start.y + 0.5 * my + 0.25 * end.y;
    g.setFont(bold(11f));
    var fm = g.getFontMetrics();
    String text = truncate(label, 34);
    int tw = fm.stringWidth(text);
    int padX = 8, pillH = 21;
    int px = (int) Math.round(lx - (tw + padX * 2) / 2.0);
    int py = (int) Math.round(ly - pillH / 2.0);
    px = Math.max(10, Math.min(WIDTH - tw - padX * 2 - 10, px));

    g.setColor(monetary ? AMBER_SOFT : TEAL_SOFT);
    g.fillRoundRect(px, py, tw + padX * 2, pillH, 10, 10);
    g.setColor(strokeColor);
    g.setStroke(new BasicStroke(1.1f));
    g.drawRoundRect(px, py, tw + padX * 2, pillH, 10, 10);
    g.drawString(text, px + padX, py + 14);
  }

  private static Point2D.Double borderPoint(
      Rectangle2D.Double box, double targetX, double targetY) {
    double cx = box.getCenterX(), cy = box.getCenterY();
    double dx = targetX - cx, dy = targetY - cy;
    if (Math.abs(dx) < 1e-6 && Math.abs(dy) < 1e-6) return new Point2D.Double(cx, cy);
    double hw = box.width / 2.0;
    double hh = box.height / 2.0;
    double sx = Math.abs(dx) < 1e-6 ? Double.POSITIVE_INFINITY : hw / Math.abs(dx);
    double sy = Math.abs(dy) < 1e-6 ? Double.POSITIVE_INFINITY : hh / Math.abs(dy);
    double t = Math.min(sx, sy);
    return new Point2D.Double(cx + dx * t, cy + dy * t);
  }

  private static void drawArrowHead(Graphics2D g, double x, double y, double angle, Color color) {
    double size = 10.0;
    var path = new Path2D.Double();
    path.moveTo(x, y);
    path.lineTo(x - size * Math.cos(angle - Math.PI / 6), y - size * Math.sin(angle - Math.PI / 6));
    path.lineTo(x - size * Math.cos(angle + Math.PI / 6), y - size * Math.sin(angle + Math.PI / 6));
    path.closePath();
    g.setColor(color);
    g.fill(path);
  }

  private static void drawE3Legend(Graphics2D g, int y, boolean withFlows, int hiddenCount) {
    g.setColor(GRID);
    g.setStroke(new BasicStroke(1f));
    g.drawLine(28, y - 10, WIDTH - 28, y - 10);

    int x = 36;
    g.setFont(regular(11.5f));
    var fm = g.getFontMetrics();

    g.setColor(Color.WHITE);
    g.fillRect(x, y + 2, 18, 13);
    g.setColor(TEAL);
    g.setStroke(new BasicStroke(1.6f));
    g.drawRect(x, y + 2, 18, 13);
    g.setColor(MUTED);
    g.drawString("Actor", x + 24, y + 13);
    x += 24 + fm.stringWidth("Actor") + 22;

    g.setColor(SEG_BACK);
    g.fillRect(x + 4, y - 1, 16, 12);
    g.setColor(TEAL);
    g.drawRect(x + 4, y - 1, 16, 12);
    g.setColor(Color.WHITE);
    g.fillRect(x, y + 3, 16, 12);
    g.setColor(TEAL);
    g.drawRect(x, y + 3, 16, 12);
    g.setColor(MUTED);
    g.drawString("Market segment", x + 26, y + 13);
    x += 26 + fm.stringWidth("Market segment") + 22;

    g.setColor(TEAL_SOFT);
    g.fillRoundRect(x, y + 2, 18, 13, 8, 8);
    g.setColor(TEAL);
    g.drawRoundRect(x, y + 2, 18, 13, 8, 8);
    g.setColor(MUTED);
    g.drawString("Value activity", x + 24, y + 13);
    x += 24 + fm.stringWidth("Value activity") + 22;

    if (withFlows) {
      g.setColor(AMBER);
      g.setStroke(new BasicStroke(2f));
      g.drawLine(x, y + 8, x + 20, y + 8);
      g.setColor(MUTED);
      g.drawString("Monetary flow", x + 26, y + 13);
      x += 26 + fm.stringWidth("Monetary flow") + 22;

      g.setColor(TEAL);
      g.drawLine(x, y + 8, x + 20, y + 8);
      g.setColor(MUTED);
      g.drawString("Value object", x + 26, y + 13);
      x += 26 + fm.stringWidth("Value object") + 22;
    }

    if (hiddenCount > 0) {
      g.setColor(MUTED);
      g.drawString("+" + hiddenCount + " more participants", x, y + 13);
    }
  }

  private static String mergeEdgeLabels(List<String> labels) {
    if (labels.size() == 1) return labels.getFirst();
    if (labels.size() == 2) return labels.get(0) + " · " + labels.get(1);
    return labels.get(0) + " · " + labels.get(1) + " (+" + (labels.size() - 2) + ")";
  }

  private static boolean isMonetaryLabel(String label) {
    String lower = label.toLowerCase(Locale.ROOT);
    return lower.contains("money")
        || lower.contains("eur")
        || lower.contains("usd")
        || lower.contains("fee")
        || lower.contains("payment")
        || lower.contains("revenue")
        || lower.contains("cost")
        || lower.contains("tariff");
  }

  // ---------------------------------------------------------------------------
  // 3. Multi-Period Line Chart Renderer
  // ---------------------------------------------------------------------------

  private static String renderLineChart(
      List<String> periods, List<SeriesData> series, String unit) {
    int legendRows = (int) Math.ceil(series.size() / 3.0);
    int height = 390 + legendRows * 24;
    var img = new BufferedImage(WIDTH, height, BufferedImage.TYPE_INT_RGB);
    var g = createGraphics(img);
    try {
      g.setColor(BG);
      g.fillRect(0, 0, WIDTH, height);

      double minVal = 0, maxVal = 0;
      for (var s : series) {
        for (double v : s.values()) {
          minVal = Math.min(minVal, v);
          maxVal = Math.max(maxVal, v);
        }
      }
      if (minVal == maxVal) {
        minVal -= 1;
        maxVal += 1;
      } else {
        double pad = (maxVal - minVal) * 0.12;
        if (maxVal > 0) maxVal += pad;
        if (minVal < 0) minVal -= pad;
      }

      int left = 112, right = WIDTH - 38, top = 30, bottom = height - 56 - legendRows * 24;
      int plotW = right - left, plotH = bottom - top;

      g.setColor(PANEL_BG);
      g.fillRect(left, top, plotW, plotH);

      g.setFont(regular(11.5f));
      int ticks = 5;
      for (int i = 0; i <= ticks; i++) {
        double frac = i / (double) ticks;
        double val = maxVal - frac * (maxVal - minVal);
        int y = (int) Math.round(top + frac * plotH);
        g.setColor(GRID);
        g.setStroke(new BasicStroke(1f));
        g.drawLine(left, y, right, y);
        g.setColor(MUTED);
        String tick = formatCompact(val);
        int tw = g.getFontMetrics().stringWidth(tick);
        g.drawString(tick, left - tw - 10, y + 4);
      }

      if (minVal <= 0 && maxVal >= 0) {
        int zeroY = mapY(0, minVal, maxVal, top, plotH);
        g.setColor(AXIS);
        g.setStroke(new BasicStroke(1.5f));
        g.drawLine(left, zeroY, right, zeroY);
      }

      if (unit != null && !unit.isBlank()) {
        g.setFont(bold(11f));
        g.setColor(MUTED);
        g.drawString(unit, 16, top + 12);
      }

      int n = periods.size();
      g.setFont(regular(11.5f));
      int step = Math.max(1, (int) Math.ceil(n / 10.0));
      for (int i = 0; i < n; i++) {
        int x =
            n == 1 ? left + plotW / 2 : left + (int) Math.round((double) plotW * i / (n - 1));
        if (i % step == 0 || i == n - 1) {
          g.setColor(MUTED);
          drawCenteredString(g, truncate(periods.get(i), 14), x, bottom + 22);
        }
      }

      for (int sIdx = 0; sIdx < series.size(); sIdx++) {
        var s = series.get(sIdx);
        Color color = PALETTE[sIdx % PALETTE.length];
        g.setColor(color);
        g.setStroke(new BasicStroke(2.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        int prevX = 0, prevY = 0;
        for (int i = 0; i < n; i++) {
          int x =
              n == 1 ? left + plotW / 2 : left + (int) Math.round((double) plotW * i / (n - 1));
          int y = mapY(s.values()[i], minVal, maxVal, top, plotH);
          if (i > 0) g.drawLine(prevX, prevY, x, y);
          prevX = x;
          prevY = y;
        }
        for (int i = 0; i < n; i++) {
          int x =
              n == 1 ? left + plotW / 2 : left + (int) Math.round((double) plotW * i / (n - 1));
          int y = mapY(s.values()[i], minVal, maxVal, top, plotH);
          g.setColor(Color.WHITE);
          g.fillOval(x - 5, y - 5, 10, 10);
          g.setColor(color);
          g.setStroke(new BasicStroke(2.2f));
          g.drawOval(x - 5, y - 5, 10, 10);
        }
      }

      drawSeriesLegend(g, series, left, bottom + 44, plotW);
    } finally {
      g.dispose();
    }
    return toDataUri(img);
  }

  // ---------------------------------------------------------------------------
  // 4. Grouped Bar Chart Renderer (e.g., HVAC Revenue / Expenses / Net Value)
  // ---------------------------------------------------------------------------

  static String renderGroupedBars(
      List<String> categories, List<SeriesData> series, String unit) {
    int height = 430;
    var img = new BufferedImage(WIDTH, height, BufferedImage.TYPE_INT_RGB);
    var g = createGraphics(img);
    try {
      g.setColor(BG);
      g.fillRect(0, 0, WIDTH, height);

      double minVal = 0, maxVal = 0;
      for (var s : series) {
        for (double v : s.values()) {
          if (Double.isNaN(v)) continue;
          minVal = Math.min(minVal, v);
          maxVal = Math.max(maxVal, v);
        }
      }
      if (minVal == maxVal) {
        minVal -= 1;
        maxVal += 1;
      } else {
        double pad = (maxVal - minVal) * 0.16;
        if (maxVal > 0) maxVal += pad;
        if (minVal < 0) minVal -= pad;
      }

      int left = 112, right = WIDTH - 36, top = 54, bottom = height - 86;
      int plotW = right - left, plotH = bottom - top;

      drawSeriesLegend(g, series, left, 18, plotW);

      g.setColor(PANEL_BG);
      g.fillRect(left, top, plotW, plotH);

      g.setFont(regular(11.5f));
      int ticks = 5;
      for (int i = 0; i <= ticks; i++) {
        double frac = i / (double) ticks;
        double val = maxVal - frac * (maxVal - minVal);
        int y = (int) Math.round(top + frac * plotH);
        g.setColor(GRID);
        g.setStroke(new BasicStroke(1f));
        g.drawLine(left, y, right, y);
        g.setColor(MUTED);
        String tick = formatCompact(val);
        g.drawString(tick, left - g.getFontMetrics().stringWidth(tick) - 10, y + 4);
      }

      if (unit != null && !unit.isBlank()) {
        g.setFont(bold(11f));
        g.setColor(MUTED);
        g.drawString(unit, 16, top + 12);
      }

      int zeroY = mapY(0, minVal, maxVal, top, plotH);
      int catCount = categories.size();
      int serCount = series.size();
      double groupSlot = (double) plotW / catCount;
      double groupW = Math.min(groupSlot * 0.72, serCount * 58.0);
      double barGap = 6.0;
      double barW = Math.max(14.0, (groupW - (serCount - 1) * barGap) / serCount);

      for (int c = 0; c < catCount; c++) {
        double groupStart = left + c * groupSlot + (groupSlot - groupW) / 2.0;
        for (int s = 0; s < serCount; s++) {
          double v = series.get(s).values()[c];
          if (Double.isNaN(v)) continue; // a missing result leaves a gap, never a zero bar
          int valY = mapY(v, minVal, maxVal, top, plotH);
          int bx = (int) Math.round(groupStart + s * (barW + barGap));
          int bw = (int) Math.round(barW);
          int by = Math.min(valY, zeroY);
          int bh = Math.max(2, Math.abs(valY - zeroY));
          g.setColor(PALETTE[s % PALETTE.length]);
          g.fillRect(bx, by, bw, bh);

          g.setFont(regular(10.5f));
          g.setColor(INK);
          String lbl = formatCompact(v);
          int labelY = v >= 0 ? by - 5 : by + bh + 13;
          drawCenteredString(g, lbl, bx + bw / 2, labelY);
        }

        g.setFont(bold(11.5f));
        g.setColor(INK);
        int centerX = (int) Math.round(left + (c + 0.5) * groupSlot);
        var lines = wrapText(g.getFontMetrics(), categories.get(c), (int) (groupSlot - 14), 2);
        int ly = bottom + 22;
        for (String line : lines) {
          drawCenteredString(g, line, centerX, ly);
          ly += 16;
        }
      }

      g.setColor(AXIS);
      g.setStroke(new BasicStroke(1.6f));
      g.drawLine(left, zeroY, right, zeroY);
    } finally {
      g.dispose();
    }
    return toDataUri(img);
  }

  // ---------------------------------------------------------------------------
  // 5. Horizontal Diverging Bar Chart Renderer (NPV, single-actor, mapped)
  // ---------------------------------------------------------------------------

  static String renderHorizontalBars(List<BarItem> items, String unit) {
    int rowH = 44;
    int top = 34, bottomPad = 36;
    int height = Math.max(210, top + items.size() * rowH + bottomPad);
    var img = new BufferedImage(WIDTH, height, BufferedImage.TYPE_INT_RGB);
    var g = createGraphics(img);
    try {
      g.setColor(BG);
      g.fillRect(0, 0, WIDTH, height);

      double minVal = 0, maxVal = 0;
      for (var item : items) {
        minVal = Math.min(minVal, item.value());
        maxVal = Math.max(maxVal, item.value());
      }
      if (minVal == maxVal) {
        minVal -= 1;
        maxVal += 1;
      } else {
        double pad = (maxVal - minVal) * 0.18;
        if (maxVal > 0) maxVal += pad;
        if (minVal < 0) minVal -= pad;
      }

      int left = 260, right = WIDTH - 110;
      int plotW = right - left;
      int plotH = items.size() * rowH;

      g.setColor(PANEL_BG);
      g.fillRect(left, top, plotW, plotH);

      int zeroX = mapX(0, minVal, maxVal, left, plotW);

      g.setFont(regular(11f));
      for (int i = 0; i <= 4; i++) {
        double frac = i / 4.0;
        double val = minVal + frac * (maxVal - minVal);
        int x = left + (int) Math.round(frac * plotW);
        g.setColor(GRID);
        g.setStroke(new BasicStroke(1f));
        g.drawLine(x, top, x, top + plotH);
        g.setColor(MUTED);
        drawCenteredString(g, formatCompact(val), x, top + plotH + 20);
      }

      if (unit != null && !unit.isBlank()) {
        g.setFont(bold(11f));
        g.setColor(MUTED);
        g.drawString(unit, right + 12, top - 8);
      }

      for (int i = 0; i < items.size(); i++) {
        var item = items.get(i);
        int cy = top + i * rowH + rowH / 2;
        int barH = 24;
        int by = cy - barH / 2;

        g.setFont(bold(12f));
        g.setColor(INK);
        String name = truncate(item.label(), 28);
        int nw = g.getFontMetrics().stringWidth(name);
        g.drawString(name, left - nw - 14, cy + 4);

        int valX = mapX(item.value(), minVal, maxVal, left, plotW);
        int bx = Math.min(zeroX, valX);
        int bw = Math.max(2, Math.abs(valX - zeroX));
        g.setColor(item.value() >= 0 ? TEAL : NEGATIVE);
        g.fillRoundRect(bx, by, bw, barH, 4, 4);

        g.setFont(regular(11.5f));
        g.setColor(INK);
        String valText = item.formatted();
        int vw = g.getFontMetrics().stringWidth(valText);
        if (item.value() >= 0) {
          g.drawString(valText, Math.min(WIDTH - vw - 10, bx + bw + 8), cy + 4);
        } else {
          g.drawString(valText, Math.max(left + 4, bx - vw - 8), cy + 4);
        }
      }

      g.setColor(AXIS);
      g.setStroke(new BasicStroke(1.6f));
      g.drawLine(zeroX, top, zeroX, top + plotH);
    } finally {
      g.dispose();
    }
    return toDataUri(img);
  }

  // ---------------------------------------------------------------------------
  // 6. Shared drawing helpers
  // ---------------------------------------------------------------------------

  static Graphics2D createGraphics(BufferedImage img) {
    var g = img.createGraphics();
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.setRenderingHint(
        RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
    g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    return g;
  }

  private static void drawSeriesLegend(
      Graphics2D g, List<SeriesData> series, int startX, int startY, int maxWidth) {
    g.setFont(regular(12f));
    var fm = g.getFontMetrics();
    int x = startX;
    int y = startY;
    for (int i = 0; i < series.size(); i++) {
      String label = truncate(series.get(i).name(), 28);
      int itemW = 24 + fm.stringWidth(label) + 22;
      if (x > startX && x + itemW > startX + maxWidth) {
        x = startX;
        y += 22;
      }
      g.setColor(PALETTE[i % PALETTE.length]);
      g.fillRoundRect(x, y, 14, 14, 4, 4);
      g.setColor(INK);
      g.drawString(label, x + 20, y + 11);
      x += itemW;
    }
  }

  static int mapY(double v, double minVal, double maxVal, int top, int plotH) {
    double span = maxVal == minVal ? 1.0 : maxVal - minVal;
    return (int) Math.round(top + (maxVal - v) / span * plotH);
  }

  static int mapX(double v, double minVal, double maxVal, int left, int plotW) {
    double span = maxVal == minVal ? 1.0 : maxVal - minVal;
    return (int) Math.round(left + (v - minVal) / span * plotW);
  }

  static void drawCenteredString(Graphics2D g, String s, int centerX, int baselineY) {
    int w = g.getFontMetrics().stringWidth(s);
    g.drawString(s, centerX - w / 2, baselineY);
  }

  static List<String> wrapText(FontMetrics fm, String text, int maxW, int maxLines) {
    String clean = text == null ? "" : text.replaceAll("\\s+", " ").strip();
    if (clean.isEmpty()) return List.of("");
    var words = clean.split(" ");
    var lines = new ArrayList<String>();
    var cur = new StringBuilder();
    for (int i = 0; i < words.length; i++) {
      String w = words[i];
      String next = cur.isEmpty() ? w : cur + " " + w;
      if (lines.size() == maxLines - 1) {
        cur.setLength(0);
        cur.append(next);
      } else if (fm.stringWidth(next) <= maxW || cur.isEmpty()) {
        cur.setLength(0);
        cur.append(next);
      } else {
        lines.add(cur.toString());
        cur.setLength(0);
        cur.append(w);
      }
    }
    if (!cur.isEmpty()) lines.add(cur.toString());
    if (lines.size() > maxLines) {
      lines = new ArrayList<>(lines.subList(0, maxLines));
    }
    if (!lines.isEmpty()) {
      int lastIdx = lines.size() - 1;
      String last = lines.get(lastIdx);
      while (fm.stringWidth(last) > maxW && last.length() > 3) {
        last = last.substring(0, last.length() - 2) + "…";
      }
      lines.set(lastIdx, last);
    }
    return lines;
  }

  static String truncate(String s, int max) {
    if (s == null) return "";
    String clean = s.replaceAll("\\s+", " ").strip();
    return clean.length() <= max ? clean : clean.substring(0, Math.max(1, max - 1)) + "…";
  }

  static String formatCompact(double v) {
    double abs = Math.abs(v);
    String sign = v < 0 ? "-" : "";
    if (abs >= 1_000_000_000d) return sign + stripZero(abs / 1_000_000_000d) + "B";
    if (abs >= 1_000_000d) return sign + stripZero(abs / 1_000_000d) + "M";
    if (abs >= 10_000d) return sign + stripZero(abs / 1_000d) + "K";
    if (abs >= 100d) return sign + String.format(Locale.ROOT, "%.0f", abs);
    if (abs == 0d) return "0";
    return sign + stripZero(abs);
  }

  private static String stripZero(double v) {
    String s = String.format(Locale.ROOT, "%.1f", v);
    return s.endsWith(".0") ? s.substring(0, s.length() - 2) : s;
  }

  static String toDataUri(BufferedImage img) {
    try (var out = new ByteArrayOutputStream()) {
      ImageIO.write(img, "png", out);
      return "data:image/png;base64," + Base64.getEncoder().encodeToString(out.toByteArray());
    } catch (IOException e) {
      throw new IllegalStateException("Visualization could not be rendered.");
    }
  }
}
