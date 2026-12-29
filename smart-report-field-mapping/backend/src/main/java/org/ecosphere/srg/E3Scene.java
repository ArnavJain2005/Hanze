package org.ecosphere.srg;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.Collections;
import java.util.List;
import java.util.Map;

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

  private final E3Plan plan;
  private final E3Drawing drawing;

  private E3Scene(E3Diagram d) {
    plan = new E3Plan(d);
    new E3Arranger(plan).arrange();
    drawing = new E3Drawing(plan);
  }

  static E3Scene of(E3Diagram d) {
    return new E3Scene(d);
  }

  List<Item> items() {
    return List.copyOf(drawing.items);
  }

  Bounds bounds() {
    return drawing.bounds;
  }

  /** Where each participant, activity, exchange and mark stands, by id. */
  Map<String, Bounds> parts() {
    return Collections.unmodifiableMap(drawing.parts);
  }

  /** The same diagram with the position of every participant filled in. */
  E3Diagram placed() {
    return plan.placed();
  }

  /** The diagram with its legend, as a picture for the HTML page and the PDF. */
  String image() {
    return new E3Picture(plan, drawing).image();
  }
}
