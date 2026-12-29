package org.ecosphere.srg;

import static org.ecosphere.srg.Problem.require;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * An e3value value model as a drawing: who exchanges what with whom.
 *
 * <p>The app builds one from an uploaded model, and the e3value mode sends an edited one back in
 * the layout file. It holds names and structure only. It never holds an amount, and editing it
 * never changes a figure in the report.
 *
 * <p>Positions are optional. Without them {@link E3Scene} arranges the participants.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
record E3Diagram(
    List<Node> nodes, List<Exchange> exchanges, List<Element> elements, List<Link> links) {

  static final String ACTOR = "actor", SEGMENT = "segment", ACTIVITY = "activity";
  static final String NEED = "need", BOUNDARY = "boundary";

  /** Stands for every participant that was left out of the report. */
  static final String OTHER = "__other__";

  static final int MAX_ACTORS = 24, MAX_ACTIVITIES = 60, MAX_EXCHANGES = 80, MAX_FLOWS = 8;
  static final int MAX_ELEMENTS = 40, MAX_LINKS = 200, MAX_JSON = 40_000;
  private static final int MAX_NAME = 120, MAX_AT = 4000;

  /** An actor or market segment, or a value activity inside its {@code parent}. */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  record Node(
      String id,
      String kind,
      String name,
      String role,
      String parent,
      Integer x,
      Integer y,
      Integer w,
      Integer h) {
    Node(String id, String kind, String name, String role, String parent) {
      this(id, kind, name, role, parent, null, null, null, null);
    }

    boolean top() {
      return !ACTIVITY.equals(kind);
    }

    boolean placed() {
      return x != null && y != null;
    }

    Node at(Integer x, Integer y, Integer w, Integer h) {
      return new Node(id, kind, name, role, parent, x, y, w, h);
    }
  }

  /** One value object that changes hands. {@code back} means it goes from "to" to "from". */
  record Flow(String label, boolean back, boolean money) {}

  /** The value transfers between two value interfaces, one at each end. */
  record Exchange(String id, String from, String to, List<Flow> flows) {
    Exchange {
      flows = List.copyOf(flows);
    }
  }

  /** A customer need (start of a dependency path) or a boundary element (its end). */
  record Element(String id, String kind, String name, String parent) {}

  /**
   * One step of a dependency path. An end is an element id, or an exchange id followed by {@code
   * :from} or {@code :to} for the value interface at that end.
   */
  record Link(String a, String b) {}

  E3Diagram {
    nodes = List.copyOf(nodes);
    exchanges = List.copyOf(exchanges);
    elements = List.copyOf(elements);
    links = List.copyOf(links);
  }

  static E3Diagram ofActors(List<Actor> actors) {
    return new E3Diagram(actors.stream().map(E3Diagram::node).toList(), List.of(), List.of(), List.of());
  }

  static Node node(Actor a) {
    boolean segment = "Market segment".equalsIgnoreCase(a.role());
    return new Node(a.id(), segment ? SEGMENT : ACTOR, clean(a.name()), clean(a.role()), null);
  }

  /** File text as one plain line that a layout file can hold. */
  static String clean(String s) {
    String t = s == null ? "" : s.replaceAll("[<>{}]", " ");
    t = t.replace("[#", "[ #").replace("[@", "[ @").replace("[=", "[ =");
    t = t.replaceAll("[\\p{Cntrl}\\s\\u00a0]+", " ").strip();
    return t.length() <= MAX_NAME ? t : t.substring(0, MAX_NAME - 1).strip() + "…";
  }

  Map<String, Node> byId() {
    var out = new LinkedHashMap<String, Node>();
    nodes.forEach(n -> out.put(n.id(), n));
    return out;
  }

  List<Node> participants() {
    return nodes.stream().filter(Node::top).toList();
  }

  /** The participant that holds a node: itself, or the owner of an activity. */
  static String holder(Map<String, Node> byId, String id) {
    var n = byId.get(id);
    return n == null ? null : n.top() ? n.id() : n.parent();
  }

  /**
   * The part a reader of this selection may see. Every excluded participant becomes one "Other
   * party" without its activities, needs or paths, and exchanges between excluded ones go.
   */
  E3Diagram restrict(Set<String> selected) {
    var all = byId();
    var kept = new ArrayList<Node>();
    for (var n : nodes) if (selected.contains(holder(all, n.id()))) kept.add(n);
    var ids = kept.stream().map(Node::id).collect(Collectors.toSet());
    var lines = new ArrayList<Exchange>();
    for (var e : exchanges) {
      boolean from = ids.contains(e.from()), to = ids.contains(e.to());
      if (from || to)
        lines.add(new Exchange(e.id(), from ? e.from() : OTHER, to ? e.to() : OTHER, e.flows()));
    }
    if (lines.stream().anyMatch(e -> e.from().equals(OTHER) || e.to().equals(OTHER)))
      kept.add(new Node(OTHER, ACTOR, "Other party", "External", null));
    var marks = elements.stream().filter(m -> ids.contains(m.parent())).toList();
    var ends = new HashSet<String>();
    marks.forEach(m -> ends.add(m.id()));
    for (var e : lines) {
      if (!e.from().equals(OTHER)) ends.add(e.id() + ":from");
      if (!e.to().equals(OTHER)) ends.add(e.id() + ":to");
    }
    var paths =
        links.stream().filter(l -> ends.contains(l.a()) && ends.contains(l.b())).toList();
    return new E3Diagram(kept, lines, marks, paths);
  }

  /** The largest part that still fits the limits of the e3value mode, in file order. */
  E3Diagram limited() {
    var ids = new HashSet<String>();
    var kept = new ArrayList<Node>();
    for (var n : nodes)
      if (n.top() && ids.size() < MAX_ACTORS) {
        ids.add(n.id());
        kept.add(n);
      }
    int activities = 0;
    for (var n : nodes)
      if (!n.top() && ids.contains(n.parent()) && activities++ < MAX_ACTIVITIES) kept.add(n);
    kept.forEach(n -> ids.add(n.id()));
    var lines =
        exchanges.stream()
            .filter(e -> ids.contains(e.from()) && ids.contains(e.to()))
            .limit(MAX_EXCHANGES)
            .map(e -> new Exchange(e.id(), e.from(), e.to(), e.flows().stream().limit(MAX_FLOWS).toList()))
            .toList();
    var marks = elements.stream().filter(m -> ids.contains(m.parent())).limit(MAX_ELEMENTS).toList();
    var ends = new HashSet<String>();
    marks.forEach(m -> ends.add(m.id()));
    lines.forEach(e -> ends.addAll(List.of(e.id() + ":from", e.id() + ":to")));
    var paths =
        links.stream()
            .filter(l -> ends.contains(l.a()) && ends.contains(l.b()))
            .limit(MAX_LINKS)
            .toList();
    return new E3Diagram(kept, lines, marks, paths);
  }

  /** Says in one sentence what a smaller drawing of this model leaves out, or nothing. */
  String missing(E3Diagram small) {
    var kept = small.byId();
    var people =
        participants().stream()
            .filter(n -> !kept.containsKey(n.id()))
            .map(n -> n.id().equals(OTHER) ? "the other party" : n.name())
            .toList();
    var parts = new ArrayList<String>();
    count(parts, nodes.size() - participants().size(), small.nodes.size() - small.participants().size(),
        "value activity", "value activities");
    count(parts, exchanges.size(), small.exchanges.size(), "value exchange", "value exchanges");
    var lines = small.exchanges.stream().map(Exchange::id).collect(Collectors.toSet());
    count(
        parts,
        exchanges.stream().filter(e -> lines.contains(e.id())).mapToInt(e -> e.flows().size()).sum(),
        small.exchanges.stream().mapToInt(e -> e.flows().size()).sum(),
        "value transfer", "value transfers");
    count(parts, elements.size(), small.elements.size(), "need or boundary element",
        "needs and boundary elements");
    count(parts, links.size(), small.links.size(), "step of a dependency path",
        "steps of dependency paths");
    if (!people.isEmpty())
      parts.addFirst(
          people.size() <= 8
              ? String.join(", ", people)
              : String.join(", ", people.subList(0, 8)) + " and " + (people.size() - 8)
                  + " more participants");
    return parts.isEmpty()
        ? ""
        : "This drawing is not complete, because the model is too large for one picture. It leaves"
            + " out: " + String.join("; ", parts) + ".";
  }

  private static void count(List<String> out, int all, int kept, String one, String more) {
    int n = all - kept;
    if (n > 0) out.add(n + " " + (n == 1 ? one : more));
  }

  /**
   * An edited drawing may hold the participants of the report, the "Other party", and the ones the
   * author added in the e3value mode, which are numbered p1, p2 and so on. Any other one comes from
   * another file, or was left out of this report.
   */
  void requireParticipants(Set<String> inReport) {
    for (var n : participants())
      require(
          inReport.contains(n.id()) || n.id().equals(OTHER) || n.id().matches("p[0-9]{1,6}"),
          "The e3value diagram saved in this design shows a participant that is not in this report."
              + " Remove it in e3value mode, or use the diagram of your file.");
  }

  /** The model without positions, to tell a moved diagram from a changed one. */
  E3Diagram content() {
    return new E3Diagram(
        nodes.stream().map(n -> n.at(null, null, null, null)).toList(), exchanges, elements, links);
  }

  /** Whether both show the same model, wherever its parts stand and in whatever order. */
  boolean sameModel(E3Diagram o) {
    var a = content();
    var b = o.content();
    return Set.copyOf(a.nodes).equals(Set.copyOf(b.nodes))
        && Set.copyOf(a.exchanges).equals(Set.copyOf(b.exchanges))
        && Set.copyOf(a.elements).equals(Set.copyOf(b.elements))
        && Set.copyOf(a.links).equals(Set.copyOf(b.links));
  }

  /** Every name and flow in words, for readers who cannot see the drawing. */
  String describe() {
    var all = byId();
    var people = new ArrayList<String>();
    for (var n : participants()) {
      var parts = new ArrayList<String>();
      parts.add(n.role().isEmpty() ? (n.kind().equals(SEGMENT) ? "Market segment" : "Actor") : n.role());
      nodes.stream()
          .filter(v -> !v.top() && v.parent().equals(n.id()))
          .forEach(v -> parts.add("activity " + v.name()));
      elements.stream()
          .filter(m -> n.id().equals(holder(all, m.parent())))
          .forEach(
              m -> parts.add((m.kind().equals(NEED) ? "customer need " : "boundary element ") + m.name()));
      people.add(n.name() + " (" + String.join("; ", parts) + ")");
    }
    var b = new StringBuilder("Participants: ").append(String.join("; ", people)).append(".");
    if (!exchanges.isEmpty())
      b.append(" Exchanges: ")
          .append(
              exchanges.stream()
                  .flatMap(
                      e ->
                          e.flows().stream()
                              .map(
                                  f ->
                                      party(all, f.back() ? e.to() : e.from())
                                          + " to "
                                          + party(all, f.back() ? e.from() : e.to())
                                          + ": "
                                          + f.label()))
                  .collect(Collectors.joining("; ")))
          .append(".");
    return b.toString();
  }

  private static String party(Map<String, Node> all, String id) {
    return all.get(holder(all, id)).name();
  }

  // ---------------------------------------------------------------------------
  // Reading an edited diagram
  // ---------------------------------------------------------------------------

  /** Reads and checks a diagram that came from a layout file or the e3value mode. */
  static E3Diagram parse(JsonNode root) {
    only(root, Set.of("nodes", "exchanges", "elements", "links"));
    var nodes = new ArrayList<Node>();
    var ids = new HashSet<String>();
    for (var n : list(root, "nodes", MAX_ACTORS + MAX_ACTIVITIES)) {
      only(n, Set.of("id", "kind", "name", "role", "parent", "x", "y", "w", "h"));
      String kind = choice(n, "kind", ACTOR, SEGMENT, ACTIVITY);
      boolean activity = kind.equals(ACTIVITY);
      nodes.add(
          new Node(
              id(n, "id", ids),
              kind,
              text(n, "name", false),
              n.has("role") ? text(n, "role", true) : "",
              activity ? ref(n, "parent") : null,
              activity ? null : at(n, "x", -MAX_AT, MAX_AT),
              activity ? null : at(n, "y", -MAX_AT, MAX_AT),
              activity ? null : at(n, "w", 120, 900),
              activity ? null : at(n, "h", 40, MAX_AT)));
    }
    var byId = nodes.stream().collect(Collectors.toMap(Node::id, n -> n));
    long actors = nodes.stream().filter(Node::top).count();
    require(actors >= 1, "The e3value diagram needs at least one actor or market segment.");
    require(actors <= MAX_ACTORS, "The e3value diagram can hold " + MAX_ACTORS + " participants.");
    require(
        nodes.size() - actors <= MAX_ACTIVITIES,
        "The e3value diagram can hold " + MAX_ACTIVITIES + " value activities.");
    for (var n : nodes)
      require(
          n.top() || (byId.containsKey(n.parent()) && byId.get(n.parent()).top()),
          "A value activity in the e3value diagram has no owner.");
    var exchanges = new ArrayList<Exchange>();
    var ends = new HashSet<String>();
    for (var e : list(root, "exchanges", MAX_EXCHANGES)) {
      only(e, Set.of("id", "from", "to", "flows"));
      var flows = new ArrayList<Flow>();
      for (var f : list(e, "flows", MAX_FLOWS)) {
        only(f, Set.of("label", "back", "money"));
        flows.add(new Flow(text(f, "label", false), flag(f, "back"), flag(f, "money")));
      }
      require(!flows.isEmpty(), "Each exchange in the e3value diagram needs a value object.");
      var x = new Exchange(id(e, "id", ids), ref(e, "from"), ref(e, "to"), flows);
      require(
          byId.containsKey(x.from()) && byId.containsKey(x.to()) && !x.from().equals(x.to()),
          "An exchange in the e3value diagram must connect two different parts.");
      var a = byId.get(x.from());
      var b = byId.get(x.to());
      require(
          !a.id().equals(b.parent()) && !b.id().equals(a.parent()),
          "An exchange in the e3value diagram cannot connect a participant to its own activity.");
      require(!x.id().contains(":"), "The e3value diagram has an invalid identifier.");
      exchanges.add(x);
      ends.add(x.id() + ":from");
      ends.add(x.id() + ":to");
    }
    var elements = new ArrayList<Element>();
    for (var m : list(root, "elements", MAX_ELEMENTS)) {
      only(m, Set.of("id", "kind", "name", "parent"));
      var mark =
          new Element(
              id(m, "id", ids), choice(m, "kind", NEED, BOUNDARY), text(m, "name", true), ref(m, "parent"));
      require(
          byId.containsKey(mark.parent()), "A need or boundary element has no place in the diagram.");
      require(!mark.id().contains(":"), "The e3value diagram has an invalid identifier.");
      elements.add(mark);
      ends.add(mark.id());
    }
    var links = new ArrayList<Link>();
    for (var l : list(root, "links", MAX_LINKS)) {
      only(l, Set.of("a", "b"));
      String a = l.path("a").asText(), b = l.path("b").asText();
      require(
          ends.contains(a) && ends.contains(b) && !a.equals(b),
          "A dependency path in the e3value diagram has a loose end.");
      links.add(new Link(a, b));
    }
    return new E3Diagram(nodes, exchanges, elements, links);
  }

  private static void only(JsonNode n, Set<String> fields) {
    require(n != null && n.isObject(), "The e3value diagram is not in the expected form.");
    n.fieldNames()
        .forEachRemaining(
            f -> require(fields.contains(f), "The e3value diagram has an unsupported setting."));
  }

  private static List<JsonNode> list(JsonNode n, String key, int max) {
    var a = n.path(key);
    if (a.isMissingNode()) return List.of();
    require(
        a.isArray() && a.size() <= max, "The e3value diagram can hold at most " + max + " " + key + ".");
    var out = new ArrayList<JsonNode>();
    a.forEach(out::add);
    return out;
  }

  /**
   * Participants keep the ID of the file, and a mapped file may use any short text, such as "Unit
   * A/2". An ID is only compared, never shown, so plain text without control characters will do.
   */
  private static String ref(JsonNode n, String key) {
    var v = n.path(key);
    require(
        v.isTextual()
            && !v.textValue().isBlank()
            && v.textValue().length() <= ReportLimits.KEY_CHARACTERS
            && v.textValue().codePoints().noneMatch(Character::isISOControl),
        "The e3value diagram has an invalid identifier.");
    return v.textValue();
  }

  private static String id(JsonNode n, String key, Set<String> used) {
    String s = ref(n, key);
    require(used.add(s), "The e3value diagram uses one identifier twice.");
    return s;
  }

  private static String text(JsonNode n, String key, boolean blank) {
    var v = n.path(key);
    require(v.isTextual(), "The e3value diagram needs a " + key + " for each part.");
    String s = v.textValue().strip();
    require(blank || !s.isEmpty(), "Give every part of the e3value diagram a name.");
    require(s.length() <= MAX_NAME, "A name in the e3value diagram is too long.");
    require(ReportTemplate.isPlain(s), "Use plain text for the names in the e3value diagram.");
    return s;
  }

  private static String choice(JsonNode n, String key, String... allowed) {
    var v = n.path(key).asText();
    require(Stream.of(allowed).anyMatch(v::equals), "The e3value diagram has an unknown " + key + ".");
    return v;
  }

  private static boolean flag(JsonNode n, String key) {
    var v = n.path(key);
    require(
        v.isBoolean() || v.isMissingNode(), "Expected true or false in " + key + " of the diagram.");
    return v.asBoolean(false);
  }

  private static Integer at(JsonNode n, String key, int min, int max) {
    var v = n.path(key);
    if (v.isMissingNode() || v.isNull()) return null;
    require(
        v.isNumber() && v.doubleValue() >= min && v.doubleValue() <= max,
        "A position in the e3value diagram is out of range.");
    return (int) Math.round(v.doubleValue());
  }
}
