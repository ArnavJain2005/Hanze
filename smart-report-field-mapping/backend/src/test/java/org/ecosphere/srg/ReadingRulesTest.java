package org.ecosphere.srg;

import static org.ecosphere.srg.Fixtures.*;
import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.*;
import org.ecosphere.srg.findings.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** How unfamiliar files, graph exports and findings keep units, periods and identities apart. */
class ReadingRulesTest {
  private static Inputs.Loaded load(String json) {
    return INPUTS.loaded(json.getBytes(StandardCharsets.UTF_8), null);
  }

  private static List<Table> tables(ModelAdapter m) {
    return m.project(m.selection(null)).blocks().get("metrics");
  }

  private static List<Row> rows(ModelAdapter m) {
    return tables(m).stream().flatMap(t -> t.rows().stream()).toList();
  }

  private static List<String> values(Row r) {
    return r.cells().stream().map(c -> c.value().toPlainString()).toList();
  }

  // --- period columns ------------------------------------------------------------------------

  @Test
  void aMatrixKeepsTheUnitOfEachRecord() {
    var m =
        load(
                "{\"rows\":[{\"site\":\"A\",\"unit\":\"MWh\",\"2027\":1,\"2028\":2},"
                    + "{\"site\":\"B\",\"unit\":\"EUR\",\"2027\":3,\"2028\":4}]}")
            .adapter();
    assertEquals(List.of("A", "B"), m.actors().stream().map(Actor::name).toList());
    var rows = rows(m);
    assertEquals(
        List.of("MWh", "EUR"), rows.stream().map(r -> r.cells().getFirst().unit()).toList());
    assertNotEquals(rows.get(0).measureKey(), rows.get(1).measureKey(), "MWh and EUR never merge");
    assertEquals("/rows/1/2028", rows.get(1).cells().get(1).pointer());
  }

  @Test
  void numbersThatDescribeTheRecordAreNotPeriods() {
    var m =
        load(
                "{\"rows\":[{\"site\":\"A\",\"id\":71,\"count\":9,\"2027\":1,\"2028\":2},"
                    + "{\"site\":\"B\",\"id\":72,\"count\":9,\"2027\":3,\"2028\":4}]}")
            .adapter();
    for (var t : tables(m)) assertEquals(List.of("2027", "2028"), t.columns());
    assertTrue(
        m.notes().getFirst().endsWith("other details: id, count."), m.notes().toString());
  }

  @Test
  void periodsBelowDifferentParentsAreDifferentMeasures() {
    var m =
        load(
                "{\"rows\":[{\"site\":\"A\",\"budget\":{\"2027\":10,\"2028\":20},"
                    + "\"actual\":{\"2027\":11,\"2028\":19}}]}")
            .adapter();
    var rows = rows(m);
    assertEquals(List.of("Budget", "Actual"), rows.stream().map(Row::label).toList());
    assertEquals(List.of("11", "19"), values(rows.get(1)));
  }

  // --- percentages ---------------------------------------------------------------------------

  @Test
  void anUnclearPercentageIsShownAsStoredWithAQuestion() {
    var early = IntStream.range(0, 45).mapToObj(i -> "0.5").collect(Collectors.toList());
    var unclear = load(percentages(early));
    var row = rows(unclear.adapter()).getFirst();
    assertEquals("", row.cells().getFirst().unit());
    assertFalse(row.cells().getFirst().fractionalPercent());
    assertTrue(unclear.plan().notes().stream().anyMatch(n -> n.contains("percentages or fractions")));
    // One value above 1, long after the first forty, settles it: these are percentages.
    early.add("72");
    var clear = load(percentages(early));
    var cells = rows(clear.adapter()).getFirst().cells();
    assertEquals("%", cells.getFirst().unit());
    assertFalse(cells.getFirst().fractionalPercent());
    assertEquals("0.5", cells.getFirst().value().toPlainString());
  }

  private static String percentages(List<String> values) {
    var rows = new ArrayList<String>();
    for (int i = 0; i < values.size(); i++)
      rows.add(
          "{\"site\":\"S" + i % 23 + "\",\"year\":\"" + (2000 + i / 23) + "\",\"share_pct\":"
              + values.get(i) + "}");
    return "{\"rows\":[" + String.join(",", rows) + "]}";
  }

  // --- identities and duplicates ---------------------------------------------------------------

  @Test
  void aNumberCanIdentifyAParticipant() {
    var m =
        load(
                "{\"rows\":[{\"siteId\":101,\"year\":\"2027\",\"output\":5},"
                    + "{\"siteId\":102,\"year\":\"2027\",\"output\":6}]}")
            .adapter();
    assertEquals(List.of("101", "102"), m.actors().stream().map(Actor::id).toList());
    assertEquals(List.of("Output", "Output"), rows(m).stream().map(Row::label).toList());
  }

