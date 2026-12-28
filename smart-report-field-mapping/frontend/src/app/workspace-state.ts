import type {
  Inspection,
  TableOption,
  ViewChoice,
  VisualCatalog,
  VisualOption,
} from "../api.js";
import { dropParticipants, E3Doc } from "../e3doc.js";
import type { HistoryState } from "../history.js";
import {
  ChartChoice,
  Layout,
  MAX_TEXTS,
  TEXT,
  TextBlock,
  VISUAL,
  chartProblem,
  insertBlocks,
  introValid,
  isSection,
  isTable,
  isText,
  isVisual,
  joinSection,
  layoutProblem,
  layoutText,
  moveBlocks,
  moveItem,
  placeChart,
  plainText,
  reconcile,
  reconcileTables,
  sectionOf,
  splitSection,
  tableItem,
  textBlockValid,
  titleValid,
  visualType,
} from "../layout.js";
import { LIMITS } from "../limits.js";
import { WorkspaceHistory } from "../services/workspace-history.service.js";
import {
  ALL_SECTIONS,
  CHART_KINDS,
  SECTION_NAMES,
  TEXT_KINDS,
  goalsFor,
  mainSection,
  sectionsForGoal,
} from "../shared/report-words.js";

/** Everything undo and redo bring back. */
export interface DesignSnapshot {
  title: string;
  intro: string;
  order: string[];
  charts: ChartChoice[];
  texts: TextBlock[];
  diagram?: E3Doc;
  tables: TableOption[];
  removedTables: string[];
  chosenMetrics: string[];
  selected: string[];
  focus: string;
  rate: string;
  locale: string;
  goal: string;
}
/** A whole design with its undo steps, to put back when a larger action fails. */
export interface DesignBackup {
  snapshot: DesignSnapshot;
  history: HistoryState<DesignSnapshot>;
  editing: boolean;
  revision: number;
  edits: number;
  savedEdits: number;
}
/** Which check of the charts a change needs. */
export type CatalogCheck = "none" | "check" | "recommend";
export interface DesignHost {
  /** The report would now look different. */
  changed(check: CatalogCheck): void;
  /** Parts were removed; the screen offers a quick way back. */
  removed(label: string): void;
}

const DEFAULT_TITLE = "Participant report";
const DEFAULT_LOCALE = "en-GB";

/**
 * The report being designed: its parts, the choices behind them, and undo and redo. It has no
 * screen and sends no requests, so every rule here can be tested on its own. It never calculates
 * a figure.
 */
export class ReportDesign {
  info?: Inspection;
  editing = false;
  title = DEFAULT_TITLE;
  intro = "";
  order: string[] = [];
  charts: ChartChoice[] = [];
  texts: TextBlock[] = [];
  /** The e3value diagram as changed in e3value mode; undefined means the one in the file. */
  diagram?: E3Doc;
  /** The tables of each section, as the server last listed them. */
  tables: TableOption[] = [];
  /** Single tables the author took out, so a new check does not put them back. */
  removedTables: string[] = [];
  chosenMetrics = new Set<string>();
  selected = new Set<string>();
  /** The participant and rate that the cash flow sections follow. */
  focus = "";
  rate = "";
  locale = DEFAULT_LOCALE;
  goal = "summary";

  /** The charts that fit the draft, and those that a report with every section could hold. */
  catalog: VisualOption[] = [];
  potential: VisualOption[] = [];
  maxVisuals = LIMITS.visuals;
  maxTables = LIMITS.singleTables;
  catalogNote = "";
  canvasNote = "";

  /** Goes up with every change that a report would show. */
  revision = 0;
  /** Goes up with every change that a saved design would hold. */
  private edits = 0;
  private savedEdits = 0;
  private textSeq = 0;
  private readonly history = new WorkspaceHistory<DesignSnapshot>();
  private checkedText?: { edits: number; catalog: VisualOption[]; problem: string };

