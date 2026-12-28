// Pure helpers for the report canvas and its .srg layout file (layout version 2).
// The server remains the authority: it re-validates every section, chart type,
// measure and participant. These helpers only build, read and reorder the file.
import type { TableOption, VisualOption } from "./api";
import { E3Doc, readDoc } from "./e3doc.js";
import { LIMITS } from "./limits.js";

/** A chart the user chose. Undefined lists mean "the server's default". */
export interface ChartChoice {
  type: string;
  title: string;
  caption: string;
  measures?: string[];
  participants?: string[];
  /** The author says that inferred parts really form a whole. */
  confirmed?: boolean;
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
const PLAIN = /^[^<>{}\[\]\u0000-\u001f\u007f]*$/;
const TYPE = /^[a-z][a-z0-9-]{0,23}$/;

export function plainText(s: string, max: number): boolean {
  return s.length <= max && PLAIN.test(s) && !/\p{Surrogate}/u.test(s);
}

export const MAX_TITLE = 160;
export const MAX_INTRO = 200;
/** The server reads "#" and "!" at the start of a line as layout commands. */
const COMMAND = /^\s*[#!]/;
export const titleValid = (s: string) => !!s.trim() && plainText(s, MAX_TITLE);
export const introValid = (s: string) => plainText(s, MAX_INTRO) && !COMMAND.test(s);

export function textBlockValid(t: TextBlock): boolean {
  const s = t.text.trim();
  return (
    plainText(s, t.kind === "heading" ? 160 : 400) &&
    (t.kind === "heading" || !COMMAND.test(s))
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
  if (c.confirmed) out["confirmed"] = true;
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

const SETTINGS = ["type", "title", "caption", "measures", "participants", "confirmed"];

/** Chart settings in a design that the screen editor does not know, such as "color". */
export function unknownSettings(text: string): string[] {
  const out = new Set<string>();
  for (const line of text.split("\n")) {
    const m = /^\s*!visual \S+ (\{.*\})\s*$/.exec(line);
    if (!m) continue;
    try {
      for (const k of Object.keys(JSON.parse(m[1]))) if (!SETTINGS.includes(k)) out.add(k);
    } catch {
      // The server explains a broken line when the report is made.
    }
  }
  return [...out];
}

/**
 * Why the server would refuse this design for its size, or "" when it fits. The server
 * checks again; this check comes before a design is saved to a file.
 */
export function layoutProblem(text: string, limits = LIMITS): string {
  const lines = text.replace(/\n$/, "").split("\n").map((l) => l.trim());
  const count = (start: string) => lines.filter((l) => l.startsWith(start)).length;
  if (count("!visual ") > limits.visuals)
    return "A report can hold " + limits.visuals + " charts. Remove one.";
  if (count("{{> table ") > limits.singleTables)
    return "A report can hold " + limits.singleTables + " single tables. Join some again.";
  if (count("!metric ") > limits.measures)
    return "Choose at most " + limits.measures + " figures, or all of them.";
  for (const l of lines) {
    if (l.startsWith("!diagram ")) {
      if (l.length - 9 > limits.diagramCharacters)
        return "The e3value diagram is too large to save in a design. Remove some parts of it.";
    } else if (l.startsWith("!visual ")) {
      if (l.length > limits.settingsCharacters)
        return "The settings of one chart are too long. Choose fewer figures or participants for it.";
    } else if (l.length > limits.lineCharacters) return "One line of this design is too long.";
  }
  if (lines.length > limits.layoutLines)
    return "This design has too many parts. Remove some tables or text blocks.";
  if (new TextEncoder().encode(text).length > limits.layoutBytes)
    return "This design is larger than " + Math.floor(limits.layoutBytes / 1024) + " KB.";
  return "";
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
  const raw = text.replace(/^\uFEFF/, "").replace(/\r\n/g, "\n").trim().split("\n");
  const lines = raw.filter((line) => line.trim().length > 0);
  // The builder writes an empty line where a missing introduction would stand. Without
  // this, the first paragraph of the report would come back as its introduction.
  const subtitle = raw.indexOf("${modelName} · ${period}");
  const noIntro = subtitle >= 0 && raw[subtitle + 1]?.trim() === "";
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
    // A setting this screen cannot show must not get lost: such a design stays text.
    if (!settings || typeof settings !== "object" || Object.keys(settings).some((k) => !SETTINGS.includes(k)))
      return;
    const confirmed = settings["confirmed"];
    if (confirmed !== undefined && typeof confirmed !== "boolean") return;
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
    charts.push({
      type: m[1],
      title,
      caption,
      measures,
      participants,
      ...(confirmed ? { confirmed } : {}),
    });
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
    !(v2 && noIntro) &&
    !lines[i].startsWith("## ") &&
    !lines[i].startsWith("{{>") &&
    !(v2 && lines[i].length > MAX_INTRO)
      ? lines[i++]
      : "";
  if (!titleValid(title) || !introValid(intro)) return;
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
 * How many blocks move when the user picks up the one at `from`. In Scratch the whole
 * tail travels. Here each block moves on its own, so a chart never moves by surprise.
 */
export function blocksThatTravel(order: string[], from: number): number {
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
 * report, joins the other tables of its section. One the user removed stays removed, also
 * when its participant leaves the report and comes back. `max` is what one report can hold.
 */
export function reconcileTables(
  order: string[],
  before: TableOption[],
  now: TableOption[],
  removed: string[] = [],
  max = LIMITS.singleTables,
): { order: string[]; dropped: number; added: number; skipped: number } {
  const offered = new Set(now.map(tableItem));
  const known = new Set(before.map(tableItem));
  const split = new Set(order.filter(isTable).map(sectionOf));
  const next = order.filter((k) => !isTable(k) || offered.has(k));
  const dropped = order.length - next.length;
  let added = 0;
  let skipped = 0;
  for (const t of now) {
    const item = tableItem(t);
    if (!split.has(t.section) || known.has(item) || next.includes(item)) continue;
    if (removed.includes(item) || !before.some((b) => b.section === t.section)) continue;
    if (next.filter(isTable).length >= max) {
      skipped++;
      continue;
    }
    const at = next.map((k) => isTable(k) && sectionOf(k) === t.section).lastIndexOf(true);
    next.splice(at < 0 ? home(order, next, t.section) : at + 1, 0, item);
    added++;
  }
  return { order: next, dropped, added, skipped };
}

/** Where a section stood whose tables have all just left the report. */
function home(order: string[], next: string[], section: string): number {
  const first = order.findIndex((k) => isTable(k) && sectionOf(k) === section);
  return order.slice(0, first).filter((k) => next.includes(k)).length;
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
 * What an author still has to choose for a chart, in one sentence, or "" when it is ready.
 * An edited e3value diagram has no version of the file to choose.
 */
export function chartProblem(c: ChartChoice, o?: VisualOption, edited = false): string {
  if (!o) return "";
  const measures = c.measures ?? o.defaultMeasures;
  if (o.measures.length && !(edited && o.type === "diagram")) {
    const what = o.type === "diagram" ? "model version" : "figure";
    if (measures.length < Math.max(1, o.minMeasures))
      return "Choose " + atLeast(Math.max(1, o.minMeasures), what) + ".";
    if (measures.length > o.maxMeasures)
      return "Choose at most " + o.maxMeasures + " " + what + (o.maxMeasures === 1 ? "." : "s.");
  }
  if (c.participants && c.participants.length < o.minParticipants)
    return "Choose " + atLeast(o.minParticipants, "participant") + ".";
  return "";
}
const atLeast = (n: number, what: string) =>
  n === 1 ? "a " + what : "at least " + n + " " + what + "s";

/**
 * Keeps chosen charts in step with a fresh catalog. A type the server no longer offers is
 * dropped. A figure or participant that left the report also leaves the chart. When too few
 * remain, the chart keeps the few and asks the author: it never falls back to showing
 * everyone, or to a figure that nobody chose.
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
    // A design of an earlier version may name a figure by its label.
    const key = (k: string) =>
      (o.measures.find((m) => m.key === k) ?? o.measures.find((m) => !!m.alias && m.alias === k))?.key;
    const measures = c.measures?.map(key).filter((k): k is string => !!k);
    const ids = o.participants.map((p) => p.id);
    out.push({
      ...c,
      measures: measures && [...new Set(measures)],
      participants: c.participants?.filter((id) => ids.includes(id)),
    });
  }
  return { charts: out, dropped };
}
