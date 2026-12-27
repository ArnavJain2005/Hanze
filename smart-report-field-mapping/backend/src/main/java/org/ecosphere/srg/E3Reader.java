package org.ecosphere.srg;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;

/**
 * Reads the drawing out of an Ecosphere e3value export: participants, activities, value
 * interfaces, transfers, needs, boundary elements and dependency paths.
 *
 * <p>The direction of a transfer comes from the value offerings, not from the transfer. An
 * interface lists its incoming offering first and its outgoing offering second. The source and
 * destination of a transfer only say in which direction somebody drew the line.
 */
final class E3Reader {
  private static final String VALUE = "nl.thevalueengineers.ecosphere.e3value.metamodel.e3value.";
  private static final String PATH = "nl.thevalueengineers.ecosphere.e3value.metamodel.e3path.";
  private static final Set<String> BLANK = Set.of("", "Boundary Element", "Customer Need");

  private record Port(String face, boolean out, boolean known) {}

  private record Face(String id, String container) {}

  private record Transfer(Port from, Port to, String label, boolean money) {}

  private final Map<String, JsonNode> index;
  private final Map<String, String> owners;
  private final Set<String> holders = new LinkedHashSet<>();

  private E3Reader(Map<String, JsonNode> index, Map<String, String> owners) {
    this.index = index;
    this.owners = owners;
  }

  /**
   * @param index every model element by id
   * @param owners the performing participant of each value activity
   */
  static E3Diagram read(Map<String, JsonNode> index, List<Actor> actors, Map<String, String> owners) {
    return new E3Reader(index, owners).diagram(actors);
  }

  private E3Diagram diagram(List<Actor> actors) {
    var nodes = new ArrayList<E3Diagram.Node>();
    for (var a : actors) {
      nodes.add(E3Diagram.node(a));
      holders.add(a.id());
    }
    var names = new Names(holders);
    var short_ = new HashMap<String, String>();
    holders.forEach(id -> short_.put(id, id));
    owners.forEach(
        (activity, owner) -> {
          String id = names.next("v");
          short_.put(activity, id);
          nodes.add(
              new E3Diagram.Node(
                  id,
                  E3Diagram.ACTIVITY,
                  E3Diagram.clean(index.get(activity).path("name").asText()),
                  "",
                  owner));
        });

    var faces = new LinkedHashMap<String, Face>();
    var ports = new HashMap<String, Port>();
    of(PATH + "ValueInterface").forEach(e -> face(e, faces, ports));
    var transfers = transfers(ports);

    // An interface on a participant's edge passes its transfers on to an interface of an activity.
    var inner = new HashMap<String, Set<String>>();
    for (var t : transfers) {
      var a = faces.get(t.from().face());
      var b = faces.get(t.to().face());
      if (!holder(a).equals(holder(b))) continue;
      if (holders.contains(a.container()))
        inner.computeIfAbsent(a.id(), k -> new LinkedHashSet<>()).add(b.id());
      if (holders.contains(b.container()))
        inner.computeIfAbsent(b.id(), k -> new LinkedHashSet<>()).add(a.id());
    }

    var groups = new LinkedHashMap<List<String>, List<Transfer>>();
    for (var t : transfers) {
      var a = faces.get(t.from().face());
      var b = faces.get(t.to().face());
      boolean passing =
          holder(a).equals(holder(b))
              && (holders.contains(a.container()) || holders.contains(b.container()));
      if (passing) continue;
      var key = List.of(a.id(), b.id());
      var reverse = List.of(b.id(), a.id());
      groups.computeIfAbsent(groups.containsKey(reverse) ? reverse : key, k -> new ArrayList<>()).add(t);
    }

    var exchanges = new ArrayList<E3Diagram.Exchange>();
    var ends = new HashMap<String, String>();
    for (var g : groups.entrySet()) {
      String from = g.getKey().get(0), to = g.getKey().get(1), id = names.next("x");
      var flows = new ArrayList<E3Diagram.Flow>();
      for (var t : g.getValue()) {
        boolean asDrawn = t.from().face().equals(from);
        // Two roles that agree name the giver. Otherwise only the drawn direction is left.
        boolean roles = t.from().known() && t.to().known() && t.from().out() != t.to().out();
        boolean fromGives = roles ? asDrawn == t.from().out() : asDrawn;
        flows.add(new E3Diagram.Flow(t.label(), !fromGives, t.money()));
      }
      exchanges.add(
          new E3Diagram.Exchange(
              id, short_.get(end(from, faces, inner, ends, id + ":from")),
              short_.get(end(to, faces, inner, ends, id + ":to")), flows));
    }

    var elements = new ArrayList<E3Diagram.Element>();
    marks(PATH + "CustomerNeed", E3Diagram.NEED, "n", names, short_, elements, ends);
    marks(PATH + "BoundaryElement", E3Diagram.BOUNDARY, "b", names, short_, elements, ends);
    return new E3Diagram(nodes, exchanges, elements, links(ends)).limited();
  }

  /** The place an interface stands for: its activity when it passes transfers on to just one. */
  private String end(
      String face,
      Map<String, Face> faces,
      Map<String, Set<String>> inner,
      Map<String, String> ends,
      String name) {
    ends.putIfAbsent(face, name);
    var on = inner.getOrDefault(face, Set.of());
    on.forEach(f -> ends.putIfAbsent(f, name));
    return faces.get(on.size() == 1 ? on.iterator().next() : face).container();
  }

