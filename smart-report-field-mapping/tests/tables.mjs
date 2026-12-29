// Splits a section into tables, arranges them around a chart, saves, reopens and prints.
import { createRequire } from "node:module";
import { fileURLToPath } from "node:url";
import path from "node:path";
import fs from "node:fs/promises";
import os from "node:os";
import assert from "node:assert/strict";
const require = createRequire(new URL("../frontend/package.json", import.meta.url));
const { chromium } = require("playwright");
const root = fileURLToPath(new URL("../", import.meta.url));
const browser = await chromium.launch({
  headless: true,
  ...(process.env.CHROMIUM_PATH ? { executablePath: process.env.CHROMIUM_PATH } : {}),
});
const dir = await fs.mkdtemp(path.join(os.tmpdir(), "srg-tables-"));
const shot = async (page, name) => {
  if (process.env.SRG_SHOTS)
    await page.screenshot({ path: path.join(process.env.SRG_SHOTS, name), fullPage: true });
};
try {
  const page = await browser.newPage({ viewport: { width: 1280, height: 1000 } });
  const errors = [];
  page.on("pageerror", (e) => errors.push(e.message));
  await page.goto(process.env.SRG_URL || "http://127.0.0.1:8080");
  await page.getByLabel("Upload model JSON").setInputFiles(path.join(root, "try-it/hvac.json"));
  await page.getByRole("button", { name: "Pick the sections" }).click();
  const stage = page.getByRole("region", { name: "Your report blocks" });
  const palette = page.getByRole("region", { name: "Blocks to add" });
  const frame = page.frameLocator("iframe");
  const words = () =>
    stage.locator("li[data-stack-block]").evaluateAll((items) =>
      items.map((li) => li.querySelector("b")?.textContent ?? ""),
    );
  const settle = async (check, what) => {
    for (let i = 0; i < 200; i++) {
      if (check(await words())) return;
      await page.waitForTimeout(25);
    }
    assert.fail(what + ": " + (await words()).join(" | "));
  };
  const section = "Results for the contract period";
  await settle((w) => w[0] === section && w.length === 2, "one section and its suggested chart");
  const chart = (await words())[1];
  await stage.getByRole("button", { name: "Split into tables: " + section }).click();
  await settle((w) => w.length > 3 && w.slice(0, -1).every((x) => x.startsWith(section + ": ")), "split");
  const split = await words();
  // Undo and split again, then put the chart between the tables.
  await stage.getByRole("button", { name: "Undo" }).click();
  await settle((w) => w.length === 2, "undo split");
  await stage.getByRole("button", { name: "Split into tables: " + section }).click();
  await settle((w) => w.length === split.length, "split again");
  for (let at = split.length - 1; at > 1; at--) {
    await stage.getByRole("button", { name: "Move block " + chart + " up" }).click();
    await settle((w) => w[at - 1] === chart, "chart up to " + (at - 1));
  }
  // A removed table waits in the palette and does not come back by itself.
  const removed = split[1];
  await stage.getByRole("button", { name: "Remove block " + removed, exact: true }).click();
  await settle((w) => !w.includes(removed), "removed");
  await page.waitForTimeout(700);
  assert.ok(!(await words()).includes(removed));
  await palette.getByRole("button", { name: "Add block: show table " + removed, exact: true }).waitFor();
  await shot(page, "tables-setup.png");
  const arranged = await words();
  assert.equal(arranged[1], chart);
  const file = path.join(dir, "tables.srg");
  const saving = page.waitForEvent("download");
  await page.getByRole("button", { name: "Save this design" }).click();
  await (await saving).saveAs(file);
  const saved = await fs.readFile(file, "utf8");
  assert.equal(saved.match(/\{\{> table period [0-9a-f]{12}\}\}/g).length, split.length - 2);
  await stage.getByRole("button", { name: "Run these blocks" }).click();
  const expected = arranged.map((w) => w.replace(section + ": ", ""));
  const shown = async () =>
    frame.locator("h3").evaluateAll((all) => all.map((h) => h.textContent));
  await frame.locator(".visual-card").waitFor({ timeout: 65000 });
  assert.deepEqual(await shown(), expected);
  assert.equal(await frame.locator("h2").filter({ hasText: section }).count(), 1);
  assert.ok(!(await frame.locator(".visual-img").getAttribute("alt")).includes(removed.replace(section + ": ", "")));
  await shot(page, "tables-report.png");
  // The list view has the same controls.
  await page.getByRole("button", { name: "List", exact: true }).click();
  const canvas = page.getByRole("region", { name: "Report elements" });
  await canvas.getByRole("button", { name: "Move " + arranged[2] + " earlier" }).click();
  await canvas.getByLabel("Add a report element").selectOption({ label: removed });
  await page.getByRole("button", { name: "Update preview" }).click();
  await page.getByRole("button", { name: "Save the PDF" }).and(page.locator(":enabled")).waitFor({ timeout: 65000 });
  await frame.locator("h3").nth(expected.length).waitFor();
  assert.deepEqual((await shown()).slice(0, 2), [expected[0], expected[2]]);
  assert.equal((await shown()).at(-1), removed.replace(section + ": ", ""));
  await shot(page, "tables-list.png");
  await canvas.getByRole("button", { name: "Join tables: " + arranged[0] }).click();
  await canvas.getByRole("button", { name: "Split into tables: " + section }).waitFor();
  // Reopen the saved design; a deselected participant's table leaves with a note.
  await page.getByRole("button", { name: "Change the design" }).click();
  await page.getByLabel("Upload report template").setInputFiles(file);
  // The design has edits that are not saved, so the app asks before it replaces them.
  await page.getByRole("button", { name: "Replace my design" }).click();
  await page.getByRole("button", { name: "Change the design on screen" }).click();
  await page.getByRole("button", { name: "Blocks", exact: true }).click();
  await settle((w) => w.join() === arranged.join(), "reopened design");
  await page.getByText("Who is included").click();
  const person = page.getByRole("checkbox", { name: expected[0], exact: true });
  await person.uncheck();
  await settle((w) => !w.includes(arranged[0]), "table of a deselected participant");
  await page.getByText("Removed single tables").waitFor();
  await person.check();
  await settle((w) => w.includes(arranged[0]) && !w.includes(removed), "table comes back");
  await page.setViewportSize({ width: 390, height: 844 });
  assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
  await shot(page, "tables-phone.png");
  assert.deepEqual(errors, []);
  console.log("PASS split, join, undo, move, remove and re-add single tables, saved design, participant changes and mobile width.");
} finally {
  await browser.close();
  await fs.rm(dir, { recursive: true, force: true });
}
