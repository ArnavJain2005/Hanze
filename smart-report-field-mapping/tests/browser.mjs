import { createRequire } from "node:module";
import { fileURLToPath } from "node:url";
import path from "node:path";
import fs from "node:fs/promises";
import os from "node:os";
import assert from "node:assert/strict";
const require = createRequire(
  new URL("../frontend/package.json", import.meta.url),
);
const { chromium } = require("playwright");
const root = fileURLToPath(new URL("../", import.meta.url));
const examples = path.join(root, "backend/src/main/resources/static/examples");
const base = process.env.SRG_URL || "http://127.0.0.1:8080";
const browser = await chromium.launch({
  headless: true,
  ...(process.env.CHROMIUM_PATH
    ? { executablePath: process.env.CHROMIUM_PATH }
    : {}),
});
const dir = await fs.mkdtemp(path.join(os.tmpdir(), "srg-check-"));
try {
  const page = await browser.newPage({
    viewport: { width: 1280, height: 900 },
  });
  const errors = [];
  page.on("pageerror", (e) => errors.push(e.message));
  await page.goto(base);
  const examplesFolder = path.join(root, "try-it");
  const make = page.getByRole("button", { name: "Make the report" });
  const frame = page.frameLocator("iframe");
  const choose = async (file, first = false) => {
    await page
      .getByLabel(first ? "Upload model JSON" : "Change model JSON")
      .setInputFiles(path.join(examplesFolder, file));
    await page.getByRole("heading", { name: "Set up your report" }).waitFor();
    await page.waitForFunction(
      () => !document.querySelector("fieldset")?.disabled,
    );
  };
  const render = async () => {
    await make.click();
    await frame.locator("h1").waitFor({ timeout: 65000 });
  };
  await choose("community-solar.json", true);
  await page.getByRole("button", { name: "Make my report now" }).waitFor();
  assert.equal(await make.count(), 0);
  await page.getByRole("button", { name: "Pick the sections" }).click();
  await page.getByRole("button", { name: "List", exact: true }).click();
  await page.getByLabel("Report title").fill("Solar pilot review");
  await page.getByLabel("Add a section").selectOption("actors");
  await page.getByLabel("Move Participants up").click();
  const saved = page.waitForEvent("download");
  await page.getByRole("button", { name: "Save this design" }).click();
  const file = path.join(dir, "solar.srg");
  await (await saved).saveAs(file);
  const settings = page
    .locator("summary")
    .filter({ hasText: "Who is included, and number style" });
  await settings.click();
  await page.getByRole("checkbox", { name: "Subscriber group" }).uncheck();
  const pdfResponse = page.waitForResponse(
    (r) => r.url().endsWith("/pdf") && r.status() === 200,
  );
  await render();
  const originalPdf = await (await pdfResponse).body();
  await page.clock.install();
  await page.clock.fastForward(20 * 60 * 1000);
  await page.context().setOffline(true);
  assert.equal(await frame.locator("h1").innerText(), "Solar pilot review");
  assert.deepEqual((await frame.locator("h2").allTextContents()).slice(0, 2), [
    "Participants",
    "Figures from your file",
  ]);
  assert.equal(
    await frame.getByText("Subscriber group", { exact: true }).count(),
    0,
  );
  const number = frame.locator("button.trace-open").first();
  await number.click();
  const panel = frame.locator(".trace-panel:popover-open");
  assert.ok((await panel.innerText()).includes("roof-coop"));
  assert.ok((await panel.innerText()).includes("-10500"));
  await panel.getByRole("button", { name: "Back to figure" }).click();
  const pdfEvent = page.waitForEvent("download");
  await page.getByRole("button", { name: "Save the PDF" }).click();
  await (await pdfEvent).saveAs(path.join(dir, "download.pdf"));
  const pdf = await fs.readFile(path.join(dir, "download.pdf"));
  assert.equal(pdf.subarray(0, 5).toString(), "%PDF-");
  assert.deepEqual(pdf, originalPdf);
  await page.context().setOffline(false);
  // Report canvas: the suggested chart is an element that moves among the tables.
  const canvas = page.getByRole("region", { name: "Report elements" });
  const chartItem = canvas.locator("li.canvas-item.chart").first();
  assert.equal(await chartItem.count(), 1);
  const chartName = await chartItem.locator("strong").innerText();
  const earlier = page.getByRole("button", { name: "Move " + chartName + " earlier" });
  const position = () =>
    canvas.locator("li.canvas-item").evaluateAll(
      (items, name) => items.findIndex((li) => li.querySelector("strong")?.textContent === name),
      chartName,
    );
  // Each click re-renders the list, so wait for the move before clicking again.
  for (let at = await position(); at > 0; ) {
    await earlier.click();
    const before = at;
    while ((at = await position()) === before) await page.waitForTimeout(25);
  }
  assert.ok(await earlier.isDisabled());
  assert.ok(await page.getByRole("button", { name: "Save the PDF" }).isDisabled());
  await page.getByRole("button", { name: "Update preview" }).click();
  await page.getByRole("button", { name: "Save the PDF" }).and(page.locator(":enabled")).waitFor({ timeout: 65000 });
  await frame.locator(".visual-card").first().waitFor();
  assert.ok(
    await frame.locator("body").evaluate((body) => {
      const card = body.querySelector(".visual-card");
      const heading = body.querySelector("h2");
      return !!(card.compareDocumentPosition(heading) & Node.DOCUMENT_POSITION_FOLLOWING);
    }),
    "The chart moved above the first table section",
  );
  await page.getByRole("button", { name: "Change the design" }).click();
  await page.getByLabel("Upload report template").setInputFiles(file);
  // The design has edits that are not saved, so the app asks before it replaces them.
  await page.getByRole("button", { name: "Replace my design" }).click();
  await page.getByRole("button", { name: "Change the design on screen" }).click();
  assert.equal(
    await page.getByLabel("Report title").inputValue(),
    "Solar pilot review",
  );
  await render();
  assert.equal(await frame.locator("h1").innerText(), "Solar pilot review");
  for (const [model, template, expected] of [
    ["repair-workshop.json", "participant-metrics.srg", "Atelier René"],
    ["storage-baseline.json", "participant-metrics.srg", "Battery operator"],
    ["hvac.json", "hvac.srg", "-12,400,000"],
    ["vpp.json", "brief.srg", "435,664.34"],
  ]) {
    await page.getByRole("button", { name: "Change the design" }).click();
    await choose(model);
    await page
      .getByLabel("Upload report template")
      .setInputFiles(path.join(examplesFolder, template));
    await render();
    assert.ok(
      (await frame.locator("body").innerText()).includes(expected),
      model,
    );
  }
  await page.getByRole("button", { name: "Change the design" }).click();
  await page
    .getByLabel("Upload report template")
    .setInputFiles({
      name: "bad.srg",
      mimeType: "text/plain",
      buffer: Buffer.from("# Heading\n{{> missing}}"),
    });
  await make.click();
  await page.getByRole("alert").waitFor();
  assert.equal(await page.locator("iframe").count(), 0);
  await page.setViewportSize({ width: 390, height: 844 });
  assert.ok(
    await page.evaluate(
      () => document.documentElement.scrollWidth <= innerWidth,
    ),
  );
  await page
    .getByLabel("Change model JSON")
    .setInputFiles(path.join(examplesFolder, "partner-ledger.json"));
  await page.getByRole("heading", { name: "Set up your report" }).waitFor();
  await page.getByRole("button", { name: "Pick the sections" }).click();
  await page
    .getByLabel("What should the report help readers do?")
    .selectOption("compare");
  await page
    .getByLabel("Short introduction (optional)")
    .fill("How do the partners compare?");
  await render();
  assert.ok(
    (await frame.locator("body").innerText()).includes(
      "How do the partners compare?",
    ),
  );
  await frame
    .getByRole("button", { name: "View source for 3,150.75", exact: false })
    .click();
  const detail = await frame.locator(".trace-panel:popover-open").innerText();
  for (const expected of [
    "Cedar cooperative",
    "Balance after fees",
    "3150.75",
    "2028",
    "partner-ledger.json",
    "/ledger/1/performance/balanceAfterFees",
  ])
    assert.ok(detail.includes(expected), expected);
  await page.getByRole("button", { name: "Change the design" }).click();
  await page.getByText("How we read this file").click();
  await page.getByRole("button", { name: "Change how this file is read" }).click();
  await page
    .getByLabel("Load saved choices")
    .setInputFiles(path.join(examplesFolder, "partner-ledger.mapping.json"));
  await page.getByText("Saved choices loaded.", { exact: false }).waitFor();
  await page.getByRole("button", { name: "Use these choices" }).click();
  // The design has edits that are not saved, so the app asks before it replaces them.
  await page.getByRole("button", { name: "Replace my design" }).click();
  await page.getByRole("heading", { name: "Set up your report" }).waitFor();
  await page
    .getByLabel("Upload report template")
    .setInputFiles(path.join(examplesFolder, "participant-metrics.srg"));
  await page.getByRole("button", { name: "Edit the design text" }).click();
  await page
    .getByLabel("Design text")
    .fill("# Energy review\n!metric /performance/yieldMWh\n{{> metrics}}");
  await render();
  assert.equal(await frame.locator("h1").innerText(), "Energy review");
  assert.ok(
    (await frame.locator("body").innerText()).includes("Energy delivered"),
  );
  assert.equal(
    await frame
      .locator('[data-property="/performance/balanceAfterFees"]')
      .count(),
    0,
  );
  for (const stem of ["site-readings", "workshop-log"]) {
    await page.getByRole("button", { name: "Change the design" }).click();
    await page
      .getByLabel("Change model JSON")
      .setInputFiles(path.join(examplesFolder, stem + ".json"));
    // The text of the first design was edited and not saved, so the app asks first.
    if (stem === "site-readings")
      await page.getByRole("button", { name: "Replace my design" }).click();
    await page.getByRole("heading", { name: "Set up your report" }).waitFor();
    await page.getByRole("button", { name: "Pick the sections" }).click();
    await render();
    await frame.locator("table button").first().click();
    const detail = await frame.locator(".trace-panel:popover-open").innerText();
    assert.ok(detail.includes(stem + ".json"), detail);
  }
  // Block workspace: snap, drag, drop on the palette, undo, text, save and reopen.
  await page.setViewportSize({ width: 1280, height: 1000 });
  await page.getByRole("button", { name: "Change the design" }).click();
  await choose("vpp.json");
  await page.getByRole("button", { name: "Pick the sections" }).click();
  await page.getByRole("button", { name: "Blocks", exact: true }).click();
  const palette = page.getByRole("region", { name: "Blocks to add" });
  const stage = page.getByRole("region", { name: "Your report blocks" });
  const list = stage.locator("ol.stack > li[data-stack-block]");
  const words = () =>
    list.evaluateAll((items) =>
      items.map((li) => li.querySelector("b")?.textContent ?? li.querySelector("input").value),
    );
  const settle = async (check, what) => {
    for (let i = 0; i < 200; i++) {
      if (check(await words())) return;
      await page.waitForTimeout(25);
    }
    assert.fail(what + ": " + (await words()).join(" | "));
  };
  const net = "Net value in today's money";
  await settle((w) => w[0] === net && w.length === 2, "one table and its suggested chart");
  const suggested = (await words())[1];
  // A locked chart brings its table with it.
  await palette.getByRole("button", { name: "draw line chart" }).filter({ hasText: "Also adds the table Cash each year" }).click();
  await settle((w) => w.length === 4 && w[2] === "Cash each year", "chart added with its table");
  const cashChart = (await words())[3];
  await page.waitForTimeout(600);
  assert.equal((await words()).length, 4, "the server accepts the chart once its table is there");
  const drag = async (from, x, y) => {
    await from.scrollIntoViewIfNeeded();
    const b = await from.boundingBox();
    await page.mouse.move(b.x + 12, b.y + b.height / 2);
    await page.mouse.down();
    await page.mouse.move(b.x + 40, b.y + b.height / 2 + 10, { steps: 3 });
    const to = await (typeof x === "function" ? x() : { x, y });
    await page.mouse.move(to.x, to.y, { steps: 8 });
    await page.mouse.up();
  };
  const topOf = (locator) => async () => {
    const b = await locator.boundingBox();
    return { x: b.x + 120, y: b.y + 4 };
  };
  await drag(list.nth(3).locator(".grip"), topOf(list.nth(0)));
  await settle((w) => w[0] === cashChart, "dragged to the top");
  // From the palette into the middle of the stack.
  await drag(palette.getByRole("button", { name: "write heading" }), topOf(list.nth(1)));
  await settle((w) => w.length === 5 && w[1] === "", "heading dropped second");
  await stage.getByLabel("Heading text").fill("What the parties earn");
  await palette.getByRole("button", { name: "write paragraph" }).click();
  await stage.getByLabel("Paragraph text").fill("# not allowed");
  assert.ok(await make.isDisabled());
  await stage.getByLabel("Paragraph text").fill("Figures come from the model.");
  // Dropping a block on the palette removes it; undo brings it back.
  const count = (await words()).length;
  await drag(list.nth(0).locator(".grip"), async () => {
    const b = await palette.boundingBox();
    return { x: b.x + 60, y: b.y + 80 };
  });
  await settle((w) => w.length === count - 1 && !w.includes(cashChart), "dropped on the palette");
  await stage.getByRole("button", { name: "Undo" }).click();
  await settle((w) => w.length === count && w[0] === cashChart && w[1] === "What the parties earn", "undo");
  // Escape leaves the stack as it was.
  const before = await words();
  const grip = await list.nth(2).locator(".grip").boundingBox();
  await page.mouse.move(grip.x + 5, grip.y + 5);
  await page.mouse.down();
  await page.mouse.move(grip.x + 80, grip.y - 90, { steps: 5 });
  await page.keyboard.press("Escape");
  await page.mouse.up();
  assert.deepEqual(await words(), before);
  // The same move without a pointer.
  await stage.getByRole("button", { name: "Move block " + cashChart + " down" }).focus();
  await page.keyboard.press("Enter");
  await settle((w) => w[1] === cashChart, "moved with the keyboard");
  await stage.getByLabel("Report title").fill("Block report");
  if (process.env.SRG_SHOTS) await page.screenshot({ path: path.join(process.env.SRG_SHOTS, "blocks.png"), fullPage: true });
  const blockFile = path.join(dir, "blocks.srg");
  const blockSave = page.waitForEvent("download");
  await page.getByRole("button", { name: "Save this design" }).click();
  await (await blockSave).saveAs(blockFile);
  const arranged = await words();
  await stage.getByRole("button", { name: "Run these blocks" }).click();
  await frame.locator(".visual-card").first().waitFor({ timeout: 65000 });
  assert.equal(await frame.locator("h1").innerText(), "Block report");
  assert.equal((await frame.locator("h2").allTextContents())[0], "What the parties earn");
  assert.ok((await frame.locator("body").innerText()).includes("Figures come from the model."));
  // On the report page a block change marks the preview, and so the PDF, out of date.
  await stage.getByRole("button", { name: "Remove block " + suggested }).click();
  await page.getByRole("button", { name: "Save the PDF" }).and(page.locator(":disabled")).waitFor({ timeout: 5000 });
  if (process.env.SRG_SHOTS) await page.screenshot({ path: path.join(process.env.SRG_SHOTS, "report.png") });
  await page.getByRole("button", { name: "Update preview" }).click();
  await page.getByRole("button", { name: "Save the PDF" }).and(page.locator(":enabled")).waitFor({ timeout: 65000 });
  assert.equal(await frame.locator(".visual-card").count(), 1);
  await page.getByRole("button", { name: "Change the design" }).click();
  await page.getByLabel("Upload report template").setInputFiles(blockFile);
  // A block was removed after the design was saved, so the app asks before it replaces it.
  await page.getByRole("button", { name: "Replace my design" }).click();
  await page.getByRole("button", { name: "Change the design on screen" }).click();
  await settle((w) => w.join() === arranged.join(), "reopened design");
  await page.setViewportSize({ width: 390, height: 844 });
  assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
  if (process.env.SRG_SHOTS) await page.screenshot({ path: path.join(process.env.SRG_SHOTS, "phone.png"), fullPage: true });
  assert.deepEqual(errors, []);
  console.log(
    "PASS mapped and native JSON, field suggestions and manual confirmation, mapping reuse, goal choice, in-place trace, measure filtering, editing an uploaded template, eight input files including keyed vectors and nested long records, uploaded and visual layouts, section order, chart catalog and report canvas order, block workspace dragging, removal, undo, text blocks and keyboard moves, saved template round trip, selection, trace, same-report PDF, invalid layout and mobile width.",
  );
} finally {
  await browser.close();
  await fs.rm(dir, { recursive: true, force: true });
}
