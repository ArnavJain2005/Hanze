// The report design: what undo brings back, what makes a report out of date, and what the server's
// answers may change.
import test from "node:test";
import assert from "node:assert/strict";
import { ReportDesign } from "../out/app/workspace-state.js";
import { paletteBlocks, stackBlocks } from "../out/features/report-editor/block-views.js";
import { parseLayout, tableItem } from "../out/layout.js";
import { SECTION_NAMES, goalsFor, sectionsForGoal } from "../out/shared/report-words.js";
import { groupListings } from "../out/shared/results.js";

const actors = ["a", "b", "c"].map((id) => ({ id, name: "Party " + id, role: "" }));
const info = {
  name: "file.json",
  profile: "reporting",
  sections: ["indicators", "statement", "returns", "metrics"],
  measures: [{ key: "m1", label: "Yield" }, { key: "m2", label: "Hours" }],
  actors,
  cashViews: actors.map((a) => ({
    actorId: a.id,
    rates: [{ key: "", label: "Own rate" }, { key: "0.05", label: "5%" }],
  })),
};
const visual = (type, more = {}) => ({
  type,
  kind: "bars",
  source: "indicators",
  title: "Chart " + type,
  caption: "",
  description: "",
  recommended: false,
  measures: [],
  defaultMeasures: [],
  minMeasures: 0,
  maxMeasures: 0,
  participants: actors,
  minParticipants: 2,
  note: "",
  inferred: false,
  ...more,
});
const answer = (visuals = [], tables = []) => ({ layoutVersion: 2, maxVisuals: 6, maxTables: 40, visuals, tables });
function open() {
  const calls = [];
  const d = new ReportDesign({ changed: (c) => calls.push(c), removed: (l) => calls.push("removed " + l) });
  d.open(info);
  d.start();
  d.applyCatalog(answer([visual("x")]), true);
  return { d, calls };
}
const state = (d) =>
  structuredClone({
    title: d.title, intro: d.intro, order: d.order, charts: d.charts, texts: d.texts, diagram: d.diagram,
    metrics: [...d.chosenMetrics], selected: [...d.selected], focus: d.focus, rate: d.rate,
    locale: d.locale, goal: d.goal, removed: d.removedTables,
  });

test("undo and redo bring back every choice that the report shows", () => {
  const { d } = open();
  const doc = { nodes: [{ id: "a", kind: "actor", name: "Party a" }], exchanges: [], elements: [], links: [] };
  const edits = [
    () => d.setTitle("Mine"),
    () => d.setIntro("Why"),
    () => d.addSection("statement"),
    () => d.add("new:paragraph", 0),
    () => d.setBlockText(d.order[0], "Hello"),
    () => d.toggleChart(visual("x")),
    () => d.setChartText("x", "caption", "Mind the gap"),
    () => d.toggleChartParticipant(visual("x"), "c"),
    () => d.addSection("metrics"),
    () => d.chooseMetric("m1"),
    () => d.setFocus("b"),
    () => d.setRate("0.05"),
    () => d.setLocale("de-DE"),
    () => d.toggleParticipant("a"),
    () => d.useDiagram(doc, ""),
    () => d.moveItem(0, 1),
    () => d.remove([d.order[0]]),
    () => d.setGoal("compare"),
  ];
  const states = [state(d)];
  for (const edit of edits) {
    edit();
    states.push(state(d));
    assert.notDeepEqual(states.at(-1), states.at(-2), edit.toString());
  }
  for (let i = edits.length - 1; i >= 0; i--) {
    d.undo();
    assert.deepEqual(state(d), states[i], "undo of " + edits[i]);
  }
  assert.equal(d.canUndo, false);
  for (let i = 1; i <= edits.length; i++) {
    d.redo();
    assert.deepEqual(state(d), states[i], "redo of " + edits[i - 1]);
  }
  assert.equal(d.canRedo, false);
});

test("every change to the report gives it a new revision", () => {
  const { d } = open();
  for (const change of [
    () => d.setTitle("t"), () => d.setIntro("i"), () => d.setLocale("de-DE"), () => d.setRate("0.05"),
    () => d.setFocus("c"), () => d.toggleParticipant("b"), () => d.selectAll(), () => d.chooseMetric("m2"),
    () => d.toggleChart(visual("x")), () => d.addSection("returns"), () => d.undo(), () => d.redo(),
  ]) {
    const before = d.revision;
    change();
    assert.ok(d.revision > before, change.toString());
  }
});

test("saved and unsaved follow the design, not the choices outside it", () => {
  const { d } = open();
  assert.equal(d.unsaved, false, "opening the editor is no work yet");
  d.setLocale("de-DE");
  d.setRate("0.05");
  assert.equal(d.unsaved, false, "a design does not hold the rate or the number style");
  d.setTitle("Mine");
  assert.equal(d.unsaved, true);
  d.markSaved();
  assert.equal(d.unsaved, false);
  d.undo();
  assert.equal(d.unsaved, true);
});

test("answers of the server add no undo step and never undo a choice", () => {
  const { d } = open();
  d.toggleChart(visual("x"));
  d.toggleChartParticipant(visual("x"), "c");
  assert.deepEqual(d.chart("x").participants, ["a", "b"]);
  // Party b leaves the report. One participant is too few, so the author has to choose.
  d.applyCatalog(answer([visual("x", { participants: [actors[0], actors[2]] })]), false);
  assert.deepEqual(d.chart("x").participants, ["a"]);
  assert.match(d.problem, /Chart x: Choose at least 2 participants/);
  assert.match(stackBlocks(d).find((b) => b.key === "visual:x").problem, /at least 2/);
  d.undo();
  assert.equal(d.chart("x").participants, undefined, "undo skips the answer of the server");
  // A chart that no longer fits is named.
  d.applyCatalog(answer([]), false);
  assert.match(d.catalogNote, /Chart x/);
  assert.equal(d.order.includes("visual:x"), false);
});

