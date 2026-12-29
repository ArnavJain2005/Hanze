import {
  ChangeDetectorRef,
  Component,
  ElementRef,
  OnDestroy,
  OnInit,
  inject,
} from "@angular/core";
import { DomSanitizer, SafeResourceUrl } from "@angular/platform-browser";
import * as api from "../api";
import { E3Doc, compareParticipants } from "../e3doc";
import {
  ErrorContext,
  FriendlyError,
  formatError,
  validateModelFile,
  validateTemplateFile,
} from "../errors";
import { E3Mode } from "../features/diagram/e3";
import { FieldMapper } from "../features/mapping/mapper";
import { ReportEditor } from "../features/report-editor/editor";
import { pdfFilename } from "../filename";
import { Layout, parseLayout, unknownSettings } from "../layout";
import { LIMITS, useLimits } from "../limits";
import type { Group, Mapping } from "../mapping";
import { OpenedFile, openModel } from "../services/model-upload.service";
import { ReportGenerationService } from "../services/report-generation.service";
import { VisualCatalogService } from "../services/visual-catalog.service";
import { EXAMPLES, Example } from "../shared/examples";
import { SrgIcon } from "../shared/icons";
import { LatestRequest } from "../shared/latest";
import { SECTION_NAMES } from "../shared/report-words";
import { groupListings } from "../shared/results";
import { saveFile, saveLink } from "../shared/save-file";
import { CatalogCheck, ReportDesign } from "./workspace-state";

type Step = 1 | 2 | 3;
type View = "blocks" | "list";

/** The file on the first screen: chosen, but not in the workspace yet. */
interface PendingFile {
  file: File;
  listings: api.Listing[];
  groups: Group[];
}
/** Something the author has to agree to before it happens. */
interface Question {
  /** Read out by a screen reader when the title alone does not say what is asked. */
  name?: string;
  title: string;
  detail: string;
  yes: string;
  no: string;
  onYes: () => void;
  onNo?: () => void;
}

const VIEW_KEY = "srg.view";
const REPLACING = "Confirm replacing your design";
const NOTICE_TIME = 10_000;
/** Above this many results, a search field helps to find one. */
const SEARCH_FROM = 8;

function loadSavedView(): View {
  try {
    return localStorage.getItem(VIEW_KEY) === "list" ? "list" : "blocks";
  } catch {
    return "blocks";
  }
}

/**
 * The three steps on screen: the file, the setup and the report. It connects the design, the
 * requests and the browser. The rules for a design are in {@link ReportDesign}.
 */
@Component({
  selector: "srg-app",
  standalone: true,
  imports: [E3Mode, ReportEditor, FieldMapper, SrgIcon],
  templateUrl: "./workspace.component.html",
})
export class Workspace implements OnInit, OnDestroy {
  private readonly cd = inject(ChangeDetectorRef);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly sanitizer = inject(DomSanitizer);

  readonly examples = EXAMPLES;
  readonly design = new ReportDesign({
    changed: (check) => this.designChanged(check),
    removed: (label) => this.showRemovedNotice(label),
  });
  readonly report = new ReportGenerationService({
    generate: (r, signal) =>
      api.generate(r.model, r.template, [...r.actors], r.locale, r.mapping, r.view, signal),
    pdf: (id, signal) => api.reportPdf(id, signal),
  });
  readonly catalog = new VisualCatalogService({
    draft: () => (this.design.checkable ? this.question(this.design.draftText()) : undefined),
    everything: () => {
      const sections = this.design.info?.sections ?? [];
      return sections.length && this.design.checkable
        ? this.question(this.design.draftText(sections))
        : undefined;
    },
    apply: (answer, recommend) => this.design.applyCatalog(answer, recommend),
    applyEverything: (options) => (this.design.potential = options),
    empty: () => this.design.clearCatalog(),
    failed: (e) => (this.design.catalogNote = formatError(e, "general").summary),
    changed: () => this.cd.markForCheck(),
  });
  private readonly opening = new LatestRequest();

