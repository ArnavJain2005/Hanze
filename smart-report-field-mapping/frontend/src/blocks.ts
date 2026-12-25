import {
  ChangeDetectorRef,
  Component,
  ElementRef,
  EventEmitter,
  Input,
  OnDestroy,
  Output,
  TemplateRef,
  inject,
} from "@angular/core";
import { NgTemplateOutlet } from "@angular/common";
import { blocksThatTravel, nearestGap } from "./layout";
import { SrgIcon } from "./icons";

export type BlockCategory = "table" | "chart" | "text";
/** A block in the report stack. */
export interface StackBlock {
  key: string;
  category: BlockCategory;
  /** The words before the name, such as "show table". */
  verb: string;
  name: string;
  /** Author text, for text blocks only. */
  text?: string;
  maxLength?: number;
  invalid?: boolean;
  /** "split" when the section holds several tables, "join" on one table of a split section. */
  tables?: "split" | "join";
}
/** A block the user can still add. */
export interface PaletteBlock {
  key: string;
  category: BlockCategory;
  verb: string;
  name: string;
  note: string;
  disabled: boolean;
}
interface Drag {
  /** Index in the stack, or -1 for a block from the palette. */
  from: number;
  count: number;
  key: string;
  category: BlockCategory;
  label: string;
  startX: number;
  startY: number;
  pointer: number;
  /** False until the pointer has moved far enough to be a drag, not a click. */
  active: boolean;
  /** Page positions measured when the drag starts, so the gap marker cannot shift them. */
  middles: number[];
}

/**
 * A Scratch-style workspace: a palette of coloured blocks and one stack that is the
 * report. It only reports what the user did; the workspace owns the layout.
 * Pointer events cover mouse, pen and touch. Every drag also has a button.
 */
@Component({
  selector: "srg-blocks",
  standalone: true,
  imports: [NgTemplateOutlet, SrgIcon],
  templateUrl: "./blocks.html",
})
export class BlockWorkspace implements OnDestroy {
  private readonly cd = inject(ChangeDetectorRef);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  @Input({ required: true }) stack: StackBlock[] = [];
  @Input({ required: true }) palette: PaletteBlock[] = [];
  @Input() title = "";
  @Input() intro = "";
  @Input() busy = false;
  @Input() canRun = false;
  @Input() canUndo = false;
  @Input() canRedo = false;
  @Input() showUndo = true;
  @Input() showHatTitle = true;
  @Input() collapsiblePalette = false;
  @Input() note = "";
  /** Settings shown inside a block; the context is the block's key. */
  @Input() settings?: TemplateRef<{ $implicit: string }>;
  @Input() hasSettings: (key: string) => boolean = () => false;
  @Output() titleChange = new EventEmitter<string>();
  @Output() introChange = new EventEmitter<string>();
  @Output() add = new EventEmitter<{ key: string; gap: number }>();
  @Output() move = new EventEmitter<{ from: number; count: number; gap: number }>();
  @Output() remove = new EventEmitter<{ from: number; count: number }>();
  @Output() text = new EventEmitter<{ key: string; text: string }>();
  /** Split a section into its tables, or join them again. */
  @Output() tables = new EventEmitter<string>();
  @Output() undo = new EventEmitter<void>();
  @Output() redo = new EventEmitter<void>();
  @Output() run = new EventEmitter<void>();

  readonly categories: { id: BlockCategory; name: string }[] = [
    { id: "table", name: "Tables" },
    { id: "chart", name: "Charts" },
    { id: "text", name: "Text" },
  ];
  open = new Set<string>();
  paletteOpen = false;
  showUsed = false;
  drag?: Drag;
  gap = -1;
  overPalette = false;
  private suppressClick = false;
  private scrollHost: HTMLElement | null = null;
  private startScrollY = 0;
  private startHostScrollTop = 0;

  ngOnDestroy() {
    this.stopListening();
  }
  get paletteVisible(): boolean {
    return !this.collapsiblePalette || this.paletteOpen;
  }
  get availableCount(): number {
    return this.palette.filter((b) => !b.disabled).length;
  }
  get usedBlocks(): PaletteBlock[] {
    return this.palette.filter((b) => b.disabled && b.note === "Already in your report");
  }
  togglePalette() {
    this.paletteOpen = !this.paletteOpen;
  }
  inCategory(id: BlockCategory) {
    return this.palette.filter(
      (b) => b.category === id && !(b.disabled && b.note === "Already in your report"),
    );
  }
  jump(id: string, list: HTMLElement) {
    const group = list.querySelector<HTMLElement>('[data-group="' + id + '"]');
    if (group) list.scrollTop = group.offsetTop - list.offsetTop;
  }
  toggle(key: string) {
    if (!this.open.delete(key)) this.open.add(key);
  }
  addFromPalette(b: PaletteBlock) {
    if (this.suppressClick || this.busy) return;
    this.add.emit({ key: b.key, gap: this.stack.length });
  }
  /** One place up (-1) or down (1), keeping focus on the button that was used. */
  step(index: number, delta: number, event: Event) {
    const button = event.currentTarget as HTMLButtonElement;
    this.move.emit({ from: index, count: 1, gap: delta < 0 ? index - 1 : index + 2 });
    setTimeout(() => {
      const twin = button.parentElement?.querySelector<HTMLButtonElement>("button:enabled");
      (button.disabled ? twin : button)?.focus();
    });
  }
  lifted(index: number) {
    const d = this.drag;
    return !!d?.active && d.from >= 0 && index >= d.from && index < d.from + d.count;
  }

