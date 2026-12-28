import test from "node:test";
import assert from "node:assert/strict";
import {
  layoutText,
  introValid,
  layoutProblem,
  parseLayout,
  moveItem,
  placeChart,
  reconcile,
  chartProblem,
  chartSettings,
  textBlockValid,
  titleValid,
  unknownSettings,
  moveBlocks,
  insertBlocks,
  nearestGap,
  blocksThatTravel,
  splitSection,
  joinSection,
  reconcileTables,
  tableItem,
  sectionOf,
} from "../out/layout.js";
import { LIMITS } from "../out/limits.js";

const names = { actors: "Participants", npv: "Net value", trend: "Running total" };
const option = (type, extra = {}) => ({
  type,
  kind: "line",
  source: "trend",
  title: "Default " + type,
  caption: "Default caption",
  description: "",
  recommended: false,
  measures: [],
  defaultMeasures: [],
  minMeasures: 0,
  maxMeasures: 0,
  participants: [],
  minParticipants: 1,
  ...extra,
});

test("a layout with charts round-trips through the .srg text", () => {
  const layout = {
    title: "Board review",
    intro: "How did value develop?",
    order: ["visual:npv-bars", "npv", "trend", "visual:trend-line"],
    metrics: [],
    charts: [
      { type: "npv-bars", title: "Value at a glance", caption: "" },
      { type: "trend-line", title: "", caption: "", participants: ["a", "b"] },
    ],
  };
  const text = layoutText(layout, names);
  assert.ok(text.startsWith("!layout 2\n"));
  assert.ok(text.includes('!visual npv-bars {"type":"npv-bars","title":"Value at a glance"}'));
  assert.ok(text.includes("{{> visual trend-line}}"));
  const back = parseLayout(text, ["actors", "npv", "trend"], names, []);
  assert.deepEqual(back.order, layout.order);
  assert.equal(back.title, "Board review");
  assert.equal(back.intro, "How did value develop?");
  assert.deepEqual(back.charts[0], {
    type: "npv-bars",
    title: "Value at a glance",
    caption: "",
    measures: undefined,
    participants: undefined,
  });
  assert.deepEqual(back.charts[1].participants, ["a", "b"]);
});

test("older builder layouts without charts still open on screen", () => {
  const v1 = "# Old\n${modelName} · ${period}\n## Net value\n{{> npv}}\n";
  const back = parseLayout(v1, ["npv"], names, []);
  assert.deepEqual(back.order, ["npv"]);
  assert.deepEqual(back.charts, []);
});

test("unknown or inconsistent chart lines are not edited on screen", () => {
  const head = "!layout 2\n";
  const body = "# T\n${modelName} · ${period}\n## Net value\n{{> npv}}\n{{> visual a}}\n";
  for (const bad of [
    head + '!visual a {"type":"b"}\n' + body, // id and type differ
    head + "!visual a {not json}\n" + body,
    head + '!visual a {"type":"a","measures":"x"}\n' + body,
    head + "# T\n${modelName} · ${period}\n## Net value\n{{> npv}}\n{{> visual a}}\n", // undeclared
    '!visual a {"type":"a"}\n' + body, // no version line
    head + '!visual a {"type":"a"}\n# T\n${modelName} · ${period}\n## Net value\n{{> npv}}\n', // unplaced
  ])
    assert.equal(parseLayout(bad, ["npv"], names, []), undefined, bad);
});

test("defaults are left out of saved settings", () => {
  const o = option("period-bars", {
    defaultMeasures: ["A", "B"],
    participants: [{ id: "x" }, { id: "y" }],
  });
  assert.deepEqual(
    chartSettings({ type: "period-bars", title: o.title, caption: "", measures: ["B", "A"], participants: ["y", "x"] }, o),
    { type: "period-bars" },
  );
  assert.deepEqual(
    chartSettings({ type: "period-bars", title: "", caption: "", measures: ["A"], participants: ["x"] }, o),
    { type: "period-bars", measures: ["A"], participants: ["x"] },
  );
});

