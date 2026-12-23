package org.ecosphere.srg;

import static org.ecosphere.srg.Fixtures.*;
import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.node.*;

import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.*;

class ValidationTest {
    @ParameterizedTest
    @ValueSource(
            strings = {
                "missing-results",
                "length",
                "year",
                "trace",
                "duplicate",
                "owner",
                "broken-endpoint",
                "wrong-line",
                "text-number",
                "empty-axis",
                "discount",
                "wrong-ref-type",
                "duplicate-year",
                "extra-result",
                "input-flag"
            })
    void invalidModelIsAnInputError(String mutation) {
        var n = vpp();
        var r = (ObjectNode) n.at("/results/act-supplier");
        var t = (ObjectNode) n.at("/valueTransactions/0/transfers/0");
        switch (mutation) {
            case "missing-results" -> ((ObjectNode) n.get("results")).remove("act-supplier");
            case "length" -> ((ArrayNode) t.get("values")).remove(0);
            case "year" -> ((ObjectNode) t.at("/values/0/ref")).put("year", 2028);
            case "trace" -> ((ObjectNode) r.at("/npv/ref")).remove("property");
            case "duplicate" -> ((ObjectNode) n.at("/actors/1")).put("id", "act-supplier");
            case "owner" -> ((ObjectNode) n.at("/valueActivities/0")).put("performedBy", "absent");
            case "broken-endpoint" -> t.put("from", "absent");
            case "wrong-line" -> ((ObjectNode) r.at("/lines/0/values/0")).put("value", 999);
            case "text-number" -> ((ObjectNode) r.get("npv")).put("value", "12");
            case "empty-axis" -> ((ArrayNode) n.at("/model/timeframe/years")).removeAll();
            case "discount" -> ((ObjectNode) n.at("/model/discountRate")).put("value", 0.84);
            case "wrong-ref-type" ->
                    ((ObjectNode) t.at("/values/0/ref")).put("elementType", "Actor");
            case "duplicate-year" ->
                    ((ArrayNode) n.at("/model/timeframe/years")).set(1, IntNode.valueOf(2027));
            case "extra-result" -> ((ObjectNode) n.get("results")).put("unknown", 0);
            case "input-flag" -> ((ObjectNode) r.get("npv")).put("input", true);
        }
        assertThrows(Problem.class, () -> new VppAdapter(n));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "[]", "{", "{\"schema\":1,\"schema\":2}", "{} {}", "NaN"})
    void invalidJsonOrUnsupportedSchema(String s) {
        assertThrows(Problem.class, () -> INPUTS.model(s.getBytes()));
    }

    @Test
    void utf8DepthNumberBounds() {
        assertThrows(Problem.class, () -> INPUTS.json(new byte[] {(byte) 0xff}));
        assertThrows(
                Problem.class,
                () -> INPUTS.json(("[".repeat(85) + "1" + "]".repeat(85)).getBytes()));
        assertThrows(Problem.class, () -> Inputs.number(INPUTS.json("1e2000".getBytes()), false));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{{> missing}}",
                "{{> ../external}}",
                "<script>untrusted</script>",
                "<img src='https://invalid.example/a'/>",
                "${unknown}",
                "${modelName?api}",
                "<#list values as v>",
                "{{> actors",
                "[=unknown]"
            })
    void templateGrammarIsClosed(String line) {
        String s = "# Title\n" + line + "\n{{> actors}}";
        assertThrows(Problem.class, () -> ReportTemplate.parse(s, Set.of("npv")));
    }

    @Test
    void boundedOutputAndTemplate() {
        var m = new VppAdapter(vpp());
        var v = m.project(m.selection(null));
        assertThrows(
                Problem.class, () -> new Renderer(512).render(v, text("business.srg"), "en-GB"));
        assertThrows(Problem.class, () -> ReportTemplate.parse("x\n".repeat(200), Set.of()));
        assertThrows(
                Problem.class,
                () -> ReportTemplate.parse("# x\n{{> actors}}\n{{> actors}}", Set.of()));
    }

    @Test
    void zeroChartAndImmutableView() {
        var n = vpp();
        for (var r : n.get("results"))
            for (var c : r.at("/totals/cumulativeNpv/values")) ((ObjectNode) c).put("value", 0);
        var m = new VppAdapter(n);
        var v = m.project(m.selection(null));
        String html = new Renderer(1200000).render(v, "# Curve\n{{> trend}}", "en-GB");
        assertTrue(html.contains("class=\"spark\""));
        // Image data is random-looking text, so check only what a reader sees.
        assertFalse(html.replaceAll("data:image/png;base64,[A-Za-z0-9+/=]+", "").contains("NaN"));
        assertThrows(UnsupportedOperationException.class, () -> v.blocks().clear());
        assertThrows(UnsupportedOperationException.class, () -> v.actors().clear());
    }

    @Test
    void crossingTransferIsAllowedButUnrelatedSiblingIsNot() {
        var n = vpp();
        var tx = (ArrayNode) n.get("valueTransactions");
        var unrelated = ((ArrayNode) tx.get(0).get("transfers")).remove(0);
        ((ArrayNode) tx.get(2).get("transfers")).add(unrelated);
        var m = new VppAdapter(n);
        var selected = m.selection(List.of("act-supplier"));
        var v = m.project(selected);
        var html = new Renderer(1200000).render(v, text("business.srg"), "en-GB");
        assertTrue(html.contains("Other party"));
        assertFalse(html.contains("vt-01"));
        assertFalse(html.contains("visibleTo"));
        assertFalse(html.contains("p-capex-agg"));
        assertFalse(v.toString().contains("act-aggregator"));
        m.checkDisclosure(selected, html);
    }

    @Test
    void unknownHtmlEscapedAndExcludedLabelFailsCleanly() {
        var n = vpp();
        ((ObjectNode) n.at("/actors/0")).put("name", "A & B <North>");
        var m = new VppAdapter(n);
        var selected = m.selection(List.of("act-supplier"));
        var h =
                new Renderer(1200000)
                        .render(
                                m.project(selected),
                                "# A report\nGridNational TSO\n{{> actors}}",
                                "en-GB");
        assertTrue(h.contains("A &amp; B &lt;North&gt;"));
        var e = assertThrows(Problem.class, () -> m.checkDisclosure(selected, h));
        assertFalse(e.getMessage().contains("GridNational"));
    }

    @Test
    void hvacDoesNotSubstituteInputForDerived() {
        var n = (ObjectNode) INPUTS.json(bytes("hvac.json"));
        var f =
                n.findValues("withFormula").stream()
                        .flatMap(a -> java.util.stream.StreamSupport.stream(a.spliterator(), false))
                        .filter(a -> "TOTAL_REVENUE".equals(a.path("name").asText()))
                        .findFirst()
                        .orElseThrow();
        ((ObjectNode) f).put("type", 0);
        // The input value stays an input: it is not promoted to the missing result.
        var adapter = new HvacAdapter(n);
        var view = adapter.project(adapter.selection(null));
        var rows = view.blocks().get("period").getFirst().rows().stream().map(Row::label).toList();
        assertFalse(rows.contains("TOTAL REVENUE"));
        assertTrue(rows.contains("NET VALUE"));
    }

    @Test
    void partialFormulasOnlyUseVisibleInputsAndSources() {
        var n = vpp();
        ((ObjectNode) n.at("/results/act-supplier/npv")).put("formula", "p-capex-agg + 123456789");
        var m = new VppAdapter(n);
        var v = m.project(m.selection(List.of("act-supplier")));
        var html = new Renderer(1200000).render(v, text("business.srg"), "en-GB");
        assertTrue(html.contains("p-households × p-avoid-imb"));
        assertFalse(html.contains("p-capex-agg"));
        assertFalse(html.contains("123456789"));
    }

    @Test
    void pdfTimeoutIsAControlledFailure() {
        Problem problem =
                assertThrows(
                        Problem.class,
                        () -> new PdfService(0).convert("<html><body>Test</body></html>"));
        assertEquals("PDF_TIMEOUT", problem.code);
    }

    @Test
    void hvacSegmentOnlyReportDoesNotDiscloseActorOrActivities() {
        var m = INPUTS.model(bytes("hvac.json"));
        var segment = m.actors().get(1);
        var selected = m.selection(List.of(segment.id()));
        var v = m.project(selected);
        var html = new Renderer(1200000).render(v, text("hvac.srg"), "en-GB");
        m.checkDisclosure(selected, html);
        assertTrue(html.contains("No entries for this selection."));
        assertFalse(html.contains(m.actors().getFirst().id()));
    }

    @Test
    void cacheEvictionAndExpiry() {
        var s = new ReportStore(5, 60);
        var a = s.save(new byte[2], new byte[2]);
        var b = s.save(new byte[2], new byte[2]);
        assertThrows(Problem.class, () -> s.get(a.id()));
        assertEquals(4, s.get(b.id()).bytes());
        var expired = new ReportStore(128, 0);
        var id = expired.save(new byte[1], new byte[1]).id();
        assertEquals(410, assertThrows(Problem.class, () -> expired.get(id)).status);
    }
}
