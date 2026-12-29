package org.ecosphere.srg;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.Semaphore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api")
final class ReportApi {
  record Participant(String id, String name, String role) {}

  record Inspection(
      String name,
      String profile,
      List<String> sections,
      List<MeasureOption> measures,
      List<Participant> actors,
      List<String> notes,
      JsonNode mapping,
      List<CashView> cashViews) {}

  /** {@code alias} is the name that a design saved by an earlier version may use. */
  record MeasureOption(String key, String label, String alias) {}

  /** One visualization the server allows for the current model, selection and draft layout. */
  record VisualOption(
      String type,
      String kind,
      String source,
      String title,
      String caption,
      String description,
      boolean recommended,
      List<MeasureOption> measures,
      List<String> defaultMeasures,
      int minMeasures,
      int maxMeasures,
      List<Participant> participants,
      int minParticipants,
      String note,
      boolean inferred) {}

  /** {@code tables} lists every table of the draft's sections, so each can be placed alone. */
  record VisualCatalog(
      int layoutVersion,
      int maxVisuals,
      List<VisualOption> visuals,
      int maxTables,
      List<Renderer.TableOption> tables) {}

  private final Inputs inputs;
  private final Renderer renderer;
  private final PdfService pdf;
  private final ReportStore store;
  /** Reports made at the same time. Each one may start a PDF process with its own memory. */
  private static final int REPORTS_AT_ONCE = 2;

  /** Room for a JSON list of the most participants with long IDs. */
  private static final int ACTOR_LIST_CHARACTERS = 16_000;

  private final Semaphore capacity = new Semaphore(REPORTS_AT_ONCE);
  private final int modelLimit, templateLimit, workSeconds;

  ReportApi(
      Inputs inputs,
      Renderer renderer,
      PdfService pdf,
      ReportStore store,
      @Value("${srg.max-model-bytes}") int ml,
      @Value("${srg.max-template-bytes}") int tl,
      @Value("${srg.work-timeout-seconds:30}") int workSeconds) {
    this.inputs = inputs;
    this.renderer = renderer;
    this.pdf = pdf;
    this.store = store;
    modelLimit = ml;
    templateLimit = tl;
    this.workSeconds = workSeconds;
  }

  private byte[] bytes(MultipartFile file, int limit) throws IOException {
    if (file.getSize() > limit)
      throw new Problem(413, "UPLOAD_LIMIT", "Upload exceeds the " + limit + " byte limit.");
    return file.getBytes();
  }

  /** The limits a design must keep to, so that the user interface can check them first. */
  @GetMapping("/limits")
  ReportLimits.View limits() {
    return ReportLimits.view(modelLimit, templateLimit);
  }

  @PostMapping(path = "/fields", consumes = "multipart/form-data")
  List<RecordDiscovery.Group> fields(@RequestParam MultipartFile model) throws IOException {
    return new RecordDiscovery(inputs.json(bytes(model, modelLimit))).describe();
  }

  @PostMapping(path = "/catalogue", consumes = "multipart/form-data")
  List<ResultArchive.Listing> catalogue(@RequestParam MultipartFile model) throws IOException {
    return ResultArchive.read(bytes(model, modelLimit), inputs).listing();
  }

  @PostMapping(path = "/inspect", consumes = "multipart/form-data")
  Inspection inspect(
      @RequestParam MultipartFile model,
      @RequestParam(required = false) String mapping,
      @RequestParam(required = false) String entry)
      throws IOException {
    var loaded = inputs.loaded(bytes(model, modelLimit), mapping, entry);
    var m = loaded.adapter();
    var view = m.project(m.selection(null));
    var options = new LinkedHashMap<String, MeasureOption>();
    for (var table : view.blocks().getOrDefault("metrics", List.of()))
      for (var row : table.rows()) {
        var key = row.measureKey();
        options.putIfAbsent(key, new MeasureOption(key, row.label(), ""));
      }
    var plan = loaded.plan();
    return new Inspection(
        m.name(),
        m.profile(),
        view.blocks().keySet().stream().sorted().toList(),
        List.copyOf(options.values()),
        m.actors().stream().map(a -> new Participant(a.id(), a.name(), a.role())).toList(),
        notes(plan, m),
        plan == null ? null : plan.mapping(inputs.mapper),
        m.cashViews());
  }

