package org.ecosphere.srg;

import static org.ecosphere.srg.Fixtures.*;
import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.*;
import org.junit.jupiter.api.Test;

/** The graph profile must read what the file declares, not one fixed export. */
class HvacProfileTest {

    private static JsonNode model() {
        return INPUTS.json(bytes("hvac.json"));
    }

    private static void renameAll(JsonNode n, String from, String to) {
        if (n.isObject()) {
            var o = (ObjectNode) n;
            if (from.equals(o.path("name").asText())) o.put("name", to);
            o.elements().forEachRemaining(x -> renameAll(x, from, to));
        } else if (n.isArray()) n.forEach(x -> renameAll(x, from, to));
    }

    private static void useDollar(JsonNode n) {
        if (n.isObject()) {
            var o = (ObjectNode) n;
            if ("Euro (EUR)".equals(o.path("unitOfMeasurement").asText())) o.put("unitOfMeasurement", "US Dollar (USD)");
            o.elements().forEachRemaining(HvacProfileTest::useDollar);
        } else if (n.isArray()) n.forEach(HvacProfileTest::useDollar);
    }

    @Test
    void sampleStillReportsItsDeclaredResultsAndCurrency() {
        var adapter = new HvacAdapter(model());
        var view = adapter.project(adapter.selection(null));
        var rows = view.blocks().get("period").getFirst().rows().stream().map(Row::label).toList();
        assertEquals(List.of("TOTAL REVENUE", "TOTAL EXPENSES", "NET VALUE"), rows);
        assertEquals("EUR", view.currency());
        assertEquals("One contract year", view.period());
        assertEquals(
                "Contract year",
                view.blocks().get("period").getFirst().rows().getFirst().cells().getFirst().period());
    }

    @Test
    void renamedResultsAreStillReported() {
        var n = model();
        renameAll(n, "TOTAL_REVENUE", "REVENUE_SUPPLIED");
        renameAll(n, "TOTAL_EXPENSES", "COSTS_SUPPLIED");
        renameAll(n, "NET_VALUE", "NET_RESULT");
        var adapter = new HvacAdapter(n);
        var view = adapter.project(adapter.selection(null));
        var rows = view.blocks().get("period").getFirst().rows().stream().map(Row::label).toList();
        assertEquals(List.of("REVENUE SUPPLIED", "COSTS SUPPLIED", "NET RESULT"), rows);
    }

    @Test
    void anotherCurrencyAndLongerContractAreReadFromTheFile() {
        var n = model();
        useDollar(n);
        ((ObjectNode) n).put("contractPeriodAmount", 3);
        var adapter = new HvacAdapter(n);
        var view = adapter.project(adapter.selection(null));
        assertEquals("USD", view.currency());
        assertEquals("3 contract years", view.period());
        assertEquals(
                "Contract years",
                view.blocks().get("period").getFirst().rows().getFirst().cells().getFirst().period());
        assertEquals("USD", view.blocks().get("period").getFirst().rows().getFirst().cells().getFirst().unit());
    }

    @Test
    void anInputIsNeverReportedAsAResult() {
        var n = (ObjectNode) model();
        var f =
                n.findValues("withFormula").stream()
                        .flatMap(a -> java.util.stream.StreamSupport.stream(a.spliterator(), false))
                        .filter(a -> "TOTAL_REVENUE".equals(a.path("name").asText()))
                        .findFirst()
                        .orElseThrow();
        ((ObjectNode) f).put("type", 0);
        var adapter = new HvacAdapter(n);
        var view = adapter.project(adapter.selection(null));
        var rows = view.blocks().get("period").getFirst().rows().stream().map(Row::label).toList();
        assertFalse(rows.contains("TOTAL REVENUE"));
        assertTrue(rows.contains("NET VALUE"));
    }

    @Test
    void aMissingOrZeroContractPeriodFailsClearly() {
        var missing = (ObjectNode) model();
        missing.remove("contractPeriodAmount");
        assertThrows(Problem.class, () -> new HvacAdapter(missing));
        var zero = (ObjectNode) model();
        zero.put("contractPeriodAmount", 0);
        assertThrows(Problem.class, () -> new HvacAdapter(zero));
    }

    @Test
    void anExportWithoutAUnitOfMeasurementFailsClearly() {
        var cleared = clearUnits(model());
        var problem = assertThrows(Problem.class, () -> new HvacAdapter(cleared));
        assertFalse(problem.getMessage().contains("Euro"));
    }

    private static JsonNode clearUnits(JsonNode n) {
        if (n.isObject()) {
            var o = (ObjectNode) n;
            if (o.hasNonNull("unitOfMeasurement")) o.put("unitOfMeasurement", "");
            o.elements().forEachRemaining(HvacProfileTest::clearUnits);
        } else if (n.isArray()) n.forEach(HvacProfileTest::clearUnits);
        return n;
    }
}
