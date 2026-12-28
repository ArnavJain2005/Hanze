# Architecture

One Java 21 process serves the page and does the work. The browser never computes a figure or draws chart data. Nothing leaves the computer.

```
Browser (Angular)                         Spring Boot on 127.0.0.1
  workspace component ── /api/inspect ──▶ reader for the file format ─┐
  ReportDesign (state)── /api/visuals ──▶ projection of the selection │ read
  VisualCatalogService                    charts that fit             │ again for
  ReportGeneration ───── /api/reports ──▶ template + projection       │ every
       service                            HTML ──▶ PDF worker JVM     │ request
  sandboxed iframe  ◀── /html, /pdf ───── ReportStore (memory only) ──┘
```

## Life of a report

1. **Read.** The file is checked by the reader for its format. A file in one of the app's own formats that is damaged is refused, and never read as something else.
2. **Project.** The adapter builds a view that holds the selected participants only. Charts, tables and sources see nothing else.
3. **Compose.** `ReportTemplate` checks the design, `Renderer` fills the tables, `Visuals` plans and draws the charts. This part has a time budget of 30 seconds.
4. **Check.** `Disclosure` searches the finished page for participants who were left out. A hit refuses the report.
5. **Print.** `PdfService` starts a second Java process with 192 MB of memory and 45 seconds. It can load nothing but the pictures inside the page.
6. **Keep.** HTML and PDF are kept together in memory for 15 minutes under a random ID.

In the browser every report knows the revision of the design it was made from. As soon as the design has a newer revision, the preview is marked as out of date and **Save the PDF** is off. A late answer to an older question is ignored.

## Modules

| Backend (`org.ecosphere.srg`) | Job |
|---|---|
| `ReportApi`, `Errors`, `WorkBudget`, `ReportStore` | Requests, safe error answers, time budget, reports in memory |
| `ReportLimits`, `application.properties` | Limits in one place. The page reads them from `GET /api/limits` |
| `VppAdapter`, `HvacAdapter`, `SeriesAdapter` | Readers for three known formats |
| `RecordDiscovery`, `AutoPlanner`, `MappedAdapter` | Other JSON files: find records, suggest a reading, read them |
| `ReportingAdapter` with `ReportingInput`, `ReportingCells`, `CashFlowSections`, `SingleResultSections`, `ResultComparison`, `EvaluationMatcher`, `ContractModels`; `ResultArchive` | Ecosphere cash flow results and their ZIP |
| `Visuals` with `ChartPlanner`, `PiePlanner`, `ChartData` | Which charts fit, and which figures they show |
| `LineChart`, `BarChart`, `PieChart`, `CashCharts`, `ChartFormatting`, `ChartTheme` | Drawing only |
| `E3Reader`, `E3Diagram` | The value model and its checks |
| `E3Scene` with `E3Plan`, `E3Arranger`, `E3Router`, `E3Drawing`, `E3Text`, `E3Picture` | Places, connections, shapes and the picture |
| `ReportTemplate`, `Renderer`, `Disclosure`, `PdfService`, `PdfWorker` | Design file, page, last privacy check, PDF |
| `findings` | A separate engine for highlights. No screen or endpoint uses it yet, see [INSIGHTS.md](INSIGHTS.md) |

| Frontend (`frontend/src`) | Job |
|---|---|
| `main.ts` | Starts the app |
| `app/workspace.component.ts` | The three steps, questions and messages |
| `app/workspace-state.ts` | The design: every edit, undo, revision, what is saved. No screen and no requests |
| `services/` | Opening files, checking charts, making reports, undo steps |
| `features/` | Report editor (Blocks and List), field mapping, e3value mode |
| `shared/` | Latest-request guard, words, icons, saving files |
| `api.ts`, `layout.ts`, `mapping.ts`, `e3doc.ts`, `errors.ts`, `limits.ts` | Requests, design file, mapping file, diagram edits, messages, limits |

`CashCharts.java`, `ChartPlanner.java`, `AutoPlanner.java`, `Renderer.java`, `VppAdapter.java` and `styles.css` are still long. Each has one job, and splitting them would only spread shared details over more files.

## Percentages

| Source | Stored as | Shown as |
|---|---|---|
| Energy business case, cash flow results | fraction, `0.08` | 8 in a row marked %, or 8% |
| Participant series | as written by the exporter | as stored |
| Field mapping, `asStored` | `8` | 8% |
| Field mapping, `fraction` | `0.08` | 8% |

If every value of a percentage column lies between -1 and 1, both readings are possible. The app then shows the stored numbers without a % sign and says that the mapping can settle it.

## Limits

| Limit | Value | Where |
|---|---|---|
| Model file, design file | 2 MiB, 64 KiB | `application.properties` |
| ZIP | 300 files, 2 MiB each, 20 MiB unpacked | `ResultArchive` |
| Participants in a report, in a diagram | 32, 24 | `ReportLimits`, `E3Diagram` |
| Charts, single tables, table cells | 6, 40, 3,000 | `ReportLimits` |
| Mapped figures, periods, observations | 24, 24, 2,500 | `MappedAdapter` |
| Work before the PDF, PDF | 30 s, 45 s | `application.properties` |
| Reports made at once | 2 | `ReportApi` |
| PDF memory, PDF size | 192 MB, 8 MiB | `PdfService` |
| Reports kept | 48, 32 MiB, 15 minutes | `ReportStore`, `application.properties` |
| Undo steps in the design, in a diagram | 50, 100 | `workspace-history.service.ts`, `e3.ts` |
| Common rate for comparisons | 5% | `srg.comparison-rate` |

Safety limits are constants. Only the values in `application.properties` are settings.

## Privacy: what is promised and what is not

- Participants who are not selected are removed before the design is applied. This covers tables, charts, sources, diagrams and alternative texts.
- The last check then looks for their names, roles and IDs in the page. It fails closed: a name that is also an ordinary word in your own text can refuse a report. Rename the text or include the participant.
- The app cannot know that a sentence you type gives something away in other words.
- The page stores one thing in the browser: the choice between Blocks and List.
- The server listens on 127.0.0.1 and has no accounts. Anyone who can use the computer can use it.

## Known limits

- Spring Boot 3.5.16 is the last free release of its line. A move to version 4 is a separate project.
- PDF files are not tagged for screen readers. The HTML report is the accessible version.
- e3value AND and OR gates and cardinality are not drawn.
- The app does not calculate financial results, so an edited diagram does not change figures.

## Compatibility

- Saved designs of layout version 1 and 2, saved mappings, JSON files and ZIP files work as before.
- A saved diagram is used only for a file with the same participants. If most names differ, the app asks which diagram to use. If the diagram holds participants of another file, the app shows the diagram of the open file and says so.
- `!visual` settings can hold `"confirmed": true`. It says that the author confirmed a pie chart whose parts the app inferred. Older versions of the app refuse a design with this setting.
- A mapped file that repeats the same figure with the same value is now read. Repeats with different values are refused, as before.
