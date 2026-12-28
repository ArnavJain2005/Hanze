import test from "node:test";
import assert from "node:assert/strict";
import {
  addActivity,
  addMark,
  addParticipant,
  adopt,
  canConnect,
  compareParticipants,
  connect,
  docValid,
  dropParticipants,
  editExchange,
  editFlow,
  exchangeName,
  move,
  pathEnds,
  readDoc,
  remove,
  resize,
  toggleLink,
  unplaced,
} from "../out/e3doc.js";

const base = () => ({
  nodes: [
    { id: "a", kind: "actor", name: "Shop", x: 0, y: 0, w: 200, h: 100 },
    { id: "v", kind: "activity", name: "Selling", parent: "a" },
    { id: "b", kind: "segment", name: "Buyers", x: 400, y: 0, w: 200, h: 100 },
    { id: "c", kind: "actor", name: "Maker", x: 0, y: 300, w: 200, h: 100 },
  ],
  exchanges: [
    { id: "x1", from: "v", to: "b", flows: [{ label: "Bread", back: false, money: false }] },
    { id: "x2", from: "c", to: "v", flows: [{ label: "Flour", back: false, money: false }] },
  ],
  elements: [{ id: "n1", kind: "need", name: "Eat", parent: "b" }],
  links: [
    { a: "n1", b: "x1:to" },
    { a: "x1:from", b: "x2:to" },
  ],
});

test("a new exchange gives something and gets money back", () => {
  const { doc, id } = connect(base(), "b", "c");
  const x = doc.exchanges.find((e) => e.id === id);
  assert.deepEqual(
    x.flows.map((f) => [f.back, f.money]),
    [
      [false, false],
      [true, true],
    ],
  );
  assert.equal(exchangeName(doc, x), "Buyers ↔ Maker");
});

test("a participant cannot exchange with itself or its own activity", () => {
  const d = base();
  assert.equal(canConnect(d, "a", "a"), false);
  assert.equal(canConnect(d, "a", "v"), false);
  assert.equal(canConnect(d, "v", "a"), false);
  assert.equal(connect(d, "a", "gone"), undefined);
  assert.equal(canConnect(d, "a", "b"), true);
});

test("edits leave the older diagram alone, so undo can return to it", () => {
  const d = base();
  const before = JSON.stringify(d);
  editFlow(d, "x1", 0, { label: "Cake", back: true });
  move(d, "a", 50, 60);
  remove(d, "a");
  toggleLink(d, "n1", "x1:to");
  addMark(addActivity(addParticipant(d, "actor").doc, "b").doc, "boundary", "b");
  assert.equal(JSON.stringify(d), before);
});

test("removing a participant takes its activities, exchanges, signs and paths along", () => {
  const d = remove(base(), "a");
  assert.deepEqual(
    d.nodes.map((n) => n.id),
    ["b", "c"],
  );
  assert.deepEqual(d.exchanges, []);
  assert.equal(d.elements.length, 1);
  assert.deepEqual(d.links, []);
  assert.deepEqual(dropParticipants(base(), ["b", "unknown"]).elements, []);
});

test("a path stays inside one participant", () => {
  const d = base();
  assert.deepEqual(pathEnds(d, "x1:from"), ["x2:to"]);
  assert.deepEqual(pathEnds(d, "n1"), ["x1:to"]);
  // The first exchange now ends at the maker, so the buyers' need cannot lead to it.
  const moved = editExchange(d, "x1", { to: "c" });
  assert.deepEqual(moved.links, [{ a: "x1:from", b: "x2:to" }]);
});

test("new ids never repeat one in the diagram", () => {
  const one = addParticipant(base(), "segment");
  const two = addParticipant(one.doc, "actor");
  assert.notEqual(one.id, two.id);
});

test("positions stay within the page the server accepts", () => {
  const d = move(resize(base(), "a", 9999, 1), "a", -99999, 12.6);
  const a = d.nodes[0];
  assert.deepEqual([a.x, a.y, a.w, a.h], [-3500, 13, 700, 74]);
  assert.equal(
    unplaced(d).nodes.some((n) => "x" in n || "w" in n),
    false,
  );
});

test("the server's places are used only for parts without one", () => {
  const { doc, id } = addParticipant(base(), "actor");
  const placed = {
    ...doc,
    nodes: doc.nodes.map((n) => ({ ...n, x: 7, y: 8, w: 190, h: 90 })),
  };
  const d = adopt(doc, placed);
  assert.equal(d.nodes.find((n) => n.id === id).x, 7);
  assert.equal(d.nodes.find((n) => n.id === "a").x, 0);
});

test("a saved diagram is read back, and anything else is refused", () => {
  assert.deepEqual(readDoc(JSON.stringify(base())), base());
  for (const bad of ["", "null", "[]", "{}", '{"nodes":[]}', '{"nodes":[{"name":"x"}],"more":[]}'])
    assert.equal(readDoc(bad), undefined, bad);
  const unnamed = base();
  unnamed.nodes[0].name = " ";
  assert.equal(docValid(unnamed), false);
  const markup = base();
  markup.exchanges[0].flows[0].label = "<b>";
  assert.equal(docValid(markup), false);
});

test("a saved diagram belongs to a file only when IDs and names agree", () => {
  const actors = [{ id: "actor-1", name: "Baker" }, { id: "actor-2", name: "Miller" }, { id: "actor-3", name: "Farmer" }];
  const drawn = (...nodes) => ({
    nodes: nodes.map(([id, name]) => ({ id, name, kind: "actor" })), exchanges: [], elements: [], links: [],
  });
  const check = (...nodes) => compareParticipants(drawn(...nodes), actors);
  assert.equal(check(["actor-1", "Baker"], ["actor-2", "Miller"]), "same");
  assert.equal(check(["actor-1", "Baker"], ["p1", "Added by hand"], ["__other__", "Others"]), "same");
  assert.equal(check(["actor-1", "Baker"], ["actor-2", "Renamed by the author"]), "same");
  assert.equal(check(["actor-1", "Baker"], ["actor-9", "Stranger"]), "different");
  assert.equal(check(["actor-1", "Bank"], ["actor-2", "Insurer"]), "unsure", "the same IDs in another file");
  assert.equal(check(["p1", "Only added"]), "unsure");
});
