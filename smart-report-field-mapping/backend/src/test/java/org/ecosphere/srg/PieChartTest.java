package org.ecosphere.srg;

import static org.ecosphere.srg.Fixtures.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;
import javax.imageio.ImageIO;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;

/** A pie chart is offered only when the file shows that the slices make up a whole. */
class PieChartTest {
  private static final Renderer RENDERER = new Renderer(1200000);

  private static Visuals.Candidate pie(ReportView view, String section) {
    var found =
        RENDERER.catalog(view, "# T\n{{> " + section + "}}", "en-GB").stream()
            .filter(c -> c.kind().equals("pie"))
            .toList();
    assertTrue(found.size() <= 1);
    return found.isEmpty() ? null : found.getFirst();
  }

  private static List<String> labels(Visuals.Candidate c) {
    return c.measureOptions().stream().map(Visuals.Option::label).toList();
  }

  private static String key(Visuals.Candidate c, String label) {
    return c.measureOptions().stream()
        .filter(o -> o.label().equals(label))
        .findFirst()
        .orElseThrow()
        .key();
  }

  private static org.jsoup.nodes.Element card(ReportView view, String section, String settings) {
    var html =
        RENDERER.render(
            view,
            "!layout 2\n!visual p {" + settings + "}\n# T\n{{> " + section + "}}\n{{> visual p}}",
            "en-GB");
    return Jsoup.parse(html).selectFirst(".visual-card");
  }

  /** One participant with a row per label; each row holds one figure for every period. */
  private static ReportView metrics(String unit, int periods, Object... labelsAndValues) {
    var rows = new ArrayList<Row>();
    for (int i = 0; i < labelsAndValues.length; i += 2) {
      String label = (String) labelsAndValues[i];
      var cells = new ArrayList<Cell>();
      for (String v : ((String) labelsAndValues[i + 1]).split(" "))
        cells.add(
            v.equals("-")
                ? Cell.text("site", label, "", "missing", "")
                : new Cell(
                    "site", label, "", "", "", false, unit, new BigDecimal(v), "/x", false, v));
      rows.add(new Row(label, cells));
    }
    var columns = List.of("2026", "2027", "2028").subList(0, periods);
    return new ReportView(
        "Model", "EUR", "2026", "", List.of(new Actor("site", "Site", "Actor", "")),
        Map.of("metrics", List.of(new Table("Site", columns, rows, "site", ""))));
  }

  @Test
  void costLinesThatAddUpToTheYearTotalMakeAPie() {
    var a = new VppAdapter(vpp());
    var view = a.project(a.selection(null));
    var c = pie(view, "financials");
    assertEquals("financials-pie", c.type());
    assertFalse(c.recommended(), "A pie chart is an explicit choice");
    assertEquals(1, c.maxMeasures());
    // Only FlexPool has several cost or revenue lines. One line alone is not a breakdown.
    assertEquals(10, c.measureOptions().size());
    assertTrue(labels(c).stream().allMatch(l -> l.startsWith("FlexPool VPP · ")));
    assertTrue(labels(c).contains("FlexPool VPP · Revenue · 2031"));

    var card = card(view, "financials", "\"type\":\"financials-pie\"");
    assertEquals("Expenses by item — FlexPool VPP, 2027", card.selectFirst("h3").text());
    assertEquals(
        "Expenses by item — FlexPool VPP, 2027. Pie chart (EUR): Flexibility remuneration 165,000;"
            + " Platform fixed expenses 180,000; Telemetry and gateways 21,000. Total 366,000.",
        card.selectFirst("img").attr("alt"));
    assertTrue(card.selectFirst(".visual-refs").text().startsWith("Plotted figures: S"));

    String other = key(c, "FlexPool VPP · Revenue · 2031");
    var chosen =
        card(view, "financials", "\"type\":\"financials-pie\",\"measures\":[\"" + other + "\"]");
    assertEquals("Revenue by item — FlexPool VPP, 2031", chosen.selectFirst("h3").text());
  }

  @Test
  void aLossLeavesNothingToSplit() {
    var a = new HvacAdapter(INPUTS.json(bytes("hvac.json")));
    var view = a.project(a.selection(null));
    // The VPP and the home owners make a loss, and the ICT provider has no expenses.
    assertEquals(
        List.of("1 Balance- responsible retailers · Revenue"), labels(pie(view, "period")));

    var loser =
        a.actors().stream().filter(x -> x.name().contains("Home owners")).findFirst().orElseThrow();
    var alone = a.project(Set.of(loser.id()));
    assertNull(pie(alone, "period"));
    assertThrows(Problem.class, () -> card(alone, "period", "\"type\":\"period-pie\""));
  }

