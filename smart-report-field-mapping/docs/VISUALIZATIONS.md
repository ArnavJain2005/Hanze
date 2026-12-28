# Configurable visualizations and the report canvas

Charts and the e3value diagram are report elements, like table sections. The server decides which ones fit the uploaded model, the selected participants and the sections and figures in the layout. The user chooses from that list, adjusts a few supported settings and arranges charts and tables together. The server alone chooses and draws chart data, see the [code map](#6-code-map). Angular never computes or draws it.

## 1. User flow

1. **Upload a JSON model.** Nothing changes here.
2. **Report setup (customizations).** Choose **Pick the sections**. Under **Charts and diagrams** the app lists only the visualizations the server reports as compatible with the current sections, figure filter and participants. Suggested charts are preselected, which keeps the old automatic choice. Each chosen chart can get its own title and caption, and where the data allows, a measure choice and a participant subset. The list refreshes when sections, figures or participants change. A chart that no longer fits is removed with a note.
3. **Your report (canvas).** **Report elements** lists the table sections and the chosen charts in report order. Drag an element, or use its ↑ and ↓ buttons, to move it. × removes it. **Add a table or chart…** puts one back. **Sources** is fixed at the end. After a change the preview is marked out of date and **Save the PDF** is disabled until **Update preview** regenerates the HTML and PDF, so the PDF always matches the preview.
4. **Preview and download.** The sandboxed HTML preview and the PDF are the same generation, as before.

**Make my report now** still works in one click. It uses every section, figure and participant, adds the suggested charts, places each chart after its source section and generates the report.

### Block workspace

The default view of both screens is a Scratch-style workspace (`blocks.ts`). It is a second way to edit the same ordered list, so it needs no new API and no new layout version.

- The palette shows the catalog for the current draft, plus the charts that would fit if every section were included. Those extra charts come from a second `/api/visuals` call. Adding one also adds its source section, and the server then checks it again like any other chart.
- Heading and paragraph blocks are saved as the plain `## …` and text lines that the grammar already had. Text that starts with `#` or `!`, or contains brackets or braces, is refused on screen because the server would read it as a command or reject it.
- A builder file with extra text opens on screen only if it is version 2. Version 1 files with custom text still open in the text editor, because opening them on screen would drop their automatic charts.
- Blocks are single-use, except for text (up to 12). Nesting and conditions are not supported, because a report is one ordered list.

## 2. Visualization types

| Type | Kind | Needs | Settings | Suggested |
|---|---|---|---|---|
| `trend-line` | Line | `trend` with 2+ years | participants (1+) | 1st choice of time series |
| `cash-line` | Line | `cash` with 2+ years | participants (1+) | if no trend |
| `metrics-line` | Line | `metrics` with 2+ periods, same unit | one measure and 2+ participants; or, for one participant, up to 6 same-unit measures | if no trend or cash |
| `npv-bars` | Diverging bars | `npv` with 2+ participants | participants (2+) | 1st choice of comparison |
| `period-bars` | Grouped bars | `period` with 2+ participants sharing measures | up to 4 same-unit measures; participants (2+) | if no npv |
| `period-breakdown` | Bars | `period` with one participant | 2–10 same-unit figures | if no npv |
| `metrics-bars` | Diverging bars | single-period `metrics` for 2+ participants | one measure; participants (2+) | if none above |
| `metrics-breakdown` | Bars | single-period `metrics` for one participant | 2–10 same-unit figures | if none above |
| `balances-line` | Line | cash flow results with `balances` | title and caption only | always |
| `statement-bars` | Grouped bars, or bars for one contract period | cash flow results with `statement` | title and caption only | always |
| `rates-curve` | Line | cash flow results with `rates` | title and caption only | always |
| `timeline-lanes` | Timeline | cash flow results with `timeline` | title and caption only | always |
| `comparison-bars` | Grouped bars or bars | cash flow results with `comparison`, 2+ results | title and caption only | always |
| `financials-pie` | Pie | `financials` where a year's items add up to its total | which total: participant, expenses, revenue or investment, and year | never |
| `period-pie` | Pie | `period` where a participant's revenue covers its expenses | which participant | never |
| `statement-pie` | Pie | cash flow results with `statement`: contract periods that add up to the total, or revenue that covers the costs | which total | never |
| `metrics-pie` | Pie | `metrics` where one figure is the sum of the others in its unit, or percentages make 100 | which total and period | never |
| `diagram` | e3value diagram | any model, up to 24 participants per drawing | title, caption, the model version when the results have several, and e3value mode | never |

The five cash flow charts follow the participant and interest rate chosen under **Cash flow view**. [CASH-FLOW.md](CASH-FLOW.md) explains them.

Every type has an optional **title** (up to 120 characters) and **caption** (up to 240). Both are plain text. Brackets, braces and control characters are rejected, as in template text.

The relevance gate from the archive is unchanged. A type is offered only when the active tables hold comparable figures, with at least two points or bars in one unit. A single scalar, or figures in mixed units, produce no chart.

### What a chart keeps, and what it says

- **Every participant.** A chart shows all selected participants it can compare. Large comparisons continue in further images with the same scale. Participants without comparable figures are named in a note, on the setup screen and under the chart.
- **Same measure, same unit, same periods.** Figures are compared only when all three agree. A measure that exists for other periods or units is a choice of its own.
- **Measures.** `minMeasures` and `maxMeasures` in the catalog give the allowed number. The screen blocks a selection outside it, and the server refuses it. An invalid choice is never replaced by another one.
- **Small and missing figures.** A nonzero figure is never written as 0. Zero has no bar, a tiny figure has a hairline and a missing one is marked "n/a". The source card holds the exact stored value.
- **Labels.** When names do not fit side by side they are written at an angle, and figures that have no room stay in the table.

A note cannot be removed by a custom caption. Only one time series and one comparison are suggested, as before.

### When a pie chart is offered

A pie chart says that its slices make up a whole. The app offers one only when the file shows that:

- The parts and their total are in the same table, in the same unit. For percentages the total is 100.
- The parts add up to that total. A difference up to 0.1% of the total counts as rounding.
- No part is negative or missing. A participant with a loss therefore gets no revenue pie chart.
- There are 2 to 6 slices. More cannot be told apart, and merging small ones would invent a figure. A part that is zero has no slice.
- In files without a known structure (`metrics`), the sum must hold in every period. In one period it could be a coincidence. Such a match is still a guess, so the chart is marked `inferred` and its caption says that the file does not state the relation. The author can tick a box to confirm it, which saves `"confirmed": true` in the design. Two participants' figures are never added up, because the file does not say that they form a whole.

If no total passes, the pie chart is not in the list. The slice list shows the amounts from the file. It shows no percentages, because the app would have to calculate them. The numbers in the slices match the list, so the chart also works without colour. Items hidden behind "Exchange with other party" count as missing, so that total is not offered.

`measures` holds one key. The key is a digest, like a table key, so it does not spell out a participant ID.

### e3value diagram and e3value mode

The diagram uses the notation of The Value Engineers' [e3value user manual](https://e3value-user-manual.thevalueengineers.nl/):

| Sign | Meaning |
|---|---|
| Box | Actor, one party |
| Stacked boxes | Market segment, many parties that value things alike |
| Rounded box inside a participant | Value activity |
| Pill with triangles on an edge | Value interface with its value ports. A triangle that points out gives, one that points in receives. |
| Arrow with a label | Value transfer and its value object. Green is a product or service, orange is money. |
| Dot in a circle | Customer need, the start of a dependency path |
| Cross in a circle | Boundary element, the end of a dependency path |
| Dotted line | Dependency path |

**Where the flows come from.** `E3Reader.java` reads the exchanges from the model. In the Ecosphere metamodel the first offering of a value interface comes in and the second goes out, so the direction follows from that order. If the order gives no answer, the direction in which the line was drawn is used. Cash flow results hold no model themselves. The reader opens the model named in `periods[].source` inside the same ZIP. If the periods use different models, **Model version** picks one. Files without exchanges, such as ledgers, show their participants only, and the caption says so.

**e3value mode** (`e3.ts`) edits a copy of that diagram. The browser changes only the outline: names, parts, exchanges and positions. The server checks each version and works out the drawing (`E3Scene.java`), so the screen, the HTML report and the PDF show the same picture. The edited diagram is one `!diagram` line in the layout. The report then says that the diagram was edited and that the figures were not recalculated. A participant who is left out of the report also leaves the edited diagram. The server refuses a diagram with participants that are neither in the file nor added by the author. Moving parts does not count as an edit of the model.

**Large models.** One drawing holds up to 24 participants, 60 activities and 80 exchanges with 8 flows each. The participant selection is applied first. If the model is still larger, the drawing says "This drawing is not complete" and what is missing.

Not supported: AND and OR gates, cardinality, and one value interface drawn with several partners at once (each exchange gets its own interface).

### Why the e3value diagram is optional

The archive added the diagram to every report. It is now offered but never preselected:

- v0.7 lists "Including the e3value diagram image" as out of scope, and the v1 requirements keep that line. Defaulting it on would change the baseline without a decision from the project lead.
- The diagram shows the model structure, including activity names and value-exchange labels. This is not numeric data, but it goes beyond the tables a user picked. An explicit choice is the safer default.
- Its labels are drawn inside an image. They are now repeated in the image's alt text, so the excluded-actor scan covers them (section 5).

If the project lead wants the diagram in every report, change `Visuals.recommended` to include `diagram`. The UI and version 1 layouts then follow.

### Sections with several tables

A section such as `financials` (one table per actor) or `assumptions` (two tables) starts as **one element**. **Split** replaces it with one element per table, and **Join** reverses that. Splitting is optional because the whole section follows the participant selection by itself, which suits most reports.

- **Stable keys.** Each table has a 12-digit key made from its section and its participant or part, not from its position. Changing the participants can therefore never put someone else's table in a saved place. The key is a digest, so the file does not spell out participant IDs. It is not secret: someone who has the model can work out which participant it belongs to.
- **Participant changes.** On screen, a deselected participant's table leaves with a note. A newly selected participant's table joins its section. A table the user removed stays removed. When a report is generated, a layout that places an unavailable table is rejected.
- **Charts.** A chart plots only tables that are in the report. If a table is left out, its participant also leaves the charts of that section and their participant setting.
- **Headings.** The builder writes the section heading once above consecutive tables of a section, even with charts or paragraphs in between. It writes it again after another section or an author heading.
- **Limit.** A layout may place up to 40 single tables.

## 3. Layout file contract (`.srg` layout version 2)

Version 1 files are unchanged. A file whose first non-empty line is `!layout 2` may declare visualizations and place them:

```
!layout 2
!metric /performance/yieldMWh
!visual trend-line {"type":"trend-line","participants":["act-supplier","act-dso"]}
!visual npv-bars {"type":"npv-bars","title":"Value at a glance"}
# Board review
${modelName} · ${period}
{{> visual npv-bars}}
## Net present value
{{> npv}}
## Cumulative net present value
{{> trend}}
{{> visual trend-line}}
```

| Line | Meaning |
|---|---|
| `!layout 2` | First non-empty line. Any other `!layout` value is rejected. |
| `!visual ID {json}` | Declares one visualization. `ID` is `[a-z][a-z0-9-]{0,23}`. The JSON object may contain only `type` (required), `title`, `caption`, `measures` (1–12 option keys), `participants` (1–32 actor IDs) and `confirmed` (`true`, only for an inferred pie chart). Duplicate keys, unknown keys and extra tokens are rejected. Lines may be up to 1,600 characters. |
| `!diagram {json}` | An edited e3value diagram: `nodes`, `exchanges`, `elements` and `links`. At most one, up to 40,000 characters, and only with a `diagram` visual. Unknown keys, unknown references and names with markup are rejected. |
| `{{> visual ID}}` | Places that visualization here. Each declared visualization must be placed exactly once. |
| `{{> table SECTION KEY}}` | Places one table of a section. `KEY` is 12 hexadecimal digits from `/api/visuals`. Each table can be placed once, and a section is placed whole or table by table, never both. |

Omitted settings mean the server default: the suggested measures and every participant selected for the report. The builder leaves defaults out, so a saved layout keeps working when the participant selection changes. At most 6 visualizations are allowed per layout, which keeps the HTML under its size limit.

**Compatibility.**

- Old `.srg` files (version 1) parse exactly as before. They get the suggested charts automatically, in a **Visualizations** section before Sources, which keeps the archive's one-click behaviour. The diagram is no longer added automatically (see above).
- A version 2 layout shows only the visualizations it places. `!layout 2` with no `!visual` lines gives a report without charts.
- An older build of the app reading a version 2 file fails with a template error on the `!visual` and placement lines. It does not drop charts silently.
- Layouts saved by the earlier builder still open with **Change the design on screen**. They are saved again as version 2.

## 4. API

`POST /api/visuals` (multipart) returns the catalog for a draft:

| Field | Required | Notes |
|---|---|---|
| `model` | yes | Same file as for `/api/reports` |
| `template` | yes | The draft layout. Only its sections and `!metric` lines matter here. |
| `actors` | no | JSON array of selected actor IDs, as for `/api/reports` |
| `mapping` | no | Mapping JSON for mapped files |

```json
{ "layoutVersion": 2, "maxVisuals": 6, "visuals": [
  { "type": "period-bars", "kind": "grouped", "source": "period",
    "title": "Financial results by participant", "caption": "…", "description": "…",
    "recommended": true,
    "measures": [{"key": "TOTAL REVENUE", "label": "TOTAL REVENUE"}, …],
    "defaultMeasures": ["TOTAL REVENUE", "TOTAL EXPENSES", "NET VALUE"],
    "minMeasures": 1, "maxMeasures": 4,
    "participants": [{"id": "…", "name": "…", "role": "…"}], "minParticipants": 2,
    "note": "", "inferred": false } ],
  "maxTables": 40, "tables": [
  { "section": "period", "key": "…", "title": "…" } ] }
```

`tables` lists every table of the sections in the draft, including those the draft leaves out. The catalog names only the selected participants. `/api/inspect` is unchanged, because the catalog depends on the draft layout and the participant selection, which inspect does not receive.

`POST /api/reports` validates every `!visual` line again against the projected, filtered view. The following are rejected with 422: an unknown type, a type the active data does not support, a measure that is not an option, measures for a type without that setting, participants for the diagram, a chart participant who is not shown in the report, a single table that is not available, and too few participants. Error messages never echo submitted IDs or measure keys.

Two more calls serve e3value mode:

| Call | Input | Answer |
|---|---|---|
| `POST /api/e3value` | multipart `model`, and optional `actors`, `mapping`, `entry` and `version` | The file's diagram and how to draw it |
| `POST /api/e3value/scene` | an edited diagram as JSON | The checked diagram and how to draw it. 422 if it is not valid. |

`GET /api/limits` gives the page the limits that the server enforces.

The answer to both e3value calls holds `diagram`, `items` (shapes and text with coordinates), `bounds` and `parts` (where each part stands). Nothing is stored.

## 5. Privacy, traceability and determinism

- **Only active data.** Charts read only the tables of sections placed in the layout, after the actor filter and the `!metric` filter. A chart cannot use an excluded participant, an unselected measure or a section that is not in the report.
- **Participant subsets.** A chart's participant list must be a subset of the report's selection. The server projects the model again for that subset and builds the chart from that projection. Nothing outside the report selection can enter.
- **Images are scanned.** Each image's alt text names every participant, series, category and label drawn in it, together with the bar values. Because the alt text is part of the HTML, the existing excluded-actor scan (`ModelAdapter.checkDisclosure`) also covers the words inside the images. Screen readers get the same description.
- **Traceable figures.** Each chart ends with "Plotted figures: S…". Each reference is the Sources-appendix entry of a table value the chart draws. Charts never add totals, averages or other derived numbers. A pie chart adds its parts only to check them against the total in the file. Missing values make a chart unavailable. They are never drawn as zero.
- **Deterministic and offline.** Images are Java2D PNG data URIs drawn with the bundled DejaVu fonts. The strict CSP (`img-src data:`) and the PDF renderer's resource rules are unchanged. The same model, layout, selection and locale give byte-identical HTML, and the PDF embeds the same images.

## 6. Code map

| File | Role |
|---|---|
| `Visuals.java` | Entry point: catalog, suggestions, checks of the settings, alt text |
| `ChartPlanner.java`, `PiePlanner.java`, `ChartData.java` | Which charts fit and which figures they plot |
| `LineChart.java`, `BarChart.java`, `PieChart.java`, `CashCharts.java` | Java2D drawing |
| `ChartFormatting.java`, `ChartTheme.java` | Number text and axes; colours, fonts and PNG |
| `E3Reader.java`, `E3Diagram.java` | Reads the e3value model; the diagram and its checks |
| `E3Scene.java` with `E3Plan`, `E3Arranger`, `E3Router`, `E3Drawing`, `E3Text`, `E3Picture` | Places, connections, shapes, text and the picture |
| `ReportTemplate.java` | `!layout 2`, `!visual`, `{{> visual ID}}` and `{{> table …}}` parsing and validation |
| `ModelAdapter.java` | `Table.key`, the stable name of a single table |
| `Renderer.java` | Active tables, catalog, per-chart validation, participant subsets, source references |
| `ReportApi.java` | `POST /api/visuals`; passes `ModelAdapter::project` for participant subsets |
| `blocks/visual.ftlh`, `blocks/end.ftlh` | One placed chart; the automatic section for version 1 layouts |
| `frontend/src/layout.ts` | Builds, reads and reorders version 2 layouts (unit-tested) |
| `frontend/src/features/report-editor/` | Block palette, stack and pointer dragging |
| `frontend/src/e3doc.ts`, `features/diagram/` | Edits of a diagram (unit-tested); e3value mode |
| `frontend/src/app/`, `services/visual-catalog.service.ts` | Charts catalog on Report setup; report canvas on Your report |
