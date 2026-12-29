// Saved choices for how a file is read: every kind the app makes must open again.
import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import {
  isMatrix, participantFields, readMapping, suggest, withRole, withUnit,
} from "../out/mapping.js";

const LIMIT = 20_000;
const field = (key, sample = "x", more = {}) => ({
  key, sample, numeric: /^-?[\d.]+$/.test(sample), vector: false, periodLike: false, present: 4, ...more,
});
const group = (path, fields) => ({ path, count: 4, fields });
const example = (name) => readFileSync(new URL("../../try-it/" + name, import.meta.url), "utf8");
const base = (more) => ({
  schema: "srg-map/1", title: "T", collection: "$[]", owner: "/id", name: "", period: "", dimension: "",
  measures: [{ field: "/v", label: "V", unit: "EUR", unitField: "", scale: "asStored" }], ...more,
});
const rows = [group("$[]", [field("/id"), field("/v", "1"), field("/uom"), field("/w", "2"), field("/some", "3", { present: 2 })])];
const read = (m, groups = rows) => readMapping(JSON.stringify(m), groups, LIMIT);

test("the bundled choices open with their files, parents and dictionary keys included", () => {
  const files = {
    "partner-ledger": group("$/ledger[]", ["/partnerCode", "/displayName", "/fiscalYear", "/performance/balanceAfterFees", "/performance/yieldMWh"].map((k) => field(k))),
    "site-readings": group("$/meters{key}", [field("@key"), field("^/windows", "2028-Q1", { vector: true }), field("/observed", "0.6", { vector: true })]),
    "workshop-log": group("$[]/checks[]", ["^/team", "/bucket", "/what", "/reading", "/uom"].map((k) => field(k))),
  };
  for (const [name, g] of Object.entries(files)) {
    const text = example(name + ".mapping.json");
    assert.deepEqual(readMapping(text, [g], LIMIT), JSON.parse(text), name);
  }
});

test("choices for rows, for the whole file and for matrices open again", () => {
  assert.equal(read(base({ owner: "@row" })).owner, "@row");
  assert.equal(read(base({ owner: "@dataset" })).owner, "@dataset");
  const value = [{ field: "/value", label: "Reported value", unit: "", unitField: "", scale: "asStored" }];
  const periods = base({ period: "@columns", measures: value, auto: true });
  assert.deepEqual(read(periods), periods);
  const keyed = [group("$[]", [field("@key", "2027"), field("/North", "1")])];
  const people = base({ owner: "@columns", period: "@key", measures: value, auto: true });
  assert.deepEqual(read(people, keyed), people);
  assert.throws(() => read(people), /Name is missing/);
  assert.throws(() => read(base({ owner: "@columns", period: "@columns" }), keyed), /at once/);
});

test("choices that would fail on the server say why", () => {
  const m = base().measures[0];
  for (const [bad, why] of [
    [{ schema: "srg-map/2" }, /not a file with saved choices/],
    [{ collection: "$/other[]" }, /no rows/],
    [{ owner: "/gone" }, /Gone is missing/],
    [{ owner: "/some" }, /Some is missing/],
    [{ owner: "@dataset", name: "/id" }, /name column/],
    [{ measures: [] }, /no figures/],
    [{ measures: Array(25).fill(m) }, /at most 24/],
    [{ measures: [m, m] }, /used twice/],
    [{ dimension: "/v" }, /used twice/],
    [{ measures: [{ ...m, unit: "" }] }, /no unit/],
    [{ measures: [{ ...m, unitField: "/gone" }] }, /Gone is missing/],
    [{ measures: [{ ...m, scale: "fraction" }] }, /is stored/],
    [{ measures: [{ ...m, field: "/value" }] }, /Value is missing/],
  ])
    assert.throws(() => read(base(bad)), why, JSON.stringify(bad));
  assert.throws(() => readMapping("{", rows, LIMIT), /not a file/);
  assert.throws(() => readMapping("null", rows, LIMIT), /not a file/);
  assert.throws(() => readMapping(" ".repeat(LIMIT + 1), rows, LIMIT), /too large/);
  assert.equal(read(base({ measures: [{ ...m, unit: "%", scale: "fraction" }] })).measures[0].scale, "fraction");
});

test("numbers can identify a participant, and unit columns cannot", () => {
  const g = group("$[]", [field("/siteId", "104"), field("/share", "0.4"), field("/unit", "EUR"), field("/label", "North"), field("/list", "1", { vector: true })]);
  assert.deepEqual(participantFields(g).map((f) => f.key), ["/label", "/siteId"]);
  // A unit column alone is no participant, although it is the only text.
  assert.equal(suggest(group("$[]", [field("/unit", "EUR"), field("/v", "1")]), "t").owner, "");
});

test("a column has one role, and a figure has none", () => {
  let m = base({ period: "/w", dimension: "/uom" });
  m = withRole(m, "owner", "/uom");
  assert.deepEqual([m.owner, m.dimension], ["/uom", ""]);
  m = withRole(m, "period", "/v");
  assert.deepEqual(m.measures, [], "the period is not a figure too");
  assert.equal(withRole(base({ name: "/uom" }), "owner", "@dataset").name, "");
  const matrix = withRole(base(), "period", "@columns");
  assert.ok(isMatrix(matrix));
  assert.equal(matrix.measures[0].field, "/value");
  assert.deepEqual(withRole(matrix, "period", "").measures, []);
  const people = withRole(base(), "owner", "@columns");
  assert.equal(people.period, "@key");
  assert.equal(withRole(people, "owner", "/id").period, "");
});

test("only a percentage can be stored as a fraction", () => {
  const share = { ...base().measures[0], unit: "%", scale: "fraction" };
  assert.equal(withUnit(share, { unit: "EUR" }).scale, "asStored");
  assert.equal(withUnit(share, { label: "Share" }).scale, "fraction");
  assert.deepEqual(withUnit(share, { unitField: "/uom" }), { ...share, unit: "", unitField: "/uom" });
});
