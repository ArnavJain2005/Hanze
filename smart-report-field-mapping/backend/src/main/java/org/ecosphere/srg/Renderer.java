package org.ecosphere.srg;

import freemarker.core.*;
import freemarker.template.*;
import java.io.*;
import java.math.*;
import java.nio.charset.StandardCharsets;
import java.text.*;
import java.util.*;
import java.util.function.Function;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
final class Renderer {
  private final Configuration cfg = new Configuration(Configuration.VERSION_2_3_34);
  private final int maxBytes;

  Renderer(@Value("${srg.max-html-bytes:1200000}") int maxBytes) {
    this.maxBytes = maxBytes;
    cfg.setObjectWrapper(new SimpleObjectWrapper(Configuration.VERSION_2_3_34));
    cfg.setAPIBuiltinEnabled(false);
    cfg.setNewBuiltinClassResolver(TemplateClassResolver.ALLOWS_NOTHING_RESOLVER);
    cfg.setClassForTemplateLoading(Renderer.class, "/blocks");
    cfg.setDefaultEncoding("UTF-8");
    cfg.setOutputFormat(HTMLOutputFormat.INSTANCE);
    cfg.setLocalizedLookup(false);
    cfg.setLogTemplateExceptions(false);
    cfg.setTemplateExceptionHandler(TemplateExceptionHandler.RETHROW_HANDLER);
  }

  String render(ReportView v, String template, String locale) {
    return render(v, template, locale, null, null);
  }

  String render(ReportView v, String template, String locale, String filename) {
    return render(v, template, locale, filename, null);
  }

  /** The layout, number format and active tables shared by rendering and the catalog. */
  private record Prepared(ReportTemplate plan, DecimalFormat format, Visuals.Data data) {}

  private Prepared prepare(ReportView v, String template, String locale) {
    var plan = ReportTemplate.parse(template, v.blocks().keySet());
    Problem.require(
        Set.of("en-GB", "de-DE").contains(locale), "Choose an available number format.");
    if (!plan.measures().isEmpty()) {
      var keys = new HashSet<String>();
      for (var table : v.blocks().getOrDefault("metrics", List.of()))
        for (var row : table.rows()) keys.add(row.measureKey());
      Problem.require(
          keys.containsAll(plan.measures()),
          "A template measure is unavailable for the selected participants. Review the"
              + " measure list or participant selection.");
    }
    var format =
        new DecimalFormat(
            "#,##0.##", DecimalFormatSymbols.getInstance(Locale.forLanguageTag(locale)));
    format.setRoundingMode(RoundingMode.HALF_UP);
    return new Prepared(plan, format, new Visuals.Data(v, active(v, plan), plan.blocks(), format));
  }

  /**
   * The tables the layout shows. A section placed table by table shows only those tables, in that
   * order, so its charts cannot plot a table the reader does not see.
   */
  private static Map<String, List<Table>> active(ReportView v, ReportTemplate plan) {
    var out = sections(v, plan);
    plan.tables()
        .forEach(
            (block, keys) -> {
              var byKey = new HashMap<String, Table>();
              for (var t : out.get(block)) byKey.put(t.key(block), t);
              out.put(block, keys.stream().map(byKey::get).filter(Objects::nonNull).toList());
            });
    return out;
  }

  /** Every table of each layout block, after the layout's measure filter. */
  private static Map<String, List<Table>> sections(ReportView v, ReportTemplate plan) {
    var out = new LinkedHashMap<String, List<Table>>();
    for (var block : plan.blocks()) {
      if (block.equals("actors")) continue;
      var kept = new ArrayList<Table>();
      for (var t : v.blocks().get(block)) {
        if (block.equals("metrics") && !plan.measures().isEmpty()) {
          var rows =
              t.rows().stream().filter(r -> plan.measures().contains(r.measureKey())).toList();
          if (rows.isEmpty()) continue;
          t = t.withRows(rows);
        }
        kept.add(t);
      }
      out.put(block, List.copyOf(kept));
    }
    return out;
  }

  /** One table of a section in the draft layout, for placing it on its own. */
  record TableOption(String section, String key, String title) {}

