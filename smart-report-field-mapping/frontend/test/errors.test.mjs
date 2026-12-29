import test from "node:test";
import assert from "node:assert/strict";
import { RequestError } from "../out/api.js";
import { LIMITS } from "../out/limits.js";
import {
  formatError,
  validateModelFile,
  validateTemplateFile,
} from "../out/errors.js";

test("client-side model validation checks file extension, empty files and 2 MB limit", () => {
  assert.equal(validateModelFile({ name: "vpp.json", size: 1024 }), null);
  assert.equal(validateModelFile({ name: "results.ZIP", size: 2048 }), null);

  const badType = validateModelFile({ name: "notes.pdf", size: 500 });
  assert.equal(badType?.code, "UNSUPPORTED_TYPE");
  assert.match(badType.nextStep, /\.json/);

  const empty = validateModelFile({ name: "empty.json", size: 0 });
  assert.equal(empty?.code, "EMPTY_FILE");

  const tooBig = validateModelFile({ name: "huge.json", size: LIMITS.modelBytes + 1 });
  assert.equal(tooBig?.code, "UPLOAD_LIMIT");
});

test("client-side template validation checks extension and 64 KB limit", () => {
  assert.equal(validateTemplateFile({ name: "design.srg", size: 200 }), null);
  assert.equal(validateTemplateFile({ name: "notes.txt", size: 200 }), null);
  assert.equal(validateTemplateFile({ name: "photo.png", size: 200 })?.code, "UNSUPPORTED_TYPE");
  assert.equal(
    validateTemplateFile({ name: "big.srg", size: LIMITS.layoutBytes + 1 })?.code,
    "UPLOAD_LIMIT",
  );
});

test("server error codes map to plain English while preserving technical details", () => {
  const broken = formatError(
    new RequestError(422, "Invalid JSON or parser limit exceeded at line 1, column 2.", "INVALID_INPUT"),
    "upload",
  );
  assert.equal(broken.summary, "This file could not be read as JSON.");
  assert.ok(broken.nextStep.length > 0);
  assert.match(broken.technical, /line 1, column 2/);

  const busy = formatError(new RequestError(429, "Two reports are already generating.", "BUSY"), "generate");
  assert.equal(busy.code, "BUSY");
  assert.equal(busy.retryable, true);

  const timeout = formatError(new RequestError(503, "PDF rendering timed out.", "PDF_TIMEOUT"), "generate");
  assert.equal(timeout.code, "PDF_TIMEOUT");
  assert.equal(timeout.retryable, true);

  const work = formatError(new RequestError(503, "Preparing this report took too long.", "WORK_TIMEOUT"), "generate");
  assert.equal(work.code, "WORK_TIMEOUT");
  assert.match(work.nextStep, /fewer participants/);

  const gone = formatError(new RequestError(410, "This report has expired.", "REPORT_GONE"), "generate");
  assert.equal(gone.code, "REPORT_GONE");
  assert.equal(gone.retryable, true);
});

test("network errors tell the user to check the local server", () => {
  const offline = formatError(new TypeError("Failed to fetch"), "generate");
  assert.equal(offline.code, "NETWORK_ERROR");
  assert.match(offline.summary, /local report server/i);
  assert.equal(offline.retryable, true);
});