  constructor(private readonly host: DesignHost) {}

  // ---- Opening and replacing ---------------------------------------------------
  /** Starts again for a file that has just been read. */
  open(info: Inspection): void {
    this.info = info;
    this.editing = false;
    this.title = DEFAULT_TITLE;
    this.intro = "";
    this.order = [];
    this.charts = [];
    this.texts = [];
    this.diagram = undefined;
    this.removedTables = [];
    this.selected = new Set(info.actors.map((a) => a.id));
    this.focus = info.cashViews?.[0]?.actorId ?? "";
    this.rate = "";
    this.chosenMetrics = new Set(info.measures.map((m) => m.key));
    this.goal = "summary";
    this.forgetCatalog();
    this.catalogNote = "";
    this.canvasNote = "";
    this.history.clear();
    this.revision++;
    this.markSaved();
  }
  private forgetCatalog(): void {
    this.catalog = [];
    this.potential = [];
    this.tables = [];
  }
  /** Shows a saved design. `unsaved` is true when its text was changed after it was opened. */
  openLayout(layout: Layout, unsaved = false): void {
    this.title = layout.title;
    this.intro = layout.intro;
    this.tables = [];
    this.removedTables = [];
    this.chosenMetrics = new Set(
      layout.metrics.length ? layout.metrics : (this.info?.measures.map((m) => m.key) ?? []),
    );
    this.charts = layout.charts.map((c) => ({ ...c }));
    this.texts = (layout.texts ?? []).map((t) => ({ ...t, id: String(++this.textSeq) }));
    let next = 0;
    this.order = layout.order.map((k) => (isText(k) ? TEXT + this.texts[next++].id : k));
    this.diagram = undefined;
    this.history.clear();
    this.goal = "custom";
    this.editing = true;
    this.canvasNote = "";
    this.markSaved();
    if (unsaved) this.edits++;
    this.revision++;
    this.host.changed("check");
  }
  /** Leaves the design for a saved one that is used as it is. The choices of who and what stay. */
  close(): void {
    this.editing = false;
    this.order = [];
    this.charts = [];
    this.texts = [];
    this.removedTables = [];
    this.diagram = undefined;
    this.title = DEFAULT_TITLE;
    this.intro = "";
    this.history.clear();
    this.markSaved();
    this.touch("none", false);
  }
  /** Opens the editor, with the main section of the file when the design is still empty. */
  start(): void {
    this.editing = true;
    const fresh = !this.order.length;
    if (fresh) this.order = [mainSection(this.info?.sections ?? []) ?? "actors"];
    this.touch(fresh ? "recommend" : "check", false);
  }
  /** Participants and figures that the author left out and the full report brings back. */
  get leftOut(): string[] {
    const { actors = [], measures = [] } = this.info ?? {};
    return [
      ...actors.filter((a) => !this.selected.has(a.id)).map((a) => a.name),
      ...measures.filter((m) => !this.chosenMetrics.has(m.key)).map((m) => m.label),
    ];
  }
  /** Every section, figure and participant of the file. The server's charts come next. */
  fillWithEverything(): void {
    if (this.order.length) this.remember();
    const sections = this.info?.sections ?? [];
    this.order = ALL_SECTIONS.filter((k) => k === "actors" || sections.includes(k));
    this.chosenMetrics = new Set(this.info?.measures.map((m) => m.key) ?? []);
    this.selected = new Set(this.info?.actors.map((a) => a.id) ?? []);
    this.keepFocusSelected();
    this.charts = [];
    this.texts = [];
    this.removedTables = [];
    this.diagram = undefined;
    this.goal = "custom";
    this.editing = true;
    this.edits++;
    this.revision++;
  }
  backup(): DesignBackup {
    return {
      snapshot: this.snapshot(),
      history: this.history.capture(),
      editing: this.editing,
      revision: this.revision,
      edits: this.edits,
      savedEdits: this.savedEdits,
    };
  }
  restore(b: DesignBackup): void {
    this.apply(b.snapshot);
    this.history.restore(b.history);
    this.editing = b.editing;
    this.edits = b.edits;
    this.savedEdits = b.savedEdits;
    this.checkedText = undefined;
    // No report was made from the design that failed, so an earlier one is still up to date.
    this.revision = b.revision;
    this.host.changed("check");
  }

