package org.ecosphere.srg;

import static org.ecosphere.srg.Fixtures.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.text.PDFTextStripper;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.*;

import java.math.*;
import java.nio.charset.StandardCharsets;
import java.text.*;
import java.util.*;
import java.util.concurrent.*;

@org.junit.jupiter.api.extension.ExtendWith(
        org.springframework.boot.test.system.OutputCaptureExtension.class)
@SpringBootTest
@AutoConfigureMockMvc
class ReportApiTest {
    @Autowired MockMvc api;

    private record Output(String id, String html, byte[] pdf, String pdfText, String title) {}

    private ResultActions post(byte[] model, String template, String actors, String locale)
            throws Exception {
        var req =
                multipart("/api/reports")
                        .file(
                                new MockMultipartFile(
                                        "model", "upload.json", "application/json", model))
                        .file(
                                new MockMultipartFile(
                                        "template",
                                        "layout.srg",
                                        "text/plain",
                                        template.getBytes(StandardCharsets.UTF_8)))
                        .param("locale", locale);
        if (actors != null) req.param("actors", actors);
        return api.perform(req);
    }

    private Output output(byte[] model, String template, String actors, String locale)
            throws Exception {
        var receipt =
                post(model, template, actors, locale)
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsByteArray();
        var id = INPUTS.json(receipt).get("id").asText();
        var base = "/api/reports/" + id;
        var html =
                api.perform(get(base + "/html"))
                        .andExpect(status().isOk())
                        .andExpect(header().string("Cache-Control", "no-store"))
                        .andReturn()
                        .getResponse()
                        .getContentAsString(StandardCharsets.UTF_8);
        var pdf =
                api.perform(get(base + "/pdf"))
                        .andExpect(status().isOk())
                        .andExpect(content().contentType("application/pdf"))
                        .andExpect(
                                header().string(
                                                "Content-Disposition",
                                                "attachment; filename=\"smart-report.pdf\""))
                        .andReturn()
                        .getResponse()
                        .getContentAsByteArray();
        assertTrue(pdf.length > 1000);
        assertEquals("%PDF-", new String(pdf, 0, 5, StandardCharsets.US_ASCII));
        try (var doc = Loader.loadPDF(pdf)) {
            for (var page : doc.getPages()) {
                assertEquals(595.28, page.getMediaBox().getWidth(), 1);
                assertEquals(841.89, page.getMediaBox().getHeight(), 1);
            }
            String text =
                    java.text.Normalizer.normalize(
                            new PDFTextStripper().getText(doc), java.text.Normalizer.Form.NFKC);
            return new Output(id, html, pdf, text, doc.getDocumentInformation().getTitle());
        }
    }

    private static String key(String id, String p, String year) {
        return id + "|" + p + "|" + year;
    }

    private static void expected(JsonNode n, Map<String, BigDecimal> refs) {
        if (n.has("ref") && n.path("value").isNumber()) {
            var ref = n.get("ref");
            refs.put(
                    key(
                            ref.path("elementId").asText(),
                            ref.path("property").asText(),
                            ref.path("year").asText("")),
                    n.get("value").decimalValue());
        }
        n.elements().forEachRemaining(x -> expected(x, refs));
    }

    @Test
    void everyVppNumberMatchesSourceAndPdf() throws Exception {
        var o = output(bytes("vpp.json"), text("business.srg"), null, "en-GB");
        var doc = Jsoup.parse(o.html);
        var refs = new HashMap<String, BigDecimal>();
        expected(vpp(), refs);
        var links = doc.select("a.num");
        assertTrue(links.size() > 300);
        var fmt = new DecimalFormat("#,##0.##", DecimalFormatSymbols.getInstance(Locale.UK));
        fmt.setRoundingMode(RoundingMode.HALF_UP);
        Map<String, Integer> printed = new HashMap<>();
        var pairs =
                java.util.regex.Pattern.compile("(-?[0-9][0-9,.]*)\\s*(S[0-9]+)\\b")
                        .matcher(o.pdfText);
        while (pairs.find()) printed.merge(pairs.group(1) + " " + pairs.group(2), 1, Integer::sum);
        for (var a : links) {
            String id = a.attr("data-source"),
                    p = a.attr("data-property"),
                    year = a.attr("data-period");
            var raw = refs.get(key(id, p, year));
            assertNotNull(raw);
            var entry = doc.getElementById(a.attr("href").substring(1));
            assertNotNull(entry);
            assertTrue(entry.text().contains(id));
            assertTrue(entry.text().contains(p));
            var unitCell = entry.select("td").last().text();
            String value =
                    fmt.format(unitCell.startsWith("Input · %") ? raw.movePointRight(2) : raw);
            assertEquals(value, a.selectFirst("span").text());
            String printedKey = value + " " + entry.id();
            assertTrue(
                    printed.getOrDefault(printedKey, 0) > 0,
                    "Missing printed value and source: " + printedKey);
            printed.computeIfPresent(printedKey, (k, count) -> count - 1);
        }
        assertTrue(o.pdfText.contains("Page 1 of"));
        assertTrue(o.pdfText.contains("Cumulative net present value"));
        assertFalse(o.pdfText.contains("Back to figure"));
        for (var h : doc.select("h1,h2,h3")) assertTrue(o.pdfText.contains(h.text()), h.text());
        try (var pdf = Loader.loadPDF(o.pdf)) {
            assertTrue(pdf.getNumberOfPages() >= 2);
            assertTrue(new PDFTextStripper().getText(pdf).contains("Sources"));
            assertTrue(pdf.getPage(0).getAnnotations().size() > 0);
        }
    }