  private static ObjectNode spec(String dimension, String unitField) {
    var m = INPUTS.mapper.createObjectNode();
    m.put("schema", "srg-map/1").put("title", "T").put("collection", "$[]").put("owner", "/id")
        .put("period", "/p").put("dimension", dimension);
    m.putArray("measures").addObject().put("field", "/v").put("label", "V").put("unit", "EUR")
        .put("unitField", unitField).put("scale", "asStored");
    return m;
  }

  private static JsonNode json(String text) {
    return INPUTS.json(text.getBytes(StandardCharsets.UTF_8));
  }

  @Test
  void anIdenticalDuplicateIsReadOnceAndAConflictIsRefused() {
    String one = "{\"id\":\"A\",\"p\":\"2027\",\"v\":5}";
    var m = new MappedAdapter(json("[" + one + "," + one.replace("5", "5.0") + "]"), spec("", ""));
    assertEquals(List.of("5"), values(rows(m).getFirst()));
    assertEquals(
        List.of("One record repeats a figure with the same value. It is shown once."), m.notes());
    assertThrows(
        Problem.class,
        () -> new MappedAdapter(json("[" + one + "," + one.replace("5", "6") + "]"), spec("", "")));
    // Opened without a mapping, the same conflict asks a person to choose the fields.
    var e =
        assertThrows(
            Problem.class,
            () ->
                load("[{\"site\":\"A\",\"year\":\"2027\",\"v\":5},{\"site\":\"A\",\"year\":\"2027\",\"v\":6}]"));
    assertEquals("MAPPING_REQUIRED", e.code);
  }

  @Test
  void separatorsInsideNamesCannotMergeTwoMeasures() {
    var m =
        new MappedAdapter(
            json(
                "[{\"id\":\"A\",\"p\":\"1\",\"v\":5,\"d\":\"x · y\",\"u\":\"z\"},"
                    + "{\"id\":\"A\",\"p\":\"1\",\"v\":6,\"d\":\"x\",\"u\":\"y · z\"}]"),
            spec("/d", "/u"));
    assertEquals(2, rows(m).stream().map(Row::measureKey).distinct().count());
  }

  @Test
  void anUnknownVersionOfTheAppsOwnFormatIsNotReadAsAnythingElse() {
    var e =
        assertThrows(
            Problem.class, () -> load("{\"schema\":\"srg-series/2\",\"rows\":[{\"a\":\"x\",\"v\":1}]}"));
    assertTrue(e.getMessage().contains("cannot read that version"));
  }

  // --- graph exports ---------------------------------------------------------------------------

  private static ObjectNode hvac() {
    return (ObjectNode) INPUTS.json(bytes("hvac.json"));
  }

  @Test
  void otherResultNamesAreEachListedOnce() {
    var root = hvac();
    for (var e : root.findParents("name"))
      if (Set.of("TOTAL_REVENUE", "TOTAL_EXPENSES", "NET_VALUE").contains(e.path("name").asText()))
        ((ObjectNode) e).put("name", "MY_" + e.get("name").asText());
    var m = new HvacAdapter(root);
    int perMember = 0;
    for (var t : m.project(m.selection(null)).blocks().get("period")) {
      var keys = t.rows().stream().map(Row::measureKey).toList();
      assertEquals(new HashSet<>(keys).size(), keys.size(), keys.toString());
      if (keys.contains("NET_VALUE_PER_MEMBER")) perMember++;
    }
    assertTrue(perMember > 0, "The sample has market segments");
  }

  private static HvacAdapter withUnits(String... units) {
    var root = hvac();
    int i = 0;
    for (var e : root.findParents("unitOfMeasurement")) {
      ((ObjectNode) e).put("unitOfMeasurement", i < units.length ? units[i] : null);
      i++;
    }
    return new HvacAdapter(root);
  }

  @ParameterizedTest
  @CsvSource({
    "Energy (kWh),Euro (EUR),EUR",
    "kWh,USD,USD",
    "Euro (EUR),US Dollar (USD),EUR",
    "Credits,kWh,CREDITS",
    "kWh,hours,Unit"
  })
  void energyNeverLabelsMoney(String first, String second, String expected) {
    var m = withUnits(first, second);
    assertEquals(expected, m.project(m.selection(null)).currency());
    if (first.contains("EUR"))
      assertTrue(m.notes().getFirst().contains("several currencies (EUR, USD)"));
  }

  // --- findings ----------------------------------------------------------------------------------

