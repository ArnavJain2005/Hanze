import { Component, EventEmitter, Input, Output } from "@angular/core";
import type { ReportDesign } from "../../app/workspace-state";
import { isSection, isVisual, tableItem, visualType, VISUAL } from "../../layout";
import { CHART_KINDS, SECTION_NAMES } from "../../shared/report-words";
import { SrgIcon } from "../../shared/icons";
import { paletteBlocks, stackBlocks } from "./block-views";
import { BlockWorkspace } from "./blocks";
import { ChartSettings } from "./chart-settings.component";

/**
 * The report editor of step 2 (setup) and step 3 (studio): the Blocks and List views, chart
 * settings and hints about what is missing. Every change goes through the design, so both views
 * and undo always agree.
 */
@Component({
  selector: "srg-report-editor",
  standalone: true,
  imports: [BlockWorkspace, ChartSettings, SrgIcon],
  templateUrl: "./editor.html",
})
export class ReportEditor {
  @Input({ required: true }) design!: ReportDesign;
  @Input({ required: true }) mode: "setup" | "studio" = "setup";
  @Input({ required: true }) view: "blocks" | "list" = "blocks";
  @Input() busy = false;
  @Input() canRun = false;
  /** The charts are being checked against the latest choices. */
  @Input() checking = false;
  @Output() viewChange = new EventEmitter<"blocks" | "list">();
  @Output() run = new EventEmitter<void>();
  @Output() draw = new EventEmitter<void>();

  readonly names = SECTION_NAMES;
  readonly kinds = CHART_KINDS;
  readonly isVisual = isVisual;
  readonly isSection = isSection;
  readonly tableItem = tableItem;
  dragFrom = -1;
  dragOver = -1;
  openListChart = new Set<string>();

  get setup() {
    return this.mode === "setup";
  }
  get stack() {
    return stackBlocks(this.design);
  }
  get palette() {
    return paletteBlocks(this.design);
  }
  readonly hasSettings = (key: string) => isVisual(key) && !!this.design.option(visualType(key));

  visualKey(type: string) {
    return VISUAL + type;
  }
  toggleListSettings(key: string) {
    if (!this.openListChart.delete(key)) this.openListChart.add(key);
  }
  stepSection(index: number, delta: number, event: Event) {
    this.design.moveSection(index, delta);
    this.keepFocus(event);
  }
  stepItem(from: number, to: number, event: Event) {
    this.design.moveItem(from, to);
    this.keepFocus(event);
  }
  /** The row moves with its buttons, so the focus goes back to the button that was used. */
  private keepFocus(event: Event) {
    const button = event.currentTarget as HTMLButtonElement;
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
    if (this.dragFrom >= 0) this.design.moveItem(this.dragFrom, index);
    this.dragEnd();
  }
  dragEnd() {
    this.dragFrom = -1;
    this.dragOver = -1;
  }
}
