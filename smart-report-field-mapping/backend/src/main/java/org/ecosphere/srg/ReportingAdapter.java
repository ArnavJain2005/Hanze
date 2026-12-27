package org.ecosphere.srg;

import static org.ecosphere.srg.Inputs.*;
import static org.ecosphere.srg.Problem.require;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.*;
import java.util.*;
import java.util.function.Function;

/**
 * Reads the "reporting" object (contract version 1.x) of the Ecosphere result files.
 *
 * <p>Three kinds exist: a single result for one contract period, an evaluation over several
 * periods, and a ledger with dated payments only. Every figure is copied from the file. Nothing is
 * discounted, added up or annualised here, and a missing result keeps its reason.
 */
final class ReportingAdapter implements ModelAdapter {
  /** Another result from the same catalogue. The reported file itself has no root. */
  record Sibling(String entry, JsonNode root) {}

  private record Person(Actor actor, JsonNode node, String pointer) {}

  /** One complete set of results at one interest rate. */
  private record View(JsonNode node, String pointer, BigDecimal rate, boolean own) {
    JsonNode indicators() {
      return node.path("indicators");
    }
  }

  private record Peer(String label, String file, JsonNode reporting) {
    String pointer(String path) {
      return file.isEmpty() ? path : file + "#" + path;
    }
  }

  private static final BigDecimal COMMON_RATE = new BigDecimal("0.05");
  private static final DateTimeFormatter DAY =
      DateTimeFormatter.ofPattern("d MMM uuuu", Locale.UK);
  private static final List<String[]> STATEMENT =
      List.of(
          new String[] {"revenue", "Revenue"},
          new String[] {"operatingExpenses", "Operating expenses"},
          new String[] {"operatingCashFlow", "Operating cash flow"},
          new String[] {"capitalCashFlow", "Equipment bought and sold"},
          new String[] {"netCashFlow", "Net cash flow"});

  private final JsonNode root, report;
  private final List<Sibling> siblings;
  private final Function<String, JsonNode> sources;
  private final List<ValueGraph.Version> drawings;
  private final String name, currency, period, focus, rate;
  private final boolean dated;
  private final Map<String, Person> people = new LinkedHashMap<>();
  private final List<Peer> peers = new ArrayList<>();
  private final List<String> notes = new ArrayList<>();

  ReportingAdapter(JsonNode root) {
    this(root, List.of());
  }

  ReportingAdapter(JsonNode root, List<Sibling> siblings) {
    this(root, siblings, source -> null);
  }

  /**
   * @param sources opens the result file a contract period names, or returns null without it
   */
  ReportingAdapter(JsonNode root, List<Sibling> siblings, Function<String, JsonNode> sources) {
    this(root, siblings, sources, "", "");
  }

  private ReportingAdapter(
      JsonNode root,
      List<Sibling> siblings,
      Function<String, JsonNode> sources,
      String focus,
      String rate) {
    this.root = root;
    this.siblings = List.copyOf(siblings);
    this.sources = sources;
    this.focus = focus;
    this.rate = rate;
    report = root.path("reporting");
    dated = isDated(report);
    currency = check(report);
    name = label(report);
    var actors = array(report, "actors", 32);
    require(!actors.isEmpty(), "This result has no participants.");
    for (int i = 0; i < actors.size(); i++) {
      var a = actors.get(i);
      String id = token(a, "actorId");
      var actor = new Actor(id, str(a, "name"), role(a), "");
      require(
          people.put(id, new Person(actor, a, "/reporting/actors/" + i)) == null,
          "Participant IDs must be unique.");
      if (dated) views(people.get(id));
    }
    period = dated ? span() : duration(report);
    findPeers();
    drawings = drawings();
    if (!focus.isEmpty()) {
      require(dated, "This file has no dated cash history to choose a participant for.");
      require(people.containsKey(focus), "The chosen participant is not in this file.");
    }
    if (!rate.isEmpty()) {
      require(dated, "This file has no interest rate views to choose from.");
      view(people.get(focus.isEmpty() ? suggested(people.keySet()) : focus));
    }
  }

  // ---------------------------------------------------------------------------
  // Reading
  // ---------------------------------------------------------------------------

  private static boolean isDated(JsonNode report) {
    return report.path("actors").path(0).path("base").isObject();
  }

  private static String check(JsonNode report) {
    require(
        str(report, "reportVersion").matches("1\\.[0-9]{1,3}"),
        "This app reads reporting version 1 files.");
    String currency = token(report, "currency");
    require(currency.matches("[A-Z]{3}"), "Use a three-letter currency code.");
    return currency;
  }

