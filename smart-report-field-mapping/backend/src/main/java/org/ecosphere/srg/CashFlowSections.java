package org.ecosphere.srg;

import static org.ecosphere.srg.Inputs.*;
import static org.ecosphere.srg.Problem.require;
import static org.ecosphere.srg.ReportingCells.*;
import static org.ecosphere.srg.ReportingInput.*;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.*;
import java.util.*;

/** Tables and charts of a result with dated cash flows, about one participant at one rate. */
final class CashFlowSections {
  private static final List<String[]> STATEMENT =
      List.of(
          new String[] {"revenue", "Revenue"},
          new String[] {"operatingExpenses", "Operating expenses"},
          new String[] {"operatingCashFlow", "Operating cash flow"},
          new String[] {"capitalCashFlow", "Equipment bought and sold"},
          new String[] {"netCashFlow", "Net cash flow"});

  private final JsonNode report;
  private final String currency;
  private final ReportingCells cells;
  private final List<EvaluationMatcher.Peer> lanes;
  private final Map<String, List<Table>> blocks;
  private final List<CashChart> charts;

  /**
   * @param lanes the evaluations on the timeline, with the reported file among them
   */
  CashFlowSections(
      JsonNode report,
      ReportingCells cells,
      List<EvaluationMatcher.Peer> lanes,
      Map<String, List<Table>> blocks,
      List<CashChart> charts) {
    this.report = report;
    this.cells = cells;
    this.currency = cells.currency();
    this.lanes = lanes;
    this.blocks = blocks;
    this.charts = charts;
  }

  void statement(Person p) {
    if (periods(report).isEmpty()) return;
    String id = p.actor().id();
    var columns = new ArrayList<String>();
    var figures = new LinkedHashMap<String, List<Cell>>();
    var absent = new ArrayList<String>();
    STATEMENT.forEach(m -> figures.put(m[0], new ArrayList<>()));
    for (int i = 0; i < periods(report).size(); i++) {
      var each = periods(report).get(i);
      int at = indexOf(each, id);
      if (at < 0) {
        absent.add(periodName(each));
        continue;
      }
      columns.add(periodName(each));
      String pointer = "/reporting/periods/" + i + "/actors/" + at;
      for (var m : STATEMENT)
        figures
            .get(m[0])
            .add(cells.money(id, m[0], periodName(each), each.path("actors").path(at), pointer));
    }
    if (columns.isEmpty()) return;
    int shown = columns.size();
    if (p.node().path("totals").isObject()) {
      columns.add("Total");
      for (var m : STATEMENT)
        figures.get(m[0]).add(cells.money(id, m[0], "Total", p.node().path("totals"), p.pointer() + "/totals"));
    }
    var rows = new ArrayList<Row>();
    for (var m : STATEMENT) rows.add(new Row(m[1] + " (" + currency + ")", figures.get(m[0])));
    int total = columns.size() > shown ? shown : -1;
    blocks.put(
        "statement", List.of(new Table(p.actor().name(), columns, rows, "", "main", total)));
    var plotted = new ArrayList<Cell>();
    var series = new ArrayList<CashChart.Groups.Series>();
    for (var m : List.of(STATEMENT.get(0), STATEMENT.get(1), STATEMENT.get(4))) {
      plotted.addAll(figures.get(m[0]).subList(0, shown));
      series.add(
          new CashChart.Groups.Series(
              m[1], figures.get(m[0]).subList(0, shown).stream().map(Cell::value).toList()));
    }
    charts.add(
        new CashChart.Groups(
            "statement",
            "Revenue, expenses and net cash per period",
            p.actor().name()
                + ". Expenses are shown as positive amounts. Net cash includes equipment bought and"
                + " sold. Periods can differ in length."
                + (absent.isEmpty()
                    ? ""
                    : " Takes no part in: " + String.join(", ", absent) + "."),
            currency,
            columns.subList(0, shown),
            series,
            plotted));
  }

