package org.ecosphere.srg;

import static org.ecosphere.srg.Inputs.*;
import static org.ecosphere.srg.Problem.require;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.*;
import java.util.regex.Pattern;

/**
 * Graph export profile. It reads the conventions the file declares: the contract period on the
 * root, the monetary value object, and the type 1 (DERIVED) formulas on each actor or activity.
 * It does not require fixed formula names or a fixed currency, and it reports whatever results the
 * file supplies instead of failing when one expected name is absent.
 */
final class HvacAdapter implements ModelAdapter {
    private record RawTransfer(String fromActorId, String toActorId, String valueObject) {}

    private static final String BASE = "nl.thevalueengineers.ecosphere.e3value.metamodel.";
    static final String MODEL = BASE + "modelelement.Model";
    private static final Pattern CURRENCY_CODE = Pattern.compile("\\(([A-Za-z]{2,5})\\)");
    private static final List<String> CANONICAL = List.of("TOTAL_REVENUE", "TOTAL_EXPENSES", "NET_VALUE");

    private final Map<String, JsonNode> index = new LinkedHashMap<>();
    private final Map<String, String> formulaOwners = new HashMap<>();
    private final List<Actor> actors = new ArrayList<>();
    private final Set<String> segmentIds = new HashSet<>();
    private final Map<String, List<String>> actorActivityNames = new LinkedHashMap<>();
    private final Map<String, String> activityOwnerMap = new HashMap<>();
    private final List<RawTransfer> transfers = new ArrayList<>();
    private final Map<String, List<Row>> balances = new LinkedHashMap<>(),
            assumptions = new LinkedHashMap<>();
    private final Map<String, List<Table>> activities = new LinkedHashMap<>();
    private final String name, currency, periodLabel, span;

    HvacAdapter(JsonNode root) {
        name = str(root, "name");
        int amount = root.path("contractPeriodAmount").isInt() ? root.path("contractPeriodAmount").intValue() : 0;
        require(amount >= 1 && amount <= 24, "The contract period must be a whole number of periods from 1 to 24.");
        String unit = str(root, "contractPeriodUnit").toLowerCase(Locale.ROOT);
        require(unit.matches("[a-z][a-z ]{0,19}"), "Use a short contract period unit such as year or month.");
        periodLabel = "Contract " + (amount == 1 ? unit : plural(unit));
        span = amount == 1 ? "One contract " + unit : amount + " contract " + plural(unit);
        array(root, "containsModelElement", 2000);
        index(root);
        currency = monetaryUnit();
        Set<String> activityOwners = new HashSet<>();
        for (var e : index.values()) {
            String type = e.path("@type").asText();
            boolean segment = type.equals(BASE + "e3value.MarketSegment");
            if (!segment && !type.equals(BASE + "e3value.Actor")) continue;
            var id = token(e, "id");
            if (segment) segmentIds.add(id);
            var actor = new Actor(id, str(e, "name"), segment ? "Market segment" : "Actor", "");
            actors.add(actor);
            require(actors.size() <= 32, "Too many report actors.");
            var f = formulas(e);
            balances.put(id, results(e, f, segment, actor.name()));
            var inputs = new ArrayList<Row>();
            for (var key : List.of("SIZE", "INVESTMENT", "EXPENSES")) {
                var cell = f.get("0/" + key);
                if (cell != null)
                    inputs.add(
                            new Row(
                                    key,
                                    List.of(read(e, cell, true, key.equals("SIZE") ? "members" : currency))));
            }
            assumptions.put(id, inputs);
            var details = new ArrayList<Table>();
            var actNames = new ArrayList<String>();
            for (var ref : array(e, "performsValueActivity", 64)) {
                var activity = resolve(ref);
                String actId = token(activity, "id");
                require(
                        (BASE + "e3value.ValueActivity").equals(activity.path("@type").asText())
                                && activityOwners.add(actId),
                        "Activity must have exactly one reporting owner.");
                String actName = str(activity, "name");
                actNames.add(actName);
                activityOwnerMap.put(actId, id);
                var f2 = formulas(activity);
                details.add(
                        new Table(
                                actName + " · " + actor.name(),
                                List.of(currency),
                                results(activity, f2, false, actName),
                                id,
                                actId));
            }
            actorActivityNames.put(id, List.copyOf(actNames));
            activities.put(id, details);
        }
        require(!actors.isEmpty(), "No actors or market segments found in this export.");
        extractTransfers();
    }