  private static String label(JsonNode report) {
    if (report.hasNonNull("evaluation")) return str(report, "evaluation");
    return str(report, "modelName") + " / " + str(report, "variant");
  }

  private static String role(JsonNode a) {
    return "segment".equals(str(a, "role")) ? "Market segment" : "Actor";
  }

  private static LocalDate date(JsonNode n, String key) {
    try {
      return LocalDate.parse(str(n, key));
    } catch (DateTimeParseException e) {
      throw Problem.input("Expected a date such as 2027-01-31 in " + key + ".");
    }
  }

  private static BigDecimal num(JsonNode n, String key) {
    return number(n.path(key), false);
  }

  private static BigDecimal optional(JsonNode n, String key) {
    return n.hasNonNull(key) ? num(n, key) : null;
  }

  private static String key(BigDecimal rate) {
    return rate.signum() == 0 ? "0" : rate.stripTrailingZeros().toPlainString();
  }

  private static String percent(BigDecimal rate) {
    return key(rate.movePointRight(2)) + "%";
  }

  private static String duration(JsonNode report) {
    var d = report.path("duration");
    var amount = d.path("amount");
    require(amount.isIntegralNumber() && amount.intValue() > 0, "The result needs a duration.");
    String unit = str(d, "unit");
    return amount.intValue() + " " + unit + (amount.intValue() == 1 ? "" : "s");
  }

  private String span() {
    LocalDate from = null, to = null;
    for (var p : people.values()) {
      var start = date(p.node, "valuationDate");
      var days = array(p.node.path("base"), "balances", 400);
      var end = days.isEmpty() ? start : date(days.getLast(), "date");
      from = from == null || start.isBefore(from) ? start : from;
      to = to == null || end.isAfter(to) ? end : to;
    }
    return DAY.format(from) + " – " + DAY.format(to);
  }

  /** The own-rate view first, then every other complete view in the file. */
  private static List<View> views(Person p) {
    var out = new ArrayList<View>();
    var base = p.node.path("base");
    out.add(new View(base, p.pointer + "/base", num(base, "rate"), true));
    var others = array(p.node, "alternatives", 40);
    for (int i = 0; i < others.size(); i++) {
      var v = others.get(i);
      out.add(new View(v, p.pointer + "/alternatives/" + i, num(v, "rate"), false));
    }
    require(
        out.getFirst().rate.compareTo(num(p.node, "appliedAnnualRate")) == 0,
        "The own interest rate and the applied rate in this file disagree.");
    require(
        out.stream().map(v -> key(v.rate)).distinct().count() == out.size(),
        "This file gives one interest rate twice for the same participant.");
    return out;
  }

  private static Optional<View> at(Person p, String rateKey) {
    return views(p).stream()
        .filter(v -> rateKey.isEmpty() ? v.own : key(v.rate).equals(rateKey))
        .findFirst();
  }

  private View view(Person p) {
    return at(p, rate)
        .orElseThrow(
            () -> Problem.input("The file has no complete results at that interest rate."));
  }

  /** The participant that invests is the one a cash flow report is usually about. */
  private String suggested(Collection<String> ids) {
    var shown = people.values().stream().filter(p -> ids.contains(p.actor.id())).toList();
    return shown.stream()
        .filter(p -> num(p.node.path("base").path("indicators"), "totalInvestment").signum() > 0)
        .findFirst()
        .or(() -> shown.stream().filter(p -> p.actor.role().equals("Actor")).findFirst())
        .orElse(shown.getFirst())
        .actor
        .id();
  }

  private void findPeers() {
    for (var s : siblings) {
      if (s.root() == null) {
        peers.add(new Peer(name, "", report));
        continue;
      }
      var other = s.root().path("reporting");
      try {
        boolean same =
            isDated(other) == dated
                && check(other).equals(currency)
                && (dated
                    ? sameHorizon(other)
                    : str(other, "modelName").equals(str(report, "modelName"))
                        && duration(other).equals(duration(report)));
        if (same)
          peers.add(new Peer(label(other), s.entry(), other));
      } catch (Problem ignored) {
        notes.add("One other result in this ZIP could not be read, so it is not compared.");
      }
    }
    if (dated && !periods().isEmpty() && peers.size() < 2)
      notes.add("To compare evaluations, upload the whole ZIP.");
    if (dated && periods().isEmpty())
      notes.add("This file has dated payments but no contract periods.");
    if (!dated)
      notes.add("This file covers one contract period, so it has no dated cash flows.");
  }

  private boolean sameHorizon(JsonNode other) {
    var a = report.path("actors").path(0);
    var b = other.path("actors").path(0);
    return date(a, "valuationDate").equals(date(b, "valuationDate"))
        && horizon(report).equals(horizon(other));
  }

