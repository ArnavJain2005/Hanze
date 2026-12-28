package org.ecosphere.srg;

import static org.ecosphere.srg.Inputs.*;
import static org.ecosphere.srg.ReportingInput.*;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.util.*;

/**
 * Decides which other results of a ZIP may stand next to the reported one.
 *
 * <p>They must describe the same business: the same model, currency, counting conventions and
 * dates, with at least one participant in common. Prices, customer numbers, variants and interest
 * rates may differ, since showing their effect is the reason to compare.
 */
final class EvaluationMatcher {
  /** Another result of the catalogue. The reported file itself has no root and is {@code own}. */
  record Sibling(String entry, JsonNode root, boolean own) {
    static Sibling reported(String entry) {
      return new Sibling(entry, null, true);
    }

    static Sibling unreadable(String entry) {
      return new Sibling(entry, null, false);
    }

    Sibling(String entry, JsonNode root) {
      this(entry, root, false);
    }
  }

  /** A result that takes part in the comparison. An empty {@code file} is the reported one. */
  record Peer(String label, String file, JsonNode reporting) {
    String pointer(String path) {
      return file.isEmpty() ? path : file + "#" + path;
    }
  }

  /** The comparable results, and how many others were left out for each reason. */
  record Matches(List<Peer> peers, int unreadable, int different) {
    List<String> notes() {
      var out = new ArrayList<String>();
      if (unreadable > 0)
        out.add(count(unreadable) + " in this ZIP could not be read, so it is not compared.");
      if (different > 0)
        out.add(
            count(different)
                + " in this ZIP covers another model, currency or set of dates, so it is not"
                + " compared.");
      return List.copyOf(out);
    }

    private static String count(int n) {
      return n == 1 ? "One other result" : "Each of " + n + " other results";
    }
  }

  private static final List<String> CONVENTIONS = List.of("rateUnit", "dayCount", "operatingTiming");

  private final JsonNode report;
  private final boolean dated;

  private EvaluationMatcher(JsonNode report) {
    this.report = report;
    dated = isDated(report);
  }

  static Matches find(JsonNode report, List<Sibling> siblings) {
    var matcher = new EvaluationMatcher(report);
    var peers = new ArrayList<Peer>();
    var labels = new HashSet<String>();
    int unreadable = 0, different = 0;
    for (var s : siblings) {
      var other = s.own() ? report : s.root() == null ? null : s.root().path("reporting");
      try {
        if (other == null) {
          unreadable++;
          continue;
        }
        if (!s.own() && !matcher.comparable(other)) {
          different++;
          continue;
        }
        if (!s.own()) matcher.checkFigures(other);
        String label = matcher.dated ? label(other) : str(other, "variant");
        while (!labels.add(label)) label += " (again)"; // Table keys in saved designs use it.
        peers.add(new Peer(label, s.own() ? "" : s.entry(), other));
      } catch (Problem unusable) {
        unreadable++;
      }
    }
    return new Matches(List.copyOf(peers), unreadable, different);
  }

  private boolean comparable(JsonNode other) {
    if (isDated(other) != dated || !check(other).equals(check(report))) return false;
    for (String key : CONVENTIONS)
      if (report.hasNonNull(key)
          && other.hasNonNull(key)
          && !report.path(key).equals(other.path(key))) return false;
    if (Collections.disjoint(participants(report), participants(other))) return false;
    if (dated)
      return sameValuationDates(other)
          && span(report).equals(span(other))
          && !Collections.disjoint(models(report), models(other));
    return str(other, "modelName").equals(str(report, "modelName"))
        && length(other).equals(length(report))
        && sameContractDates(other);
  }

  private static Set<String> participants(JsonNode report) {
    var out = new HashSet<String>();
    for (var a : array(report, "actors", ReportLimits.PARTICIPANTS)) out.add(token(a, "actorId"));
    return out;
  }

  private boolean sameValuationDates(JsonNode other) {
    for (var a : array(report, "actors", ReportLimits.PARTICIPANTS)) {
      int i = indexOf(other, token(a, "actorId"));
      if (i >= 0
          && !date(a, "valuationDate").equals(date(other.path("actors").path(i), "valuationDate")))
        return false;
    }
    return true;
  }

  /** The first and last day the contract periods cover, or nothing without periods. */
  private static List<LocalDate> span(JsonNode report) {
    var starts = new TreeSet<LocalDate>();
    var ends = new TreeSet<LocalDate>();
    for (var p : periods(report)) {
      starts.add(date(p.path("period"), "startDate"));
      ends.add(date(p.path("period"), "endDateExclusive"));
    }
    return starts.isEmpty() ? List.of() : List.of(starts.first(), ends.last());
  }

  /** Model names without the variant, since some files write "Model — Variant" there. */
  private static Set<String> models(JsonNode report) {
    var out = new HashSet<String>();
    for (var p : periods(report)) {
      String model = str(p, "modelName"), variant = str(p, "variant");
      if (model.endsWith(variant) && model.length() > variant.length())
        model = model.substring(0, model.length() - variant.length()).replaceFirst("[\\s/:–—-]+$", "");
      out.add(model);
    }
    return out;
  }

  /** Single results may leave their dates out; when both state them they must agree. */
  private boolean sameContractDates(JsonNode other) {
    var a = report.path("period");
    var b = other.path("period");
    for (String key : List.of("startDate", "endDateExclusive"))
      if (a.hasNonNull(key) && b.hasNonNull(key) && !date(a, key).equals(date(b, key))) return false;
    return true;
  }

  /** Reads all that a comparison prints, so a damaged file is left out instead of failing later. */
  private void checkFigures(JsonNode other) {
    ReportingInput.markets(other);
    var actors = array(other, "actors", ReportLimits.PARTICIPANTS);
    for (int i = 0; i < actors.size(); i++) {
      var a = actors.get(i);
      if (dated) {
        var own = views(new Person(null, a, "")).getFirst().indicators();
        for (String key : List.of("npv", "netCashFlow")) num(own, key);
        optional(own, "irr");
      } else for (String key : List.of("revenue", "operatingExpenses", "netValue")) num(a, key);
    }
    for (var p : periods(other)) {
      periodName(p);
      str(p, "variant");
      str(p, "variantId");
      Problem.require(
          date(p.path("period"), "startDate").isBefore(date(p.path("period"), "endDateExclusive")),
          "A contract period must end after it starts.");
    }
  }
}
