// Requests that finish in another order than they started. Every answer is held back by hand, so
// no test depends on time.
import test from "node:test";
import assert from "node:assert/strict";
import { RequestError } from "../out/api.js";
import { LatestRequest } from "../out/shared/latest.js";
import { VisualCatalogService } from "../out/services/visual-catalog.service.js";
import { ReportGenerationService } from "../out/services/report-generation.service.js";
import { openModel } from "../out/services/model-upload.service.js";
import { WorkspaceHistory } from "../out/services/workspace-history.service.js";

const held = () => {
  let resolve, reject;
  const promise = new Promise((a, b) => ([resolve, reject] = [a, b]));
  return { promise, resolve, reject };
};
/** Lets every promise that is ready run. */
const settle = () => new Promise((r) => setImmediate(r));

test("only the newest request counts, and older ones are cancelled", async () => {
  const latest = new LatestRequest();
  const [a, b] = [held(), held()];
  let signal;
  const first = latest.run((s) => ((signal = s), a.promise));
  const second = latest.run(() => b.promise);
  assert.equal(signal.aborted, true);
  b.resolve("new");
  assert.deepEqual(await second, { current: true, value: "new" });
  a.resolve("old");
  assert.deepEqual(await first, { current: false });
  assert.equal(latest.pending, false);

  // A late failure of an old request is no failure of the new one.
  const c = held();
  const third = latest.run(() => c.promise);
  latest.cancel();
  c.reject(new Error("aborted"));
  assert.deepEqual(await third, { current: false });
  await assert.rejects(latest.run(async () => Promise.reject(new Error("real"))), /real/);
});

function catalogHost() {
  const asked = [];
  const host = {
    now: "one",
    applied: [],
    everythingApplied: [],
    failures: [],
    again: 0,
    draft: () => {
      const answer = held();
      asked.push({ for: host.now, ...answer });
      return host.now && { key: host.now, ask: () => answer.promise };
    },
    everything: () => undefined,
    apply: (answer, recommend) => (host.applied.push([answer, recommend]), host.again-- > 0),
    applyEverything: (o) => host.everythingApplied.push(o),
    empty: () => host.applied.push(["empty"]),
    failed: (e) => host.failures.push(e.message),
    changed: () => {},
  };
  return { host, asked };
}

test("a late chart catalog never replaces the one for newer choices", async () => {
  const { host, asked } = catalogHost();
  const catalog = new VisualCatalogService(host, 0);
  catalog.refresh();
  const first = catalog.settle();
  await settle();
  host.now = "two";
  catalog.refresh();
  // The change alone makes the running check out of date, before the next one has started.
  asked[0].resolve("answer for one");
  await first;
  assert.deepEqual(host.applied, []);
  const second = catalog.settle();
  asked[1].resolve("answer for two");
  await second;
  assert.deepEqual(host.applied, [["answer for two", false]]);
  assert.equal(catalog.pending, false);
});

test("another file or a closed screen drops every running check", async () => {
  const { host, asked } = catalogHost();
  const all = held();
  host.everything = () => ({ key: "k", ask: () => all.promise });
  const catalog = new VisualCatalogService(host, 0);
  catalog.refresh(true);
  const run = catalog.settle();
  catalog.reset();
  asked[0].resolve("late");
  all.resolve({ visuals: ["late"] });
  await run;
  await settle();
  assert.deepEqual([host.applied, host.everythingApplied], [[], []]);
});

test("suggested charts are asked for once, and tables that join are checked again", async () => {
  const { host, asked } = catalogHost();
  const catalog = new VisualCatalogService(host, 0);
  host.again = 1;
  const run = catalog.checkNow(true);
  asked[0].resolve("a");
  await settle();
  asked[1].resolve("b");
  await run;
  assert.deepEqual(host.applied, [["a", true], ["b", false]]);
  catalog.refresh();
  const next = catalog.settle();
  asked[2].reject(new Error("offline"));
  await next;
  assert.deepEqual(host.failures, ["offline"]);
  const failing = catalog.checkNow();
  asked[3].reject(new Error("again"));
  await assert.rejects(failing, /again/);
});

