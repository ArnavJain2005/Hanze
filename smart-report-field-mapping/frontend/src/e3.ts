import {
  AfterViewInit,
  ChangeDetectorRef,
  Component,
  ElementRef,
  EventEmitter,
  Input,
  OnDestroy,
  Output,
  ViewChild,
  inject,
} from "@angular/core";
import * as api from "./api";
import { Mapping } from "./mapping";
import { SrgIcon } from "./icons";
import * as e3 from "./e3doc";
import {
  HistoryState,
  canRedo,
  canUndo,
  createHistory,
  pushHistory,
  redoHistory,
  undoHistory,
} from "./history";

interface Drag {
  mode: "move" | "size" | "link";
  id: string;
  from: { x: number; y: number };
  box: api.Bounds;
  before: e3.E3Doc;
  moved: boolean;
}

/**
 * The e3value mode: the value model of the file as an editable drawing. The server
 * draws every state, so the screen shows exactly what the report will print. It
 * changes the drawing only; no figure in the report depends on it.
 */
@Component({
  selector: "srg-e3-mode",
  standalone: true,
  imports: [SrgIcon],
  templateUrl: "./e3.html",
})
export class E3Mode implements AfterViewInit, OnDestroy {
  private readonly cd = inject(ChangeDetectorRef);
  @Input({ required: true }) model!: File;
  @Input() actors: string[] = [];
  @Input() mapping?: Mapping;
  @Input() entry = "";
  /** The model variants of a result over several contract periods. */
  @Input() versions: { key: string; label: string }[] = [];
  @Input() version = "";
  /** The diagram the report already uses, when the author changed it before. */
  @Input() initial?: e3.E3Doc;
  @Output() use = new EventEmitter<{ doc?: e3.E3Doc; version: string }>();
  @Output() cancel = new EventEmitter<void>();
  @ViewChild("dialog") private dialog!: ElementRef<HTMLDialogElement>;
  @ViewChild("canvas") private canvas?: ElementRef<SVGSVGElement>;

  doc?: e3.E3Doc;
  view?: api.DiagramView;
  frame: api.Bounds = { x: 0, y: 0, w: 1120, h: 600 };
  selected = "";
  linking = "";
  pointer?: { x: number; y: number };
  zoom = 1;
  note = "";
  problem = "";
  asking = false;
  private history: HistoryState<e3.E3Doc> = createHistory(100);
  private start?: e3.E3Doc;
  private fromFile = true;
  private editKey = "";
  private drag?: Drag;
  private drawing = false;
  private again = false;
  private closed = false;

  ngAfterViewInit() {
    this.dialog.nativeElement.showModal();
    void this.open(this.initial);
  }
  ngOnDestroy() {
    this.closed = true;
  }

