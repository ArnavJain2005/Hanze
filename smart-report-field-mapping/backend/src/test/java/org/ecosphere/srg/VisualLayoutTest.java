package org.ecosphere.srg;

import static org.ecosphere.srg.Fixtures.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import java.util.stream.Collectors;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;

/** Catalog compatibility, layout version 2 placement, settings validation and chart privacy. */
class VisualLayoutTest {
  private static final Renderer RENDERER = new Renderer(1200000);

  private static Map<String, Visuals.Candidate> catalog(ReportView view, String layout) {
    return RENDERER.catalog(view, layout, "en-GB").stream()
        .collect(
            Collectors.toMap(
                Visuals.Candidate::type, c -> c, (a, b) -> a, LinkedHashMap::new));
  }

  private static ReportView vppAll() {
    var a = new VppAdapter(vpp());
    return a.project(a.selection(null));
  }

  private static ReportView hvacAll() {
    var a = new HvacAdapter(INPUTS.json(bytes("hvac.json")));
    return a.project(a.selection(null));
  }

  private static Problem failure(Runnable r) {
    return assertThrows(Problem.class, r::run);
  }

  // ---- Catalog compatibility -------------------------------------------------

  @Test
  void catalogListsOnlyVisualsSupportedByTheActiveSections() {
    var full = catalog(vppAll(), text("business.srg"));
    assertEquals(
        List.of("trend-line", "cash-line", "npv-bars", "financials-pie", "diagram"),
        List.copyOf(full.keySet()));
    assertTrue(full.get("trend-line").recommended());
    assertTrue(full.get("npv-bars").recommended());
    assertFalse(full.get("cash-line").recommended());
    assertFalse(full.get("diagram").recommended(), "The diagram is optional, never preselected");
    assertTrue(full.get("npv-bars").participantChoice());
    assertEquals(2, full.get("npv-bars").minParticipants());

    // The brief has no trend section, so the trend chart is not offered at all.
    var brief = catalog(vppAll(), text("brief.srg"));
    assertFalse(brief.containsKey("trend-line"));
    assertTrue(brief.get("cash-line").recommended());

    // Only a scalar for one participant: no chart passes the relevance gate.
    var a = new VppAdapter(vpp());
    var one = catalog(a.project(Set.of("act-supplier")), "# One\n{{> npv}}");
    assertEquals(List.of("diagram"), List.copyOf(one.keySet()));
  }

  @Test
  void hvacCatalogOffersGroupedResultsWithMeasureOptions() {
    var c = catalog(hvacAll(), text("hvac.srg"));
    var bars = c.get("period-bars");
    assertNotNull(bars);
    assertTrue(bars.recommended());
    assertEquals("grouped", bars.kind());
    var keys = bars.measureOptions().stream().map(Visuals.Option::key).toList();
    // Keys are the names of the formulas. Labels, the keys of earlier versions, stay as aliases.
    var main = List.of("TOTAL_REVENUE", "TOTAL_EXPENSES", "NET_VALUE");
    assertTrue(keys.containsAll(main));
    assertEquals(main, bars.defaultMeasures());
    assertTrue(
        bars.measureOptions().stream()
            .map(Visuals.Option::alias)
            .toList()
            .containsAll(List.of("TOTAL REVENUE", "TOTAL EXPENSES", "NET VALUE")));
    assertEquals(4, bars.maxMeasures());
    assertFalse(c.containsKey("trend-line"));
  }

  // ---- Ordering and saved layouts ---------------------------------------------

  private static final String ORDERED =
      """
      !layout 2
      !visual npv-chart {"type":"npv-bars","title":"Value at a glance","caption":"Board view"}
      !visual trend {"type":"trend-line"}
      # Ordered review
      ${modelName} · ${period}
      {{> visual npv-chart}}
      ## Net present value
      {{> npv}}
      ## Cumulative net present value
      {{> trend}}
      {{> visual trend}}
      """;