function reports() {
  const calls = [];
  const urls = { made: [], freed: [], createObjectURL: (b) => (urls.made.push(b), "blob:" + urls.made.length), revokeObjectURL: (u) => urls.freed.push(u) };
  const clock = { now: 1000 };
  const service = new ReportGenerationService(
    {
      generate: (request, signal) => {
        const h = held();
        calls.push({ request, signal, ...h });
        return h.promise;
      },
      pdf: async (id) => "pdf of " + id,
    },
    urls,
    () => clock.now,
  );
  return { service, calls, urls, clock };
}
const receipt = (id, at = 5000) => ({ id, expiresAt: new Date(at).toISOString() });

test("a report belongs to the design it was made from, not to later edits", async () => {
  const { service, calls } = reports();
  const making = service.make({ revision: 4, filename: "a.pdf" });
  // The author keeps editing: the workspace is at revision 5 when the report arrives.
  calls[0].resolve(receipt("one"));
  assert.equal(await making, true);
  assert.equal(service.shows(5), false);
  assert.equal(service.shows(4), true);
  assert.equal(service.current.filename, "a.pdf");
});

test("a failed, cancelled or replaced attempt keeps the report that worked", async () => {
  const { service, calls, urls } = reports();
  const first = service.make({ revision: 1, filename: "a.pdf" });
  calls[0].resolve(receipt("one"));
  await first;
  service.downloaded = true;

  const failing = service.make({ revision: 2 });
  calls[1].reject(new RequestError(503, "too long", "WORK_TIMEOUT"));
  await assert.rejects(failing, /too long/);
  const stopped = service.make({ revision: 2 });
  service.cancel();
  assert.equal(calls[2].signal.aborted, true);
  calls[2].resolve(receipt("late"));
  assert.equal(await stopped, false);
  assert.deepEqual([service.current.id, service.downloaded, urls.freed], ["one", true, []]);

  const next = service.make({ revision: 2, filename: "b.pdf" });
  calls[3].resolve(receipt("two"));
  await next;
  assert.deepEqual([service.current.id, service.downloaded], ["two", false]);
  assert.deepEqual(urls.freed, ["blob:1"], "the PDF of the older report is freed");
  service.clear();
  assert.deepEqual(urls.freed, ["blob:1", "blob:2"]);
  assert.equal(service.current, undefined);
});

test("a preview that the server has dropped is known to be expired", async () => {
  const { service, calls, clock } = reports();
  const making = service.make({ revision: 1 });
  calls[0].resolve(receipt("one", 5000));
  await making;
  assert.equal(service.expired, false);
  clock.now = 5000;
  assert.equal(service.expired, true);
  assert.equal(service.current.pdfUrl, "blob:1", "the PDF is still in the browser");
});

test("a file that needs choices, holds results or fails is told apart", async () => {
  const server = {
    inspect: async (f) => {
      if (f.name === "own.json") throw new RequestError(422, "?", "MAPPING_REQUIRED");
      if (f.name === "bad.json") throw new RequestError(422, "broken", "INVALID_INPUT");
      return { name: f.name };
    },
    catalogue: async () => ["result"],
    fields: async () => ["group"],
  };
  const open = (name) => openModel(server, new File(["{}"], name));
  assert.deepEqual((await open("a.json")).info, { name: "a.json" });
  assert.deepEqual((await open("B.ZIP")).listings, ["result"]);
  assert.deepEqual((await open("own.json")).groups, ["group"]);
  await assert.rejects(open("bad.json"), /broken/);
});

test("typing in one field is one step, and a new edit ends redo", () => {
  const h = new WorkspaceHistory(3);
  let doc = "";
  const edit = (next, group) => (h.remember(() => doc, group), (doc = next));
  edit("a", "title");
  edit("ab", "title");
  edit("ab|x", "intro");
  assert.equal((doc = h.undo(doc)), "ab");
  assert.equal((doc = h.undo(doc)), "");
  assert.equal(h.canUndo, false);
  assert.equal((doc = h.redo(doc)), "ab");
  edit("abc", "title");
  assert.equal(h.canRedo, false);
  assert.equal(h.undo(doc), "ab", "typing after undo starts a new step");
  for (const s of "12345") edit(s);
  let steps = 0;
  while (h.canUndo) (doc = h.undo(doc)), steps++;
  assert.equal(steps, 3);
});
