package org.ecosphere.srg;

import static org.ecosphere.srg.Inputs.*;
import static org.ecosphere.srg.ReportingCells.*;
import static org.ecosphere.srg.ReportingInput.*;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.*;
import java.util.*;

/** Tables and chart of a result for one contract period. */
final class SingleResultSections {
  private SingleResultSections() {}

  static void add(
      JsonNode report,
      ReportingCells format,
      List<Person> shown,
      boolean full,
      Map<String, List<Table>> blocks,
      List<CashChart> charts) {
    String period = duration(report), currency = format.currency();
    var rows = new ArrayList<Row>();
    var groups = new ArrayList<Row>();
    var bars = new ArrayList<CashChart.Bars.Bar>();
    for (var p : shown) {
      String id = p.actor().id();
      var cells = new ArrayList<Cell>();
      for (String property : List.of("revenue", "operatingExpenses", "investment", "netValue"))
        cells.add(format.money(id, property, period, p.node(), p.pointer()));
      rows.add(new Row(p.actor().name(), cells));
      bars.add(new CashChart.Bars.Bar(p.actor().name(), num(p.node(), "netValue")));
      if (p.node().hasNonNull("size") && p.node().hasNonNull("netPerMember"))
        groups.add(
            new Row(
                p.actor().name(),
                List.of(
                    format.cell(id, "size", period, p.node(), p.pointer(), "members"),
                    format.money(id, "netPerMember", period, p.node(), p.pointer()))));
    }
    var tables = new ArrayList<Table>();
    tables.add(
        new Table(
            currency + " · " + period + (full ? " · " + markets(report) : ""),
            List.of("Revenue", "Operating expenses", "Investment", "Net value"),
            rows,
            "",
            "participants"));
    if (!groups.isEmpty())
      tables.add(
          new Table(
              "Customer groups, per member",
              List.of("Members", "Net value per member (" + currency + ")"),
              groups,
              "",
              "groups"));
    blocks.put("statement", tables);
    charts.add(
        new CashChart.Bars(
            "statement",
            "Net value by participant",
            "Totals for " + period + ". Left of zero means the participant pays more than it earns.",
            currency,
            bars,
            rows.stream().map(r -> r.cells().getLast()).toList()));
  }
}