    private void extractTransfers() {
        Set<String> actorIdSet = new HashSet<>();
        actors.forEach(a -> actorIdSet.add(a.id()));
        Map<String, String> portValueObject = new HashMap<>();
        Map<String, String> portContainer = new HashMap<>();
        Map<String, String> transferSrcPort = new HashMap<>();
        Map<String, String> transferDstPort = new HashMap<>();

        for (var e : index.values()) {
            String type = e.path("@type").asText();
            if ((BASE + "e3value.ValueObject").equals(type)) {
                String voName = cleanLabel(e.path("name").asText(""));
                if (voName.isEmpty()) continue;
                var ports = e.path("ofValuePort");
                if (ports.isArray()) {
                    for (var p : ports) {
                        String pid = refId(p);
                        if (pid != null) portValueObject.putIfAbsent(pid, voName);
                    }
                }
            } else if (type.endsWith(".ValueInterface")) {
                String containerId = refId(e.path("assignedToContainer"));
                if (containerId == null) continue;
                var offerings = e.path("consistsOfValueOffering");
                if (offerings.isArray()) {
                    for (var offRef : offerings) {
                        var off = resolveOptional(offRef);
                        if (off == null) continue;
                        var ports = off.path("consistsOfValuePort");
                        if (ports.isArray()) {
                            for (var pRef : ports) {
                                String pid = refId(pRef);
                                if (pid != null) portContainer.put(pid, containerId);
                            }
                        }
                    }
                }
            } else if ((BASE + "e3value.ValuePort").equals(type)) {
                String pid = e.path("id").asText("");
                if (pid.isEmpty()) continue;
                var srcTransfers = e.path("ofSourceValueTransfer");
                if (srcTransfers.isArray()) {
                    for (var vt : srcTransfers) {
                        String vtid = refId(vt);
                        if (vtid != null) transferSrcPort.putIfAbsent(vtid, pid);
                    }
                }
                var dstTransfers = e.path("ofDestinationValueTransfer");
                if (dstTransfers.isArray()) {
                    for (var vt : dstTransfers) {
                        String vtid = refId(vt);
                        if (vtid != null) transferDstPort.putIfAbsent(vtid, pid);
                    }
                }
            }
        }

        for (var e : index.values()) {
            if (!(BASE + "e3value.ValueTransfer").equals(e.path("@type").asText())) continue;
            String vtid = e.path("id").asText("");
            String sp = transferSrcPort.get(vtid);
            String dp = transferDstPort.get(vtid);
            if (sp == null || dp == null) continue;
            String sc = portContainer.get(sp);
            String dc = portContainer.get(dp);
            if (sc == null || dc == null) continue;
            String fromActor = activityOwnerMap.getOrDefault(sc, sc);
            String toActor = activityOwnerMap.getOrDefault(dc, dc);
            if (fromActor.equals(toActor)) continue;
            if (!actorIdSet.contains(fromActor) || !actorIdSet.contains(toActor)) continue;
            String vo = portValueObject.getOrDefault(sp, portValueObject.getOrDefault(dp, ""));
            if (vo.isEmpty()) vo = cleanLabel(e.path("name").asText(""));
            if (vo.isEmpty()) vo = "Value exchange";
            transfers.add(new RawTransfer(fromActor, toActor, vo));
        }
    }

    private static String refId(JsonNode ref) {
        if (ref == null || ref.isMissingNode() || ref.isNull()) return null;
        if (ref.isTextual()) {
            String s = ref.textValue();
            return s.isBlank() ? null : s;
        }
        if (ref.isObject() && ref.path("id").isTextual()) {
            String s = ref.path("id").textValue();
            return s.isBlank() ? null : s;
        }
        return null;
    }

    private JsonNode resolveOptional(JsonNode ref) {
        String id = refId(ref);
        return id == null ? null : index.get(id);
    }

    private static String cleanLabel(String s) {
        return s == null ? "" : s.replaceAll("\\s+", " ").strip();
    }

    private static String plural(String unit) {
        if (unit.endsWith("s")) return unit;
        if (unit.endsWith("y")) return unit.substring(0, unit.length() - 1) + "ies";
        return unit + "s";
    }

    /** The first value object that states its unit tells the report which money it prints. */
    private String monetaryUnit() {
        for (var e : index.values()) {
            if (!(BASE + "e3value.ValueObject").equals(e.path("@type").asText())) continue;
            var unit = e.path("unitOfMeasurement");
            if (!unit.isTextual() || unit.textValue().isBlank()) continue;
            String text = unit.textValue().strip();
            var m = CURRENCY_CODE.matcher(text);
            if (m.find()) return m.group(1).toUpperCase(Locale.ROOT);
            if (text.matches("[A-Za-z]{3}")) return text.toUpperCase(Locale.ROOT);
            String word = text.replaceAll("[^A-Za-z].*$", "");
            return word.isBlank() ? "Unit" : word.toUpperCase(Locale.ROOT);
        }
        throw new Problem(
                422, "INVALID_INPUT", "This export has no value object with a unit of measurement.");
    }

    private void index(JsonNode n) {
        if (n.isObject()) {
            if (n.has("@type"))
                require(
                        index.size() < 6000 && index.putIfAbsent(token(n, "id"), n) == null,
                        "Duplicate or excessive graph element IDs.");
            n.elements().forEachRemaining(this::index);
        } else if (n.isArray()) n.forEach(this::index);
    }

