package org.ecosphere.srg;

import static org.ecosphere.srg.Fixtures.INPUTS;
import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class MappingTest {
  JsonNode data(String json) {
    return INPUTS.json(json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
  }

  ObjectNode spec(String group, String owner, String period, String field) {
    var m = INPUTS.mapper.createObjectNode();
    m.put("schema", "srg-map/1")
        .put("title", "Review")
        .put("collection", group)
        .put("owner", owner)
        .put("period", period);
    m.putArray("measures")
        .addObject()
        .put("field", field)
        .put("label", "Yield")
        .put("unit", "MWh")
        .put("scale", "asStored");
    return m;
  }

  @Test
  void renamedNestedFieldsAndSourcePointer() {
    var root =
        data(
            "{\"deliveries\":[{\"siteCode\":\"site-A\",\"date\":2028,\"result\":{\"a/b\":\"12.75\"}}]}");
    var spec = spec("$/deliveries[]", "/siteCode", "/date", "/result/a~1b");
    var d = new MappedAdapter(root, spec);
    var c =
        d.project(Set.of("site-A"))
            .blocks()
            .get("metrics")
            .getFirst()
            .rows()
            .getFirst()
            .cells()
            .getFirst();
    assertEquals("2028", c.period());
    assertEquals("12.75", root.at(c.pointer()).asText());
    assertEquals("/deliveries/0/result/a~1b", c.pointer());
    assertEquals("site-A", c.element());
  }

  @Test
  void nestedRowsInheritOwnerAndCanSplitByMeasureName() {
    var root =
        data(
            "[{\"who\":\"A\",\"observations\":[{\"kind\":\"area\",\"qty\":8},{\"kind\":\"rooms\",\"qty\":3}]}]");
    var map = spec("$[]/observations[]", "^/who", "", "/qty");
    map.put("dimension", "/kind");
    var d = new MappedAdapter(root, map);
    assertEquals(2, d.project(Set.of("A")).blocks().get("metrics").getFirst().rows().size());
    map.remove("dimension");
    assertThrows(Problem.class, () -> new MappedAdapter(root, map));
  }

  @Test
  void keyedRecordsVectorsAndSelection() {
    var root =
        data(
            "{\"sites\":{\"Cedar\":{\"v\":[0.4,0.7]},\"Fern\":{\"v\":[0.6,0.8]}},\"axis\":[\"Jun\",\"Jul\"]}");
    var spec = spec("$/sites{key}", "@key", "^/axis", "/v");
    var m = (ObjectNode) spec.at("/measures/0");
    m.put("scale", "fraction").put("unit", "%");
    var view = new MappedAdapter(root, spec).project(Set.of("Cedar"));
    var html = new Renderer(1200000).render(view, "# Review\n{{> metrics}}", "en-GB");
    assertTrue(html.contains("/sites/Cedar/v/1"));
    assertTrue(html.contains(">70</span>"));
    assertFalse(html.contains("Fern"));
    assertTrue(html.contains("0.7"));
  }

  @Test
  void rejectMismatchedMissingAndAmbiguousObservations() {
    var map = spec("$[]", "/id", "/axis", "/v");
    for (var s :
        List.of(
            "[{\"id\":1,\"axis\":[2027],\"v\":[1,2]}]",
            "[{\"id\":1,\"axis\":2027}]",
            "[{\"id\":1,\"axis\":2027,\"v\":3},{\"id\":1,\"axis\":2027,\"v\":5}]"))
      assertThrows(Problem.class, () -> new MappedAdapter(data(s), map));
  }

  @Test
  void wholeDatasetAndReportMeasureFilter() {
    var root = data("{\"axis\":[\"May\"],\"balance\":[53],\"energy\":[11]}");
    var map = spec("$", "@dataset", "/axis", "/balance");
    ((ArrayNode) map.get("measures"))
        .addObject()
        .put("field", "/energy")
        .put("unit", "MWh")
        .put("scale", "asStored")
        .put("label", "Delivered");
    var v = new MappedAdapter(root, map).project(Set.of("dataset"));
    String h =
        new Renderer(1200000).render(v, "# Results\n!metric /energy\n{{> metrics}}", "en-GB");
    assertTrue(h.contains("/energy/0"));
    assertFalse(h.contains("/balance/0"));
  }

  @Test
  void nestedChildRowsOfferTheirParentFieldsForSuggestion() {
    var root =
        data(
            "[{\"team\":\"West workshop\",\"checks\":["
                + "{\"bucket\":\"2028-06\",\"what\":\"Repairs\",\"reading\":42,\"uom\":\"jobs\"},"
                + "{\"bucket\":\"2028-07\",\"what\":\"Repairs\",\"reading\":45,\"uom\":\"jobs\"}]}]");
    var group =
        new RecordDiscovery(root).describe().stream()
            .filter(g -> g.path().equals("$[]/checks[]"))
            .findFirst()
            .orElseThrow();
    assertEquals(2, group.count());
    assertTrue(
        group.fields().stream()
            .anyMatch(f -> f.key().equals("^/team") && f.present() == group.count() && !f.numeric()));
    assertTrue(
        group.fields().stream().anyMatch(f -> f.key().equals("/bucket") && f.periodLike()));
    assertTrue(group.fields().stream().anyMatch(f -> f.key().equals("/reading") && f.numeric()));
    assertTrue(
        group.fields().stream().anyMatch(f -> f.key().equals("/uom") && !f.numeric()));
  }

  @Test
  void sameFieldWithDifferentUnitsCanBeSelectedIndependently() {
    var root =
        data(
            """
            [{"id":"A","bucket":"2028-Q1","v":"2.50","unit":"MWh"},
             {"id":"A","bucket":"2028-Q1","v":3,"unit":"EUR"}]
            """);
    var profile = new RecordDiscovery(root).describe().getFirst();
    assertTrue(
        profile.fields().stream().anyMatch(f -> f.key().equals("/bucket") && f.periodLike()));
    var spec = spec("$[]", "/id", "/bucket", "/v");
    ((ObjectNode) spec.at("/measures/0")).put("unitField", "/unit");
    var view = new MappedAdapter(root, spec).project(Set.of("A"));
    var rows = view.blocks().get("metrics").getFirst().rows();
    assertNotEquals(rows.getFirst().measureKey(), rows.getLast().measureKey());
    var output =
        new Renderer(1200000)
            .render(
                view,
                "# Review\n!metric " + rows.getFirst().measureKey() + "\n{{> metrics}}",
                "en-GB");
    assertTrue(output.contains("/0/v"));
    assertTrue(output.contains("2.50"));
    assertFalse(output.contains("/1/v"));
  }
}