  /**
   * What a draft layout can still place: the allowed visualizations, the participants each
   * visualization source shows, and every table of the draft's sections.
   */
  record Catalog(
      List<Visuals.Candidate> visuals,
      Map<String, Set<String>> participants,
      List<TableOption> tables) {}

  /** Visualizations the server allows for this model, selection and draft layout. */
  List<Visuals.Candidate> catalog(ReportView v, String template, String locale) {
    return options(v, template, locale).visuals();
  }

  /** Tables the draft places but the selection no longer has are skipped here, not rejected. */
  Catalog options(ReportView v, String template, String locale) {
    var prepared = prepare(v, template, locale);
    var visuals = Visuals.catalog(prepared.data());
    var participants = new HashMap<String, Set<String>>();
    for (var c : visuals) participants.put(c.source(), charted(c.source(), prepared));
    var tables = new ArrayList<TableOption>();
    sections(v, prepared.plan())
        .forEach(
            (block, all) -> {
              for (var t : all) {
                boolean shared =
                    all.stream().filter(o -> o.title().equals(t.title())).count() > 1;
                var columns = t.columns();
                String span =
                    columns.size() < 2
                        ? String.join("", columns)
                        : columns.getFirst() + "–" + columns.getLast();
                tables.add(
                    new TableOption(
                        block, t.key(block), shared ? t.title() + " · " + span : t.title()));
              }
            });
    return new Catalog(visuals, participants, List.copyOf(tables));
  }

  /** The participants a chart may use: with one table each, only those whose table is shown. */
  private static Set<String> charted(String source, Prepared prepared) {
    var out = new LinkedHashSet<String>();
    if (prepared.plan().tables().containsKey(source))
      for (var t : prepared.data().active().get(source))
        if (!t.owner().isEmpty()) out.add(t.owner());
    if (out.isEmpty()) prepared.data().view().actors().forEach(a -> out.add(a.id()));
    return out;
  }

  /**
   * Renders a report. {@code subview} projects the model for a subset of the selected
   * participants; it backs the per-chart participant setting and may be null when unused.
   */
  String render(
      ReportView v,
      String template,
      String locale,
      String filename,
      Function<Set<String>, ReportView> subview) {
    var prepared = prepare(v, template, locale);
    var plan = prepared.plan();
    var format = prepared.format();
    var sources = new LinkedHashMap<Source, Map<String, Object>>();
    var blocks = new LinkedHashMap<String, Object>();
    var singles = new HashMap<String, Object>();
    plan.tables()
        .forEach(
            (block, keys) ->
                Problem.require(
                    prepared.data().active().get(block).size() == keys.size(),
                    "A table in this layout is not available for the chosen participants and"
                        + " figures."));
    int count = 0;
    for (var e : prepared.data().active().entrySet()) {
      var block = e.getKey();
      var parts = new ArrayList<Object>();
      for (var t : e.getValue()) {
        WorkBudget.check();
        count += t.rows().size() * t.columns().size() + 1;
        Problem.require(
            count <= ReportLimits.REPORT_CELLS, "Too many report cells. Choose a shorter template or fewer actors.");
        var rendered = table(t, sources, format, block.equals("trend"));
        if (plan.tables().containsKey(block)) singles.put(block + "-" + t.key(block), rendered);
        parts.addAll(rendered);
      }
      Problem.require(
          !block.equals("metrics") || plan.measures().isEmpty() || !parts.isEmpty(),
          "None of the chosen measures are available for these participants.");
      blocks.put(block, parts);
    }
    var placed = new HashMap<String, Object>();
    var automatic = new ArrayList<Object>();
    if (plan.version() == 1) {
      for (var vis : Visuals.automatic(prepared.data()))
        automatic.add(visualData(vis, sources, format));
    } else {
      for (var spec : plan.visuals())
        placed.put(
            spec.id(), visualData(visual(spec, prepared, subview), sources, format));
    }
    var data = new HashMap<String, Object>();
    data.put(
        "file",
        filename != null && filename.matches("[\\p{L}\\p{N} ._()/\\-]{1,140}")
            ? filename
            : "Uploaded JSON");
    data.put("modelName", v.name());
    data.put("currency", v.currency());
    data.put("period", v.period());
    data.put("note", v.note());
    data.put("literals", plan.literals());
    data.put("blocks", blocks);
    data.put("singles", singles);
    data.put("visuals", placed);
    data.put("autoVisuals", automatic);
    data.put(
        "actors",
        v.actors().stream()
            .map(a -> Map.of("name", a.name(), "role", a.role(), "logo", a.logo()))
            .toList());
    data.put("sources", List.copyOf(sources.values()));
    try {
      var out = new LimitedWriter(maxBytes);
      new Template("report.ftlh", plan.program(), cfg).process(data, out);
      var html = out.toString();
      Problem.require(
          html.getBytes(StandardCharsets.UTF_8).length <= maxBytes,
          "Report exceeds the HTML limit.");
      return html;
    } catch (IOException | TemplateException e) {
      throw new IllegalStateException("Report layout could not be rendered.");
    }
  }