    @Test
    void changedValueAndChangedUploadedTemplatePersistAcrossBothOutputs() throws Exception {
        var n = vpp();
        ((ObjectNode) n.at("/results/act-supplier/npv")).put("value", new BigDecimal("987654.325"));
        var payload = INPUTS.mapper.writeValueAsBytes(n);
        var first = output(payload, text("brief.srg"), null, "de-DE");
        var second =
                output(payload, "# Review for the board\n${modelName}\n{{> npv}}", null, "de-DE");
        for (var o : List.of(first, second)) {
            assertTrue(o.pdfText.contains("987.654,33"));
            var a =
                    Jsoup.parse(o.html)
                            .selectFirst("[data-property=npv][data-source=act-supplier]");
            assertEquals("987.654,33", a.selectFirst("span").text());
        }
        assertTrue(first.pdfText.contains("Annual net cash flow"));
        assertTrue(second.pdfText.contains("Review for the board"));
        assertFalse(second.pdfText.contains("Annual net cash flow"));
        assertFalse(second.html.contains("cashFlow.net"));
        assertNotEquals(first.id, second.id);
        var retrieved =
                api.perform(get("/api/reports/" + first.id + "/pdf"))
                        .andReturn()
                        .getResponse()
                        .getContentAsByteArray();
        assertArrayEquals(first.pdf, retrieved);
    }

    @Test
    void singleActorRemovesPrivateAmountsNamesIdsRolesAndLogos() throws Exception {
        var n = vpp();
        ((ObjectNode) n.at("/results/act-aggregator/npv")).put("value", 987654321);
        var o =
                output(
                        INPUTS.mapper.writeValueAsBytes(n),
                        text("business.srg"),
                        "[\"act-supplier\"]",
                        "en-GB");
        var combined = o.html + o.pdfText + o.title;
        for (int i = 1; i < n.get("actors").size(); i++) {
            var a = n.get("actors").get(i);
            for (var field : List.of("name", "id", "role", "logo"))
                assertFalse(combined.contains(a.get(field).asText()));
            assertFalse(o.html.contains(Assets.logo(a.get("logo").asText())));
        }
        for (var privateValue :
                List.of("987654321", "987,654,321", "p-capex-agg", "va-agg-operate", "visibleTo"))
            assertFalse(combined.contains(privateValue));
        assertTrue(o.pdfText.contains("Other party"));
        assertTrue(o.pdfText.contains("NordStroom Energie"));
        try (var doc = Loader.loadPDF(o.pdf)) {
            var logos = new HashSet<Integer>();
            for (var page : doc.getPages())
                for (var name : page.getResources().getXObjectNames()) {
                    if (page.getResources().getXObject(name) instanceof PDImageXObject im
                            && im.getWidth() == 64)
                        logos.add(im.getImage().getRGB(8, 32) & 0xffffff);
                }
            assertEquals(Set.of(0x257de0), logos);
        }
    }

