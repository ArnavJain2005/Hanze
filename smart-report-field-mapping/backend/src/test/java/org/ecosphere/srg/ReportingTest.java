package org.ecosphere.srg;

import static org.ecosphere.srg.Fixtures.*;
import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.node.*;
import java.io.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Uses the invented bike repair results from try-it, written by tests/make_cash_flow_sample.py. */
class ReportingTest {
  private static final String STEADY = "evaluations/01-steady.json",
      PICKUP = "evaluations/02-pickup.json",
      WORKSHOP = "act-workshop",
      RIDERS = "seg-riders",
      COURIER = "act-courier";
  private static final String ALL =
      "# Cash flow\n{{> actors}}\n{{> statement}}\n{{> timeline}}\n{{> payments}}\n{{> balances}}\n"
          + "{{> indicators}}\n{{> rates}}\n{{> returns}}\n{{> comparison}}";

  static byte[] sample(String name) {
    try {
      return Files.readAllBytes(Path.of("..", "try-it", name));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static ModelAdapter open(String entry) {
    return INPUTS.loaded(sample("cash-flow-results.zip"), null, entry).adapter();
  }

  private static ObjectNode ledger() {
    return (ObjectNode) INPUTS.json(sample("cash-flow-ledger.json"));
  }

  private static ReportView view(ModelAdapter m, String... ids) {
    return m.project(m.selection(ids.length == 0 ? null : List.of(ids)));
  }

  private static Cell cell(ReportView v, String block, String row, int column) {
    return v.blocks().get(block).stream()
        .flatMap(t -> t.rows().stream())
        .filter(r -> r.label().equals(row))
        .findFirst()
        .orElseThrow(() -> new AssertionError("No row " + row))
        .cells()
        .get(column);
  }

  private static void money(String expected, Cell c) {
    assertEquals(0, new BigDecimal(expected).compareTo(c.value()), c.raw());
  }

  private static <T> T chart(ReportView v, Class<T> type, String block) {
    return v.charts().stream()
        .filter(c -> type.isInstance(c) && c.block().equals(block))
        .map(type::cast)
        .findFirst()
        .orElseThrow();
  }

  private static String html(ReportView v, String layout) {
    return new Renderer(1200000).render(v, layout, "en-GB");
  }

  @Test
  void ledgerKeepsBothPaybackDatesAndHasNoPeriods() {
    var v = view(INPUTS.model(sample("cash-flow-ledger.json")));
    assertFalse(v.blocks().containsKey("statement"));
    assertFalse(v.blocks().containsKey("timeline"));
    assertEquals("1 Jan 2032", cell(v, "indicators", "Paid back on", 0).raw());
    assertEquals("1 Jan 2033", cell(v, "indicators", "Paid back on, discounted", 0).raw());
    var balance = chart(v, CashChart.Balance.class, "balances");
    assertEquals(8, balance.points().size());
    assertNotEquals(balance.payback(), balance.discountedPayback());
    var profile = chart(v, CashChart.Profile.class, "rates");
    assertNotNull(profile.irr());
    var doc = Jsoup.parse(html(v, "# Bike\n{{> balances}}\n{{> rates}}"));
    assertTrue(doc.select(".visual-card h3").eachText().contains("Running cash balance"));
    assertTrue(doc.text().contains("/reporting/actors/0/base/npvProfile"));
  }

  @Test
  void everyDisplayedFigureComesFromItsStatedPlace() throws Exception {
    var archive = new HashMap<String, com.fasterxml.jackson.databind.JsonNode>();
    try (var zip = new ZipInputStream(new ByteArrayInputStream(sample("cash-flow-results.zip")))) {
      for (var e = zip.getNextEntry(); e != null; e = zip.getNextEntry()) {
        var json = INPUTS.json(zip.readAllBytes());
        archive.put(e.getName(), json);
        archive.put(e.getName().replaceFirst("^.*/", ""), json);
      }
    }
    int checked = 0;
    for (String entry : List.of(STEADY, PICKUP, "ledger.json", "singles/02-pickup.json"))
      for (var tables : view(open(entry)).blocks().values())
        for (var table : tables)
          for (var row : table.rows())
            for (var c : row.cells()) {
              if (c.value() == null) continue;
              String[] at =
                  c.pointer().contains("#")
                      ? c.pointer().split("#")
                      : new String[] {entry, c.pointer()};
              var source = archive.get(at[0]).at(at[1]);
              assertTrue(source.isNumber(), c.pointer());
              assertEquals(0, source.decimalValue().compareTo(c.value()), c.pointer());
              checked++;
            }
    assertTrue(checked > 200, "Only " + checked + " figures checked");
  }

  @Test
  void statementUsesNetCashAndSkipsAbsentPeriods() {
    var v = view(open(PICKUP));
    // 60,000 earned less 22,500 spent, plus 3,000 for equipment sold.
    money("40500", cell(v, "statement", "Net cash flow (EUR)", 1));
    money("19500", cell(v, "statement", "Net cash flow (EUR)", 2));

    var courier = view(open(PICKUP).choose(COURIER, null));
    var table = courier.blocks().get("statement").getFirst();
    assertEquals(List.of("Jul 2027–Dec 2028", "Total"), table.columns());
    assertTrue(
        chart(courier, CashChart.Groups.class, "statement")
            .caption()
            .contains("Takes no part in: Jan–Jun 2027."));
  }

  @Test
  void rateChoiceChangesPresentValuesButNotPayments() {
    var own = view(open(PICKUP));
    var zero = view(open(PICKUP).choose(WORKSHOP, "0"));
    String last = "1 Jan 2029 · Operating result of period 2";
    assertEquals(cell(own, "payments", last, 0).value(), cell(zero, "payments", last, 0).value());
    assertNotEquals(
        cell(own, "payments", last, 2).value(), cell(zero, "payments", last, 2).value());
    for (var p : chart(zero, CashChart.Balance.class, "balances").points()) {
      assertEquals(0, p.nominal().compareTo(p.discounted()));
      assertEquals(0, p.gap().signum());
    }
    assertEquals(
        cell(own, "indicators", "Yearly return at break-even, IRR (%)", 0).value(),
        cell(zero, "indicators", "Yearly return at break-even, IRR (%)", 0).value());
    // Each participant's own-rate overview must not follow the comparison rate.
    assertEquals(
        cell(own, "returns", "Repair workshop", 1).value(),
        cell(zero, "returns", "Repair workshop", 1).value());
  }

  @Test
  void missingResultsShowAReasonAndNeverZero() {
    var v = view(open(STEADY));
    var irr = cell(v, "indicators", "Yearly return at break-even, IRR (%)", 0);
    assertNull(irr.value());
    assertEquals("N/A: all cash flows have one sign", irr.raw());
    assertEquals(
        "N/A: no investment to recover", cell(v, "indicators", "Paid back on", 0).raw());
    var profile = chart(v, CashChart.Profile.class, "rates");
    assertNull(profile.irr());
    assertTrue(profile.caption().contains("all cash flows have one sign"));
    assertNull(chart(v, CashChart.Balance.class, "balances").payback());
    assertTrue(html(v, ALL).contains("N/A: all cash flows have one sign"));
  }

  @Test
  void evaluationsAreComparedAtOwnAndCommonRate() {
    var v = view(open(PICKUP));
    var steady = view(open(STEADY));
    assertEquals(
        cell(steady, "indicators", "Net present value (NPV) (EUR)", 0).value(),
        cell(v, "comparison", "Steady workshop", 1).value());
    var chart = chart(v, CashChart.Groups.class, "comparison");
    assertEquals(2, chart.categories().size());
    // Two results are called 02-pickup.json, so the source must name the folder too.
    assertTrue(
        cell(steady, "comparison", "Pickup service", 1).pointer().startsWith(PICKUP + "#"));
    assertEquals("At 5%", chart.series().get(1).name());
    assertEquals(2, chart(v, CashChart.Timeline.class, "timeline").lanes().size());

    var courier = view(open(PICKUP).choose(COURIER, null));
    assertEquals("Absent", cell(courier, "comparison", "Steady workshop", 1).raw());
    assertTrue(
        courier.charts().stream().noneMatch(c -> c.block().equals("comparison")),
        "One evaluation is not a comparison");
  }

  @Test
  void singleResultShowsPerMemberOnlyForGroups() {
    var v = view(open("singles/02-pickup.json"));
    money("3800", cell(v, "statement", "Repair workshop", 3));
    var groups = v.blocks().get("statement").get(1);
    assertEquals(1, groups.rows().size());
    money("-20", groups.rows().getFirst().cells().get(1));
    money("1500", cell(v, "comparison", "Workshop only", 2));
    assertEquals("3 months", v.period());
    assertTrue(open("singles/02-pickup.json").cashViews().isEmpty());
    assertThrows(Problem.class, () -> open("singles/02-pickup.json").choose(null, "0.05"));
  }

  @Test
  void selectionHidesOtherParticipantsAndChartsFollowSections() {
    var m = open(PICKUP);
    var selected = Set.of(WORKSHOP);
    var v = m.project(selected);
    String page = html(v, ALL);
    m.checkDisclosure(selected, page);
    assertFalse(page.contains("More riders"));
    assertFalse(page.contains(RIDERS));
    assertEquals("Selected participant report", v.name());
    assertThrows(Problem.class, () -> m.choose(COURIER, null).project(selected));

    var titles = Jsoup.parse(html(v, "# One\n{{> rates}}")).select(".visual-card h3").eachText();
    assertTrue(titles.contains("Net present value at each interest rate"));
    assertFalse(titles.contains("Running cash balance"));
  }

  @Test
  void reportIsRepeatableAndEachBlockRenders() {
    String first = html(view(open(PICKUP)), ALL);
    assertEquals(first, html(view(open(PICKUP)), ALL));
    assertEquals(5, Jsoup.parse(first).select("img.visual-img").size());
  }

  @Test
  void missingResultLeavesAGapInTheBars() throws Exception {
    var full = bars(100, 50, 80);
    var gap = bars(100, Double.NaN, 80);
    int third = full.getWidth() / 3;
    assertTrue(differs(full, gap, third, 2 * third), "The missing bar is not drawn");
    assertFalse(differs(full, gap, 0, third), "The scale and other bars stay the same");
    assertFalse(differs(full, gap, 2 * third + 40, full.getWidth()));
    assertTrue(differs(bars(100, 0, 80), gap, third, 2 * third), "A gap is not a zero");
  }

  private static java.awt.image.BufferedImage bars(double... values) throws Exception {
    String uri =
        BarChart.grouped(
                List.of("A", "B", "C"),
                List.of(
                    new BarChart.Group(
                        "NPV",
                        Arrays.stream(values)
                            .mapToObj(v -> Double.isNaN(v) ? null : BigDecimal.valueOf(v))
                            .toList())),
                "EUR",
                new java.text.DecimalFormat("#,##0.##"))
            .getFirst();
    byte[] png = Base64.getDecoder().decode(uri.substring(uri.indexOf(',') + 1));
    return javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(png));
  }

  private static boolean differs(
      java.awt.image.BufferedImage a, java.awt.image.BufferedImage b, int from, int to) {
    for (int x = from; x < to; x++)
      for (int y = 0; y < a.getHeight(); y++) if (a.getRGB(x, y) != b.getRGB(x, y)) return true;
    return false;
  }

  private static List<String> types(ReportView v, String layout) {
    return new Renderer(1200000)
        .catalog(v, layout, "en-GB").stream().map(Visuals.Candidate::type).toList();
  }

  @Test
  void chartsCanBeChosenRetitledAndPlaced() {
    String layout =
        "!layout 2\n!visual balances-line {\"type\":\"balances-line\",\"title\":\"Our cash\"}\n"
            + "# Pickup\n{{> visual balances-line}}\n{{> balances}}\n{{> payments}}\n{{> rates}}";
    for (String rate : new String[] {null, "0"}) {
      var doc = Jsoup.parse(html(view(open(PICKUP).choose(WORKSHOP, rate)), layout));
      assertEquals(List.of("Our cash"), doc.select(".visual-card h3").eachText());
      var card = doc.selectFirst(".visual-card");
      var table = doc.selectFirst("table:not(.source)");
      assertTrue(doc.getAllElements().indexOf(card) < doc.getAllElements().indexOf(table));
      assertTrue(card.text().matches("(?s).*S[0-9]+.*"), "The chart names its sources");
    }
    var offered = new Renderer(1200000).catalog(view(open(PICKUP)), ALL, "en-GB");
    assertEquals(
        List.of(
            "statement-bars", "timeline-lanes", "balances-line", "rates-curve", "comparison-bars"),
        offered.stream()
            .filter(Visuals.Candidate::recommended)
            .map(Visuals.Candidate::type)
            .toList());
    assertEquals(List.of("diagram"), types(view(open(PICKUP)), "# A\n{{> payments}}"));
    String noTable =
        "!layout 2\n!visual rates-curve {\"type\":\"rates-curve\"}\n# A\n{{> payments}}\n"
            + "{{> visual rates-curve}}";
    assertThrows(Problem.class, () -> html(view(open(PICKUP)), noTable));
  }

  @Test
  void chartNeedsEverySplitTableItPlots() {
    var v = view(open(PICKUP));
    var keys = v.blocks().get("timeline").stream().map(t -> t.key("timeline")).toList();
    assertEquals(2, Set.copyOf(keys).size());
    String one = "!layout 2\n# A\n{{> table timeline " + keys.get(0) + "}}";
    assertFalse(types(v, one).contains("timeline-lanes"), "A hidden lane must not be plotted");
    assertTrue(
        types(v, one + "\n{{> table timeline " + keys.get(1) + "}}").contains("timeline-lanes"));
  }

  @Test
  void tableKeysDoNotDependOnParticipantOrRate() {
    var keys = new HashSet<String>();
    for (var m :
        List.of(open(PICKUP), open(PICKUP).choose(COURIER, null), open(PICKUP).choose(null, "0")))
      keys.add(view(m).blocks().get("payments").getFirst().key("payments"));
    assertEquals(1, keys.size());
  }

  @ParameterizedTest
  @ValueSource(strings = {"0.051", "7", "-0.05", "own", "1e9"})
  void onlySuppliedRatesAreAccepted(String rate) {
    assertThrows(Problem.class, () -> open(PICKUP).choose(WORKSHOP, rate));
  }

  @Test
  void inconsistentFilesAreRejected() {
    var version = ledger();
    ((ObjectNode) version.get("reporting")).put("reportVersion", "2.0");
    var rate = ledger();
    ((ObjectNode) rate.at("/reporting/actors/0")).put("appliedAnnualRate", 0.07);
    var twice = ledger();
    var actors = (ArrayNode) twice.at("/reporting/actors");
    actors.add(actors.get(0).deepCopy());
    var order = ledger();
    ((ObjectNode) order.at("/reporting/actors/0/base/balances/1")).put("date", "2027-01-01");
    var gone = ledger();
    ((ObjectNode) gone.at("/reporting/actors/0/base/indicators")).remove("npv");
    for (var n : List.of(version, rate, twice, order, gone))
      assertThrows(Problem.class, () -> view(new ReportingAdapter(n)));
  }

  @Test
  void archiveOpensOnlyListedFiles() throws Exception {
    var zip = sample("cash-flow-results.zip");
    assertEquals(5, ResultArchive.read(zip, INPUTS).listing().size());
    assertEquals(
        "ENTRY_REQUIRED",
        assertThrows(Problem.class, () -> INPUTS.loaded(zip, null, null)).code);
    assertThrows(Problem.class, () -> open("index.json"));
    assertThrows(Problem.class, () -> open("../ledger.json"));
    assertThrows(Problem.class, () -> ResultArchive.read(zip("a.json", "{}"), INPUTS));
    assertThrows(Problem.class, () -> ResultArchive.read(zip("../index.json", "{}"), INPUTS));
    String missing = "{\"reports\":[{\"file\":\"x.json\",\"label\":\"X\",\"kind\":\"single\"}]}";
    assertThrows(Problem.class, () -> ResultArchive.read(zip("index.json", missing), INPUTS));
    var large = zip("notes.txt", "0".repeat(2_097_153));
    assertThrows(Problem.class, () -> ResultArchive.read(large, INPUTS));
    var index = "{\"reportVersion\":\"1.1\",\"reports\":[]}".getBytes(StandardCharsets.UTF_8);
    assertTrue(
        assertThrows(Problem.class, () -> INPUTS.model(index)).getMessage().contains("whole ZIP"));
  }

  private static byte[] zip(String name, String text) throws IOException {
    var out = new ByteArrayOutputStream();
    try (var zip = new ZipOutputStream(out)) {
      zip.putNextEntry(new ZipEntry(name));
      zip.write(text.getBytes(StandardCharsets.UTF_8));
      zip.closeEntry();
    }
    return out.toByteArray();
  }
}
