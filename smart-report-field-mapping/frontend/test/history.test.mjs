import test from "node:test";
import assert from "node:assert/strict";
import {
  createHistory,
  pushHistory,
  undoHistory,
  redoHistory,
  canUndo,
  canRedo,
} from "../out/history.js";

test("undo and redo walk backwards and forwards without losing snapshots", () => {
  let h = createHistory(10);
  assert.equal(canUndo(h), false);
  assert.equal(canRedo(h), false);

  h = pushHistory(h, { step: 1, title: "First" });
  h = pushHistory(h, { step: 2, title: "Second" });
  assert.equal(canUndo(h), true);
  assert.equal(canRedo(h), false);

  const u1 = undoHistory(h, { step: 3, title: "Third" });
  h = u1.state;
  assert.deepEqual(u1.snapshot, { step: 2, title: "Second" });
  assert.equal(canRedo(h), true);

  const u2 = undoHistory(h, { step: 2, title: "Second" });
  h = u2.state;
  assert.deepEqual(u2.snapshot, { step: 1, title: "First" });
  assert.equal(canUndo(h), false);

  const r1 = redoHistory(h, { step: 1, title: "First" });
  h = r1.state;
  assert.deepEqual(r1.snapshot, { step: 2, title: "Second" });

  const r2 = redoHistory(h, { step: 2, title: "Second" });
  h = r2.state;
  assert.deepEqual(r2.snapshot, { step: 3, title: "Third" });
  assert.equal(canRedo(h), false);
});

test("a new change clears the redo stack and respects the history limit", () => {
  let h = createHistory(2);
  h = pushHistory(h, "a");
  h = pushHistory(h, "b");
  h = pushHistory(h, "c");
  assert.deepEqual(h.past, ["b", "c"]);

  const u = undoHistory(h, "d");
  h = u.state;
  assert.equal(canRedo(h), true);

  h = pushHistory(h, "c-edited");
  assert.equal(canRedo(h), false);
});
