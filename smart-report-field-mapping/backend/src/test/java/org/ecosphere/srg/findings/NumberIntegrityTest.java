package org.ecosphere.srg.findings;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.text.ParsePosition;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** Every number printed in a sentence must be a supplied figure or a declared derived number. */
class NumberIntegrityTest {

    private static final Pattern NUMBER =
            Pattern.compile("(?<![A-Za-z0-9])[+-]?[0-9](?:[0-9.,]*[0-9])?%?(?![A-Za-z0-9])");

    @Test
    void everySentenceNumberIsSuppliedOrDerived() {
        check(FindingsEngineTest.twoParticipants());
        check(
                new FindingInput(
                        "en-GB",
                        List.of(
                                FindingsEngineTest.series(
                                        "a",
                                        "Alpha",
                                        "x",
                                        "Output",
                                        "MWh",
                                        FindingInput.Aggregation.ADDITIVE,
                                        "2027",
                                        "100",
                                        "2028",
                                        "150"),
                                FindingsEngineTest.series(
                                        "b",
                                        "Beta",
                                        "x",
                                        "Output",
                                        "MWh",
                                        FindingInput.Aggregation.ADDITIVE,
                                        "2027",
                                        "0",
                                        "2028",
                                        "-40"))));
        check(
                new FindingInput(
                        "de-DE",
                        List.of(
                                FindingsEngineTest.series(
                                        "a",
                                        "Alpha",
                                        "x",
                                        "Erlös",
                                        "EUR",
                                        FindingInput.Aggregation.ADDITIVE,
                                        "2027",
                                        "1000",
                                        "2028",
                                        "1500"))));
    }

    private void check(FindingInput input) {
        var format = Dataset.Values.format(input.locale());
        var allowed = new HashSet<BigDecimal>();
        for (var series : input.series())
            for (var point : series.points()) {
                allowed.add(new BigDecimal(point.value()));
                if (point.period().matches("-?[0-9][0-9.,]*")) allowed.add(new BigDecimal(point.period().replace(",", "")));
            }
        var set = FindingsEngine.suggest(input);
        for (var finding : set.findings()) {
            for (var derived : finding.derivedNumbers()) allowed.add(derived.value());
            for (var derived : finding.derivedNumbers()) {
                assertFalse(derived.formula().isBlank(), "Derived number needs a formula: " + finding.id());
                assertNotNull(derived.unit());
            }
        }
        for (var finding : set.findings()) {
            var matcher = NUMBER.matcher(finding.sentence());
            var tokens = new ArrayList<String>();
            while (matcher.find()) tokens.add(matcher.group());
            assertFalse(tokens.isEmpty(), "No numbers found in " + finding.sentence());
            for (String token : tokens) {
                String cleaned = token.replace("%", "").replace("+", "");
                var position = new ParsePosition(0);
                Number parsed = format.parse(cleaned, position);
                assertNotNull(parsed, "Unreadable number '" + token + "' in " + finding.sentence());
                assertEquals(cleaned.length(), position.getIndex(), "Partly read number '" + token + "'");
                assertTrue(
                        inSet(allowed, new BigDecimal(parsed.toString())),
                        "Number "
                                + token
                                + " in '"
                                + finding.sentence()
                                + "' is not a supplied or declared derived value.");
            }
        }
    }

    private static boolean inSet(Set<BigDecimal> allowed, BigDecimal value) {
        for (var candidate : allowed) if (candidate.compareTo(value) == 0) return true;
        return false;
    }

    @Test
    void evidencePointsAtSuppliedFigures() {
        var input = FindingsEngineTest.twoParticipants();
        var set = FindingsEngine.suggest(input);
        for (var finding : set.findings()) {
            for (var evidence : finding.evidence())
                assertTrue(
                        input.series().stream()
                                .filter(s -> s.participantId().equals(evidence.participantId()))
                                .flatMap(s -> s.points().stream())
                                .anyMatch(
                                        p ->
                                                p.period().equals(evidence.period())
                                                        && p.sourceProperty().equals(evidence.property())),
                        "Evidence has no supplied figure: " + evidence);
        }
    }

    @Test
    void sameInputGivesIdenticalSentencesEveryWhere() {
        var a = FindingsEngine.suggest(FindingsEngineTest.twoParticipants());
        var b = FindingsEngine.suggest(FindingsEngineTest.twoParticipants());
        assertEquals(a.findings().stream().map(Finding::sentence).toList(), b.findings().stream().map(Finding::sentence).toList());
        assertEquals(a.skipped(), b.skipped());
    }

    @Test
    void skippedReasonsHoldNoNumbersFromTheData() {
        var set = FindingsEngine.suggest(FindingsEngineTest.twoParticipants());
        for (var skipped : set.skipped())
            assertFalse(skipped.reason().matches(".*[0-9]{2,}.*"), skipped.reason());
    }
}
