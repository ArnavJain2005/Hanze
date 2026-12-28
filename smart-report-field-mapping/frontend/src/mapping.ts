export interface Field {
  key: string;
  sample: string;
  numeric: boolean;
  vector: boolean;
  periodLike: boolean;
  present: number;
}
export interface Group {
  path: string;
  count: number;
  fields: Field[];
}
export interface Measure {
  field: string;
  label: string;
  unit: string;
  unitField: string;
  scale: "asStored" | "fraction";
}
export interface Mapping {
  schema: "srg-map/1";
  title: string;
  collection: string;
  owner: string;
  name: string;
  period: string;
  dimension: string;
  /** Set by the app when it read the file by itself. Units may then stay unknown. */
  auto?: boolean;
  measures: Measure[];
}

export function leafName(path: string): string {
  const key = path.split("/").pop() || path;
  return key.replace(/~1/g, "/").replace(/~0/g, "~");
}
/** Field names in plain words. Screens never show a file path. */
const PLAIN_WORDS: Record<string, string> = {
  id: "ID",
  code: "Code",
  ref: "Reference",
  key: "Key",
  uom: "Unit",
  unit: "Unit",
  units: "Unit",
  currency: "Currency",
  what: "Kind",
  kind: "Kind",
  type: "Type",
  category: "Category",
  bucket: "Period",
  window: "Period",
  period: "Period",
  date: "Date",
  month: "Month",
  year: "Year",
  quarter: "Quarter",
  team: "Team",
  group: "Group",
  site: "Site",
  meter: "Meter",
  asset: "Asset",
  partner: "Partner",
  company: "Company",
  entity: "Entity",
  actor: "Participant",
  member: "Member",
};
/** A readable name for one field. */
export function plainName(key: string): string {
  const leaf = leafName(key);
  if (leaf === "@key") return "Name";
  const known = PLAIN_WORDS[leaf.toLowerCase().replace(/[^a-z0-9]/g, "")];
  if (known) return known;
  return leaf
    .replace(/([a-z0-9])([A-Z])/g, "$1 $2")
    .replace(/[_.\-]+/g, " ")
    .trim()
    .split(/\s+/)
    .filter(Boolean)
    .map((word) => word.toLowerCase())
    .join(" ")
    .replace(/^./, (c) => c.toUpperCase());
}
/** A field with a short example of its value. */
export function describeField(key: string, sample: string): string {
  const value = (sample || "").trim().slice(0, 40);
  return value ? plainName(key) + " · " + value : plainName(key);
}
/** A readable name for a group of records. */
export function groupLabel(path: string): string {
  const leaf = leafName(path).replace(/\[\]$/g, "");
  return /^\$?\[?\]?$/.test(leaf) ? "Whole file" : plainName(leaf);
}
/** Field names that usually mean each role, in plain English first. */
export const OWNER_WORDS = [
  "participantid",
  "actorid",
  "entityid",
  "companyid",
  "siteid",
  "meterid",
  "memberid",
  "partnercode",
  "partnerid",
  "teamid",
  "groupid",
  "id",
  "code",
  "key",
  "ref",
  "participant",
  "actor",
  "entity",
  "company",
  "partner",
  "site",
  "meter",
  "member",
  "team",
  "group",
  "plant",
  "asset",
  "department",
  "organisation",
  "organization",
];
export const NAME_WORDS = [
  "participantname",
  "entityname",
  "companyname",
  "displayname",
  "partnername",
  "teamname",
  "sitename",
  "label",
  "name",
];
export const PERIOD_WORDS = [
  "period",
  "periods",
  "fiscalyear",
  "year",
  "years",
  "quarter",
  "month",
  "week",
  "day",
  "date",
  "bucket",
  "window",
  "windows",
  "timeframe",
  "timestamp",
];
export const DIMENSION_WORDS = [
  "metricname",
  "measurename",
  "indicator",
  "category",
  "kind",
  "type",
  "metric",
  "measure",
  "what",
];
const UNIT_WORDS = [
  "uom",
  "unit",
  "units",
  "unitname",
  "measureunit",
  "currency",
];

function normalized(key: string) {
  return leafName(key)
    .toLowerCase()
    .replace(/[^a-z0-9]/g, "");
}

