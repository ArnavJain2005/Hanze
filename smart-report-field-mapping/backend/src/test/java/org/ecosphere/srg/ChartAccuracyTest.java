package org.ecosphere.srg;

import static org.ecosphere.srg.Fixtures.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.text.*;
import java.util.*;
import java.util.stream.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** What a chart shows must be exactly what the file says, for whom, when and in which unit. */
class ChartAccuracyTest {
  private static DecimalFormat style(String locale) {
    var f = (DecimalFormat) NumberFormat.getNumberInstance(Locale.forLanguageTag(locale));
    f.setMaximumFractionDigits(2);
    return f;
  }

  private static final DecimalFormat UK = style("en-GB");

  /** A labelled-series file: one row of figures per participant for each metric. */
  private static ReportView series(String periods, String... participants) {
    var json =
        "{\"schema\":\"srg-series/1\",\"name\":\"T\",\"currency\":\"EUR\",\"periods\":["
            + periods + "],\"participants\":[" + String.join(",", participants) + "]}";
    var m = INPUTS.model(json.getBytes(StandardCharsets.UTF_8));
    return m.project(m.selection(null));
  }

  private static String person(String id, String name, String... metrics) {
    return "{\"id\":\"" + id + "\",\"name\":\"" + name + "\",\"role\":\"Member\",\"metrics\":["
        + String.join(",", metrics) + "]}";
  }

  private static String metric(String key, String unit, String values) {
    return "{\"key\":\"" + key + "\",\"label\":\"" + key + "\",\"unit\":\"" + unit
        + "\",\"values\":[" + values + "]}";
  }

  private static ReportView mapped(String json) {
    var m = INPUTS.model(json.getBytes(StandardCharsets.UTF_8));
    return m.project(m.selection(null));
  }

  private static Visuals.Data data(ReportView v) {
    return new Visuals.Data(v, v.blocks(), List.copyOf(v.blocks().keySet()), UK);
  }

  private static int width(String image) throws Exception {
    var bytes = Base64.getDecoder().decode(image.substring(image.indexOf(',') + 1));
    var png = ImageIO.read(new ByteArrayInputStream(bytes));
    assertTrue(png.getHeight() <= ChartTheme.MAX_HEIGHT, "Image height " + png.getHeight());
    return png.getWidth();
  }

  // --- participants ------------------------------------------------------------------------

  @Test
  void aLineChartKeepsEveryOneOfThirtyTwoParticipants() throws Exception {
    var people =
        IntStream.rangeClosed(1, 32)
            .mapToObj(i -> person("p" + i, "Member " + i, metric("Yield", "MWh", i + "," + 2 * i)))
            .toArray(String[]::new);
    var plan = Visuals.plan("metrics-line", data(series("\"2027\",\"2028\"", people)), null);
    assertEquals(32, plan.series().size());
    for (int i = 0; i < 32; i++) {
      assertEquals("Member " + (i + 1), plan.series().get(i).name());
      assertArrayEquals(new double[] {i + 1, 2 * (i + 1)}, plan.series().get(i).values());
    }
    var visual = Visuals.render("v", plan, "", "", false);
    assertEquals(4, visual.images().size(), "Eight distinguishable lines per image");
    assertEquals(64, visual.cells().size(), "Every plotted figure has its source");
    for (var image : visual.images()) assertEquals(ChartTheme.WIDTH, width(image.src()));
    assertTrue(visual.images().getFirst().alt().contains("Member 32"));
  }

  @Test
  void aBarChartKeepsMoreThanTenParticipants() {
    var people =
        IntStream.rangeClosed(1, 14)
            .mapToObj(i -> person("p" + i, "Member " + i, metric("Yield", "MWh", "" + i)))
            .toArray(String[]::new);
    var plan = Visuals.plan("metrics-bars", data(series("\"2027\"", people)), null);
    assertEquals(14, plan.bars().size());
    assertEquals("", plan.note());
    assertEquals(
        IntStream.rangeClosed(1, 14).mapToObj(i -> "" + i).toList(),
        plan.bars().stream().map(Visuals.BarItem::formatted).toList());
  }

  @Test
  void aParticipantThatCannotBeComparedIsNamed() {
    var v =
        series(
            "\"2027\"",
            person("a", "Ann", metric("Yield", "MWh", "1")),
            person("b", "Bo", metric("Yield", "MWh", "2")),
            person("c", "Cy", metric("Yield", "EUR", "3")));
    var plan = Visuals.plan("metrics-bars", data(v), null);
    assertEquals(2, plan.bars().size());
    assertTrue(plan.note().startsWith("Not in this chart: Cy"), plan.note());
    var offered =
        Visuals.catalog(data(v)).stream().filter(c -> c.type().equals("metrics-bars")).findFirst();
    assertEquals(plan.note(), offered.orElseThrow().note(), "Known before the report is made");
  }