  // ---- Saved or not --------------------------------------------------------------
  get unsaved(): boolean {
    return this.editing && this.edits !== this.savedEdits;
  }
  markSaved(): void {
    this.savedEdits = this.edits;
  }
  /** Something outside the design changed what a report would show. */
  touch(check: CatalogCheck, inDesign = true): void {
    this.revision++;
    if (inDesign) this.edits++;
    this.host.changed(check);
  }

  // ---- Undo and redo -------------------------------------------------------------
  private snapshot(): DesignSnapshot {
    return structuredClone({
      title: this.title,
      intro: this.intro,
      order: this.order,
      charts: this.charts,
      texts: this.texts,
      diagram: this.diagram,
      tables: this.tables,
      removedTables: this.removedTables,
      chosenMetrics: [...this.chosenMetrics],
      selected: [...this.selected],
      focus: this.focus,
      rate: this.rate,
      locale: this.locale,
      goal: this.goal,
    });
  }
  private apply(snap: DesignSnapshot): void {
    const s = structuredClone(snap);
    Object.assign(this, s, {
      diagram: s.diagram,
      chosenMetrics: new Set(s.chosenMetrics),
      selected: new Set(s.selected),
    });
  }
  private remember(group = ""): void {
    if (this.editing) this.history.remember(() => this.snapshot(), group);
  }
  get canUndo() {
    return this.history.canUndo;
  }
  get canRedo() {
    return this.history.canRedo;
  }
  undo(): void {
    if (this.canUndo) this.travel(this.history.undo(this.snapshot()), "Last change undone.");
  }
  redo(): void {
    if (this.canRedo) this.travel(this.history.redo(this.snapshot()), "Change redone.");
  }
  private travel(snap: DesignSnapshot | undefined, note: string): void {
    if (!snap) return;
    this.apply(snap);
    this.canvasNote = note;
    this.touch("check");
  }

  // ---- Participants, figures and number style --------------------------------------
  actorName(id: string) {
    return this.info?.actors.find((a) => a.id === id)?.name ?? id;
  }
  /** Only participants in the report can lead the cash flow sections. */
  get cashViews() {
    return (this.info?.cashViews ?? []).filter((v) => this.selected.has(v.actorId));
  }
  get cashRates() {
    return this.cashViews.find((v) => v.actorId === this.focus)?.rates ?? [];
  }
  get rateLabel() {
    return this.cashRates.find((r) => r.key === this.rate)?.label ?? "Own rate";
  }
  get localeLabel() {
    return this.locale === "de-DE" ? "1.234,56" : "1,234.56";
  }
  get selectedIds() {
    return [...this.selected];
  }
  setFocus(id: string): void {
    this.remember();
    this.focus = id;
    this.rate = ""; // rates differ per participant, so start at the own rate
    this.touch("check", false);
  }
  setRate(key: string): void {
    this.remember();
    this.rate = key;
    this.touch("check", false);
  }
  setLocale(value: string): void {
    this.remember();
    this.locale = value;
    this.touch("none", false);
  }
  private keepFocusSelected(): void {
    if (this.cashViews.some((v) => v.actorId === this.focus)) return;
    this.focus = this.cashViews[0]?.actorId ?? "";
    this.rate = "";
  }
  toggleParticipant(id: string): void {
    this.remember();
    const leaves = this.selected.has(id);
    if (leaves) this.selected.delete(id);
    else this.selected.add(id);
    const drawn = leaves && !!this.diagram?.nodes.some((n) => n.id === id);
    if (drawn) {
      this.diagram = this.withSelected(this.diagram!);
      this.canvasNote = this.actorName(id) + " also left your e3value diagram.";
    }
    this.keepFocusSelected();
    this.touch("check", drawn);
  }
  selectAll(): void {
    this.remember();
    this.selected = new Set(this.info?.actors.map((a) => a.id) ?? []);
    this.keepFocusSelected();
    this.touch("check", false);
  }
  chooseMetric(key: string): void {
    this.remember();
    if (!this.chosenMetrics.delete(key)) this.chosenMetrics.add(key);
    this.touch("check");
  }

