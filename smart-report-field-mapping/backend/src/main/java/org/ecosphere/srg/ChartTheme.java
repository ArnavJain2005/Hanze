package org.ecosphere.srg;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import javax.imageio.ImageIO;

/** Colours, bundled fonts, text measuring and PNG encoding shared by every drawn image. */
final class ChartTheme {
  static final int WIDTH = 1120;

  /** No chart is taller than this, whatever the file holds. Longer data continues in a new image. */
  static final int MAX_HEIGHT = 2400;

  static final Color BG = Color.WHITE;
  static final Color PANEL_BG = new Color(247, 250, 249);
  static final Color GRID = new Color(224, 234, 230);
  static final Color AXIS = new Color(128, 148, 141);
  static final Color INK = new Color(24, 48, 43);
  static final Color MUTED = new Color(84, 106, 99);
  static final Color TEAL = new Color(28, 103, 88);
  static final Color NEGATIVE = new Color(184, 74, 57);

  private static final Color[] PALETTE = {
    TEAL, // deep teal
    new Color(194, 125, 46), // warm amber
    new Color(43, 95, 138), // slate blue
    new Color(168, 72, 60), // terracotta
    new Color(108, 86, 148), // muted plum
    new Color(62, 136, 114), // sage green
    new Color(138, 104, 62), // bronze
    new Color(74, 124, 155) // steel blue
  };

  /** Series on one image never repeat a colour, so an image holds at most this many. */
  static final int COLORS = PALETTE.length;

  private static final Font BASE_REGULAR = loadFont("/fonts/DejaVuSans.ttf", Font.PLAIN);
  private static final Font BASE_BOLD = loadFont("/fonts/DejaVuSans-Bold.ttf", Font.BOLD);

  private ChartTheme() {}

  static Color color(int index) {
    return PALETTE[index % PALETTE.length];
  }

  private static Font loadFont(String resource, int fallbackStyle) {
    try (var in = ChartTheme.class.getResourceAsStream(resource)) {
      if (in != null) return Font.createFont(Font.TRUETYPE_FONT, in);
    } catch (IOException | FontFormatException e) {
      // The font ships with the app. If it cannot be read, the system font still draws the text.
    }
    return new Font(Font.SANS_SERIF, fallbackStyle, 14);
  }

  static Font regular(float size) {
    return BASE_REGULAR.deriveFont(Font.PLAIN, size);
  }

  static Font bold(float size) {
    return BASE_BOLD.deriveFont(Font.BOLD, size);
  }

  /** Something that draws on a prepared canvas. */
  interface Painter {
    void paint(Graphics2D g);
  }

  /** Measures text before the size of an image is known. */
  static FontMetrics metrics(Font font) {
    var g = createGraphics(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB));
    try {
      return g.getFontMetrics(font);
    } finally {
      g.dispose();
    }
  }

  /** A white canvas of the shared width, painted and encoded as a PNG data URI. */
  static String image(int height, Painter painter) {
    if (height < 1 || height > MAX_HEIGHT)
      throw Problem.input("A chart would be too tall. Choose fewer participants or periods.");
    var img = new BufferedImage(WIDTH, height, BufferedImage.TYPE_INT_RGB);
    var g = createGraphics(img);
    try {
      g.setColor(BG);
      g.fillRect(0, 0, WIDTH, height);
      painter.paint(g);
    } finally {
      g.dispose();
    }
    return toDataUri(img);
  }

  static Graphics2D createGraphics(BufferedImage img) {
    var g = img.createGraphics();
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.setRenderingHint(
        RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
    g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    return g;
  }

  static String toDataUri(BufferedImage img) {
    WorkBudget.check();
    try (var out = new ByteArrayOutputStream()) {
      ImageIO.write(img, "png", out);
      return "data:image/png;base64," + Base64.getEncoder().encodeToString(out.toByteArray());
    } catch (IOException e) {
      throw new IllegalStateException("Visualization could not be rendered.");
    }
  }

  static void drawCentered(Graphics2D g, String s, int centerX, int baselineY) {
    g.drawString(s, centerX - g.getFontMetrics().stringWidth(s) / 2, baselineY);
  }

  static void drawRight(Graphics2D g, String s, int right, int baselineY) {
    g.drawString(s, right - g.getFontMetrics().stringWidth(s), baselineY);
  }

  static String clean(String s) {
    return s == null ? "" : s.replaceAll("\\s+", " ").strip();
  }

  /** Shortens text to a width in pixels, with an ellipsis when something is cut. */
  static String fit(FontMetrics fm, String text, int room) {
    String s = clean(text);
    if (fm.stringWidth(s) <= room) return s;
    int keep = s.length();
    while (keep > 1 && fm.stringWidth(s.substring(0, keep) + "…") > room) keep--;
    return s.substring(0, keep).stripTrailing() + "…";
  }

  /** Breaks text into at most {@code maxLines} lines that all fit; only the last one may be cut. */
  static List<String> wrap(FontMetrics fm, String text, int room, int maxLines) {
    String rest = clean(text);
    if (rest.isEmpty()) return List.of("");
    var lines = new ArrayList<String>();
    while (!rest.isEmpty() && lines.size() < maxLines - 1 && fm.stringWidth(rest) > room) {
      int cut = -1;
      for (int i = rest.indexOf(' '); i > 0; i = rest.indexOf(' ', i + 1)) {
        if (fm.stringWidth(rest.substring(0, i)) > room) break;
        cut = i;
      }
      if (cut < 0) break;
      lines.add(rest.substring(0, cut));
      rest = rest.substring(cut + 1);
    }
    lines.add(fit(fm, rest, room));
    return lines;
  }

  /** Splits items over as few images as needed, with nearly equal counts. */
  static List<int[]> pages(int items, int perPage) {
    int count = Math.max(1, (items + perPage - 1) / perPage);
    var out = new ArrayList<int[]>();
    for (int i = 0; i < count; i++) out.add(new int[] {items * i / count, items * (i + 1) / count});
    return out;
  }

  /** Coloured squares with series names, wrapped over as many rows as the names need. */
  static final class Legend {
    private record Entry(String text, int x, int row) {}

    private static final int ROW = 22;
    private final List<Entry> entries = new ArrayList<>();
    final int height;

    Legend(List<String> names, int width) {
      var fm = metrics(regular(12f));
      int x = 0, row = 0;
      for (String name : names) {
        String text = fit(fm, name, width - 24);
        int w = 24 + fm.stringWidth(text) + 22;
        if (x > 0 && x + w > width) {
          x = 0;
          row++;
        }
        entries.add(new Entry(text, x, row));
        x += w;
      }
      height = names.isEmpty() ? 0 : (row + 1) * ROW;
    }

    void paint(Graphics2D g, int left, int top) {
      g.setFont(regular(12f));
      for (int i = 0; i < entries.size(); i++) {
        var e = entries.get(i);
        int y = top + e.row * ROW;
        g.setColor(color(i));
        g.fillRoundRect(left + e.x, y, 14, 14, 4, 4);
        g.setColor(INK);
        g.drawString(e.text, left + e.x + 20, y + 11);
      }
    }
  }
}
