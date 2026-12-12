package org.ecosphere.srg;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.List;

/** A reading of an unfamiliar file: which records, roles and measures the app chose. */
record AutoPlan(
        String title,
        String collection,
        String owner,
        String name,
        String period,
        String dimension,
        List<Measure> measures,
        List<String> notes) {

    record Measure(String field, String label, String unit, String unitField, String scale) {}

    AutoPlan {
        measures = List.copyOf(measures);
        notes = List.copyOf(notes);
    }

    /** The same object a saved mapping uses, so one reader serves both paths. */
    ObjectNode mapping(ObjectMapper mapper) {
        var m = mapper.createObjectNode();
        m.put("schema", "srg-map/1")
                .put("title", title)
                .put("collection", collection)
                .put("owner", owner)
                .put("name", name)
                .put("period", period)
                .put("dimension", dimension)
                .put("auto", true);
        var array = m.putArray("measures");
        for (var measure : measures)
            array.addObject()
                    .put("field", measure.field())
                    .put("label", measure.label())
                    .put("unit", measure.unit())
                    .put("unitField", measure.unitField())
                    .put("scale", measure.scale());
        return m;
    }
}
