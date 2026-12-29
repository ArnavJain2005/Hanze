<div align="center">

# Smart Report Generator

**Turn pre-calculated Ecosphere and business-case results into traceable web reports and matching PDFs.**

*A Hanze VIP2 team internship project for **The Value Engineers (TVE)** — built by Anagha, Armaan, Arnav, Dhruv, Saketh, and Satvik*

<p align="center">
  <a href="https://adoptium.net/"><img src="smart-report-field-mapping/docs/images/badges/java-21.svg" alt="Java 21" /></a>
  <a href="https://spring.io/projects/spring-boot"><img src="smart-report-field-mapping/docs/images/badges/spring-boot.svg" alt="Spring Boot 3.5.16" /></a>
  <a href="https://angular.dev/"><img src="smart-report-field-mapping/docs/images/badges/angular-20.svg" alt="Angular 20.3 Zoneless" /></a>
  <a href="#ui--ux-walkthrough"><img src="smart-report-field-mapping/docs/images/badges/wcag-aa.svg" alt="Accessibility WCAG 2.2 AA" /></a>
  <a href="#core-principles"><img src="smart-report-field-mapping/docs/images/badges/offline-first.svg" alt="Runtime 100% Offline" /></a>
  <a href="#verification--test-results"><img src="smart-report-field-mapping/docs/images/badges/tests-passing.svg" alt="Tests: 265 Java, 76 Frontend, 7 E2E" /></a>
</p>