  // ---- Goal, title and texts --------------------------------------------------------
  get goals() {
    return goalsFor(this.info?.sections ?? [], this.info?.actors.length ?? 0);
  }
  setGoal(id: string): void {
    this.remember();
    this.goal = id;
    this.order = sectionsForGoal(id, this.info?.sections ?? []);
    this.charts = [];
    this.texts = [];
    this.removedTables = [];
    this.diagram = undefined;
    this.touch("recommend");
  }
  setTitle(value: string): void {
    this.remember("title");
    this.title = value;
    this.touch("none");
  }
  setIntro(value: string): void {
    this.remember("intro");
    this.intro = value;
    this.touch("none");
  }
  textBlock(key: string) {
    return isText(key) ? this.texts.find((t) => TEXT + t.id === key) : undefined;
  }
  setBlockText(key: string, text: string): void {
    this.remember(key);
    this.texts = this.texts.map((t) => (TEXT + t.id === key ? { ...t, text } : t));
    this.touch("none");
  }

  // ---- Sections and tables ------------------------------------------------------------
  /** Whether the section is in the report, whole or as single tables. */
  hasSection(key: string) {
    return this.order.some((k) => sectionOf(k) === key);
  }
  get available() {
    return ["actors", ...(this.info?.sections ?? [])].filter((k) => !this.hasSection(k));
  }
  get sectionCount() {
    return this.order.filter(isSection).length;
  }
  private tablesOf(section: string) {
    return this.tables.filter((t) => t.section === section);
  }
  /** Tables of split sections that are not in the report now. */
  get missingTables() {
    const split = new Set(this.order.filter(isTable).map(sectionOf));
    return this.tables.filter(
      (t) => split.has(t.section) && !this.order.includes(tableItem(t)),
    );
  }
  tableName(t: TableOption) {
    return SECTION_NAMES[t.section] + ": " + t.title;
  }
  tableAction(key: string): "split" | "join" | undefined {
    if (isTable(key)) return "join";
    const count = isSection(key) ? this.tablesOf(key).length : 0;
    const placed = this.order.filter(isTable).length;
    return count > 1 && placed + count <= this.maxTables ? "split" : undefined;
  }
  /** Splits a section into tables that move on their own, or joins them again. */
  toggleTables(key: string): void {
    const action = this.tableAction(key);
    if (!action) return;
    this.remember();
    const section = sectionOf(key);
    this.order =
      action === "split"
        ? splitSection(this.order, section, this.tables)
        : joinSection(this.order, section);
    this.removedTables = this.removedTables.filter((k) => sectionOf(k) !== section);
    this.canvasNote =
      SECTION_NAMES[section] +
      (action === "split"
        ? " split into " + this.tablesOf(section).length + " tables."
        : " joined into one section.");
    this.touch("check");
  }
  /** Index of the nearest section in a direction, skipping charts. */
  private nearSection(index: number, delta: number) {
    for (let j = index + delta; j >= 0 && j < this.order.length; j += delta)
      if (!isVisual(this.order[j])) return j;
    return -1;
  }
  canMoveSection(index: number, delta: number) {
    return this.nearSection(index, delta) >= 0;
  }
  moveSection(index: number, delta: number): void {
    const other = this.nearSection(index, delta);
    if (other < 0) return;
    this.remember();
    const next = [...this.order];
    [next[index], next[other]] = [next[other], next[index]];
    this.order = next;
    this.touch("none");
  }