  // ---- Opening, drawing and history -------------------------------------------
  /** Shows a saved diagram, or the one in the file. */
  private async open(doc?: e3.E3Doc, keepHistory = false) {
    this.problem = "";
    try {
      const view = doc
        ? await api.scene(doc)
        : await api.diagram(this.model, this.actors, this.mapping, this.entry, this.version);
      if (this.closed) return;
      if (keepHistory) this.remember();
      this.doc = view.diagram;
      this.fromFile = !doc;
      if (!keepHistory) this.start = this.doc;
      this.show(view);
      this.selected = "";
      this.fit();
    } catch (e) {
      this.problem = this.reason(e);
    }
    this.cd.detectChanges();
  }
  private reason(e: unknown) {
    return e instanceof Error ? e.message : "The diagram could not be drawn.";
  }
  private show(view: api.DiagramView) {
    this.view = view;
    // The canvas stays still under a moving part and only grows afterwards.
    if (!this.drag) this.frame = view.bounds;
  }
  /** Draws the newest state. While one request runs, later changes wait and merge. */
  private async redraw() {
    this.again = true;
    if (this.drawing) return;
    this.drawing = true;
    while (this.again && this.doc && !this.closed) {
      this.again = false;
      const doc = this.doc;
      if (!e3.docValid(doc)) {
        this.problem = "Give every part a name without the signs < > { }.";
        break;
      }
      try {
        const view = await api.scene(doc);
        this.problem = "";
        this.doc = e3.adopt(this.doc, view.diagram);
        this.show(view);
      } catch (e) {
        this.problem = this.reason(e);
      }
      this.cd.detectChanges();
    }
    this.drawing = false;
    this.cd.detectChanges();
  }
  private remember(doc = this.doc) {
    if (doc) this.history = pushHistory(this.history, doc);
  }
  /** One undo step per change; typing in one field counts as one change. */
  private commit(doc: e3.E3Doc, note = "", key = "") {
    if (!key || key !== this.editKey) this.remember();
    this.editKey = key;
    this.doc = doc;
    this.fromFile = false;
    this.note = note;
    this.asking = false;
    void this.redraw();
  }
  get canUndo() {
    return canUndo(this.history);
  }
  get canRedo() {
    return canRedo(this.history);
  }
  step(back: boolean) {
    if (!this.doc) return;
    const res = back
      ? undoHistory(this.history, this.doc)
      : redoHistory(this.history, this.doc);
    if (!res.snapshot) return;
    this.history = res.state;
    this.doc = res.snapshot;
    this.fromFile = false;
    this.editKey = "";
    this.linking = "";
    if (!this.exists(this.selected)) this.selected = "";
    this.note = back ? "Last change undone." : "Change redone.";
    void this.redraw();
  }
  async reset() {
    await this.open(undefined, true);
    if (!this.problem) this.note = "The diagram from your file is back.";
    this.cd.detectChanges();
  }
  async setVersion(key: string) {
    this.version = key;
    await this.reset();
  }
  tidy() {
    if (this.doc) this.commit(e3.unplaced(this.doc), "Everything is arranged again.");
  }
  get dirty() {
    return this.doc !== this.start && this.canUndo;
  }
  get ready() {
    return !!this.doc && !!this.view && !this.problem && !this.drawing;
  }
  finish() {
    if (!this.ready) return;
    // An untouched diagram of the file needs no copy in the layout.
    this.use.emit({ doc: this.fromFile ? undefined : this.doc, version: this.version });
  }
  leave() {
    if (this.dirty && !this.asking) this.asking = true;
    else this.cancel.emit();
  }
  onEscape(e: Event) {
    e.preventDefault();
    if (this.linking) this.linking = "";
    else if (this.asking) this.asking = false;
    else this.leave();
  }
  onKey(e: KeyboardEvent) {
    const typing = !!(e.target as HTMLElement).closest("input, select, textarea");
    const key = e.key.toLowerCase();
    if ((e.ctrlKey || e.metaKey) && (key === "z" || key === "y") && !typing) {
      e.preventDefault();
      this.step(key === "z" && !e.shiftKey);
    } else if (!typing && (e.key === "Delete" || e.key === "Backspace") && this.selected) {
      e.preventDefault();
      this.remove();
    }
  }
  /** Arrow keys on the drawing move the selected participant. */
  onArrow(e: KeyboardEvent) {
    const by = { ArrowLeft: [-1, 0], ArrowRight: [1, 0], ArrowUp: [0, -1], ArrowDown: [0, 1] }[e.key];
    const n = this.doc && this.selected ? e3.node(this.doc, this.selected) : undefined;
    if (!by || !this.doc || !n || !e3.isTop(n)) return;
    e.preventDefault();
    const size = e.shiftKey ? 40 : 10;
    const to = e3.move(this.doc, n.id, (n.x ?? 0) + by[0] * size, (n.y ?? 0) + by[1] * size);
    this.commit(to, "", "move:" + n.id);
  }

  // ---- Selecting and naming ---------------------------------------------------
  private exists(id: string) {
    return !!this.doc && [...this.doc.nodes, ...this.doc.exchanges, ...this.doc.elements].some((p) => p.id === id);
  }
  select(id: string) {
    this.editKey = "";
    if (this.linking) {
      const from = this.linking;
      if (id) this.join(from, id);
      else this.linking = "";
      return;
    }
    this.selected = this.exists(id) ? id : "";
  }
  get node() {
    return this.doc?.nodes.find((n) => n.id === this.selected);
  }
  get exchange() {
    return this.doc?.exchanges.find((e) => e.id === this.selected);
  }
  get mark() {
    return this.doc?.elements.find((m) => m.id === this.selected);
  }
  get participants() {
    return this.doc?.nodes.filter(e3.isTop) ?? [];
  }
  activities(id: string) {
    return this.doc?.nodes.filter((n) => n.parent === id) ?? [];
  }
  marks(id: string) {
    return this.doc?.elements.filter((m) => m.parent === id) ?? [];
  }
  isTop = e3.isTop;
  nameValid = e3.nameValid;
  markNameValid = e3.markNameValid;
  maxFlows = e3.MAX_FLOWS;
  nameOf(id: string): string {
    const n = this.doc && e3.node(this.doc, id);
    if (!n || e3.isTop(n)) return n?.name ?? "";
    return n.name + " (" + this.nameOf(n.parent ?? "") + ")";
  }
  exchangeName(x: e3.E3Exchange) {
    return this.nameOf(x.from) + " ↔ " + this.nameOf(x.to);
  }
  markName(m: e3.E3Element) {
    return m.name || (m.kind === "need" ? "Customer need" : "Boundary element");
  }

