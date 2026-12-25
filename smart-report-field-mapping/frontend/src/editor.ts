import {
  Component,
  EventEmitter,
  Input,
  Output,
  TemplateRef,
} from "@angular/core";
import { NgTemplateOutlet } from "@angular/common";
import { BlockWorkspace, PaletteBlock, StackBlock } from "./blocks";
import { SrgIcon } from "./icons";
import * as api from "./api";
import { ChartChoice, isSection, isVisual, tableItem, VISUAL } from "./layout";

/**
 * Shared report editor used in both Step 2 (setup) and Step 3 (report studio).
 * Renders the Blocks/List switcher, the block workspace or list view, chart
 * settings and inline validation hints.
 */
@Component({
  selector: "srg-report-editor",
  standalone: true,
  imports: [BlockWorkspace, NgTemplateOutlet, SrgIcon],
  templateUrl: "./editor.html",
})
export class ReportEditor {
  @Input({ required: true }) mode: "setup" | "studio" = "setup";
  @Input({ required: true }) view: "blocks" | "list" = "blocks";
  @Input({ required: true }) stackBlocks: StackBlock[] = [];
  @Input({ required: true }) paletteBlocks: PaletteBlock[] = [];
  @Input({ required: true }) order: string[] = [];
  @Input({ required: true }) title = "";
  @Input({ required: true }) intro = "";
  @Input() busy = false;
  @Input() canRun = false;
  @Input() canUndo = false;
  @Input() canRedo = false;
  @Input() showBlockUndo = true;
  @Input() showHatTitle = true;
  @Input() collapsiblePalette = false;
  @Input() sectionCount = 0;
  @Input() textsValid = true;
  @Input() titleValid = true;
  @Input() chartsValid = true;
  @Input() layoutValid = true;
  @Input() catalogNote = "";
  @Input() canvasNote = "";
  @Input() catalog: api.VisualOption[] = [];
  @Input() maxVisuals = 6;
  @Input() chartLimitReached = false;
  @Input() available: string[] = [];
  @Input() missingTables: api.TableOption[] = [];
  @Input() addable: { key: string; name: string }[] = [];
  @Input() names: Record<string, string> = {};
  @Input() kinds: Record<string, string> = {};
  @Input() chartSettings?: TemplateRef<{ $implicit: string }>;
  @Input() hasSettings: (key: string) => boolean = () => false;
  @Input() itemNameFn: (key: string) => string = (k) => k;
  @Input() itemKindFn: (key: string) => string = () => "";
  @Input() tableNameFn: (t: api.TableOption) => string = (t) => t.title;
  @Input() tableActionFn: (key: string) => "split" | "join" | undefined = () => undefined;
  @Input() canMoveSectionFn: (index: number, delta: number) => boolean = () => false;
  @Input() chartFn: (type: string) => ChartChoice | undefined = () => undefined;

  @Output() viewChange = new EventEmitter<"blocks" | "list">();
  @Output() titleChange = new EventEmitter<string>();
  @Output() introChange = new EventEmitter<string>();
  @Output() addBlock = new EventEmitter<{ key: string; gap: number }>();
  @Output() moveBlock = new EventEmitter<{ from: number; count: number; gap: number }>();
  @Output() removeBlocks = new EventEmitter<{ from: number; count: number }>();
  @Output() textChange = new EventEmitter<{ key: string; text: string }>();
  @Output() toggleTables = new EventEmitter<string>();
  @Output() undo = new EventEmitter<void>();
  @Output() redo = new EventEmitter<void>();
  @Output() run = new EventEmitter<void>();
  @Output() moveSection = new EventEmitter<{ index: number; delta: number }>();
  @Output() addSection = new EventEmitter<string>();
  @Output() removeSection = new EventEmitter<string>();
  @Output() toggleChart = new EventEmitter<api.VisualOption>();
  @Output() moveCanvasItem = new EventEmitter<{ from: number; to: number }>();
  @Output() removeCanvasItem = new EventEmitter<string>();
  @Output() addCanvasItem = new EventEmitter<string>();

  isVisual = isVisual;
  isSection = isSection;
  tableItem = tableItem;
  dragFrom = -1;
  dragOver = -1;
  openListChart = new Set<string>();

  visualKey(type: string) {
    return VISUAL + type;
  }
  toggleListSettings(key: string) {
    if (!this.openListChart.delete(key)) this.openListChart.add(key);
  }
  stepSetupSection(index: number, delta: number, event: Event) {
    const button = event.currentTarget as HTMLButtonElement;
    this.moveSection.emit({ index, delta });
    setTimeout(() => {
      const twin = button.parentElement?.querySelector<HTMLButtonElement>("button:enabled");
      (button.disabled ? twin : button)?.focus();
    });
  }
  stepCanvasItem(from: number, to: number, event: Event) {
    const button = event.currentTarget as HTMLButtonElement;
    this.moveCanvasItem.emit({ from, to });
    setTimeout(() => {
      const twin = button.parentElement?.querySelector<HTMLButtonElement>("button:enabled");
      (button.disabled ? twin : button)?.focus();
    });
  }
  dragStart(index: number, event: DragEvent) {
    this.dragFrom = index;
    event.dataTransfer?.setData("text/plain", String(index));
    if (event.dataTransfer) event.dataTransfer.effectAllowed = "move";
  }
  dragEnter(index: number, event: DragEvent) {
    if (this.dragFrom < 0) return;
    event.preventDefault();
    this.dragOver = index;
  }
  drop(index: number, event: DragEvent) {
    event.preventDefault();
    if (this.dragFrom >= 0) this.moveCanvasItem.emit({ from: this.dragFrom, to: index });
    this.dragEnd();
  }
  dragEnd() {
    this.dragFrom = -1;
    this.dragOver = -1;
  }
}
