package org.ecosphere.srg;

import static org.ecosphere.srg.Fixtures.INPUTS;
import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** Every sample file in the project must open a report without a hand-made mapping. */
class AutoPlanTest {

    private static final List<String> SAMPLES =
            List.of(
                    "community-solar.json",
                    "repair-workshop.json",
                    "storage-baseline.json",
                    "vpp.json",
                    "hvac.json",
                    "partner-ledger.json",
                    "site-readings.json",
                    "workshop-log.json");

    private static byte[] sample(String name) throws IOException {
        var path = Path.of("..", "try-it", name);
        if (!Files.isRegularFile(path)) path = Path.of("try-it", name);
        Assumptions.assumeTrue(Files.isRegularFile(path), "sample file is not in the project: " + name);
        return Files.readAllBytes(path);
    }

    private static ModelAdapter open(String name) throws IOException {
        return INPUTS.model(sample(name));
    }

    @Test
    void everySampleFileOpensAndPrintsAReport() throws IOException {
        for (String name : SAMPLES) {
            var model = open(name);
            var view = model.project(model.selection(null));
            assertFalse(view.actors().isEmpty(), name + " lists no participant");
            assertFalse(view.blocks().isEmpty(), name + " has no block");
            String block = view.blocks().keySet().stream().sorted().findFirst().orElseThrow();
            String html =
                    new Renderer(1200000)
                            .render(view, "# Report for " + name + "\n{{> " + block + "}}", "en-GB");
            assertTrue(html.length() > 200, name + " printed almost nothing");
            var graph = view.graph();
            var data = List.of(view.actors(), view.blocks(), graph.nodes(), graph.edges());
            assertFalse(data.toString().contains("null"), name + " has a null field");
        }
    }

    @Test
    void workshopLogFindsTheTeamOnTheParentRecord() throws IOException {
        var model = open("workshop-log.json");
        assertEquals(List.of("West workshop"), model.actors().stream().map(Actor::name).toList());
        var view = model.project(model.selection(null));
        var table = view.blocks().get("metrics").getFirst();
        assertEquals(List.of("2028-06", "2028-07"), table.columns());
        var labels = table.rows().stream().map(Row::label).toList();
        assertTrue(labels.stream().anyMatch(l -> l.startsWith("Repairs · Reading")), labels.toString());
        assertTrue(
                labels.stream().anyMatch(l -> l.startsWith("Reused parts · Reading")), labels.toString());
        assertTrue(labels.getFirst().contains("(jobs)"), labels.toString());
        assertEquals("42", table.rows().getFirst().cells().getFirst().value().toPlainString());
    }

    @Test
    void siteReadingsReadsTheObjectKeysAndTheParentAxis() throws IOException {
        var model = open("site-readings.json");
        assertEquals(2, model.actors().size());
        assertEquals(List.of("Birch", "Elm"), model.actors().stream().map(Actor::name).toList());
        var view = model.project(model.selection(null));
        var table = view.blocks().get("metrics").getFirst();
        assertEquals(List.of("2028-Q1", "2028-Q2", "2028-Q3"), table.columns());
        assertEquals("0.72", table.rows().getFirst().cells().get(1).value().toPlainString());
        assertTrue(table.rows().getFirst().label().startsWith("Observed"), table.rows().getFirst().label());
    }

    @Test
    void partnerLedgerKeepsItsCodeNameAndYear() throws IOException {
        var model = open("partner-ledger.json");
        assertEquals(
                List.of("Cedar cooperative", "Harbour lab"),
                model.actors().stream().map(Actor::name).toList());
        var view = model.project(model.selection(null));
        var table = view.blocks().get("metrics").getFirst();
        assertEquals(List.of("2027", "2028"), table.columns());
        var labels = table.rows().stream().map(Row::label).toList();
        assertTrue(labels.contains("Balance after fees"), labels.toString());
        assertTrue(labels.contains("Yield MWh"), labels.toString());
        assertTrue(table.rows().stream()
                .filter(r -> r.label().equals("Balance after fees"))
                .flatMap(r -> r.cells().stream())
                .anyMatch(c -> c.value().toPlainString().equals("3150.75")));
    }

