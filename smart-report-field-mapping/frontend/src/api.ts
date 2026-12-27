import type { E3Doc } from "./e3doc";
import type { Group, Mapping } from "./mapping";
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
  measures: { key: string; label: string }[];
  defaultMeasures: string[];
  maxMeasures: number;
  participants: Participant[];
  minParticipants: number;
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
export async function fields(file: File): Promise<Group[]> {
  const form = new FormData();
  form.append("model", file);
  return (await checked("/api/fields", { method: "POST", body: form })).json();
}
export async function catalogue(file: File): Promise<Listing[]> {
  const form = new FormData();
  form.append("model", file);
  return (
    await checked("/api/catalogue", { method: "POST", body: form })
  ).json();
}
export async function inspect(
  file: File,
  mapping?: Mapping,
  entry?: string,
): Promise<Inspection> {
  const form = new FormData();
  form.append("model", file);
  if (mapping) form.append("mapping", JSON.stringify(mapping));
  if (entry) form.append("entry", entry);
  return (await checked("/api/inspect", { method: "POST", body: form })).json();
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
): Promise<VisualCatalog> {
  return (
    await checked("/api/visuals", {
      method: "POST",
      body: visualsForm(model, template, actors, mapping, view),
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
}
export async function diagram(
  model: File,
  actors: string[],
  mapping?: Mapping,
  entry = "",
  version = "",
): Promise<DiagramView> {
  const form = new FormData();
  form.append("model", model);
  form.append("actors", JSON.stringify(actors));
  if (mapping) form.append("mapping", JSON.stringify(mapping));
  if (entry) form.append("entry", entry);
  if (version) form.append("version", version);
  return (await checked("/api/e3value", { method: "POST", body: form })).json();
}
export async function scene(doc: E3Doc): Promise<DiagramView> {
  return (
    await checked("/api/e3value/scene", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(doc),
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
): Promise<Receipt> {
  return (
    await checked("/api/reports", {
      method: "POST",
      body: reportForm(model, template, actors, locale, mapping, view),
    })
  ).json();
}
export function reportUrl(id: string, part: "pdf" | "html"): string {
  if (!/^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/i.test(id))
    throw new Error("Invalid report ID from the server.");
  return "/api/reports/" + id + "/" + part;
}
export async function reportPdf(id: string): Promise<Blob> {
  const res = await checked(reportUrl(id, "pdf"));
  if (res.headers.get("Content-Type")?.split(";")[0] !== "application/pdf")
    throw new Error("The server returned an unexpected PDF format.");
  return res.blob();
}
