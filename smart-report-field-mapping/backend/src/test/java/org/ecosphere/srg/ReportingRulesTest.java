package org.ecosphere.srg;

import static org.ecosphere.srg.Fixtures.*;
import static org.ecosphere.srg.ReportingTest.sample;
import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;
import java.io.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Consumer;
import java.util.zip.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;

/** Which results may be compared, which rates and dates are accepted, and what the text claims. */
class ReportingRulesTest {
  private static final String STEADY = "evaluations/01-steady.json",
      PICKUP = "evaluations/02-pickup.json",
      SINGLE = "singles/01-workshop-only.json",
      OTHER_SINGLE = "singles/02-pickup.json";

  /** The sample ZIP with some files changed. A change that returns null leaves raw text out. */
  private static byte[] edited(Map<String, Consumer<ObjectNode>> edits, Map<String, String> raw)
      throws IOException {
    var out = new ByteArrayOutputStream();
    try (var in = new ZipInputStream(new ByteArrayInputStream(sample("cash-flow-results.zip")));
        var zip = new ZipOutputStream(out)) {
      for (var e = in.getNextEntry(); e != null; e = in.getNextEntry()) {
        byte[] data = in.readAllBytes();
        if (edits.containsKey(e.getName())) {
          var n = (ObjectNode) INPUTS.json(data);
          edits.get(e.getName()).accept(n);
          data = INPUTS.mapper.writeValueAsBytes(n);
        }
        if (raw.containsKey(e.getName()))
          data = raw.get(e.getName()).getBytes(StandardCharsets.UTF_8);
        zip.putNextEntry(new ZipEntry(e.getName()));
        zip.write(data);
        zip.closeEntry();
      }
    }
    return out.toByteArray();
  }

  private static ModelAdapter open(String entry, String changed, Consumer<ObjectNode> edit)
      throws IOException {
    return INPUTS.loaded(edited(Map.of(changed, edit), Map.of()), null, entry).adapter();
  }

  @Test
  void aSourceCardWritesTheStoredFigureInFullAndNamesTheFolderOfAResult() throws Exception {
    var m =
        open(
            SINGLE,
            SINGLE,
            n -> ((ObjectNode) reporting(n).at("/actors/0")).put("revenue", new BigDecimal("30720.0")));
    String html = new Renderer(1200000).render(all(m), "# R\n{{> statement}}\n", "en-GB", SINGLE);
    assertTrue(html.contains("<dt>Stored value</dt><dd>30720</dd>"));
    assertFalse(html.contains("E+4"));
    assertTrue(html.contains("<dt>File</dt><dd>" + SINGLE + "</dd>"));
  }

  private static ReportView all(ModelAdapter m) {
    return m.project(m.selection(null));
  }

  private static ObjectNode reporting(ObjectNode n) {
    return (ObjectNode) n.get("reporting");
  }

  private static int compared(ModelAdapter m) {
    var t = all(m).blocks().get("comparison");
    return t == null ? 0 : t.getFirst().rows().size();
  }

  private static ObjectNode ledger() {
    return (ObjectNode) INPUTS.json(sample("cash-flow-ledger.json"));
  }

  // --- comparison ---------------------------------------------------------------------------

  @Test
  void scenariosWithOtherPricesVariantsAndMarketsAreCompared() throws IOException {
    assertEquals(2, compared(open(STEADY, PICKUP, n -> {})));
    assertEquals(2, compared(open(SINGLE, OTHER_SINGLE, n -> {})));
    var year =
        open(
            SINGLE,
            OTHER_SINGLE,
            n -> ((ObjectNode) n.at("/reporting/duration")).put("amount", 1).put("unit", "quarter"));
    assertEquals(2, compared(year), "One quarter is as long as three months");
  }

