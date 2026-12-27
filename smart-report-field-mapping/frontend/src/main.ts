import {
  Component,
  ChangeDetectorRef,
  ElementRef,
  OnDestroy,
  OnInit,
  inject,
  provideZonelessChangeDetection,
} from "@angular/core";
import {
  bootstrapApplication,
  DomSanitizer,
  SafeResourceUrl,
} from "@angular/platform-browser";
import { FieldMapper } from "./mapper";
import { Group, Mapping, saveFile } from "./mapping";
import * as api from "./api";
import { PaletteBlock, StackBlock } from "./blocks";
import { E3Mode } from "./e3";
import { dropParticipants, E3Doc } from "./e3doc";
import { ReportEditor } from "./editor";
import { SrgIcon } from "./icons";
import {
  ErrorContext,
  FriendlyError,
  formatError,
  validateModelFile,
  validateTemplateFile,
} from "./errors";
import {
  HistoryState,
  canRedo as hasRedo,
  canUndo as hasUndo,
  createHistory,
  pushHistory,
  redoHistory,
  undoHistory,
} from "./history";
import { pdfFilename } from "./filename";
import {
  ChartChoice,
  insertBlocks,
  isSection,
  isTable,
  isText,
  isVisual,
  joinSection,
  layoutText,
  MAX_LAYOUT,
  MAX_TEXTS,
  moveBlocks,
  moveItem,
  parseLayout,
  placeChart,
  plainText,
  reconcile,
  reconcileTables,
  sectionOf,
  splitSection,
  tableItem,
  TEXT,
  TextBlock,
  textBlockValid,
  VISUAL,
  visualType,
} from "./layout";

interface LayoutSnapshot {
  title: string;
  intro: string;
  order: string[];
  charts: ChartChoice[];
  texts: TextBlock[];
  diagram?: E3Doc;
  chosenMetrics: string[];
  selected: string[];
}

const VIEW_KEY = "srg.view";

function loadSavedView(): "blocks" | "list" {
  try {
    return localStorage.getItem(VIEW_KEY) === "list" ? "list" : "blocks";
  } catch {
    return "blocks";
  }
}

