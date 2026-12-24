import test from "node:test";
import assert from "node:assert/strict";
import { reportForm, reportUrl, visualsForm } from "../out/api.js";

test("multipart request preserves the actual files, order, selection and locale", async () => {
  const model = new File(['{"note":"uploaded"}'], "my-model.json");
  const template = new File(["# Custom title"], "my-template.srg");
  const f = reportForm(model, template, ["second", "first"], "de-DE");
  assert.equal(await f.get("template").text(), "# Custom title");
  assert.equal(f.get("model").name, "my-model.json");
  assert.equal(f.get("actors"), '["second","first"]');
  assert.equal(f.get("locale"), "de-DE");
});
test("a cleared selection stays empty in the request", () => {
  const f = new File([], "empty");
  assert.equal(reportForm(f, f, [], "en-GB").get("actors"), "[]");
});
test("preview and download are siblings under a validated receipt ID", () => {
  const id = "83c0c854-a91d-4e77-ac11-d29b639d9bdb";
  assert.equal(reportUrl(id, "html"), "/api/reports/" + id + "/html");
  assert.equal(reportUrl(id, "pdf"), "/api/reports/" + id + "/pdf");
  assert.throws(() => reportUrl("incorrect/id", "html"));
});
test("the chosen result, participant and rate travel with the request", () => {
  const f = new File([], "results.zip");
  const view = { entry: "a/one.json", focus: "actor-1", rate: "0.05" };
  const form = reportForm(f, f, ["actor-1"], "en-GB", undefined, view);
  assert.equal(form.get("entry"), "a/one.json");
  assert.equal(form.get("focus"), "actor-1");
  assert.equal(form.get("rate"), "0.05");
  const charts = visualsForm(f, f, ["actor-1"], undefined, view);
  assert.deepEqual([charts.get("entry"), charts.get("rate")], ["a/one.json", "0.05"]);
  const plain = reportForm(f, f, ["actor-1"], "en-GB", undefined, { rate: "" });
  for (const key of ["entry", "focus", "rate"]) assert.equal(plain.has(key), false);
});
