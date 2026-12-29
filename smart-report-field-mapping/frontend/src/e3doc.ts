// Pure edits of an e3value diagram. Every function returns a new diagram and leaves
// its input alone, so undo is a list of older diagrams. The server checks each result
// again and works out where everything is drawn.

export type NodeKind = "actor" | "segment" | "activity";
export type MarkKind = "need" | "boundary";
export interface E3Node {
  id: string;
  kind: NodeKind;
  name: string;
  role?: string;
  parent?: string;
  x?: number;
  y?: number;
  w?: number;
  h?: number;
}
export interface E3Flow {
  label: string;
  /** Goes from "to" to "from". */
  back: boolean;
  money: boolean;
}
export interface E3Exchange {
  id: string;
  from: string;
  to: string;
  flows: E3Flow[];
}
export interface E3Element {
  id: string;
  kind: MarkKind;
  name: string;
  parent: string;
}
/** A dependency path step between element ids or exchange ends such as "x1:from". */
export interface E3Link {
  a: string;
  b: string;
}
export interface E3Doc {
  nodes: E3Node[];
  exchanges: E3Exchange[];
  elements: E3Element[];
  links: E3Link[];
}

export const MAX_NAME = 120;
export const MAX_FLOWS = 8;

export const nameValid = (s: string) =>
  !!s.trim() && s.length <= MAX_NAME && !/[<>{}\u0000-\u001f]|\[[#@=]/.test(s);
/** A need or boundary element may stay without a name. */
export const markNameValid = (s: string) => !s.trim() || nameValid(s);

export function docValid(d: E3Doc): boolean {
  return (
    d.nodes.every((n) => nameValid(n.name) && markNameValid(n.role ?? "")) &&
    d.elements.every((m) => markNameValid(m.name)) &&
    d.exchanges.every((e) => e.flows.every((f) => nameValid(f.label)))
  );
}

/** Reads a saved diagram's outline. The server still checks every detail. */
export function readDoc(json: string): E3Doc | undefined {
  try {
    const d = JSON.parse(json);
    const lists = ["nodes", "exchanges", "elements", "links"];
    if (!d || typeof d !== "object" || !Array.isArray(d.nodes) || !d.nodes.length) return;
    if (Object.keys(d).some((k) => !lists.includes(k) || !Array.isArray(d[k]))) return;
    const doc: E3Doc = {
      nodes: d.nodes,
      exchanges: d.exchanges ?? [],
      elements: d.elements ?? [],
      links: d.links ?? [],
    };
    return docValid(doc) ? doc : undefined;
  } catch {
    return;
  }
}

/** The IDs that this editor gives to participants the author adds. */
const ADDED = /^p\d{1,6}$/;
/** The box for everyone outside the report. */
const OTHERS = "__other__";

/**
 * Whether a saved diagram was drawn for a file with these participants. The same IDs can stand
 * for other parties in another file, so the names have to agree as well. An author may have
 * renamed some of them; when most names differ, only the author can tell.
 */
export function compareParticipants(
  d: E3Doc,
  actors: { id: string; name: string }[],
): "same" | "different" | "unsure" {
  const names = new Map(actors.map((a) => [a.id, a.name.trim()]));
  const drawn = d.nodes.filter(isTop);
  if (drawn.some((n) => !names.has(n.id) && n.id !== OTHERS && !ADDED.test(n.id)))
    return "different";
  const known = drawn.filter((n) => names.has(n.id));
  const same = known.filter((n) => names.get(n.id) === n.name.trim());
  return known.length && same.length * 2 >= known.length ? "same" : "unsure";
}

export const isTop = (n: E3Node) => n.kind !== "activity";
export const node = (d: E3Doc, id: string) => d.nodes.find((n) => n.id === id);

/** The participant that holds a node, activity, need or boundary element. */
export function holder(d: E3Doc, id: string): string {
  const mark = d.elements.find((m) => m.id === id);
  const n = node(d, mark ? mark.parent : id);
  return !n ? "" : isTop(n) ? n.id : (n.parent ?? "");
}

export function newId(d: E3Doc, prefix: string): string {
  const used = new Set([...d.nodes, ...d.exchanges, ...d.elements].map((p) => p.id));
  let i = 1;
  while (used.has(prefix + i)) i++;
  return prefix + i;
}

export function addParticipant(d: E3Doc, kind: "actor" | "segment"): { doc: E3Doc; id: string } {
  const id = newId(d, "p");
  const name = kind === "actor" ? "New actor" : "New market segment";
  return { doc: { ...d, nodes: [...d.nodes, { id, kind, name, role: "" }] }, id };
}

export function addActivity(d: E3Doc, parent: string): { doc: E3Doc; id: string } {
  const id = newId(d, "v");
  const added: E3Node = { id, kind: "activity", name: "New activity", role: "", parent };
  return { doc: { ...d, nodes: [...d.nodes, added] }, id };
}

export function addMark(d: E3Doc, kind: MarkKind, parent: string): { doc: E3Doc; id: string } {
  const id = newId(d, kind === "need" ? "n" : "b");
  const added = { id, kind, name: kind === "need" ? "New need" : "", parent };
  return { doc: { ...d, elements: [...d.elements, added] }, id };
}

/** Whether a value exchange may join two parts: never a participant and its own activity. */
export function canConnect(d: E3Doc, a: string, b: string): boolean {
  const x = node(d, a);
  const y = node(d, b);
  return !!x && !!y && a !== b && x.parent !== b && y.parent !== a;
}

/** A new exchange gives something and gets money back, because e3value asks for both. */
export function connect(d: E3Doc, from: string, to: string): { doc: E3Doc; id: string } | undefined {
  if (!canConnect(d, from, to)) return;
  const id = newId(d, "x");
  const flows: E3Flow[] = [
    { label: "New product or service", back: false, money: false },
    { label: "Money", back: true, money: true },
  ];
  return { doc: { ...d, exchanges: [...d.exchanges, { id, from, to, flows }] }, id };
}

export function editNode(d: E3Doc, id: string, change: Partial<E3Node>): E3Doc {
  return { ...d, nodes: d.nodes.map((n) => (n.id === id ? { ...n, ...change } : n)) };
}
export function editMark(d: E3Doc, id: string, name: string): E3Doc {
  return { ...d, elements: d.elements.map((m) => (m.id === id ? { ...m, name } : m)) };
}
export function editExchange(d: E3Doc, id: string, change: Partial<E3Exchange>): E3Doc {
  const next = {
    ...d,
    exchanges: d.exchanges.map((e) => (e.id === id ? { ...e, ...change } : e)),
  };
  return tidyLinks(next);
}
export function editFlow(d: E3Doc, id: string, index: number, change: Partial<E3Flow>): E3Doc {
  const flows = d.exchanges
    .find((e) => e.id === id)
    ?.flows.map((f, i) => (i === index ? { ...f, ...change } : f));
  return flows ? editExchange(d, id, { flows }) : d;
}

/** Removes a part with everything that cannot stand without it. */
export function remove(d: E3Doc, id: string): E3Doc {
  const gone = new Set([id, ...d.nodes.filter((n) => n.parent === id).map((n) => n.id)]);
  return tidyLinks({
    nodes: d.nodes.filter((n) => !gone.has(n.id)),
    exchanges: d.exchanges.filter((e) => ![e.id, e.from, e.to].some((k) => gone.has(k))),
    elements: d.elements.filter((m) => !gone.has(m.id) && !gone.has(m.parent)),
    links: d.links,
  });
}

/** Participants of the file that are no longer in the report leave the diagram too. */
export function dropParticipants(d: E3Doc, ids: string[]): E3Doc {
  return ids.filter((id) => node(d, id)).reduce((doc, id) => remove(doc, id), d);
}

/** The participant at one end of a dependency path step, or "" when that end is gone. */
export function endHolder(d: E3Doc, end: string): string {
  const [id, side] = end.split(":");
  if (!side) return d.elements.some((m) => m.id === id) ? holder(d, id) : "";
  const e = d.exchanges.find((x) => x.id === id);
  return !e ? "" : holder(d, side === "from" ? e.from : e.to);
}

/** A dependency path stays inside one participant; steps that no longer do are dropped. */
function tidyLinks(d: E3Doc): E3Doc {
  const links = d.links.filter((l) => {
    const a = endHolder(d, l.a);
    return !!a && a === endHolder(d, l.b);
  });
  return { ...d, links };
}

/** The interfaces in the same participant that a path from this end can lead to. */
export function pathEnds(d: E3Doc, end: string): string[] {
  const at = endHolder(d, end);
  return d.exchanges
    .flatMap((e) => [e.id + ":from", e.id + ":to"])
    .filter((x) => x !== end && !!at && endHolder(d, x) === at);
}
const joins = (l: E3Link, a: string, b: string) =>
  (l.a === a && l.b === b) || (l.a === b && l.b === a);
export const linked = (d: E3Doc, a: string, b: string) => d.links.some((l) => joins(l, a, b));
export function toggleLink(d: E3Doc, a: string, b: string): E3Doc {
  return {
    ...d,
    links: linked(d, a, b) ? d.links.filter((l) => !joins(l, a, b)) : [...d.links, { a, b }],
  };
}

export function move(d: E3Doc, id: string, x: number, y: number): E3Doc {
  const at = (v: number) => Math.round(Math.max(-3500, Math.min(3500, v)));
  return editNode(d, id, { x: at(x), y: at(y) });
}
export function resize(d: E3Doc, id: string, w: number, h: number): E3Doc {
  return editNode(d, id, {
    w: Math.round(Math.max(150, Math.min(700, w))),
    h: Math.round(Math.max(74, Math.min(1500, h))),
  });
}
/** Forgets every position, so that the server arranges the diagram again. */
export function unplaced(d: E3Doc): E3Doc {
  return { ...d, nodes: d.nodes.map(({ x, y, w, h, ...rest }) => rest) };
}
/** Fills in positions the server chose for parts that had none. */
export function adopt(d: E3Doc, placed: E3Doc): E3Doc {
  if (d.nodes.every((n) => !isTop(n) || n.x !== undefined)) return d;
  const at = new Map(placed.nodes.map((n) => [n.id, n]));
  return {
    ...d,
    nodes: d.nodes.map((n) => {
      const p = at.get(n.id);
      return !isTop(n) || n.x !== undefined || !p ? n : { ...n, x: p.x, y: p.y, w: p.w, h: p.h };
    }),
  };
}

export function exchangeName(d: E3Doc, e: E3Exchange): string {
  const name = (id: string) => node(d, id)?.name ?? "";
  return name(e.from) + " ↔ " + name(e.to);
}
