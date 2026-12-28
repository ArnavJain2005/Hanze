import { Component, EventEmitter, Input, Output } from "@angular/core";
import type { VisualOption } from "../../api";
import type { ReportDesign } from "../../app/workspace-state";
import { visualType } from "../../layout";
import { LIMITS } from "../../limits";
import { SrgIcon } from "../../shared/icons";

/** The settings of one chart: its words, its figures and its participants. */
@Component({
  selector: "srg-chart-settings",
  standalone: true,
  imports: [SrgIcon],
  templateUrl: "./chart-settings.component.html",
})
export class ChartSettings {
  @Input({ required: true }) design!: ReportDesign;
  /** The key of the chart in the report, such as "visual:cash-line". */
  @Input({ required: true }) item = "";
  @Input() busy = false;
  @Output() draw = new EventEmitter<void>();
  readonly limits = LIMITS;

  get option() {
    return this.design.option(visualType(this.item));
  }
  get chart() {
    return this.design.chart(visualType(this.item));
  }
  /** An edited diagram replaces every version in the file. */
  get edited() {
    return this.option?.type === "diagram" && !!this.design.diagram;
  }
  /** Shown while a choice is open, also when only one figure is left to choose. */
  choosesMeasures(o: VisualOption) {
    return !this.edited && (o.measures.length > 1 || (!!o.measures.length && !!this.problem));
  }
  get problem() {
    return this.design.problemOf(visualType(this.item));
  }
  measureLegend(o: VisualOption): string {
    if (o.type === "diagram") return "Model version to show";
    if (o.maxMeasures === 1) return "Measure to show";
    return o.minMeasures > 1
      ? "Measures to show, " + o.minMeasures + " to " + o.maxMeasures
      : "Measures to show, up to " + o.maxMeasures;
  }
  placeholder(o: VisualOption, text: string) {
    return o.kind === "pie" && o.measures.length > 1
      ? "Written from the total you pick below"
      : text;
  }
}
