package org.ecosphere.srg;

import static org.ecosphere.srg.Inputs.*;
import static org.ecosphere.srg.Problem.require;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.*;
import java.util.*;

/** Reads single facts out of a "reporting" object and checks them. It never fills a gap. */
final class ReportingInput {
  /** One participant of a result, and where the result describes it. */
  record Person(Actor actor, JsonNode node, String pointer) {}

  /** One complete set of results at one interest rate. */
  record View(JsonNode node, String pointer, BigDecimal rate, boolean own) {
    JsonNode indicators() {
      return node.path("indicators");
    }
  }

  static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM uuuu", Locale.UK);

  /** Outside these years a date is almost certainly a typing error, and no axis could show it. */
  private static final int FIRST_YEAR = 1900, LAST_YEAR = 2200;

  /** The longest contract period per unit: a century. */
  private static final Map<String, Integer> LONGEST =
      Map.of("day", 36_600, "week", 5_300, "month", 1_200, "quarter", 400, "year", 100);

  private static final BigDecimal LOWEST_RATE = BigDecimal.ONE.negate(),
      HIGHEST_RATE = BigDecimal.valueOf(100);

  private ReportingInput() {}

  static boolean isDated(JsonNode report) {
    return report.path("actors").path(0).path("base").isObject();
  }

  static String check(JsonNode report) {
    require(
        str(report, "reportVersion").matches("1\\.[0-9]{1,3}"),
        "This app reads reporting version 1 files.");
    String currency = token(report, "currency");
    require(currency.matches("[A-Z]{3}"), "Use a three-letter currency code.");
    return currency;
  }

  static String label(JsonNode report) {
    if (report.hasNonNull("evaluation")) return str(report, "evaluation");
    return str(report, "modelName") + " / " + str(report, "variant");
  }

  static String role(JsonNode a) {
    return "segment".equals(str(a, "role")) ? "Market segment" : "Actor";
  }

  static LocalDate date(JsonNode n, String key) {
    try {
      var day = LocalDate.parse(str(n, key));
      require(
          day.getYear() >= FIRST_YEAR && day.getYear() <= LAST_YEAR,
          "Dates must be between " + FIRST_YEAR + " and " + LAST_YEAR + ". Check " + key + ".");
      return day;
    } catch (DateTimeParseException e) {
      throw Problem.input("Expected a date such as 2027-01-31 in " + key + ".");
    }
  }

  static BigDecimal num(JsonNode n, String key) {
    return number(n.path(key), false);
  }

  static BigDecimal optional(JsonNode n, String key) {
    return n.hasNonNull(key) ? num(n, key) : null;
  }

  static String key(BigDecimal rate) {
    return rate.signum() == 0 ? "0" : rate.stripTrailingZeros().toPlainString();
  }

  static String percent(BigDecimal rate) {
    return key(rate.movePointRight(2)) + "%";
  }

  /** The length of one contract period as text, such as "3 months". */
  static String duration(JsonNode report) {
    var d = report.path("duration");
    int amount = amount(d);
    return amount + " " + unit(d) + (amount == 1 ? "" : "s");
  }

  private static int amount(JsonNode d) {
    var amount = d.path("amount");
    require(
        amount.isIntegralNumber() && amount.canConvertToInt() && amount.intValue() > 0,
        "The result needs a duration in whole periods.");
    require(
        amount.intValue() <= LONGEST.get(unit(d)),
        "The duration of this result is longer than a century.");
    return amount.intValue();
  }

  private static String unit(JsonNode d) {
    String unit = str(d, "unit");
    require(
        LONGEST.containsKey(unit), "A duration is counted in days, weeks, months, quarters or years.");
    return unit;
  }

  /** The same length always gives the same text here: 12 months equal 1 year. */
  static String length(JsonNode report) {
    var d = report.path("duration");
    int amount = amount(d);
    return switch (unit(d)) {
      case "week" -> amount * 7 + " days";
      case "quarter" -> amount * 3 + " months";
      case "year" -> amount * 12 + " months";
      default -> amount + " " + unit(d) + "s";
    };
  }

  /** A yearly rate as the file gives it, for example 0.05. */
  static BigDecimal rate(JsonNode n, String key) {
    var rate = num(n, key);
    require(
        rate.compareTo(LOWEST_RATE) > 0 && rate.compareTo(HIGHEST_RATE) <= 0,
        "A yearly interest rate must be above -100% and at most 10,000%. Check " + key + ".");
    return rate;
  }

  /** The key of a rate a reader asked for, however it was written. */
  static String rateKey(String text) {
    require(text.matches("-?[0-9]{1,3}(\\.[0-9]{1,28})?"), "Choose a listed rate.");
    return key(new BigDecimal(text));
  }

  /** The own-rate view first, then every other complete view in the file. */
  static List<View> views(Person p) {
    var out = new ArrayList<View>();
    var base = p.node.path("base");
    out.add(new View(base, p.pointer + "/base", rate(base, "rate"), true));
    var others = array(p.node, "alternatives", 40);
    for (int i = 0; i < others.size(); i++) {
      var v = others.get(i);
      out.add(new View(v, p.pointer + "/alternatives/" + i, rate(v, "rate"), false));
    }
    require(
        out.getFirst().rate.compareTo(rate(p.node, "appliedAnnualRate")) == 0,
        "The own interest rate and the applied rate in this file disagree.");
    require(
        out.stream().map(v -> key(v.rate)).distinct().count() == out.size(),
        "This file gives one interest rate twice for the same participant.");
    return out;
  }

  static Optional<View> at(Person p, String rateKey) {
    return views(p).stream()
        .filter(v -> rateKey.isEmpty() ? v.own : key(v.rate).equals(rateKey))
        .findFirst();
  }

  static List<JsonNode> periods(JsonNode report) {
    return report.has("periods") ? array(report, "periods", 60) : List.of();
  }

  static String periodName(JsonNode p) {
    return str(p.path("period"), "name");
  }

  /** Index of the participant in one period, or -1 when it takes no part in that period. */
  static int indexOf(JsonNode report, String id) {
    var actors = array(report, "actors", ReportLimits.PARTICIPANTS);
    for (int i = 0; i < actors.size(); i++)
      if (id.equals(actors.get(i).path("actorId").textValue())) return i;
    return -1;
  }

  static String markets(JsonNode report) {
    var names = new ArrayList<String>();
    for (var m : array(report, "markets", 40)) {
      require(m.isTextual() && m.textValue().length() <= 120, "Market names must be short text.");
      names.add(m.textValue());
    }
    return names.isEmpty()
        ? "no market changes"
        : "market changes in order: " + String.join(", ", names);
  }
}
