package org.ecosphere.srg.findings;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class FindingsEngineTest {

    static FindingInput.SeriesInput series(
            String id,
            String name,
            String key,
            String label,
            String unit,
            FindingInput.Aggregation aggregation,
            String... periodValuePairs) {
        var points = new ArrayList<FindingInput.PointInput>();
        for (int i = 0; i < periodValuePairs.length; i += 2)
            points.add(
                    new FindingInput.PointInput(
                            periodValuePairs[i],
                            periodValuePairs[i + 1],
                            id,
                            key,
                            "/rows/" + id + "/" + key + "/" + periodValuePairs[i]));
        return new FindingInput.SeriesInput(id, name, key, label, unit, aggregation, points);
    }

    static FindingInput twoParticipants() {
        return new FindingInput(
                "en-GB",
                List.of(
                        series(
                                "cedar",
                                "Cedar cooperative",
                                "balance",
                                "Balance after fees",
                                "EUR",
                                FindingInput.Aggregation.ADDITIVE,
                                "2027",
                                "-1420.50",
                                "2028",
                                "3150.75"),
                        series(
                                "harbour",
                                "Harbour lab",
                                "balance",
                                "Balance after fees",
                                "EUR",
                                FindingInput.Aggregation.ADDITIVE,
                                "2027",
                                "802.50",
                                "2028",
                                "802.50")));
    }

    static List<Finding> of(FindingSet set, String ruleId) {
        return set.findings().stream().filter(f -> f.ruleId().equals(ruleId)).toList();
    }

    @Test
    void extremeReportsHighestThenLowestInLatestPeriod() {
        var set = FindingsEngine.suggest(twoParticipants());
        var extremes = of(set, "extreme");
        assertEquals(2, extremes.size());
        assertEquals(
                "Cedar cooperative reports the highest Balance after fees in 2028 (3,150.75 EUR),"
                        + " ahead of Harbour lab (802.5 EUR).",
                extremes.get(0).sentence());
        assertEquals(
                "Harbour lab reports the lowest Balance after fees in 2028 (802.5 EUR),"
                        + " behind Cedar cooperative (3,150.75 EUR).",
                extremes.get(1).sentence());
        assertEquals("extreme.highest", extremes.get(0).sentenceTemplateId());
        assertEquals(2, extremes.get(0).evidence().size());
        assertEquals("Balance after fees", extremes.get(0).parameters().get("measure"));
    }

    @Test
    void extremeNeedsTwoParticipantsWithTheSameUnit() {
        var mixed =
                new FindingInput(
                        "en-GB",
                        List.of(
                                series("a", "Alpha", "x", "Energy", "MWh", FindingInput.Aggregation.ADDITIVE, "2028", "4"),
                                series("b", "Beta", "x", "Energy", "EUR", FindingInput.Aggregation.ADDITIVE, "2028", "9")));
        var set = FindingsEngine.suggest(mixed);
        assertTrue(of(set, "extreme").isEmpty());
        assertTrue(
                set.skipped().stream()
                        .anyMatch(s -> s.ruleId().equals("extreme") && s.reason().contains("Only one participant")));
    }

    @Test
    void singleParticipantAndOnePeriodAreSkippedWithReasons() {
        var one =
                new FindingInput(
                        "en-GB",
                        List.of(
                                series(
                                        "a",
                                        "Alpha",
                                        "x",
                                        "Output",
                                        "MWh",
                                        FindingInput.Aggregation.ADDITIVE,
                                        "2028",
                                        "4")));
        var set = FindingsEngine.suggest(one);
        assertTrue(of(set, "extreme").isEmpty());
        assertTrue(of(set, "period-change").isEmpty());
        assertTrue(set.skipped().stream().anyMatch(s -> s.reason().contains("single period")));
    }

    @Test
    void periodChangeShowsAbsoluteOnlyWhenTheSignChanged() {
        var set = FindingsEngine.suggest(twoParticipants());
        var changes = of(set, "period-change");
        assertEquals(2, changes.size());
        var cedar = changes.getFirst();
        assertEquals("Cedar cooperative", cedar.parameters().get("participant"));
        assertTrue(
                cedar.sentence()
                        .endsWith(
                                "a change of +4,571.25 EUR. A percentage change is not shown because the"
                                        + " sign changed."));
        assertEquals(1, cedar.derivedNumbers().size());
        assertEquals(0, new java.math.BigDecimal("4571.25").compareTo(cedar.derivedNumbers().getFirst().value()));
        assertEquals("the sign changed", cedar.qualityNotes().getFirst());
    }

    @Test
    void percentageChangeIsShownWhenDefined() {
        var input =
                new FindingInput(
                        "en-GB",
                        List.of(
                                series(
                                        "a",
                                        "Alpha",
                                        "x",
                                        "Output",
                                        "MWh",
                                        FindingInput.Aggregation.ADDITIVE,
                                        "2027",
                                        "100",
                                        "2028",
                                        "150")));
        var change = of(FindingsEngine.suggest(input), "period-change").getFirst();
        assertTrue(change.sentence().contains("a change of +50 MWh. The percentage change is +50%."));
        assertEquals(2, change.derivedNumbers().size());
        assertTrue(change.derivedNumbers().get(1).formula().contains("÷"));
    }

    @Test
    void zeroStartGivesAbsoluteChangeAndSaysWhy() {
        var input =
                new FindingInput(
                        "en-GB",
                        List.of(
                                series(
                                        "a",
                                        "Alpha",
                                        "x",
                                        "Output",
                                        "MWh",
                                        FindingInput.Aggregation.ADDITIVE,
                                        "2027",
                                        "0",
                                        "2028",
                                        "80")));
        var change = of(FindingsEngine.suggest(input), "period-change").getFirst();
        assertTrue(change.sentence().contains("because the starting value is zero"));
        assertEquals(1, change.derivedNumbers().size());
        assertEquals("the starting value is zero", change.qualityNotes().getFirst());
    }

    @Test
    void flagNamesNegativeAndZeroPeriods() {
        var input =
                new FindingInput(
                        "en-GB",
                        List.of(
                                series(
                                        "a",
                                        "Alpha",
                                        "x",
                                        "Balance",
                                        "EUR",
                                        FindingInput.Aggregation.ADDITIVE,
                                        "2027",
                                        "-10",
                                        "2028",
                                        "0")));
        var set = FindingsEngine.suggest(input);
        var flags = of(set, "flag");
        assertEquals(2, flags.size());
        assertTrue(flags.get(0).sentence().contains("negative Balance in 1 period: 2027 (-10 EUR)."));
        assertEquals("1", flags.get(0).derivedNumbers().getFirst().value().toPlainString());
        assertTrue(flags.get(1).sentence().contains("Balance as zero in 1 period: 2028."));
    }

    @Test
    void completenessReportsMissingPeriodsForVisibleParticipantsOnly() {
        var input =
                new FindingInput(
                        "en-GB",
                        List.of(
                                series(
                                        "a",
                                        "Alpha",
                                        "x",
                                        "Output",
                                        "MWh",
                                        FindingInput.Aggregation.ADDITIVE,
                                        "2027",
                                        "1",
                                        "2028",
                                        "2"),
                                series(
                                        "b",
                                        "Beta",
                                        "x",
                                        "Output",
                                        "MWh",
                                        FindingInput.Aggregation.ADDITIVE,
                                        "2027",
                                        "3",
                                        "2028",
                                        "4"),
                                series(
                                        "c",
                                        "Gamma",
                                        "x",
                                        "Output",
                                        "MWh",
                                        FindingInput.Aggregation.ADDITIVE,
                                        "2027",
                                        "5")));
        var findings = of(FindingsEngine.suggest(input), "completeness");
        var gamma = findings.stream().filter(f -> f.parameters().get("participant").equals("Gamma")).toList();
        assertEquals(1, gamma.size());
        assertEquals("Gamma has no Output value for 2028.", gamma.getFirst().sentence());
        assertTrue(FindingsEngine.suggest(input).findings().stream().noneMatch(f -> f.parameters().containsValue("Delta")));
    }

    @Test
    void findingsNeedNoWebOrUiAndHaveStableIds() {
        var first = FindingsEngine.suggest(twoParticipants(), new Limits(8, 2000, 2500));
        var second = FindingsEngine.suggest(twoParticipants(), new Limits(8, 2000, 2500));
        assertEquals(first, second);
        assertEquals(first.findings().size(), first.findings().stream().map(Finding::id).distinct().count());
        assertTrue(first.findings().stream().allMatch(f -> f.priority() >= 10));
    }

    @Test
    void limitCapsFindingsAndSaysWhy() {
        var set = FindingsEngine.suggest(twoParticipants(), new Limits(1, 2000, 2500));
        assertEquals(1, set.findings().size());
        assertTrue(set.truncated());
        assertTrue(
                set.skipped().stream()
                        .anyMatch(s -> s.reason().startsWith("Not run: the list already holds the maximum")));
    }

    @Test
    void oversizedInputFailsCleanly() {
        var set = FindingsEngine.suggest(twoParticipants(), new Limits(8, 2000, 1));
        assertTrue(set.findings().isEmpty());
        assertEquals("engine", set.skipped().getFirst().ruleId());
        assertFalse(set.skipped().getFirst().reason().contains("3150"));
    }

    @Test
    void findingsFollowFixedPriorityOrder() {
        var set = FindingsEngine.suggest(twoParticipants());
        var priorities = set.findings().stream().map(Finding::priority).toList();
        var sorted = new ArrayList<>(priorities);
        sorted.sort(Integer::compareTo);
        assertEquals(sorted, priorities);
    }

    @Test
    void germanLocaleUsesGermanNumberFormat() {
        var input =
                new FindingInput(
                        "de-DE",
                        List.of(
                                series(
                                        "a",
                                        "Alpha",
                                        "x",
                                        "Erlös",
                                        "EUR",
                                        FindingInput.Aggregation.ADDITIVE,
                                        "2027",
                                        "1000",
                                        "2028",
                                        "1500")));
        var change = of(FindingsEngine.suggest(input), "period-change").getFirst();
        assertTrue(change.sentence().contains("1.500"), change.sentence());
        assertTrue(change.sentence().contains("+500"), change.sentence());
    }
}