  // The file in the workspace.
  model?: File;
  mapping?: Mapping;
  entry = "";
  listings: api.Listing[] = [];
  planNotes: string[] = [];
  private mappingUnsaved = false;
  // The file on the first screen.
  pending?: PendingFile;
  listingFilter = "";
  isDraggingFile = false;
  private dragDepth = 0;
  // A saved design that is used as it is, or edited as text.
  template?: File;
  uploadedLayout?: Layout;
  layoutNote = "";
  sourceMode = false;
  sourceText = "";
  private sourceUnsaved = false;

  step: Step = 1;
  view: View = loadSavedView();
  studioTab: "preview" | "edit" = "preview";
  drawing = false;
  busy = "";
  cancellable = false;
  statusMessage = "";
  removedNotice = "";
  private removedTimer?: ReturnType<typeof setTimeout>;
  private expiryTimer?: ReturnType<typeof setTimeout>;
  asking?: Question;
  error?: FriendlyError;
  lastRetry?: () => Promise<void>;
  frame?: SafeResourceUrl;

  // ---- Start and end ---------------------------------------------------------------
  ngOnInit() {
    window.addEventListener("beforeunload", this.onBeforeUnload);
    window.addEventListener("keydown", this.onKeyDown);
    // The page starts with its own copy of the limits, so a failure here needs no message.
    api.limits().then(useLimits, () => undefined);
  }
  ngOnDestroy() {
    window.removeEventListener("beforeunload", this.onBeforeUnload);
    window.removeEventListener("keydown", this.onKeyDown);
    clearTimeout(this.removedTimer);
    clearTimeout(this.expiryTimer);
    this.catalog.reset();
    this.opening.cancel();
    this.report.clear();
  }
  private readonly onBeforeUnload = (e: BeforeUnloadEvent) => {
    if (!this.hasUnsavedWork) return;
    e.preventDefault();
    e.returnValue = "";
  };
  private readonly onKeyDown = (e: KeyboardEvent) => {
    // The e3value editor has an undo of its own.
    if (!this.design.editing || this.busy || this.drawing || this.asking || this.step === 1) return;
    if (!(e.ctrlKey || e.metaKey) || e.altKey) return;
    const target = e.target as HTMLElement | null;
    if (target?.closest("input, textarea, select, [contenteditable='true']")) return;
    const key = e.key.toLowerCase();
    const back = key === "z" && !e.shiftKey;
    if (!back && key !== "y" && key !== "z") return;
    if (!(back ? this.design.canUndo : this.design.canRedo)) return;
    e.preventDefault();
    if (back) this.design.undo();
    else this.design.redo();
    this.cd.detectChanges();
  };

  // ---- What is saved and what is current ----------------------------------------------
  /** Changes to the design, or to its text, that are only in this page. */
  get unsavedDesign(): boolean {
    return this.design.editing ? this.design.unsaved : this.sourceUnsaved;
  }
  get hasUnsavedWork(): boolean {
    return (
      !!this.model &&
      (this.unsavedDesign || this.mappingUnsaved || (!!this.report.current && !this.report.downloaded))
    );
  }
  /** The report on screen shows an older state of the design. */
  get stale(): boolean {
    return !!this.report.current && !this.report.shows(this.design.revision);
  }
  get problem(): string {
    if (!this.model) return "Upload a data file first.";
    if (!this.design.selected.size) return "Select at least one participant.";
    if (this.design.editing) return this.design.problem;
    return this.template ? "" : "Choose a design or pick sections.";
  }
  get ready(): boolean {
    return !this.problem;
  }
  private question(text: string) {
    const { model, mapping } = this;
    const actors = this.design.selectedIds;
    const view = { ...this.design.view, entry: this.entry };
    const template = this.layoutFile(text);
    return {
      key: JSON.stringify([actors, view, text]),
      ask: (signal: AbortSignal) =>
        api.visuals(model!, template, actors, mapping, view, signal),
    };
  }
  private designChanged(check: CatalogCheck) {
    this.dismissRemovedNotice();
    this.statusMessage = "";
    if (check !== "none") this.catalog.refresh(check === "recommend");
    this.cd.markForCheck();
  }