    @Test
    void hvacFormulaIdAndScalarMatchActualGraph() throws Exception {
        var h = INPUTS.json(bytes("hvac.json"));
        var adapter = new HvacAdapter(h);
        var a = adapter.actors().getFirst();
        var o = output(bytes("hvac.json"), text("hvac.srg"), "[\"" + a.id() + "\"]", "en-GB");
        var doc = Jsoup.parse(o.html);
        var cell = doc.selectFirst("a[data-property=NET_VALUE][data-source=" + a.id() + "]");
        assertNotNull(cell);
        var source = doc.getElementById(cell.attr("href").substring(1));
        var owner = findById(h, a.id());
        JsonNode formula = null;
        for (var f : owner.get("withFormula"))
            if (f.path("name").asText().equals("NET_VALUE") && f.path("type").asInt() == 1)
                formula = f;
        assertNotNull(formula);
        assertTrue(source.text().contains(formula.get("id").asText()));
        assertEquals(
                new BigDecimal(formula.get("value").asText()),
                new BigDecimal(cell.selectFirst("span").text().replace(",", "")));
        assertTrue(o.pdfText.contains("-12,400,000"));
        assertFalse(o.pdfText.contains("NET_VALUE_PER_MEMBER"));
        assertFalse(o.pdfText.contains("NPV"));
        post(bytes("hvac.json"), text("brief.srg"), null, "en-GB")
                .andExpect(status().isUnprocessableEntity());
    }

    static JsonNode findById(JsonNode n, String id) {
        if (n.path("id").asText().equals(id)) return n;
        var it = n.elements();
        while (it.hasNext()) {
            var found = findById(it.next(), id);
            if (found != null) return found;
        }
        return null;
    }

    @Test
    void twoConcurrentRequestsKeepTheirSelectionsIndependent() throws Exception {
        try (var pool = Executors.newFixedThreadPool(2)) {
            var single =
                    pool.submit(
                            () ->
                                    output(
                                            bytes("vpp.json"),
                                            text("brief.srg"),
                                            "[\"act-dso\"]",
                                            "en-GB"));
            var two =
                    pool.submit(
                            () ->
                                    output(
                                            bytes("vpp.json"),
                                            text("brief.srg"),
                                            "[\"act-tso\",\"act-supplier\"]",
                                            "en-GB"));
            var a = single.get(75, TimeUnit.SECONDS);
            var b = two.get(75, TimeUnit.SECONDS);
            assertNotEquals(a.id, b.id);
            assertFalse(a.pdfText.contains("NordStroom"));
            assertTrue(b.pdfText.contains("NordStroom"));
            assertFalse(b.pdfText.contains("Regionet"));
            assertTrue(a.pdfText.contains("Regionet"));
            var again = output(bytes("vpp.json"), text("brief.srg"), "[\"act-dso\"]", "en-GB");
            assertEquals(a.html, again.html);
            assertEquals(a.pdfText, again.pdfText);
        }
    }

    @Test
    void invalidRequestsReturnSafeErrorsAndNoReceipt(
            org.springframework.boot.test.system.CapturedOutput logs) throws Exception {
        for (String selection :
                List.of("[]", "[\"PRIVATE_SENTINEL\"]", "[\"act-dso\",\"act-dso\"]", "{}")) {
            var body =
                    post(bytes("vpp.json"), text("brief.srg"), selection, "en-GB")
                            .andExpect(status().isUnprocessableEntity())
                            .andReturn()
                            .getResponse()
                            .getContentAsString();
            assertFalse(body.contains("PRIVATE_SENTINEL"));
            assertFalse(body.contains("expiresAt"));
        }
        post(new byte[2_097_153], text("brief.srg"), null, "en-GB")
                .andExpect(status().isPayloadTooLarge());
        post(bytes("vpp.json"), "x".repeat(16385), null, "en-GB")
                .andExpect(status().isPayloadTooLarge());
        api.perform(get("/api/reports/" + UUID.randomUUID() + "/pdf")).andExpect(status().isGone());
        assertFalse(logs.getAll().contains("PRIVATE_SENTINEL"));
    }