  // ---- Adding, moving and removing parts -----------------------------------------------
  /** Adds a part at a gap; at the end, a single table goes to the rest of its section. */
  add(key: string, gap = this.order.length): void {
    let added = [key];
    if (key.startsWith("new:")) {
      if (this.texts.length >= MAX_TEXTS) return;
      this.remember();
      const id = String(++this.textSeq);
      const kind = key === "new:heading" ? "heading" : "paragraph";
      this.texts = [...this.texts, { id, kind, text: "" }];
      added = [TEXT + id];
    } else if (!key || this.order.includes(key)) {
      return;
    } else if (isVisual(key)) {
      const type = visualType(key);
      const o = this.option(type) ?? this.potential.find((p) => p.type === type);
      if (!o || this.chartLimitReached) return;
      this.remember();
      // A chart draws from a table. If that table is missing, it snaps in just above.
      if (!this.option(type) && SECTION_NAMES[o.source])
        added = [
          ...(this.hasSection(o.source)
            ? this.missingTables.filter((t) => t.section === o.source).map(tableItem)
            : [o.source]),
          key,
        ];
      this.charts = [...this.charts, { type, title: "", caption: "" }];
    } else this.remember();
    this.removedTables = this.removedTables.filter((k) => !added.includes(k));
    this.order = insertBlocks(this.order, added, gap);
    this.canvasNote = this.itemName(added[added.length - 1]) + " added.";
    this.touch("check");
  }
  /** Adds a section, or a single table next to the others of its section. */
  addSection(key: string): void {
    if (!key) return;
    const last = this.order.map((k) => sectionOf(k) === sectionOf(key)).lastIndexOf(true);
    this.add(key, isTable(key) ? last + 1 : this.order.length);
  }
  move(from: number, count: number, gap: number): void {
    this.reorder(moveBlocks(this.order, from, count, gap), this.order[from]);
  }
  moveItem(from: number, to: number): void {
    this.reorder(moveItem(this.order, from, to), this.order[from]);
  }
  private reorder(next: string[], key: string): void {
    if (next === this.order) return;
    this.remember();
    this.order = next;
    this.canvasNote =
      this.itemName(key) + " moved to position " + (next.indexOf(key) + 1) + " of " + next.length + ".";
    this.touch("none");
  }
  remove(keys: string[]): void {
    const gone = keys.filter((k) => this.order.includes(k));
    if (!gone.length) return;
    const label = gone.map((k) => this.itemName(k)).join(", ");
    this.remember();
    this.order = this.order.filter((k) => !gone.includes(k));
    this.charts = this.charts.filter((c) => !gone.includes(VISUAL + c.type));
    this.texts = this.texts.filter((t) => !gone.includes(TEXT + t.id));
    this.removedTables = [...new Set([...this.removedTables, ...gone.filter(isTable)])];
    this.canvasNote = label + " removed.";
    this.touch("check");
    this.host.removed(label);
  }
  /** Everything the list of report elements can still add. */
  get addable(): { key: string; name: string }[] {
    const charts = this.chartLimitReached ? [] : this.catalog.filter((o) => !this.chart(o.type));
    return [
      ...this.available.map((k) => ({ key: k, name: SECTION_NAMES[k] })),
      ...this.missingTables.map((t) => ({ key: tableItem(t), name: this.tableName(t) })),
      ...charts.map((o) => ({
        key: VISUAL + o.type,
        name: o.title + " (" + CHART_KINDS[o.kind] + ")",
      })),
    ];
  }
  itemName(key: string): string {
    if (isVisual(key)) return this.chartTitle(visualType(key));
    if (isTable(key)) {
      const table = this.tables.find((x) => tableItem(x) === key);
      return table ? this.tableName(table) : SECTION_NAMES[sectionOf(key)] + ": one table";
    }
    const t = this.textBlock(key);
    return t ? t.text.trim() || TEXT_KINDS[t.kind] : SECTION_NAMES[key];
  }
  itemKind(key: string): string {
    const t = this.textBlock(key);
    if (t) return TEXT_KINDS[t.kind];
    if (isVisual(key)) return CHART_KINDS[this.option(visualType(key))?.kind ?? ""] || "Chart";
    return isTable(key) ? "Single table" : "Table section";
  }