    private JsonNode resolve(JsonNode ref) {
        String id = ref.isTextual() ? ref.textValue() : token(ref, "id");
        var e = index.get(id);
        require(e != null, "A graph reference points at a missing element.");
        return e;
    }

    private Map<String, JsonNode> formulas(JsonNode e) {
        Map<String, JsonNode> f = new LinkedHashMap<>();
        for (var ref : array(e, "withFormula", 128)) {
            var n = resolve(ref);
            var type = n.path("type");
            require(
                    (BASE + "modelelement.Formula").equals(n.path("@type").asText())
                            && type.isInt()
                            && (type.intValue() == 0 || type.intValue() == 1),
                    "A formula has an invalid type.");
            require(
                    formulaOwners.putIfAbsent(token(n, "id"), token(e, "id")) == null,
                    "A reported formula must have a single owner.");
            require(
                    f.putIfAbsent(type.asText() + "/" + token(n, "name"), n) == null,
                    "Duplicate formula name and type on an element.");
        }
        return f;
    }

    /**
     * Reports the supplied derived results in file order. The familiar names come first when the
     * file has them; otherwise every derived formula the file supplies is reported as it is named.
     * A type 0 (input) formula is never shown as a result.
     */
    private List<Row> results(JsonNode e, Map<String, JsonNode> formulas, boolean segment, String label) {
        var rows = new ArrayList<Row>();
        for (var key : CANONICAL) {
            var n = formulas.get("1/" + key);
            if (n != null) rows.add(new Row(key.replace('_', ' '), List.of(read(e, n, false, currency))));
        }
        if (rows.isEmpty())
            for (var entry : formulas.entrySet())
                if (entry.getKey().startsWith("1/"))
                    rows.add(
                            new Row(
                                    entry.getKey().substring(2).replace('_', ' '),
                                    List.of(read(e, entry.getValue(), false, currency))));
        if (segment) {
            var n = formulas.get("1/NET_VALUE_PER_MEMBER");
            if (n != null) rows.add(new Row("NET VALUE PER MEMBER", List.of(read(e, n, false, currency))));
        }
        require(
                !rows.isEmpty(),
                "No derived results are present for "
                        + label
                        + ". Upload the export with its calculated values.");
        return List.copyOf(rows);
    }

    private Cell read(JsonNode owner, JsonNode f, boolean input, String unit) {
        return new Cell(
                token(owner, "id"),
                token(f, "name"),
                periodLabel,
                token(f, "id"),
                "",
                input,
                unit,
                number(f.path("value"), true));
    }

    public String name() {
        return name;
    }

    public String profile() {
        return "hvac";
    }

    public List<Actor> actors() {
        return List.copyOf(actors);
    }

    public ReportView project(Set<String> selected) {
        var shown = actors.stream().filter(a -> selected.contains(a.id())).toList();
        List<Table> totals = new ArrayList<>(),
                details = new ArrayList<>(),
                inputs = new ArrayList<>();
        var graphNodes = new ArrayList<ValueGraph.Node>();
        for (var a : shown) {
            totals.add(new Table(a.name(), List.of(currency), balances.get(a.id()), a.id(), ""));
            details.addAll(activities.get(a.id()));
            var rows =
                    assumptions.get(a.id()).stream()
                            .map(
                                    row ->
                                            new Row(
                                                    row.label()
                                                            + " ("
                                                            + row.cells().getFirst().unit()
                                                            + ")",
                                                    row.cells()))
                            .toList();
            inputs.add(new Table(a.name(), List.of("Input value"), rows, a.id(), ""));
            graphNodes.add(
                    new ValueGraph.Node(
                            a.id(),
                            a.name(),
                            a.role(),
                            segmentIds.contains(a.id()),
                            actorActivityNames.getOrDefault(a.id(), List.of())));
        }
        var graphEdges = new LinkedHashSet<ValueGraph.Edge>();
        boolean needsOther = false;
        for (var t : transfers) {
            boolean fromIn = selected.contains(t.fromActorId());
            boolean toIn = selected.contains(t.toActorId());
            if (!fromIn && !toIn) continue;
            String from = fromIn ? t.fromActorId() : "__other__";
            String to = toIn ? t.toActorId() : "__other__";
            if (!fromIn || !toIn) needsOther = true;
            graphEdges.add(new ValueGraph.Edge(from, to, t.valueObject()));
        }
        if (needsOther)
            graphNodes.add(new ValueGraph.Node("__other__", "Other party", "External", false, List.of()));
        String viewTitle = shown.size() == actors.size() ? name : "Selected actor report";
        return new ReportView(
                viewTitle,
                currency,
                span,
                "Graph export · supplied results treated as mock",
                shown,
                Map.of("period", totals, "activities", details, "inputs", inputs),
                new ValueGraph(viewTitle, graphNodes, List.copyOf(graphEdges)));
    }
}