export function suggest(group: Group, title: string): Mapping {
  const common = group.fields.filter((f) => f.present === group.count);
  const match = (words: string[], scalar: boolean, skip: string[] = []) => {
    for (const word of words) {
      const hits = common.filter(
        (f) =>
          (!scalar || !f.vector) &&
          !skip.includes(f.key) &&
          normalized(f.key) === word,
      );
      if (hits.length === 1) return hits[0].key;
    }
    return "";
  };
  const periodCandidates = common.filter((f) => f.periodLike);
  const period =
    match(PERIOD_WORDS, false) ||
    (periodCandidates.length === 1 ? periodCandidates[0].key : "");
  const dimension = match(DIMENSION_WORDS, true, [period]);
  const name = match(NAME_WORDS, true, [period, dimension]);
  const units = unitFields(group.fields).map((f) => f.key);
  const textFields = common.filter(
    (f) =>
      !f.numeric &&
      !units.includes(f.key) &&
      !f.vector &&
      !f.periodLike &&
      !["@key", period, dimension, name].includes(f.key),
  );
  // A parent record that names its child rows is the participant, as with nested exports.
  const parents = textFields.filter((f) => f.key.startsWith("^/"));
  const locals = textFields.filter(
    (f) => !f.key.startsWith("^/") && f.key !== "@key",
  );
  const owner =
    group.fields.some((f) => f.key === "@key")
      ? "@key"
      : match(OWNER_WORDS, true, [period, dimension, name, ...units]) ||
        (parents.length === 1
          ? parents[0].key
          : locals.length === 1
            ? locals[0].key
            : "");
  return {
    schema: "srg-map/1",
    title,
    collection: group.path,
    owner,
    name,
    period,
    dimension,
    measures: [],
  };
}
/** Only real unit columns, so the list stays short. */
export function unitFields(fields: Field[]): Field[] {
  return fields.filter((f) => !f.numeric && !f.vector && UNIT_WORDS.includes(normalized(f.key)));
}
/** The one field that can supply a unit for the chosen numbers, or "". */
export function unitFieldFor(fields: Field[]): string {
  const hits = unitFields(fields);
  return hits.length === 1 ? hits[0].key : "";
}
export function newMeasure(field: Field, unitField = ""): Measure {
  return { ...blankMeasure(field.key, plainName(field.key)), unitField };
}
const blankMeasure = (field: string, label: string): Measure => ({
  field,
  label,
  unit: "",
  unitField: "",
  scale: "asStored",
});

// ---- Roles --------------------------------------------------------------------------
/** The whole file is one participant; each row is one; or each number column is one. */
export const WHOLE = "@dataset";
export const EACH_ROW = "@row";
/** As participant or as period: the names of the number columns. */
export const COLUMNS = "@columns";
/** The name of a record in a dictionary. */
export const KEY = "@key";
/** The figures of a matrix have no column of their own, so they share this name. */
export const MATRIX_VALUE = "/value";
export const MAX_MEASURES = 24;
const ROLES = ["owner", "name", "period", "dimension"] as const;
export type Role = (typeof ROLES)[number];

/** Fields that every record has. Only these can have a role. */
export const commonFields = (g: Group) => g.fields.filter((f) => f.present === g.count);

/** Whether the numbers stand in columns named by period or by participant. */
export const isMatrix = (m: Mapping) => m.owner === COLUMNS || m.period === COLUMNS;