test("canvas moves, chart placement and catalog reconciliation", () => {
  assert.deepEqual(moveItem(["a", "b", "c"], 2, 0), ["c", "a", "b"]);
  const same = ["a"];
  assert.equal(moveItem(same, 0, 3), same);
  assert.deepEqual(placeChart(["npv", "visual:x", "trend"], "y", "npv"), [
    "npv",
    "visual:x",
    "visual:y",
    "trend",
  ]);
  assert.deepEqual(placeChart(["npv"], "y", "cash"), ["npv", "visual:y"]);

  const catalog = [
    option("trend-line", {
      participants: [{ id: "a" }, { id: "b" }],
      minParticipants: 2,
      measures: [{ key: "m1", label: "M1" }],
      maxMeasures: 1,
    }),
  ];
  const { charts, dropped } = reconcile(
    [
      { type: "trend-line", title: "", caption: "", measures: ["gone"], participants: ["a", "excluded"] },
      { type: "npv-bars", title: "", caption: "" },
    ],
    catalog,
  );
  assert.deepEqual(dropped, ["npv-bars"]);
  assert.equal(charts.length, 1);
  // Changed on purpose: a restricted chart used to fall back to the default figure and to every
  // participant, which showed something the author never chose. It now asks the author.
  assert.deepEqual(charts[0].measures, [], "no other figure takes the place of a lost one");
  assert.deepEqual(charts[0].participants, ["a"], "a restricted chart never grows to everyone");
  assert.match(chartProblem(charts[0], catalog[0]), /Choose a figure/);
  assert.match(
    chartProblem({ ...charts[0], measures: ["m1"] }, catalog[0]),
    /at least 2 participants/,
  );
});

test("headings and paragraphs round-trip between tables and charts", () => {
  const layout = {
    title: "T",
    intro: "Why?",
    order: ["text:7", "npv", "text:8", "visual:npv-bars", "text:9", "text:10"],
    metrics: [],
    charts: [{ type: "npv-bars", title: "", caption: "" }],
    texts: [
      { id: "7", kind: "heading", text: "Net value" }, // same words as a section heading
      { id: "8", kind: "paragraph", text: " Read the chart next. " },
      { id: "9", kind: "heading", text: "Next steps" },
      { id: "10", kind: "paragraph", text: "" }, // nothing to print
    ],
  };
  const back = parseLayout(layoutText(layout, names), ["npv"], names, []);
  assert.deepEqual(back.order, ["text:1", "npv", "text:2", "visual:npv-bars", "text:3"]);
  assert.deepEqual(back.texts, [
    { id: "1", kind: "heading", text: "Net value" },
    { id: "2", kind: "paragraph", text: "Read the chart next." },
    { id: "3", kind: "heading", text: "Next steps" },
  ]);
});

test("text blocks cannot carry layout commands or markup", () => {
  const p = (text) => textBlockValid({ id: "1", kind: "paragraph", text });
  assert.ok(p("Plain words, 50% & more!"));
  for (const bad of ["# title", " !metric x", "{{> npv}}", "${period}", "<b>", "a\tb", "x".repeat(401)])
    assert.equal(p(bad), false, bad);
  assert.ok(textBlockValid({ id: "1", kind: "heading", text: "# 1 priority" }));
});

test("version 1 files with custom text stay in the text editor", () => {
  const v1 = "# Old\n${modelName} · ${period}\nIntro\nMore words\n## Net value\n{{> npv}}\n";
  assert.equal(parseLayout(v1, ["npv"], names, []), undefined);
});

test("blocks snap into gaps", () => {
  const o = ["a", "b", "c", "d"];
  assert.deepEqual(moveBlocks(o, 0, 1, 4), ["b", "c", "d", "a"]);
  assert.deepEqual(moveBlocks(o, 3, 1, 1), ["a", "d", "b", "c"]);
  assert.deepEqual(moveBlocks(o, 0, 2, 3), ["c", "a", "b", "d"]);
  for (const gap of [1, 2, -1, 5]) assert.equal(moveBlocks(o, 1, 1, gap), o, "gap " + gap);
  assert.deepEqual(insertBlocks(o, ["x", "b"], 1), ["a", "x", "b", "c", "d"]);
  assert.equal(nearestGap([10, 30], 5), 0);
  assert.equal(nearestGap([10, 30], 20), 1);
  assert.equal(nearestGap([10, 30], 99), 2);
  assert.equal(nearestGap([], 5), 0);
  // Whatever the travel rule is, it takes the grabbed block and stays inside the stack.
  for (let i = 0; i < o.length; i++) {
    const n = blocksThatTravel(o, i);
    assert.ok(n >= 1 && i + n <= o.length);
  }
});

const key = (n) => String(n).padStart(12, "0");
const tbl = (section, n) => ({ section, key: key(n), title: "Table " + n });