  private static LocalDate horizon(JsonNode report) {
    return array(report, "periods", 60).stream()
        .map(p -> date(p.path("period"), "endDateExclusive"))
        .max(Comparator.naturalOrder())
        .orElse(LocalDate.MIN);
  }

  private List<JsonNode> periods() {
    return report.has("periods") ? array(report, "periods", 60) : List.of();
  }

  // ---------------------------------------------------------------------------
  // Adapter
  // ---------------------------------------------------------------------------

  public String profile() {
    return "reporting";
  }

  public String name() {
    return name;
  }

  public List<Actor> actors() {
    return people.values().stream().map(Person::actor).toList();
  }

  @Override
  public List<String> notes() {
    return List.copyOf(notes);
  }

  @Override
  public List<CashView> cashViews() {
    if (!dated) return List.of();
    String first = suggested(people.keySet());
    var out = new ArrayList<CashView>();
    for (var p : people.values()) {
      var rates = new ArrayList<RateChoice>();
      for (var v : views(p))
        rates.add(
            v.own
                ? new RateChoice("", percent(v.rate) + " (own rate)")
                : new RateChoice(key(v.rate), percent(v.rate)));
      var choice = new CashView(p.actor.id(), rates);
      if (p.actor.id().equals(first)) out.addFirst(choice);
      else out.add(choice);
    }
    return out;
  }

  @Override
  public ModelAdapter choose(String focus, String rate) {
    String f = focus == null ? "" : focus.strip(), r = rate == null ? "" : rate.strip();
    if (f.isEmpty() && r.isEmpty()) return this;
    require(r.isEmpty() || r.matches("[0-9]{1,3}(\\.[0-9]{1,12})?"), "Choose a listed rate.");
    return new ReportingAdapter(
        root, siblings, sources, f, r.isEmpty() ? "" : key(new BigDecimal(r)));
  }

  public ReportView project(Set<String> selected) {
    boolean full = selected.size() == people.size();
    var shown = people.values().stream().filter(p -> selected.contains(p.actor.id())).toList();
    var blocks = new LinkedHashMap<String, List<Table>>();
    var charts = new ArrayList<CashChart>();
    String note;
    if (dated) {
      require(
          focus.isEmpty() || selected.contains(focus),
          "The participant chosen for the cash flow must also be included in the report.");
      var p = people.get(focus.isEmpty() ? suggested(selected) : focus);
      var v = view(p);
      note =
          "Cash flow of "
              + p.actor.name()
              + " at "
              + rateText(v)
              + ", valued at "
              + DAY.format(date(p.node, "valuationDate"))
              + ". All values as given in your file.";
      statement(p, blocks, charts);
      timeline(full, blocks, charts);
      payments(p, v, blocks, charts);
      indicators(p, v, blocks);
      rates(p, v, blocks, charts);
      returns(shown, blocks);
      compareEvaluations(p, blocks, charts);
    } else {
      note = "Results for " + period + ". All values as given in your file.";
      single(shown, full, blocks, charts);
      compareVariants(shown, blocks, charts);
    }
    return new ReportView(
        full ? name : "Selected participant report",
        currency,
        period,
        note,
        shown.stream().map(Person::actor).toList(),
        blocks,
        graph(selected, shown),
        charts);
  }

  /**
   * The value model behind the results. A single result carries it. An evaluation only names the
   * result file of each contract period, so its models come from those files when the ZIP has them.
   */
  private ValueGraph graph(Set<String> selected, List<Person> shown) {
    if (!drawings.isEmpty())
      return ValueGraph.of(
          name,
          drawings.stream()
              .map(
                  v ->
                      new ValueGraph.Version(v.key(), v.label(), v.diagram().restrict(selected)))
              .filter(v -> !v.diagram().participants().isEmpty())
              .toList());
    return ValueGraph.fromActors("Participants", shown.stream().map(Person::actor).toList());
  }

