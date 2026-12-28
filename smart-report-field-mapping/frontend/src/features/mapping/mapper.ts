import {
  ChangeDetectorRef,
  Component,
  ElementRef,
  inject,
  EventEmitter,
  Input,
  OnChanges,
  Output,
} from "@angular/core";
import { LIMITS } from "../../limits";
import {
  COLUMNS,
  EACH_ROW,
  Field,
  Group,
  KEY,
  MATRIX_VALUE,
  MAX_MEASURES,
  Mapping,
  Measure,
  Role,
  WHOLE,
  commonFields,
  describeField,
  groupLabel,
  isMatrix,
  newMeasure,
  participantFields,
  plainName,
  readMapping,
  suggest,
  unitFieldFor,
  unitFields,
  withRole,
  withUnit,
} from "../../mapping";
import { SrgIcon } from "../../shared/icons";
import { saveFile } from "../../shared/save-file";

export interface MissingField {
  id: string;
  label: string;
}

@Component({
  selector: "srg-mapper",
  standalone: true,
  imports: [SrgIcon],
  templateUrl: "./mapper.html",
})
export class FieldMapper implements OnChanges {
  private readonly cd = inject(ChangeDetectorRef);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  @Input({ required: true }) groups: Group[] = [];
  @Input({ required: true }) filename = "";
  @Input() initial?: Mapping;
  @Input() busy = false;
  @Output() confirm = new EventEmitter<Mapping>();
  @Output() saved = new EventEmitter<Mapping>();
  group!: Group;
  map!: Mapping;
  message = "";

  problem = "";

  ngOnChanges(changes: Record<string, unknown>) {
    if (!this.groups.length || !(changes["groups"] || changes["initial"])) return;
    // Choices for another file, or for rows that this file does not have, are no start.
    const known = this.groups.some((g) => g.path === this.initial?.collection);
    this.choose(known ? this.initial!.collection : this.groups[0].path);
    if (known) this.map = structuredClone(this.initial!);
  }
  readonly whole = WHOLE;
  readonly eachRow = EACH_ROW;
  readonly columns = COLUMNS;
  get fields() {
    return commonFields(this.group);
  }
  /** Who a row can describe. */
  get participants() {
    return participantFields(this.group);
  }
  /** Columns with words, for the name of a participant or a figure. */
  get words() {
    return this.fields.filter((f) => !f.vector && !f.numeric);
  }
  get periodOptions() {
    return [...this.fields].sort((a, b) => Number(b.periodLike) - Number(a.periodLike));
  }
  get hasKeys() {
    return this.fields.some((f) => f.key === KEY);
  }
  get matrix() {
    return isMatrix(this.map);
  }
  get unitOptions() {
    return unitFields(this.fields);
  }
  get sparse() {
    return this.group.fields.filter((f) => f.present > 0 && f.present < this.group.count);
  }
  name(key: string) {
    if (key === MATRIX_VALUE && this.matrix) return "The numbers in the columns";
    return key ? plainName(key) : "None";
  }
  rows(group: Group) {
    return groupLabel(group.path) + " · " + group.count + " rows";
  }
  get numbers() {
    if (this.matrix) return [];
    const { owner, name, period, dimension } = this.map;
    return this.fields.filter(
      (f) =>
        f.numeric && f.key.startsWith("/") && ![owner, name, period, dimension].includes(f.key),
    );
  }
  get canAdd() {
    return this.map.measures.length < MAX_MEASURES;
  }
  setRole(role: Role, field: string) {
    this.map = withRole(this.map, role, field);
  }
  setMeasure(index: number, change: Partial<Measure>) {
    const measures = this.map.measures.map((m, i) => (i === index ? withUnit(m, change) : m));
    this.map = { ...this.map, measures };
  }
  removeMeasure(index: number) {
    this.map = { ...this.map, measures: this.map.measures.filter((_, i) => i !== index) };
  }
  /** The author has to name a unit that the file does not state. */
  unitMissing(m: Measure) {
    return !m.unitField && !m.unit.trim();
  }
  /** 0.08 can mean 8% or 0.08%. The author has to look when the example leaves it open. */
  scaleOpen(m: Measure) {
    const sample = Number(this.group.fields.find((f) => f.key === m.field)?.sample);
    return m.unit === "%" && sample !== 0 && Math.abs(sample) <= 1;
  }
  get missingItems(): MissingField[] {
    if (!this.map) return [];
    const items: MissingField[] = [];
    if (!this.map.title.trim()) {
      items.push({ id: "mapper-title", label: "Report name" });
    }
    if (!this.map.owner) {
      items.push({ id: "mapper-owner", label: "Who or what each row describes" });
    }
    if (!this.map.measures.length && !this.matrix) {
      items.push({ id: "mapper-add-figure", label: "At least one figure" });
    } else {
      this.map.measures.forEach((m, i) => {
        const display = m.label.trim() || this.name(m.field);
        if (!m.label.trim()) {
          items.push({ id: "mapper-label-" + i, label: this.name(m.field) + " (name)" });
        }
        if (this.unitMissing(m)) {
          items.push({ id: "mapper-unit-" + i, label: display + " (unit)" });
        }
      });
    }
    return items;
  }
  get valid() {
    return this.missingItems.length === 0;
  }
  focusField(id: string) {
    const el = this.host.nativeElement.querySelector<HTMLElement>("#" + id);
    if (!el) return;
    el.scrollIntoView({ behavior: "smooth", block: "center" });
    el.focus();
  }
  choose(path: string) {
    this.group = this.groups.find((g) => g.path === path) || this.groups[0];
    this.map = suggest(
      this.group,
      this.filename.replace(/\.(json|zip)$/i, "").slice(0, 100) || "Mapped report",
    );
    this.message = "";
    this.problem = "";
  }
  describe(f: Field) {
    return describeField(f.key, f.sample);
  }
  add(path: string) {
    const f = this.group.fields.find((x) => x.key === path);
    if (!f || !this.canAdd || this.map.measures.some((m) => m.field === path)) return;
    const unit = unitFieldFor(this.fields);
    const added = newMeasure(f, unit === path ? "" : unit);
    this.map = { ...this.map, measures: [...this.map.measures, added] };
  }
  get remaining() {
    return this.numbers.filter((f) => !this.map.measures.some((m) => m.field === f.key));
  }
  save() {
    const text = JSON.stringify(this.map, null, 2);
    if (text.length > LIMITS.mappingCharacters) {
      this.problem = "These choices are too large to save. Remove a figure or shorten a name.";
      return;
    }
    saveFile(new File([text], "report-fields.mapping.json", { type: "application/json" }));
    this.saved.emit(this.map);
  }
  async load(event: Event) {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    input.value = "";
    if (!file) return;
    const groups = this.groups;
    this.message = "";
    this.problem = "";
    try {
      const map = readMapping(await file.text(), groups, LIMITS.mappingCharacters);
      // Another data file may have been opened while this one was read.
      if (groups !== this.groups) return;
      this.group = groups.find((g) => g.path === map.collection)!;
      this.map = map;
      this.message = "Saved choices loaded. Compare the example values before you continue.";
    } catch (e) {
      this.problem = (e as Error).message;
    } finally {
      this.cd.markForCheck();
    }
  }
}
