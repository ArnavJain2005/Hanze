import {
  Component,
  ChangeDetectorRef,
  OnDestroy,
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

@Component({
  selector: "srg-app",
  standalone: true,
  imports: [FieldMapper],
  templateUrl: "./workspace.html",
})
class Workspace implements OnDestroy {
  private readonly cd = inject(ChangeDetectorRef);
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
  };
  goal = "summary";
  listings: api.Listing[] = [];
  entry = "";
  focus = "";
  rate = "";
  readonly kinds: Record<string, string> = {
    single: "One contract period",
    evaluation: "Several contract periods",
    ledger: "Dated payments only",
  };
  /** Only participants in the report can lead the cash flow sections. */
  get cashViews() {
    return (this.info?.cashViews ?? []).filter((v) =>
      this.selected.has(v.actorId),
    );
  }
  get cashRates() {
    return this.cashViews.find((v) => v.actorId === this.focus)?.rates ?? [];
  }
  actorName(id: string) {
    return this.info?.actors.find((a) => a.id === id)?.name ?? id;
  }
  setFocus(id: string) {
    this.resetReport();
    this.focus = id;
    this.rate = ""; // rates differ per participant, so start at the own rate
  }
  setRate(key: string) {
    this.resetReport();
    this.rate = key;
  }
  private keepFocusSelected() {
    if (!this.cashViews.some((v) => v.actorId === this.focus))
      this.setFocus(this.cashViews[0]?.actorId ?? "");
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
    this.resetReport();
    this.step = 1;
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
    this.resetReport();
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
    this.step = 2;
  }
  async changeReading() {
    const f = this.model;
    if (!f) return;
    await this.run("Opening the fields…", async () => {
      this.groups = await api.fields(f);
      this.step = 1;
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
        this.step = 2;
        return;
      }
      this.mapping = structuredClone(mapping);
      this.accept(info, f);
    });
  }
  async editSource() {
    const f = this.template;
    if (!f) return;
    await this.run("Opening template…", async () => {
      if (f.size > 16384) throw new Error("Choose a template under 16 KiB.");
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
  }
  private pdfUrl?: string;
  frame?: SafeResourceUrl;
  selected = new Set<string>();
  locale = "en-GB";
  step = 1;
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
      (key) => !this.order.includes(key),
    );
  }
  get layoutValid() {
    return (
      (!this.order.includes("metrics") || !!this.chosenMetrics.size) &&
      !/[<>{}\[\]\r\n]/.test(this.intro) &&
      this.order.length > 0 &&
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

  busy = "";
  error = "";
  ngOnDestroy() {
    this.releaseSnapshot();
  }
  private releaseSnapshot() {
    if (this.pdfUrl) URL.revokeObjectURL(this.pdfUrl);
    this.pdfUrl = undefined;
  }
  private resetReport() {
    this.releaseSnapshot();
    this.frame = undefined;
    if (this.step === 3) this.step = 2;
    this.error = "";
  }
  private async run(label: string, work: () => Promise<void>) {
    if (this.busy) return;
    this.busy = label;
    this.error = "";
    this.cd.markForCheck();
    try {
      await work();
    } catch (e) {
      if (e instanceof api.RequestError && e.status === 410) this.resetReport();
      this.error =
        e instanceof Error ? e.message : "The request failed. Try again.";
    } finally {
      this.busy = "";
      this.cd.markForCheck();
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
    await this.run("Checking model…", async () => {
      this.resetReport();
      this.listings = [];
      this.entry = "";
      if (/\.zip$/i.test(f.name)) {
        this.listings = await api.catalogue(f);
        this.model = f;
        this.groups = [];
        this.mapping = undefined;
        this.info = undefined;
        this.step = 1;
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
        this.step = 1;
      }
    });
  }
  async uploadTemplate(e: Event) {
    const file = this.file(e);
    if (!file) return;
    await this.run("Opening layout…", async () => {
      this.resetReport();
      this.template = file;
      this.editing = false;
      this.sourceMode = false;
      this.uploadedLayout = undefined;
      if (file.size <= 16384)
        this.uploadedLayout = this.readVisualLayout(await file.text());
    });
  }
  // Recognise the builder's own plain-text layout without dropping custom text.
  private readVisualLayout(text: string) {
    const lines = text
      .replace(/\r\n/g, "\n")
      .trim()
      .split("\n")
      .filter((line) => line.trim().length > 0);
    const metrics: string[] = [];
    const selectable = this.info?.measures.map((m) => m.key) || [];
    let i = 0;
    while (lines[i]?.startsWith("!metric ")) {
      const key = lines[i++].slice(8);
      if (!selectable.includes(key) || metrics.includes(key)) return;
      metrics.push(key);
    }
    if (!lines[i]?.startsWith("# ")) return;
    const title = lines[i++].slice(2);
    if (lines[i++] !== "${modelName} · ${period}") return;
    const intro = lines[i] && !lines[i].startsWith("## ") ? lines[i++] : "";
    if (
      !title.trim() ||
      title.length > 160 ||
      intro.length > 200 ||
      /[<>{}\[\]]/.test(title + intro)
    )
      return;
    const order: string[] = [];
    const allowed = ["actors", ...(this.info?.sections || [])];
    while (i < lines.length) {
      const heading = lines[i++],
        match = /^\{\{> ([a-z]+)\}\}$/.exec(lines[i++] || "");
      if (
        !match ||
        !allowed.includes(match[1]) ||
        heading !== "## " + this.names[match[1]] ||
        order.includes(match[1])
      )
        return;
      order.push(match[1]);
    }
    if (!order.length || (metrics.length && !order.includes("metrics"))) return;
    return {
      title,
      intro,
      order,
      metrics: metrics.length ? metrics : selectable,
    };
  }
  editVisual() {
    const layout = this.uploadedLayout;
    if (!layout) return;
    this.title = layout.title;
    this.intro = layout.intro;
    this.order = [...layout.order];
    this.chosenMetrics = new Set(layout.metrics);
    this.goal = "custom";
    this.editing = true;
    this.sourceMode = false;
  }
  // One click: use every section, figure and participant the file offers.
  autoMake() {
    const sections = this.info?.sections ?? [];
    this.order = this.allSections.filter(
      (k) => k === "actors" || sections.includes(k),
    );
    this.chosenMetrics = new Set(this.info?.measures.map((m) => m.key) ?? []);
    this.selected = new Set(this.info?.actors.map((a) => a.id) ?? []);
    this.goal = "custom";
    this.editing = true;
    this.sourceMode = false;
    this.resetReport();
    this.make();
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
    if (!this.order.length) {
      this.order = [
        this.info?.sections.find((k) =>
          ["npv", "metrics", "period", "indicators", "statement"].includes(k),
        ) ?? "actors",
      ];
    }
  }
  move(index: number, delta: number) {
    const other = index + delta;
    if (other < 0 || other >= this.order.length) return;
    [this.order[index], this.order[other]] = [
      this.order[other],
      this.order[index],
    ];
    this.resetReport();
  }
  layoutFile() {
    const filter =
      this.info &&
      this.order.includes("metrics") &&
      this.chosenMetrics.size !== this.info.measures.length
        ? [...this.chosenMetrics].map((k) => "!metric " + k)
        : [];
    const lines = [
      ...filter,
      "# " + this.title.trim(),
      "${modelName} · ${period}",
      this.intro.trim(),
      ...this.order.flatMap((k) => ["## " + this.names[k], "{{> " + k + "}}"]),
    ];
    return new File([lines.join("\n") + "\n"], "my-report.srg", {
      type: "text/plain;charset=utf-8",
    });
  }
  saveLayout() {
    if (!this.layoutValid) return;
    saveFile(this.layoutFile());
  }
  edit() {
    this.step = 2;
    this.resetReport();
  }
  toggle(id: string) {
    this.resetReport();
    if (this.selected.has(id)) this.selected.delete(id);
    else this.selected.add(id);
    this.keepFocusSelected();
  }
  selectAll() {
    this.resetReport();
    this.selected = new Set(this.info?.actors.map((a) => a.id) ?? []);
    this.keepFocusSelected();
  }
  setLocale(value: string) {
    this.resetReport();
    this.locale = value;
  }
  async make() {
    if (!this.ready || !this.model) return;
    const model = this.model,
      template = this.editing
        ? this.layoutFile()
        : this.sourceMode
          ? this.sourceFile()
          : this.template!;
    await this.run("Generating HTML and PDF…", async () => {
      this.resetReport();
      const ready = await api.generate(
        model,
        template,
        [...this.selected],
        this.locale,
        this.mapping,
        { entry: this.entry, focus: this.focus, rate: this.rate },
      );
      this.pdfUrl = URL.createObjectURL(await api.reportPdf(ready.id));
      this.frame = this.sanitizer.bypassSecurityTrustResourceUrl(
        api.reportUrl(ready.id, "html"),
      );
      this.step = 3;
    });
  }
  save() {
    if (!this.pdfUrl) return;
    const link = document.createElement("a");
    link.href = this.pdfUrl;
    link.download = "smart-report.pdf";
    document.body.append(link);
    link.click();
    link.remove();
  }
}
bootstrapApplication(Workspace, {
  providers: [provideZonelessChangeDetection()],
}).catch(() => {
  document.body.textContent =
    "The report workspace could not start. Reload the page.";
});
