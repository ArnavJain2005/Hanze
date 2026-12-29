package org.ecosphere.srg;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

/** The e3value diagram: what is read from the files, what is drawn, and what an author may change. */
@SpringBootTest
@AutoConfigureMockMvc
class E3DiagramTest {
  private static final Inputs INPUTS = new Inputs(80);
  private static final ObjectMapper JSON = new ObjectMapper();
  @Autowired MockMvc api;

  private static byte[] bytes(String name) throws Exception {
    return Files.readAllBytes(Path.of("..", "try-it", name));
  }

  private static ModelAdapter open(String name, String entry) throws Exception {
    return INPUTS.loaded(bytes(name), null, entry).adapter();
  }

  private static ValueGraph graph(ModelAdapter a) {
    return a.project(a.selection(null)).graph();
  }

  private static E3Diagram drawing(ModelAdapter a) {
    return graph(a).versions().getFirst().diagram();
  }

  private static E3Diagram parse(JsonNode n) {
    return E3Diagram.parse(n);
  }

  private static ObjectNode sample() throws Exception {
    return (ObjectNode)
        JSON.readTree(
            """
            {"nodes":[
              {"id":"a","kind":"actor","name":"Shop"},
              {"id":"b","kind":"segment","name":"Buyers"},
              {"id":"v","kind":"activity","name":"Sell","parent":"a"}],
             "exchanges":[{"id":"x","from":"b","to":"v","flows":[
               {"label":"Money","back":false,"money":true},{"label":"Goods","back":true}]}],
             "elements":[{"id":"n","kind":"need","name":"Food","parent":"b"},
               {"id":"e","kind":"boundary","name":"","parent":"v"}],
             "links":[{"a":"n","b":"x:from"},{"a":"x:to","b":"e"}]}""");
  }

  @Test
  void hvacFlowsRunTheWayJaapsFigureShows() throws Exception {
    var d = drawing(open("hvac.json", null));
    String text = d.describe();
    for (var flow :
        List.of(
            "100 000 Home owners to Virtual power plant (VPP) telco: 1 kWh Reduced energy demand",
            "Virtual power plant (VPP) telco to 100 000 Home owners: MONEY",
            "100 000 Home owners to 1 Balance- responsible retailers: MONEY",
            "1 Balance- responsible retailers to 100 000 Home owners: 1 kWh",
            "1 ICT providers to Virtual power plant (VPP) telco: Connection maintenance",
            "Virtual power plant (VPP) telco to 1 ICT providers: MONEY",
            "Virtual power plant (VPP) telco to 1 Balance- responsible retailers: 1kWh energy demand"
                + " reduction",
            "1 Balance- responsible retailers to Virtual power plant (VPP) telco: MONEY"))
      assertTrue(text.contains(flow), flow + " is missing in " + text);
    assertEquals(5, d.exchanges().size());
    for (var e : d.exchanges())
      assertEquals(1, e.flows().stream().filter(E3Diagram.Flow::back).count(), "one flow each way");
    // The telco takes part through its activity; needs, boundaries and paths come along.
    var activity = d.nodes().stream().filter(n -> !n.top()).findFirst().orElseThrow();
    assertEquals("HVAC demand regulation", activity.name());
    assertEquals(
        4, d.exchanges().stream().filter(e -> List.of(e.from(), e.to()).contains(activity.id())).count());
    assertEquals(4, d.elements().stream().filter(m -> m.kind().equals("need")).count());
    assertEquals(4, d.elements().stream().filter(m -> m.kind().equals("boundary")).count());
    assertFalse(d.links().isEmpty());
  }

  @Test
  void everyResultWithExchangesShowsThemInBothDirections() throws Exception {
    for (var zip : List.of("ecosphere-examples.zip", "cash-flow-results.zip")) {
      for (var l : ResultArchive.read(bytes(zip), INPUTS).listing()) {
        var a = open(zip, l.entry());
        for (var v : graph(a).versions()) {
          if (l.kind().equals("ledger")) continue;
          assertFalse(v.diagram().exchanges().isEmpty(), l.entry() + " has no arrows");
          for (var e : v.diagram().exchanges())
            assertEquals(Set.of(true, false), Set.copyOf(e.flows().stream().map(E3Diagram.Flow::back).toList()));
        }
      }
    }
  }

  @Test
  void anEvaluationOffersTheModelOfEachPeriodAndShowsTheLastOne() throws Exception {
    var a = open("cash-flow-results.zip", "evaluations/02-pickup.json");
    var versions = graph(a).versions();
    assertEquals(
        List.of("Pickup by courier (Jul 2027–Dec 2028)", "Workshop only (Jan–Jun 2027)"),
        versions.stream().map(ValueGraph.Version::label).toList());
    assertTrue(versions.getFirst().diagram().describe().contains("Courier partner to Repair workshop"));
    assertFalse(versions.getLast().diagram().describe().contains("Courier partner"));
    var html =
        new Renderer(1200000)
            .render(
                a.project(a.selection(null)),
                "!layout 2\n!visual diagram {\"type\":\"diagram\",\"measures\":[\"model-1\"]}\n# T\n"
                    + "{{> actors}}\n{{> visual diagram}}",
                "en-GB");
    assertTrue(Jsoup.parse(html).selectFirst(".visual-card .note").text().contains("Workshop only"));
    // One file alone cannot reach the others, so it says that there is nothing to draw.
    var steady = open("cash-flow-results.zip", "evaluations/01-steady.json");
    assertEquals(1, graph(steady).versions().size(), "The same model twice is one version");
  }

