package org.ecosphere.srg;

import static org.ecosphere.srg.Inputs.*;
import static org.ecosphere.srg.Problem.require;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.*;

/** Adapter for the design team's versioned fixture; the platform graph uses a different adapter. */
final class VppAdapter implements ModelAdapter {
    private record Source(String id, String prop) {}

    private record Series(String label, String unit, List<Cell> cells) {}

    private record Transfer(String from, String to, Series series) {}

    private record Assumption(Set<String> readers, Series series) {}

    private record Accounts(List<Row> lines, Map<String, Row> totals, Cell npv) {}

    private static final List<String> TOTALS =
            List.of(
                    "revenue",
                    "expenses",
                    "investment",
                    "netCashFlow",
                    "discountedCashFlow",
                    "cumulativeNpv");
    private static final List<String> PROPS =
            List.of("revenue", "expenses", "investment", "net", "discounted", "cumulativeNpv");
    private static final List<String> LABELS =
            List.of(
                    "Revenue",
                    "Expenses",
                    "Investment",
                    "Net cash flow",
                    "Discounted cash flow",
                    "Cumulative NPV");
    private final String name, currency;
    private final List<String> years;
    private final Map<String, String> types = new LinkedHashMap<>();
    private final Map<String, Actor> actors = new LinkedHashMap<>();
    private final E3Diagram diagram;
    private final Map<Source, Series> sources = new HashMap<>();
    private final Map<String, String> activityOwners = new HashMap<>();
    private final Map<String, Transfer> transfers = new LinkedHashMap<>();
    private final List<Assumption> assumptions = new ArrayList<>();
    private final Map<String, Accounts> accounts = new LinkedHashMap<>();