test("figures of a chart stay between its least and most", () => {
  const { d } = open();
  const o = visual("m", {
    measures: ["1", "2", "3"].map((key) => ({ key, label: key })),
    defaultMeasures: ["1", "2"], minMeasures: 2, maxMeasures: 2,
  });
  d.applyCatalog(answer([o]), false);
  d.toggleChart(o);
  assert.equal(d.canToggleMeasure(o, "1"), false, "one figure is too few");
  assert.equal(d.canToggleMeasure(o, "3"), false, "a third figure must not be dropped in silence");
  d.toggleMeasure(o, "3");
  assert.equal(d.chart("m").measures, undefined);
  const one = visual("p", { measures: o.measures, defaultMeasures: ["1"], minMeasures: 1, maxMeasures: 1 });
  d.applyCatalog(answer([o, one]), false);
  d.toggleChart(one);
  d.toggleMeasure(one, "3");
  assert.deepEqual(d.chart("p").measures, ["3"], "a single choice switches");
});

test("a table that was taken out stays out, and undo puts it back", () => {
  const { d } = open();
  const tables = ["111111111111", "222222222222"].map((key) => ({ section: "indicators", key, title: key }));
  d.applyCatalog(answer([], tables), false);
  d.toggleTables("indicators");
  const [one, two] = tables.map(tableItem);
  assert.deepEqual(d.order, [one, two]);
  d.remove([two]);
  d.applyCatalog(answer([], tables.slice(0, 1)), false);
  assert.equal(d.applyCatalog(answer([], tables), false), false);
  assert.deepEqual(d.order, [one]);
  assert.deepEqual(d.missingTables.map((t) => t.key), [tables[1].key]);
  d.undo();
  d.applyCatalog(answer([], tables), false);
  assert.deepEqual(d.order, [one, two]);
});

test("the full report can be taken back completely when it fails", () => {
  const { d } = open();
  d.setTitle("Mine");
  d.toggleParticipant("b");
  d.chooseMetric("m2");
  assert.deepEqual(d.leftOut, ["Party b", "Hours"]);
  const before = state(d);
  const { revision } = d;
  const backup = d.backup();
  d.fillWithEverything();
  assert.deepEqual([d.leftOut, d.selected.size], [[], 3]);
  d.applyCatalog(answer([visual("y", { recommended: true })]), true);
  assert.ok(d.chart("y"));
  d.restore(backup);
  assert.deepEqual(state(d), before);
  assert.equal(d.revision, revision, "the report on screen still shows this design");
  assert.equal(d.unsaved, true);
  d.undo();
  assert.ok(d.chosenMetrics.has("m2"), "older undo steps are still there");
});

test("a design survives saving and opening, with texts, charts and filters", () => {
  const { d } = open();
  d.setTitle("Mijn überzicht");
  d.addSection("metrics");
  d.chooseMetric("m2");
  d.add("new:paragraph", 0);
  d.setBlockText(d.order[0], "Vooraf");
  d.toggleChart(visual("x"));
  d.toggleChartParticipant(visual("x"), "a");
  const text = d.text();
  const { d: other } = open();
  other.openLayout(parseLayout(text, ["actors", ...info.sections], SECTION_NAMES, ["m1", "m2"]));
  other.applyCatalog(answer([visual("x")]), false);
  assert.equal(other.text(), text);
  assert.equal(other.unsaved, false);
  assert.equal(other.canUndo, false);
});

test("an invalid title keeps charts available, because the check uses its own", () => {
  const { d } = open();
  d.setTitle("a < b");
  assert.match(d.problem, /title/);
  assert.match(d.draftText(), /^# Report$/m);
  d.setTitle("ok");
  d.setIntro("# no");
  assert.match(d.problem, /introduction/);
});

test("the palette and the goals say what can be added", () => {
  const { d } = open();
  d.potential = [visual("far", { source: "returns" })];
  const blocks = paletteBlocks(d);
  const by = (key) => blocks.find((b) => b.key === key);
  assert.equal(by("indicators").used, true);
  assert.match(by("visual:far").note, /Also adds the table Each participant at its own rate/);
  d.add("visual:far");
  assert.deepEqual(d.order.slice(-2), ["returns", "visual:far"]);
  assert.deepEqual(goalsFor(["npv"], 1).map((g) => g.id), ["summary"]);
  assert.deepEqual(sectionsForGoal("compare", info.sections), ["actors", "indicators", "returns"].map((k) => k === "indicators" ? "indicators" : k));
});

test("results of a ZIP are grouped and searched", () => {
  const l = (entry, label, kind) => ({ entry, label, kind });
  const all = [l("1", "Alpha", "ledger"), l("2", "Beta", "evaluation"), l("3", "Gamma", "new")];
  assert.deepEqual(groupListings(all).map((g) => g.title), ["Several contract periods", "Dated payments only", "new"]);
  assert.deepEqual(groupListings(all, "dated").flatMap((g) => g.items.map((i) => i.entry)), ["1"]);
  assert.deepEqual(groupListings(all, "zzz"), []);
});