  // ---- Changing ---------------------------------------------------------------
  private added(res: { doc: e3.E3Doc; id: string } | undefined, note: string) {
    if (!res) return;
    this.commit(res.doc, note);
    this.selected = res.id;
    setTimeout(() => {
      const field = this.dialog?.nativeElement.querySelector<HTMLInputElement>(".e3-inspector input");
      field?.focus();
      field?.select();
    });
  }
  addParticipant(kind: "actor" | "segment") {
    if (this.doc)
      this.added(e3.addParticipant(this.doc, kind), "Added. Drag it to its place and connect it.");
  }
  /** Where a new activity goes: into the participant that is selected now. */
  get target() {
    return this.doc && this.node ? e3.holder(this.doc, this.selected) : "";
  }
  addActivity() {
    if (this.doc && this.target)
      this.added(e3.addActivity(this.doc, this.target), "Value activity added.");
  }
  addMark(kind: "need" | "boundary") {
    if (this.doc && this.node)
      this.added(
        e3.addMark(this.doc, kind, this.selected),
        (kind === "need" ? "Customer need" : "Boundary element") + " added.",
      );
  }
  startLink() {
    if (this.node) this.linking = this.linking ? "" : this.selected;
  }
  partners(id: string) {
    const d = this.doc;
    return d ? d.nodes.filter((n) => e3.canConnect(d, id, n.id)) : [];
  }
  join(from: string, to: string) {
    this.linking = "";
    if (!this.doc) return;
    const res = e3.connect(this.doc, from, to);
    if (res) this.added(res, "Value exchange added. Name what each side gives.");
    else this.note = "Choose another participant or activity as the partner.";
  }
  rename(value: string) {
    if (this.doc) this.commit(e3.editNode(this.doc, this.selected, { name: value }), "", "name:" + this.selected);
  }
  setRole(value: string) {
    if (this.doc) this.commit(e3.editNode(this.doc, this.selected, { role: value }), "", "role:" + this.selected);
  }
  setKind(kind: string) {
    if (this.doc) this.commit(e3.editNode(this.doc, this.selected, { kind: kind as e3.NodeKind }));
  }
  renameMark(value: string) {
    if (this.doc) this.commit(e3.editMark(this.doc, this.selected, value), "", "name:" + this.selected);
  }
  setEnd(side: "from" | "to", id: string) {
    const x = this.exchange;
    if (this.doc && x) this.commit(e3.editExchange(this.doc, x.id, { [side]: id }));
  }
  /** The parts one end may move to without joining a participant to itself. */
  endChoices(x: e3.E3Exchange, side: "from" | "to") {
    const d = this.doc;
    const other = side === "from" ? x.to : x.from;
    return d ? d.nodes.filter((n) => e3.canConnect(d, n.id, other)) : [];
  }
  setFlow(i: number, change: Partial<e3.E3Flow>) {
    const key = change.label === undefined ? "" : "flow:" + this.selected + ":" + i;
    if (this.doc) this.commit(e3.editFlow(this.doc, this.selected, i, change), "", key);
  }
  addFlow() {
    const x = this.exchange;
    if (this.doc && x && x.flows.length < e3.MAX_FLOWS)
      this.commit(
        e3.editExchange(this.doc, x.id, {
          flows: [...x.flows, { label: "New value object", back: false, money: false }],
        }),
      );
  }
  removeFlow(i: number) {
    const x = this.exchange;
    if (this.doc && x && x.flows.length > 1)
      this.commit(e3.editExchange(this.doc, x.id, { flows: x.flows.filter((_, k) => k !== i) }));
  }
  /** e3value expects something in return, so a one-way exchange gets a hint. */
  oneWay(x: e3.E3Exchange) {
    return x.flows.every((f) => f.back) || x.flows.every((f) => !f.back);
  }
  remove() {
    if (!this.doc || !this.selected) return;
    if (this.node && e3.isTop(this.node) && this.participants.length === 1) {
      this.note = "A diagram needs at least one participant.";
      return;
    }
    this.commit(e3.remove(this.doc, this.selected), "Removed. Use Undo to bring it back.");
    this.selected = "";
  }
  pathEnds(end: string) {
    return this.doc ? e3.pathEnds(this.doc, end) : [];
  }
  linked(a: string, b: string) {
    return !!this.doc && e3.linked(this.doc, a, b);
  }
  toggleLink(a: string, b: string) {
    if (this.doc) this.commit(e3.toggleLink(this.doc, a, b));
  }
  endName(end: string) {
    const [id, side] = end.split(":");
    const x = this.doc?.exchanges.find((e) => e.id === id);
    if (!x) return "";
    return x.flows[0].label + " with " + this.nameOf(side === "from" ? x.to : x.from);
  }