  static List<Arguments> differentBusinesses() {
    Consumer<ObjectNode> currency = n -> reporting(n).put("currency", "USD");
    Consumer<ObjectNode> rate = n -> reporting(n).put("rateUnit", "nominal monthly percent");
    Consumer<ObjectNode> valued =
        n -> n.at("/reporting/actors").forEach(a -> ((ObjectNode) a).put("valuationDate", "2026-01-01"));
    Consumer<ObjectNode> dates =
        n -> ((ObjectNode) n.at("/reporting/periods/1/period")).put("endDateExclusive", "2030-01-01");
    Consumer<ObjectNode> model =
        n -> n.at("/reporting/periods").forEach(p -> ((ObjectNode) p).put("modelName", "Bakery"));
    Consumer<ObjectNode> people =
        n -> {
          int i = 0;
          for (var a : n.at("/reporting/actors")) ((ObjectNode) a).put("actorId", "someone-" + i++);
        };
    return List.of(
        Arguments.of("currency", currency),
        Arguments.of("rate unit", rate),
        Arguments.of("valuation date", valued),
        Arguments.of("dates", dates),
        Arguments.of("model", model),
        Arguments.of("participants", people));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("differentBusinesses")
  void unrelatedEvaluationsAreNotCompared(String what, Consumer<ObjectNode> edit)
      throws IOException {
    var m = open(STEADY, PICKUP, edit);
    assertEquals(0, compared(m));
    assertTrue(m.notes().getFirst().contains("covers another model"), m.notes().toString());
  }

  @Test
  void singleResultsOfAnotherLengthOrModelAreNotCompared() throws IOException {
    assertEquals(
        0,
        compared(
            open(SINGLE, OTHER_SINGLE,
                n -> ((ObjectNode) n.at("/reporting/duration")).put("amount", 4))));
    assertEquals(
        0, compared(open(SINGLE, OTHER_SINGLE, n -> reporting(n).put("modelName", "Bakery"))));
  }

  @Test
  void aDamagedNeighbourDoesNotBlockTheChosenResult() throws IOException {
    var zip = edited(Map.of(), Map.of(PICKUP, "{ not json"));
    var m = INPUTS.loaded(zip, null, STEADY).adapter();
    assertEquals(0, compared(m));
    assertTrue(m.notes().getFirst().contains("could not be read"), m.notes().toString());
    assertFalse(all(m).blocks().get("statement").isEmpty());
    // The damaged file itself is refused as usual.
    assertThrows(Problem.class, () -> INPUTS.loaded(zip, null, PICKUP));
  }

  @Test
  void aNeighbourWithoutTheComparedFigureIsLeftOutInsteadOfFailingLater() throws IOException {
    var m =
        open(STEADY, PICKUP,
            n -> ((ObjectNode) n.at("/reporting/actors/0/base/indicators")).remove("npv"));
    assertEquals(0, compared(m));
    assertTrue(m.notes().getFirst().contains("could not be read"));
  }

  @Test
  void theCommonRateIsTheDocumentedDefaultAndCanBeConfigured() throws IOException {
    var zip = sample("cash-flow-results.zip");
    var five = all(INPUTS.loaded(zip, null, STEADY).adapter());
    assertEquals(
        "Net present value at 5%", five.blocks().get("comparison").getFirst().columns().get(2));
    var other = new Inputs(80, new BigDecimal("0.33"));
    var table = all(other.loaded(zip, null, STEADY).adapter()).blocks().get("comparison").getFirst();
    assertEquals("Net present value at 33%", table.columns().get(2));
    var cell = table.rows().getFirst().cells().get(2);
    assertNull(cell.value(), "A rate the file lacks is never filled in");
    assertEquals("N/A: rate not supplied", cell.raw());
  }

  @Test
  void captionsOnlyClaimWhatTheFilesSay() throws IOException {
    var full = all(open(STEADY, PICKUP, n -> {}));
    var chart = full.charts().stream().filter(c -> c.block().equals("comparison")).findFirst();
    assertTrue(chart.orElseThrow().caption().endsWith("list different market changes for them."));
    var same =
        all(open(STEADY, PICKUP, n -> reporting(n).set("markets", INPUTS.mapper.createArrayNode())));
    var plain = same.charts().stream().filter(c -> c.block().equals("comparison")).findFirst();
    assertTrue(plain.orElseThrow().caption().endsWith("a common 5%."), plain.get().caption());
  }

  // --- rates --------------------------------------------------------------------------------

  @ParameterizedTest
  @ValueSource(strings = {"-0.015", "0", "0.1234567890123456", "12.5"})
  void everyOfferedRateIsAccepted(String rate) {
    var n = ledger();
    ((ObjectNode) n.at("/reporting/actors/0/alternatives/0")).put("rate", new BigDecimal(rate));
    var m = new ReportingAdapter(n);
    for (var choice : m.cashViews().getFirst().rates())
      assertDoesNotThrow(() -> all(m.choose("", choice.key())), choice.key());
    assertTrue(
        m.cashViews().getFirst().rates().stream()
            .anyMatch(r -> !r.key().isEmpty() && new BigDecimal(r.key()).compareTo(new BigDecimal(rate)) == 0));
    // The same rate written another way is still the same rate.
    if (rate.equals("12.5")) assertDoesNotThrow(() -> all(m.choose("", "12.500")));
  }

  @ParameterizedTest
  @ValueSource(strings = {"-1", "-2", "101"})
  void impossibleRatesInAFileAreRefused(String rate) {
    var n = ledger();
    ((ObjectNode) n.at("/reporting/actors/0/alternatives/0")).put("rate", new BigDecimal(rate));
    assertThrows(Problem.class, () -> new ReportingAdapter(n));
  }

  @Test
  void aBreakEvenRateOutsideTheCurveIsDescribedAsSuch() {
    var n = ledger();
    ((ObjectNode) n.at("/reporting/actors/0/base/indicators")).put("irr", new BigDecimal("9.5"));
    var chart = all(new ReportingAdapter(n)).charts().stream().filter(c -> c.block().equals("rates"));
    String caption = chart.findFirst().orElseThrow().caption();
    assertTrue(caption.contains("950%, which lies outside the rates of this curve."), caption);
    assertFalse(caption.contains("crosses zero"));
  }

  // --- dates and durations --------------------------------------------------------------------

  static List<Arguments> durations() {
    return List.of(
        Arguments.of("4294967297", "month"), // 1 after a careless conversion to int
        Arguments.of("0", "month"),
        Arguments.of("-3", "month"),
        Arguments.of("1201", "month"),
        Arguments.of("101", "year"),
        Arguments.of("3", "fortnight"),
        Arguments.of("1.5", "year"));
  }

  @ParameterizedTest
  @MethodSource("durations")
  void impossibleDurationsAreRefused(String amount, String unit) throws IOException {
    assertThrows(
        Problem.class,
        () ->
            open(SINGLE, SINGLE,
                n ->
                    ((ObjectNode) n.at("/reporting/duration"))
                        .put("amount", new BigDecimal(amount))
                        .put("unit", unit)));
  }

  @Test
  void datesNoAxisCouldShowAreRefused() {
    var n = ledger();
    ((ObjectNode) n.at("/reporting/actors/0")).put("valuationDate", "0227-01-01");
    var e = assertThrows(Problem.class, () -> new ReportingAdapter(n));
    assertTrue(e.getMessage().contains("between 1900 and 2200"), e.getMessage());
  }

  // --- value models ---------------------------------------------------------------------------

  /** Two small models that differ in one activity name. */
  private static JsonNode model(String activity) {
    var root = (ObjectNode) INPUTS.json(bytes("hvac.json"));
    for (var e : root.findParents("@type"))
      if (e.path("@type").asText().endsWith("ValueActivity")) {
        ((ObjectNode) e).put("name", activity);
        break;
      }
    return INPUTS.mapper.createObjectNode().set("model", root);
  }

  private static ObjectNode sequence(String... sources) {
    var root = INPUTS.mapper.createObjectNode();
    var periods = root.putObject("reporting").putArray("periods");
    var actors = ((ObjectNode) root.get("reporting")).putArray("actors");
    actors.addObject().putObject("base");
    for (int i = 0; i < sources.length; i++)
      periods.addObject().put("variant", sources[i]).put("source", sources[i])
          .putObject("period").put("name", "P" + (i + 1))
          .put("startDate", (2027 + i) + "-01-01").put("endDateExclusive", (2028 + i) + "-01-01");
    return root;
  }

  @Test
  void aVariantThatReturnsAtTheEndIsTheOneShownFirst() {
    var files = Map.of("A", model("First way"), "B", model("Second way"));
    var people = new HashSet<String>();
    new HvacAdapter(files.get("A").get("model")).actors().forEach(a -> people.add(a.id()));
    var aba = ContractModels.read(sequence("A", "B", "A"), people, files::get);
    assertEquals(List.of("model-1", "model-2"), aba.stream().map(ValueGraph.Version::key).toList());
    assertEquals("A (P1, P3)", aba.getFirst().label());
    var ab = ContractModels.read(sequence("A", "B"), people, files::get);
    assertEquals(List.of("model-2", "model-1"), ab.stream().map(ValueGraph.Version::key).toList());
  }

  @Test
  void aSelectionWithoutAnyDrawingGetsAnHonestOverview() {
    var drawing = new HvacAdapter(INPUTS.json(bytes("hvac.json"))).diagram();
    var outsider = List.of(new Actor("someone-else", "Someone Else", "Actor", ""));
    var g =
        ContractModels.graph("T", List.of(new ValueGraph.Version("model-1", "", drawing)), outsider);
    assertEquals(List.of("Someone Else"), g.nodes().stream().map(ValueGraph.Node::name).toList());
    assertTrue(g.versions().getFirst().note().contains("none of the selected participants"));
  }
}
