package org.ecosphere.srg;

import static org.ecosphere.srg.Inputs.*;
import static org.ecosphere.srg.ReportingInput.*;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.*;
import java.util.*;

/** Turns supplied results into table cells that keep their exact value, unit and source. */
record ReportingCells(String currency) {
  Cell cell(
      String id, String property, String when, JsonNode owner, String pointer, String unit) {
    boolean share = unit.equals("%");
    int decimals = unit.equals("factor") ? 6 : unit.equals("ratio") ? 4 : 2;
    if (unit.equals("members") || unit.equals("days")) decimals = Cell.AUTO;
    var value = num(owner, property);
    return new Cell(
        id, property, when, "", "", false, unit, value, pointer + "/" + property, share,
        owner.get(property).asText(), decimals);
  }

  Cell money(String id, String property, String when, JsonNode owner, String pointer) {
    return cell(id, property, when, owner, pointer, currency);
  }

  /**
   * The only table of its section. Its key leaves out the participant and rate, so a saved design
   * keeps working when the reader picks another one.
   */
  static Table table(String title, List<String> columns, List<Row> rows) {
    return new Table(title, columns, rows, "", "main");
  }

  static Cell missing(String id, String property, String text, String pointer) {
    return Cell.text(id, property, "", text, pointer);
  }

  /** The figure, or the reason the file gives for leaving it out. */
  Cell orReason(
      String id, String property, String unit, JsonNode owner, String pointer, String status) {
    return owner.hasNonNull(property)
        ? cell(id, property, "", owner, pointer, unit)
        : missing(id, property, "N/A: " + reason(owner, status), pointer + "/" + status);
  }

  static String reason(JsonNode owner, String statusKey) {
    String status = owner.path(statusKey).asText("");
    return switch (status) {
      case "ONE_SIGN" -> "all cash flows have one sign";
      case "NO_INVESTMENT" -> "no investment to recover";
      case "NOT_RECOVERED" -> "not recovered within these dates";
      default ->
          status.matches("[A-Z][A-Z_]{1,39}")
              ? status.toLowerCase(Locale.ROOT).replace('_', ' ')
              : "not supplied";
    };
  }

  Cell payback(String id, String property, View v) {
    var p = v.indicators().path(property);
    String pointer = v.pointer() + "/indicators/" + property;
    if (!recovered(p)) return missing(id, property, "N/A: " + reason(p, "status"), pointer);
    return Cell.text(id, property, "", DAY.format(date(p, "date")), pointer + "/date");
  }

  static boolean recovered(JsonNode payback) {
    return "AVAILABLE".equals(payback.path("status").asText()) && payback.hasNonNull("date");
  }

  static LocalDate paybackDate(View v, String property) {
    var p = v.indicators().path(property);
    return recovered(p) ? date(p, "date") : null;
  }

  static String rateText(View v) {
    return percent(v.rate()) + " a year (" + (v.own() ? "own rate" : "comparison rate") + ")";
  }

  static String paybackText(JsonNode p) {
    return recovered(p)
        ? "on " + DAY.format(date(p, "date"))
        : "not available (" + reason(p, "status") + ")";
  }
}