  private void face(JsonNode e, Map<String, Face> faces, Map<String, Port> ports) {
    String id = e.path("id").asText(), container = ref(e.path("assignedToContainer"));
    if (container == null || !(holders.contains(container) || owners.containsKey(container))) return;
    faces.put(id, new Face(id, container));
    var offerings = e.path("consistsOfValueOffering");
    for (int i = 0; i < offerings.size(); i++) {
      var offering = get(offerings.get(i));
      if (offering == null) continue;
      for (var p : offering.path("consistsOfValuePort"))
        if (ref(p) != null) ports.put(ref(p), new Port(id, i == 1, offerings.size() == 2));
    }
  }

  private List<Transfer> transfers(Map<String, Port> ports) {
    var objects = new HashMap<String, JsonNode>();
    for (var o : of(VALUE + "ValueObject"))
      for (var p : o.path("ofValuePort")) if (ref(p) != null) objects.putIfAbsent(ref(p), o);
    var from = new HashMap<String, String>();
    var to = new HashMap<String, String>();
    for (var p : of(VALUE + "ValuePort")) {
      String id = p.path("id").asText();
      for (var t : p.path("ofSourceValueTransfer")) if (ref(t) != null) from.putIfAbsent(ref(t), id);
      for (var t : p.path("ofDestinationValueTransfer")) if (ref(t) != null) to.putIfAbsent(ref(t), id);
    }
    var out = new ArrayList<Transfer>();
    for (var t : of(VALUE + "ValueTransfer")) {
      String id = t.path("id").asText(), a = from.get(id), b = to.get(id);
      if (a == null || b == null || !ports.containsKey(a) || !ports.containsKey(b)) continue;
      var object = objects.getOrDefault(a, objects.get(b));
      String label = object == null ? "" : E3Diagram.clean(object.path("name").asText());
      if (label.isEmpty()) label = E3Diagram.clean(t.path("name").asText());
      if (label.isEmpty()) label = "Value object";
      String unit = object == null ? "" : object.path("unitOfMeasurement").asText("");
      out.add(new Transfer(ports.get(a), ports.get(b), label, money(label, unit)));
    }
    return out;
  }

  private void marks(
      String type,
      String kind,
      String prefix,
      Names names,
      Map<String, String> places,
      List<E3Diagram.Element> out,
      Map<String, String> ends) {
    for (var e : of(type)) {
      String parent = places.get(ref(e.path("assignedToContainer")));
      if (parent == null) continue;
      String id = names.next(prefix), name = E3Diagram.clean(e.path("name").asText());
      out.add(new E3Diagram.Element(id, kind, BLANK.contains(name) ? "" : name, parent));
      ends.put(e.path("id").asText(), id);
    }
  }

  private List<E3Diagram.Link> links(Map<String, String> ends) {
    var points = new HashMap<String, String>();
    for (var e : index.values()) {
      String end = ends.get(e.path("id").asText());
      if (end == null) continue;
      var at = e.path("withDependencyConnectionPoint");
      if (at.isArray()) at.forEach(p -> points.put(ref(p), end));
      else if (ref(at) != null) points.put(ref(at), end);
    }
    var seen = new HashSet<Set<String>>();
    var out = new ArrayList<E3Diagram.Link>();
    for (var s : of(PATH + "DependencyPathSegment")) {
      String a = points.get(ref(s.path("withFirstDependencyConnectionPoint")));
      String b = points.get(ref(s.path("withSecondDependencyConnectionPoint")));
      if (a != null && b != null && !a.equals(b) && seen.add(Set.of(a, b)))
        out.add(new E3Diagram.Link(a, b));
    }
    return out;
  }

  /** Whether a value object is money, by its unit or by its name. */
  static boolean money(String label, String unit) {
    String l = label.toLowerCase(Locale.ROOT), u = unit.toLowerCase(Locale.ROOT);
    return u.matches(".*(euro|dollar|\\b(eur|usd|gbp|inr|chf)\\b|€|\\$|£|₹).*")
        || l.matches(
            ".*\\b(money|fees?|payments?|prices?|costs?|cash|subscriptions? fees?|commissions?|tariffs?"
                + "|revenues?|remunerations?|compensations?|rent|euros?|eur|usd)\\b.*")
        || l.matches(".*[€$£₹].*");
  }

  private String holder(Face f) {
    return owners.getOrDefault(f.container(), f.container());
  }

  private List<JsonNode> of(String type) {
    return index.values().stream().filter(e -> type.equals(e.path("@type").asText())).toList();
  }

  private JsonNode get(JsonNode ref) {
    return ref(ref) == null ? null : index.get(ref(ref));
  }

  private static String ref(JsonNode n) {
    var v = n.isObject() ? n.path("id") : n;
    return v.isTextual() && !v.textValue().isBlank() ? v.textValue() : null;
  }

  /** Short ids that no participant already uses. */
  static final class Names {
    private final Set<String> taken;
    private final Map<String, Integer> last = new HashMap<>();

    Names(Collection<String> taken) {
      this.taken = Set.copyOf(taken);
    }

    String next(String prefix) {
      String id;
      do id = prefix + last.merge(prefix, 1, Integer::sum);
      while (taken.contains(id));
      return id;
    }
  }
}
