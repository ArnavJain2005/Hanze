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
  "unit",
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
  const textFields = common.filter(
    (f) =>
      !f.numeric &&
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
      : match(OWNER_WORDS, true, [period, dimension, name]) ||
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
/** The first field that can supply a unit for the chosen numbers. */
/** Only real unit columns, so the list stays short. */
export function unitFields(fields: Field[]): Field[] {
  return fields.filter(
    (f) =>
      !f.numeric &&
      !f.vector &&
      UNIT_WORDS.includes(normalized(f.key)),
  );
}
export function unitFieldFor(fields: Field[]): string {
  const hits = fields.filter(
    (f) =>
      !f.numeric &&
      !f.vector &&
      UNIT_WORDS.includes(normalized(f.key)),
  );
  return hits.length === 1 ? hits[0].key : "";
}
export function newMeasure(field: Field, unitField = ""): Measure {
  return {
    field: field.key,
    label: plainName(field.key),
    unit: "",
    unitField,
    scale: "asStored",
  };
}
export function saveFile(f: File) {
  const url = URL.createObjectURL(f),
    a = document.createElement("a");
  a.href = url;
  a.download = f.name;
  document.body.append(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 30000);
}