  // ---- Steps, messages and questions ------------------------------------------------------
  canReachStep(target: Step): boolean {
    if (target === this.step || this.busy) return false;
    if (target === 1) return true;
    return target === 2 ? !!this.design.info : !!this.report.current;
  }
  goToStep(target: Step) {
    if (!this.canReachStep(target)) return;
    this.error = undefined;
    this.pending =
      target === 1 && this.model && this.listings.length
        ? { file: this.model, listings: this.listings, groups: [] }
        : undefined;
    this.listingFilter = "";
    this.setStep(target);
  }
  private setStep(next: Step) {
    this.step = next;
    this.cd.detectChanges();
    this.focus("main h1");
  }
  private focus(selector: string) {
    this.cd.detectChanges();
    queueMicrotask(() =>
      this.host.nativeElement.querySelector<HTMLElement>(selector)?.focus({ preventScroll: false }),
    );
  }
  private ask(question: Question) {
    this.asking = question;
    this.focus(".confirm-banner button");
  }
  answer(yes: boolean) {
    const q = this.asking;
    this.asking = undefined;
    if (yes) q?.onYes();
    else q?.onNo?.();
    this.cd.detectChanges();
    if (!this.busy && !this.error) this.focus("main h1");
  }
  /** Runs an action that throws away unsaved work, after asking. */
  private replaceWork(detail: string, action: () => void) {
    if (!this.unsavedDesign) return action();
    this.ask({
      title: "Your report design is not saved. Replace it?",
      detail,
      name: REPLACING,
      yes: "Replace my design",
      no: "Keep my design",
      onYes: action,
    });
  }
  private showRemovedNotice(label: string) {
    this.dismissRemovedNotice();
    this.removedNotice = label + " removed.";
    this.removedTimer = setTimeout(() => {
      this.removedNotice = "";
      this.cd.markForCheck();
    }, NOTICE_TIME);
  }
  dismissRemovedNotice() {
    clearTimeout(this.removedTimer);
    this.removedNotice = "";
  }
  private fail(error: FriendlyError, retry?: () => Promise<void>) {
    this.error = error;
    this.lastRetry = error.retryable ? retry : undefined;
    this.focus(".error-card");
  }
  clearError() {
    this.error = undefined;
    this.lastRetry = undefined;
  }
  async retryLast() {
    if (this.lastRetry && !this.busy) await this.lastRetry();
  }
  /** One longer action at a time. The workspace stays as it was when the action fails. */
  private async run(
    label: string,
    work: () => Promise<void>,
    context: ErrorContext = "general",
    retry?: () => Promise<void>,
  ) {
    if (this.busy) return;
    this.busy = label;
    this.asking = undefined;
    this.clearError();
    this.statusMessage = "";
    this.cd.detectChanges();
    let failure: { error: unknown } | undefined;
    try {
      await work();
    } catch (error) {
      failure = { error };
    }
    this.busy = "";
    this.cancellable = false;
    if (failure) this.fail(formatError(failure.error, context), retry);
    this.cd.detectChanges();
  }