    VppAdapter(JsonNode root) {
        var model = root.path("model");
        register(model, "Model");
        name = str(model, "name");
        currency = token(model, "currency");
        require(currency.matches("[A-Z]{3}"), "Expected a three-letter currency.");
        var time = model.path("timeframe");
        require("year".equals(str(time, "unit")), "VPP timeframe must use years.");
        var axis = new ArrayList<String>();
        int last = 0;
        for (var y : array(time, "years", 10)) {
            require(
                    y.isInt()
                            && y.intValue() > last
                            && y.intValue() >= 1000
                            && y.intValue() <= 9999,
                    "Use ascending, distinct calendar years.");
            last = y.intValue();
            axis.add(y.asText());
        }
        require(!axis.isEmpty(), "At least one calendar year is required.");
        years = List.copyOf(axis);
        for (var a : array(root, "actors", ReportLimits.PARTICIPANTS)) {
            var type = token(a, "type");
            require(
                    Set.of("ElementaryActor", "MarketSegment").contains(type),
                    "Unsupported VPP actor type.");
            var id = register(a, type);
            actors.put(
                    id,
                    new Actor(
                            id,
                            str(a, "name"),
                            str(a, "role"),
                            Assets.logo(a.path("logo").asText(""))));
        }
        require(!actors.isEmpty(), "Model needs at least one actor.");
        var names = new E3Reader.Names(actors.keySet());
        var nodes = new ArrayList<E3Diagram.Node>();
        for (var a : actors.values())
            nodes.add(
                    new E3Diagram.Node(
                            a.id(),
                            "MarketSegment".equals(types.get(a.id()))
                                    ? E3Diagram.SEGMENT
                                    : E3Diagram.ACTOR,
                            E3Diagram.clean(a.name()),
                            E3Diagram.clean(a.role()),
                            null));
        var exchanges = new ArrayList<E3Diagram.Exchange>();
        var objects = new LinkedHashMap<String, JsonNode>();
        for (var o : array(root, "valueObjects", 128)) objects.put(register(o, "ValueObject"), o);
        for (var a : array(root, "valueActivities", 128)) {
            var id = register(a, "ValueActivity");
            var owner = token(a, "performedBy");
            require(actors.containsKey(owner), "Activity has an unknown performing actor.");
            activityOwners.put(id, owner);
            String actName = E3Diagram.clean(a.path("name").asText(""));
            if (!actName.isEmpty())
                nodes.add(
                        new E3Diagram.Node(
                                names.next("v"), E3Diagram.ACTIVITY, actName, "", owner));
            for (var p : array(a, "properties", 48)) {
                var prop = token(p, "property");
                putSource(
                        id,
                        prop,
                        new Series(
                                str(p, "label"),
                                str(p, "unit"),
                                series(p, id, prop, str(p, "unit"), false)));
            }
        }
        for (var tx : array(root, "valueTransactions", 128)) {
            register(tx, "ValueTransaction");
            // One exchange per pair of partners: what one gives and what it gets back.
            var pairs = new LinkedHashMap<Set<String>, List<E3Diagram.Flow>>();
            var first = new HashMap<Set<String>, List<String>>();
            for (var t : array(tx, "transfers", 64)) {
                var id = register(t, "ValueTransfer");
                var from = token(t, "from");
                var to = token(t, "to");
                var o = objects.get(token(t, "valueObject"));
                require(
                        actors.containsKey(from) && actors.containsKey(to) && o != null,
                        "Transfer references an unknown actor or value object.");
                var unit = str(t, "unit");
                var prop = token(t, "property");
                var s = new Series(str(o, "name"), unit, series(t, id, prop, unit, false));
                putSource(id, prop, s);
                transfers.put(id, new Transfer(from, to, s));
                if (from.equals(to)) continue;
                var ends = first.computeIfAbsent(Set.of(from, to), k -> List.of(from, to));
                pairs.computeIfAbsent(Set.of(from, to), k -> new ArrayList<>())
                        .add(
                                new E3Diagram.Flow(
                                        E3Diagram.clean(s.label),
                                        !ends.getFirst().equals(from),
                                        E3Reader.money(s.label, unit)));
            }
            pairs.forEach(
                    (pair, flows) ->
                            exchanges.add(
                                    new E3Diagram.Exchange(
                                            names.next("x"),
                                            first.get(pair).get(0),
                                            first.get(pair).get(1),
                                            flows)));
        }
        diagram = new E3Diagram(nodes, exchanges, List.of(), List.of());
        var parameters = new HashMap<String, Series>();
        for (var p : array(root, "parameters", 256)) {
            var id = register(p, "Parameter");
            var owner = token(p, "owner");
            var unit = str(p, "unit");
            require(
                    owner.equals("model")
                            || actors.containsKey(owner)
                            || activityOwners.containsKey(owner)
                            || transfers.containsKey(owner),
                    "Parameter owner is missing or unsupported.");
            require(bool(p, "input"), "A parameter must be marked as input.");
            Set<String> readers = new HashSet<>();
            if (p.has("visibleTo") && p.get("visibleTo").isNull()) {
                require(
                        owner.equals("model"),
                        "A non-global parameter requires explicit visibleTo actor IDs.");
                readers.addAll(actors.keySet());
            } else
                for (var a : array(p, "visibleTo", ReportLimits.PARTICIPANTS)) {
                    require(
                            a.isTextual()
                                    && actors.containsKey(a.textValue())
                                    && readers.add(a.textValue()),
                            "Invalid actor in visibleTo.");
                }
            var cells =
                    bool(p, "perYear")
                            ? series(p, id, "value", unit, true)
                            : List.of(
                                    cell(p.path("value"), id, "value", "", unit, true, formula(p)));
            var s = new Series(str(p, "name"), unit, cells);
            assumptions.add(new Assumption(Set.copyOf(readers), s));
            parameters.put(id, s);
        }
        var discount = model.path("discountRate");
        var discountId = token(discount.path("ref"), "elementId");
        var rate = cell(discount, discountId, "value", "", "%", true, "");
        var parameter = parameters.get(discountId);
        require(
                parameter != null
                        && parameter.unit.equals("%")
                        && parameter.cells.size() == 1
                        && parameter.cells.getFirst().period().isEmpty()
                        && rate.value().compareTo(parameter.cells.getFirst().value()) == 0,
                "Model discountRate must agree with its scalar percentage parameter.");
        var result = root.path("results");
        require(
                result.isObject() && result.size() == actors.size(),
                "Each listed actor needs exactly one results entry.");
        for (var id : actors.keySet()) {
            require(result.path(id).isObject(), "Missing results for a listed actor.");
            accounts.put(id, readAccounts(id, result.get(id)));
        }
    }

