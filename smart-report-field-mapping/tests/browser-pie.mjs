// Pie charts: offered when parts add up to a total in the file, absent when they do not.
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
const dir = await fs.mkdtemp(path.join(os.tmpdir(), "srg-pie-"));
try {
  const page = await browser.newPage({
    viewport: { width: 1366, height: 900 },
    deviceScaleFactor: process.env.SRG_SHOTS ? 2 : 1,
  });
  const errors = [];
  page.on("pageerror", (e) => errors.push(e.message));
  const open = async (file) => {
    await page.goto(process.env.SRG_URL || "http://127.0.0.1:8080");
    // The palette's second catalog lists every chart the whole file supports.
    const catalogs = Promise.all(
      [1, 2].map((n) => {
        let seen = 0;
        return page.waitForResponse((r) => r.url().endsWith("/api/visuals") && ++seen === n);
      }),
    );
    await page.getByLabel("Upload model JSON").setInputFiles(path.join(root, "try-it", file));
    await page.getByRole("button", { name: "Pick the sections" }).click();
    await page.getByRole("button", { name: "Blocks", exact: true }).click();
    await catalogs;
  };
  const stage = page.getByRole("region", { name: "Your report blocks" });
  const pies = page
    .getByRole("region", { name: "Blocks to add" })
    .getByRole("button", { name: /draw pie chart/ });

  await open("vpp.json");
  await pies.first().waitFor();
  assert.equal(await pies.count(), 1);
  assert.equal(await stage.getByText("draw pie chart").count(), 0, "never added by itself");
  await pies.click();
  const expenses = "Expenses by item — FlexPool VPP, 2027";
  await stage.getByRole("button", { name: "Settings for " + expenses }).click();
  if (process.env.SRG_SHOTS)
    await page.screenshot({ path: path.join(process.env.SRG_SHOTS, "pie-setup.png") });
  await stage.getByLabel("FlexPool VPP · Revenue · 2030").check();
  await stage.locator("b", { hasText: "FlexPool VPP · Revenue · 2030" }).waitFor();
  await stage.getByRole("button", { name: "Run these blocks" }).click();
  const pie = page.frameLocator("iframe").locator("img.visual-img[alt*='Pie chart']");
  await pie.waitFor({ timeout: 65000 });
  const alt = await pie.getAttribute("alt");
  assert.ok(alt.startsWith("Revenue by item — FlexPool VPP, 2030"), alt);
  assert.ok(alt.includes("FCR capacity payment") && alt.includes("Total "), alt);
  if (process.env.SRG_SHOTS) {
    await pie.scrollIntoViewIfNeeded();
    await page.screenshot({ path: path.join(process.env.SRG_SHOTS, "pie-report.png") });
  }
  const save = page.getByRole("button", { name: "Save the PDF" }).and(page.locator(":enabled"));
  await save.waitFor({ timeout: 65000 });
  const download = page.waitForEvent("download");
  await save.click();
  const pdf = path.join(process.env.SRG_SHOTS || dir, "pie.pdf");
  await (await download).saveAs(pdf);
  assert.equal((await fs.readFile(pdf)).subarray(0, 5).toString(), "%PDF-");

  // This file has no total for its figures, so a pie chart is not an option at all.
  await open("community-solar.json");
  await page
    .getByRole("region", { name: "Blocks to add" })
    .getByRole("button", { name: /draw / })
    .first()
    .waitFor();
  assert.equal(await pies.count(), 0);
  assert.deepEqual(errors, []);
  console.log("Pie chart browser check passed");
} finally {
  await browser.close();
  await fs.rm(dir, { recursive: true, force: true });
}