  // ---- Step 1: the data file ------------------------------------------------------------------
  get showListingFilter(): boolean {
    return (this.pending?.listings.length ?? 0) > SEARCH_FROM;
  }
  get listingGroups() {
    return groupListings(this.pending?.listings ?? [], this.listingFilter);
  }
  get listingCount(): number {
    return this.listingGroups.reduce((n, g) => n + g.items.length, 0);
  }
  private chosenFile(event: Event): File | undefined {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    input.value = "";
    return file;
  }
  async uploadModel(e: Event) {
    const f = this.chosenFile(e);
    if (f) await this.loadModelFile(f);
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
    const f = e.dataTransfer?.files?.[0];
    if (f && !this.busy) await this.loadModelFile(f);
  }
  async loadExample(ex: Example) {
    await this.run(
      "Opening example: " + ex.title + "…",
      async () => {
        const res = await fetch(ex.url, { cache: "no-store" });
        if (!res.ok)
          throw new api.RequestError(
            res.status,
            "Could not load the bundled example file.",
            "EXAMPLE_UNAVAILABLE",
          );
        await this.openFile(new File([await res.blob()], ex.filename, { type: ex.mime }));
      },
      "upload",
      () => this.loadExample(ex),
    );
  }
  async loadModelFile(f: File) {
    const invalid = validateModelFile(f);
    if (invalid) return this.fail(invalid);
    await this.run(
      "Checking your file…",
      () => this.openFile(f),
      "upload",
      () => this.loadModelFile(f),
    );
  }
  /** Reads a new file. The one in the workspace stays until the new one is ready to use. */
  private async openFile(f: File) {
    const result = await this.opening.run((signal) => openModel(api, f, signal));
    if (result.current) this.showOpened(result.value);
  }
  private showOpened(opened: OpenedFile) {
    if (opened.kind === "ready") {
      this.offer(() => this.accept(opened.info, opened.file));
      return;
    }
    this.listingFilter = "";
    this.pending = {
      file: opened.file,
      listings: opened.kind === "results" ? opened.listings : [],
      groups: opened.kind === "fields" ? opened.groups : [],
    };
    this.setStep(1);
  }
  /** Puts a file that was read without errors in the workspace, unless that loses work. */
  private offer(accept: () => void) {
    this.replaceWork(
      "The new file starts with an empty design. Save this design first if you want to use it again.",
      accept,
    );
  }
  async openEntry(entry: string) {
    const from = this.pending;
    if (!from) return;
    await this.run(
      "Opening the result…",
      async () => {
        const info = await api.inspect(from.file, undefined, entry);
        this.offer(() => this.accept(info, from.file, { entry, listings: from.listings }));
      },
      "upload",
      () => this.openEntry(entry),
    );
  }
  private accept(
    info: api.Inspection,
    file: File,
    from: { entry?: string; listings?: api.Listing[]; mapping?: Mapping } = {},
  ) {
    this.catalog.reset();
    this.dropReport();
    this.model = file;
    this.entry = from.entry ?? "";
    this.listings = from.listings ?? [];
    this.mapping = structuredClone(from.mapping ?? info.mapping);
    this.mappingUnsaved = !!from.mapping;
    this.planNotes = info.notes ?? [];
    this.pending = undefined;
    this.closeTemplate();
    this.design.open(info);
    this.dismissRemovedNotice();
    this.statusMessage = "";
    this.setStep(2);
  }
  async changeReading() {
    const f = this.model;
    if (!f) return;
    await this.run("Opening the fields…", async () => {
      this.pending = { file: f, listings: [], groups: await api.fields(f) };
      this.setStep(1);
    });
  }
  /** The choices to start the mapper with: those in use, when the same file is open. */
  get currentMapping(): Mapping | undefined {
    return this.pending?.file === this.model ? this.mapping : undefined;
  }
  mappingSaved(mapping: Mapping) {
    if (JSON.stringify(mapping) === JSON.stringify(this.mapping)) this.mappingUnsaved = false;
    this.savedMapping = JSON.stringify(mapping);
  }
  private savedMapping = "";
  async confirmFields(mapping: Mapping) {
    const from = this.pending;
    if (!from) return;
    await this.run(
      "Checking mapped values…",
      async () => {
        const info = await api.inspect(from.file, mapping);
        if (from.file === this.model && JSON.stringify(mapping) === JSON.stringify(this.mapping)) {
          this.pending = undefined;
          this.setStep(2);
          return;
        }
        this.offer(() => {
          this.accept(info, from.file, { mapping });
          this.mappingUnsaved = this.savedMapping !== JSON.stringify(mapping);
        });
      },
      "general",
      () => this.confirmFields(mapping),
    );
  }

