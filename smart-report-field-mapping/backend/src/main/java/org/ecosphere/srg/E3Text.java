package org.ecosphere.srg;

import java.awt.Font;
import java.awt.font.FontRenderContext;
import java.util.ArrayList;
import java.util.List;

/** Measures, wraps and shortens the words of a diagram with the fonts that draw them. */
final class E3Text {
  private static final FontRenderContext FRC = new FontRenderContext(null, true, true);

  private E3Text() {}

  static Font font(double size, boolean bold) {
    return bold ? ChartTheme.bold((float) size) : ChartTheme.regular((float) size);
  }

  static double width(String s, double size, boolean bold) {
    return font(size, bold).getStringBounds(s, FRC).getWidth();
  }

  static String fit(String s, double size, double room) {
    return width(s, size, false) <= room ? s : cut(s, size, false, room);
  }

  static List<String> wrap(String s, double size, boolean bold, double room, int max) {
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
}
