package org.ecosphere.srg;

import static org.ecosphere.srg.Fixtures.*;
import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.util.*;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;

class VisualsTest {

  private static byte[] decodeDataPng(String src) {
    assertTrue(src.startsWith("data:image/png;base64,"), "Expected PNG data URI");
    byte[] bytes = Base64.getDecoder().decode(src.substring("data:image/png;base64,".length()));
    assertTrue(bytes.length > 200, "PNG image unexpectedly small");
    assertEquals((byte) 0x89, bytes[0]);
    assertEquals((byte) 'P', bytes[1]);
    assertEquals((byte) 'N', bytes[2]);
    assertEquals((byte) 'G', bytes[3]);
    return bytes;
  }

  @Test
  void hvacFullReportIncludesGroupedBarChartAndNoDiagramByDefault() {
    var adapter = new HvacAdapter(INPUTS.json(bytes("hvac.json")));
    var view = adapter.project(adapter.selection(null));
    assertEquals(4, view.graph().nodes().size());
    assertFalse(view.graph().edges().isEmpty());

    String html = new Renderer(1200000).render(view, text("hvac.srg"), "en-GB");
    var doc = Jsoup.parse(html);
    var cards = doc.select(".visual-card");
    // Version 1 layouts keep the archive's automatic charts; the e3value diagram is opt-in.
    assertEquals(1, cards.size());
    assertEquals("Financial results by participant", cards.get(0).selectFirst("h3").text());
    assertTrue(cards.get(0).selectFirst(".visual-refs").text().startsWith("Plotted figures: S"));
    for (var img : doc.select("img.visual-img")) {
      decodeDataPng(img.attr("src"));
    }
  }

  @Test
  void vppFullReportIncludesLineChartAndNpvComparison() {
    var adapter = new VppAdapter(vpp());
    var view = adapter.project(adapter.selection(null));
    assertEquals(5, view.graph().nodes().size());
    assertFalse(view.graph().edges().isEmpty());

    String html = new Renderer(1200000).render(view, text("business.srg"), "en-GB");
    var doc = Jsoup.parse(html);
    var cards = doc.select(".visual-card");
    assertEquals(2, cards.size());
    assertEquals("Cumulative value trajectory", cards.get(0).selectFirst("h3").text());
    assertEquals("Full-period value by participant", cards.get(1).selectFirst("h3").text());
    for (var img : doc.select("img.visual-img")) {
      decodeDataPng(img.attr("src"));
    }
  }

  @Test
  void singleActorScalarReportOmitsIrrelevantChartAndProtectsDisclosure() {
    var adapter = new VppAdapter(vpp());
    var selected = Set.of("act-supplier");
    var view = adapter.project(selected);

    assertTrue(view.graph().nodes().stream().anyMatch(n -> n.id().equals("act-supplier")));
    assertTrue(view.graph().nodes().stream().anyMatch(n -> n.id().equals("__other__")));
    assertFalse(view.graph().nodes().stream().anyMatch(n -> n.id().equals("act-aggregator")));

    String html = new Renderer(1200000).render(view, "# Single actor\n{{> npv}}", "en-GB");
    adapter.checkDisclosure(selected, html);
    // Only 1 scalar NPV value -> the relevance gate adds no chart.
    assertEquals(0, Jsoup.parse(html).select(".visual-card").size());

    // The diagram stays available on request and routes excluded actors to "Other party".
    String chosen =
        new Renderer(1200000)
            .render(
                view,
                "!layout 2\n!visual d {\"type\":\"diagram\"}\n# Single actor\n{{> npv}}\n{{> visual d}}",
                "en-GB");
    adapter.checkDisclosure(selected, chosen);
    var cards = Jsoup.parse(chosen).select(".visual-card");
    assertEquals(1, cards.size());
    assertEquals("Value model diagram (e3value)", cards.get(0).selectFirst("h3").text());
    var alt = cards.get(0).selectFirst("img.visual-img").attr("alt");
    assertTrue(alt.contains("NordStroom Energie"));
    assertTrue(alt.contains("Other party"));
    assertFalse(alt.contains("FlexPool"));
    decodeDataPng(cards.get(0).selectFirst("img.visual-img").attr("src"));
  }

  @Test
  void mappedMultiPeriodModelProducesOverviewDiagramAndLineChartDeterministically() {
    String json =
        "{\"sites\":{\"Cedar\":{\"v\":[10,25,40]},\"Fern\":{\"v\":[15,20,35]}},"
            + "\"axis\":[\"2026\",\"2027\",\"2028\"]}";
    var root = INPUTS.json(json.getBytes(StandardCharsets.UTF_8));
    var spec = INPUTS.mapper.createObjectNode();
    spec.put("schema", "srg-map/1")
        .put("title", "Solar sites")
        .put("collection", "$/sites{key}")
        .put("owner", "@key")
        .put("period", "^/axis");
    spec.putArray("measures")
        .addObject()
        .put("field", "/v")
        .put("label", "Yield")
        .put("unit", "MWh")
        .put("scale", "asStored");

    var adapter = new MappedAdapter(root, spec);
    var view = adapter.project(adapter.selection(null));
    var renderer = new Renderer(1200000);
    String first = renderer.render(view, "# Solar review\n{{> metrics}}", "en-GB");
    String second = renderer.render(view, "# Solar review\n{{> metrics}}", "en-GB");
    assertEquals(first, second);

    var doc = Jsoup.parse(first);
    var cards = doc.select(".visual-card");
    assertEquals(1, cards.size());
    assertTrue(cards.get(0).selectFirst("h3").text().contains("over time"));
    for (var img : doc.select("img.visual-img")) {
      decodeDataPng(img.attr("src"));
    }
  }
}
