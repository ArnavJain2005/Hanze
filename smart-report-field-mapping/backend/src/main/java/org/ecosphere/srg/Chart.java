package org.ecosphere.srg;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;

import javax.imageio.ImageIO;

final class Chart {
    private Chart() {}

    static String line(Row row, double low, double high) {
        var img = new BufferedImage(280, 66, BufferedImage.TYPE_INT_RGB);
        var g = img.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(new Color(244, 248, 247));
            g.fillRect(0, 0, 280, 66);
            double span = high == low ? 1 : high - low;
            int zero = (int) Math.round(58 - 50 * (0 - low) / span);
            g.setColor(new Color(175, 191, 185));
            g.drawLine(6, zero, 274, zero);
            g.setColor(new Color(28, 103, 88));
            g.setStroke(new BasicStroke(3));
            int lastX = 0, lastY = 0, n = row.cells().size();
            for (int i = 0; i < n; i++) {
                int x = n == 1 ? 140 : 8 + 264 * i / (n - 1);
                int y =
                        (int)
                                Math.round(
                                        58
                                                - 50
                                                        * (row.cells().get(i).value().doubleValue()
                                                                - low)
                                                        / span);
                if (i > 0) g.drawLine(lastX, lastY, x, y);
                g.fillOval(x - 3, y - 3, 6, 6);
                lastX = x;
                lastY = y;
            }
        } finally {
            g.dispose();
        }
        try (var out = new ByteArrayOutputStream()) {
            ImageIO.write(img, "png", out);
            return "data:image/png;base64," + Base64.getEncoder().encodeToString(out.toByteArray());
        } catch (IOException e) {
            throw new IllegalStateException("Chart could not be rendered.");
        }
    }
}