  @Test
  void excludedParticipantsNeverAppear() {
    var a = new VppAdapter(vpp());
    var selected = Set.of("act-aggregator", "ms-households");
    var view = a.project(selected);
    var c = pie(view, "financials");
    // Two of the three revenue lines come from hidden parties, so revenue has no full breakdown.
    assertTrue(labels(c).stream().allMatch(l -> l.contains("Expenses")), labels(c).toString());
    var html =
        RENDERER.render(
            view,
            "!layout 2\n!visual p {\"type\":\"financials-pie\"}\n# T\n{{> financials}}\n{{> visual"
                + " p}}",
            "en-GB");
    a.checkDisclosure(selected, html);

    String hidden = key(pie(a.project(a.selection(null)), "financials"), "FlexPool VPP · Revenue · 2027");
    assertThrows(
        Problem.class,
        () ->
            card(view, "financials",
                "\"type\":\"financials-pie\",\"measures\":[\"" + hidden + "\"]"));
  }

  @Test
  void otherFilesNeedAStatedWhole() {
    var c = pie(metrics("MWh", 1, "Solar", "30", "Wind", "50", "Hydro", "20", "All", "100"), "metrics");
    assertEquals(List.of("Site · All · 2026"), labels(c));
    assertNotNull(pie(metrics("%", 1, "Solar", "33.3", "Wind", "33.3", "Hydro", "33.4"), "metrics"));

    // No total, a wrong total, a negative part, a missing part, or a single part.
    assertNull(pie(metrics("MWh", 1, "Solar", "30", "Wind", "50"), "metrics"));
    assertNull(pie(metrics("MWh", 1, "Solar", "30", "Wind", "50", "All", "90"), "metrics"));
    assertNull(pie(metrics("MWh", 1, "Solar", "110", "Wind", "-10", "All", "100"), "metrics"));
    assertNull(pie(metrics("MWh", 1, "Solar", "50", "Wind", "50", "Hydro", "-", "All", "100"), "metrics"));
    assertNull(pie(metrics("MWh", 1, "Solar", "100", "All", "100"), "metrics"));
    assertNull(pie(metrics("%", 1, "Solar", "40", "Wind", "50"), "metrics"));
  }

  @Test
  void aSumThatHoldsInOnePeriodOnlyIsACoincidence() {
    assertNull(pie(metrics("jobs", 2, "A", "2 2", "B", "3 3", "C", "5 6"), "metrics"));
    assertEquals(
        2, pie(metrics("jobs", 2, "A", "2 2", "B", "3 4", "C", "5 6"), "metrics").measureOptions().size());
  }

  @Test
  void tooManySlicesGiveNoPie() {
    var six = new ArrayList<Object>();
    for (int i = 0; i < 6; i++) six.addAll(List.of("P" + i, "10"));
    var seven = new ArrayList<>(six);
    six.addAll(List.of("All", "60"));
    seven.addAll(List.of("P6", "10", "All", "70"));
    assertNotNull(pie(metrics("MWh", 1, six.toArray()), "metrics"));
    assertNull(pie(metrics("MWh", 1, seven.toArray()), "metrics"));
  }

  @Test
  void sliceSizesFollowTheFigures() throws Exception {
    var view = metrics("MWh", 1, "Solar", "75", "Wind", "25", "Idle", "0", "All", "100");
    var card = card(view, "metrics", "\"type\":\"metrics-pie\"");
    assertFalse(card.selectFirst("img").attr("alt").contains("Idle"), "Zero has no slice");
    String src = card.selectFirst("img").attr("src");
    var img =
        ImageIO.read(
            new ByteArrayInputStream(
                Base64.getDecoder().decode(src.substring("data:image/png;base64,".length()))));
    var pixels = new HashMap<Integer, Integer>();
    for (int y = 0; y < img.getHeight(); y++)
      for (int x = 0; x < 420; x++) pixels.merge(img.getRGB(x, y) & 0xffffff, 1, Integer::sum);
    var top =
        pixels.entrySet().stream()
            .filter(e -> e.getKey() != 0xffffff)
            .sorted(Map.Entry.<Integer, Integer>comparingByValue().reversed())
            .limit(2)
            .map(Map.Entry::getValue)
            .collect(Collectors.toList());
    assertEquals(3.0, top.get(0) / (double) top.get(1), 0.1);
  }
}
