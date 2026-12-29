// e3value mode: the flows are drawn, every part can be changed, and the report shows the result.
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
const dir = await fs.mkdtemp(path.join(os.tmpdir(), "srg-e3value-"));
const shots = process.env.SRG_SHOTS;
try {
  const page = await browser.newPage({
    viewport: { width: 1440, height: 900 },
    deviceScaleFactor: shots ? 2 : 1,
  });
  const errors = [];
  page.on("pageerror", (e) => errors.push(e.message));
  const shot = (name) => shots && page.screenshot({ path: path.join(shots, name) });
  const open = async (file) => {
    await page.goto(process.env.SRG_URL || "http://127.0.0.1:8080");
    await page.getByLabel("Upload model JSON").setInputFiles(path.join(root, "try-it", file));
  };
  const mode = page.getByRole("dialog", { name: "e3value mode" });
  const canvas = mode.locator("svg.e3-canvas");
  const parts = mode.getByRole("complementary", { name: "Parts of the diagram" });
  const inspector = mode.getByRole("complementary", { name: "Selected part" });
  const exchanges = parts.getByRole("button", { name: "↔" });
  const add = (name) => parts.getByRole("button", { name, exact: true }).click();
  const has = (text) => canvas.locator("text", { hasText: text }).first().waitFor();
  const middle = async (locator) => {
    const b = await locator.boundingBox();
    return [b.x + b.width / 2, b.y + b.height / 2];
  };
  const drag = async (from, to) => {
    await page.mouse.move(...from);
    await page.mouse.down();
    await page.mouse.move(...to, { steps: 8 });
    await page.mouse.up();
  };
  const use = mode.getByRole("button", { name: "Use in report" });

  // The file's own flows are there from the start.
  await open("hvac.json");
  await page.getByRole("button", { name: "Open e3value mode" }).click();
  await canvas.waitFor();
  assert.equal(await exchanges.count(), 5);
  await has("Connection");
  assert.ok((await canvas.locator("polygon").count()) >= 10, "arrow heads");
  await shot("e3value-mode.png");

  // Rename a participant, add one, and connect it by dragging its handle.
  await parts.getByRole("button", { name: "1 ICT providers", exact: true }).click();
  await inspector.getByLabel("Name").fill("Telecom partners");
  await has("Telecom partners");
  await add("Actor");
  // Type without focusing the field ourselves. The click must select the whole default name.
  const actorName = inspector.getByLabel("Name");
  assert.deepEqual(
    await actorName.evaluate((el) => ({
      value: el.value,
      focused: document.activeElement === el,
      selected: el.selectionStart === 0 && el.selectionEnd === el.value.length,
    })),
    { value: "New actor", focused: true, selected: true },
  );
  await page.keyboard.type("Installer");
  assert.equal(await actorName.inputValue(), "Installer");
  await has("Installer");
  await drag(
    await middle(canvas.locator(".e3-link circle")),
    await middle(canvas.locator("text", { hasText: "Telecom partners" })),
  );
  await inspector.getByRole("heading", { name: "Value exchange" }).waitFor();
  assert.equal(await exchanges.count(), 6);
  await inspector.getByLabel("Value object").first().fill("Installation");
  await has("Installation");
  const turn = (from, to) =>
    inspector.getByRole("button", { name: `Installation goes from ${from} to ${to}. Turn it around.` });
  await turn("Installer", "Telecom partners").click();
  await inspector.getByText("Everything goes one way").waitFor();
  await turn("Telecom partners", "Installer").click();
  await turn("Installer", "Telecom partners").waitFor();
  await shot("e3value-edit.png");

  // The panel follows a click at once, so quick typing never lands in the name of another part.
  const nameAfter = (button) =>
    button.evaluate((b) => {
      b.click();
      return document.querySelector(".e3-inspector input").value;
    });
  assert.equal(await nameAfter(parts.getByRole("button", { name: "Installer", exact: true })), "Installer");
  assert.equal(await nameAfter(parts.getByRole("button", { name: "Telecom partners", exact: true })), "Telecom partners");
  assert.equal(await nameAfter(parts.getByRole("button", { name: "Actor", exact: true })), "New actor");
  await mode.getByRole("button", { name: "Undo" }).click();

  // An exchange without a pointer, a need with its path, and an activity.
  await parts.getByRole("button", { name: "Installer", exact: true }).click();
  await inspector.getByLabel("Add a value exchange with").selectOption({ label: "100 000 Home owners" });
  await inspector.getByRole("heading", { name: "Value exchange" }).waitFor();
  assert.equal(await exchanges.count(), 7);
  await parts.getByRole("button", { name: "Installer", exact: true }).click();
  await add("Customer need");
  await inspector.getByLabel("Name").fill("Steady work");
  await inspector.getByRole("group", { name: "Path to these exchanges" }).getByRole("checkbox").first().check();
  await has("Steady work");
  await parts.getByRole("button", { name: "Installer", exact: true }).click();
  await add("Value activity");
  await inspector.getByLabel("Name").fill("Fitting");
  await has("Fitting");

  // Move a box, take the move back, and bring it again.
  await parts.getByRole("button", { name: "Installer", exact: true }).click();
  await inspector.getByRole("heading", { name: "Actor", exact: true }).waitFor();
  const box = canvas.locator(".e3-ring");
  const place = async () => (await box.getAttribute("x")) + "," + (await box.getAttribute("y"));
  const moved = (from, same) =>
    page.waitForFunction(
      ([was, same]) => {
        const r = document.querySelector(".e3-ring");
        return !!r && (r.getAttribute("x") + "," + r.getAttribute("y") === was) === same;
      },
      [from, same],
    );
  const start = await place();
  const [x, y] = await middle(canvas.locator("text", { hasText: "Installer" }));
  await drag([x, y], [x + 130, y + 40]);
  await moved(start, false);
  await mode.getByRole("button", { name: "Undo" }).click();
  await moved(start, true);
  await mode.getByRole("button", { name: "Redo" }).click();
  await moved(start, false);

  // A part without a name cannot go into the report.
  await inspector.getByLabel("Name").fill("");
  await mode.getByRole("alert").waitFor();
  assert.equal(await use.isDisabled(), true);
  await inspector.getByLabel("Name").fill("Installer");
  await page.waitForFunction(() =>
    [...document.querySelectorAll(".e3-head button")].some(
      (b) => b.textContent.includes("Use in report") && !b.disabled,
    ),
  );
  await use.click();
  await mode.waitFor({ state: "detached" });

  // The report shows the edited diagram and says that it was edited.
  await page.getByRole("button", { name: "Blocks", exact: true }).click();
  const stage = page.getByRole("region", { name: "Your report blocks" });
  await stage.getByText("draw diagram").first().waitFor();
  const saved = page.waitForEvent("download");
  await page.getByRole("button", { name: "Save this design" }).click();
  const design = path.join(dir, "edited.srg");
  await (await saved).saveAs(design);
  const pdf = page.waitForResponse((r) => r.url().endsWith("/pdf") && r.status() === 200);
  pdf.catch(() => {});
  await stage.getByRole("button", { name: "Run these blocks" }).click();
  const frame = page.frameLocator("iframe");
  const image = frame.locator("img.visual-img[alt*='Installer']");
  await image.waitFor({ timeout: 65000 });
  const alt = await image.getAttribute("alt");
  assert.ok(alt.includes("Telecom partners") && alt.includes("Installation"), alt);
  assert.ok((await frame.locator("body").innerText()).includes("Edited by the report author"));
  await image.scrollIntoViewIfNeeded();
  await shot("e3value-report.png");
  const bytes = await (await pdf).body();
  assert.equal(bytes.subarray(0, 5).toString(), "%PDF-");
  if (shots) await fs.writeFile(path.join(shots, "e3value.pdf"), bytes);

  // The saved design brings the edited diagram back, and the file's own one is one click away.
  await open("hvac.json");
  await page.getByLabel("Upload report template").setInputFiles(design);
  await page.getByRole("button", { name: "Change the design on screen" }).click();
  await page.getByRole("button", { name: "e3value mode", exact: true }).click();
  await parts.getByRole("button", { name: "Installer", exact: true }).waitFor();
  assert.equal(await exchanges.count(), 7);
  await mode.getByRole("button", { name: "Back to my file" }).click();
  await parts.getByRole("button", { name: "Installer", exact: true }).waitFor({ state: "detached" });
  assert.equal(await exchanges.count(), 5);
  // Leaving with changes asks first.
  await mode.getByRole("button", { name: "Cancel" }).click();
  await mode.getByRole("button", { name: "Leave", exact: true }).click();
  await mode.waitFor({ state: "detached" });

  // Cash flow results: each period can have its own model.
  await open("cash-flow-results.zip");
  await page.getByRole("button", { name: "Open Pickup service" }).click();
  await page.getByRole("button", { name: "Open e3value mode" }).click();
  await canvas.waitFor();
  assert.ok((await exchanges.count()) > 0, "flows from the period's own model");
  await mode.getByRole("button", { name: "Cancel" }).click();
  await mode.waitFor({ state: "detached" });

  // A ledger has participants and no exchanges: the mode says so, and one can be drawn.
  await open("community-solar.json");
  await page.getByRole("button", { name: "Open e3value mode" }).click();
  await mode.getByText("There are no value exchanges yet").waitFor();
  await parts.locator(".e3-list button").first().click();
  await inspector.getByLabel("Add a value exchange with").selectOption({ index: 1 });
  await exchanges.first().waitFor();
  await has("Money");
  await page.setViewportSize({ width: 390, height: 800 });
  assert.ok(await use.isVisible());
  assert.ok(
    await mode.evaluate((d) => d.scrollWidth <= d.clientWidth + 1),
    "fits a phone's width",
  );
  await mode.locator(".e3-stage").scrollIntoViewIfNeeded();
  await shot("e3value-phone.png");

  assert.deepEqual(errors, []);
  console.log("e3value mode browser check passed");
} finally {
  await browser.close();
  await fs.rm(dir, { recursive: true, force: true });
}
