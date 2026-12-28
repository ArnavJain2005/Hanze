// The cash flow path: ZIP, choose a result, participant and rate, report, PDF.
import { createRequire } from "node:module";
import { fileURLToPath } from "node:url";
import path from "node:path";
import fs from "node:fs/promises";
import assert from "node:assert/strict";
const require = createRequire(
  new URL("../frontend/package.json", import.meta.url),
);
const { chromium } = require("playwright");
const root = fileURLToPath(new URL("../", import.meta.url));
const shots = process.env.SHOTS;
const browser = await chromium.launch({
  headless: true,
  ...(process.env.CHROMIUM_PATH
    ? { executablePath: process.env.CHROMIUM_PATH }
    : {}),
});
try {
  const page = await browser.newPage({ viewport: { width: 1280, height: 900 } });
  const errors = [];
  page.on("pageerror", (e) => errors.push(e.message));
  const shot = async (name) => {
    if (shots)
      await page.screenshot({ path: path.join(shots, name), fullPage: true });
  };
  await page.goto(process.env.SRG_URL || "http://127.0.0.1:8080");
  await page
    .getByLabel("Upload model JSON")
    .setInputFiles(path.join(root, "try-it/cash-flow-results.zip"));
  await page.getByRole("heading", { name: "Choose a result" }).waitFor();
  assert.equal(await page.getByRole("button", { name: /^Open / }).count(), 5);
  await shot("1-results.png");
  await page.getByRole("button", { name: "Open Pickup service" }).click();
  await page.getByRole("heading", { name: "Set up your report" }).waitFor();
  const person = page.getByLabel("Cash flow participant");
  const rate = page.getByLabel("Interest rate", { exact: true });
  assert.equal(await person.inputValue(), "act-workshop");
  await shot("2-setup.png");

  // One click, own rate.
  const frame = page.frameLocator("iframe");
  await page.getByRole("button", { name: "Make my report now" }).click();
  await frame.locator("h1").waitFor({ timeout: 65000 });
  const own = await frame.locator("body").innerText();
  for (const text of ["Running cash balance", "1 Jan 2029", "15,068.01"])
    assert.ok(own.includes(text), text);
  assert.equal(await frame.locator("img.visual-img").count(), 5);
  await shot("3-report.png");

  // The charts are blocks too: move one, then update the preview.
  const stage = page.getByRole("region", { name: "Your report blocks" });
  const balance = stage
    .locator("li[data-stack-block]")
    .filter({ hasText: "draw line chart" })
    .filter({ hasText: "Running cash balance" });
  await balance.getByRole("button", { name: /up/ }).click();
  await page.getByRole("button", { name: "Update preview" }).click();
  await page.getByText("The preview and PDF still show").waitFor({ state: "detached" });
  await frame.locator("h1").waitFor({ timeout: 65000 });
  await shot("3b-moved.png");

  // Another rate changes the present value.
  await page.getByRole("button", { name: "Change the design" }).click();
  await rate.selectOption("0.05");
  const pdf = page.waitForResponse(
    (r) => r.url().endsWith("/pdf") && r.status() === 200,
  );
  await page.getByRole("button", { name: "Make the report →" }).click();
  await frame.locator("h1").waitFor({ timeout: 65000 });
  assert.ok(
    (await frame.locator("body").innerText()).includes("15,754.05"),
    "NPV at 5%",
  );
  assert.equal((await (await pdf).body()).subarray(0, 5).toString(), "%PDF-");

  // Leaving out the participant in view moves the view to someone who is included.
  await page.getByRole("button", { name: "Change the design" }).click();
  await page
    .locator("summary")
    .filter({ hasText: "Who is included, and number style" })
    .click();
  await page.getByRole("checkbox", { name: "Repair workshop" }).uncheck();
  await page.waitForFunction(
    () =>
      document.querySelector('[aria-label="Cash flow participant"]').value !==
      "act-workshop",
  );
  await page.getByRole("button", { name: "Make the report →" }).click();
  await frame.locator("h1").waitFor({ timeout: 65000 });
  assert.ok(
    !(await frame.locator("body").innerText()).includes("Repair workshop"),
  );

  // A different result from the same ZIP, without uploading again.
  await page.getByRole("button", { name: "Change the design" }).click();
  await page.getByRole("button", { name: "Choose another result" }).click();
  await page.getByRole("button", { name: "Open Cargo bike purchase" }).click();
  // The design has edits that are not saved, so the app asks before it replaces them.
  await page.getByRole("button", { name: "Replace my design" }).click();
  await page.getByRole("heading", { name: "Set up your report" }).waitFor();
  await page.getByRole("button", { name: "Make my report now" }).click();
  await frame.locator("h1").waitFor({ timeout: 65000 });
  assert.ok(
    (await frame.locator("body").innerText()).includes("1 Jan 2033"),
    "discounted payback",
  );
  await page.setViewportSize({ width: 390, height: 844 });
  await page.getByRole("button", { name: "Change the design" }).click();
  assert.ok(
    await page.evaluate(
      () => document.documentElement.scrollWidth <= innerWidth,
    ),
  );
  await shot("4-phone.png");
  assert.deepEqual(errors, []);
  console.log("PASS cash flow ZIP, participant, rate, privacy, PDF and phone width.");
} finally {
  await browser.close();
}
