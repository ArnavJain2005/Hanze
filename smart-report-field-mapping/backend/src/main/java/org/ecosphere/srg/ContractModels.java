package org.ecosphere.srg;

import static org.ecosphere.srg.Inputs.*;
import static org.ecosphere.srg.ReportingInput.*;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.util.*;
import java.util.function.Function;

/**
 * Finds the value model behind a result. A single result carries it. An evaluation only names the
 * result file of each contract period, so its models come from those files when the ZIP has them.
 */
final class ContractModels {
  private ContractModels() {}

  static List<ValueGraph.Version> read(
      JsonNode root, Set<String> people, Function<String, JsonNode> sources) {
    var report = root.path("reporting");
    if (!isDated(report)) {
      var own = drawing(root.path("model"));
      if (own == null || !holders(own).equals(people)) return List.of();
      return List.of(new ValueGraph.Version("model", "", own));
    }
    record Found(String variant, List<String> when, E3Diagram diagram, LocalDate[] last) {}
    var found = new ArrayList<Found>();
    for (var p : periods(report)) {
      String source = p.path("source").asText("");
      var file = source.isBlank() ? null : sources.apply(source);
      var d = file == null ? null : drawing(file.path("model"));
      if (d == null || !people.containsAll(holders(d))) continue;
      var end = date(p.path("period"), "endDateExclusive");
      var known = found.stream().filter(f -> f.diagram().sameModel(d)).findFirst();
      if (known.isEmpty())
        found.add(
            new Found(
                str(p, "variant"),
                new ArrayList<>(List.of(periodName(p))),
                d,
                new LocalDate[] {end}));
      else {
        known.get().when().add(periodName(p));
        if (end.isAfter(known.get().last()[0])) known.get().last()[0] = end;
      }
    }
    // The model that applies last comes first: it is the one shown when nothing is chosen. The key
    // counts models by first appearance, so a saved design keeps its choice.
    return found.stream()
        .sorted(Comparator.comparing((Found f) -> f.last()[0]).reversed())
        .map(
            f ->
                new ValueGraph.Version(
                    "model-" + (found.indexOf(f) + 1),
                    f.variant() + " (" + String.join(", ", f.when()) + ")",
                    f.diagram()))
        .toList();
  }

  /** The drawings that still show someone, or an overview of the names with the reason. */
  static ValueGraph graph(String title, List<ValueGraph.Version> drawings, List<Actor> shown) {
    var ids = new HashSet<String>();
    shown.forEach(a -> ids.add(a.id()));
    var kept =
        drawings.stream()
            .map(v -> new ValueGraph.Version(v.key(), v.label(), v.diagram().restrict(ids), v.note()))
            .filter(v -> !v.diagram().participants().isEmpty())
            .toList();
    if (!kept.isEmpty()) return ValueGraph.of(title, kept);
    var overview = ValueGraph.fromActors("Participants", shown);
    if (drawings.isEmpty()) return overview;
    var v = overview.versions().getFirst();
    return ValueGraph.of(
        "Participants",
        List.of(
            new ValueGraph.Version(
                v.key(),
                v.label(),
                v.diagram(),
                "The value model in the file shows none of the selected participants, so this is an"
                    + " overview without exchanges.")));
  }

  private static E3Diagram drawing(JsonNode model) {
    if (!HvacAdapter.MODEL.equals(model.path("@type").textValue())) return null;
    try {
      return new HvacAdapter(model).diagram();
    } catch (Problem ignored) {
      return null; // The figures do not depend on the model part; fall back to the overview.
    }
  }

  private static Set<String> holders(E3Diagram d) {
    var out = new HashSet<String>();
    d.participants().forEach(n -> out.add(n.id()));
    return out;
  }
}