  @Test
  void layoutVersionTwoRendersTablesAndChartsInTheWrittenOrder() {
    var plan = ReportTemplate.parse(ORDERED, vppAll().blocks().keySet());
    assertEquals(2, plan.version());
    assertEquals(List.of("visual:npv-chart", "npv", "trend", "visual:trend"), plan.items());

    var html = RENDERER.render(vppAll(), ORDERED, "en-GB");
    var doc = Jsoup.parse(html);
    var order =
        doc.select("h2, .visual-card").stream()
            .map(e -> e.hasClass("visual-card") ? e.id() : e.text())
            .toList();
    assertEquals(
        List.of(
            "visual-npv-chart",
            "Net present value",
            "Cumulative net present value",
            "visual-trend",
            "Sources"),
        order);
    assertEquals("Value at a glance", doc.selectFirst("#visual-npv-chart h3").text());
    assertEquals("Board view", doc.selectFirst("#visual-npv-chart p.note").text());
    // No automatic "Visualizations" section in a version 2 layout.
    assertNull(doc.selectFirst(".visuals"));
    // Every plotted reference exists in the Sources appendix.
    for (var refs : doc.select(".visual-refs")) {
      var m = java.util.regex.Pattern.compile("S([0-9]+)").matcher(refs.text());
      while (m.find()) assertNotNull(doc.getElementById("S" + m.group(1)), m.group());
    }
  }

  @Test
  void savedLayoutReopensToIdenticalOutput() {
    var view = vppAll();
    String first = RENDERER.render(view, ORDERED, "en-GB");
    String again = RENDERER.render(view, ORDERED.replace("\n", "\r\n"), "en-GB");
    assertEquals(first, again);
  }

  @Test
  void layoutVersionTwoWithoutVisualsShowsNoCharts() {
    var html = RENDERER.render(vppAll(), "!layout 2\n" + text("business.srg"), "en-GB");
    assertTrue(Jsoup.parse(html).select(".visual-card").isEmpty());
  }

  // ---- Unsupported options ----------------------------------------------------

  @Test
  void unsupportedVisualsAndSettingsAreRejected() {
    var view = vppAll();
    String head = "!layout 2\n";
    String body = "# T\n{{> npv}}\n{{> visual v}}\n";
    for (String bad :
        List.of(
            // Unknown type
            head + "!visual v {\"type\":\"pie\"}\n" + body,
            // Trend chart needs the trend section in this layout
            head + "!visual v {\"type\":\"trend-line\"}\n" + body,
            // NPV bars have no measure setting
            head + "!visual v {\"type\":\"npv-bars\",\"measures\":[\"npv\"]}\n" + body,
            // Unknown setting
            head + "!visual v {\"type\":\"npv-bars\",\"color\":\"red\"}\n" + body,
            // Markup in a title
            head + "!visual v {\"type\":\"npv-bars\",\"title\":\"<b>x</b>\"}\n" + body,
            // Diagram has no participant setting
            head + "!visual v {\"type\":\"diagram\",\"participants\":[\"act-dso\"]}\n" + body,
            // Duplicate key
            head + "!visual v {\"type\":\"npv-bars\",\"type\":\"diagram\"}\n" + body,
            // Declared but never placed
            head + "!visual v {\"type\":\"npv-bars\"}\n# T\n{{> npv}}\n",
            // Placed but never declared
            head + body,
            // Visual settings in a version 1 layout
            "!visual v {\"type\":\"npv-bars\"}\n" + body,
            // Unsupported layout version
            "!layout 3\n# T\n{{> npv}}\n"))
      failure(() -> RENDERER.render(view, bad, "en-GB"));

    var hvac = hvacAll();
    String layout =
        "!layout 2\n!visual v {\"type\":\"period-bars\",\"measures\":[\"NOT A MEASURE\"]}\n"
            + "# T\n{{> period}}\n{{> visual v}}\n";
    var p = failure(() -> RENDERER.render(hvac, layout, "en-GB"));
    assertFalse(p.getMessage().contains("NOT A MEASURE"));
  }