  // ---- Charts -----------------------------------------------------------------------------
  option(type: string) {
    return this.catalog.find((o) => o.type === type);
  }
  chart(type: string) {
    return this.charts.find((c) => c.type === type);
  }
  get chartLimitReached() {
    return this.charts.length >= this.maxVisuals;
  }
  chartTitle(type: string): string {
    const c = this.chart(type);
    const o = this.option(type) ?? this.potential.find((p) => p.type === type);
    if (c?.title.trim()) return c.title.trim();
    // A pie chart names the total it splits, so its name follows the total picked in its settings.
    const picked = o?.kind === "pie" ? c?.measures?.[0] : undefined;
    return o?.measures.find((m) => m.key === picked)?.label || o?.title || type;
  }
  toggleChart(o: VisualOption): void {
    if (!this.chart(o.type) && this.chartLimitReached) return;
    this.remember();
    if (this.chart(o.type)) {
      this.charts = this.charts.filter((c) => c.type !== o.type);
      this.order = this.order.filter((k) => k !== VISUAL + o.type);
    } else this.placeNewChart(o.type, o.source);
    this.touch("none");
  }
  private placeNewChart(type: string, source: string): void {
    this.charts = [...this.charts, { type, title: "", caption: "" }];
    this.order = placeChart(this.order, type, source);
  }
  private editChart(type: string, change: Partial<ChartChoice>, group = ""): void {
    this.remember(group);
    this.charts = this.charts.map((c) => (c.type === type ? { ...c, ...change } : c));
    this.touch("none");
  }
  setChartText(type: string, field: "title" | "caption", value: string): void {
    this.editChart(type, { [field]: value }, "chart:" + type + ":" + field);
  }
  confirmParts(type: string, confirmed: boolean): void {
    this.editChart(type, { confirmed: confirmed || undefined });
  }
  measuresOf(o: VisualOption): string[] {
    return this.chart(o.type)?.measures ?? o.defaultMeasures;
  }
  canToggleMeasure(o: VisualOption, key: string): boolean {
    const now = this.measuresOf(o);
    if (now.includes(key)) return now.length > Math.max(1, o.minMeasures);
    return o.maxMeasures === 1 || now.length < o.maxMeasures;
  }
  toggleMeasure(o: VisualOption, key: string): void {
    if (!this.chart(o.type) || !this.canToggleMeasure(o, key)) return;
    const now = this.measuresOf(o);
    // A single-measure chart switches to the newly picked measure.
    const measures =
      o.maxMeasures === 1
        ? [key]
        : now.includes(key)
          ? now.filter((k) => k !== key)
          : [...now, key];
    this.editChart(o.type, { measures });
  }
  participantsOf(o: VisualOption): string[] {
    return this.chart(o.type)?.participants ?? o.participants.map((p) => p.id);
  }
  canToggleChartParticipant(o: VisualOption, id: string): boolean {
    const now = this.participantsOf(o);
    return !now.includes(id) || now.length > o.minParticipants;
  }
  toggleChartParticipant(o: VisualOption, id: string): void {
    if (!this.chart(o.type) || !this.canToggleChartParticipant(o, id)) return;
    const now = this.participantsOf(o);
    const participants = now.includes(id)
      ? now.filter((p) => p !== id)
      : o.participants.map((p) => p.id).filter((p) => p === id || now.includes(p));
    this.editChart(o.type, { participants });
  }
  /** What the author still has to choose for one chart, or "". */
  problemOf(type: string): string {
    const c = this.chart(type);
    return c ? chartProblem(c, this.option(type), !!this.diagram) : "";
  }