  void timeline(boolean full) {
    if (periods(report).isEmpty()) return;
    var tables = new ArrayList<Table>();
    var drawn = new ArrayList<CashChart.Timeline.Lane>();
    var plotted = new ArrayList<Cell>();
    for (var peer : lanes) {
      var list = array(peer.reporting(), "periods", 60);
      var rows = new ArrayList<Row>();
      var spans = new ArrayList<CashChart.Timeline.Span>();
      for (int i = 0; i < list.size(); i++) {
        var e = list.get(i);
        var when = e.path("period");
        String pointer = peer.pointer("/reporting/periods/" + i);
        String variant = str(e, "variant"), owner = "Contract periods";
        LocalDate start = date(when, "startDate"), end = date(when, "endDateExclusive");
        require(start.isBefore(end), "A contract period must end after it starts.");
        rows.add(
            new Row(
                periodName(e),
                List.of(
                    Cell.text(owner, "variant", periodName(e), variant, pointer + "/variant"),
                    Cell.text(
                        owner, "startDate", periodName(e), DAY.format(start),
                        pointer + "/period/startDate"),
                    Cell.text(
                        owner, "endDateExclusive", periodName(e), DAY.format(end),
                        pointer + "/period/endDateExclusive"))));
        spans.add(new CashChart.Timeline.Span(str(e, "variantId"), variant, start, end));
      }
      if (rows.isEmpty()) continue;
      // Market names can describe a participant that was left out, so only full reports list them.
      String title = peer.label() + (full ? " · " + markets(peer.reporting()) : "");
      tables.add(
          new Table(title, List.of("Model variant", "Starts", "Ends before"), rows, "", peer.label()));
      rows.forEach(r -> plotted.addAll(r.cells()));
      drawn.add(new CashChart.Timeline.Lane(peer.label(), spans));
    }
    blocks.put("timeline", tables);
    charts.add(
        new CashChart.Timeline(
            "timeline",
            "Which model variant applies when",
            "Each block is as long as its contract period.",
            drawn,
            plotted));
  }

  private static String event(JsonNode e) {
    String period = e.path("period").asInt(0) > 0 ? " of period " + e.path("period").asInt() : "";
    String kind = str(e, "kind");
    return switch (kind) {
      case "operating" -> "Operating result" + period;
      case "initialInvestment" -> "First investment";
      case "subsequentInvestment" -> "Later investment";
      case "residualValue" -> "Equipment sold";
      default -> kind;
    };
  }

  void payments(Person p, View v) {
    String id = p.actor().id();
    var events = array(v.node(), "events", 400);
    var rows = new ArrayList<Row>();
    for (int i = 0; i < events.size(); i++) {
      var e = events.get(i);
      String pointer = v.pointer() + "/events/" + i, when = DAY.format(date(e, "date"));
      rows.add(
          new Row(
              when + " · " + event(e),
              List.of(
                  cells.money(id, "amount", when, e, pointer),
                  cells.cell(id, "discountFactor", when, e, pointer, "factor"),
                  cells.money(id, "presentValue", when, e, pointer),
                  cells.money(id, "cumulativeNominal", when, e, pointer),
                  cells.money(id, "cumulativePV", when, e, pointer))));
    }
    if (!rows.isEmpty())
      blocks.put(
          "payments",
          List.of(
              table(
                  p.actor().name() + " · " + currency + " · " + rateText(v),
                  List.of(
                      "Paid or received",
                      "Discount factor",
                      "Value today",
                      "Running total",
                      "Running total, discounted"),
                  rows)));

    var balances = array(v.node(), "balances", 400);
    var closing = new ArrayList<Row>();
    var points = new ArrayList<CashChart.Balance.Point>();
    LocalDate last = null;
    for (int i = 0; i < balances.size(); i++) {
      var b = balances.get(i);
      var day = date(b, "date");
      require(last == null || day.isAfter(last), "Balance dates must be unique and in order.");
      last = day;
      String pointer = v.pointer() + "/balances/" + i, when = DAY.format(day);
      closing.add(
          new Row(
              when,
              List.of(
                  cells.money(id, "cumulativeNominal", when, b, pointer),
                  cells.money(id, "cumulativePV", when, b, pointer),
                  cells.money(id, "gap", when, b, pointer))));
      points.add(
          new CashChart.Balance.Point(
              day, num(b, "cumulativeNominal"), num(b, "cumulativePV"), num(b, "gap")));
    }
    if (closing.isEmpty()) return;
    blocks.put(
        "balances",
        List.of(
            table(
                p.actor().name() + " · " + currency + " · " + rateText(v),
                List.of("Nominal", "Discounted", "Gap"),
                closing)));
    var back = v.indicators().path("payback");
    var later = v.indicators().path("discountedPayback");
    charts.add(
        new CashChart.Balance(
            "balances",
            "Running cash balance",
            p.actor().name()
                + " at "
                + rateText(v)
                + ". The balance changes only on payment dates. Paid back: nominal "
                + paybackText(back)
                + ", discounted "
                + paybackText(later)
                + ".",
            currency,
            percent(v.rate()),
            points,
            paybackDate(v, "payback"),
            paybackDate(v, "discountedPayback"),
            closing.stream().flatMap(r -> r.cells().stream()).toList()));
  }

