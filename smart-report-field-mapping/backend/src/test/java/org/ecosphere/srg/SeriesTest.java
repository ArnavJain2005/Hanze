package org.ecosphere.srg;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;
import java.util.*;
import java.nio.charset.StandardCharsets;

class SeriesTest {
    private static final String JSON = """
    {"schema":"srg-series/1","name":"Grid","currency":"EUR","periods":["Q1","Q2"],
    "participants":[{"id":"north","name":"North site","role":"Seller","metrics":[
    {"key":"margin","label":"Net value","unit":"EUR","values":[-3.5,0],"formula":"internal"}]},
    {"id":"south","name":"South site","role":"Buyer","metrics":[
    {"key":"margin","label":"Net value","unit":"EUR","values":[82,45]}]}]}
    """;
    private final Inputs inputs=new Inputs(80);
    @Test void preservesPeriodsAndOwnershipWithBom(){
        var model=inputs.model(("\uFEFF"+JSON).getBytes(StandardCharsets.UTF_8));
        var view=model.project(Set.of("north"));
        var cells=view.blocks().get("metrics").getFirst().rows().getFirst().cells();
        assertEquals("Q1",cells.getFirst().period());
        assertEquals("north",cells.getFirst().element());
        assertEquals("margin",cells.getFirst().property());
        assertEquals("-3.5",cells.getFirst().value().toPlainString());
        assertEquals("",cells.getFirst().formula());
        assertFalse(view.toString().contains("South site"));
    }
    @ParameterizedTest @ValueSource(strings={"[82]","[82,45,0]","[82,null]","[82,\"45\"]"})
    void invalidSeries(String values){
        assertThrows(Problem.class,()->inputs.model(JSON.replace("[82,45]",values).getBytes(StandardCharsets.UTF_8)));
    }
    @Test void duplicatePeriodRejected(){
        assertThrows(Problem.class,()->inputs.model(JSON.replace("Q2","Q1").getBytes(StandardCharsets.UTF_8)));
    }
}
