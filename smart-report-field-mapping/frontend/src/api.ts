import type { E3Doc } from "./e3doc";
import type { Group, Mapping } from "./mapping";
/** What the server accepts. {@link LIMITS} holds the copy the page starts with. */
export interface Limits {
  modelBytes: number;
  layoutBytes: number;
  layoutLines: number;
  lineCharacters: number;
  settingsCharacters: number;
  visuals: number;
  singleTables: number;
  measures: number;
  chartMeasures: number;
  chartParticipants: number;
  keyCharacters: number;
  titleCharacters: number;
  captionCharacters: number;
  diagramCharacters: number;
  mappingCharacters: number;
}
export interface Participant {
  id: string;
  name: string;
  role: string;
}
export interface Inspection {
  name: string;
  profile: "vpp" | "hvac" | "series" | "mapped" | "reporting";
  sections: string[];
  measures: { key: string; label: string }[];
  actors: Participant[];
  notes?: string[];
  mapping?: Mapping;
  cashViews?: CashView[];
}
/** Interest rates one participant can be shown at. An empty key means the own rate. */
export interface CashView {
  actorId: string;
  rates: { key: string; label: string }[];
}
/** One result inside an uploaded ZIP. */
export interface Listing {
  entry: string;
  label: string;
  kind: string;
}
/** Which result, participant and interest rate the report shows. */
export interface ViewChoice {
  entry?: string;
  focus?: string;
  rate?: string;
}
/** One visualization the server allows for the model, selection and draft layout. */
export interface VisualOption {
  type: string;
  kind: "line" | "grouped" | "bars" | "timeline" | "pie" | "diagram";
  source: string;
  title: string;
  caption: string;
  description: string;
  recommended: boolean;
  /** An alias is the name that a design of an earlier version may use. */
  measures: { key: string; label: string; alias?: string }[];
  defaultMeasures: string[];
  minMeasures: number;
  maxMeasures: number;
  participants: Participant[];
  minParticipants: number;
  /** What the chart cannot show, said before the report is made. */
  note: string;
  /** The app inferred that the parts form a whole; the file does not say so. */
  inferred: boolean;
}
export interface VisualCatalog {
  layoutVersion: number;
  maxVisuals: number;
  visuals: VisualOption[];
  maxTables: number;
  /** Every table of the draft's sections, so each can be placed on its own. */
  tables: TableOption[];
}
export interface TableOption {
  section: string;
  key: string;
  title: string;
}
export interface Receipt {
  id: string;
  expiresAt: string;
}

export class RequestError extends Error {
  constructor(
    readonly status: number,
    message: string,
    readonly code = "",
  ) {
    super(message);
  }
}