  @Test
  void excludedParticipantsLeaveNoTrace() throws Exception {
    var a = open("hvac.json", null);
    var owners = a.actors().stream().filter(x -> x.name().contains("Home owners")).findFirst().orElseThrow();
    var d = a.project(Set.of(owners.id())).graph().versions().getFirst().diagram();
    assertEquals(
        List.of(owners.name(), "Other party"),
        d.participants().stream().map(E3Diagram.Node::name).toList());
    String all = d.toString();
    for (var hidden : List.of("telco", "retailers", "ICT", "HVAC demand regulation", "maintenance"))
      assertFalse(all.contains(hidden), hidden);
    for (var other : a.actors())
      if (!other.id().equals(owners.id())) assertFalse(all.contains(other.id()));
  }

  @Test
  void theSceneHasAnArrowForEachFlowAndKeepsPartsApart() throws Exception {
    var files = new ArrayList<E3Diagram>();
    for (var f : List.of("hvac.json", "vpp.json", "community-solar.json")) files.add(drawing(open(f, null)));
    for (var l : ResultArchive.read(bytes("ecosphere-examples.zip"), INPUTS).listing())
      files.add(drawing(open("ecosphere-examples.zip", l.entry())));
    files.add(parse(sample()));
    for (var d : files) {
      var scene = E3Scene.of(d);
      for (var e : d.exchanges()) {
        long lines = scene.items().stream().filter(i -> i.id().equals(e.id()) && i.t().equals("line")).count();
        long tips = scene.items().stream().filter(i -> i.id().equals(e.id()) && i.t().equals("area")).count();
        assertTrue(lines >= e.flows().size(), "each flow is a line");
        assertTrue(tips >= 3L * e.flows().size(), "an arrowhead and two ports for each flow");
      }
      var boxes = d.participants().stream().map(n -> scene.parts().get(n.id())).toList();
      for (var a : boxes)
        for (var b : boxes)
          assertTrue(
              a == b || a.x() + a.w() <= b.x() || b.x() + b.w() <= a.x() || a.y() + a.h() <= b.y()
                  || b.y() + b.h() <= a.y(),
              "participants overlap");
      assertEquals(E3Scene.of(d).image(), scene.image(), "the same diagram gives the same picture");
      // Positions that come back from the screen keep the model and the boxes as they were.
      var placed = parse(JSON.valueToTree(scene.placed()));
      assertTrue(placed.sameModel(d));
      for (var n : d.participants()) {
        var before = scene.parts().get(n.id());
        var after = E3Scene.of(placed).parts().get(n.id());
        assertEquals(before.x(), after.x(), 1);
        assertEquals(before.y(), after.y(), 1);
        assertEquals(before.h(), after.h(), 1);
      }
    }
  }

  @Test
  void aStrangeDiagramIsRefusedWithAPlainReason() throws Exception {
    assertEquals(3, parse(sample()).nodes().size());
    var changes = new LinkedHashMap<String, Consumer<ObjectNode>>();
    changes.put("unsupported setting", n -> n.put("script", "x"));
    changes.put("one identifier twice", n -> ((ObjectNode) n.at("/nodes/1")).put("id", "a"));
    changes.put("plain text", n -> ((ObjectNode) n.at("/nodes/0")).put("name", "<b>Shop</b>"));
    changes.put("a name", n -> ((ObjectNode) n.at("/nodes/0")).put("name", "  "));
    changes.put("too long", n -> ((ObjectNode) n.at("/nodes/0")).put("name", "x".repeat(121)));
    changes.put("no owner", n -> ((ObjectNode) n.at("/nodes/2")).put("parent", "zz"));
    changes.put("two different parts", n -> ((ObjectNode) n.at("/exchanges/0")).put("to", "b"));
    changes.put("its own activity", n -> ((ObjectNode) n.at("/exchanges/0")).put("from", "a"));
    changes.put("needs a value object", n -> ((ObjectNode) n.at("/exchanges/0")).putArray("flows"));
    changes.put("loose end", n -> ((ObjectNode) n.at("/links/0")).put("b", "x:side"));
    changes.put("out of range", n -> ((ObjectNode) n.at("/nodes/0")).put("x", 1e9));
    changes.put("unknown kind", n -> ((ObjectNode) n.at("/nodes/0")).put("kind", "robot"));
    changes.put("at least one actor", n -> n.removeAll());
    for (var c : changes.entrySet()) {
      var n = sample();
      c.getValue().accept(n);
      var p = assertThrows(Problem.class, () -> parse(n), c.getKey());
      assertTrue(p.getMessage().contains(c.getKey()), p.getMessage());
    }
  }

