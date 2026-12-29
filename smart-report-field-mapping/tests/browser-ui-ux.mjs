// Comprehensive UI/UX browser verification covering file drop, examples,
// grouped/filterable ZIPs, mapper guidance, safe "Make my report now" with
// Undo/Redo, cross-view Undo/Redo & keyboard shortcuts, in-place Step 3 settings,
// safe PDF filenames, privacy, phone Preview/Edit views, error handling,
// keyboard flow, offline/no-external-requests and responsive widths.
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
const base = process.env.SRG_URL || "http://127.0.0.1:8080";
const baseOrigin = new URL(base).origin;

const browser = await chromium.launch({
  headless: true,
  ...(process.env.CHROMIUM_PATH
    ? { executablePath: process.env.CHROMIUM_PATH }
    : {}),
});
const dir = await fs.mkdtemp(path.join(os.tmpdir(), "srg-uiux-"));

try {
  const page = await browser.newPage({
    viewport: { width: 1366, height: 768 },
  });
  const pageErrors = [];
  const consoleErrors = [];
  const externalRequests = [];
  let expectingNetworkAbort = false;
  page.on("pageerror", (e) => pageErrors.push(e.message));
  page.on("console", (msg) => {
    if (msg.type() === "error" && !expectingNetworkAbort)
      // The address tells a fault of the app from a script that other software put into the page.
      consoleErrors.push(msg.text() + " (from " + (msg.location().url || "the page") + ")");
  });
  page.on("request", (req) => {
    const url = req.url();
    if (url.startsWith("http://") || url.startsWith("https://")) {
      if (new URL(url).origin !== baseOrigin) externalRequests.push(url);
    }
  });

  await page.goto(base);

  const dropFile = async (name, mimeType, bytes) => {
    await page.evaluate(
      ({ name, mimeType, data }) => {
        const dt = new DataTransfer();
        dt.items.add(new File([new Uint8Array(data)], name, { type: mimeType }));
        const zone = document.querySelector(".drop");
        zone.dispatchEvent(new DragEvent("dragenter", { bubbles: true, cancelable: true, dataTransfer: dt }));
        zone.dispatchEvent(new DragEvent("dragover", { bubbles: true, cancelable: true, dataTransfer: dt }));
        zone.dispatchEvent(new DragEvent("drop", { bubbles: true, cancelable: true, dataTransfer: dt }));
      },
      { name, mimeType, data: Array.from(bytes) },
    );
  };

  // 1. Wrong file type via drag-and-drop -> friendly error + focus moves to alert.
  await dropFile("notes.pdf", "application/pdf", Buffer.from("%PDF-1.4"));
  await page.getByRole("alert").waitFor();
  assert.ok((await page.getByRole("alert").innerText()).includes("not supported"));
  assert.equal(await page.evaluate(() => document.activeElement?.classList.contains("error-card")), true);

  // 2. Broken JSON via drag-and-drop -> friendly summary + Technical details.
  expectingNetworkAbort = true;
  await dropFile("broken.json", "application/json", Buffer.from("{bad"));
  await page.getByRole("alert").waitFor();
  expectingNetworkAbort = false;
  const brokenAlert = await page.getByRole("alert").innerText();
  assert.ok(brokenAlert.includes("could not be read as JSON"));
  await page.getByText("Technical details").click();
  assert.ok((await page.getByRole("alert").innerText()).includes("line 1"));

  // 3. Unreachable/stopped server -> friendly network error with Try again.
  expectingNetworkAbort = true;
  await page.route("**/api/inspect", (route) => route.abort("connectionrefused"));
  await dropFile("vpp.json", "application/json", await fs.readFile(path.join(root, "try-it/vpp.json")));
  await page.getByRole("alert").waitFor();
  assert.ok((await page.getByRole("alert").innerText()).includes("local report server"));
  await page.getByRole("button", { name: "Try again" }).waitFor();
  await page.unroute("**/api/inspect");
  expectingNetworkAbort = false;

  // 4. Retry succeeds and moves focus to Step 2 heading.
  await page.getByRole("button", { name: "Try again" }).click();
  await page.getByRole("heading", { name: "Set up your report" }).waitFor();
  assert.equal(await page.evaluate(() => document.activeElement?.tagName), "H1");

  // 5. Safe "Make my report now" with inline confirmation, Undo (including text + chart settings) & Redo.
  await page.getByRole("button", { name: "Pick the sections" }).click();
  await page.getByRole("button", { name: "Blocks", exact: true }).click();
  const stage = page.getByRole("region", { name: "Your report blocks" });
  const palette = page.getByRole("region", { name: "Blocks to add" });
  const stackItems = stage.locator("ol.stack > li[data-stack-block]");
  const waitStack = async (fn, msg) => {
    for (let i = 0; i < 160; i++) {
      const vals = await stackItems.evaluateAll((els) =>
        els.map((li) => li.querySelector("b")?.textContent ?? li.querySelector("input")?.value ?? ""),
      );
      if (fn(vals)) return vals;
      await page.waitForTimeout(25);
    }
    assert.fail(msg);
  };
  await waitStack((w) => w.length === 2, "initial VPP table + chart");

  // Custom title, custom text block, and custom chart title.
  await stage.getByLabel("Report title").fill("My custom VPP");
  await palette.getByRole("button", { name: "write heading" }).click();
  await stage.getByLabel("Heading text").fill("Executive note");
  await stage.getByRole("button", { name: /Settings for/ }).first().click();
  await stage.getByLabel("Chart title").fill("Custom VPP chart");

  // Trigger Make my report now -> inline confirmation must appear; Keep my edits preserves everything.
  await page.getByRole("button", { name: "Make my report now" }).click();
  const confirm = page.getByRole("alertdialog", { name: "Confirm replacing your design" });
  await confirm.waitFor();
  await confirm.getByRole("button", { name: "Keep my edits" }).click();
  assert.equal(await confirm.count(), 0);
  assert.equal(await stage.getByLabel("Heading text").inputValue(), "Executive note");

  // Confirm replacement -> lands on Step 3 with full report.
  await page.getByRole("button", { name: "Make my report now" }).click();
  await page.getByRole("button", { name: "Replace and make report" }).click();
  const frame = page.frameLocator("iframe");
  await frame.locator("h1").waitFor({ timeout: 65000 });
  const autoCount = await stackItems.count();
  assert.ok(autoCount >= 7, "full auto-made report has many blocks");

  // ONE Undo restores the entire previous layout: title, text block, and chart title.
  await page.getByRole("button", { name: "Undo", exact: true }).click();
  await waitStack((w) => w.includes("Executive note") && w.length === 3, "one Undo restores full layout");
  assert.equal(await page.getByLabel("Report title").inputValue(), "My custom VPP");
  await stage.getByRole("button", { name: /Settings for/ }).first().click();
  assert.equal(await stage.getByLabel("Chart title").inputValue(), "Custom VPP chart");

  // ONE Redo brings back the full auto-made layout.
  await page.getByRole("button", { name: "Redo", exact: true }).click();
  await waitStack((w) => w.length === autoCount, "one Redo restores full auto-made layout");

  // 6. Removal notice with Undo + Undo/Redo across Blocks and List + Ctrl+Z / Ctrl+Y.
  const beforeRemove = await stackItems.count();
  await stage.getByRole("button", { name: /Remove block/ }).first().click();
  await page.getByRole("button", { name: "Undo removal" }).waitFor();
  await page.getByRole("button", { name: "Undo removal" }).click();
  await waitStack((w) => w.length === beforeRemove, "undo removal toast restores block");

  // Switch to List, move an item, switch back to Blocks -> Undo/Redo survives view switch.
  await page.getByRole("button", { name: "List", exact: true }).click();
  const canvas = page.getByRole("region", { name: "Report elements" });
  const secondName = await canvas.locator("li.canvas-item strong").nth(1).innerText();
  await canvas.getByRole("button", { name: "Move " + secondName + " earlier" }).click();
  await canvas.locator("li.canvas-item strong").nth(0).filter({ hasText: secondName }).waitFor();
  await page.getByRole("button", { name: "Blocks", exact: true }).click();
  // Move focus out of any input, press Ctrl+Z to undo the List move, then Ctrl+Y to redo it.
  await page.evaluate(() => document.activeElement?.blur());
  await page.keyboard.press("Control+z");
  await waitStack((w) => w[1] === secondName, "Ctrl+Z undoes List move from Blocks view");
  await page.keyboard.press("Control+y");
  await waitStack((w) => w[0] === secondName, "Ctrl+Y redoes List move");

  // Ctrl+Z inside an input must NOT trigger global layout undo.
  await page.getByLabel("Report title").focus();
  await page.keyboard.press("Control+z");
  await waitStack((w) => w[0] === secondName, "Ctrl+Z inside input does not undo block layout");

  // Interactive stepper goes back to Step 2 without losing choices, and returns to Step 3.
  await page.getByRole("button", { name: "Report setup" }).click();
  await page.getByRole("heading", { name: "Set up your report" }).waitFor();
  await page.getByRole("button", { name: "Your report" }).click();
  await frame.locator("h1").waitFor();

  // Desktop 1366x768 outer page should barely scroll and have zero horizontal overflow.
  const desktopMetrics = await page.evaluate(() => ({
    scrollH: document.documentElement.scrollHeight,
    innerH: window.innerHeight,
    scrollW: document.documentElement.scrollWidth,
    innerW: window.innerWidth,
  }));
  assert.ok(desktopMetrics.scrollW <= desktopMetrics.innerW, "no horizontal overflow at 1366");
  assert.ok(desktopMetrics.scrollH <= desktopMetrics.innerH + 24, "minimal/no outer scroll at 1366x768: " + desktopMetrics.scrollH);

  // Privacy check: localStorage stores only srg.view, never titles, filenames or participants.
  const storageKeys = await page.evaluate(() => Object.keys(localStorage));
  assert.deepEqual(storageKeys.filter((k) => k !== "srg.view"), []);

  // 7. Bundled examples: Cash flow results -> Pickup service -> in-place Step 3 settings & safe PDF filename.
  await page.getByRole("button", { name: "Your file" }).click();
  await page.getByRole("heading", { name: "Start with your data file" }).waitFor();
  await page.getByRole("button", { name: /Cash flow results/ }).click();
  await page.getByRole("heading", { name: "Choose a result" }).waitFor();
  assert.equal(await page.getByRole("button", { name: /^Open / }).count(), 5);
  await page.getByRole("button", { name: "Open Pickup service" }).click();
  // The design has edits that are not saved, so the app asks before it replaces them.
  await page.getByRole("button", { name: "Replace my design" }).click();
  await page.getByRole("heading", { name: "Set up your report" }).waitFor();
  await page.getByRole("button", { name: "Make my report now" }).click();
  await frame.locator("h1").waitFor({ timeout: 65000 });

  // Edit title & in-place cash flow rate and participant on Step 3 (without leaving Step 3).
  await page.getByLabel("Report title").fill("Pickup: Q4 / Review");
  await page.locator("details.studio-settings > summary").click();
  await page.getByLabel("Interest rate", { exact: true }).selectOption("0.05");
  assert.ok(await page.getByRole("button", { name: "Save the PDF" }).isDisabled());
  await page.getByRole("button", { name: "Update preview" }).click();
  await page.getByRole("button", { name: "Save the PDF" }).and(page.locator(":enabled")).waitFor({ timeout: 65000 });
  assert.ok((await frame.locator("body").innerText()).includes("15,754.05"), "in-place 5% NPV updated");

  // Uncheck Repair workshop on Step 3 -> excluded from preview & PDF filename sanitized for Windows.
  await page.getByRole("checkbox", { name: "Repair workshop" }).uncheck();
  await page.getByRole("button", { name: "Update preview" }).click();
  await page.getByRole("button", { name: "Save the PDF" }).and(page.locator(":enabled")).waitFor({ timeout: 65000 });
  assert.ok(!(await frame.locator("body").innerText()).includes("Repair workshop"), "excluded participant absent");
  const dlPromise = page.waitForEvent("download");
  await page.getByRole("button", { name: "Save the PDF" }).click();
  const dl = await dlPromise;
  assert.equal(dl.suggestedFilename(), "Pickup Q4 Review.pdf");
  const pdfPath = path.join(dir, dl.suggestedFilename());
  await dl.saveAs(pdfPath);
  assert.equal((await fs.readFile(pdfPath)).subarray(0, 5).toString(), "%PDF-");

  // 8. Phone (390x844) Preview/Edit views (Preview shown first) + zero overflow across widths & 200% zoom.
  await page.setViewportSize({ width: 390, height: 844 });
  await page.waitForTimeout(100);
  const previewTab = page.getByRole("tab", { name: "Preview" });
  const editTab = page.getByRole("tab", { name: "Edit" });
  assert.equal(await previewTab.getAttribute("aria-selected"), "true");
  const iframeBox = await page.locator("iframe").boundingBox();
  assert.ok(iframeBox && iframeBox.y < 520, "preview is shown near top on phone: y=" + iframeBox?.y);
  await editTab.click();
  // Waits for the state, since the screen is redrawn just after the click.
  await page.getByRole("tab", { name: "Edit", selected: true }).waitFor();
  await previewTab.click();

  for (const [w, h] of [
    [360, 800],
    [390, 844],
    [683, 768], // 200% zoom of 1366
    [768, 1024],
    [1366, 768],
    [1920, 1080],
  ]) {
    await page.setViewportSize({ width: w, height: h });
    await page.waitForTimeout(50);
    const noOverflow = await page.evaluate(
      () => document.documentElement.scrollWidth <= window.innerWidth,
    );
    assert.ok(noOverflow, `no horizontal overflow at ${w}x${h}`);
  }

  // 9. ecosphere-examples.zip: filter list and open Growth evaluation -> all 5 cash flow charts.
  await page.setViewportSize({ width: 1366, height: 768 });
  await page.getByRole("button", { name: "Your file" }).click();
  await page.getByLabel("Change model JSON").setInputFiles(path.join(root, "try-it/ecosphere-examples.zip"));
  await page.getByRole("heading", { name: "Choose a result" }).waitFor();
  await page.getByLabel("Filter results").fill("Growth");
  assert.equal(await page.getByRole("button", { name: /^Open / }).count(), 1);
  await page.getByRole("button", { name: "Open Growth evaluation" }).click();
  // The design has edits that are not saved, so the app asks before it replaces them.
  await page.getByRole("button", { name: "Replace my design" }).click();
  await page.getByRole("heading", { name: "Set up your report" }).waitFor();
  await page.getByRole("button", { name: "Make my report now" }).click();
  await frame.locator("h1").waitFor({ timeout: 65000 });
  assert.equal(await frame.locator("img.visual-img").count(), 5, "all five cash flow charts present");

  // 10. partner-ledger.json: field-checking screen explains missing unit, focuses it, and completes.
  await page.getByRole("button", { name: "Report setup" }).click();
  await page.getByLabel("Change model JSON").setInputFiles(path.join(root, "try-it/partner-ledger.json"));
  await page.getByRole("heading", { name: "Set up your report" }).waitFor();
  await page.getByText("How we read this file").click();
  await page.getByRole("button", { name: "Change how this file is read" }).click();
  await page.getByRole("heading", { name: "Check how the file is read" }).waitFor();
  assert.ok(await page.getByRole("button", { name: "Use these choices" }).isDisabled());
  await page.getByRole("button", { name: /Balance after fees \(unit\)/ }).click();
  assert.equal(await page.evaluate(() => document.activeElement?.id), "mapper-unit-0");
  await page.keyboard.type("EUR");
  await page.getByRole("button", { name: "Use these choices" }).and(page.locator(":enabled")).waitFor({ timeout: 3000 });
  await page.getByRole("button", { name: "Use these choices" }).click();
  await page.getByRole("heading", { name: "Set up your report" }).waitFor();

  // 11. Keyboard-only journey with HVAC bundled example.
  await page.getByRole("button", { name: "Your file" }).click();
  await page.getByRole("heading", { name: "Start with your data file" }).waitFor();
  await page.getByRole("button", { name: /HVAC model/ }).focus();
  await page.keyboard.press("Enter");
  await page.getByRole("heading", { name: "Set up your report" }).waitFor();
  await page.getByRole("button", { name: "Make my report now" }).focus();
  await page.keyboard.press("Enter");
  await frame.locator("h1").waitFor({ timeout: 65000 });
  assert.ok((await frame.locator("body").innerText()).includes("-12,400,000"));

  assert.deepEqual(pageErrors, [], "no page errors");
  assert.deepEqual(consoleErrors, [], "no console errors");
  assert.deepEqual(externalRequests, [], "no external network requests");

  console.log(
    "PASS UI/UX suite: file drop, bundled examples, friendly errors, safe Make my report now + Undo/Redo, cross-view Undo/Redo & Ctrl+Z/Y, in-place Step 3 settings, safe PDF filename, privacy, phone Preview/Edit tabs, ecosphere-examples filter, partner-ledger mapper guidance, keyboard flow, zero console errors and zero external requests.",
  );
} finally {
  await browser.close();
  await fs.rm(dir, { recursive: true, force: true });
}