  // ---- Saved designs and their text ----------------------------------------------------------
  private closeTemplate() {
    this.template = undefined;
    this.uploadedLayout = undefined;
    this.layoutNote = "";
    this.sourceMode = false;
    this.sourceText = "";
    this.sourceUnsaved = false;
  }
  async uploadTemplate(e: Event) {
    const file = this.chosenFile(e);
    if (!file) return;
    const invalid = validateTemplateFile(file);
    if (invalid) return this.fail(invalid);
    await this.run(
      "Opening saved design…",
      async () => {
        const text = await readUtf8(file);
        this.replaceWork("The saved design takes the place of the one on screen.", () => {
          this.closeTemplate();
          this.template = file;
          this.sourceText = text;
          this.readSource();
          this.catalog.reset();
          this.design.close();
          this.statusMessage = "Saved design loaded.";
        });
      },
      "template",
    );
  }
  /** Recognises a design that this editor can show, without dropping custom text. */
  private readSource() {
    const info = this.design.info;
    this.uploadedLayout = parseLayout(
      this.sourceText,
      ["actors", ...(info?.sections ?? [])],
      SECTION_NAMES,
      info?.measures.map((m) => m.key) ?? [],
    );
    const unknown = unknownSettings(this.sourceText);
    this.layoutNote = this.uploadedLayout
      ? ""
      : unknown.length
        ? "This design uses chart settings that the screen editor does not know (" +
          unknown.join(", ") +
          "). They stay in the design when you edit it as text."
        : "This design has parts that the screen editor cannot show. You can use it as it is, or edit it as text.";
  }
  setSource(text: string) {
    this.sourceText = text;
    this.sourceUnsaved = true;
    this.readSource();
    this.design.touch("none", false);
  }
  private sourceFile() {
    return this.layoutFile(this.sourceText, this.template?.name);
  }
  saveSource() {
    saveFile(this.sourceFile());
    this.sourceUnsaved = false;
  }
  editVisual() {
    const layout = this.uploadedLayout;
    if (!layout) return;
    this.design.openLayout(layout, this.sourceUnsaved);
    this.sourceMode = false;
    this.sourceUnsaved = false;
    if (layout.diagram) this.placeSavedDiagram(layout.diagram);
  }
  /** A saved diagram belongs to one file. Another file may use the same IDs for other parties. */
  private placeSavedDiagram(saved: E3Doc) {
    const match = compareParticipants(saved, this.design.info?.actors ?? []);
    if (match === "same") {
      this.design.adoptDiagram(saved);
    } else if (match === "different") {
      this.design.canvasNote =
        "This design holds an e3value diagram of another file, so yours is shown.";
    } else {
      this.ask({
        title: "Was the e3value diagram in this design drawn for this file?",
        detail:
          "Its participants have other names than those in your file. The report shows the diagram from your file unless you choose the saved one.",
        yes: "Use the saved diagram",
        no: "Use the one from my file",
        onYes: () => this.design.adoptDiagram(saved),
      });
    }
  }
  buildLayout() {
    this.replaceWork("The new design does not use the text you changed.", () => {
      this.closeTemplate();
      this.design.start();
    });
  }
  private layoutFile(text: string, name = "my-report.srg") {
    return new File([text], name, { type: "text/plain;charset=utf-8" });
  }
  saveLayout() {
    if (this.design.problem) return;
    saveFile(this.layoutFile(this.design.text()));
    this.design.markSaved();
    this.statusMessage = "Report design saved.";
  }
  setView(view: View) {
    this.view = view;
    try {
      localStorage.setItem(VIEW_KEY, view);
    } catch {
      // Ignore storage errors in restricted contexts.
    }
    // The other view is there before anyone can type, so no text goes into a field that is leaving.
    this.cd.detectChanges();
  }

  // ---- e3value mode -----------------------------------------------------------------------------
  openDrawing() {
    if (!this.design.editing) this.buildLayout();
    if (this.asking) return;
    this.drawing = true;
  }
  closeDrawing(result?: { doc?: E3Doc; version: string }) {
    this.drawing = false;
    if (result) this.design.useDiagram(result.doc, result.version);
    this.cd.detectChanges();
  }