test("single tables round-trip between charts and text", () => {
  const layout = {
    title: "T",
    intro: "Why?",
    order: [
      "table:trend/" + key(2),
      "visual:npv-bars",
      "table:trend/" + key(1), // continues under the same heading
      "npv",
      "table:trend/" + key(3),
      "text:1",
      "table:trend/" + key(4), // a heading in between starts the section again
    ],
    metrics: [],
    charts: [{ type: "npv-bars", title: "", caption: "" }],
    texts: [{ id: "1", kind: "heading", text: "Running total" }],
  };
  const text = layoutText(layout, names);
  assert.equal(text.match(/^## Running total$/gm).length, 4, "3 section headings and 1 of the author's");
  const back = parseLayout(text, ["npv", "trend"], names, []);
  assert.deepEqual(back.order, layout.order);
  assert.equal(layoutText({ ...layout, ...back }, names), text);
});

test("inconsistent single tables are not edited on screen", () => {
  const head = "!layout 2\n# T\n${modelName} · ${period}\n";
  const one = "{{> table trend " + key(1) + "}}\n";
  const ok = (body, h = head) => parseLayout(h + body, ["npv", "trend"], names, []);
  assert.ok(ok("## Running total\n" + one));
  for (const bad of [
    one, // no section heading
    "## Net value\n" + one,
    "## Running total\n" + one + one,
    "## Running total\n" + one + "## Running total\n{{> trend}}\n",
    "## Running total\n{{> trend}}\n" + one,
    "## Money\n{{> table money " + key(1) + "}}\n",
  ])
    assert.equal(ok(bad), undefined, bad);
  assert.equal(ok("## Running total\n" + one, head.replace("!layout 2\n", "")), undefined);
});

test("sections split into tables and join again", () => {
  const tables = [tbl("trend", 1), tbl("trend", 2), tbl("npv", 9)];
  const [a, b] = tables.map(tableItem);
  assert.equal(sectionOf(a), "trend");
  assert.equal(sectionOf("npv"), "npv");
  assert.equal(sectionOf("visual:x"), "");
  const split = splitSection(["npv", "trend", "visual:x"], "trend", tables);
  assert.deepEqual(split, ["npv", a, b, "visual:x"]);
  assert.deepEqual(splitSection(["npv"], "npv", tables), ["npv"], "one table has nothing to split");
  assert.deepEqual(joinSection([b, "npv", a], "trend"), ["trend", "npv"]);
  assert.deepEqual(placeChart([a, "npv", b], "x", "trend"), [a, "npv", b, "visual:x"]);
});

test("single tables follow the participant selection", () => {
  const all = [tbl("trend", 1), tbl("trend", 2), tbl("trend", 3)];
  const [a, b, c] = all.map(tableItem);
  // The user removed b; it stays removed.
  assert.deepEqual(reconcileTables([a, "npv", c], all, all), { order: [a, "npv", c], dropped: 0, added: 0, skipped: 0 });
  // Participant 3 leaves, then comes back.
  const less = reconcileTables([a, "npv", c], all, all.slice(0, 2));
  assert.deepEqual(less, { order: [a, "npv"], dropped: 1, added: 0, skipped: 0 });
  assert.deepEqual(reconcileTables(less.order, all.slice(0, 2), all).order, [a, c, "npv"]);
  // A reopened file knows only its own tables, so nothing is added to it.
  assert.deepEqual(reconcileTables([a], [], all).order, [a]);
  // Whole sections already show every table.
  assert.deepEqual(reconcileTables(["trend"], all.slice(0, 1), all).order, ["trend"]);
});

test("an edited e3value diagram is kept with the design", () => {
  const diagram = {
    nodes: [
      { id: "a", kind: "actor", name: "Shop" },
      { id: "b", kind: "segment", name: "Buyers" },
    ],
    exchanges: [
      { id: "x1", from: "a", to: "b", flows: [{ label: "Bread", back: false, money: false }] },
    ],
    elements: [],
    links: [],
  };
  const layout = {
    title: "Review",
    intro: "",
    order: ["npv", "visual:diagram"],
    metrics: [],
    charts: [{ type: "diagram", title: "", caption: "" }],
    diagram,
  };
  const text = layoutText(layout, names);
  assert.deepEqual(parseLayout(text, ["npv"], names, []).diagram, diagram);
  // Without the diagram block there is nothing to draw it in.
  const without = layoutText({ ...layout, order: ["npv"], charts: [] }, names);
  assert.ok(!without.includes("!diagram"));
  assert.equal(parseLayout(text.replace('"name":"Shop"', '"name":""'), ["npv"], names, []), undefined);
});

const HEAD = "!layout 2\n# T\n${modelName} · ${period}\n";

test("a paragraph after an empty introduction stays a paragraph in its place", () => {
  const layout = {
    title: "T",
    intro: "",
    order: ["text:1", "npv"],
    metrics: [],
    charts: [],
    texts: [{ id: "1", kind: "paragraph", text: "Read this first." }],
  };
  const text = layoutText(layout, names);
  const back = parseLayout(text, ["npv"], names, []);
  assert.equal(back.intro, "");
  assert.deepEqual(back.order, ["text:1", "npv"]);
  assert.equal(back.texts[0].text, "Read this first.");
  assert.equal(layoutText({ ...layout, ...back }, names), text);
  // The same words as an introduction come back as one.
  const intro = layoutText({ ...layout, intro: "Read this first.", order: ["npv"], texts: [] }, names);
  assert.equal(parseLayout(intro, ["npv"], names, []).intro, "Read this first.");
});

test("titles, introductions and texts cannot pass for layout commands", () => {
  for (const bad of ["!metric x", "# Other title", "  !visual a {}", "{{> npv}}", "a\u0000b", "a\ud800"])
    assert.equal(introValid(bad), false, JSON.stringify(bad));
  assert.ok(introValid("Costs #1 and more!"));
  assert.equal(titleValid("two\nlines"), false);
  assert.equal(textBlockValid({ kind: "paragraph", text: " # not a heading" }), false);
});

test("a design with settings this screen does not know stays text and names them", () => {
  const body = (s) => HEAD.replace("# T", "!visual npv-bars " + s + "\n# T") + "\n## Net value\n{{> npv}}\n{{> visual npv-bars}}\n";
  const known = body('{"type":"npv-bars","confirmed":true}');
  assert.equal(parseLayout(known, ["npv"], names, []).charts[0].confirmed, true);
  assert.deepEqual(unknownSettings(known), []);
  const custom = body('{"type":"npv-bars","color":"red"}');
  assert.equal(parseLayout(custom, ["npv"], names, []), undefined);
  assert.deepEqual(unknownSettings(custom), ["color"]);
  assert.equal(parseLayout(body("null"), ["npv"], names, []), undefined);
});

test("a design that the server would refuse for its size is named before it is saved", () => {
  const base = { title: "T", intro: "", order: ["npv"], metrics: [], charts: [], texts: [] };
  assert.equal(layoutProblem(layoutText(base, names)), "");
  const types = Array.from({ length: 7 }, (_, i) => "chart-" + String.fromCharCode(97 + i));
  const charts = types.map((type) => ({ type, title: "", caption: "" }));
  const order = ["npv", ...types.map((t) => "visual:" + t)];
  assert.match(layoutProblem(layoutText({ ...base, charts, order }, names)), /6 charts/);
  assert.equal(layoutProblem(layoutText({ ...base, charts: charts.slice(1), order }, names)), "");
  const tables = Array.from({ length: 41 }, (_, i) => tableItem(tbl("trend", i + 1)));
  assert.match(layoutProblem(layoutText({ ...base, order: tables }, names)), /40 single tables/);
  assert.equal(layoutProblem(layoutText({ ...base, order: tables.slice(1) }, names)), "");
  const long = [{ type: "chart-a", title: "", caption: "", participants: Array(40).fill("x".repeat(60)) }];
  assert.match(layoutProblem(layoutText({ ...base, charts: long, order: order.slice(0, 2) }, names)), /too long/);
});

test("the size of a design is counted in UTF-8 bytes, not in characters", () => {
  const limits = { ...LIMITS, layoutBytes: 100, lineCharacters: 1000 };
  assert.equal(layoutProblem("a".repeat(100), limits), "");
  assert.notEqual(layoutProblem("a".repeat(101), limits), "");
  assert.equal(layoutProblem("é".repeat(50), limits), "");
  assert.notEqual(layoutProblem("é".repeat(51), limits), "", "51 characters, but 102 bytes");
  assert.notEqual(layoutProblem("能".repeat(34), limits), "");
});

test("removed tables stay removed and additions stop at the limit", () => {
  const all = [1, 2, 3, 4].map((i) => tbl("trend", i));
  const [a, b, c, d] = all.map(tableItem);
  // The author removed b, then its participant left and came back.
  const less = [all[0], all[2]];
  assert.deepEqual(reconcileTables([a, c], less, all.slice(0, 3), [b]).order, [a, c]);
  assert.deepEqual(reconcileTables([a, c], less, all.slice(0, 3)).order, [a, c, b]);
  const full = reconcileTables([a], [all[0]], all, [], 2);
  assert.deepEqual([full.order, full.added, full.skipped], [[a, b], 1, 2]);
  // Every table of a split section is replaced: the new ones take its place.
  assert.deepEqual(reconcileTables(["npv", a, "cash"], [all[0]], [all[3]]).order, ["npv", d, "cash"]);
});

test("charts keep to the number of figures that they can show", () => {
  const o = option("multi", {
    measures: ["a", "b", "c", "d"].map((key) => ({ key, label: key, alias: key.toUpperCase() })),
    defaultMeasures: ["a", "b"],
    minMeasures: 2,
    maxMeasures: 3,
    participants: [],
    minParticipants: 0,
  });
  const chart = (measures) => ({ type: "multi", title: "", caption: "", measures });
  assert.equal(chartProblem(chart(undefined), o), "");
  assert.match(chartProblem(chart(["a"]), o), /at least 2 figures/);
  assert.match(chartProblem(chart(["a", "b", "c", "d"]), o), /at most 3 figures/);
  // A design of an earlier version names a figure by its label.
  assert.deepEqual(reconcile([chart(["B", "c"])], [o]).charts[0].measures, ["b", "c"]);
});