@Component({
  selector: "srg-app",
  standalone: true,
  imports: [E3Mode, ReportEditor, FieldMapper, SrgIcon],
  templateUrl: "./workspace.html",
})
class Workspace implements OnInit, OnDestroy {
  private readonly cd = inject(ChangeDetectorRef);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly sanitizer = inject(DomSanitizer);
  model?: File;
  template?: File;
  info?: api.Inspection;
  groups: Group[] = [];
  mapping?: Mapping;
  intro = "";
  chosenMetrics = new Set<string>();
  sourceMode = false;
  sourceText = "";
  uploadedLayout?: {
    title: string;
    intro: string;
    order: string[];
    metrics: string[];
    charts: ChartChoice[];
    texts?: TextBlock[];
    diagram?: E3Doc;
  };
  // Charts and diagrams: the server's catalog for the current draft and the user's choices.
  catalog: api.VisualOption[] = [];
  maxVisuals = 6;
  charts: ChartChoice[] = [];
  /** The e3value diagram as changed in e3value mode; undefined means the one in the file. */
  diagram?: E3Doc;
  drawing = false;
  /** The tables of each section, as the server last listed them. */
  tables: api.TableOption[] = [];
  private maxTables = 40;
  // The block workspace: author text, every chart the file could support, and undo/redo.
  view: "blocks" | "list" = loadSavedView();
  texts: TextBlock[] = [];
  potential: api.VisualOption[] = [];
  private potentialFor = "";
  private textSeq = 0;
  private historyState: HistoryState<LayoutSnapshot> = createHistory(50);
  confirmingAutoMake = false;
  catalogNote = "";
  canvasNote = "";
  stale = false;
  private catalogSeq = 0;
  private catalogTimer?: ReturnType<typeof setTimeout>;
  private recommendNext = false;
  goal = "summary";
  listings: api.Listing[] = [];
  listingFilter = "";
  isDraggingFile = false;
  private dragDepth = 0;
  entry = "";
  focus = "";
  rate = "";
  readonly examples: {
    id: string;
    title: string;
    detail: string;
    url: string;
    filename: string;
    mime: string;
  }[] = [
    {
      id: "vpp",
      title: "Energy business case",
      detail: "Virtual power plant over five years with five participants (JSON)",
      url: "/examples/vpp.json",
      filename: "vpp.json",
      mime: "application/json",
    },
    {
      id: "hvac",
      title: "HVAC model",
      detail: "Single contract period with multiple actors and market segments (JSON)",
      url: "/examples/hvac.json",
      filename: "hvac.json",
      mime: "application/json",
    },
    {
      id: "cash-flow",
      title: "Cash flow results",
      detail: "Five Ecosphere evaluations in a ZIP with all five cash flow charts",
      url: "/examples/cash-flow-results.zip",
      filename: "cash-flow-results.zip",
      mime: "application/zip",
    },
  ];
  readonly resultKinds: Record<string, string> = {
    evaluation: "Several contract periods",
    single: "One contract period",
    ledger: "Dated payments only",
  };
  private readonly kindOrder = ["evaluation", "single", "ledger"];
  get showListingFilter(): boolean {
    return this.listings.length > 8;
  }
  get filteredListings(): api.Listing[] {
    const q = this.listingFilter.trim().toLowerCase();
    if (!q) return this.listings;
    return this.listings.filter(
      (l) =>
        l.label.toLowerCase().includes(q) ||
        (this.resultKinds[l.kind] || l.kind).toLowerCase().includes(q),
    );
  }
  get groupedListings(): { kind: string; title: string; items: api.Listing[] }[] {
    const byKind = new Map<string, api.Listing[]>();
    for (const l of this.filteredListings) {
      const list = byKind.get(l.kind) ?? [];
      list.push(l);
      byKind.set(l.kind, list);
    }
    const keys = [
      ...this.kindOrder.filter((k) => byKind.has(k)),
      ...[...byKind.keys()].filter((k) => !this.kindOrder.includes(k)),
    ];
    return keys.map((kind) => ({
      kind,
      title: this.resultKinds[kind] || kind,
      items: byKind.get(kind)!,
    }));
  }
  /** Only participants in the report can lead the cash flow sections. */
  get cashViews() {
    return (this.info?.cashViews ?? []).filter((v) =>
      this.selected.has(v.actorId),
    );
  }
  get cashRates() {
    return this.cashViews.find((v) => v.actorId === this.focus)?.rates ?? [];
  }
  /** Which result, participant and rate the server should use. */
  private get viewChoice(): api.ViewChoice {
    return { entry: this.entry, focus: this.focus, rate: this.rate };
  }
  actorName(id: string) {
    return this.info?.actors.find((a) => a.id === id)?.name ?? id;
  }
  setFocus(id: string) {
    this.focus = id;
    this.rate = ""; // rates differ per participant, so start at the own rate
    this.markStale();
    this.refreshCatalog();
  }
  setRate(key: string) {
    this.rate = key;
    this.markStale();
    this.refreshCatalog();
  }
  private keepFocusSelected() {
    if (!this.cashViews.some((v) => v.actorId === this.focus)) {
      this.focus = this.cashViews[0]?.actorId ?? "";
      this.rate = "";
    }
  }
  async openEntry(entry: string) {
    const f = this.model;
    if (!f) return;
    await this.run("Opening the result…", async () => {
      this.resetReport();
      this.accept(await api.inspect(f, undefined, entry), f, entry);
    });
  }
  otherResult() {
    this.setStep(1);
  }
  get goals() {
    const sections = this.info?.sections || [];
    return [
      { id: "summary", text: "Give a short summary" },
      ...(this.info && this.info.actors.length > 1
        ? [{ id: "compare", text: "Compare participants side by side" }]
        : []),
      ...(sections.some((k) =>
        ["assumptions", "inputs", "financials", "payments"].includes(k),
      )
        ? [{ id: "detail", text: "Explain each figure" }]
        : []),
    ];
  }
  setGoal(id: string) {
    if (this.editing && this.order.length) this.remember();
    this.goal = id;
    const sections = this.info?.sections || [];
    const result = sections.find((k) =>
      ["npv", "metrics", "period", "indicators", "statement"].includes(k),
    );
    const preferred =
      id === "detail"
        ? [
            "actors",
            result,
            "cash",
            "trend",
            "exchanges",
            "assumptions",
            "financials",
            "activities",
            "inputs",
            ...this.cashSections,
          ]
        : id === "compare"
          ? ["actors", result, "cash", "returns", "comparison"]
          : [result];
    this.order = [...new Set(preferred)].filter(
      (k): k is string => !!k && (k === "actors" || sections.includes(k)),
    );
    this.charts = [];
    this.texts = [];
    this.diagram = undefined;
    this.hasEdits = true;
    this.confirmingAutoMake = false;
    this.resetReport();
    this.refreshCatalog(true);
  }
  accept(info: api.Inspection, f: File, entry = "") {
    this.entry = entry;
    this.info = info;
    this.model = f;
    this.planNotes = info.notes ?? [];
    if (info.mapping) this.mapping = structuredClone(info.mapping);
    this.selected = new Set(info.actors.map((a) => a.id));
    this.focus = info.cashViews?.[0]?.actorId ?? "";
    this.rate = "";
    this.chosenMetrics = new Set(info.measures.map((m) => m.key));
    this.intro = "";
    this.uploadedLayout = undefined;
    this.sourceMode = false;
    this.sourceText = "";
    this.goal = "summary";
    this.template = undefined;
    this.editing = false;
    this.title = "Participant report";
    this.order = [];
    this.charts = [];
    this.texts = [];
    this.diagram = undefined;
    this.historyState = createHistory(50);
    this.confirmingAutoMake = false;
    this.catalog = [];
    this.tables = [];
    this.potential = [];
    this.potentialFor = "";
    this.catalogNote = "";
    this.statusMessage = "";
    this.hasEdits = false;
    this.pdfDownloaded = false;
    this.setStep(2);
  }
  async changeReading() {
    const f = this.model;
    if (!f) return;
    await this.run("Opening the fields…", async () => {
      this.groups = await api.fields(f);
      this.setStep(1);
    });
  }
  async confirmFields(mapping: Mapping) {
    const f = this.model;
    if (!f) return;
    await this.run("Checking mapped values…", async () => {
      const info = await api.inspect(f, mapping);
      if (
        this.info &&
        JSON.stringify(mapping) === JSON.stringify(this.mapping)
      ) {
        this.groups = [];
        this.setStep(2);
        return;
      }
      this.groups = [];
      this.mapping = structuredClone(mapping);
      this.accept(info, f);
    });
  }
  async editSource() {
    const f = this.template;
    if (!f) return;
    await this.run("Opening template…", async () => {
      if (f.size > MAX_LAYOUT) throw new Error("Choose a template under 64 KiB.");
      this.sourceText = new TextDecoder("utf-8", { fatal: true }).decode(
        await f.arrayBuffer(),
      );
      this.sourceMode = true;
    });
  }
  sourceFile() {
    return new File([this.sourceText], this.template?.name || "layout.srg", {
      type: "text/plain;charset=utf-8",
    });
  }
  saveSource() {
    saveFile(this.sourceFile());
  }
  chooseMetric(key: string) {
    if (this.chosenMetrics.has(key)) this.chosenMetrics.delete(key);
    else this.chosenMetrics.add(key);
    this.markStale();
    this.refreshCatalog();
  }
  private pdfUrl?: string;
  frame?: SafeResourceUrl;
  selected = new Set<string>();
  locale = "en-GB";
  step = 1;
  studioMobileTab: "preview" | "edit" = "preview";
  planNotes: string[] = [];
  editing = false;
  title = "Participant report";
  order: string[] = [];
  readonly names: Record<string, string> = {
    actors: "Participants",
    npv: "Net value in today's money",
    cash: "Cash each year",
    trend: "Running total of that value",
    financials: "Money details",
    exchanges: "Money between parties",
    assumptions: "Assumptions",
    period: "Results for the contract period",
    activities: "Activities",
    inputs: "Numbers you entered",
    metrics: "Figures from your file",
    statement: "Income and costs",
    timeline: "Which model variant applies when",
    payments: "Every payment and its value today",
    balances: "Running cash balance",
    indicators: "Investment results",
    rates: "Value at each interest rate",
    returns: "Each participant at its own rate",
    comparison: "Compared with the other results",
  };
  get available() {
    return ["actors", ...(this.info?.sections ?? [])].filter(
      (key) => !this.hasSection(key),
    );
  }
  /** Whether the section is in the report, whole or as single tables. */
  hasSection(key: string) {
    return this.order.some((k) => sectionOf(k) === key);
  }
  get layoutValid() {
    return (
      (!this.hasSection("metrics") || !!this.chosenMetrics.size) &&
      !/[<>{}\[\]\r\n]/.test(this.intro) &&
      this.sectionCount > 0 &&
      this.chartsValid &&
      this.texts.every(textBlockValid) &&
      !!this.title.trim() &&
      !/[<>{}\[\]\r\n]/.test(this.title)
    );
  }
  get ready() {
    return (
      !!this.model &&
      this.selected.size > 0 &&
      (this.editing ? this.layoutValid : !!this.template)
    );
  }
  get disabledReason(): string {
    if (!this.model) return "Upload a data file first.";
    if (!this.selected.size) return "Select at least one participant.";
    if (!this.editing) return this.template ? "" : "Choose a design or pick sections.";
    if (!this.title.trim() || !this.titleValid)
      return "Enter a report title without brackets or braces.";
    if (!this.sectionCount) return "Add at least one table block.";
    if (this.hasSection("metrics") && !this.chosenMetrics.size)
      return "Select at least one figure to show.";
    if (!this.textsValid) return "Fix the highlighted text block before continuing.";
    if (!this.chartsValid) return "Fix the highlighted chart title or caption.";
    return "";
  }
  get localeLabel(): string {
    return this.locale === "de-DE" ? "1.234,56" : "1,234.56";
  }
  get activeRateLabel(): string {
    return this.cashRates.find((r) => r.key === this.rate)?.label ?? "Own rate";
  }