  // ---- Making the report ----------------------------------------------------------------------------
  requestAutoMake() {
    if (this.busy) return;
    const back = this.design.leftOut;
    if (!this.unsavedDesign && !back.length) return void this.autoMake();
    const names = back.slice(0, 5).join(", ") + (back.length > 5 ? " and " + (back.length - 5) + " more" : "");
    this.ask({
      title: this.unsavedDesign
        ? "Replace your current design with the full default report?"
        : "Include everything in the full report?",
      detail: [
        this.design.unsaved
          ? "Your current sections, text blocks and chart settings will be saved to Undo so you can bring them back in one click."
          : this.sourceUnsaved
            ? "The design text you changed is not saved."
            : "",
        back.length ? "The full report also shows what you left out: " + names + "." : "",
      ]
        .filter(Boolean)
        .join(" "),
      name: REPLACING,
      yes: "Replace and make report",
      no: this.unsavedDesign ? "Keep my edits" : "Keep my choices",
      onYes: () => void this.autoMake(),
    });
  }
  /**
   * One click: every section, figure and participant of the file, with the charts the server
   * recommends. The design in use comes back when this fails or is cancelled.
   */
  async autoMake() {
    if (this.busy) return;
    const { template, uploadedLayout, layoutNote, sourceMode, sourceText, sourceUnsaved } = this;
    const before = this.design.backup();
    await this.run(
      "Choosing charts…",
      async () => {
        let made = false;
        try {
          this.design.fillWithEverything();
          this.sourceMode = false;
          await this.catalog.checkNow(true);
          this.busy = "Making report and PDF…";
          this.cd.detectChanges();
          made = await this.generate();
        } finally {
          if (!made) {
            this.design.restore(before);
            Object.assign(this, { template, uploadedLayout, layoutNote, sourceMode, sourceText, sourceUnsaved });
          }
        }
        // Nothing in this design is the author's own work yet.
        if (made) {
          this.closeTemplate();
          this.design.markSaved();
        } else this.statusMessage = "Stopped. Your design is unchanged.";
      },
      "generate",
      () => this.autoMake(),
    );
  }
  async make() {
    if (this.busy) return;
    await this.run(
      this.step === 3 ? "Updating preview and PDF…" : "Making report and PDF…",
      async () => {
        if (this.design.editing) await this.catalog.settle();
        if (this.ready) await this.generate();
      },
      "generate",
      () => this.make(),
    );
  }
  cancel() {
    this.report.cancel();
  }
  /** Makes the report from the choices of this moment. False when it was cancelled. */
  private async generate(): Promise<boolean> {
    const { design } = this;
    const fromText = design.editing ? undefined : this.sourceUnsaved || this.sourceMode;
    const template = design.editing
      ? this.layoutFile(design.text())
      : fromText
        ? this.sourceFile()
        : this.template!;
    const title = design.editing
      ? design.title
      : this.uploadedLayout?.title || template.name.replace(/\.(srg|txt)$/i, "") || design.info?.name;
    this.cancellable = true;
    this.cd.detectChanges();
    const made = await this.report.make({
      model: this.model!,
      template,
      actors: design.selectedIds,
      locale: design.locale,
      mapping: structuredClone(this.mapping),
      view: { ...design.view, entry: this.entry },
      revision: design.revision,
      filename: pdfFilename(title ?? ""),
    });
    this.cancellable = false;
    if (!made) {
      this.statusMessage = "Stopped. Your design is unchanged.";
      return false;
    }
    this.frame = this.sanitizer.bypassSecurityTrustResourceUrl(
      api.reportUrl(this.report.current!.id, "html"),
    );
    this.watchExpiry();
    this.studioTab = "preview";
    if (this.step === 3) this.statusMessage = "Preview and PDF updated.";
    else this.setStep(3);
    return true;
  }
  /** The server forgets a preview after a while, so the screen says so in time. */
  private watchExpiry() {
    clearTimeout(this.expiryTimer);
    const left = this.report.current!.expiresAt - Date.now();
    if (left > 0) this.expiryTimer = setTimeout(() => this.cd.markForCheck(), left + 100);
  }
  private dropReport() {
    clearTimeout(this.expiryTimer);
    this.report.clear();
    this.frame = undefined;
  }
  save() {
    const report = this.report.current;
    if (!report || this.stale) return;
    saveLink(report.pdfUrl, report.filename);
    this.report.downloaded = true;
  }
  setStudioTab(tab: "preview" | "edit") {
    this.studioTab = tab;
  }
  readonly modelMegabytes = Math.round(LIMITS.modelBytes / 1024 / 1024);
}

async function readUtf8(file: File): Promise<string> {
  try {
    return new TextDecoder("utf-8", { fatal: true }).decode(await file.arrayBuffer());
  } catch {
    throw new api.RequestError(422, "This design is not a UTF-8 text file.", "INVALID_INPUT");
  }
}