async function checked(url: string, init?: RequestInit): Promise<Response> {
  const response = await fetch(url, { ...init, cache: "no-store" });
  if (!response.ok) {
    const body = await response.json().catch(() => ({}));
    throw new RequestError(
      response.status,
      typeof body.message === "string"
        ? body.message
        : "The request failed. Check that the local server is running.",
      body.code,
    );
  }
  return response;
}
export async function limits(): Promise<Limits> {
  return (await checked("/api/limits")).json();
}
export async function fields(file: File, signal?: AbortSignal): Promise<Group[]> {
  const form = new FormData();
  form.append("model", file);
  return (await checked("/api/fields", { method: "POST", body: form, signal })).json();
}
export async function catalogue(file: File, signal?: AbortSignal): Promise<Listing[]> {
  const form = new FormData();
  form.append("model", file);
  return (
    await checked("/api/catalogue", { method: "POST", body: form, signal })
  ).json();
}
export async function inspect(
  file: File,
  mapping?: Mapping,
  entry?: string,
  signal?: AbortSignal,
): Promise<Inspection> {
  const form = new FormData();
  form.append("model", file);
  if (mapping) form.append("mapping", JSON.stringify(mapping));
  if (entry) form.append("entry", entry);
  return (await checked("/api/inspect", { method: "POST", body: form, signal })).json();
}
function appendView(form: FormData, view: ViewChoice) {
  if (view.entry) form.append("entry", view.entry);
  if (view.focus) form.append("focus", view.focus);
  if (view.rate) form.append("rate", view.rate);
}
export function visualsForm(
  model: File,
  template: File,
  actors: string[],
  mapping?: Mapping,
  view: ViewChoice = {},
): FormData {
  const form = new FormData();
  form.append("model", model);
  form.append("template", template);
  form.append("actors", JSON.stringify(actors));
  if (mapping) form.append("mapping", JSON.stringify(mapping));
  appendView(form, view);
  return form;
}
export async function visuals(
  model: File,
  template: File,
  actors: string[],
  mapping?: Mapping,
  view: ViewChoice = {},
  signal?: AbortSignal,
): Promise<VisualCatalog> {
  return (
    await checked("/api/visuals", {
      method: "POST",
      body: visualsForm(model, template, actors, mapping, view),
      signal,
    })
  ).json();
}
export interface SceneItem {
  t: "rect" | "circle" | "line" | "area" | "text";
  id?: string;
  p: number[];
  fill?: string;
  stroke?: string;
  width?: number;
  dash?: number;
  round?: number;
  text?: string;
  size?: number;
  bold?: boolean;
  anchor?: string;
}
export interface Bounds {
  x: number;
  y: number;
  w: number;
  h: number;
}
/** An e3value diagram with the shapes that draw it, the same ones the report prints. */
export interface DiagramView {
  diagram: E3Doc;
  items: SceneItem[];
  bounds: Bounds;
  parts: Record<string, Bounds>;
  /** What the drawing of the file leaves out, or "". */
  note: string;
}
export async function diagram(
  model: File,
  actors: string[],
  mapping?: Mapping,
  entry = "",
  version = "",
  signal?: AbortSignal,
): Promise<DiagramView> {
  const form = new FormData();
  form.append("model", model);
  form.append("actors", JSON.stringify(actors));
  if (mapping) form.append("mapping", JSON.stringify(mapping));
  if (entry) form.append("entry", entry);
  if (version) form.append("version", version);
  return (await checked("/api/e3value", { method: "POST", body: form, signal })).json();
}
export async function scene(doc: E3Doc, signal?: AbortSignal): Promise<DiagramView> {
  return (
    await checked("/api/e3value/scene", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(doc),
      signal,
    })
  ).json();
}
export function reportForm(
  model: File,
  template: File,
  actors: string[],
  locale: string,
  mapping?: Mapping,
  view: ViewChoice = {},
): FormData {
  const form = new FormData();
  form.append("model", model);
  form.append("template", template);
  form.append("actors", JSON.stringify(actors));
  form.append("locale", locale);
  if (mapping) form.append("mapping", JSON.stringify(mapping));
  appendView(form, view);
  return form;
}
export async function generate(
  model: File,
  template: File,
  actors: string[],
  locale: string,
  mapping?: Mapping,
  view: ViewChoice = {},
  signal?: AbortSignal,
): Promise<Receipt> {
  return (
    await checked("/api/reports", {
      method: "POST",
      body: reportForm(model, template, actors, locale, mapping, view),
      signal,
    })
  ).json();
}
export function reportUrl(id: string, part: "pdf" | "html"): string {
  if (!/^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/i.test(id))
    throw new Error("Invalid report ID from the server.");
  return "/api/reports/" + id + "/" + part;
}
export async function reportPdf(id: string, signal?: AbortSignal): Promise<Blob> {
  const res = await checked(reportUrl(id, "pdf"), { signal });
  if (res.headers.get("Content-Type")?.split(";")[0] !== "application/pdf")
    throw new Error("The server returned an unexpected PDF format.");
  return res.blob();
}