  // ---- Dragging ----------------------------------------------------------------
  grab(event: PointerEvent, b: StackBlock | PaletteBlock, from: number) {
    if (this.busy || this.drag || event.button !== 0 || !event.isPrimary) return;
    const target = event.target as HTMLElement;
    if (from >= 0 && target.closest("input,button,select,textarea,label,.block-settings")) return;
    // A finger on the block body scrolls the page; the grip starts a drag.
    if (event.pointerType === "touch" && !target.closest(".grip")) return;
    if (from >= 0) event.preventDefault();
    this.drag = {
      from,
      count: from < 0 ? 1 : blocksThatTravel(this.stack.map((s) => s.key), from),
      key: b.key,
      category: b.category,
      label: b.verb + " " + (("text" in b && b.text) || b.name),
      startX: event.clientX,
      startY: event.clientY,
      pointer: event.pointerId,
      active: false,
      middles: [],
    };
    window.addEventListener("pointermove", this.onMove);
    window.addEventListener("pointerup", this.onUp);
    window.addEventListener("pointercancel", this.onCancel);
    window.addEventListener("keydown", this.onKey, true);
  }
  private stopListening() {
    window.removeEventListener("pointermove", this.onMove);
    window.removeEventListener("pointerup", this.onUp);
    window.removeEventListener("pointercancel", this.onCancel);
    window.removeEventListener("keydown", this.onKey, true);
  }
  private find(selector: string) {
    return this.host.nativeElement.querySelector<HTMLElement>(selector);
  }
  private static inside(el: HTMLElement | null, x: number, y: number) {
    const r = el?.getBoundingClientRect();
    return !!r && x >= r.left && x <= r.right && y >= r.top && y <= r.bottom;
  }
  private readonly onMove = (e: PointerEvent) => {
    const d = this.drag;
    if (!d || e.pointerId !== d.pointer) return;
    if (!d.active) {
      if (Math.hypot(e.clientX - d.startX, e.clientY - d.startY) < 5) return;
      d.active = true;
      this.scrollHost = this.host.nativeElement.closest<HTMLElement>(".studio-pane-edit");
      this.startScrollY = window.scrollY;
      this.startHostScrollTop = this.scrollHost?.scrollTop ?? 0;
      d.middles = Array.from(
        this.host.nativeElement.querySelectorAll<HTMLElement>("[data-stack-block]"),
      ).map((el) => {
        const r = el.getBoundingClientRect();
        return r.top + r.height / 2;
      });
    }
    const edge = 56;
    if (this.scrollHost) {
      const hr = this.scrollHost.getBoundingClientRect();
      if (e.clientY < hr.top + edge) this.scrollHost.scrollTop -= 14;
      else if (e.clientY > hr.bottom - edge) this.scrollHost.scrollTop += 14;
    }
    if (e.clientY < edge) window.scrollBy(0, -14);
    else if (e.clientY > window.innerHeight - edge) window.scrollBy(0, 14);
    this.overPalette =
      d.from >= 0 &&
      (BlockWorkspace.inside(this.find(".block-palette"), e.clientX, e.clientY) ||
        BlockWorkspace.inside(this.find(".drop-trash"), e.clientX, e.clientY));
    const scrollDelta =
      (window.scrollY - this.startScrollY) +
      ((this.scrollHost?.scrollTop ?? 0) - this.startHostScrollTop);
    this.gap = BlockWorkspace.inside(this.find(".block-stage"), e.clientX, e.clientY)
      ? nearestGap(d.middles, e.clientY + scrollDelta)
      : -1;
    this.cd.detectChanges();
    const ghost = this.find(".block-ghost");
    if (ghost)
      ghost.style.transform =
        "translate(" + (e.clientX + 10) + "px," + (e.clientY - 18) + "px)";
  };
  private readonly onUp = (e: PointerEvent) => {
    const d = this.drag;
    if (!d || e.pointerId !== d.pointer) return;
    const { gap, overPalette } = this;
    this.endDrag();
    if (!d.active) return;
    // The browser may still send a click for this pointer; it is not a palette click.
    this.suppressClick = true;
    setTimeout(() => (this.suppressClick = false));
    if (overPalette) this.remove.emit({ from: d.from, count: d.count });
    else if (gap >= 0 && d.from < 0) this.add.emit({ key: d.key, gap });
    else if (gap >= 0) this.move.emit({ from: d.from, count: d.count, gap });
  };
  private readonly onCancel = () => this.endDrag();
  private readonly onKey = (e: KeyboardEvent) => {
    if (e.key === "Escape") this.endDrag();
  };
  private endDrag() {
    this.stopListening();
    this.drag = undefined;
    this.scrollHost = null;
    this.gap = -1;
    this.overPalette = false;
    this.cd.markForCheck();
  }
}