  void indicators(Person p, View v) {
    String id = p.actor().id(), at = v.pointer() + "/indicators";
    var i = v.indicators();
    var rows =
        List.of(
            new Row("Interest rate used (%)", List.of(cells.cell(id, "rate", "", v.node(), v.pointer(), "%"))),
            row("Total investment", cells.money(id, "totalInvestment", "", i, at)),
            row("Net cash flow", cells.money(id, "netCashFlow", "", i, at)),
            row("Net present value (NPV)", cells.money(id, "npv", "", i, at)),
            row("Most money needed at one time", cells.money(id, "maximumFunding", "", i, at)),
            new Row(
                "Yearly return at break-even, IRR (%)",
                List.of(cells.orReason(id, "irr", "%", i, at, "irrStatus"))),
            new Row(
                "Return on investment over the whole period (%)",
                List.of(cells.orReason(id, "roi", "%", i, at, "capitalRatioStatus"))),
            new Row(
                "Profitability index (ratio)",
                List.of(cells.orReason(id, "profitabilityIndex", "ratio", i, at, "capitalRatioStatus"))),
            new Row("Paid back on", List.of(cells.payback(id, "payback", v))),
            new Row("Paid back on, discounted", List.of(cells.payback(id, "discountedPayback", v))));
    blocks.put(
        "indicators",
        List.of(table(p.actor().name() + " · " + rateText(v), List.of("Value"), rows)));
  }

  private Row row(String label, Cell cell) {
    return new Row(label + " (" + currency + ")", List.of(cell));
  }

  void rates(Person p, View v) {
    String id = p.actor().id();
    var rows = new ArrayList<Row>();
    views(p).stream()
        .sorted(Comparator.comparing(View::rate))
        .forEach(
            each -> {
              String at = each.pointer() + "/indicators";
              rows.add(
                  new Row(
                      percent(each.rate()) + (each.own() ? " (own rate)" : ""),
                      List.of(
                          cells.money(id, "npv", percent(each.rate()), each.indicators(), at),
                          cells.payback(id, "discountedPayback", each))));
            });
    blocks.put(
        "rates",
        List.of(
            table(
                p.actor().name(),
                List.of("Net present value (" + currency + ")", "Paid back on, discounted"),
                rows)));
    var points = new ArrayList<CashChart.Profile.Point>();
    for (var n : array(v.node(), "npvProfile", 1000)) {
      var point = new CashChart.Profile.Point(rate(n, "rate"), num(n, "npv"));
      require(
          points.isEmpty() || points.getLast().rate().compareTo(point.rate()) < 0,
          "The rates of the present value curve must be unique and in order.");
      points.add(point);
    }
    if (points.size() < 2) return;
    boolean unique = "UNIQUE".equals(v.indicators().path("irrStatus").asText());
    var irr = unique ? optional(v.indicators(), "irr") : null;
    // The curve has more points than the table, so it gets a source line of its own.
    var curve =
        Cell.text(id, "npvProfile", "", points.size() + " points", v.pointer() + "/npvProfile");
    var chosen = cells.money(id, "npv", percent(v.rate()), v.indicators(), v.pointer() + "/indicators");
    charts.add(
        new CashChart.Profile(
            "rates",
            "Net present value at each interest rate",
            p.actor().name()
                + ". "
                + breakEven(v, points, irr)
                + " The curve is drawn from "
                + points.size()
                + " points in the file, at "
                + v.pointer()
                + "/npvProfile.",
            currency,
            points,
            new CashChart.Profile.Point(v.rate(), num(v.indicators(), "npv")),
            irr,
            List.of(chosen, curve),
            curve));
  }

  /** Says what the supplied break-even rate means for this curve, and no more than that. */
  private static String breakEven(
      View v, List<CashChart.Profile.Point> points, BigDecimal irr) {
    return switch (CashChart.Profile.breakEven(points, irr)) {
      case NONE ->
          "Break-even rate (IRR) not available: " + reason(v.indicators(), "irrStatus") + ".";
      case CROSSES -> "The line crosses zero at the break-even rate (IRR).";
      case NOT_SHOWN ->
          "The file gives a break-even rate (IRR) of "
              + percent(irr)
              + ", but these points do not show the line crossing zero there.";
      case OUTSIDE ->
          "The file gives a break-even rate (IRR) of "
              + percent(irr)
              + ", which lies outside the rates of this curve.";
    };
  }

  /** Each participant at its own rate. The rate setting does not change this section. */
  void returns(List<Person> shown) {
    var rows = new ArrayList<Row>();
    for (var p : shown) {
      var own = views(p).getFirst();
      String id = p.actor().id(), at = own.pointer() + "/indicators";
      rows.add(
          new Row(
              p.actor().name(),
              List.of(
                  cells.cell(id, "rate", "", own.node(), own.pointer(), "%"),
                  cells.money(id, "npv", "", own.indicators(), at),
                  cells.money(id, "netCashFlow", "", own.indicators(), at),
                  cells.money(id, "totalInvestment", "", own.indicators(), at),
                  cells.money(id, "maximumFunding", "", own.indicators(), at))));
    }
    blocks.put(
        "returns",
        List.of(
            table(
                "Each participant at its own interest rate · " + currency,
                List.of(
                    "Own rate (%)",
                    "Net present value",
                    "Net cash flow",
                    "Total investment",
                    "Most money needed"),
                rows)));
  }
}