  busy = "";
  statusMessage = "";
  removedNotice = "";
  private removedTimer?: ReturnType<typeof setTimeout>;
  private chartEditKey = "";
  error?: FriendlyError;
  lastRetry?: () => Promise<void>;
  hasEdits = false;
  pdfDownloaded = false;

  private readonly onBeforeUnload = (e: BeforeUnloadEvent) => {
    if (!this.hasUnsavedWork) return;
    e.preventDefault();
    e.returnValue = "";
  };

  private readonly onKeyDown = (e: KeyboardEvent) => {
    if (!this.editing || this.busy || (this.step !== 2 && this.step !== 3)) return;
    if (!(e.ctrlKey || e.metaKey) || e.altKey) return;
    const target = e.target as HTMLElement | null;
    if (target?.closest("input, textarea, select, [contenteditable='true']")) return;
    const key = e.key.toLowerCase();
    if (key === "z" && !e.shiftKey) {
      if (!this.canUndo) return;
      e.preventDefault();
      this.undoBlock();
      this.cd.detectChanges();
    } else if (key === "y" || (key === "z" && e.shiftKey)) {
      if (!this.canRedo) return;
      e.preventDefault();
      this.redoBlock();
      this.cd.detectChanges();
    }
  };

  ngOnInit() {
    window.addEventListener("beforeunload", this.onBeforeUnload);
    window.addEventListener("keydown", this.onKeyDown);
  }
  ngOnDestroy() {
    window.removeEventListener("beforeunload", this.onBeforeUnload);
    window.removeEventListener("keydown", this.onKeyDown);
    clearTimeout(this.removedTimer);
    this.releaseSnapshot();
  }
  private showRemovedNotice(label: string) {
    clearTimeout(this.removedTimer);
    this.removedNotice = label + " removed.";
    this.removedTimer = setTimeout(() => {
      this.removedNotice = "";
      this.cd.markForCheck();
    }, 10000);
  }
  dismissRemovedNotice() {
    clearTimeout(this.removedTimer);
    this.removedNotice = "";
  }
  get hasUnsavedWork(): boolean {
    if (!this.model) return false;
    if (this.hasEdits) return true;
    if (this.frame && !this.pdfDownloaded) return true;
    return false;
  }
  canReachStep(target: 1 | 2 | 3): boolean {
    if (target === this.step || !!this.busy) return false;
    if (target === 1) return this.step > 1;
    if (target === 2) return !!this.info;
    return !!this.frame;
  }
  goToStep(target: 1 | 2 | 3) {
    if (!this.canReachStep(target)) return;
    this.error = undefined;
    if (target === 1 && !this.listings.length) this.groups = [];
    this.setStep(target);
  }
  private setStep(next: 1 | 2 | 3) {
    this.step = next;
    this.cd.detectChanges();
    this.focusStepHeading();
  }
  private focusStepHeading() {
    queueMicrotask(() => {
      const heading = this.host.nativeElement.querySelector<HTMLElement>("main h1");
      heading?.focus({ preventScroll: false });
    });
  }
  private focusError() {
    this.cd.detectChanges();
    queueMicrotask(() => {
      const card = this.host.nativeElement.querySelector<HTMLElement>(".error-card");
      card?.focus({ preventScroll: false });
    });
  }
  clearError() {
    this.error = undefined;
    this.lastRetry = undefined;
  }
  async retryLast() {
    const fn = this.lastRetry;
    if (!fn || this.busy) return;
    await fn();
  }
  private releaseSnapshot() {
    if (this.pdfUrl) URL.revokeObjectURL(this.pdfUrl);
    this.pdfUrl = undefined;
  }
  private resetReport() {
    this.releaseSnapshot();
    this.frame = undefined;
    this.stale = false;
    if (this.step === 3) this.step = 2;
    this.error = undefined;
  }
  private async run(
    label: string,
    work: () => Promise<void>,
    context: ErrorContext = "general",
    retry?: () => Promise<void>,
  ) {
    if (this.busy) return;
    this.busy = label;
    this.error = undefined;
    this.statusMessage = "";
    this.cd.detectChanges();
    try {
      await work();
      this.lastRetry = undefined;
    } catch (e) {
      if (e instanceof api.RequestError && e.status === 410) this.resetReport();
      this.error = formatError(e, context);
      this.lastRetry = this.error.retryable ? retry : undefined;
      this.focusError();
    } finally {
      this.busy = "";
      this.cd.detectChanges();
    }
  }
  private file(event: Event): File | undefined {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    input.value = "";
    return file;
  }
  async uploadModel(e: Event) {
    const f = this.file(e);
    if (!f) return;
    await this.loadModelFile(f);
  }
  onDropDragEnter(e: DragEvent) {
    if (this.busy) return;
    e.preventDefault();
    this.dragDepth++;
    this.isDraggingFile = true;
  }
  onDropDragOver(e: DragEvent) {
    if (this.busy) return;
    e.preventDefault();
    if (e.dataTransfer) e.dataTransfer.dropEffect = "copy";
    this.isDraggingFile = true;
  }
  onDropDragLeave(e: DragEvent) {
    e.preventDefault();
    this.dragDepth = Math.max(0, this.dragDepth - 1);
    if (this.dragDepth === 0) this.isDraggingFile = false;
  }
  async onDropFile(e: DragEvent) {
    e.preventDefault();
    this.dragDepth = 0;
    this.isDraggingFile = false;
    if (this.busy) return;
    const f = e.dataTransfer?.files?.[0];
    if (!f) return;
    await this.loadModelFile(f);
  }
  async loadExample(ex: { url: string; filename: string; mime: string; title: string }) {
    if (this.busy) return;
    await this.run(
      "Opening example: " + ex.title + "…",
      async () => {
        const res = await fetch(ex.url, { cache: "no-store" });
        if (!res.ok) {
          throw new api.RequestError(
            res.status,
            "Could not load the bundled example file.",
            "EXAMPLE_UNAVAILABLE",
          );
        }
        const blob = await res.blob();
        const file = new File([blob], ex.filename, { type: ex.mime });
        await this.processModelFile(file);
      },
      "upload",
      () => this.loadExample(ex),
    );
  }
  async loadModelFile(f: File) {
    const invalid = validateModelFile(f);
    if (invalid) {
      this.error = invalid;
      this.lastRetry = undefined;
      this.focusError();
      return;
    }
    await this.run(
      "Checking your file…",
      () => this.processModelFile(f),
      "upload",
      () => this.loadModelFile(f),
    );
  }
  private async processModelFile(f: File) {
    this.resetReport();
    this.listings = [];
    this.listingFilter = "";
    this.entry = "";
    if (/\.zip$/i.test(f.name)) {
      this.listings = await api.catalogue(f);
      this.model = f;
      this.groups = [];
      this.mapping = undefined;
      this.info = undefined;
      this.setStep(1);
      return;
    }
    try {
      const info = await api.inspect(f);
      this.groups = [];
      this.mapping = undefined;
      this.accept(info, f);
    } catch (e) {
      if (!(e instanceof api.RequestError) || e.code !== "MAPPING_REQUIRED")
        throw e;
      this.groups = await api.fields(f);
      this.model = f;
      this.mapping = undefined;
      this.info = undefined;
      this.setStep(1);
    }
  }
  async uploadTemplate(e: Event) {
    const file = this.file(e);
    if (!file) return;
    const invalid = validateTemplateFile(file);
    if (invalid) {
      this.error = invalid;
      this.lastRetry = undefined;
      this.focusError();
      return;
    }
    await this.run(
      "Opening saved design…",
      async () => {
        this.resetReport();
        this.template = file;
        this.editing = false;
        this.sourceMode = false;
        this.uploadedLayout = undefined;
        if (file.size <= MAX_LAYOUT)
          this.uploadedLayout = this.readVisualLayout(await file.text());
        this.statusMessage = "Saved design loaded.";
      },
      "template",
    );
  }
  // Recognise the builder's own layout (version 1 or 2) without dropping custom text.
  private readVisualLayout(text: string) {
    const selectable = this.info?.measures.map((m) => m.key) || [];
    const layout = parseLayout(
      text,
      ["actors", ...(this.info?.sections || [])],
      this.names,
      selectable,
    );
    if (!layout) return;
    return {
      ...layout,
      metrics: layout.metrics.length ? layout.metrics : selectable,
    };
  }
  editVisual() {
    const layout = this.uploadedLayout;
    if (!layout) return;
    this.title = layout.title;
    this.intro = layout.intro;
    this.order = [...layout.order];
    this.tables = [];
    this.chosenMetrics = new Set(layout.metrics);
    this.charts = layout.charts.map((c) => ({ ...c }));
    this.texts = (layout.texts ?? []).map((t) => ({ ...t, id: String(++this.textSeq) }));
    this.diagram = this.ownDiagram(layout.diagram);
    let next = 0;
    this.order = this.order.map((k) => (isText(k) ? TEXT + this.texts[next++].id : k));
    this.historyState = createHistory(50);
    this.confirmingAutoMake = false;
    this.hasEdits = false;
    this.goal = "custom";
    this.editing = true;
    this.sourceMode = false;
    if (layout.diagram && !this.diagram)
      this.canvasNote = "This design holds an e3value diagram of another file, so yours is shown.";
    this.refreshCatalog();
  }
  /** A saved diagram, unless it was drawn for a file with other participants. */
  private ownDiagram(saved?: E3Doc) {
    if (!saved || !this.info) return;
    const actors = this.info.actors.map((a) => a.id);
    if (!saved.nodes.some((n) => actors.includes(n.id))) return;
    return this.withSelected(saved);
  }
  private withSelected(doc: E3Doc) {
    const out = (this.info?.actors ?? []).filter((a) => !this.selected.has(a.id));
    return dropParticipants(doc, out.map((a) => a.id));
  }
  requestAutoMake() {
    if (this.busy) return;
    if (this.editing && this.hasEdits) {
      this.confirmingAutoMake = true;
      this.cd.detectChanges();
      return;
    }
    void this.autoMake();
  }
  cancelAutoMake() {
    this.confirmingAutoMake = false;
    this.cd.detectChanges();
  }
  confirmAutoMake() {
    this.confirmingAutoMake = false;
    this.cd.detectChanges();
    void this.autoMake();
  }
  // One click: use every section, figure and participant the file offers, plus
  // the charts the server recommends for that data.
  async autoMake() {
    this.confirmingAutoMake = false;
    const hadLayout = this.editing && this.order.length > 0;
    if (hadLayout) this.remember();
    const sections = this.info?.sections ?? [];
    this.order = this.allSections.filter(
      (k) => k === "actors" || sections.includes(k),
    );
    this.chosenMetrics = new Set(this.info?.measures.map((m) => m.key) ?? []);
    this.selected = new Set(this.info?.actors.map((a) => a.id) ?? []);
    this.charts = [];
    this.texts = [];
    this.diagram = undefined;
    this.goal = "custom";
    this.editing = true;
    this.sourceMode = false;
    this.resetReport();
    await this.run("Choosing charts…", () => this.loadCatalog(true), "generate");
    if (!this.error) await this.make();
  }
  private readonly cashSections = [
    "indicators",
    "statement",
    "balances",
    "payments",
    "rates",
    "timeline",
    "returns",
    "comparison",
  ];
  readonly allSections = [
    "actors",
    "npv",
    "metrics",
    "period",
    "cash",
    "trend",
    "financials",
    "exchanges",
    "assumptions",
    "activities",
    "inputs",
    ...this.cashSections,
  ];
  buildLayout() {
    this.resetReport();
    this.editing = true;
    const fresh = !this.order.length;
    if (fresh) {
      this.order = [
        this.info?.sections.find((k) =>
          ["npv", "metrics", "period", "indicators", "statement"].includes(k),
        ) ?? "actors",
      ];
      this.charts = [];
    }
    this.refreshCatalog(fresh);
  }
  isVisual = isVisual;
  /** Index of the nearest section in a direction, skipping chart items. */
  private nearSection(index: number, delta: number) {
    for (let j = index + delta; j >= 0 && j < this.order.length; j += delta)
      if (!isVisual(this.order[j])) return j;
    return -1;
  }
  canMoveSection(index: number, delta: number) {
    return this.nearSection(index, delta) >= 0;
  }
  move(index: number, delta: number) {
    const other = this.nearSection(index, delta);
    if (other < 0) return;
    this.remember();
    [this.order[index], this.order[other]] = [
      this.order[other],
      this.order[index],
    ];
    this.markStale();
  }
  addSection(key: string) {
    if (!key || this.order.includes(key)) return;
    this.remember();
    this.order = isTable(key)
      ? insertBlocks(this.order, [key], this.afterSection(sectionOf(key)))
      : [...this.order, key];
    this.markStale();
    this.refreshCatalog();
  }
  removeSection(key: string) {
    const name = this.itemName(key);
    this.remember();
    this.order = this.order.filter((k) => k !== key);
    this.texts = this.texts.filter((t) => TEXT + t.id !== key);
    this.showRemovedNotice(name);
    this.markStale();
    this.refreshCatalog();
  }
  private afterSection(section: string) {
    return this.order.map((k) => sectionOf(k) === section).lastIndexOf(true) + 1;
  }
  tablesOf(section: string) {
    return this.tables.filter((t) => t.section === section);
  }
  /** Tables of split sections that are not in the report now. */
  get missingTables() {
    const split = new Set(this.order.filter(isTable).map(sectionOf));
    return this.tables.filter(
      (t) => split.has(t.section) && !this.order.includes(tableItem(t)),
    );
  }
  tableName(t: api.TableOption) {
    return this.names[t.section] + ": " + t.title;
  }
  tableItem = tableItem;
  tableAction(key: string): "split" | "join" | undefined {
    if (isTable(key)) return "join";
    const count = isSection(key) ? this.tablesOf(key).length : 0;
    const placed = this.order.filter(isTable).length;
    return count > 1 && placed + count <= this.maxTables ? "split" : undefined;
  }
  /** Splits a section into tables that move on their own, or joins them again. */
  toggleTables(key: string) {
    const action = this.tableAction(key);
    if (!action) return;
    this.remember();
    const section = sectionOf(key);
    this.order =
      action === "split"
        ? splitSection(this.order, section, this.tables)
        : joinSection(this.order, section);
    this.canvasNote =
      this.names[section] +
      (action === "split"
        ? " split into " + this.tablesOf(section).length + " tables."
        : " joined into one section.");
    this.markStale();
    this.refreshCatalog();
  }
  get sectionCount() {
    return this.order.filter(isSection).length;
  }