  @Test
  void participantsWithOneNameStayApart() {
    var plan =
        Visuals.plan(
            "metrics-bars",
            data(
                series(
                    "\"2027\"",
                    person("a", "Shop", metric("Yield", "MWh", "1")),
                    person("b", "Shop", metric("Yield", "MWh", "2")))),
            null);
    assertEquals(
        List.of("Shop [a]", "Shop [b]"), plan.bars().stream().map(Visuals.BarItem::label).toList());
  }

  // --- periods and units --------------------------------------------------------------------

  @Test
  void figuresOfDifferentPeriodsAreNeverCompared() {
    var v =
        mapped(
            "{\"rows\":[{\"site\":\"A\",\"year\":\"2027\",\"output\":5},"
                + "{\"site\":\"B\",\"year\":\"2028\",\"output\":9}]}");
    assertNull(Visuals.plan("metrics-bars", data(v), null));
  }

  @Test
  void aParticipantCountsOncePerMeasureAndPeriod() {
    var v =
        mapped(
            "{\"rows\":[{\"site\":\"A\",\"year\":\"2027\",\"output\":5},"
                + "{\"site\":\"A\",\"year\":\"2028\",\"output\":6},"
                + "{\"site\":\"B\",\"year\":\"2027\",\"output\":9},"
                + "{\"site\":\"B\",\"year\":\"2028\",\"output\":8}]}");
    var plan = Visuals.plan("metrics-line", data(v), null);
    assertEquals(List.of("A", "B"), plan.series().stream().map(Visuals.SeriesData::name).toList());
    assertEquals(List.of("2027", "2028"), plan.axis());
  }

  @Test
  void aRowWithMixedUnitsIsNotDrawnAsOneUnit() {
    var cells =
        List.of(
            new Cell("a", "x", "1", "", "", false, "EUR", BigDecimal.ONE),
            new Cell("a", "x", "2", "", "", false, "MWh", BigDecimal.TEN));
    assertNull(ChartData.unit(new Row("x", cells)));
    var t = new Table("A", List.of("1", "2"), List.of(new Row("x", cells)), "a", "");
    assertTrue(ChartData.groups(List.of(t, t)).isEmpty());
  }

