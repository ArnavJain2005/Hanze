package org.ecosphere.srg;

import static org.ecosphere.srg.Fixtures.*;
import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.*;
import org.junit.jupiter.api.Test;

/** A drawing never hides that it is incomplete, and never belongs to another file. */
class DiagramRulesTest {
  private static final ObjectMapper JSON = new ObjectMapper();

  private static ModelAdapter ledger(int people, String name) {
    var rows =
        IntStream.rangeClosed(1, people)
            .mapToObj(i -> "{\"partner\":\"" + name + i + "\",\"year\":\"2027\",\"income\":" + i + "}")
            .collect(Collectors.joining(","));
    return INPUTS.loaded(("{\"rows\":[" + rows + "]}").getBytes(StandardCharsets.UTF_8), null).adapter();
  }

  private static E3Diagram star(int people, int exchanges) {
    var nodes = new ArrayList<E3Diagram.Node>();
    for (int i = 0; i < people; i++)
      nodes.add(new E3Diagram.Node("a" + i, E3Diagram.ACTOR, "Actor " + i, "", null));
    var lines = new ArrayList<E3Diagram.Exchange>();
    for (int i = 0; i < exchanges; i++)
      lines.add(
          new E3Diagram.Exchange(
              "x" + i, "a0", "a" + (1 + i % (people - 1)),
              List.of(new E3Diagram.Flow("Goods", false, false))));
    return new E3Diagram(nodes, lines, List.of(), List.of());
  }

  @Test
  void moreParticipantsThanOneDrawingHoldsAreNamedInTheReport() {
    var m = ledger(30, "Farm ");
    var all = m.selection(null);
    var version = m.project(all).graph().versions().getFirst();
    assertEquals(E3Diagram.MAX_ACTORS, version.diagram().participants().size());
    assertTrue(version.note().contains("not complete"), version.note());
    var left = m.actors().subList(24, 30).stream().map(Actor::name).toList();
    for (var name : left) assertTrue(version.note().contains(name), name);

    var html =
        new Renderer(1200000)
            .render(
                m.project(all),
                "!layout 2\n!visual d {\"type\":\"diagram\"}\n# T\n{{> actors}}\n{{> visual d}}",
                "en-GB");
    assertTrue(html.contains("This drawing is not complete"));
  }

  @Test
  void aSelectionIsMadeBeforeTheDrawingIsCut() {
    var m = ledger(30, "Farm ");
    // These six come last in the file, so cutting first would have lost them all.
    var last = m.selection(m.actors().subList(24, 30).stream().map(Actor::id).toList());
    var version = m.project(last).graph().versions().getFirst();
    assertEquals(
        last, version.diagram().participants().stream().map(E3Diagram.Node::id).collect(Collectors.toSet()));
    assertEquals("", version.note());

    var d = star(30, 40);
    var graph = ValueGraph.of("T", d.restrict(Set.of("a28", "a29")));
    assertEquals(3, graph.nodes().size(), "two participants and the other party");
    assertEquals("", graph.versions().getFirst().note());
  }

  @Test
  void leftOutExchangesAreCounted() {
    var version = ValueGraph.of("T", star(5, 83)).versions().getFirst();
    assertEquals(E3Diagram.MAX_EXCHANGES, version.diagram().exchanges().size());
    assertTrue(version.note().contains("3 value exchanges"), version.note());
    assertFalse(version.note().contains("transfer"), "counted once, with their exchange");
  }

  @Test
  void anIdWithSpacesAndSignsSurvivesTheEditor() throws Exception {
    var m = ledger(2, "Unit A/2: noord ");
    var d = m.project(m.selection(null)).graph().versions().getFirst().diagram();
    var back = E3Diagram.parse(JSON.readTree(JSON.writeValueAsString(E3Scene.of(d).placed())));
    assertTrue(back.sameModel(d));
    assertEquals(m.actors().getFirst().id(), back.nodes().getFirst().id());
    assertEquals("Unit A/2: noord 1", back.nodes().getFirst().id());
  }

  private static String report(ModelAdapter m, Set<String> selected, E3Diagram d) throws Exception {
    return new Renderer(1200000)
        .render(
            m.project(selected),
            "!layout 2\n!visual d {\"type\":\"diagram\"}\n!diagram " + JSON.writeValueAsString(d)
                + "\n# T\n{{> actors}}\n{{> visual d}}",
            "en-GB");
  }

  private static E3Diagram drawing(String... idAndName) {
    var nodes = new ArrayList<E3Diagram.Node>();
    for (int i = 0; i < idAndName.length; i += 2)
      nodes.add(new E3Diagram.Node(idAndName[i], E3Diagram.ACTOR, idAndName[i + 1], "", null));
    return new E3Diagram(nodes, List.of(), List.of(), List.of());
  }

  @Test
  void aSavedDrawingHoldsOnlyParticipantsOfTheReportAndAddedOnes() throws Exception {
    var m = ledger(3, "Farm ");
    var two = m.selection(List.of("Farm 1", "Farm 2"));
    assertTrue(report(m, two, drawing("Farm 1", "Renamed", "p1", "New actor")).contains(Visuals.EDITED));
    // Left out of this report, even under another name, and simply from another file.
    for (var id : List.of("Farm 3", "act-supplier")) {
      var d = drawing("Farm 1", "Farm 1", id, "Someone");
      var p = assertThrows(Problem.class, () -> report(m, two, d), id);
      assertTrue(p.getMessage().contains("not in this report"));
      assertFalse(p.getMessage().contains(id), "the message must not name the participant");
    }
  }
}