  // ---- Charts and diagrams (customizations page) ----------------------------
  option(type: string) {
    return this.catalog.find((o) => o.type === type);
  }
  chart(type: string) {
    return this.charts.find((c) => c.type === type);
  }
  chartTitle(type: string) {
    const c = this.chart(type);
    const o = this.option(type) ?? this.potential.find((p) => p.type === type);
    if (c?.title.trim()) return c.title.trim();
    // A pie chart names the total it splits, so its name follows the total picked in its settings.
    const picked = o?.kind === "pie" ? c?.measures?.[0] : undefined;
    return o?.measures.find((m) => m.key === picked)?.label || o?.title || type;
  }
  itemName(key: string) {
    if (isVisual(key)) return this.chartTitle(visualType(key));
    if (isTable(key)) {
      const table = this.tables.find((x) => tableItem(x) === key);
      return table ? this.tableName(table) : this.names[sectionOf(key)] + ": one table";
    }
    const t = this.textBlock(key);
    return t ? t.text.trim() || this.textKinds[t.kind] : this.names[key];
  }
  readonly kinds: Record<string, string> = {
    line: "Line chart",
    grouped: "Grouped bars",
    bars: "Bar chart",
    timeline: "Timeline",
    pie: "Pie chart",
    diagram: "Diagram",
  };
  itemKind(key: string) {
    const t = this.textBlock(key);
    if (t) return this.textKinds[t.kind];
    return isVisual(key)
      ? this.kinds[this.option(visualType(key))?.kind ?? ""] || "Chart"
      : isTable(key)
        ? "Single table"
        : "Table section";
  }
  get chartLimitReached() {
    return this.charts.length >= this.maxVisuals;
  }
  toggleChart(o: api.VisualOption) {
    this.remember();
    if (this.chart(o.type)) {
      this.charts = this.charts.filter((c) => c.type !== o.type);
      this.order = this.order.filter((k) => k !== VISUAL + o.type);
    } else {
      if (this.chartLimitReached) return;
      this.charts = [...this.charts, { type: o.type, title: "", caption: "" }];
      this.order = placeChart(this.order, o.type, o.source);
    }
    this.markStale();
  }
  setChartText(type: string, field: "title" | "caption", value: string) {
    const c = this.chart(type);
    if (!c) return;
    const editId = type + ":" + field;
    if (this.chartEditKey !== editId) {
      this.remember();
      this.chartEditKey = editId;
    }
    c[field] = value;
    this.markStale();
  }
  measureChecked(o: api.VisualOption, key: string) {
    return (this.chart(o.type)?.measures ?? o.defaultMeasures).includes(key);
  }
  toggleMeasure(o: api.VisualOption, key: string) {
    const c = this.chart(o.type);
    if (!c) return;
    const now = [...(c.measures ?? o.defaultMeasures)];
    const next = now.includes(key) ? now.filter((k) => k !== key) : [...now, key];
    if (next.length < 1) return;
    this.remember();
    // A single-measure chart switches to the newly picked measure.
    c.measures = o.maxMeasures === 1 ? [key] : next.slice(0, o.maxMeasures);
    this.markStale();
  }
  participantChecked(o: api.VisualOption, id: string) {
    const c = this.chart(o.type);
    return (c?.participants ?? o.participants.map((p) => p.id)).includes(id);
  }
  canUncheckParticipant(o: api.VisualOption, id: string) {
    const c = this.chart(o.type);
    const now = c?.participants ?? o.participants.map((p) => p.id);
    return !now.includes(id) || now.length > o.minParticipants;
  }
  toggleParticipant(o: api.VisualOption, id: string) {
    const c = this.chart(o.type);
    if (!c) return;
    const now = c.participants ?? o.participants.map((p) => p.id);
    if (now.includes(id) && now.length <= o.minParticipants) return;
    this.remember();
    c.participants = now.includes(id)
      ? now.filter((p) => p !== id)
      : o.participants.map((p) => p.id).filter((p) => p === id || now.includes(p));
    this.markStale();
  }
  get chartsValid() {
    return this.charts.every(
      (c) => plainText(c.title, 120) && plainText(c.caption, 240),
    );
  }