  // --- numbers ------------------------------------------------------------------------------

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "0|0", "0.0001|0.0001", "0.001|0.001", "0.01|0.01", "0.04|0.04", "0.05|0.05", "0.08|0.08",
        "0.14|0.14", "-0.01|-0.01", "-0.04|-0.04", "99.99|99.99", "100.01|100.01",
        "9999.99|9,999.99", "10000|10K", "1000000|1M", "-0.0004|-0.0004", "999999|1M",
        "12345678|12.35M", "-1500000000|-1.5B"
      })
  void shortLabelsNeverTurnAFigureIntoZero(String value, String expected) {
    assertEquals(expected, ChartFormatting.compact(new BigDecimal(value), UK));
  }

  @Test
  void axisLabelsAreDistinctAndFollowTheChosenLocale() {
    for (double high : new double[] {0.0001, 0.001, 0.04, 0.14, 1, 99.99, 9999.99, 1e4, 1e6, 9e14})
      for (double low : new double[] {0, -high / 3, -high}) {
        var labels =
            ChartFormatting.axis(low, high, 6, UK).ticks().stream()
                .map(ChartFormatting.Axis.Tick::label)
                .toList();
        assertEquals(labels.size(), new HashSet<>(labels).size(), labels.toString());
        assertEquals(1, labels.stream().filter("0"::equals).count(), labels.toString());
        assertFalse(labels.contains("-0"));
      }
    assertEquals("0,05", ChartFormatting.value(new BigDecimal("0.05"), style("nl-NL")));
    assertEquals("9.999,99", ChartFormatting.compact(new BigDecimal("9999.99"), style("nl-NL")));
  }

  @Test
  void figuresThatShareADoubleKeepTheirOwnText() {
    var a = new BigDecimal("900719925474099.31");
    var b = new BigDecimal("900719925474099.32");
    assertNotEquals(ChartFormatting.value(a, UK), ChartFormatting.value(b, UK));
  }

  @Test
  void aZeroHasNoBarATinyFigureHasAHairlineAndAMissingOneIsMarked() throws Exception {
    var teal = ChartTheme.color(0).getRGB();
    assertEquals(0, count(bars("0", "100"), teal, 0));
    assertTrue(count(bars("0.0001", "100"), teal, 0) > 0);
    assertTrue(count(bars("-0.0001", "100"), teal, 0) > 0);
    assertEquals(0, count(bars(null, "100"), teal, 0));
    assertTrue(count(bars("0", "100"), teal, 1) > 0);
    // An all-zero chart draws no bar at all and still has an axis.
    assertEquals(0, count(bars("0", "0"), teal, 0) + count(bars("0", "0"), teal, 1));
  }

  private static java.awt.image.BufferedImage bars(String first, String second) throws Exception {
    var amounts = new ArrayList<BigDecimal>();
    amounts.add(first == null ? null : new BigDecimal(first));
    amounts.add(new BigDecimal(second));
    var png =
        BarChart.grouped(List.of("One", "Two"), List.of(new BarChart.Group("S", amounts)), "EUR", UK);
    var src = png.getFirst();
    return ImageIO.read(
        new ByteArrayInputStream(Base64.getDecoder().decode(src.substring(src.indexOf(',') + 1))));
  }

  /** Pixels of a colour in the left or right half, below the legend. */
  private static int count(java.awt.image.BufferedImage image, int rgb, int half) {
    int n = 0, w = image.getWidth(), top = image.getHeight() / 6;
    for (int x = half * w / 2; x < (half + 1) * w / 2; x++)
      for (int y = top; y < image.getHeight(); y++) if (image.getRGB(x, y) == rgb) n++;
    return n;
  }

  // --- meaning ------------------------------------------------------------------------------

  @Test
  void renamingALabelDoesNotChangeWhatAChartMeans() {
    var root = (com.fasterxml.jackson.databind.node.ObjectNode) INPUTS.json(bytes("hvac.json"));
    var adapter = new HvacAdapter(root);
    var view = adapter.project(adapter.selection(null));
    var renamed = new LinkedHashMap<String, List<Table>>(view.blocks());
    renamed.put(
        "period",
        view.blocks().get("period").stream()
            .map(
                t ->
                    t.withRows(
                        t.rows().stream()
                            .map(r -> new Row("Renamed " + r.measureKey(), r.cells(), r.measureKey()))
                            .toList()))
            .toList());
    var data = new Visuals.Data(view, renamed, List.of("period"), UK);
    var plan = Visuals.plan("period-bars", data, List.of("NET_VALUE"));
    assertEquals(List.of("NET_VALUE"), plan.chosen());
    assertArrayEquals(
        Visuals.plan("period-bars", data(view), List.of("NET VALUE")).series().getFirst().values(),
        plan.series().getFirst().values(),
        "A design saved with the old label still finds the same figures");
    assertNotNull(Visuals.plan("period-pie", data, null));
  }

  @Test
  void anInferredWholeSaysSoUntilTheAuthorConfirmsIt() {
    var v =
        series(
            "\"2027\"",
            person(
                "a", "Ann", metric("Fees", "EUR", "30"), metric("Rent", "EUR", "70"),
                metric("All", "EUR", "100")));
    var plan = Visuals.plan("metrics-pie", data(v), null);
    assertTrue(plan.inferred());
    assertEquals(Visuals.INFERRED, Visuals.render("v", plan, "", "", false).note());
    assertEquals(Visuals.CONFIRMED, Visuals.render("v", plan, "", "", true).note());
    assertEquals(
        Set.of("30", "70"),
        plan.bars().stream().map(Visuals.BarItem::formatted).collect(Collectors.toSet()));
  }

  // --- dated charts -------------------------------------------------------------------------

  private static CashChart.Profile profile(String irr, String... points) {
    var list =
        Arrays.stream(points)
            .map(p -> p.split(":"))
            .map(p -> new CashChart.Profile.Point(new BigDecimal(p[0]), new BigDecimal(p[1])))
            .toList();
    return new CashChart.Profile(
        "rates", "t", "c", "EUR", list, list.getFirst(),
        irr == null ? null : new BigDecimal(irr), List.of(), null);
  }

  @Test
  void theBreakEvenRateIsOnlyACrossingWhenTheCurveShowsOne() {
    assertEquals(CashChart.Profile.BreakEven.CROSSES, profile("0.05", "0:10", "0.1:-10").breakEven());
    assertEquals(CashChart.Profile.BreakEven.NOT_SHOWN, profile("0.05", "0:10", "0.1:5").breakEven());
    assertEquals(CashChart.Profile.BreakEven.OUTSIDE, profile("0.5", "0:10", "0.1:5").breakEven());
    assertEquals(CashChart.Profile.BreakEven.NONE, profile(null, "0:10", "0.1:5").breakEven());
  }

  @Test
  void ratesThatShareADoubleStillDrawInBoundedTime() {
    var c = profile("0.05", "0.05000000000000000001:1", "0.05000000000000000002:-1");
    assertTimeoutPreemptively(
        java.time.Duration.ofSeconds(10), () -> assertEquals(1, CashCharts.draw(c, UK).size()));
  }

  @Test
  void aTimelineOverCenturiesAndDaysDrawsInBoundedTime() {
    var start = java.time.LocalDate.of(1900, 1, 1);
    var spans =
        List.of(
            new CashChart.Timeline.Span("a", "Long", start, start.plusYears(299)),
            new CashChart.Timeline.Span("b", "One day", start.plusYears(299), start.plusYears(299).plusDays(1)));
    var lanes =
        IntStream.range(0, 45)
            .mapToObj(i -> new CashChart.Timeline.Lane("Evaluation " + i, spans))
            .toList();
    var chart = new CashChart.Timeline("timeline", "t", "c", lanes, List.of());
    assertTimeoutPreemptively(
        java.time.Duration.ofSeconds(20),
        () -> {
          var images = CashCharts.draw(chart, UK);
          assertEquals(3, images.size(), "Twenty lanes per image");
          for (var image : images) width(image);
        });
  }
}
