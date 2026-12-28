import type { VisualOption } from "../../api.js";
import type { ReportDesign } from "../../app/workspace-state.js";
import { MAX_TEXTS, VISUAL, isVisual, tableItem, textBlockValid, visualType } from "../../layout.js";
import { CHART_VERBS, SECTION_NAMES, TEXT_KINDS } from "../../shared/report-words.js";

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
  /** What the author still has to choose, for charts. */
  problem?: string;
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
  /** Already in the report. */
  used?: boolean;
}

/** The report as a stack of blocks, from top to bottom. */
export function stackBlocks(d: ReportDesign): StackBlock[] {
  return d.order.map((key): StackBlock => {
    const t = d.textBlock(key);
    if (t)
      return {
        key,
        category: "text",
        verb: "write " + t.kind,
        name: TEXT_KINDS[t.kind],
        text: t.text,
        maxLength: t.kind === "heading" ? 160 : 400,
        invalid: !textBlockValid(t),
      };
    if (!isVisual(key))
      return {
        key,
        category: "table",
        verb: "show table",
        name: d.itemName(key),
        tables: d.tableAction(key),
      };
    const problem = d.problemOf(visualType(key));
    return {
      key,
      category: "chart",
      verb: CHART_VERBS[d.option(visualType(key))?.kind ?? ""] || "draw chart",
      name: d.itemName(key),
      invalid: !!problem,
      problem,
    };
  });
}

/** Every block the author can add, with a reason when one cannot be added now. */
export function paletteBlocks(d: ReportDesign): PaletteBlock[] {
  const sections = ["actors", ...(d.info?.sections ?? [])].map((key): PaletteBlock => {
    const used = d.hasSection(key);
    return {
      key,
      category: "table",
      verb: "show table",
      name: SECTION_NAMES[key],
      note: used ? "Already in your report" : "",
      disabled: used,
      used,
    };
  });
  const tables = d.missingTables.map(
    (t): PaletteBlock => ({
      key: tableItem(t),
      category: "table",
      verb: "show table",
      name: d.tableName(t),
      note: "",
      disabled: false,
    }),
  );
  const charts = [...d.catalog, ...d.potential.filter((p) => !d.option(p.type))].map(
    (o): PaletteBlock => {
      const used = !!d.chart(o.type);
      return {
        key: VISUAL + o.type,
        category: "chart",
        verb: CHART_VERBS[o.kind] || "draw chart",
        name: o.title,
        note: used ? "Already in your report" : chartNote(d, o),
        disabled: used || d.chartLimitReached,
        used,
      };
    },
  );
  const full = d.texts.length >= MAX_TEXTS;
  const texts = (["heading", "paragraph"] as const).map(
    (kind): PaletteBlock => ({
      key: "new:" + kind,
      category: "text",
      verb: "write",
      name: kind,
      note: full ? "A report can hold " + MAX_TEXTS + " text blocks" : "",
      disabled: full,
    }),
  );
  return [...sections, ...tables, ...charts, ...texts];
}

function chartNote(d: ReportDesign, o: VisualOption): string {
  if (d.chartLimitReached) return "A report can hold " + d.maxVisuals + " charts";
  // Listed for the current tables means it needs nothing more (the diagram needs no table).
  if (!d.option(o.type) && SECTION_NAMES[o.source])
    return d.hasSection(o.source)
      ? "Also adds the other tables of " + SECTION_NAMES[o.source]
      : "Also adds the table " + SECTION_NAMES[o.source];
  return o.recommended && d.option(o.type) ? "Suggested" : "";
}
