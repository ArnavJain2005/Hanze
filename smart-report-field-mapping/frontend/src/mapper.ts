import {
  ChangeDetectorRef,
  Component,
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

@Component({
  selector: "srg-mapper",
  standalone: true,
  templateUrl: "./mapper.html",
})
export class FieldMapper implements OnChanges {
  private readonly cd = inject(ChangeDetectorRef);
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
  get valid() {
    return (
      !!this.map.title.trim() &&
      !!this.map.owner &&
      this.map.measures.length > 0 &&
      this.map.measures.every(
        (m) => !!m.label.trim() && (!!m.unit.trim() || !!m.unitField),
      )
    );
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