  private List<ValueGraph.Version> drawings() {
    if (!dated) {
      var own = drawing(root.path("model"));
      if (own == null || !holders(own).equals(people.keySet())) return List.of();
      return List.of(new ValueGraph.Version("model", "", own));
    }
    record Found(String variant, List<String> when, E3Diagram diagram) {}
    var found = new ArrayList<Found>();
    for (var p : periods()) {
      String source = p.path("source").asText("");
      var file = source.isBlank() ? null : sources.apply(source);
      var d = file == null ? null : drawing(file.path("model"));
      if (d == null || !people.keySet().containsAll(holders(d))) continue;
      var known = found.stream().filter(f -> f.diagram().sameModel(d)).findFirst();
      if (known.isEmpty())
        found.add(new Found(str(p, "variant"), new ArrayList<>(List.of(periodName(p))), d));
      else known.get().when().add(periodName(p));
    }
    // The model that applies last comes first: it is the one shown when nothing is chosen.
    var out = new ArrayList<ValueGraph.Version>();
    for (int i = found.size(); i-- > 0; ) {
      var f = found.get(i);
      out.add(
          new ValueGraph.Version(
              "model-" + (i + 1), f.variant() + " (" + String.join(", ", f.when()) + ")", f.diagram()));
    }
    return out;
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

  // ---------------------------------------------------------------------------
  // Cells
  // ---------------------------------------------------------------------------

  private Cell cell(
      String id, String property, String when, JsonNode owner, String pointer, String unit) {
    boolean share = unit.equals("%");
    int decimals = unit.equals("factor") ? 6 : unit.equals("ratio") ? 4 : 2;
    if (unit.equals("members") || unit.equals("days")) decimals = Cell.AUTO;
    var value = num(owner, property);
    return new Cell(
        id, property, when, "", "", false, unit, value, pointer + "/" + property, share,
        owner.get(property).asText(), decimals);
  }

  private Cell money(String id, String property, String when, JsonNode owner, String pointer) {
    return cell(id, property, when, owner, pointer, currency);
  }

  /**
   * The only table of its section. Its key leaves out the participant and rate, so a saved design
   * keeps working when the reader picks another one.
   */
  private static Table table(String title, List<String> columns, List<Row> rows) {
    return new Table(title, columns, rows, "", "main");
  }

  private static Cell missing(String id, String property, String text, String pointer) {
    return Cell.text(id, property, "", text, pointer);
  }

  /** The figure, or the reason the file gives for leaving it out. */
  private Cell orReason(
      String id, String property, String unit, JsonNode owner, String pointer, String status) {
    return owner.hasNonNull(property)
        ? cell(id, property, "", owner, pointer, unit)
        : missing(id, property, "N/A: " + reason(owner, status), pointer + "/" + status);
  }

  private static String reason(JsonNode owner, String statusKey) {
    String status = owner.path(statusKey).asText("");
    return switch (status) {
      case "ONE_SIGN" -> "all cash flows have one sign";
      case "NO_INVESTMENT" -> "no investment to recover";
      case "NOT_RECOVERED" -> "not recovered within these dates";
      default ->
          status.matches("[A-Z][A-Z_]{1,39}")
              ? status.toLowerCase(Locale.ROOT).replace('_', ' ')
              : "not supplied";
    };
  }

  private Cell payback(String id, String property, View v) {
    var p = v.indicators().path(property);
    String pointer = v.pointer + "/indicators/" + property;
    if (!recovered(p)) return missing(id, property, "N/A: " + reason(p, "status"), pointer);
    return Cell.text(id, property, "", DAY.format(date(p, "date")), pointer + "/date");
  }

  private static boolean recovered(JsonNode payback) {
    return "AVAILABLE".equals(payback.path("status").asText()) && payback.hasNonNull("date");
  }

  private static LocalDate paybackDate(View v, String property) {
    var p = v.indicators().path(property);
    return recovered(p) ? date(p, "date") : null;
  }

  private static String rateText(View v) {
    return percent(v.rate) + " a year (" + (v.own ? "own rate" : "comparison rate") + ")";
  }

  // ---------------------------------------------------------------------------
  // Sections for dated results
  // ---------------------------------------------------------------------------

  private static String periodName(JsonNode p) {
    return str(p.path("period"), "name");
  }

  /** Index of the participant in one period, or -1 when it takes no part in that period. */
  private static int indexOf(JsonNode report, String id) {
    var actors = array(report, "actors", 32);
    for (int i = 0; i < actors.size(); i++)
      if (id.equals(actors.get(i).path("actorId").textValue())) return i;
    return -1;
  }

  private void statement(Person p, Map<String, List<Table>> blocks, List<CashChart> charts) {
    if (periods().isEmpty()) return;
    String id = p.actor.id();
    var columns = new ArrayList<String>();
    var cells = new LinkedHashMap<String, List<Cell>>();
    var absent = new ArrayList<String>();
    STATEMENT.forEach(m -> cells.put(m[0], new ArrayList<>()));
    for (int i = 0; i < periods().size(); i++) {
      var each = periods().get(i);
      int at = indexOf(each, id);
      if (at < 0) {
        absent.add(periodName(each));
        continue;
      }
      columns.add(periodName(each));
      String pointer = "/reporting/periods/" + i + "/actors/" + at;
      for (var m : STATEMENT)
        cells
            .get(m[0])
            .add(money(id, m[0], periodName(each), each.path("actors").path(at), pointer));
    }
    if (columns.isEmpty()) return;
    int shown = columns.size();
    if (p.node.path("totals").isObject()) {
      columns.add("Total");
      for (var m : STATEMENT)
        cells.get(m[0]).add(money(id, m[0], "Total", p.node.path("totals"), p.pointer + "/totals"));
    }
    var rows = new ArrayList<Row>();
    for (var m : STATEMENT) rows.add(new Row(m[1] + " (" + currency + ")", cells.get(m[0])));
    blocks.put("statement", List.of(table(p.actor.name(), columns, rows)));
    var plotted = new ArrayList<Cell>();
    var series = new ArrayList<CashChart.Groups.Series>();
    for (var m : List.of(STATEMENT.get(0), STATEMENT.get(1), STATEMENT.get(4))) {
      plotted.addAll(cells.get(m[0]).subList(0, shown));
      series.add(
          new CashChart.Groups.Series(
              m[1], cells.get(m[0]).subList(0, shown).stream().map(Cell::value).toList()));
    }
    charts.add(
        new CashChart.Groups(
            "statement",
            "Revenue, expenses and net cash per period",
            p.actor.name()
                + ". Expenses are shown as positive amounts. Net cash includes equipment bought and"
                + " sold. Periods can differ in length."
                + (absent.isEmpty()
                    ? ""
                    : " Takes no part in: " + String.join(", ", absent) + "."),
            currency,
            columns.subList(0, shown),
            series,
            plotted));
  }

  private void timeline(boolean full, Map<String, List<Table>> blocks, List<CashChart> charts) {
    if (periods().isEmpty()) return;
    var tables = new ArrayList<Table>();
    var lanes = new ArrayList<CashChart.Timeline.Lane>();
    var plotted = new ArrayList<Cell>();
    var parts = new HashSet<String>();
    for (var peer : peers.isEmpty() ? List.of(new Peer(name, "", report)) : peers) {
      var list = array(peer.reporting, "periods", 60);
      var rows = new ArrayList<Row>();
      var spans = new ArrayList<CashChart.Timeline.Span>();
      for (int i = 0; i < list.size(); i++) {
        var e = list.get(i);
        var when = e.path("period");
        String pointer = peer.pointer("/reporting/periods/" + i);
        String variant = str(e, "variant"), owner = "Contract periods";
        LocalDate start = date(when, "startDate"), end = date(when, "endDateExclusive");
        require(start.isBefore(end), "A contract period must end after it starts.");
        rows.add(
            new Row(
                periodName(e),
                List.of(
                    Cell.text(owner, "variant", periodName(e), variant, pointer + "/variant"),
                    Cell.text(
                        owner, "startDate", periodName(e), DAY.format(start),
                        pointer + "/period/startDate"),
                    Cell.text(
                        owner, "endDateExclusive", periodName(e), DAY.format(end),
                        pointer + "/period/endDateExclusive"))));
        spans.add(new CashChart.Timeline.Span(str(e, "variantId"), variant, start, end));
      }
      if (rows.isEmpty()) continue;
      // Market names can describe a participant that was left out, so only full reports list them.
      String title = peer.label + (full ? " · " + markets(peer.reporting) : "");
      String part = peer.label;
      while (!parts.add(part)) part += " (again)";
      tables.add(
          new Table(title, List.of("Model variant", "Starts", "Ends before"), rows, "", part));
      rows.forEach(r -> plotted.addAll(r.cells()));
      lanes.add(new CashChart.Timeline.Lane(peer.label, spans));
    }
    blocks.put("timeline", tables);
    charts.add(
        new CashChart.Timeline(
            "timeline",
            "Which model variant applies when",
            "Each block is as long as its contract period.",
            lanes,
            plotted));
  }

  private static String markets(JsonNode report) {
    var names = new ArrayList<String>();
    for (var m : array(report, "markets", 40)) {
      require(m.isTextual() && m.textValue().length() <= 120, "Market names must be short text.");
      names.add(m.textValue());
    }
    return names.isEmpty()
        ? "no market changes"
        : "market changes in order: " + String.join(", ", names);
  }

  private static String event(JsonNode e) {
    String period = e.path("period").asInt(0) > 0 ? " of period " + e.path("period").asInt() : "";
    String kind = str(e, "kind");
    return switch (kind) {
      case "operating" -> "Operating result" + period;
      case "initialInvestment" -> "First investment";
      case "subsequentInvestment" -> "Later investment";
      case "residualValue" -> "Equipment sold";
      default -> kind;
    };
  }

  private void payments(
      Person p, View v, Map<String, List<Table>> blocks, List<CashChart> charts) {
    String id = p.actor.id();
    var events = array(v.node, "events", 400);
    var rows = new ArrayList<Row>();
    for (int i = 0; i < events.size(); i++) {
      var e = events.get(i);
      String pointer = v.pointer + "/events/" + i, when = DAY.format(date(e, "date"));
      rows.add(
          new Row(
              when + " · " + event(e),
              List.of(
                  money(id, "amount", when, e, pointer),
                  cell(id, "discountFactor", when, e, pointer, "factor"),
                  money(id, "presentValue", when, e, pointer),
                  money(id, "cumulativeNominal", when, e, pointer),
                  money(id, "cumulativePV", when, e, pointer))));
    }
    if (!rows.isEmpty())
      blocks.put(
          "payments",
          List.of(
              table(
                  p.actor.name() + " · " + currency + " · " + rateText(v),
                  List.of(
                      "Paid or received",
                      "Discount factor",
                      "Value today",
                      "Running total",
                      "Running total, discounted"),
                  rows)));

    var balances = array(v.node, "balances", 400);
    var closing = new ArrayList<Row>();
    var points = new ArrayList<CashChart.Balance.Point>();
    LocalDate last = null;
    for (int i = 0; i < balances.size(); i++) {
      var b = balances.get(i);
      var day = date(b, "date");
      require(last == null || day.isAfter(last), "Balance dates must be unique and in order.");
      last = day;
      String pointer = v.pointer + "/balances/" + i, when = DAY.format(day);
      closing.add(
          new Row(
              when,
              List.of(
                  money(id, "cumulativeNominal", when, b, pointer),
                  money(id, "cumulativePV", when, b, pointer),
                  money(id, "gap", when, b, pointer))));
      points.add(
          new CashChart.Balance.Point(
              day, num(b, "cumulativeNominal"), num(b, "cumulativePV"), num(b, "gap")));
    }
    if (closing.isEmpty()) return;
    blocks.put(
        "balances",
        List.of(
            table(
                p.actor.name() + " · " + currency + " · " + rateText(v),
                List.of("Nominal", "Discounted", "Gap"),
                closing)));
    var back = v.indicators().path("payback");
    var later = v.indicators().path("discountedPayback");
    charts.add(
        new CashChart.Balance(
            "balances",
            "Running cash balance",
            p.actor.name()
                + " at "
                + rateText(v)
                + ". The balance changes only on payment dates. Paid back: nominal "
                + paybackText(back)
                + ", discounted "
                + paybackText(later)
                + ".",
            currency,
            percent(v.rate),
            points,
            paybackDate(v, "payback"),
            paybackDate(v, "discountedPayback"),
            closing.stream().flatMap(r -> r.cells().stream()).toList()));
  }

  private static String paybackText(JsonNode p) {
    return recovered(p)
        ? "on " + DAY.format(date(p, "date"))
        : "not available (" + reason(p, "status") + ")";
  }

  private void indicators(Person p, View v, Map<String, List<Table>> blocks) {
    String id = p.actor.id(), at = v.pointer + "/indicators";
    var i = v.indicators();
    var rows =
        List.of(
            new Row("Interest rate used (%)", List.of(cell(id, "rate", "", v.node, v.pointer, "%"))),
            row("Total investment", money(id, "totalInvestment", "", i, at)),
            row("Net cash flow", money(id, "netCashFlow", "", i, at)),
            row("Net present value (NPV)", money(id, "npv", "", i, at)),
            row("Most money needed at one time", money(id, "maximumFunding", "", i, at)),
            new Row(
                "Yearly return at break-even, IRR (%)",
                List.of(orReason(id, "irr", "%", i, at, "irrStatus"))),
            new Row(
                "Return on investment over the whole period (%)",
                List.of(orReason(id, "roi", "%", i, at, "capitalRatioStatus"))),
            new Row(
                "Profitability index (ratio)",
                List.of(orReason(id, "profitabilityIndex", "ratio", i, at, "capitalRatioStatus"))),
            new Row("Paid back on", List.of(payback(id, "payback", v))),
            new Row("Paid back on, discounted", List.of(payback(id, "discountedPayback", v))));
    blocks.put(
        "indicators",
        List.of(table(p.actor.name() + " · " + rateText(v), List.of("Value"), rows)));
  }

  private Row row(String label, Cell cell) {
    return new Row(label + " (" + currency + ")", List.of(cell));
  }

  private void rates(Person p, View v, Map<String, List<Table>> blocks, List<CashChart> charts) {
    String id = p.actor.id();
    var rows = new ArrayList<Row>();
    views(p).stream()
        .sorted(Comparator.comparing(View::rate))
        .forEach(
            each -> {
              String at = each.pointer + "/indicators";
              rows.add(
                  new Row(
                      percent(each.rate) + (each.own ? " (own rate)" : ""),
                      List.of(
                          money(id, "npv", percent(each.rate), each.indicators(), at),
                          payback(id, "discountedPayback", each))));
            });
    blocks.put(
        "rates",
        List.of(
            table(
                p.actor.name(),
                List.of("Net present value (" + currency + ")", "Paid back on, discounted"),
                rows)));
    var points = new ArrayList<CashChart.Profile.Point>();
    for (var n : array(v.node, "npvProfile", 1000)) {
      var point = new CashChart.Profile.Point(num(n, "rate"), num(n, "npv"));
      require(
          points.isEmpty() || points.getLast().rate().compareTo(point.rate()) < 0,
          "The rates of the present value curve must be unique and in order.");
      points.add(point);
    }
    if (points.size() < 2) return;
    boolean unique = "UNIQUE".equals(v.indicators().path("irrStatus").asText());
    var irr = unique ? optional(v.indicators(), "irr") : null;
    // The curve has more points than the table, so it gets a source line of its own.
    var curve =
        Cell.text(id, "npvProfile", "", points.size() + " points", v.pointer + "/npvProfile");
    var chosen = money(id, "npv", percent(v.rate), v.indicators(), v.pointer + "/indicators");
    charts.add(
        new CashChart.Profile(
            "rates",
            "Net present value at each interest rate",
            p.actor.name()
                + ". "
                + (irr == null
                    ? "Break-even rate (IRR) not available: "
                        + reason(v.indicators(), "irrStatus")
                        + "."
                    : "The line crosses zero at the break-even rate (IRR).")
                + " The curve is drawn from "
                + points.size()
                + " points in the file, at "
                + v.pointer
                + "/npvProfile.",
            currency,
            points,
            new CashChart.Profile.Point(v.rate, num(v.indicators(), "npv")),
            irr,
            List.of(chosen, curve),
            curve));
  }

  /** Each participant at its own rate. The rate setting does not change this section. */
  private void returns(List<Person> shown, Map<String, List<Table>> blocks) {
    var rows = new ArrayList<Row>();
    for (var p : shown) {
      var own = views(p).getFirst();
      String id = p.actor.id(), at = own.pointer + "/indicators";
      rows.add(
          new Row(
              p.actor.name(),
              List.of(
                  cell(id, "rate", "", own.node, own.pointer, "%"),
                  money(id, "npv", "", own.indicators(), at),
                  money(id, "netCashFlow", "", own.indicators(), at),
                  money(id, "totalInvestment", "", own.indicators(), at),
                  money(id, "maximumFunding", "", own.indicators(), at))));
    }
    blocks.put(
        "returns",
        List.of(
            table(
                "Each participant at its own interest rate · " + currency,
                List.of(
                    "Own rate (%)",
                    "Net present value",
                    "Net cash flow",
                    "Total investment",
                    "Most money needed"),
                rows)));
  }

  private void compareEvaluations(
      Person p, Map<String, List<Table>> blocks, List<CashChart> charts) {
    if (peers.size() < 2 || periods().isEmpty()) return;
    String id = p.actor.id(), common = rate.isEmpty() ? key(COMMON_RATE) : rate;
    String commonText = percent(new BigDecimal(common));
    var rows = new ArrayList<Row>();
    var categories = new ArrayList<String>();
    var plotted = new ArrayList<Cell>();
    List<BigDecimal> own = new ArrayList<>(), shared = new ArrayList<>();
    for (var peer : peers) {
      int index = indexOf(peer.reporting, id);
      if (index < 0) {
        var cells = new ArrayList<Cell>();
        for (int i = 0; i < 5; i++)
          cells.add(missing(id, "npv", "Absent", peer.pointer("/reporting/actors")));
        rows.add(new Row(peer.label, cells));
        continue;
      }
      var node = peer.reporting.path("actors").path(index);
      var there = new Person(p.actor, node, peer.pointer("/reporting/actors/" + index));
      var base = views(there).getFirst();
      var same = at(there, common);
      String at = base.pointer + "/indicators";
      rows.add(
          new Row(
              peer.label,
              List.of(
                  cell(id, "rate", "", base.node, base.pointer, "%"),
                  money(id, "npv", percent(base.rate), base.indicators(), at),
                  same.isPresent()
                      ? money(
                          id, "npv", commonText, same.get().indicators(),
                          same.get().pointer + "/indicators")
                      : missing(id, "npv", "N/A: rate not supplied", there.pointer),
                  money(id, "netCashFlow", "", base.indicators(), at),
                  orReason(id, "irr", "%", base.indicators(), at, "irrStatus"))));
      plotted.addAll(rows.getLast().cells().subList(1, 3));
      categories.add(peer.label + ", own rate " + percent(base.rate));
      own.add(num(base.indicators(), "npv"));
      shared.add(same.map(s -> num(s.indicators(), "npv")).orElse(null));
    }
    blocks.put(
        "comparison",
        List.of(
            table(
                p.actor.name() + " · " + currency,
                List.of(
                    "Own rate (%)",
                    "Net present value, own rate",
                    "Net present value at " + commonText,
                    "Net cash flow",
                    "IRR (%)"),
                rows)));
    if (categories.size() < 2) return;
    charts.add(
        new CashChart.Groups(
            "comparison",
            "Net present value of each evaluation",
            p.actor.name()
                + ", once at its own interest rate and once at a common "
                + commonText
                + ". The evaluations also differ in prices and customer numbers.",
            currency,
            categories,
            List.of(
                new CashChart.Groups.Series("At its own rate", own),
                new CashChart.Groups.Series("At " + commonText, shared)),
            plotted));
  }

  // ---------------------------------------------------------------------------
  // Sections for a single contract period
  // ---------------------------------------------------------------------------

  private void single(
      List<Person> shown, boolean full, Map<String, List<Table>> blocks, List<CashChart> charts) {
    var rows = new ArrayList<Row>();
    var groups = new ArrayList<Row>();
    var bars = new ArrayList<CashChart.Bars.Bar>();
    for (var p : shown) {
      String id = p.actor.id();
      var cells = new ArrayList<Cell>();
      for (String property : List.of("revenue", "operatingExpenses", "investment", "netValue"))
        cells.add(money(id, property, period, p.node, p.pointer));
      rows.add(new Row(p.actor.name(), cells));
      bars.add(new CashChart.Bars.Bar(p.actor.name(), num(p.node, "netValue")));
      if (p.node.hasNonNull("size") && p.node.hasNonNull("netPerMember"))
        groups.add(
            new Row(
                p.actor.name(),
                List.of(
                    cell(id, "size", period, p.node, p.pointer, "members"),
                    money(id, "netPerMember", period, p.node, p.pointer))));
    }
    var tables = new ArrayList<Table>();
    tables.add(
        new Table(
            currency + " · " + period + (full ? " · " + markets(report) : ""),
            List.of("Revenue", "Operating expenses", "Investment", "Net value"),
            rows,
            "",
            "participants"));
    if (!groups.isEmpty())
      tables.add(
          new Table(
              "Customer groups, per member",
              List.of("Members", "Net value per member (" + currency + ")"),
              groups,
              "",
              "groups"));
    blocks.put("statement", tables);
    charts.add(
        new CashChart.Bars(
            "statement",
            "Net value by participant",
            "Totals for " + period + ". Left of zero means the participant pays more than it earns.",
            currency,
            bars,
            rows.stream().map(r -> r.cells().getLast()).toList()));
  }

  private void compareVariants(
      List<Person> shown, Map<String, List<Table>> blocks, List<CashChart> charts) {
    if (peers.size() < 2) return;
    // Follow one participant across the variants: the first business actor in the report.
    var p =
        shown.stream()
            .filter(s -> s.actor.role().equals("Actor"))
            .findFirst()
            .orElse(shown.getFirst());
    String id = p.actor.id();
    var rows = new ArrayList<Row>();
    var bars = new ArrayList<CashChart.Bars.Bar>();
    for (var peer : peers) {
      int index = indexOf(peer.reporting, id);
      String variant = str(peer.reporting, "variant");
      String pointer = peer.pointer("/reporting/actors" + (index < 0 ? "" : "/" + index));
      var cells = new ArrayList<Cell>();
      for (String property : List.of("revenue", "operatingExpenses", "netValue"))
        cells.add(
            index < 0
                ? missing(id, property, "Absent", pointer)
                : money(id, property, variant, peer.reporting.path("actors").path(index), pointer));
      rows.add(new Row(variant, cells));
      if (index >= 0) bars.add(new CashChart.Bars.Bar(variant, cells.getLast().value()));
    }
    blocks.put(
        "comparison",
        List.of(
            table(
                p.actor.name() + " · " + currency + " · " + period,
                List.of("Revenue", "Operating expenses", "Net value"),
                rows)));
    if (bars.size() < 2) return;
    var plotted =
        rows.stream().map(r -> r.cells().getLast()).filter(c -> c.value() != null).toList();
    charts.add(
        new CashChart.Bars(
            "comparison",
            "Net value of each variant",
            p.actor.name() + ". The variants also differ in market assumptions.",
            currency,
            bars,
            plotted));
  }
}