  private static List<String> notes(AutoPlan plan, ModelAdapter m) {
    var out = new ArrayList<String>(plan == null ? List.of() : plan.notes());
    out.addAll(m.notes());
    return List.copyOf(out);
  }

  /**
   * Lists the visualizations the engine supports for this model, participant selection and draft
   * layout. Only the layout's sections and figure filter matter; visual settings in it are
   * ignored here and validated when the report is generated.
   */
  @PostMapping(path = "/visuals", consumes = "multipart/form-data")
  VisualCatalog visuals(
      @RequestParam MultipartFile model,
      @RequestParam MultipartFile template,
      @RequestParam(required = false) String actors,
      @RequestParam(required = false) String mapping,
      @RequestParam(required = false) String entry,
      @RequestParam(required = false) String focus,
      @RequestParam(required = false) String rate,
      @RequestParam(defaultValue = "en-GB") String locale)
      throws IOException {
    var m = inputs.loaded(bytes(model, modelLimit), mapping, entry).adapter().choose(focus, rate);
    var selected = m.selection(actorIds(actors));
    var view = m.project(selected);
    var people =
        view.actors().stream().map(a -> new Participant(a.id(), a.name(), a.role())).toList();
    var catalog = renderer.options(view, Inputs.utf8(bytes(template, templateLimit)), locale);
    var options =
        catalog.visuals().stream()
            .map(
                c ->
                    new VisualOption(
                        c.type(),
                        c.kind(),
                        c.source(),
                        c.title(),
                        c.caption(),
                        c.description(),
                        c.recommended(),
                        c.measureOptions().stream()
                            .map(o -> new MeasureOption(o.key(), o.label(), o.alias()))
                            .toList(),
                        c.defaultMeasures(),
                        c.minMeasures(),
                        c.maxMeasures(),
                        c.participantChoice()
                            ? people.stream()
                                .filter(
                                    a -> catalog.participants().get(c.source()).contains(a.id()))
                                .toList()
                            : List.of(),
                        c.minParticipants(),
                        c.note(),
                        c.inferred()))
            .toList();
    return new VisualCatalog(
        2, ReportTemplate.MAX_VISUALS, options, ReportTemplate.MAX_TABLES, catalog.tables());
  }

  /** What the e3value mode draws on screen: the shapes, and the diagram with every position. */
  record DiagramView(
      E3Diagram diagram,
      List<E3Scene.Item> items,
      E3Scene.Bounds bounds,
      Map<String, E3Scene.Bounds> parts,
      String note) {
    static DiagramView of(E3Diagram d, String note) {
      var scene = E3Scene.of(d);
      return new DiagramView(scene.placed(), scene.items(), scene.bounds(), scene.parts(), note);
    }
  }

  /** The value model of the file for this selection, ready to edit. */
  @PostMapping(path = "/e3value", consumes = "multipart/form-data")
  DiagramView diagram(
      @RequestParam MultipartFile model,
      @RequestParam(required = false) String actors,
      @RequestParam(required = false) String mapping,
      @RequestParam(required = false) String entry,
      @RequestParam(required = false) String version)
      throws IOException {
    var m = inputs.loaded(bytes(model, modelLimit), mapping, entry).adapter();
    var versions = m.project(m.selection(actorIds(actors))).graph().versions();
    boolean first = version == null || version.isBlank();
    var chosen = versions.stream().filter(v -> first || v.key().equals(version)).findFirst();
    Problem.require(chosen.isPresent(), "That version of the value model is not in this file.");
    return DiagramView.of(chosen.get().diagram(), chosen.get().note());
  }

