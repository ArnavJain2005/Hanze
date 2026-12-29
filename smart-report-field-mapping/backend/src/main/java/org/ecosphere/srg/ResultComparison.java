package org.ecosphere.srg;

import static org.ecosphere.srg.Inputs.*;
import static org.ecosphere.srg.ReportingCells.*;
import static org.ecosphere.srg.ReportingInput.*;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.*;
import java.util.*;

/** Puts the results of comparable files next to each other. It never works out a difference. */
final class ResultComparison {
  private final ReportingCells format;
  private final String currency;
  private final List<EvaluationMatcher.Peer> peers;
  private final Map<String, List<Table>> blocks;
  private final List<CashChart> charts;

  ResultComparison(
      ReportingCells format,
      List<EvaluationMatcher.Peer> peers,
      Map<String, List<Table>> blocks,
      List<CashChart> charts) {
    this.format = format;
    this.currency = format.currency();
    this.peers = peers;
    this.blocks = blocks;
    this.charts = charts;
  }

  /**
   * One sentence when the files themselves list different market changes. Market names can
   * describe a participant that was left out, so only a full report mentions them.
   */
  private String markets(boolean full) {
    boolean differ =
        full && peers.stream().map(p -> ReportingInput.markets(p.reporting())).distinct().count() > 1;
    return differ ? " The files also list different market changes for them." : "";
  }

  /**
   * @param common key of the rate that every evaluation is also shown at, when its file has it
   */
  void evaluations(Person p, String common, boolean full) {
    if (peers.size() < 2) return;
    String id = p.actor().id();
    String commonText = percent(new BigDecimal(common));
    var rows = new ArrayList<Row>();
    var categories = new ArrayList<String>();
    var plotted = new ArrayList<Cell>();
    List<BigDecimal> own = new ArrayList<>(), shared = new ArrayList<>();
    for (var peer : peers) {
      int index = indexOf(peer.reporting(), id);
      if (index < 0) {
        var cells = new ArrayList<Cell>();
        for (int i = 0; i < 5; i++)
          cells.add(missing(id, "npv", "Absent", peer.pointer("/reporting/actors")));
        rows.add(new Row(peer.label(), cells));
        continue;
      }
      var node = peer.reporting().path("actors").path(index);
      var there = new Person(p.actor(), node, peer.pointer("/reporting/actors/" + index));
      var base = views(there).getFirst();
      var same = at(there, common);
      String at = base.pointer() + "/indicators";
      rows.add(
          new Row(
              peer.label(),
              List.of(
                  format.cell(id, "rate", "", base.node(), base.pointer(), "%"),
                  format.money(id, "npv", percent(base.rate()), base.indicators(), at),
                  same.isPresent()
                      ? format.money(
                          id, "npv", commonText, same.get().indicators(),
                          same.get().pointer() + "/indicators")
                      : missing(id, "npv", "N/A: rate not supplied", there.pointer()),
                  format.money(id, "netCashFlow", "", base.indicators(), at),
                  format.orReason(id, "irr", "%", base.indicators(), at, "irrStatus"))));
      plotted.addAll(rows.getLast().cells().subList(1, 3));
      categories.add(peer.label() + ", own rate " + percent(base.rate()));
      own.add(num(base.indicators(), "npv"));
      shared.add(same.map(s -> num(s.indicators(), "npv")).orElse(null));
    }
    blocks.put(
        "comparison",
        List.of(
            table(
                p.actor().name() + " · " + currency,
                List.of(
                    "Own rate (%)",
                    "Net present value, own rate",
                    "Net present value at " + commonText,
                    "Net cash flow",
                    "IRR (%)"),
                rows)));
    if (categories.size() < 2) return;
    charts.add(
        new CashChart.Groups(
            "comparison",
            "Net present value of each evaluation",
            p.actor().name()
                + ", once at its own interest rate and once at a common "
                + commonText
                + "."
                + markets(full),
            currency,
            categories,
            List.of(
                new CashChart.Groups.Series("At its own rate", own),
                new CashChart.Groups.Series("At " + commonText, shared)),
            plotted));
  }

  void variants(List<Person> shown, String period, boolean full) {
    if (peers.size() < 2) return;
    // Follow one participant across the variants: the first business actor in the report.
    var p =
        shown.stream()
            .filter(s -> s.actor().role().equals("Actor"))
            .findFirst()
            .orElse(shown.getFirst());
    String id = p.actor().id();
    var rows = new ArrayList<Row>();
    var bars = new ArrayList<CashChart.Bars.Bar>();
    for (var peer : peers) {
      int index = indexOf(peer.reporting(), id);
      String variant = peer.label();
      String pointer = peer.pointer("/reporting/actors" + (index < 0 ? "" : "/" + index));
      var cells = new ArrayList<Cell>();
      for (String property : List.of("revenue", "operatingExpenses", "netValue"))
        cells.add(
            index < 0
                ? missing(id, property, "Absent", pointer)
              : format.money(id, property, variant, peer.reporting().path("actors").path(index), pointer));
      rows.add(new Row(variant, cells));
      if (index >= 0) bars.add(new CashChart.Bars.Bar(variant, cells.getLast().value()));
    }
    blocks.put(
        "comparison",
        List.of(
            table(
                p.actor().name() + " · " + currency + " · " + period,
                List.of("Revenue", "Operating expenses", "Net value"),
                rows)));
    if (bars.size() < 2) return;
    var plotted =
        rows.stream().map(r -> r.cells().getLast()).filter(c -> c.value() != null).toList();
    charts.add(
        new CashChart.Bars(
            "comparison",
            "Net value of each variant",
            p.actor().name() + "." + markets(full),
            currency,
            bars,
            plotted));
  }
}