  /** Asks the server which visuals fit the current sections, figures and participants. */
  refreshCatalog(recommend = false) {
    if (recommend) this.recommendNext = true;
    clearTimeout(this.catalogTimer);
    this.timerPending = true;
    this.catalogTimer = setTimeout(() => this.startCatalog(), 250);
  }
  private timerPending = false;
  private inflight?: Promise<void>;
  private startCatalog() {
    this.timerPending = false;
    this.inflight = this.loadCatalog(this.recommendNext).catch((e) => {
      this.catalogNote =
        e instanceof Error ? e.message : "Charts could not be checked.";
      this.cd.markForCheck();
    });
  }
  /** Generation waits for a pending catalog check so the chosen charts are current. */
  private async flushCatalog() {
    if (this.timerPending) {
      clearTimeout(this.catalogTimer);
      this.startCatalog();
    }
    await this.inflight;
  }
  private async loadCatalog(recommend: boolean, tableNote = ""): Promise<void> {
    const model = this.model;
    if (!model || !this.editing || !this.sectionCount || !this.selected.size) {
      this.catalog = [];
      // Charts draw from tables, so none can stay once the last table is gone.
      if (this.editing && !this.sectionCount) {
        this.charts = [];
        this.order = this.order.filter((k) => !isVisual(k));
      }
      return;
    }
    const seq = ++this.catalogSeq;
    void this.loadPotential(model);
    const draft = this.layoutFile(false);
    const drafted = new Set(this.order.map(sectionOf));
    const result = await api.visuals(
      model,
      draft,
      [...this.selected],
      this.mapping,
      this.viewChoice,
    );
    if (seq !== this.catalogSeq) return;
    this.recommendNext = false;
    this.catalog = result.visuals;
    this.maxVisuals = result.maxVisuals;
    this.maxTables = result.maxTables;
    const tables = reconcileTables(this.order, this.tables, result.tables);
    this.order = tables.order;
    this.tables = [
      ...this.tables.filter((t) => !drafted.has(t.section)),
      ...result.tables,
    ];
    if (tables.dropped)
      tableNote =
        "Removed single tables that are not available for the chosen figures or participants.";
    // The server checked the charts without the added tables, so ask once more.
    if (tables.added)
      return this.loadCatalog(
        recommend,
        (tableNote + " Added tables for the participants you chose.").trim(),
      );
    if (recommend) {
      for (const o of result.visuals)
        if (o.recommended && !this.chart(o.type))
          this.charts = [...this.charts, { type: o.type, title: "", caption: "" }];
    }
    const { charts, dropped } = reconcile(this.charts, result.visuals);
    this.charts = charts;
    this.order = this.order.filter(
      (k) => !isVisual(k) || charts.some((c) => VISUAL + c.type === k),
    );
    for (const c of charts) {
      const o = this.option(c.type);
      if (o) this.order = placeChart(this.order, c.type, o.source);
    }
    this.catalogNote = [
      tableNote,
      dropped.length
        ? "Removed charts that no longer fit the chosen sections, figures or participants."
        : "",
    ]
      .filter(Boolean)
      .join(" ");
    this.cd.markForCheck();
  }

