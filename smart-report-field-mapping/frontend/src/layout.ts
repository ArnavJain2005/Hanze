// Pure helpers for the report canvas and its .srg layout file (layout version 2).
// The server remains the authority: it re-validates every section, chart type,
// measure and participant. These helpers only build, read and reorder the file.
import type { TableOption, VisualOption } from "./api";
import { E3Doc, readDoc } from "./e3doc.js";

/** A chart the user chose. Undefined lists mean "the server's default". */
export interface ChartChoice {
  type: string;
  title: string;
  caption: string;
  measures?: string[];
  participants?: string[];
}

/** Author text placed between tables and charts. */
export interface TextBlock {
  id: string;
  kind: "heading" | "paragraph";
  text: string;
}

export interface Layout {
  title: string;
  intro: string;
  /** Section keys, "table:<section>/<key>", "visual:<type>" and "text:<id>" items, in report order. */
  order: string[];
  /** Measure filter; empty means every measure. */
  metrics: string[];
  charts: ChartChoice[];
  texts?: TextBlock[];
  /** The e3value diagram as the author changed it; absent means the one in the data file. */
  diagram?: E3Doc;
}

export const MAX_LAYOUT = 65536;
export const TEXT = "text:";
export const MAX_TEXTS = 12;
export const isText = (item: string) => item.startsWith(TEXT);
export const TABLE = "table:";
/** One table of a section, placed on its own. */
export const isTable = (item: string) => item.startsWith(TABLE);
export const tableItem = (t: { section: string; key: string }) => TABLE + t.section + "/" + t.key;
/** The section a table item belongs to, or the section itself. */
export const sectionOf = (item: string) =>
  isTable(item) ? item.slice(TABLE.length).split("/")[0] : isSection(item) ? item : "";
/** A table section or one of its tables, as opposed to a chart or author text. */
export const isSection = (item: string) => !isVisual(item) && !isText(item);
export const VISUAL = "visual:";
export const isVisual = (item: string) => item.startsWith(VISUAL);
export const visualType = (item: string) => item.slice(VISUAL.length);
const PLAIN = /^[^<>{}\[\]\r\n]*$/;
const TYPE = /^[a-z][a-z0-9-]{0,23}$/;

export function plainText(s: string, max: number): boolean {
  return s.length <= max && PLAIN.test(s);
}