    @Test
    void visualCatalogFollowsLayoutAndSelection() throws Exception {
        var layout = "!layout 2\n" + text("business.srg");
        var body =
                api.perform(
                                multipart("/api/visuals")
                                        .file(new MockMultipartFile("model", "vpp.json", "application/json", bytes("vpp.json")))
                                        .file(new MockMultipartFile("template", "layout.srg", "text/plain", layout.getBytes(StandardCharsets.UTF_8)))
                                        .param("actors", "[\"act-supplier\",\"act-dso\"]"))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString(StandardCharsets.UTF_8);
        var n = INPUTS.json(body.getBytes(StandardCharsets.UTF_8));
        assertEquals(2, n.get("layoutVersion").asInt());
        var types = new ArrayList<String>();
        n.get("visuals").forEach(v -> types.add(v.get("type").asText()));
        assertEquals(List.of("trend-line", "cash-line", "npv-bars", "diagram"), types);
        var npv = n.get("visuals").get(2);
        assertEquals(2, npv.get("participants").size());
        assertFalse(body.contains("FlexPool"), "Catalog only names selected participants");
        assertFalse(body.contains("act-aggregator"));
        // An invalid draft layout is a normal validation error.
        api.perform(
                        multipart("/api/visuals")
                                .file(new MockMultipartFile("model", "vpp.json", "application/json", bytes("vpp.json")))
                                .file(new MockMultipartFile("template", "layout.srg", "text/plain", "# T\n{{> missing}}".getBytes(StandardCharsets.UTF_8))))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void placedVisualsAppearInHtmlAndPdfInLayoutOrder() throws Exception {
        var layout =
                "!layout 2\n"
                        + "!visual value {\"type\":\"npv-bars\",\"title\":\"Value at a glance\"}\n"
                        + "!visual map {\"type\":\"diagram\"}\n"
                        + "# Ordered board report\n"
                        + "{{> visual value}}\n"
                        + "## Net present value\n{{> npv}}\n"
                        + "{{> visual map}}\n";
        var o = output(bytes("vpp.json"), layout, "[\"act-supplier\",\"act-dso\"]", "en-GB");
        var doc = Jsoup.parse(o.html);
        assertEquals(
                List.of("visual-value", "visual-map"),
                doc.select(".visual-card").stream().map(e -> e.id()).toList());
        int chart = o.pdfText.indexOf("Value at a glance");
        int table = o.pdfText.indexOf("Net present value");
        int diagram = o.pdfText.indexOf("(e3value)");
        int sources = o.pdfText.lastIndexOf("Sources");
        assertTrue(chart >= 0 && chart < table && table < diagram && diagram < sources, o.pdfText);
        assertTrue(o.pdfText.contains("Plotted figures: S"));
        for (var hidden : List.of("FlexPool", "GridNational", "act-aggregator"))
            assertFalse(o.html.contains(hidden) || o.pdfText.contains(hidden), hidden);
        int charts = 0;
        try (var pdf = Loader.loadPDF(o.pdf)) {
            for (var page : pdf.getPages())
                for (var name : page.getResources().getXObjectNames())
                    if (page.getResources().getXObject(name) instanceof PDImageXObject im
                            && im.getWidth() == 1120) charts++;
        }
        assertEquals(2, charts, "Both PNG visuals are embedded in the PDF");

        var bad = layout.replace("\"type\":\"diagram\"", "\"type\":\"diagram\",\"participants\":[\"PRIVATE_SENTINEL\"]");
        var err =
                post(bytes("vpp.json"), bad, null, "en-GB")
                        .andExpect(status().isUnprocessableEntity())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        assertFalse(err.contains("PRIVATE_SENTINEL"));
    }

    @Test
    void singleTablesKeepTheirOrderInThePdfAndHideOthers() throws Exception {
        var a = new VppAdapter(vpp());
        var keys = new HashMap<String, String>();
        for (var t : a.project(Set.of("act-supplier", "act-dso")).blocks().get("financials"))
            keys.put(t.owner(), t.key("financials"));
        var layout =
                "!layout 2\n!visual c {\"type\":\"npv-bars\",\"title\":\"Value at a glance\"}\n# T\n"
                        + "{{> table financials " + keys.get("act-dso") + "}}\n"
                        + "{{> npv}}\n{{> visual c}}\n"
                        + "{{> table financials " + keys.get("act-supplier") + "}}\n";
        var o = output(bytes("vpp.json"), layout, "[\"act-supplier\",\"act-dso\"]", "en-GB");
        int dso = o.pdfText.indexOf("Regionet DSO · ");
        int chart = o.pdfText.indexOf("Value at a glance");
        int supplier = o.pdfText.indexOf("NordStroom Energie · ");
        assertTrue(dso >= 0 && dso < chart && chart < supplier, o.pdfText);
        for (var hidden : List.of("FlexPool", "GridNational", "act-aggregator"))
            assertFalse(o.html.contains(hidden) || o.pdfText.contains(hidden), hidden);
        // Without the supplier, the same design is refused rather than filled with another table.
        post(bytes("vpp.json"), layout, "[\"act-dso\",\"act-tso\"]", "en-GB")
                .andExpect(status().isUnprocessableEntity());
    }
}