  // ---- Block workspace -------------------------------------------------------
  readonly textKinds = { heading: "Heading", paragraph: "Paragraph" };
  isSection = isSection;
  textBlock(key: string) {
    return isText(key) ? this.texts.find((t) => TEXT + t.id === key) : undefined;
  }
  private readonly verbs: Record<string, string> = {
    line: "draw line chart",
    grouped: "draw grouped bars",
    bars: "draw bar chart",
    timeline: "draw timeline",
    pie: "draw pie chart",
    diagram: "draw diagram",
  };
  /** Every chart the file could support, so the palette can offer one before its table is there. */
  private async loadPotential(model: File) {
    const sections = this.info?.sections ?? [];
    const wanted = JSON.stringify([
      [...this.selected],
      [...this.chosenMetrics],
      this.viewChoice,
    ]);
    if (!sections.length || wanted === this.potentialFor) return;
    this.potentialFor = wanted;
    try {
      const all = await api.visuals(
        model,
        this.layoutFile(false, sections),
        [...this.selected],
        this.mapping,
        this.viewChoice,
      );
      if (wanted === this.potentialFor && model === this.model) this.potential = all.visuals;
    } catch {
      // The palette still lists the charts that fit the tables already in the report.
      if (wanted === this.potentialFor) this.potentialFor = "";
    }
    this.cd.markForCheck();
  }
  get stackBlocks(): StackBlock[] {
    return this.order.map((key): StackBlock => {
      const t = this.textBlock(key);
      if (t)
        return {
          key,
          category: "text",
          verb: "write " + t.kind,
          name: this.textKinds[t.kind],
          text: t.text,
          maxLength: t.kind === "heading" ? 160 : 400,
          invalid: !textBlockValid(t),
        };
      return isVisual(key)
        ? {
            key,
            category: "chart",
            verb: this.verbs[this.option(visualType(key))?.kind ?? ""] || "draw chart",
            name: this.itemName(key),
          }
        : {
            key,
            category: "table",
            verb: "show table",
            name: this.itemName(key),
            tables: this.tableAction(key),
          };
    });
  }
  get paletteBlocks(): PaletteBlock[] {
    const tables = ["actors", ...(this.info?.sections ?? [])].map((key): PaletteBlock => {
      const used = this.hasSection(key);
      return {
        key,
        category: "table",
        verb: "show table",
        name: this.names[key],
        note: used ? "Already in your report" : "",
        disabled: used,
      };
    });
    for (const t of this.missingTables)
      tables.push({
        key: tableItem(t),
        category: "table",
        verb: "show table",
        name: this.tableName(t),
        note: "",
        disabled: false,
      });
    const options = [
      ...this.catalog,
      ...this.potential.filter((p) => !this.option(p.type)),
    ];
    const charts = options.map((o): PaletteBlock => {
      const used = !!this.chart(o.type);
      // Listed for the current tables means it needs nothing more (the diagram needs no table).
      const missing = !this.option(o.type) && !!this.names[o.source];
      return {
        key: VISUAL + o.type,
        category: "chart",
        verb: this.verbs[o.kind] || "draw chart",
        name: o.title,
        note: used
          ? "Already in your report"
          : this.chartLimitReached
            ? "A report can hold " + this.maxVisuals + " charts"
            : missing
              ? this.hasSection(o.source)
                ? "Also adds the other tables of " + this.names[o.source]
                : "Also adds the table " + this.names[o.source]
              : o.recommended && this.option(o.type)
                ? "Suggested"
                : "",
        disabled: used || this.chartLimitReached,
      };
    });
    const full = this.texts.length >= MAX_TEXTS;
    const texts = (["heading", "paragraph"] as const).map((kind): PaletteBlock => ({
      key: "new:" + kind,
      category: "text",
      verb: "write",
      name: kind,
      note: full ? "A report can hold " + MAX_TEXTS + " text blocks" : "",
      disabled: full,
    }));
    return [...tables, ...charts, ...texts];
  }
  setView(view: "blocks" | "list") {
    this.view = view;
    try {
      localStorage.setItem(VIEW_KEY, view);
    } catch {
      // Ignore storage errors in restricted contexts.
    }
  }
  private captureSnapshot(): LayoutSnapshot {
    return structuredClone({
      title: this.title,
      intro: this.intro,
      order: this.order,
      charts: this.charts,
      texts: this.texts,
      diagram: this.diagram,
      chosenMetrics: [...this.chosenMetrics],
      selected: [...this.selected],
    });
  }
  private applySnapshot(snap: LayoutSnapshot, note: string) {
    this.title = snap.title;
    this.intro = snap.intro;
    this.order = [...snap.order];
    this.charts = structuredClone(snap.charts);
    this.texts = structuredClone(snap.texts);
    this.diagram = snap.diagram;
    this.chosenMetrics = new Set(snap.chosenMetrics);
    this.selected = new Set(snap.selected);
    this.keepFocusSelected();
    this.canvasNote = note;
    this.markStale();
    this.refreshCatalog();
  }
  private remember() {
    this.chartEditKey = "";
    this.dismissRemovedNotice();
    this.historyState = pushHistory(this.historyState, this.captureSnapshot());
  }
  get canUndo() {
    return hasUndo(this.historyState);
  }
  get canRedo() {
    return hasRedo(this.historyState);
  }
  undoBlock() {
    this.chartEditKey = "";
    this.dismissRemovedNotice();
    const res = undoHistory(this.historyState, this.captureSnapshot());
    if (!res.snapshot) return;
    this.historyState = res.state;
    this.applySnapshot(res.snapshot, "Last change undone.");
  }
  redoBlock() {
    this.chartEditKey = "";
    this.dismissRemovedNotice();
    const res = redoHistory(this.historyState, this.captureSnapshot());
    if (!res.snapshot) return;
    this.historyState = res.state;
    this.applySnapshot(res.snapshot, "Change redone.");
  }
  addBlock({ key, gap }: { key: string; gap: number }) {
    let added = [key];
    if (key.startsWith("new:")) {
      if (this.texts.length >= MAX_TEXTS) return;
      this.remember();
      const t: TextBlock = {
        id: String(++this.textSeq),
        kind: key === "new:heading" ? "heading" : "paragraph",
        text: "",
      };
      this.texts = [...this.texts, t];
      added = [TEXT + t.id];
    } else if (this.order.includes(key)) {
      return;
    } else if (isVisual(key)) {
      const type = visualType(key);
      const o = this.option(type) ?? this.potential.find((p) => p.type === type);
      if (!o || this.chartLimitReached) return;
      this.remember();
      // A chart draws from a table. If that table is missing, it snaps in just above.
      if (!this.option(type) && this.names[o.source])
        added = [
          ...(this.hasSection(o.source)
            ? this.missingTables.filter((t) => t.section === o.source).map(tableItem)
            : [o.source]),
          key,
        ];
      this.charts = [...this.charts, { type, title: "", caption: "" }];
    } else this.remember();
    this.order = insertBlocks(this.order, added, gap);
    this.canvasNote = this.itemName(added[added.length - 1]) + " added.";
    this.markStale();
    this.refreshCatalog();
  }
  moveBlock(m: { from: number; count: number; gap: number }) {
    const next = moveBlocks(this.order, m.from, m.count, m.gap);
    if (next === this.order) return;
    this.remember();
    const key = this.order[m.from];
    this.order = next;
    this.canvasNote =
      this.itemName(key) + " moved to position " + (next.indexOf(key) + 1) + " of " + next.length + ".";
    this.markStale();
  }
  removeBlocks({ from, count }: { from: number; count: number }) {
    const gone = this.order.slice(from, from + count);
    if (!gone.length) return;
    const label = gone.map((k) => this.itemName(k)).join(", ");
    this.remember();
    this.canvasNote = label + " removed.";
    this.order = this.order.filter((k) => !gone.includes(k));
    this.charts = this.charts.filter((c) => !gone.includes(VISUAL + c.type));
    this.texts = this.texts.filter((t) => !gone.includes(TEXT + t.id));
    this.showRemovedNotice(label);
    this.markStale();
    this.refreshCatalog();
  }
  setBlockText({ key, text }: { key: string; text: string }) {
    this.texts = this.texts.map((t) => (TEXT + t.id === key ? { ...t, text } : t));
    this.markStale();
  }
  visualKey(type: string) {
    return VISUAL + type;
  }
  optionFor(key: string) {
    return this.option(visualType(key));
  }
  get textsValid() {
    return this.texts.every(textBlockValid);
  }
  get titleValid() {
    return !/[<>{}\[\]\r\n]/.test(this.title + this.intro);
  }
  setTitle(value: string) {
    this.title = value;
    this.markStale();
  }
  setIntro(value: string) {
    this.intro = value;
    this.markStale();
  }
  readonly blockHasSettings = (key: string) =>
    isVisual(key) && !!this.option(visualType(key));

