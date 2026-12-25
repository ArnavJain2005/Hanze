import test from "node:test";
import assert from "node:assert/strict";
import { pdfFilename } from "../out/filename.js";

test("derives a safe Windows PDF filename from the report title", () => {
  assert.equal(pdfFilename("Solar pilot review"), "Solar pilot review.pdf");
  assert.equal(pdfFilename("  Q4: Revenue / Costs?  "), "Q4 Revenue Costs.pdf");
  assert.equal(pdfFilename('a<b>c:d"e/f\\g|h?i*j'), "a b c d e f g h i j.pdf");
  assert.equal(pdfFilename("Report..."), "Report.pdf");
  assert.equal(pdfFilename("Already named.pdf"), "Already named.pdf");
  assert.equal(pdfFilename("Atelier René"), "Atelier René.pdf");
});

test("avoids Windows reserved names, long names and blank titles", () => {
  assert.equal(pdfFilename(""), "smart-report.pdf");
  assert.equal(pdfFilename("   ...  "), "smart-report.pdf");
  assert.equal(pdfFilename("CON"), "CON-report.pdf");
  assert.equal(pdfFilename("nul"), "nul-report.pdf");
  assert.equal(pdfFilename("COM1"), "COM1-report.pdf");
  const long = pdfFilename("A".repeat(120));
  assert.ok(long.length <= 84);
  assert.ok(long.endsWith(".pdf"));
});