  // ---- e3value diagram ------------------------------------------------------------------------
  private get diagramOption() {
    return this.option("diagram") ?? this.potential.find((p) => p.type === "diagram");
  }
  get diagramVersions() {
    return this.diagramOption?.measures ?? [];
  }
  get diagramVersion() {
    return this.chart("diagram")?.measures?.[0] ?? "";
  }
  /** The diagram without participants that are not in the report, or undefined when none is left. */
  private withSelected(doc: E3Doc): E3Doc | undefined {
    const out = (this.info?.actors ?? []).filter((a) => !this.selected.has(a.id));
    const left = dropParticipants(doc, out.map((a) => a.id));
    return left.nodes.length ? left : undefined;
  }
  /** Takes the diagram of a saved design along, without a step in undo. */
  adoptDiagram(doc: E3Doc): void {
    this.diagram = this.withSelected(doc);
    this.touch("check", false);
  }
  /** Puts the result of e3value mode in the report. No diagram means the one in the file. */
  useDiagram(doc: E3Doc | undefined, version: string): void {
    this.remember();
    this.diagram = doc;
    if (!this.chart("diagram")) {
      if (this.chartLimitReached) {
        this.canvasNote =
          "Your diagram is kept, but a report can hold " +
          this.maxVisuals +
          " charts. Remove one, then add the value model diagram.";
        this.touch("none");
        return;
      }
      this.placeNewChart("diagram", "actors");
    }
    if (version)
      this.charts = this.charts.map((c) =>
        c.type === "diagram" ? { ...c, measures: [version] } : c,
      );
    this.canvasNote = doc
      ? "Your e3value diagram is in the report."
      : "The e3value diagram from your file is in the report.";
    this.touch("check");
  }
  resetDiagram(): void {
    this.remember();
    this.diagram = undefined;
    this.canvasNote = "The report shows the e3value diagram from your file again.";
    this.touch("check");
  }

  // ---- Answers of the server --------------------------------------------------------------------
  get view(): ViewChoice {
    return { focus: this.focus, rate: this.rate };
  }
  /** True when a chart check has something to look at. */
  get checkable(): boolean {
    return this.editing && !!this.sectionCount && !!this.selected.size;
  }
  /** Nothing to draw from: charts cannot stay once the last table is gone. */
  clearCatalog(): void {
    this.catalog = [];
    if (!this.editing || this.sectionCount) return;
    this.charts = [];
    this.order = this.order.filter((k) => !isVisual(k));
  }
  /**
   * Takes over the charts and tables the server allows. This is not a change by the author, so it
   * adds no undo step. True when tables joined the draft, which the server has not seen yet.
   */
  applyCatalog(answer: VisualCatalog, recommend: boolean): boolean {
    const drafted = new Set(this.order.map(sectionOf));
    // A chart that leaves is named by the older catalog; the new one does not know it.
    const names = new Map(this.charts.map((c) => [c.type, this.chartTitle(c.type)]));
    this.catalog = answer.visuals;
    this.maxVisuals = answer.maxVisuals;
    this.maxTables = answer.maxTables;
    const t = reconcileTables(
      this.order,
      this.tables,
      answer.tables,
      this.removedTables,
      this.maxTables,
    );
    this.tables = [...this.tables.filter((x) => !drafted.has(x.section)), ...answer.tables];
    const notes: string[] = [];
    if (t.dropped)
      notes.push(
        "Removed single tables that are not available for the chosen figures or participants.",
      );
    if (t.added) notes.push("Added tables for the participants you chose.");
    if (t.skipped)
      notes.push(
        "A report can hold " + this.maxTables + " single tables, so " + t.skipped + " were not added.",
      );
    const before = JSON.stringify([this.order, this.charts]);
    this.order = t.order;
    if (t.added) {
      this.catalogNote = notes.join(" ");
      this.noteServerChange(before);
      return true;
    }
    if (recommend)
      for (const o of answer.visuals)
        if (o.recommended && !this.chart(o.type) && !this.chartLimitReached)
          this.charts = [...this.charts, { type: o.type, title: "", caption: "" }];
    const { charts, dropped } = reconcile(this.charts, answer.visuals);
    this.charts = charts;
    this.order = this.order.filter(
      (k) => !isVisual(k) || charts.some((c) => VISUAL + c.type === k),
    );
    for (const c of charts)
      this.order = placeChart(this.order, c.type, this.option(c.type)!.source);
    if (dropped.length)
      notes.push(
        "Removed charts that no longer fit the chosen sections, figures or participants: " +
          dropped.map((type) => names.get(type)).join(", ") +
          ".",
      );
    this.catalogNote = notes.join(" ");
    this.noteServerChange(before);
    return false;
  }
  private noteServerChange(before: string): void {
    if (JSON.stringify([this.order, this.charts]) === before) return;
    this.revision++;
    // Suggested charts alone are not work of the author, but a changed design is no longer saved.
    const unsaved = this.unsaved;
    this.edits++;
    if (!unsaved) this.markSaved();
  }