  /** Validates one requested visualization against the filtered view and renders it. */
  private Visuals.Visual visual(
      ReportTemplate.VisualSpec spec,
      Prepared prepared,
      Function<Set<String>, ReportView> subview) {
    WorkBudget.check();
    String unavailable =
        "Visualization \"" + spec.id() + "\" is not available for the chosen sections, figures"
            + " and participants.";
    var p = Visuals.plan(spec.type(), prepared.data(), spec.measures());
    Problem.require(p != null, unavailable);
    if (spec.participants() != null) {
      Problem.require(
          p.participantChoice(),
          "Visualization \"" + spec.id() + "\" has no participant setting.");
      var inReport = charted(p.source(), prepared);
      var chosen = new LinkedHashSet<>(spec.participants());
      Problem.require(
          inReport.containsAll(chosen),
          "A chart participant must also be selected for the report.");
      Problem.require(
          chosen.size() >= p.minParticipants(),
          "Visualization \""
              + spec.id()
              + "\" needs at least "
              + p.minParticipants()
              + " participants.");
      if (chosen.size() < inReport.size()) {
        Problem.require(subview != null, "Chart participants cannot be chosen here.");
        var sub = subview.apply(Set.copyOf(chosen));
        var plan = prepared.plan();
        p =
            Visuals.plan(
                spec.type(),
                new Visuals.Data(sub, active(sub, plan), plan.blocks(), prepared.format()),
                spec.measures());
        Problem.require(p != null, unavailable);
      }
    }
    var edited = spec.type().equals("diagram") ? prepared.plan().diagram() : null;
    if (edited != null) {
      var people = new HashSet<String>();
      prepared.data().view().actors().forEach(a -> people.add(a.id()));
      edited.requireParticipants(people);
    }
    return edited == null
        ? Visuals.render(spec.id(), p, spec.title(), spec.caption(), spec.confirmed())
        : Visuals.edited(spec.id(), p, edited, spec.title(), spec.caption());
  }

  private Map<String, Object> visualData(
      Visuals.Visual vis, Map<Source, Map<String, Object>> sources, DecimalFormat format) {
    var refs = new TreeSet<Integer>();
    for (var c : vis.cells()) {
      var entry = source(c, sources);
      refs.add(Integer.parseInt(((String) entry.get("ref")).substring(1)));
    }
    return Map.of(
        "id", vis.id(),
        "type", vis.type(),
        "title", vis.title(),
        "caption", vis.caption(),
        "note", vis.note(),
        "images", vis.images().stream().map(i -> Map.of("src", i.src(), "alt", i.alt())).toList(),
        "refs", ranges(refs));
  }

  /** S1, S2, S3, S7 becomes "S1–S3, S7". */
  static String ranges(SortedSet<Integer> refs) {
    var parts = new ArrayList<String>();
    Integer start = null, prev = null;
    for (int n : refs) {
      if (start != null && n == prev + 1) {
        prev = n;
        continue;
      }
      if (start != null) parts.add(start.equals(prev) ? "S" + start : "S" + start + "–S" + prev);
      start = prev = n;
    }
    if (start != null) parts.add(start.equals(prev) ? "S" + start : "S" + start + "–S" + prev);
    return String.join(", ", parts);
  }