/** Text columns, then whole numbers that can be an ID. Unit columns describe no one. */
export function participantFields(g: Group): Field[] {
  const units = unitFields(g.fields).map((f) => f.key);
  const single = commonFields(g).filter((f) => !f.vector && !units.includes(f.key));
  return [
    ...single.filter((f) => !f.numeric),
    ...single.filter((f) => f.numeric && /^-?\d+$/.test(f.sample.trim())),
  ];
}
/** Gives a field a role. A field has one role at a time, and a figure has none. */
export function withRole(m: Mapping, role: Role, field: string): Mapping {
  const next: Mapping = { ...m, [role]: field };
  if (role === "owner" && field === COLUMNS) next.period = KEY;
  if (role === "owner" && m.owner === COLUMNS && field !== COLUMNS && next.period === KEY)
    next.period = "";
  for (const other of ROLES) if (other !== role && field && next[other] === field) next[other] = "";
  if (next.owner === WHOLE || next.owner === COLUMNS) next.name = "";
  if (isMatrix(next)) {
    next.dimension = "";
    if (!isMatrix(m)) next.measures = [blankMeasure(MATRIX_VALUE, "Reported value")];
  } else if (isMatrix(m)) next.measures = [];
  else next.measures = next.measures.filter((x) => x.field !== field);
  return next;
}
/** A fraction only makes sense for a percentage, so another unit resets that choice. */
export function withUnit(x: Measure, change: Partial<Measure>): Measure {
  const next = { ...x, ...change };
  if (next.unitField) next.unit = "";
  return next.unitField || next.unit === "%" ? next : { ...next, scale: "asStored" };
}

// ---- Saved choices --------------------------------------------------------------------
/**
 * Reads saved choices and checks them against the open file, by the same rules as the server.
 * The error says what does not fit.
 */
export function readMapping(text: string, groups: Group[], limit: number): Mapping {
  const wrong = (why: string) => new Error("These choices do not fit this file: " + why);
  if (text.length > limit) throw wrong("the file is too large.");
  let m: Mapping;
  try {
    m = JSON.parse(text);
  } catch {
    throw wrong("it is not a file with saved choices.");
  }
  const words = (o: object, keys: string[]) =>
    keys.every((k) => typeof ((o as Record<string, unknown>)[k] ?? "") === "string");
  if (!m || m.schema !== "srg-map/1" || !words(m, ["title", "collection", ...ROLES]))
    throw wrong("it is not a file with saved choices.");
  const group = groups.find((g) => g.path === m.collection);
  if (!group) throw wrong("it has no rows with the name " + groupLabel(m.collection ?? "") + ".");
  if (!m.title?.trim() || !m.owner) throw wrong("the report name or the participant is missing.");
  // Older files may leave out a choice that was not made.
  const map: Mapping = {
    ...m,
    name: m.name ?? "",
    period: m.period ?? "",
    dimension: m.dimension ?? "",
  };
  const keys = new Set(commonFields(group).map((f) => f.key));
  const known = (k: string) => !k || keys.has(k);
  const missing = (k: string) => wrong("the column " + plainName(k) + " is missing.");
  if (map.owner === COLUMNS && map.period === COLUMNS)
    throw wrong("the column names cannot be participants and periods at once.");
  if (map.owner === COLUMNS && !keys.has(KEY)) throw missing(KEY);
  if (![WHOLE, EACH_ROW, COLUMNS].includes(map.owner) && !known(map.owner)) throw missing(map.owner);
  if (map.period !== COLUMNS && !known(map.period)) throw missing(map.period);
  for (const k of [map.name, map.dimension]) if (!known(k)) throw missing(k);
  if (map.owner === WHOLE && map.name) throw wrong("the whole file cannot have a name column.");
  if (!Array.isArray(m.measures) || m.measures.length > MAX_MEASURES)
    throw wrong("it needs a list of at most " + MAX_MEASURES + " figures.");
  if (!m.measures.length && !isMatrix(map)) throw wrong("it has no figures.");
  const used = new Set<string>(ROLES.map((r) => map[r]));
  map.measures = m.measures.map((x) => {
    if (!x || !words(x, ["field", "label", "unit", "unitField"]) || !x.field?.startsWith("/") || !x.label)
      throw wrong("a figure is not complete.");
    if (used.has(x.field)) throw wrong("the column " + plainName(x.field) + " is used twice.");
    used.add(x.field);
    const out: Measure = { ...x, unit: x.unit ?? "", unitField: x.unitField ?? "" };
    if (!(isMatrix(map) && x.field === MATRIX_VALUE) && !keys.has(x.field)) throw missing(x.field);
    if (!known(out.unitField)) throw missing(out.unitField);
    if (!out.unit && !out.unitField && !map.auto) throw wrong(x.label + " has no unit.");
    if (!["asStored", "fraction"].includes(x.scale) || (x.scale === "fraction" && !out.unitField && out.unit !== "%"))
      throw wrong("how " + x.label + " is stored is not clear.");
    return out;
  });
  return map;
}