  // ---- The design as text ---------------------------------------------------------------------------
  /** What keeps the design from being saved, or "". */
  get problem(): string {
    if (!titleValid(this.title)) return "Enter a report title without brackets or braces.";
    if (!introValid(this.intro))
      return "Write the introduction without brackets or braces, and do not start it with # or !.";
    if (!this.sectionCount) return "Add at least one table block.";
    if (this.hasSection("metrics") && !this.chosenMetrics.size)
      return "Select at least one figure to show.";
    if (!this.textsValid) return "Fix the highlighted text block before continuing.";
    if (!this.chartsValid) return "Fix the highlighted chart title or caption.";
    for (const c of this.charts) {
      const p = this.problemOf(c.type);
      if (p) return this.chartTitle(c.type) + ": " + p;
    }
    return this.sizeProblem;
  }
  private get sizeProblem(): string {
    const done = this.checkedText;
    if (done && done.edits === this.edits && done.catalog === this.catalog) return done.problem;
    const problem = layoutProblem(this.text());
    this.checkedText = { edits: this.edits, catalog: this.catalog, problem };
    return problem;
  }
  get textsValid() {
    return this.texts.every(textBlockValid);
  }
  get titleOk() {
    return titleValid(this.title);
  }
  get introOk() {
    return introValid(this.intro);
  }
  get chartsValid() {
    return this.charts.every(
      (c) =>
        plainText(c.title, LIMITS.titleCharacters) && plainText(c.caption, LIMITS.captionCharacters),
    );
  }
  text(): string {
    return this.compose(this.order, true);
  }
  /**
   * The sections without charts, for a check of what fits. Its own title keeps a half typed one
   * from getting in the way.
   */
  draftText(sections = this.order.filter(isSection)): string {
    return this.compose(sections, false);
  }
  private compose(order: string[], complete: boolean): string {
    const all = this.info?.measures.length ?? 0;
    const filtered = order.some((k) => sectionOf(k) === "metrics") && this.chosenMetrics.size;
    return layoutText(
      {
        title: complete ? this.title : "Report",
        intro: complete ? this.intro : "",
        order,
        metrics: filtered && this.chosenMetrics.size !== all ? [...this.chosenMetrics] : [],
        charts: complete ? this.charts : [],
        texts: complete ? this.texts : [],
        diagram: complete ? this.diagram : undefined,
      },
      SECTION_NAMES,
      this.catalog,
    );
  }
}
