package org.ecosphere.srg;

import static org.ecosphere.srg.Inputs.*;
import static org.ecosphere.srg.Problem.require;
import static org.ecosphere.srg.ReportingInput.*;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.function.Function;

/**
 * Reads the "reporting" object (contract version 1.x) of the Ecosphere result files.
 *
 * <p>Three kinds exist: a single result for one contract period, an evaluation over several
 * periods, and a ledger with dated payments only. Every figure is copied from the file. Nothing is
 * discounted, added up or annualised here, and a missing result keeps its reason.
 *
 * <p>This class checks a file and decides which sections it supports. {@link ReportingInput} reads
 * the facts, {@link CashFlowSections}, {@link SingleResultSections} and {@link ResultComparison}
 * build the sections, {@link EvaluationMatcher} picks comparable files and {@link ContractModels}
 * finds the drawings.
 */
final class ReportingAdapter implements ModelAdapter {
  /** The yearly rate at which evaluations are compared when the reader chooses none. */
  static final BigDecimal COMPARISON_RATE = new BigDecimal("0.05");

  /** What a ZIP adds to one file: its neighbours and the files its periods name. */
  record Context(
      List<EvaluationMatcher.Sibling> siblings,
      Function<String, JsonNode> sources,
      BigDecimal comparisonRate) {
    Context {
      siblings = List.copyOf(siblings);
    }

    static Context alone(BigDecimal comparisonRate) {
      return new Context(List.of(), source -> null, comparisonRate);
    }
  }

  private final JsonNode root, report;
  private final Context context;
  private final List<ValueGraph.Version> drawings;
  private final ReportingCells cells;
  private final String name, currency, period, focus, rate;
  private final boolean dated;
  private final Map<String, Person> people = new LinkedHashMap<>();
  private final EvaluationMatcher.Matches matches;

  ReportingAdapter(JsonNode root) {
    this(root, Context.alone(COMPARISON_RATE));
  }

  ReportingAdapter(JsonNode root, Context context) {
    this(root, context, "", "");
  }

  private ReportingAdapter(JsonNode root, Context context, String focus, String rate) {
    this.root = root;
    this.context = context;
    this.focus = focus;
    this.rate = rate;
    report = root.path("reporting");
    dated = isDated(report);
    currency = check(report);
    cells = new ReportingCells(currency);
    name = label(report);
    var actors = array(report, "actors", ReportLimits.PARTICIPANTS);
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
    matches = EvaluationMatcher.find(report, context.siblings());
    drawings = ContractModels.read(root, people.keySet(), context.sources());
    if (!focus.isEmpty()) {
      require(dated, "This file has no dated cash history to choose a participant for.");
      require(people.containsKey(focus), "The chosen participant is not in this file.");
    }
    if (!rate.isEmpty()) {
      require(dated, "This file has no interest rate views to choose from.");
      view(people.get(focus.isEmpty() ? suggested(people.keySet()) : focus));
    }
  }

  private String span() {
    LocalDate from = null, to = null;
    for (var p : people.values()) {
      var start = date(p.node(), "valuationDate");
      var days = array(p.node().path("base"), "balances", 400);
      var end = days.isEmpty() ? start : date(days.getLast(), "date");
      from = from == null || start.isBefore(from) ? start : from;
      to = to == null || end.isAfter(to) ? end : to;
    }
    return DAY.format(from) + " – " + DAY.format(to);
  }

  private View view(Person p) {
    return at(p, rate)
        .orElseThrow(
            () -> Problem.input("The file has no complete results at that interest rate."));
  }

  /** The participant that invests is the one a cash flow report is usually about. */
  private String suggested(Collection<String> ids) {
    var shown = people.values().stream().filter(p -> ids.contains(p.actor().id())).toList();
    return shown.stream()
        .filter(p -> num(p.node().path("base").path("indicators"), "totalInvestment").signum() > 0)
        .findFirst()
        .or(() -> shown.stream().filter(p -> p.actor().role().equals("Actor")).findFirst())
        .orElse(shown.getFirst())
        .actor()
        .id();
  }

  private boolean hasPeriods() {
    return !periods(report).isEmpty();
  }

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
    var notes = new ArrayList<>(matches.notes());
    if (dated && hasPeriods() && context.siblings().isEmpty())
      notes.add("To compare evaluations, upload the whole ZIP.");
    if (dated && !hasPeriods())
      notes.add("This file has dated payments but no contract periods.");
    if (!dated)
      notes.add("This file covers one contract period, so it has no dated cash flows.");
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
            v.own()
                ? new RateChoice("", percent(v.rate()) + " (own rate)")
                : new RateChoice(key(v.rate()), percent(v.rate())));
      var choice = new CashView(p.actor().id(), rates);
      if (p.actor().id().equals(first)) out.addFirst(choice);
      else out.add(choice);
    }
    return out;
  }

  @Override
  public ModelAdapter choose(String focus, String rate) {
    String f = focus == null ? "" : focus.strip(), r = rate == null ? "" : rate.strip();
    if (f.isEmpty() && r.isEmpty()) return this;
    return new ReportingAdapter(root, context, f, r.isEmpty() ? "" : rateKey(r));
  }

  public ReportView project(Set<String> selected) {
    boolean full = selected.size() == people.size();
    var shown = people.values().stream().filter(p -> selected.contains(p.actor().id())).toList();
    var blocks = new LinkedHashMap<String, List<Table>>();
    var charts = new ArrayList<CashChart>();
    var comparison = new ResultComparison(cells, matches.peers(), blocks, charts);
    String note;
    if (dated) {
      require(
          focus.isEmpty() || selected.contains(focus),
          "The participant chosen for the cash flow must also be included in the report.");
      var p = people.get(focus.isEmpty() ? suggested(selected) : focus);
      var v = view(p);
      note =
          "Cash flow of "
              + p.actor().name()
              + " at "
              + ReportingCells.rateText(v)
              + ", valued at "
              + DAY.format(date(p.node(), "valuationDate"))
              + ". All values as given in your file.";
      var lanes =
          matches.peers().isEmpty()
              ? List.of(new EvaluationMatcher.Peer(name, "", report))
              : matches.peers();
      var sections = new CashFlowSections(report, cells, lanes, blocks, charts);
      sections.statement(p);
      sections.timeline(full);
      sections.payments(p, v);
      sections.indicators(p, v);
      sections.rates(p, v);
      sections.returns(shown);
      if (hasPeriods())
        comparison.evaluations(p, rate.isEmpty() ? key(context.comparisonRate()) : rate, full);
    } else {
      note = "Results for " + period + ". All values as given in your file.";
      SingleResultSections.add(report, cells, shown, full, blocks, charts);
      comparison.variants(shown, period, full);
    }
    // A reader of the report must know that the comparison is incomplete, too.
    if (matches.unreadable() > 0 && blocks.containsKey("comparison"))
      note += " " + matches.notes().getFirst();
    var actors = shown.stream().map(Person::actor).toList();
    return new ReportView(
        full ? name : "Selected participant report",
        currency,
        period,
        note,
        actors,
        blocks,
        ContractModels.graph(name, drawings, actors),
        charts);
  }
}