  private record Source(
      String id,
      String prop,
      String formulaId,
      String formula,
      boolean input,
      String unit,
      String pointer) {}

  private static Map<String, Object> source(Cell c, Map<Source, Map<String, Object>> sources) {
    var key =
        new Source(
            c.element(),
            c.property(),
            c.formulaId(),
            c.formula(),
            c.input(),
            c.unit(),
            shared(c.pointer()));
    return sources.computeIfAbsent(
        key,
        k ->
            Map.of(
                "ref",
                "S" + (sources.size() + 1),
                "element",
                k.id,
                "property",
                k.prop,
                "formulaId",
                k.formulaId,
                "formula",
                k.formula,
                "kind",
                k.input ? "Input" : k.pointer.isEmpty() ? "Result" : "Supplied value",
                "unit",
                k.unit,
                "pointer",
                k.pointer));
  }

  private List<Object> table(
      Table t, Map<Source, Map<String, Object>> sources, DecimalFormat format, boolean chart) {
    var parts = new ArrayList<Object>();
    double lo = 0, hi = 0;
    if (chart)
      for (var row : t.rows())
        for (var c : row.cells()) {
          if (c.value() == null) continue;
          lo = Math.min(lo, c.value().doubleValue());
          hi = Math.max(hi, c.value().doubleValue());
        }
    for (int start = 0; start < t.columns().size(); start += 5) {
      int end = Math.min(start + 5, t.columns().size());
      var rows = new ArrayList<Object>();
      for (var row : t.rows()) {
        var values = new ArrayList<Object>();
        for (var c : row.cells().subList(start, end)) {
          var entry = source(c, sources);
          values.add(
              Map.of(
                  "source",
                  entry,
                  "pointer",
                  c.pointer(),
                  "raw",
                  stored(c),
                  "ref",
                  entry.get("ref"),
                  "period",
                  c.period(),
                  "text",
                  text(c, format),
                  "input",
                  c.input(),
                  "element",
                  c.element(),
                  "property",
                  c.property()));
        }
        rows.add(
            Map.of(
                "label",
                row.label(),
                "cells",
                values,
                "chart",
                chart && start == 0 ? Chart.line(row, lo, hi) : ""));
      }
      parts.add(
          Map.of(
              "title",
              t.title(),
              "columns",
              t.columns().subList(start, end),
              "rows",
              rows,
              "chart",
              chart && start == 0));
    }
    return parts;
  }

  /** One source line covers a whole list, such as all payments; the card keeps the exact row. */
  private static String shared(String pointer) {
    return pointer.contains("/reporting/")
        ? pointer.replaceAll("/(events|balances|periods|alternatives)/[0-9]+", "/$1/*")
        : pointer;
  }

  /** The figure as the file holds it. The JSON reader turns 30720.0 into 3.072E+4. */
  private static String stored(Cell c) {
    return c.value() != null && c.raw().matches("-?[0-9.]+E[+-]?[0-9]+")
        ? new BigDecimal(c.raw()).toPlainString()
        : c.raw();
  }

  static String text(Cell c, DecimalFormat format) {
    if (c.value() == null) return c.raw();
    var number = c.fractionalPercent() ? c.value().movePointRight(2) : c.value();
    if (c.decimals() == Cell.AUTO) return format.format(number);
    var fixed = (DecimalFormat) format.clone();
    fixed.setMinimumFractionDigits(c.decimals());
    fixed.setMaximumFractionDigits(c.decimals());
    return fixed.format(number);
  }

  static String escape(String s) {
    return s.replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;");
  }

  private static final class LimitedWriter extends Writer {
    private final StringBuilder b = new StringBuilder();
    private final int max;

    LimitedWriter(int max) {
      this.max = max;
    }

    public void write(char[] data, int off, int len) {
      Problem.require(b.length() + len <= max, "Report exceeds the HTML limit.");
      b.append(data, off, len);
    }

    public void flush() {}

    public void close() {}

    public String toString() {
      return b.toString();
    }
  }
}
