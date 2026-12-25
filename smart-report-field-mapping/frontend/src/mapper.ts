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
import {
  Field,
  Group,
  Mapping,
  describeField,
  groupLabel,
  newMeasure,
  plainName,
  suggest,
  saveFile,
  unitFields,
  unitFieldFor,
} from "./mapping";
import { SrgIcon } from "./icons";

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
  group!: Group;
  map!: Mapping;
  message = "";

  ngOnChanges(changes: Record<string, unknown>) {
    if (this.groups.length && (changes["groups"] || changes["initial"])) {
      this.choose(this.initial?.collection || this.groups[0].path);
      if (this.initial) this.map = structuredClone(this.initial);
    }
  }
  get fields() {
    return this.group.fields.filter((f) => f.present === this.group.count);
  }
  /** Fields that carry text, such as a participant or a kind of figure. */
  get scalar() {
    return this.fields.filter((f) => !f.vector && !f.numeric);
  }
  get periodOptions() {
    return [...this.fields].sort(
      (a, b) => Number(b.periodLike) - Number(a.periodLike),
    );
  }
  get unitOptions() {
    return unitFields(this.fields);
  }
  get sparse() {
    return this.group.fields.filter(
      (f) => f.present > 0 && f.present < this.group.count,
    );
  }
  name(key: string) {
    return key ? plainName(key) : "None";
  }
  rows(group: Group) {
    return groupLabel(group.path) + " · " + group.count + " rows";
  }
  get numbers() {
    return this.fields.filter(
      (f) =>
        f.numeric &&
        f.key.startsWith("/") &&
        ![
          this.map.owner,
          this.map.name,
          this.map.period,
          this.map.dimension,
        ].includes(f.key),
    );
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
    if (!this.map.measures.length) {
      items.push({ id: "mapper-add-figure", label: "At least one figure" });
    } else {
      this.map.measures.forEach((m, i) => {
        const display = m.label.trim() || this.name(m.field);
        if (!m.label.trim()) {
          items.push({ id: "mapper-label-" + i, label: this.name(m.field) + " (name)" });
        }
        if (!m.unitField && !m.unit.trim()) {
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
      this.filename.replace(/\.json$/i, "").slice(0, 100) || "Mapped report",
    );
    this.message = "";
  }
  ifUnusedName() {
    if (this.map.owner === "@dataset") this.map.name = "";
  }
  describe(f: Field) {
    return describeField(f.key, f.sample);
  }
  add(path: string) {
    const f = this.group.fields.find((x) => x.key === path);
    if (f && !this.map.measures.some((m) => m.field === path)) {
      const unit = unitFieldFor(this.fields);
      this.map.measures.push(newMeasure(f, unit === path ? "" : unit));
    }
  }
  get remaining() {
    return this.numbers.filter(
      (f) => !this.map.measures.some((m) => m.field === f.key),
    );
  }
  save() {
    saveFile(
      new File(
        [JSON.stringify(this.map, null, 2)],
        "report-fields.mapping.json",
        { type: "application/json" },
      ),
    );
  }
  async load(event: Event) {
    const el = event.target as HTMLInputElement,
      file = el.files?.[0];
    el.value = "";
    if (!file) return;
    try {
      if (file.size > 20000) throw Error();
      const m = JSON.parse(await file.text()) as Mapping;
      const group = this.groups.find((g) => g.path === m.collection);
      if (
        !group ||
        m.schema !== "srg-map/1" ||
        ![m.title, m.owner, m.name, m.period, m.dimension].every(
          (x) => typeof x === "string",
        ) ||
        !Array.isArray(m.measures) ||
        !m.measures.length ||
        m.measures.length > 24
      )
        throw Error();
      const keys = new Set(
        group.fields.filter((f) => f.present === group.count).map((f) => f.key),
      );
      if (
        !m.measures.every(
          (x) =>
            x &&
            [x.label, x.unit, x.unitField, x.field].every(
              (v) => typeof v === "string",
            ) &&
            ["asStored", "fraction"].includes(x.scale),
        ) ||
        ![
          m.owner,
          m.name,
          m.period,
          m.dimension,
          ...m.measures.flatMap((v) => [v.field, v.unitField]),
        ]
          .filter(Boolean)
          .every((k) => keys.has(k) || k === "@dataset")
      )
        throw Error();
      this.group = group;
      this.map = m;
      this.message =
        "Saved choices loaded. Compare the example values before you continue.";
    } catch {
      this.message =
        "These choices do not fit this file. Choose the columns below.";
    } finally {
      this.cd.markForCheck();
    }
  }
}
