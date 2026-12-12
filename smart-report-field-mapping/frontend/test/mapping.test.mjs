import test from "node:test";
import assert from "node:assert/strict";
import { suggest, unitFieldFor, newMeasure, plainName, describeField, groupLabel, unitFields } from "../out/mapping.js";

const field = (key, sample, numeric, extra = {}) => ({
  key,
  sample,
  numeric,
  vector: false,
  periodLike: false,
  present: 4,
  ...extra,
});

test("a team on the parent record becomes the participant", () => {
  const group = {
    path: "$[]/checks[]",
    count: 4,
    fields: [
      field("^/team", "West workshop", false),
      field("/bucket", "2028-06", false, { periodLike: true }),
      field("/what", "Repairs", false),
      field("/reading", "42", true),
      field("/uom", "jobs", false),
    ],
  };
  const m = suggest(group, "workshop-log");
  assert.equal(m.owner, "^/team");
  assert.equal(m.period, "/bucket");
  assert.equal(m.dimension, "/what");
  assert.equal(unitFieldFor(group.fields), "/uom");
  assert.equal(newMeasure(group.fields[3], "/uom").unitField, "/uom");
});

test("a dictionary key is the participant and a parent axis is the period", () => {
  const group = {
    path: "$/meters{key}",
    count: 4,
    fields: [
      field("@key", "Birch", false),
      field("^/windows", "2028-Q1", false, { vector: true, periodLike: true }),
      field("/observed", "0.64", true, { vector: true }),
    ],
  };
  const m = suggest(group, "site-readings");
  assert.equal(m.owner, "@key");
  assert.equal(m.period, "^/windows");
  assert.equal(m.name, "");
});

test("a flat ledger still reads its code, name and year", () => {
  const group = {
    path: "$/ledger[]",
    count: 4,
    fields: [
      field("/partnerCode", "COOP-71", false),
      field("/displayName", "Cedar cooperative", false),
      field("/fiscalYear", "2027", false, { periodLike: true }),
      field("/performance/balanceAfterFees", "3150.75", true),
    ],
  };
  const m = suggest(group, "partner-ledger");
  assert.equal(m.owner, "/partnerCode");
  assert.equal(m.name, "/displayName");
  assert.equal(m.period, "/fiscalYear");
});

test("a single unnamed text field on the parent is still chosen", () => {
  const group = {
    path: "$[]/rows[]",
    count: 4,
    fields: [
      field("^/owner", "Alpha", false),
      field("/date", "2028-01", false, { periodLike: true }),
      field("/amount", "10", true),
    ],
  };
  assert.equal(suggest(group, "x").owner, "^/owner");
});

test("screen names are plain words, never file paths", () => {
  assert.equal(plainName("^/team"), "Team");
  assert.equal(plainName("/bucket"), "Period");
  assert.equal(plainName("/uom"), "Unit");
  assert.equal(plainName("/what"), "Kind");
  assert.equal(plainName("/performance/balanceAfterFees"), "Balance after fees");
  assert.equal(plainName("@key"), "Name");
  assert.equal(describeField("/reading", "42"), "Reading · 42");
  assert.equal(groupLabel("$[]/checks[]"), "Checks");
  assert.equal(groupLabel("$[]"), "Whole file");
});

test("only real unit columns appear in the unit list", () => {
  const fields = [
    field("^/team", "West workshop", false),
    field("/bucket", "2028-06", false, { periodLike: true }),
    field("/what", "Repairs", false),
    field("/reading", "42", true),
    field("/uom", "jobs", false),
  ];
  assert.deepEqual(unitFields(fields).map((f) => f.key), ["/uom"]);
});

test("no unit field means no unit source", () => {
  const group = {
    path: "$[]",
    count: 4,
    fields: [field("/id", "A", false), field("/value", "1", true)],
  };
  assert.equal(unitFieldFor(group.fields), "");
  assert.equal(newMeasure(group.fields[1]).unitField, "");
});