    private String register(JsonNode n, String type) {
        var id = token(n, "id");
        require(types.putIfAbsent(id, type) == null, "Element IDs must be unique.");
        return id;
    }

    private void putSource(String id, String prop, Series s) {
        require(
                sources.putIfAbsent(new Source(id, prop), s) == null,
                "Duplicate property for a source element.");
    }

    private Cell cell(
            JsonNode n,
            String id,
            String prop,
            String year,
            String unit,
            boolean input,
            String formula) {
        var r = n.path("ref");
        require(
                id.equals(token(r, "elementId"))
                        && prop.equals(token(r, "property"))
                        && token(r, "elementType").equals(types.get(id))
                        && bool(n, "input") == input,
                "A numeric cell has an incorrect element, property, type or input flag.");
        if (year.isEmpty())
            require(!n.has("year") && !r.has("year"), "Unexpected year on a scalar.");
        else
            require(
                    n.path("year").isInt()
                            && r.path("year").isInt()
                            && n.get("year").asText().equals(year)
                            && r.get("year").asText().equals(year),
                    "Cell and trace years must match the timeframe in order.");
        return new Cell(id, prop, year, "", formula, input, unit, number(n.path("value"), false));
    }

    private List<Cell> series(JsonNode n, String id, String prop, String unit, boolean input) {
        var values = array(n, "values", 10);
        require(
                values.size() == years.size(),
                "A numeric series must have one value per report year.");
        List<Cell> cells = new ArrayList<>();
        var f = formula(n);
        for (int i = 0; i < values.size(); i++)
            cells.add(cell(values.get(i), id, prop, years.get(i), unit, input, f));
        return List.copyOf(cells);
    }

    private Accounts readAccounts(String actor, JsonNode n) {
        var lines = new ArrayList<Row>();
        for (var l : array(n, "lines", 128)) {
            String id = token(l, "elementId"), prop = token(l, "property"), kind = token(l, "kind");
            require(
                    Set.of("investment", "revenue", "expense").contains(kind)
                            && token(l, "elementType").equals(types.get(id)),
                    "Invalid financial line kind or element type.");
            var tr = transfers.get(id);
            var s = sources.get(new Source(id, prop));
            require(
                    s != null
                            && (actor.equals(activityOwners.get(id))
                                    || tr != null
                                            && (actor.equals(tr.from) || actor.equals(tr.to))),
                    "Financial line must belong to its actor and reference a known source"
                        + " property.");
            require(s.unit.equals(currency), "Financial line must use the model currency.");
            var cells = series(l, id, prop, currency, false);
            for (int i = 0; i < cells.size(); i++)
                require(
                        cells.get(i).value().compareTo(s.cells.get(i).value()) == 0
                                && cells.get(i).formula().equals(s.cells.get(i).formula()),
                        "Financial line differs from its source property.");
            lines.add(Row.line(str(l, "label"), kind, cells));
        }
        Map<String, Row> totals = new LinkedHashMap<>();
        for (int i = 0; i < TOTALS.size(); i++) {
            var key = TOTALS.get(i);
            totals.put(
                    key,
                    new Row(
                            LABELS.get(i),
                            series(
                                    n.path("totals").path(key),
                                    actor,
                                    "cashFlow." + PROPS.get(i),
                                    currency,
                                    false)));
        }
        var npv = n.path("npv");
        return new Accounts(
                List.copyOf(lines),
                Collections.unmodifiableMap(totals),
                cell(npv, actor, "npv", "", currency, false, formula(npv)));
    }

    public String name() {
        return name;
    }

    public String profile() {
        return "vpp";
    }

    public List<Actor> actors() {
        return List.copyOf(actors.values());
    }

    // In a partial report, keep a formula only if every operand is safe to disclose.
    private Set<String> formulaWords(Set<String> selected) {
        var allowed =
                new HashSet<>(
                        List.of(
                                "sum",
                                "of",
                                "revenue",
                                "expense",
                                "lines",
                                "investment",
                                "expenses",
                                "net",
                                "running",
                                "discounted",
                                "cash",
                                "flow",
                                "year",
                                "only",
                                "0",
                                "1",
                                "1000"));
        allowed.addAll(years);
        for (var p : assumptions)
            if (!Collections.disjoint(p.readers, selected))
                allowed.add(p.series.cells.getFirst().element());
        for (var entry : sources.keySet()) {
            var tr = transfers.get(entry.id);
            if (selected.contains(activityOwners.getOrDefault(entry.id, ""))
                    || tr != null && (selected.contains(tr.from) || selected.contains(tr.to)))
                allowed.add(entry.id + "." + entry.prop);
        }
        return allowed;
    }