  /** Checks an edited diagram and draws it again. Nothing is stored. */
  @PostMapping(path = "/e3value/scene", consumes = "application/json")
  DiagramView scene(HttpServletRequest request) throws IOException {
    // Read no more than the limit, whatever length the request claims to have.
    int limit = 2 * E3Diagram.MAX_JSON;
    byte[] body = request.getInputStream().readNBytes(limit + 1);
    if (body.length > limit)
      throw new Problem(413, "UPLOAD_LIMIT", "This e3value diagram is too large.");
    return DiagramView.of(E3Diagram.parse(inputs.json(body)), "");
  }

  @PostMapping(path = "/reports", consumes = "multipart/form-data")
  ReportStore.Ready generate(
      @RequestParam MultipartFile model,
      @RequestParam MultipartFile template,
      @RequestParam(required = false) String actors,
      @RequestParam(required = false) String mapping,
      @RequestParam(required = false) String entry,
      @RequestParam(required = false) String focus,
      @RequestParam(required = false) String rate,
      @RequestParam(defaultValue = "en-GB") String locale)
      throws Exception {
    if (!capacity.tryAcquire())
      throw new Problem(429, "BUSY", "Two reports are already generating. Try again shortly.");
    try {
      var html =
          WorkBudget.run(
              workSeconds,
              () -> page(model, template, actors, mapping, entry, focus, rate, locale));
      var data = pdf.convert(html);
      return store.save(html.getBytes(StandardCharsets.UTF_8), data);
    } finally {
      capacity.release();
    }
  }

  /** The checked HTML page of a report, before it becomes a PDF. */
  private String page(
      MultipartFile model,
      MultipartFile template,
      String actors,
      String mapping,
      String entry,
      String focus,
      String rate,
      String locale)
      throws IOException {
    var m = inputs.loaded(bytes(model, modelLimit), mapping, entry).adapter().choose(focus, rate);
    String name = Objects.requireNonNullElse(model.getOriginalFilename(), "");
    // Results of one ZIP can share a file name, so their folder is part of the source.
    String source =
        entry == null || entry.isBlank()
            ? name.replace('\\', '/').replaceFirst("^.*/", "")
            : entry;
    var selected = m.selection(actorIds(actors));
    var html =
        renderer.render(
            m.project(selected),
            Inputs.utf8(bytes(template, templateLimit)),
            locale,
            selected.size() == m.actors().size() ? source : "Uploaded JSON",
            m::project);
    m.checkDisclosure(selected, html);
    return html;
  }

  private List<String> actorIds(String raw) {
    if (raw == null) return null;
    Problem.require(raw.length() <= ACTOR_LIST_CHARACTERS, "Actor selection is too long.");
    var n = inputs.json(raw.getBytes(StandardCharsets.UTF_8));
    Problem.require(n.isArray() && n.size() <= ReportLimits.PARTICIPANTS, "Pass actor IDs as a JSON array.");
    var ids = new ArrayList<String>();
    for (JsonNode v : n) {
      Problem.require(v.isTextual(), "Each actor ID must be text.");
      ids.add(v.textValue());
    }
    return ids;
  }

  @GetMapping("/reports/{id}/html")
  ResponseEntity<byte[]> html(@PathVariable UUID id) {
    return ResponseEntity.ok()
        .header(
            "Content-Security-Policy",
            "sandbox; default-src 'none'; style-src 'unsafe-inline'; img-src data:;"
                + " frame-ancestors 'self'; base-uri 'none'; form-action 'none'")
        .header("X-Content-Type-Options", "nosniff")
        .contentType(MediaType.parseMediaType("text/html;charset=UTF-8"))
        .body(store.get(id).html());
  }

  @GetMapping("/reports/{id}/pdf")
  ResponseEntity<byte[]> pdf(@PathVariable UUID id) {
    return ResponseEntity.ok()
        .contentType(MediaType.APPLICATION_PDF)
        .header("Content-Disposition", "attachment; filename=\"smart-report.pdf\"")
        .body(store.get(id).pdf());
  }
}
