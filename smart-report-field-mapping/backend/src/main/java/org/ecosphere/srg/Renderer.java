package org.ecosphere.srg;

import freemarker.core.*;
import freemarker.template.*;
import java.io.*;
import java.math.*;
import java.nio.charset.StandardCharsets;
import java.text.*;
import java.util.*;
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
    return render(v, template, locale, null);
  }

  String render(ReportView v, String template, String locale, String filename) {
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
    var sources = new LinkedHashMap<Source, Map<String, Object>>();
    var blocks = new LinkedHashMap<String, Object>();
    var activeBlocks = new LinkedHashMap<String, List<Table>>();
    int count = 0;
    for (var block : plan.blocks()) {
      if (block.equals("actors")) continue;
      var parts = new ArrayList<Object>();
      var keptTables = new ArrayList<Table>();
      for (var t : v.blocks().get(block)) {
        if (block.equals("metrics") && !plan.measures().isEmpty()) {
          var rows =
              t.rows().stream().filter(r -> plan.measures().contains(r.measureKey())).toList();
          if (rows.isEmpty()) continue;
          t = new Table(t.title(), t.columns(), rows);
        }
        count += t.rows().size() * t.columns().size() + 1;
        Problem.require(
            count <= 3000, "Too many report cells. Choose a shorter template or fewer actors.");
        keptTables.add(t);
        parts.addAll(table(t, sources, format, block.equals("trend")));
      }
      Problem.require(
          !block.equals("metrics") || plan.measures().isEmpty() || !parts.isEmpty(),
          "None of the chosen measures are available for these participants.");
      blocks.put(block, parts);
      activeBlocks.put(block, List.copyOf(keptTables));
    }
    var visuals =
        Visuals.build(v, activeBlocks, plan.blocks(), format).stream()
            .map(
                vis ->
                    Map.of(
                        "title", vis.title(),
                        "caption", vis.caption(),
                        "image", vis.image(),
                        "alt", vis.alt()))
            .toList();
    var data = new HashMap<String, Object>();
    String file =
        filename == null ? "Uploaded JSON" : filename.replace('\\', '/').replaceFirst("^.*/", "");
    data.put("file", file.matches("[\\p{L}\\p{N} ._()\\-]{1,140}") ? file : "Uploaded JSON");
    data.put("modelName", v.name());
    data.put("currency", v.currency());
    data.put("period", v.period());
    data.put("note", v.note());
    data.put("literals", plan.literals());
    data.put("blocks", blocks);
    data.put("visuals", visuals);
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

  private record Source(
      String id,
      String prop,
      String formulaId,
      String formula,
      boolean input,
      String unit,
      String pointer) {}

  private List<Object> table(
      Table t, Map<Source, Map<String, Object>> sources, DecimalFormat format, boolean chart) {
    var parts = new ArrayList<Object>();
    double lo = 0, hi = 0;
    if (chart)
      for (var row : t.rows())
        for (var c : row.cells()) {
          lo = Math.min(lo, c.value().doubleValue());
          hi = Math.max(hi, c.value().doubleValue());
        }
    for (int start = 0; start < t.columns().size(); start += 5) {
      int end = Math.min(start + 5, t.columns().size());
      var rows = new ArrayList<Object>();
      for (var row : t.rows()) {
        var values = new ArrayList<Object>();
        for (var c : row.cells().subList(start, end)) {
          var key =
              new Source(
                  c.element(),
                  c.property(),
                  c.formulaId(),
                  c.formula(),
                  c.input(),
                  c.unit(),
                  shared(c.pointer()));
          var entry =
              sources.computeIfAbsent(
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
          values.add(
              Map.of(
                  "source",
                  entry,
                  "pointer",
                  c.pointer(),
                  "raw",
                  c.raw(),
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