    private List<Cell> visible(List<Cell> cells, Set<String> allowed) {
        if (allowed == null) return cells;
        return cells.stream()
                .map(
                        c -> {
                            for (String word : c.formula().split("[\\s×÷−–+()^]+"))
                                if (!word.isEmpty() && !allowed.contains(word))
                                    return c.restricted();
                            return c;
                        })
                .toList();
    }

    public ReportView project(Set<String> selected) {
        boolean full = selected.size() == actors.size();
        var allowed = full ? null : formulaWords(selected);
        var shown = actors().stream().filter(a -> selected.contains(a.id())).toList();
        Map<String, List<Table>> blocks = new LinkedHashMap<>();
        var npv = new ArrayList<Row>();
        var cash = new ArrayList<Row>();
        var trend = new ArrayList<Row>();
        var details = new ArrayList<Table>();
        for (var a : shown) {
            var result = accounts.get(a.id());
            npv.add(new Row(a.name(), visible(List.of(result.npv), allowed)));
            cash.add(new Row(a.name(), visible(result.totals.get("netCashFlow").cells(), allowed)));
            trend.add(
                    new Row(
                            a.name(),
                            visible(result.totals.get("cumulativeNpv").cells(), allowed)));
            var rows = new ArrayList<Row>();
            for (var row : result.lines) {
                var cells = visible(row.cells(), allowed);
                var t = transfers.get(row.cells().getFirst().element());
                // Without its kind, this line takes no part in a breakdown of the total.
                boolean hidden = t != null && !(selected.contains(t.from) && selected.contains(t.to));
                rows.add(
                        hidden
                                ? new Row("Exchange with other party", cells)
                                : Row.line(row.item(), row.kind(), cells));
            }
            result.totals
                    .values()
                    .forEach(r -> rows.add(new Row(r.label(), visible(r.cells(), allowed))));
            details.add(new Table(a.name() + " · " + currency, years, rows, a.id(), ""));
        }
        blocks.put("npv", List.of(new Table("Full-period value", List.of(currency), npv)));
        blocks.put("cash", List.of(new Table("Net cash flow · " + currency, years, cash)));
        blocks.put("trend", List.of(new Table("Cumulative NPV · " + currency, years, trend)));
        blocks.put("financials", details);
        var exchange = new ArrayList<Row>();
        for (var t : transfers.values())
            if (selected.contains(t.from) || selected.contains(t.to)) {
                var from = selected.contains(t.from) ? actors.get(t.from).name() : "Other party";
                var to = selected.contains(t.to) ? actors.get(t.to).name() : "Other party";
                exchange.add(
                        new Row(
                                from
                                        + " → "
                                        + to
                                        + " · "
                                        + t.series.label
                                        + " ("
                                        + t.series.unit
                                        + ")",
                                visible(t.series.cells, allowed)));
            }
        blocks.put("exchanges", List.of(new Table("Direction and unit", years, exchange)));
        var fixed = new ArrayList<Row>();
        var annual = new ArrayList<Row>();
        for (var p : assumptions)
            if (!Collections.disjoint(p.readers, selected)) {
                var s = p.series;
                var target = s.cells.getFirst().period().isEmpty() ? fixed : annual;
                target.add(new Row(s.label + " (" + s.unit + ")", visible(s.cells, allowed)));
            }
        blocks.put(
                "assumptions",
                List.of(
                        new Table("Standing inputs", List.of("Value"), fixed),
                        new Table("Annual inputs", years, annual)));
        String viewTitle = full ? name : "Selected actor report";
        return new ReportView(
                viewTitle,
                currency,
                years.getFirst() + "–" + years.getLast(),
                "Fictional VPP model · supplied mock results"
                        + (full
                                ? ""
                                : " · formulas with private or unrecognised operands withheld"),
                shown,
                blocks,
                ValueGraph.of(viewTitle, diagram.restrict(selected)));
    }
}