  @Test
  void chosenMeasuresChangeWhatTheChartPlots() {
    var html =
        RENDERER.render(
            hvacAll(),
            "!layout 2\n!visual v {\"type\":\"period-bars\",\"measures\":[\"NET VALUE\"]}\n"
                + "# T\n{{> period}}\n{{> visual v}}\n",
            "en-GB");
    var alt = Jsoup.parse(html).selectFirst("#visual-v img").attr("alt");
    // A design saved by an earlier version names the measure by its label.
    assertTrue(alt.contains("Bars: NET VALUE: "), alt);
    assertFalse(alt.contains("TOTAL"), alt);
  }

  // ---- Privacy ----------------------------------------------------------------

  @Test
  void chartParticipantsMustBeInTheReportAndLimitTheChart() {
    var adapter = new VppAdapter(vpp());
    var selected = Set.of("act-supplier", "act-dso", "act-tso");
    var view = adapter.project(selected);
    String excluded =
        "!layout 2\n!visual v {\"type\":\"npv-bars\",\"participants\":"
            + "[\"act-supplier\",\"act-aggregator\"]}\n# T\n{{> npv}}\n{{> visual v}}\n";
    var p =
        failure(() -> RENDERER.render(view, excluded, "en-GB", null, adapter::project));
    assertFalse(p.getMessage().contains("act-aggregator"));

    String two =
        "!layout 2\n!visual v {\"type\":\"npv-bars\",\"participants\":"
            + "[\"act-supplier\",\"act-dso\"]}\n# T\n{{> npv}}\n{{> visual v}}\n";
    var html = RENDERER.render(view, two, "en-GB", null, adapter::project);
    adapter.checkDisclosure(selected, html);
    var alt = Jsoup.parse(html).selectFirst("#visual-v img").attr("alt");
    assertTrue(alt.contains("NordStroom Energie"));
    assertTrue(alt.contains("Regionet DSO"));
    assertFalse(alt.contains("GridNational"), "Chart is limited to its chosen participants");
    assertFalse(html.contains("FlexPool"));

    String one =
        "!layout 2\n!visual v {\"type\":\"npv-bars\",\"participants\":[\"act-supplier\"]}\n"
            + "# T\n{{> npv}}\n{{> visual v}}\n";
    failure(() -> RENDERER.render(view, one, "en-GB", null, adapter::project));
  }

  @Test
  void chartsNeverReadUnselectedMeasures() {
    String json =
        "{\"sites\":{\"Cedar\":{\"v\":[10,25,40],\"w\":[1,2,3]},"
            + "\"Fern\":{\"v\":[15,20,35],\"w\":[4,5,6]}},\"axis\":[\"2026\",\"2027\",\"2028\"]}";
    var spec = INPUTS.mapper.createObjectNode();
    spec.put("schema", "srg-map/1")
        .put("title", "Solar sites")
        .put("collection", "$/sites{key}")
        .put("owner", "@key")
        .put("period", "^/axis");
    var measures = spec.putArray("measures");
    measures.addObject().put("field", "/v").put("label", "Yield").put("unit", "MWh").put("scale", "asStored");
    measures.addObject().put("field", "/w").put("label", "Export").put("unit", "MWh").put("scale", "asStored");
    var adapter =
        new MappedAdapter(INPUTS.json(json.getBytes(java.nio.charset.StandardCharsets.UTF_8)), spec);
    var view = adapter.project(adapter.selection(null));
    var rows = view.blocks().get("metrics").getFirst().rows();
    String yieldKey =
        rows.stream().filter(r -> r.label().contains("Yield")).findFirst().orElseThrow().measureKey();
    String outageKey =
        rows.stream().filter(r -> r.label().contains("Export")).findFirst().orElseThrow().measureKey();

    String filtered = "!metric " + yieldKey + "\n# Yield\n{{> metrics}}";
    var c = catalog(view, filtered).get("metrics-line");
    assertEquals(
        List.of(yieldKey), c.measureOptions().stream().map(Visuals.Option::key).toList());

    String asks =
        "!layout 2\n!metric "
            + yieldKey
            + "\n!visual v {\"type\":\"metrics-line\",\"measures\":[\""
            + outageKey
            + "\"]}\n# Yield\n{{> metrics}}\n{{> visual v}}\n";
    failure(() -> RENDERER.render(view, asks, "en-GB"));
  }
}