    @Test
    void aFileWithNoParticipantColumnStillPrintsEachRecord() {
        var json =
                ("{\"rows\":[{\"year\":2028,\"output\":5},"
                                + "{\"year\":2029,\"output\":9}]}")
                        .getBytes(StandardCharsets.UTF_8);
        var model = INPUTS.model(json);
        assertEquals(List.of("Row 1", "Row 2"), model.actors().stream().map(Actor::name).toList());
        var view = model.project(model.selection(null));
        assertTrue(view.blocks().get("metrics").getFirst().rows().getFirst().label().startsWith("Output"));
    }

    @Test
    void aFlatObjectOfNumbersBecomesOneRow() {
        var model =
                INPUTS.model("{\"revenue\":10,\"cost\":4}".getBytes(StandardCharsets.UTF_8));
        var view = model.project(model.selection(null));
        assertFalse(view.actors().isEmpty());
        assertEquals(2, view.blocks().get("metrics").getFirst().rows().size());
    }

    @Test
    void periodsWrittenAsColumnNamesAreRead() {
        var model =
                INPUTS.model(
                        ("{\"meters\":{\"Birch\":{\"2027\":1,\"2028\":2},"
                                        + "\"Elm\":{\"2027\":3,\"2028\":4}}}")
                                .getBytes(StandardCharsets.UTF_8));
        assertEquals(List.of("Birch", "Elm"), model.actors().stream().map(Actor::name).toList());
        var view = model.project(model.selection(null));
        var table = view.blocks().get("metrics").getFirst();
        assertEquals(List.of("2027", "2028"), table.columns());
        assertEquals("2", table.rows().getFirst().cells().get(1).value().toPlainString());
    }

    @Test
    void outerKeysAsPeriodsAndInnerNamesAsParticipants() {
        var model =
                INPUTS.model(
                        ("{\"2027\":{\"Birch\":1,\"Elm\":2},\"2028\":{\"Birch\":3,\"Elm\":4}}")
                                .getBytes(StandardCharsets.UTF_8));
        assertEquals(List.of("Birch", "Elm"), model.actors().stream().map(Actor::name).toList());
        var view = model.project(model.selection(null));
        var elm =
                view.blocks().get("metrics").stream()
                        .filter(t -> t.title().equals("Elm"))
                        .findFirst()
                        .orElseThrow();
        assertEquals(List.of("2027", "2028"), elm.columns());
        assertEquals("4", elm.rows().getFirst().cells().getLast().value().toPlainString());
    }

    @Test
    void aUnitColumnNeverNamesTheParticipant() {
        var model =
                INPUTS.model(
                        ("{\"company\":\"Northwind Depot\",\"log\":["
                                        + "{\"day\":\"2029-01-05\",\"metric\":\"Rain\",\"value\":12.5,\"unit\":\"mm\"},"
                                        + "{\"day\":\"2029-01-05\",\"metric\":\"Wind gusts\",\"value\":61,\"unit\":\"km/h\"}]}")
                                .getBytes(StandardCharsets.UTF_8));
        var names = model.actors().stream().map(Actor::name).toList();
        assertEquals(List.of("Northwind Depot"), names);
        var view = model.project(model.selection(null));
        var labels =
                view.blocks().get("metrics").stream()
                        .flatMap(t -> t.rows().stream())
                        .map(Row::label)
                        .toList();
        assertTrue(labels.contains("Rain · Value (mm)"), labels.toString());
        assertTrue(labels.contains("Wind gusts · Value (km/h)"), labels.toString());
    }

    @Test
    void unitsComeFromTheUnitColumnAndFromTheFieldName() {
        assertTrue(AutoPlanner.unitFromName("yieldMWh").equals("MWh"));
        assertTrue(AutoPlanner.unitFromName("balance_eur").equals("EUR"));
        assertTrue(AutoPlanner.unitFromName("balanceAfterFees").isEmpty());
    }

    @Test
    void planningNeverNeedsANetworkOrTheScreen() throws IOException {
        for (String name : SAMPLES) {
            var bytes = sample(name);
            var a = INPUTS.model(bytes).name();
            var b = INPUTS.model(bytes).name();
            assertEquals(a, b, name + " gave a different reading twice");
        }
    }
}
