package org.ecosphere.srg;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import org.ecosphere.srg.findings.Finding;
import org.ecosphere.srg.findings.FindingInput;
import org.ecosphere.srg.findings.FindingsEngine;
import org.junit.jupiter.api.Test;

/** The bridge reads only the filtered view: a hidden participant never reaches a sentence. */
class FindingsSourceTest {

    private static final String JSON =
            """
            {"schema":"srg-series/1","name":"Grid pilot","currency":"EUR","periods":["2027","2028"],
            "participants":[
             {"id":"north","name":"North site","role":"Seller","metrics":[
              {"key":"margin","label":"Net value","unit":"EUR","values":[-3.5,10]}]},
             {"id":"south","name":"South site","role":"Buyer","metrics":[
              {"key":"margin","label":"Net value","unit":"EUR","values":[82,45]}]}]}
            """;

    private final Inputs inputs = new Inputs(80);

    private FindingInput input(Set<String> selected) {
        var model = inputs.model(JSON.getBytes(StandardCharsets.UTF_8));
        var view = model.project(selected);
        return FindingsSource.from(
                view, "en-GB", Map.of("margin", FindingInput.Aggregation.ADDITIVE));
    }

    @Test
    void allSelectedParticipantsProduceRankedSentences() {
        var set = FindingsEngine.suggest(input(Set.of("north", "south")));
        var extreme =
                set.findings().stream().filter(f -> f.ruleId().equals("extreme")).toList();
        assertEquals(2, extreme.size());
        assertEquals(
                "South site reports the highest Net value in 2028 (45 EUR), ahead of North site (10 EUR).",
                extreme.getFirst().sentence());
    }

    @Test
    void hiddenParticipantNeverAppearsInFindings() {
        var set = FindingsEngine.suggest(input(Set.of("north")));
        assertFalse(set.findings().isEmpty());
        for (var finding : set.findings()) {
            var text = finding.sentence() + finding.parameters() + finding.derivedNumbers() + finding.evidence();
            assertFalse(text.contains("South site"), text);
            assertFalse(text.contains("south"), text);
        }
    }

    @Test
    void cellsCarryTheirSourceLocationAndMeasureMeta() {
        var model = inputs.model(JSON.getBytes(StandardCharsets.UTF_8));
        var view = model.project(Set.of("north", "south"));
        var source = FindingsSource.from(view, "en-GB", Map.of());
        var north =
                source.series().stream().filter(s -> s.participantId().equals("north")).findFirst().orElseThrow();
        assertEquals("North site", north.participantName());
        assertEquals("Net value", north.measureLabel());
        assertEquals("EUR", north.unit());
        assertEquals(FindingInput.Aggregation.NON_ADDITIVE, north.aggregation());
        assertEquals("2027", north.points().getFirst().period());
        assertEquals("margin", north.points().getFirst().sourceProperty());
    }

    @Test
    void unreachableBridgeStaysOutOfTheBaseReport() {
        var model = inputs.model(JSON.getBytes(StandardCharsets.UTF_8));
        var view = model.project(Set.of("north"));
        var set = FindingsEngine.suggest(FindingsSource.from(view, "en-GB", Map.of()));
        assertTrue(set.findings().stream().map(Finding::sentence).noneMatch(s -> s.contains("South")));
    }
}
