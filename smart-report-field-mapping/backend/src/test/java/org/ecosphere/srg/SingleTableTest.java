package org.ecosphere.srg;

import static org.ecosphere.srg.Fixtures.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;

/** Layout version 2: tables of one section placed on their own. */
class SingleTableTest {
  private static final Renderer RENDERER = new Renderer(1200000);
  private static final String HEAD = "!layout 2\n# T\n";

  private static HvacAdapter hvac() {
    return new HvacAdapter(INPUTS.json(bytes("hvac.json")));
  }

  private static ReportView all(ModelAdapter a) {
    return a.project(a.selection(null));
  }

  private static List<Renderer.TableOption> tables(ReportView v, String section) {
    return RENDERER.options(v, HEAD + "{{> " + section + "}}\n", "en-GB").tables();
  }

  private static String place(Renderer.TableOption t) {
    return "{{> table " + t.section() + " " + t.key() + "}}\n";
  }

  private static List<String> titles(String html) {
    return Jsoup.parse(html).select("h3, .visual-card").stream()
        .filter(e -> e.closest(".visual-card") == null || e.hasClass("visual-card"))
        .map(e -> e.hasClass("visual-card") ? e.id() : e.text())
        .toList();
  }

  @Test
  void everySectionOffersItsTablesUnderDistinctKeys() {
    for (var view : List.of(all(hvac()), all(new VppAdapter(vpp()))))
      for (var section : view.blocks().keySet()) {
        var options = tables(view, section);
        assertEquals(view.blocks().get(section).size(), options.size(), section);
        assertEquals(
            options.size(), options.stream().map(Renderer.TableOption::key).distinct().count());
      }
  }

  @Test
  void singleTablesRenderInTheWrittenOrderNextToCharts() {
    var view = all(hvac());
    var t = tables(view, "period");
    assertTrue(t.size() >= 3);
    var html =
        RENDERER.render(
            view,
            "!layout 2\n!visual c {\"type\":\"period-bars\"}\n# T\n"
                + place(t.get(2))
                + "{{> visual c}}\n"
                + place(t.get(0)),
            "en-GB");
    assertEquals(List.of(t.get(2).title(), "visual-c", t.get(0).title()), titles(html));
    // The chart plots only the two tables that are shown.
    var alt = Jsoup.parse(html).selectFirst("#visual-c img").attr("alt");
    assertTrue(alt.contains(t.get(0).title()) && alt.contains(t.get(2).title()), alt);
    assertFalse(alt.contains(t.get(1).title()), alt);
    var ids = Jsoup.parse(html).select("[id]").eachAttr("id");
    assertEquals(ids.size(), new HashSet<>(ids).size(), "Element ids stay unique");
  }

  @Test
  void placingEveryTableShowsTheSameFiguresAsTheWholeSection() {
    var view = all(new VppAdapter(vpp()));
    var single = new StringBuilder(HEAD);
    tables(view, "financials").forEach(t -> single.append(place(t)));
    var whole = Jsoup.parse(RENDERER.render(view, HEAD + "{{> financials}}\n", "en-GB"));
    var split = Jsoup.parse(RENDERER.render(view, single.toString(), "en-GB"));
    assertEquals(whole.select("h3").eachText(), split.select("h3").eachText());
    assertEquals(whole.select("a.num").eachText(), split.select("a.num").eachText());
    assertEquals(whole.select(".source tr").eachText(), split.select(".source tr").eachText());
  }

  @Test
  void aKeyStaysWithItsParticipantWhenTheSelectionChanges() {
    var a = new VppAdapter(vpp());
    var few = a.project(Set.of("act-dso"));
    var dso = tables(few, "financials").getFirst();
    assertTrue(tables(all(a), "financials").contains(dso));

    // A table of someone who is no longer selected is refused, never swapped for another.
    var gone =
        tables(all(a), "financials").stream().filter(t -> !t.equals(dso)).findFirst().orElseThrow();
    var layout = HEAD + place(dso) + place(gone);
    var p = assertThrows(Problem.class, () -> RENDERER.render(few, layout, "en-GB"));
    assertFalse(p.getMessage().contains(gone.key()) || p.getMessage().contains(gone.title()));
    // The catalog still answers, so the screen can drop the table.
    assertEquals(List.of(dso), RENDERER.options(few, layout, "en-GB").tables());
  }

  @Test
  void keysDoNotSpellOutActorIds() {
    var a = new VppAdapter(vpp());
    for (var t : tables(all(a), "financials")) {
      assertTrue(t.key().matches("[0-9a-f]{12}"));
      a.actors().forEach(x -> assertFalse(t.key().contains(x.id())));
    }
  }

  @Test
  void chartsOfferOnlyParticipantsWhoseTableIsShown() {
    var a = hvac();
    var view = all(a);
    var t = tables(view, "period");
    var draft = HEAD + place(t.get(0)) + place(t.get(1));
    var shown = RENDERER.options(view, draft, "en-GB").participants().get("period");
    assertEquals(2, shown.size());
    var hidden =
        a.actors().stream().map(Actor::id).filter(id -> !shown.contains(id)).findFirst().orElseThrow();
    var layout =
        "!layout 2\n!visual c {\"type\":\"period-bars\",\"participants\":[\""
            + shown.iterator().next()
            + "\",\""
            + hidden
            + "\"]}\n# T\n"
            + place(t.get(0))
            + place(t.get(1))
            + "{{> visual c}}\n";
    assertThrows(
        Problem.class, () -> RENDERER.render(view, layout, "en-GB", null, a::project));
  }

  @Test
  void invalidPlacementsAreRejected() {
    var view = all(new VppAdapter(vpp()));
    var t = tables(view, "financials").getFirst();
    for (String bad :
        List.of(
            "# T\n" + place(t), // needs version 2
            HEAD + place(t) + place(t),
            HEAD + place(t) + "{{> financials}}\n",
            HEAD + "{{> financials}}\n" + place(t),
            HEAD + "{{> table missing " + t.key() + "}}\n",
            HEAD + "{{> table actors " + t.key() + "}}\n",
            HEAD + "{{> table financials 000000000000}}\n",
            HEAD + "{{> table financials ../x}}\n"))
      assertThrows(Problem.class, () -> RENDERER.render(view, bad, "en-GB"), bad);
  }
}
