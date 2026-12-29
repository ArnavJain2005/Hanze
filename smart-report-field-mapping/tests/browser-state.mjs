// What stays, what is asked and what is up to date when requests fail, wait or answer out of order.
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
const dir = await fs.mkdtemp(path.join(os.tmpdir(), "srg-state-"));
try {
  const page = await browser.newPage({ viewport: { width: 1366, height: 900 } });
  const errors = [];
  page.on("pageerror", (e) => errors.push(e.message));
  const button = (name, exact = false) => page.getByRole("button", { name, exact });
  const file = (name) => path.join(root, "try-it", name);
  const open = async (what) => {
    await page.goto(process.env.SRG_URL || "http://127.0.0.1:8080");
    await page.getByLabel("Upload model JSON").setInputFiles(what);
  };
  const setup = () => page.getByRole("heading", { name: "Set up your report" }).waitFor();
  const ask = page.getByRole("alertdialog", { name: "Confirm replacing your design" });
  const stage = page.getByRole("region", { name: "Your report blocks" });
  const title = () => page.getByLabel("Report title").inputValue();
  const frame = page.frameLocator("iframe");
  const savable = () =>
    button("Save the PDF").and(page.locator(":enabled")).waitFor({ timeout: 65000 });
  const design = async (name) => {
    await button("Pick the sections").click();
    await button("Blocks", true).click();
    await stage.getByLabel("Report title").fill(name);
  };

  /**
   * Keeps every request to an address waiting until the test lets it go, so answers can arrive in
   * any order without guessing how long something takes.
   */
  const hold = async (url) => {
    let holding = true;
    const waiting = [];
    const listeners = [];
    const handler = (route) => {
      if (!holding) return route.continue();
      waiting.push(route);
      listeners.splice(0).forEach((wake) => wake());
    };
    await page.route(url, handler);
    return {
      /** The nth request, once the page has sent it. */
      async at(index) {
        while (waiting.length <= index) await new Promise((wake) => listeners.push(wake));
        return waiting[index];
      },
      /** Later requests go straight to the server; the held ones keep waiting. */
      pass: () => (holding = false),
      stop: () => page.unroute(url, handler),
    };
  };
  /** Lets a held request reach the server. The page may have given up on it already. */
  const release = (route) => route.continue().catch(() => {});

  // ---- A failed or stopped full report leaves the design as it was ----------------------------
  await open(file("vpp.json"));
  await setup();
  await design("My own report");
  // The other view is on screen within the click, so a title typed at once is not lost with the old one.
  const shows = (view, field) =>
    button(view, true).evaluate((b, field) => {
      const old = document.querySelector('[aria-label="Report title"], #title');
      b.click();
      return !old.isConnected && document.querySelector(field)?.value;
    }, field);
  assert.equal(await shows("List", "#title"), "My own report", "the list is there at once");
  assert.equal(await shows("Blocks", '.hat [aria-label="Report title"]'), "My own report", "the blocks are there at once");
  await stage.getByRole("button", { name: "Remove block" }).last().waitFor();
  const blocks = () => stage.locator("ol.stack > li[data-stack-block]").count();
  const before = await blocks();
  const broken = (route) =>
    route.fulfill({
      status: 500,
      contentType: "application/json",
      body: JSON.stringify({ code: "PDF_FAILED", message: "The PDF could not be made." }),
    });
  await page.route("**/api/reports", broken);
  await button("Make my report now").click();
  await ask.getByRole("button", { name: "Replace and make report" }).click();
  await page.getByRole("alert").waitFor();
  assert.equal(await title(), "My own report", "a failed report keeps the title");
  assert.equal(await blocks(), before, "a failed report keeps the blocks");
  await page.unroute("**/api/reports", broken);

  let held = await hold("**/api/reports");
  await button("Make my report now").click();
  await ask.getByRole("button", { name: "Replace and make report" }).click();
  await held.at(0);
  await button("Cancel", true).click();
  await page.getByText("Stopped. Your design is unchanged.").waitFor();
  assert.equal(await title(), "My own report", "a stopped report keeps the title");
  assert.equal(await blocks(), before, "a stopped report keeps the blocks");
  await held.stop();

  // ---- Another file asks first, and saving the PDF does not save the design ---------------------
  await stage.getByRole("button", { name: "Run these blocks" }).click();
  await savable();
  const pdf = page.waitForEvent("download");
  await button("Save the PDF").click();
  assert.equal((await pdf).suggestedFilename(), "My own report.pdf");
  await button("Change the design").click();
  const other = page.getByLabel("Change model JSON");
  await other.setInputFiles(file("hvac.json"));
  await ask.getByRole("button", { name: "Keep my design" }).click();
  assert.equal(await title(), "My own report", "the design and its file stay");
  // A file that cannot be read never takes the place of one that can.
  await other.setInputFiles({ name: "broken.json", mimeType: "application/json", buffer: Buffer.from("{") });
  await page.getByRole("alert").waitFor();
  assert.equal(await title(), "My own report", "a broken file changes nothing");
  const kept = page.waitForEvent("download");
  await button("Save this design").click();
  const saved = path.join(dir, "own.srg");
  await (await kept).saveAs(saved);
  await other.setInputFiles(file("hvac.json"));
  await button("Pick the sections").waitFor(); // saved, so there is nothing to ask

  // ---- Charts: an old answer does not replace a newer one ---------------------------------------
  await open(file("community-solar.json"));
  await setup();
  await button("Pick the sections").click();
  await button("Blocks", true).click();
  await stage.getByRole("button", { name: "Remove block" }).nth(1).waitFor();
  await page.locator("summary").filter({ hasText: "Who is included" }).click();
  const people = page.getByRole("group").getByRole("checkbox");
  const all = await stage.innerText();
  held = await hold("**/api/visuals");
  await people.nth(0).uncheck(); // without the cooperative, its charts do not fit
  // The page asks twice: for the draft, and for a report with every section.
  const old = [await held.at(0), await held.at(1)];
  held.pass();
  const newer = page.waitForResponse((r) => r.url().endsWith("/visuals"));
  await people.nth(0).check();
  await newer;
  await page.waitForFunction(() => !document.querySelector(".checking"));
  for (const request of old) await release(request);
  await held.stop();
  await page.waitForFunction(() => !document.querySelector(".checking"));
  assert.equal(await people.nth(0).isChecked(), true, "the newer choice stays");
  assert.equal(await stage.innerText(), all, "a late answer changes nothing");

  // ---- The text of a saved design ------------------------------------------------------------------
  await open(file("vpp.json"));
  await setup();
  await page.getByLabel("Upload report template").setInputFiles(saved);
  await button("Make the report →").click();
  await savable();
  await button("Change the design").click();
  await button("Edit the design text").click();
  await page.getByLabel("Design text").fill("# Changed by hand\n{{> actors}}\n");
  await button("Your report").click();
  await page.getByText("Changes not shown yet").waitFor();
  assert.ok(await button("Save the PDF").isDisabled(), "the PDF shows the older text");
  await button("Update preview").click();
  await savable();
  assert.equal(await frame.locator("h1").innerText(), "Changed by hand");

  // ---- A preview that the server no longer has -----------------------------------------------------
  await page.clock.install();
  await page.clock.fastForward(20 * 60 * 1000);
  await open(file("vpp.json"));
  await setup();
  await design("Kept for a while");
  await stage.getByRole("button", { name: "Run these blocks" }).click();
  await savable();
  await page.clock.fastForward(60 * 60 * 1000);
  await page.getByText("Preview expired").waitFor();
  assert.ok(await button("Save the PDF").isEnabled(), "the PDF is already in the browser");
  await button("Update preview").click();
  await page.getByText("Preview expired").waitFor({ state: "detached" });

  // ---- e3value mode ------------------------------------------------------------------------------------
  await open(file("cash-flow-results.zip"));
  await button("Open Pickup service").click();
  await setup();
  await design("Pickup");
  await button("e3value mode", true).first().click();
  const mode = page.getByRole("dialog", { name: "e3value mode" });
  const versions = mode.getByLabel("Model version");
  const use = mode.getByRole("button", { name: "Use in report" });
  const names = () => mode.locator(".e3-parts > .e3-list").first().innerText();
  await versions.and(page.locator(":enabled")).waitFor();
  const [last, first] = await versions.locator("option").evaluateAll((all) => all.map((o) => o.value));
  const lastNames = await names();
  held = await hold("**/api/e3value");
  await versions.selectOption(first);
  const slow = await held.at(0);
  assert.ok(await use.isDisabled(), "nothing is accepted while a version is on its way");
  await versions.selectOption(last);
  await release(await held.at(1));
  await use.and(page.locator(":enabled")).waitFor();
  await release(slow);
  assert.equal(await versions.inputValue(), last, "the last choice wins");
  assert.equal(await names(), lastNames, "the drawing belongs to the version in the list");
  await held.stop();
  await versions.selectOption(first);
  await use.and(page.locator(":enabled")).waitFor();
  const firstNames = await names();
  assert.notEqual(firstNames, lastNames, "the two versions have other participants");
  // Undo in the drawing brings its version back and does not reach the report below.
  await mode.locator("svg.e3-canvas").focus();
  await page.keyboard.press("Control+z");
  await page.waitForFunction(
    (value) => document.querySelector(".e3-version select").value === value,
    last,
  );
  assert.equal(await names(), lastNames);
  await page.keyboard.press("Control+y");
  await page.waitForFunction(
    (value) => document.querySelector(".e3-version select").value === value,
    first,
  );
  await use.and(page.locator(":enabled")).click();
  await mode.waitFor({ state: "detached" });
  assert.equal(await title(), "Pickup", "the report did not hear the keys");
  // The version is part of the saved design.
  const picked = page.waitForEvent("download");
  await button("Save this design").click();
  const versioned = path.join(dir, "version.srg");
  await (await picked).saveAs(versioned);
  assert.ok((await fs.readFile(versioned, "utf8")).includes(first), "the version is saved");
  await page.getByLabel("Upload report template").setInputFiles(versioned);
  await button("Change the design on screen").click();
  await button("e3value mode", true).first().click();
  await use.and(page.locator(":enabled")).waitFor();
  assert.equal(await versions.inputValue(), first, "the saved version opens again");
  assert.equal(await names(), firstNames);

  // ---- Reading a file: number IDs and figures in columns --------------------------------------------------
  const upload = (name, value) => ({
    name,
    mimeType: "application/json",
    buffer: Buffer.from(JSON.stringify(value)),
  });
  const mapper = async () => {
    await setup();
    await page.getByText("How we read this file").click();
    await button("Change how this file is read").click();
    await page.getByRole("heading", { name: "Check how the file is read" }).waitFor();
  };
  await open(
    upload("branches.json", [
      { branch: 101, year: 2027, revenueEUR: 12.5, currency: "EUR" },
      { branch: 102, year: 2027, revenueEUR: 8.25, currency: "EUR" },
    ]),
  );
  await mapper();
  const owner = page.getByLabel("Who or what does each row describe");
  const owners = await owner.locator("option").evaluateAll((all) => all.map((o) => o.value));
  assert.ok(owners.includes("/branch"), "a number can identify a participant: " + owners);
  assert.ok(!owners.includes("/currency"), "a unit is not a participant");
  await owner.selectOption("@row");
  const choices = path.join(dir, "rows.json");
  const rows = page.waitForEvent("download");
  await button("Save choices to a file").click();
  await (await rows).saveAs(choices);
  await owner.selectOption("/branch");
  await page.getByLabel("Load saved choices").setInputFiles(choices);
  await page.getByText("Saved choices loaded.", { exact: false }).waitFor();
  assert.equal(await owner.inputValue(), "@row", "saved choices for rows open again");
  await button("Use these choices").click();
  await setup();

  await open(
    upload("years.json", [
      { party: "North", unit: "EUR", 2027: 10, 2028: 20 },
      { party: "South", unit: "EUR", 2027: 5, 2028: 0.04 },
    ]),
  );
  await mapper();
  const period = page.getByLabel("Which column gives the time period");
  assert.equal(await period.inputValue(), "@columns");
  const columns = page.waitForEvent("download");
  await button("Save choices to a file").click();
  const matrix = path.join(dir, "columns.json");
  await (await columns).saveAs(matrix);
  await page.getByLabel("Load saved choices").setInputFiles(matrix);
  await page.getByText("Saved choices loaded.", { exact: false }).waitFor();
  await button("Use these choices").click();
  await setup();
  await button("Make my report now").click();
  await savable();
  const text = await frame.locator("body").innerText();
  for (const value of ["North", "South", "2027", "2028", "20", "0.04", "EUR"])
    assert.ok(text.includes(value), value + " is in the report");

  assert.deepEqual(errors, []);
  console.log(
    "PASS failed and stopped reports, unsaved designs, late answers, edited design text, expired previews, diagram versions and undo, number IDs and saved choices for rows and columns.",
  );
} finally {
  await browser.close();
  await fs.rm(dir, { recursive: true, force: true });
}