[Overview](#overview) · [UI & UX Walkthrough](#ui--ux-walkthrough) · [Cash Flow Charts](#cash-flow-charts) · [e3value Mode](#e3value-mode) · [Pie Charts](#pie-charts) · [Quick Start](#quick-start) · [Updates & Progress](#updates) · [Verification](#verification--test-results) · [Team](#team) · [Documentation](#documentation)

</div>

---

<p align="center">
  <img src="smart-report-field-mapping/docs/images/ui-step3-workspace.png" alt="Smart Report Generator split-screen desktop workspace with Scratch-style blocks and live cash flow report preview" width="100%" />
  <br />
  <em>Step 3 desktop Report Studio: Scratch-style report blocks on the left, live sandboxed report preview with charts on the right, and a sticky toolbar on top.</em>
</p>

## Overview

The **Smart Report Generator** takes a JSON model file or a ZIP archive of Ecosphere results whose numbers are already calculated and turns them into a clean, readable HTML report and a matching PDF. Users can generate a complete report in one click or arrange tables, charts, and notes visually using **Scratch-style snap-together blocks** or a keyboard-first **List** view—then save and reuse layouts as `.srg` design files.

This is a collaborative **Hanze VIP2 team project** for **The Value Engineers (TVE)**, built together with the team's shared repository [Smart-Report-Studio](https://github.com/inver-byte/Smart-Report-Studio). The team's code and full commit history are preserved so changes can be merged cleanly in either direction.

### Core Principles

| Principle | Guarantee |
|---|---|
| **No invented figures** | The app never calculates business results, estimates, or totals. Every printed number comes directly from the uploaded file; missing values display a clear reason, never `0`. |
| **End-to-end traceability** | Clicking any figure in the HTML preview reveals its exact source path. Matching `S` references and a Sources appendix carry that audit trail into the PDF. |
| **Strict participant privacy** | Unselected participants appear nowhere in tables, charts, HTML, or PDFs. Only the `Blocks`/`List` view preference is stored locally—never uploaded data, filenames, participant names, or titles. |
| **HTML & PDF parity** | Preview and PDF are generated together from the same snapshot. **Save the PDF** remains disabled while edits are pending so the download always matches what is on screen. |
| **Offline & sandboxed** | Runs locally on `127.0.0.1` with zero external requests, CDNs, or web fonts. The live report renders inside a `sandbox=""` iframe with a strict Content-Security-Policy. |

---

## UI & UX Walkthrough

The interface follows a calm, three-step financial document workflow—**Your file → Report setup → Your report**—built on a sectioned CSS design system (`#193e34` / `#205640` forest green, `#f6f6f1` warm paper surface, crisp inline SVG icons, and WCAG 2.2 AA contrast and keyboard navigation). Completed steps in the top bar act as interactive buttons so you can move back and forth without losing your choices.

### Step 1 — File Drop, Bundled Examples & Archive Picker

Users can drag and drop JSON files or Ecosphere ZIP archives directly onto the upload zone (with instant file-type and 2 MB checks and plain-English error cards with expandable *Technical details*), or launch immediately with three bundled mock datasets: **Energy business case**, **HVAC model**, and **Cash flow results**.

<p align="center">
  <img src="smart-report-field-mapping/docs/images/ui-step1-upload.png" alt="Step 1 file upload screen with drag-and-drop dropzone and three bundled examples" width="100%" />
  <br />
  <em>Step 1: Real drag-and-drop upload area alongside three one-click bundled examples labeled as mock data.</em>
</p>

When a ZIP archive contains multiple evaluations (such as TVE's 16-result `ecosphere-examples.zip`), the **Choose a result** screen groups entries by type (*Several contract periods*, *One contract period*) and automatically reveals a live **Filter results** search box when there are more than eight items.

<p align="center">
  <img src="smart-report-field-mapping/docs/images/ui-zip-picker.png" alt="Grouped and filterable ZIP result picker showing 16 Ecosphere example results" width="100%" />
  <br />
  <em>Multi-result ZIP picker: grouped by evaluation type with instant search filtering across 16 results.</em>
</p>

<details>
<summary><strong>Guided field mapping for unfamiliar JSON files</strong> (click to preview)</summary>
<br />
<p>For non-standard JSON structures (such as <code>partner-ledger.json</code>), <strong>Check how the file is read</strong> places each figure's report name and unit side by side, highlights any field needing attention, explains why <strong>Use these choices</strong> is disabled, and provides a one-click link that moves keyboard focus directly to the missing input.</p>
<p align="center">
  <img src="smart-report-field-mapping/docs/images/ui-field-mapper.png" alt="Check how the file is read screen highlighting a missing unit on Balance after fees" width="100%" />
</p>
</details>

---

### Step 2 — Report Setup & Scratch-Style Block Builder

**Set up your report** gives users a clear split between **Make my report now** (recommended, one-click full report) and **Pick the sections** (visual builder), with **Open a saved design** available as a quiet third option. Once custom edits exist, **Make my report now** moves to a secondary button with an inline confirmation dialog and full single-step **Undo / Redo** so work is never silently overwritten.

- **Compact settings bar:** File switcher, Cash flow participant & interest rate selectors, and collapsible *Who is included, and number style* summary.
- **Sticky action bar:** Keeps **Save this design** and **Make the report →** immediately reachable without scrolling.
- **Scratch-style Blocks & List views:** Snap together blue table blocks, purple chart blocks (with per-chart title, caption, measure, and participant settings), and orange heading/paragraph notes, or switch seamlessly to the keyboard-first **List** view—both edit the same report and share one **Undo / Redo** stack. Multi-table sections can be **Split** into individual blocks and **Joined** back together.
- **Your work is kept:** The app asks before a new file, design or full report replaces unsaved changes. Undo also brings back the participant, interest rate, chart settings and diagram. If a report fails or you press **Cancel**, your design stays as it was. Saving the PDF does not count as saving the design.

<p align="center">
  <img src="smart-report-field-mapping/docs/images/ui-step2-blocks.png" alt="Step 2 Scratch-style block workspace with compact settings bar, sticky action bar, and coloured palette" width="100%" />
  <br />
  <em>Step 2: Compact cash flow settings, sticky action bar, colour-coded block palette, and snap-together report stack.</em>
</p>

---

### Step 3 — Split Desktop Report Studio & In-Place Settings

On desktop (`≥ 1000 px`), **Your report** opens as a dedicated split workspace designed to fit cleanly inside `1366 × 768` with independent pane scrolling:

- **Sticky top toolbar:** Report title input (automatically sanitized into a Windows-safe PDF filename, falling back to `smart-report.pdf`), unified **Undo / Redo** (`Ctrl+Z` / `Ctrl+Y` outside text inputs), clear preview status pill (*Up to date*, *Changes not shown yet*, or *Updating…*), **Update preview**, and **Save the PDF**.
- **Focused editing column:** Your report's stack appears first; already-included blocks stay out of the way behind a collapsible **+ Add block** drawer instead of cluttering the screen. Removing a block displays an inline **Undo removal** notice.
- **In-place Report settings:** Change participants, cash flow participant, interest rate, figures, or number formatting directly on the report screen—every change marks the preview stale and updates in place without discarding your workspace.

<p align="center">
  <img src="smart-report-field-mapping/docs/images/ui-step3-settings.png" alt="Step 3 desktop workspace with in-place Report settings expanded alongside the live preview" width="100%" />
  <br />
  <em>In-place Report settings: adjust participants, cash flow view, interest rate, and number formatting directly beside the live preview.</em>
</p>

---

### Responsive Mobile & Tablet Workspace

On phones and small tablets, Step 3 switches automatically to a clean **Preview** / **Edit** segmented layout—showing **Preview** immediately after report generation while keeping **Update preview** and **Save the PDF** pinned at the bottom. Verified with zero horizontal overflow from `360 px` to `1920 px` and at `200%` browser zoom.

<div align="center">
<table>
  <tr>
    <td align="center" width="50%">
      <img src="smart-report-field-mapping/docs/images/ui-mobile-preview.png" alt="Mobile Step 3 Preview tab at 390x844" width="320" />
      <br />
      <em><strong>Preview tab</strong> (default on mobile) with preview status and pinned PDF export bar.</em>
    </td>
    <td align="center" width="50%">
      <img src="smart-report-field-mapping/docs/images/ui-mobile-edit.png" alt="Mobile Step 3 Edit tab showing Scratch-style blocks at 390x844" width="320" />
      <br />
      <em><strong>Edit tab</strong> with touch-friendly Blocks/List editing, Undo/Redo, and collapsible Add block drawer.</em>
    </td>
  </tr>
</table>
</div>

---

## Cash Flow Charts

Implemented following TVE's requirements on 23 December 2026, all five cash flow visualizations are first-class blocks that can be reordered, renamed, configured, removed, and saved inside `.srg` layouts:

1. **Running cash balance** — nominal and discounted curves with both payback dates marked and the discounting gap highlighted.
2. **Revenue, expenses and net cash** — grouped comparison across each contract period.
3. **Net present value at each interest rate** — sensitivity curve with the break-even rate (IRR) marked.
4. **Timeline** — visual schedule of which model variant runs in each period.
5. **Net present value compared** — side-by-side comparison across evaluations within the same ZIP archive.

<p align="center">
  <img src="smart-report-field-mapping/docs/images/running-cash-balance.png" alt="Running cash balance chart with nominal and discounted lines and both payback dates marked" width="85%" />
  <br />
  <em>Running cash balance chart generated from the repository's invented cash flow sample data. See <a href="smart-report-field-mapping/docs/CASH-FLOW.md">docs/CASH-FLOW.md</a> for details.</em>
</p>

---

## e3value Mode

The value model of the uploaded file is drawn in e3value notation: actors, market segments, value activities, value interfaces with their ports, and an arrow for everything that changes hands. Green arrows are products or services, orange arrows are money.

**Open e3value mode** in Step 2 (or **e3value mode** in the Step 3 toolbar) makes the diagram editable:

- Drag boxes to move them. Drag the round handle of a participant onto a partner to add a value exchange.
- Rename any part, turn an arrow around, and add actors, market segments, activities, customer needs and boundary elements.
- Use **Undo**, **Redo**, **Arrange** and **Back to my file** at any time. Everything also works without a mouse, through the lists and the panel on the right.
- Choose the **Model version** when the results hold several.
- **Use in report** puts the result in the HTML report and the PDF, and **Save this design** keeps it in the `.srg` file. When you open that design with a file that has other participants, the app asks which diagram to use or shows the one from the file.

One drawing holds up to 24 participants. If a model is larger, the report says what is missing from the drawing.

The app does not calculate, so an edited diagram never changes the figures. The report says so under the diagram. See [the notation and the rules](smart-report-field-mapping/docs/VISUALIZATIONS.md#e3value-diagram-and-e3value-mode).

<p align="center">
  <img src="smart-report-field-mapping/docs/images/e3value-mode.png" alt="e3value mode with the HVAC model: participants, value interfaces and labelled arrows, with parts to add on the left and the selected exchange on the right" width="100%" />
  <br />
  <em>e3value mode with the HVAC example, after adding an installer and an exchange.</em>
</p>

---

## Pie Charts

Pie charts break down how a single total from the uploaded file is made up. To guarantee data integrity, a pie chart is offered **only** when a total in the file has two to six non-negative parts that add up to it, and it is never added automatically. Every slice lists the exact amounts directly from the file.

- **Energy business case:** expenses or revenue of FlexPool VPP in each year, by item.
- **HVAC model:** breakdown of retailers' revenue (participants with a loss are excluded from pie charts).
- **Cash flow results:** revenue or costs per contract period, or where revenue goes in a single period.
- **Other files:** offered only when one figure equals the sum of its parts, or when percentages total 100%. The file itself does not say that the parts belong together, so the chart is marked as a guess until you confirm it in its settings.

To add one, open **Pick the sections** (Step 2) or **+ Add block** (Step 3) and choose **draw pie chart**, then use its settings button to switch totals. See [when a pie chart is offered](smart-report-field-mapping/docs/VISUALIZATIONS.md#when-a-pie-chart-is-offered) for the exact rules.

<p align="center">
  <img src="smart-report-field-mapping/docs/images/expenses-pie.png" alt="Pie chart of one participant's expenses, with the amounts and the total from the file" width="75%" />
  <br />
  <em>Expense breakdown pie chart showing exact amounts and the file's own total.</em>
</p>

---

## Quick Start

### Run the Packaged App (Java 21 Only)

```sh
cd smart-report-field-mapping
java -jar smart-report.jar
```

Open **http://127.0.0.1:8080** in your browser and try one of the built-in paths:

1. **Cash flow evaluation:** Click **Cash flow results** under **Try an example** (or drop `try-it/cash-flow-results.zip`), open **Pickup service**, and click **Make my report now**.
2. **TVE's 16-result archive:** Drop or choose `try-it/ecosphere-examples.zip` (12 single models, 3 multi-period evaluations, and 1 ten-year mock case). Use **Filter results** and open **Growth evaluation** to see all five cash flow charts.
3. **Native business cases:** Click **Energy business case** (`vpp.json`) or **HVAC model** (`hvac.json`) under **Try an example**.
4. **Unfamiliar JSON mapping:** Drop `try-it/partner-ledger.json`, open **How we read this file → Change how this file is read**, fill in the highlighted unit, and generate a report.

### Build & Test from Source

Requires **JDK 21**, **Maven 3.9.9**, and **Node 22.12+ / 24**.

```sh
# 1. Build Angular frontend bundle & run frontend unit tests
cd smart-report-field-mapping/frontend
npm ci
npm run build
npm test

# 2. Compile Spring Boot backend, run Java tests & package JAR
cd ../backend
mvn clean package
java -jar target/smart-report-1.0.0.jar
```

`mvn clean package` also runs all Java tests. To replace the ready-made app, copy `target/smart-report-1.0.0.jar` to `smart-report-field-mapping/smart-report.jar`. The build is reproducible: the same source gives the same JAR contents.

With the server running on `http://127.0.0.1:8080`, run the Playwright end-to-end suites from a second terminal:

```sh
cd smart-report-field-mapping/frontend
npx playwright install chromium
npm run e2e
```

### Contribute a Change

1. Start a branch from `claude/project-thread-gotit8`, the default branch, and open a pull request against it.
2. If you change the app, build it as shown above. Then commit the new files in `backend/src/main/resources/static` and the new `smart-report.jar`. A change to tests or documents needs no new JAR.
3. GitHub Actions builds the app, runs every test suite below, and checks that the committed browser files and JAR match the source.

---

## Progress

| Feature / Milestone | Status |
|---|---|
| Charts and e3value diagrams rendered directly from the report's own tables | Included |
| Configurable charts and interactive report element canvas | Included |
| Scratch-style snap-together block workspace with custom heading/paragraph notes | Included |
| Splitting, moving, and joining individual tables within multi-table sections | Included |
| Ecosphere result file reader & grouped/filterable multi-result ZIP picker | Included |
| Five cash flow charts with matching auditable tables | Included |
| Cash flow participant & interest rate selection (Step 2 & in-place on Step 3) | Included |
| Complete UI/UX polish: CSS design tokens, inline SVG icons, interactive stepper, drag-and-drop & bundled examples, mapper guidance, safe *Make my report now*, split desktop & tabbed mobile workspace, cross-view Undo/Redo (`Ctrl+Z`/`Ctrl+Y`), title-based PDF filenames, WCAG 2.2 AA accessibility | Included |
| Pie charts, offered only when two to six non-negative parts add up to a total in the file | Included |
| e3value diagram in e3value notation, with the flows between participants | Included |
| e3value mode: change actors, activities, exchanges, needs and boundary elements on screen and use the result in the report | Included |
| Large comparisons keep every participant; charts state what they cannot compare | Included |
| Protection against lost work: independent save states, questions before replacing, Cancel, recovery after errors | Included |
| Text typed right after a click is kept, in the report title and in e3value mode | Included |
| Automatic checks on every pull request (GitHub Actions) | Included |
| Tested on Windows 11 with Chrome and Edge | Done |
| What-if section: adjust an input and inspect the effect | Reported working on 19 December; awaiting client decision before integration here |

## Updates

Newest first. Each major update to this repository is logged here.

| Date | Update |
|---|---|
| **29 December 2026** | Fixed two faults with fast typing. A report title typed right after switching between **Blocks** and **List** could be lost, and in e3value mode text typed right after adding a part could join the old name. A team member tested the app on Windows 11, found the title fault, confirmed both fixes and improved the e3value test. The `smart-report.jar` is rebuilt, and the screenshots on this page show the current app. |
| **29 December 2026** | Reviewed and corrected the whole codebase. **Figures:** charts no longer leave out participants, only compare the same measure, unit and periods, and never show a small figure as 0. Unclear percentages are no longer guessed, and results of different business models are no longer compared. **Your work:** a failed or cancelled report keeps your design, late server answers are ignored, and the app asks before it replaces unsaved changes. **Safety:** time and size limits for all processing steps, a stricter privacy check, and updated libraries. The large source files are split by job, and GitHub now runs all tests for each pull request. See [the architecture](smart-report-field-mapping/docs/ARCHITECTURE.md). |
| **27 December 2026** | Fixed the e3value diagrams, which showed blocks without arrows. The diagram now uses the notation of The Value Engineers' manual, reads the direction of each flow from the model, and finds the models inside cash flow ZIP files. Added **e3value mode**, where the diagram can be changed on screen and used in the report, PDF and saved design. |
| **27 December 2026** | Added pie charts for parts of a whole, such as a cost breakdown. The app lists one only when the file has a total, the parts add up to it and none is negative. |
| **25 December 2026** | Completed the full UI/UX finish across all three steps: sectioned CSS design system and inline SVG icon set, interactive stepper, plain-English error cards with expandable technical details, real file drag-and-drop and three bundled examples, grouped/filterable ZIP picker, side-by-side field mapper with missing-field focus links, safe *Make my report now* with inline confirmation and single-step Undo/Redo, split desktop & Preview-first mobile report workspace with in-place settings, unified cross-view Undo/Redo (`Ctrl+Z`/`Ctrl+Y`), Windows-safe title-based PDF filenames, new `browser-ui-ux.mjs` Playwright suite, and updated `smart-report.jar`. |
| **24 December 2026** | Added TVE's example dataset as `try-it/ecosphere-examples.zip` and verified web + PDF report generation across all 16 results. |
| **24 December 2026** | Merged the configurable report canvas, Scratch-style snap-together block workspace, and movable/splittable tables with the Ecosphere cash flow release. |
| **23 December 2026** | Added the Ecosphere result reader, five cash flow charts, and participant + interest rate controls. |

---

## Verification & Test Results

Recorded on **29 December 2026** (India time) against the packaged `smart-report.jar` on Linux with Chromium, with zero browser console errors and zero external network requests. GitHub Actions runs the same suites on every pull request.

| Test Suite | Coverage | Result |
|---|---|---|
| **Backend (JUnit / Spring Boot)** | Model readers, field mapping, actor privacy filtering, templates, cash flow & pie charts, e3value diagrams, PDF generation, API contracts | **265 passed** |
| **Frontend Unit Tests** | Layout ordering & `.srg` serialization (`layout.ts`), unified Undo/Redo history (`history.ts`), e3value diagram edits (`e3doc.ts`), friendly error formatting (`errors.ts`), safe PDF filenames (`filename.ts`), design state and saving (`workspace-state.ts`), late answers (`latest.ts`), saved mappings (`mapping.ts`) | **76 passed** |
| **Browser E2E (`browser.mjs`)** | Upload, HTML/PDF generation, figure-to-source tracing, `.srg` round-trip | **Passed** |
| **Browser E2E (`tables.mjs`)** | Splitting, dragging/moving, removing, and rejoining individual tables | **Passed** |
| **Browser E2E (`browser-cash-flow.mjs`)** | Cash flow ZIP results, participant/interest rate switching, all five charts | **Passed** |
| **Browser E2E (`browser-ui-ux.mjs`)** | File drop, bundled examples, ZIP filtering, mapper guidance, safe *Make my report now*, cross-view Undo/Redo & shortcuts, in-place Step 3 settings, privacy & `localStorage` check, mobile Preview/Edit tabs, error handling, keyboard-only flow, responsive widths (`360–1920 px` & 200% zoom) | **Passed** |
| **Browser E2E (`browser-state.mjs`)** | Failed, cancelled and expired reports; unsaved designs; a title when the view changes; late chart answers; switching diagram versions; saved mappings for rows and columns | **Passed** |
| **Browser E2E (`browser-pie.mjs`)** | A pie chart is offered for a file with a matching total, not for one without; picking another total; PDF | **Passed** |
| **Browser E2E (`browser-e3value.mjs`)** | Flows are drawn; renaming, adding, connecting, moving and undoing in e3value mode; typing right after adding a part; the edited diagram in the report, PDF and saved design; files without exchanges; phone width | **Passed** |

**Figures:** in 37 reports from the example files, all 2,448 figures equal the value in the source file and appear in the PDF.

**Windows 11:** a team member ran the seven suites in Chrome and Edge. The main workflow suite failed once in Chrome because of the title fault, which is now fixed, and passed when they ran it again. On that computer the UI/UX suite still reports console errors. The member's comparison shows that Kaspersky adds a script to the page there, and the original page gives no errors.

**Not tested:** macOS, a screen reader and real solver exports. See [the verification record](smart-report-field-mapping/docs/VERIFICATION.md).

---

## Tech Stack

| Layer | Technology |
|---|---|
| **Backend** | Java 21, Spring Boot 3.5.16, FreeMarker 2.3.35, OpenHTMLtoPDF 1.2.12 |
| **Frontend** | Angular 20.3.36 (standalone, zoneless), TypeScript 5.9.3, esbuild 0.25.12, plain CSS with design tokens & inline SVGs |
| **Testing** | JUnit 5, Spring MockMvc, Node test runner, Playwright 1.56.1 (Chromium) |

---

## Team

Built as a **Hanze VIP2 team internship project** in collaboration with **The Value Engineers (TVE)** for the ECOSPHERE ecosystem:

- **Anagha**
- **Armaan**
- **Arnav**
- **Dhruv**
- **Saketh**
- **Satvik**

This is the Shared team repository

---

## Documentation

| Document | Purpose |
|---|---|
| [smart-report-field-mapping/README.md](smart-report-field-mapping/README.md) | App folder layout, build commands, and HTTP API examples |
| [smart-report-field-mapping/RUN-GUIDE.md](smart-report-field-mapping/RUN-GUIDE.md) | Step-by-step guide for Windows, Ubuntu/WSL, blocks, list view, examples, and troubleshooting |
| [docs/CASH-FLOW.md](smart-report-field-mapping/docs/CASH-FLOW.md) | How Ecosphere cash flow results, tables, and the five charts work |
| [docs/VISUALIZATIONS.md](smart-report-field-mapping/docs/VISUALIZATIONS.md) | Chart rules, report canvas ordering, and `.srg` layout format |
| [docs/FIELD-MAPPING.md](smart-report-field-mapping/docs/FIELD-MAPPING.md) | Walkthrough for mapping unfamiliar JSON files |
| [docs/INPUT-CONTRACT.md](smart-report-field-mapping/docs/INPUT-CONTRACT.md) | Input validation limits and disclosure/privacy contract |
| [docs/ARCHITECTURE.md](smart-report-field-mapping/docs/ARCHITECTURE.md) | Modules, life of a report, percentages, limits, privacy, known limits and compatibility |
| [docs/CODE-WALKTHROUGH.md](smart-report-field-mapping/docs/CODE-WALKTHROUGH.md) | Trace a single figure from uploaded JSON to printed PDF |
| [docs/VERIFICATION.md](smart-report-field-mapping/docs/VERIFICATION.md) | Verification scope, evidence, and known limits |