  private static org.jsoup.nodes.Element card(ModelAdapter a, String diagram, String settings) {
    var html =
        new Renderer(1200000)
            .render(
                a.project(a.selection(null)),
                "!layout 2\n!visual diagram " + settings + "\n!diagram " + diagram
                    + "\n# T\n{{> actors}}\n{{> visual diagram}}",
                "en-GB");
    return Jsoup.parse(html).selectFirst(".visual-card");
  }

  @Test
  void theReportPrintsTheEditedDiagramAndSaysSo() throws Exception {
    var a = open("community-solar.json", null);
    // The drawing keeps the participants of the file: one from another file is now refused.
    var own = sample();
    String shop = a.actors().get(0).id(), buyers = a.actors().get(1).id();
    ((ObjectNode) own.at("/nodes/0")).put("id", shop);
    ((ObjectNode) own.at("/nodes/1")).put("id", buyers);
    ((ObjectNode) own.at("/nodes/2")).put("parent", shop);
    ((ObjectNode) own.at("/exchanges/0")).put("from", buyers);
    ((ObjectNode) own.at("/elements/0")).put("parent", buyers);
    var card = card(a, own.toString(), "{\"type\":\"diagram\",\"caption\":\"Mine\"}");
    assertEquals("Value model diagram (e3value)", card.selectFirst("h3").text());
    assertEquals("Mine. " + Visuals.EDITED, card.selectFirst(".note").text());
    assertTrue(card.selectFirst("img").attr("alt").contains("Buyers to Shop: Money"));

    // Moving a box is not a change of the model, so it needs no warning.
    var hvac = open("hvac.json", null);
    var moved = E3Scene.of(drawing(hvac)).placed();
    var first = moved.nodes().getFirst();
    var nodes = new ArrayList<>(moved.nodes());
    nodes.set(0, first.at(first.x() + 40, first.y() + 300, first.w(), first.h()));
    var shifted = new E3Diagram(nodes, moved.exchanges(), moved.elements(), moved.links());
    var still = card(hvac, JSON.writeValueAsString(shifted), "{\"type\":\"diagram\"}");
    assertFalse(still.text().contains("Edited by the report author"));
  }

  @Test
  void anEditedDiagramNeedsAPlaceInTheLayout() throws Exception {
    var available = Set.of("npv");
    String head = "!layout 2\n", body = "# T\n{{> npv}}\n", line = "!diagram " + sample() + "\n";
    var bad = new LinkedHashMap<String, String>();
    bad.put("needs a diagram visualization", head + line + body);
    bad.put("needs !layout 2", line + body);
    bad.put("one edited diagram", head + line + line + body);
    bad.put("valid JSON", head + "!diagram {oops\n" + body);
    bad.put("too large", head + "!diagram " + " ".repeat(5) + "x".repeat(E3Diagram.MAX_JSON + 1) + "\n" + body);
    for (var b : bad.entrySet()) {
      var p = assertThrows(Problem.class, () -> ReportTemplate.parse(b.getValue(), available), b.getKey());
      assertTrue(p.getMessage().contains(b.getKey()), p.getMessage());
    }
  }

  @Test
  void theApiOpensAndRedrawsADiagram() throws Exception {
    var file = new MockMultipartFile("model", "hvac.json", "application/json", bytes("hvac.json"));
    var body =
        api.perform(multipart("/api/e3value").file(file))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.diagram.nodes[0].x").isNumber())
            .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    var diagram = JSON.readTree(body).get("diagram");
    api.perform(post("/api/e3value/scene").contentType("application/json").content(diagram.toString()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items").isNotEmpty());
    ((ObjectNode) diagram.at("/nodes/0")).put("name", "{{> npv}}");
    api.perform(post("/api/e3value/scene").contentType("application/json").content(diagram.toString()))
        .andExpect(status().isUnprocessableEntity());
    api.perform(multipart("/api/e3value").file(file).param("version", "nope"))
        .andExpect(status().isUnprocessableEntity());
  }

  @Test
  void anEditedDiagramCannotNameAnExcludedParticipant() throws Exception {
    var d = sample();
    ((ObjectNode) d.at("/nodes/0")).put("name", "FlexPool VPP");
    var layout =
        "!layout 2\n!visual diagram {\"type\":\"diagram\"}\n!diagram " + d
            + "\n# T\n{{> npv}}\n{{> visual diagram}}\n";
    api.perform(
            multipart("/api/reports")
                .file(new MockMultipartFile("model", "vpp.json", "application/json", bytes("vpp.json")))
                .file(new MockMultipartFile("template", "l.srg", "text/plain", layout.getBytes(StandardCharsets.UTF_8)))
                .param("actors", "[\"act-supplier\"]"))
        .andExpect(status().isUnprocessableEntity());
  }
}