  // ---- Drawing on screen ------------------------------------------------------
  part(id: string) {
    return this.view?.parts[id];
  }
  points(p: number[]) {
    let out = "";
    for (let i = 0; i < p.length; i += 2) out += p[i] + "," + p[i + 1] + " ";
    return out;
  }
  textLeft(i: api.SceneItem) {
    return i.anchor === "end" ? i.p[0] - i.p[2] : i.anchor === "start" ? i.p[0] : i.p[0] - i.p[2] / 2;
  }
  get viewBox() {
    const f = this.frame;
    return [f.x, f.y, f.w, f.h].join(" ");
  }
  fit() {
    this.zoom = 1;
  }
  zoomBy(k: number) {
    this.zoom = Math.max(0.5, Math.min(3, Math.round(this.zoom * k * 10) / 10));
  }
  private at(e: PointerEvent) {
    const svg = this.canvas!.nativeElement;
    const p = new DOMPoint(e.clientX, e.clientY).matrixTransform(svg.getScreenCTM()!.inverse());
    return { x: p.x, y: p.y };
  }
  private idUnder(e: PointerEvent) {
    const hit = document.elementFromPoint(e.clientX, e.clientY);
    return hit?.closest("[data-id]")?.getAttribute("data-id") ?? "";
  }
  onDown(e: PointerEvent, mode?: "size" | "link") {
    if (e.button !== 0 || !this.doc) return;
    const id = mode ? this.selected : this.idUnder(e);
    (this.canvas!.nativeElement as SVGSVGElement).focus({ preventScroll: true });
    if (mode) e.stopPropagation();
    if (!mode && (this.linking || !id)) {
      this.select(id);
      return;
    }
    if (!mode) this.select(id);
    const holder = mode === "link" ? id : e3.holder(this.doc, id);
    const box = this.part(holder);
    if (!box || !this.exists(id)) return;
    e.preventDefault();
    this.canvas!.nativeElement.setPointerCapture(e.pointerId);
    this.drag = { mode: mode ?? "move", id: holder, from: this.at(e), box, before: this.doc, moved: false };
  }
  onMove(e: PointerEvent) {
    if (this.linking) this.pointer = this.at(e);
    const d = this.drag;
    if (!d || !this.doc) return;
    const p = this.at(e);
    const dx = p.x - d.from.x;
    const dy = p.y - d.from.y;
    if (!d.moved && Math.hypot(dx, dy) < 4) return;
    if (!d.moved) {
      d.moved = true;
      if (d.mode === "link") this.linking = d.id;
      else this.remember(d.before);
    }
    if (d.mode === "link") {
      this.pointer = p;
      return;
    }
    // Snap to a light grid so that boxes line up.
    const snap = (v: number) => Math.round(v / 5) * 5;
    this.doc =
      d.mode === "move"
        ? e3.move(this.doc, d.id, snap(d.box.x + dx), snap(d.box.y + dy))
        : e3.resize(this.doc, d.id, snap(d.box.w + dx), snap(d.box.h + dy));
    this.fromFile = false;
    this.editKey = "";
    void this.redraw();
  }
  onUp(e: PointerEvent) {
    const d = this.drag;
    this.drag = undefined;
    if (!d) return;
    if (d.mode === "link") {
      // A plain press on the handle waits for a second press on the partner.
      if (!d.moved) this.linking = d.id;
      else {
        const to = this.idUnder(e);
        if (to && to !== d.id) this.join(d.id, this.exists(to) && !e3.node(this.doc!, to) ? e3.holder(this.doc!, to) : to);
        else this.linking = "";
      }
    } else if (d.moved) void this.redraw();
  }
  onLost() {
    if (!this.drag) return;
    this.drag = undefined;
    this.linking = "";
  }
}