/** The server reads "#" and "!" at the start of a line as layout commands. */
export function textBlockValid(t: TextBlock): boolean {
  const s = t.text.trim();
  return (
    plainText(s, t.kind === "heading" ? 160 : 400) &&
    !/[\u0000-\u001f\u007f]/.test(s) &&
    (t.kind === "heading" || !/^[#!]/.test(s))
  );
}

const same = (a: string[], b: string[]) =>
  a.length === b.length && [...a].sort().join("\n") === [...b].sort().join("\n");

/** The smallest settings object: defaults are left out so files stay portable. */
export function chartSettings(
  c: ChartChoice,
  option?: VisualOption,
): Record<string, unknown> {
  const out: Record<string, unknown> = { type: c.type };
  const title = c.title.trim();
  const caption = c.caption.trim();
  if (title && title !== option?.title) out["title"] = title;
  if (caption && caption !== option?.caption) out["caption"] = caption;
  if (c.measures && !(option && same(c.measures, option.defaultMeasures)))
    out["measures"] = c.measures;
  if (
    c.participants &&
    !(option && same(c.participants, option.participants.map((p) => p.id)))
  )
    out["participants"] = c.participants;
  return out;
}

export function layoutText(
  l: Layout,
  names: Record<string, string>,
  catalog: VisualOption[] = [],
): string {
  const placed = new Set(l.order.filter(isVisual).map(visualType));
  const charts = l.charts.filter((c) => placed.has(c.type));
  // Single tables share one section heading until another section or a heading follows.
  let under = "";
  const lines = [
    "!layout 2",
    ...l.metrics.map((k) => "!metric " + k),
    ...charts.map(
      (c) =>
        "!visual " +
        c.type +
        " " +
        JSON.stringify(
          chartSettings(
            c,
            catalog.find((o) => o.type === c.type),
          ),
        ),
    ),
    ...(l.diagram && placed.has("diagram") ? ["!diagram " + JSON.stringify(l.diagram)] : []),
    "# " + l.title.trim(),
    "${modelName} · ${period}",
    l.intro.trim(),
    ...l.order.flatMap((k) => {
      if (isVisual(k)) return ["{{> visual " + visualType(k) + "}}"];
      if (isTable(k)) {
        const [section, key] = k.slice(TABLE.length).split("/");
        const heading = under === section ? [] : ["## " + names[section]];
        under = section;
        return [...heading, "{{> table " + section + " " + key + "}}"];
      }
      if (!isText(k)) {
        under = k;
        return ["## " + names[k], "{{> " + k + "}}"];
      }
      // An empty text block has nothing to print, so it is left out of the file.
      const t = l.texts?.find((x) => TEXT + x.id === k);
      const text = t?.text.trim();
      if (text && t?.kind === "heading") under = "";
      return t && text ? [(t.kind === "heading" ? "## " : "") + text] : [];
    }),
  ];
  return lines.join("\n") + "\n";
}

/**
 * Recognises a layout this builder saved (version 1 or 2) so it can be edited on
 * screen. Returns undefined for any other file; those stay text-editable.
 */
export function parseLayout(
  text: string,
  allowed: string[],
  names: Record<string, string>,
  selectable: string[],
): Layout | undefined {
  const lines = text
    .replace(/\r\n/g, "\n")
    .trim()
    .split("\n")
    .filter((line) => line.trim().length > 0);
  let i = 0;
  const v2 = lines[0] === "!layout 2";
  if (v2) i++;
  const metrics: string[] = [];
  const charts: ChartChoice[] = [];
  while (lines[i]?.startsWith("!metric ") || (v2 && lines[i]?.startsWith("!visual "))) {
    const line = lines[i++];
    if (line.startsWith("!metric ")) {
      const key = line.slice(8);
      if (!selectable.includes(key) || metrics.includes(key)) return;
      metrics.push(key);
      continue;
    }
    const m = /^!visual ([a-z][a-z0-9-]{0,23}) (\{.*\})$/.exec(line);
    if (!m) return;
    let settings: Record<string, unknown>;
    try {
      settings = JSON.parse(m[2]);
    } catch {
      return;
    }
    const list = (v: unknown) =>
      v === undefined
        ? undefined
        : Array.isArray(v) && v.every((x) => typeof x === "string")
          ? (v as string[])
          : null;
    const measures = list(settings["measures"]);
    const participants = list(settings["participants"]);
    const str = (v: unknown) => (v === undefined ? "" : typeof v === "string" ? v : null);
    const title = str(settings["title"]);
    const caption = str(settings["caption"]);
    if (
      settings["type"] !== m[1] ||
      !TYPE.test(m[1]) ||
      charts.some((c) => c.type === m[1]) ||
      measures === null ||
      participants === null ||
      title === null ||
      caption === null
    )
      return;
    charts.push({ type: m[1], title, caption, measures, participants });
  }
  let diagram: E3Doc | undefined;
  if (v2 && lines[i]?.startsWith("!diagram ")) {
    diagram = readDoc(lines[i++].slice(9));
    if (!diagram || !charts.some((c) => c.type === "diagram")) return;
  }
  if (!lines[i]?.startsWith("# ")) return;
  const title = lines[i++].slice(2);
  if (lines[i++] !== "${modelName} · ${period}") return;
  const intro =
    lines[i] &&
    !lines[i].startsWith("## ") &&
    !lines[i].startsWith("{{>") &&
    !(v2 && lines[i].length > 200)
      ? lines[i++]
      : "";
  if (!title.trim() || !plainText(title, 160) || !plainText(intro, 200)) return;
  const order: string[] = [];
  const texts: TextBlock[] = [];
  const single = /^\{\{> table ([a-z]+) ([0-9a-f]{12})\}\}$/;
  let under = "";
  while (i < lines.length) {
    // One table: under its section's heading, or continuing the same section.
    const headed = lines[i].startsWith("## ") ? single.exec(lines[i + 1] || "") : null;
    const table = headed ?? single.exec(lines[i]);
    if (table) {
      const [, section, key] = table;
      const item = tableItem({ section, key });
      if (
        !v2 ||
        section === "actors" ||
        !allowed.includes(section) ||
        !!headed === (under === section) ||
        (headed && lines[i] !== "## " + names[section]) ||
        order.includes(section) ||
        order.includes(item)
      )
        return;
      under = section;
      i += headed ? 2 : 1;
      order.push(item);
      continue;
    }
    const visual = /^\{\{> visual ([a-z][a-z0-9-]{0,23})\}\}$/.exec(lines[i]);
    if (visual) {
      i++;
      if (!v2 || !charts.some((c) => c.type === visual[1])) return;
      if (order.includes(VISUAL + visual[1])) return;
      order.push(VISUAL + visual[1]);
      continue;
    }
    // A line that does not head a section is author text (version 2 only).
    if (v2 && !lines[i].startsWith("{{>") && !/^\{\{> [a-z]+\}\}$/.test(lines[i + 1] || "")) {
      const heading = lines[i].startsWith("## ");
      const t: TextBlock = {
        id: String(texts.length + 1),
        kind: heading ? "heading" : "paragraph",
        text: lines[i++].slice(heading ? 3 : 0),
      };
      if (!textBlockValid(t) || texts.length >= MAX_TEXTS) return;
      if (heading) under = "";
      texts.push(t);
      order.push(TEXT + t.id);
      continue;
    }
    const heading = lines[i++],
      match = /^\{\{> ([a-z]+)\}\}$/.exec(lines[i++] || "");
    if (
      !match ||
      !allowed.includes(match[1]) ||
      heading !== "## " + names[match[1]] ||
      order.some((k) => sectionOf(k) === match[1])
    )
      return;
    under = match[1];
    order.push(match[1]);
  }
  if (!order.some(isSection)) return;
  if (metrics.length && !order.some((k) => sectionOf(k) === "metrics")) return;
  if (charts.some((c) => !order.includes(VISUAL + c.type))) return;
  return { title, intro, order, metrics, charts, texts, ...(diagram ? { diagram } : {}) };
}

/** Moves one item; returns a new array. Out-of-range moves return the input. */
export function moveItem(order: string[], from: number, to: number): string[] {
  if (from === to || from < 0 || to < 0 || from >= order.length || to >= order.length)
    return order;
  const next = [...order];
  const [item] = next.splice(from, 1);
  next.splice(to, 0, item);
  return next;
}

/**
 * How many blocks move when the user picks up the one at `from`: that block plus
 * the ones directly below it. In Scratch the whole tail travels. Here one block
 * moves on its own.
 */
export function blocksThatTravel(order: string[], from: number): number {
  // TODO(human): should a table take the charts snapped below it along?
  return from < order.length ? 1 : 0;
}

/** Moves `count` blocks to a gap: gap 0 is above the first block, order.length below the last. */
export function moveBlocks(order: string[], from: number, count: number, gap: number): string[] {
  if (count < 1 || from < 0 || from + count > order.length || gap < 0 || gap > order.length)
    return order;
  if (gap >= from && gap <= from + count) return order;
  const lifted = order.slice(from, from + count);
  const rest = [...order.slice(0, from), ...order.slice(from + count)];
  const at = gap > from ? gap - count : gap;
  return [...rest.slice(0, at), ...lifted, ...rest.slice(at)];
}

/** Snaps new blocks into a gap. */
export function insertBlocks(order: string[], keys: string[], gap: number): string[] {
  const fresh = keys.filter((k) => !order.includes(k));
  const at = Math.max(0, Math.min(gap, order.length));
  return fresh.length ? [...order.slice(0, at), ...fresh, ...order.slice(at)] : order;
}

/** The gap nearest to a pointer, given each block's vertical middle from top to bottom. */
export function nearestGap(middles: number[], y: number): number {
  const at = middles.findIndex((m) => y < m);
  return at < 0 ? middles.length : at;
}

/** Replaces a section with its tables, in the same place. */
export function splitSection(order: string[], section: string, tables: TableOption[]): string[] {
  const own = tables.filter((t) => t.section === section).map(tableItem);
  return own.length < 2 ? order : order.flatMap((k) => (k === section ? own : [k]));
}

/** Puts a split section back together where its first table is. */
export function joinSection(order: string[], section: string): string[] {
  const first = order.findIndex((k) => isTable(k) && sectionOf(k) === section);
  return order.flatMap((k, i) =>
    i === first ? [section] : isTable(k) && sectionOf(k) === section ? [] : [k],
  );
}

/**
 * Keeps single tables in step with the server's list. Tables it no longer offers are
 * dropped. A table that is new since `before`, such as a participant added to the
 * report, joins the other tables of its section. One the user removed stays removed.
 */
export function reconcileTables(
  order: string[],
  before: TableOption[],
  now: TableOption[],
): { order: string[]; dropped: number; added: number } {
  const offered = new Set(now.map(tableItem));
  const known = new Set(before.map(tableItem));
  const split = new Set(order.filter(isTable).map(sectionOf));
  let next = [...order];
  let added = 0;
  for (const t of now) {
    const item = tableItem(t);
    if (!split.has(t.section) || known.has(item) || next.includes(item)) continue;
    if (!before.some((b) => b.section === t.section)) continue;
    const at = next.map((k) => isTable(k) && sectionOf(k) === t.section).lastIndexOf(true);
    next.splice(at + 1, 0, item);
    added++;
  }
  const kept = next.filter((k) => !isTable(k) || offered.has(k));
  return { order: kept, dropped: next.length - kept.length, added };
}

/** Puts a new chart right after its source section, or at the end. */
export function placeChart(order: string[], type: string, source: string): string[] {
  const key = VISUAL + type;
  if (order.includes(key)) return order;
  const at = order.map((k) => sectionOf(k) === source).lastIndexOf(true);
  if (at < 0) return [...order, key];
  let end = at + 1;
  while (end < order.length && isVisual(order[end])) end++;
  return [...order.slice(0, end), key, ...order.slice(end)];
}

/**
 * Keeps chosen charts in step with a fresh catalog: drops types the server no
 * longer offers and settings that are no longer options.
 */
export function reconcile(
  charts: ChartChoice[],
  catalog: VisualOption[],
): { charts: ChartChoice[]; dropped: string[] } {
  const dropped: string[] = [];
  const out: ChartChoice[] = [];
  for (const c of charts) {
    const o = catalog.find((x) => x.type === c.type);
    if (!o) {
      dropped.push(c.type);
      continue;
    }
    const keys = o.measures.map((m) => m.key);
    let measures = c.measures?.filter((k) => keys.includes(k));
    if (measures && (!measures.length || measures.length > o.maxMeasures)) measures = undefined;
    const ids = o.participants.map((p) => p.id);
    let participants = c.participants?.filter((id) => ids.includes(id));
    if (participants && participants.length < o.minParticipants) participants = undefined;
    out.push({ ...c, measures, participants });
  }
  return { charts: out, dropped };
}