  // ---- Report canvas (report page) -------------------------------------------
  private markStale() {
    this.hasEdits = true;
    if (this.step === 3) this.stale = true;
    else this.resetReport();
  }
  moveItem(from: number, to: number) {
    const next = moveItem(this.order, from, to);
    if (next === this.order) return;
    this.remember();
    this.order = next;
    this.canvasNote =
      this.itemName(next[to]) + " moved to position " + (to + 1) + " of " + next.length + ".";
    this.markStale();
  }
  removeItem(key: string) {
    const name = this.itemName(key);
    if (!isText(key) && !isVisual(key) && this.sectionCount <= 1) return;
    this.remember();
    if (isText(key)) {
      this.order = this.order.filter((k) => k !== key);
      this.texts = this.texts.filter((t) => TEXT + t.id !== key);
    } else if (isVisual(key)) {
      this.charts = this.charts.filter((c) => VISUAL + c.type !== key);
      this.order = this.order.filter((k) => k !== key);
    } else {
      this.order = this.order.filter((k) => k !== key);
      this.refreshCatalog();
    }
    this.canvasNote = name + " removed.";
    this.showRemovedNotice(name);
    this.markStale();
  }
  get addable(): { key: string; name: string }[] {
    const sections = [
      ...this.available.map((k) => ({ key: k, name: this.names[k] })),
      ...this.missingTables.map((t) => ({ key: tableItem(t), name: this.tableName(t) })),
    ];
    const charts = this.chartLimitReached
      ? []
      : this.catalog
          .filter((o) => !this.chart(o.type))
          .map((o) => ({ key: VISUAL + o.type, name: o.title + " (" + this.kinds[o.kind] + ")" }));
    return [...sections, ...charts];
  }
  addItem(key: string) {
    if (!key) return;
    if (isVisual(key)) {
      const o = this.option(visualType(key));
      if (!o || this.chartLimitReached) return;
      this.remember();
      this.charts = [...this.charts, { type: o.type, title: "", caption: "" }];
      this.order = [...this.order, key];
    } else {
      this.remember();
      this.order = [...this.order, key];
      this.refreshCatalog();
    }
    this.canvasNote = this.itemName(key) + " added at the end.";
    this.markStale();
  }

