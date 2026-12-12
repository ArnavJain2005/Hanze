import test from "node:test";
import assert from "node:assert/strict";
import { reportForm, reportUrl } from "../out/api.js";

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