  private static Finding change(String unit, String... periodsAndValues) {
    var points = new ArrayList<FindingInput.PointInput>();
    for (int i = 0; i < periodsAndValues.length; i += 2)
      points.add(
          new FindingInput.PointInput(
              periodsAndValues[i], periodsAndValues[i + 1], "a", "x", "/" + i / 2));
    var series =
        new FindingInput.SeriesInput(
            "a", "Alpha", "x", "Output", unit, FindingInput.Aggregation.NON_ADDITIVE, points);
    return FindingsEngine.suggest(new FindingInput("en-GB", List.of(series))).findings().stream()
        .filter(f -> f.ruleId().equals("period-change"))
        .findFirst()
        .orElseThrow();
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "100|150|+50|+50|",
        "80|0|-80|-100|",
        "0|80|+80||the starting value is zero",
        "-10|-5|+5||the starting value is negative",
        "-10|0|+10||the starting value is negative",
        "10|-5|-15||the sign changed",
        "-10|5|+15||the sign changed",
        "0|0|0||the starting value is zero",
        "0.001|0.004|+0.003|+300|"
      })
  void aPercentageChangeIsOnlyGivenWhenItMeansSomething(
      String first, String last, String change, String percentage, String reason) {
    var f = change("EUR", "2027", first, "2028", last);
    assertEquals(change, f.parameters().get("change"));
    assertEquals(percentage == null ? "" : percentage, f.parameters().get("percentage"));
    assertEquals(reason == null ? List.of() : List.of(reason), f.qualityNotes());
    var derived = f.derivedNumbers().getFirst();
    assertEquals(
        0, new BigDecimal(last).subtract(new BigDecimal(first)).compareTo(derived.value()));
    assertEquals(List.of("/1", "/0"), derived.operands().stream().map(Finding.Evidence::pointer).toList());
  }

  @Test
  void aChangeFollowsTheCalendarNotTheFileOrder() {
    var f = change("EUR", "2028-Q1", "30", "2027-Q4", "20", "2027-Q1", "10");
    assertTrue(f.sentence().contains("from 10 EUR in 2027-Q1 to 30 EUR in 2028-Q1"), f.sentence());
    var named = change("EUR", "Start", "30", "Growth", "20");
    assertTrue(named.sentence().contains("from 30 EUR in Start to 20 EUR in Growth"));
  }

  @Test
  void fractionsReachFindingsAsPercentagesAndChangeInPoints() {
    var root =
        json("[{\"id\":\"A\",\"p\":\"2027\",\"v\":0.05},{\"id\":\"A\",\"p\":\"2028\",\"v\":0.08}]");
    var spec = spec("", "");
    ((ObjectNode) spec.at("/measures/0")).put("unit", "%").put("scale", "fraction");
    var m = new MappedAdapter(root, spec);
    var input = FindingsSource.from(m.project(m.selection(null)), "en-GB", Map.of());
    var f =
        FindingsEngine.suggest(input).findings().stream()
            .filter(x -> x.ruleId().equals("period-change"))
            .findFirst()
            .orElseThrow();
    assertTrue(f.sentence().contains("from 5 % in 2027 to 8 % in 2028"), f.sentence());
    assertTrue(f.sentence().contains("a change of +3 percentage points."), f.sentence());
    assertEquals("percentage points", f.derivedNumbers().getFirst().unit());
  }

  @Test
  void aMissingFigureIsNotAZeroInFindings() {
    var cells =
        List.of(
            new Cell("a", "x", "2027", "", "", false, "EUR", BigDecimal.ONE),
            Cell.text("a", "x", "2028", "N/A", "/x"));
    var table = new Table("A", List.of("2027", "2028"), List.of(new Row("X", cells)), "a", "");
    var view =
        new ReportView(
            "T", "EUR", "p", "n", List.of(new Actor("a", "A", "Actor", "")),
            Map.of("metrics", List.of(table)));
    assertEquals(1, FindingsSource.from(view, "en-GB", Map.of()).series().getFirst().points().size());
  }

  @Test
  void idsStayApartForNamesInAnotherScript() {
    var series = new ArrayList<FindingInput.SeriesInput>();
    for (String id : List.of("东", "西"))
      series.add(
          new FindingInput.SeriesInput(
              id, id, "x", "X", "EUR", FindingInput.Aggregation.NON_ADDITIVE,
              List.of(
                  new FindingInput.PointInput("2027", "1", id, "x", ""),
                  new FindingInput.PointInput("2028", "2", id, "x", ""))));
    var ids =
        FindingsEngine.suggest(new FindingInput("en-GB", series)).findings().stream()
            .map(Finding::id)
            .toList();
    assertTrue(ids.stream().noneMatch(i -> i.endsWith("-2") || i.endsWith(":")), ids.toString());
  }
}