  // ---- e3value mode ------------------------------------------------------------
  private get diagramOption() {
    return this.option("diagram") ?? this.potential.find((p) => p.type === "diagram");
  }
  get diagramVersions() {
    return this.diagramOption?.measures ?? [];
  }
  get diagramVersion() {
    return this.chart("diagram")?.measures?.[0] ?? "";
  }
  get selectedIds() {
    return [...this.selected];
  }
  openDrawing() {
    if (!this.editing) this.buildLayout();
    this.drawing = true;
  }
  async closeDrawing(result?: { doc?: E3Doc; version: string }) {
    this.drawing = false;
    if (result) {
      this.remember();
      this.diagram = result.doc;
      if (!this.chart("diagram")) {
        if (this.chartLimitReached) {
          this.canvasNote =
            "Your diagram is kept, but a report can hold " + this.maxVisuals +
            " charts. Remove one, then add the value model diagram.";
          this.markStale();
          return;
        }
        this.charts = [...this.charts, { type: "diagram", title: "", caption: "" }];
        this.order = placeChart(this.order, "diagram", "actors");
      }
      const c = this.chart("diagram");
      if (c && result.version) c.measures = [result.version];
      this.canvasNote = result.doc
        ? "Your e3value diagram is in the report."
        : "The e3value diagram from your file is in the report.";
      this.markStale();
      this.refreshCatalog();
    }
    this.cd.detectChanges();
  }
  resetDiagram() {
    this.remember();
    this.diagram = undefined;
    this.canvasNote = "The report shows the e3value diagram from your file again.";
    this.markStale();
  }
  readonly itemNameBound = (key: string) => this.itemName(key);
  readonly itemKindBound = (key: string) => this.itemKind(key);
  readonly tableNameBound = (t: api.TableOption) => this.tableName(t);
  readonly tableActionBound = (key: string) => this.tableAction(key);
  readonly canMoveSectionBound = (i: number, d: number) => this.canMoveSection(i, d);
  readonly chartBound = (type: string) => this.chart(type);
  async refreshPreview() {
    await this.make();
  }

  layoutFile(withCharts = true, sections?: string[]) {
    const items = sections ?? this.order;
    const filter =
      this.info &&
      items.some((k) => sectionOf(k) === "metrics") &&
      this.chosenMetrics.size &&
      this.chosenMetrics.size !== this.info.measures.length
        ? [...this.chosenMetrics]
        : [];
    const order = withCharts ? items : items.filter(isSection);
    const title = withCharts ? this.title : this.title.trim() || "Report";
    const text = layoutText(
      {
        title,
        intro: this.intro,
        order,
        metrics: filter,
        charts: withCharts ? this.charts : [],
        texts: this.texts,
        diagram: this.diagram,
      },
      this.names,
      this.catalog,
    );
    return new File([text], "my-report.srg", {
      type: "text/plain;charset=utf-8",
    });
  }
  saveLayout() {
    if (!this.layoutValid) return;
    saveFile(this.layoutFile());
    this.hasEdits = false;
    this.statusMessage = "Report design saved.";
  }
  edit() {
    this.setStep(2);
  }
  toggle(id: string) {
    const inDiagram = this.selected.has(id) && this.diagram?.nodes.some((n) => n.id === id);
    if (inDiagram) this.remember();
    if (this.selected.has(id)) this.selected.delete(id);
    else this.selected.add(id);
    if (inDiagram && this.diagram) {
      const left = this.withSelected(this.diagram);
      this.diagram = left.nodes.length ? left : undefined;
      this.canvasNote = this.actorName(id) + " also left your e3value diagram.";
    }
    this.keepFocusSelected();
    this.markStale();
    this.refreshCatalog();
  }
  selectAll() {
    this.selected = new Set(this.info?.actors.map((a) => a.id) ?? []);
    this.keepFocusSelected();
    this.markStale();
    this.refreshCatalog();
  }
  setLocale(value: string) {
    this.locale = value;
    this.markStale();
  }
  setStudioMobileTab(tab: "preview" | "edit") {
    this.studioMobileTab = tab;
    this.cd.detectChanges();
  }
  async make() {
    if (this.editing) await this.flushCatalog();
    if (!this.ready || !this.model) return;
    const model = this.model,
      template = this.editing
        ? this.layoutFile()
        : this.sourceMode
          ? this.sourceFile()
          : this.template!;
    await this.run(
      this.step === 3 ? "Updating preview and PDF…" : "Making report and PDF…",
      async () => {
        const previousStep = this.step;
        const ready = await api.generate(
          model,
          template,
          [...this.selected],
          this.locale,
          this.mapping,
          this.viewChoice,
        );
        const pdfBlob = await api.reportPdf(ready.id);
        this.releaseSnapshot();
        this.pdfUrl = URL.createObjectURL(pdfBlob);
        this.frame = this.sanitizer.bypassSecurityTrustResourceUrl(
          api.reportUrl(ready.id, "html"),
        );
        this.stale = false;
        this.pdfDownloaded = false;
        this.studioMobileTab = "preview";
        this.statusMessage =
          previousStep === 3 ? "Preview and PDF updated." : "";
        if (previousStep !== 3) this.setStep(3);
      },
      "generate",
      () => this.make(),
    );
  }
  save() {
    if (!this.pdfUrl || this.stale) return;
    const link = document.createElement("a");
    link.href = this.pdfUrl;
    const nameSource = this.editing
      ? this.title
      : this.uploadedLayout?.title ||
        this.template?.name?.replace(/\.(srg|txt)$/i, "") ||
        this.info?.name ||
        "";
    link.download = pdfFilename(nameSource);
    document.body.append(link);
    link.click();
    link.remove();
    this.pdfDownloaded = true;
    this.hasEdits = false;
  }
}
bootstrapApplication(Workspace, {
  providers: [provideZonelessChangeDetection()],
}).catch(() => {
  document.body.textContent =
    "The report workspace could not start. Reload the page.";
});
