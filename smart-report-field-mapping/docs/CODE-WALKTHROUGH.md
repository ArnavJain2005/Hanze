# How the app works

The app runs on your own computer. Java 21 starts one JAR containing the browser interface, the report generator and the PDF converter. Start it with **java -jar smart-report.jar**. Node and Maven are development tools. You need them when rebuilding the source. The run guide covers Windows and WSL.

## Follow one number

Open **try-it/partner-ledger.json** in a text editor. In the second ledger row, Cedar cooperative has a field called **balanceAfterFees** that holds the text **"3150.75"**. Here is how it becomes the figure **3,150.75 EUR** in a report.

1. **Angular** runs the screens in your browser. The upload screen passes the file to the Java app on your computer. The Java code uses **Jackson** to read the JSON structure. It sees rows, names and values. A decimal alone cannot establish a business meaning.
2. For an unfamiliar layout, **RecordDiscovery.java** lists groups of records and their available fields. **mapping.ts** suggests fields for roles such as participant and period. In **features/mapping/mapper.ts** you confirm the roles, choose the measured numbers, name them and set their units. Here you confirm that the balance is in EUR and fiscalYear is the reporting period. The matching .mapping.json remembers those choices.
3. **MappedAdapter.java** checks the chosen fields against every row. It creates a report value tied to Cedar cooperative, the balance measure, the year 2028 and the original location **/ledger/1/performance/balanceAfterFees**. The middle number 1 means the second row. Special readers handle the already recognised financial, HVAC and participant-series exports, which carry their own rules for results and ownership.
4. **app/workspace-state.ts** holds your design choices. For example, choose both participants, include the balance and leave out energy delivered. You can reuse the saved .srg layout on a later report. Participant selection is a separate choice for the current run.
5. **ReportApi.java** is the entry point for a generation request. It reads the model and template, validates them, and projects the records allowed for the selected participants. **ReportTemplate.java** reads the .srg instructions for headings, paragraphs, measures and sections. **Renderer.java** and **FreeMarker** fit the selected records into those sections and format the number. For this example the report prints **3,150.75** and the row identifies EUR. Selecting the number opens its source card. The location points to the actual value even if another row contains exactly the same amount.
6. **PdfService.java** and **PdfWorker.java** use **OpenHTMLtoPDF** to print that generated document to PDF. Clickable source cards work on screen. On paper, references beside the numbers match entries in the source appendix. The PDF download and open preview belong to the same generation.

## Where to look in the source

| If you want to change… | Start here |
|---|---|
| The upload, template and preview screens | frontend/src/app/ (workspace.component.html and .ts) and styles.css |
| What an edit does to the design, Undo, or what counts as saved | frontend/src/app/workspace-state.ts and services/workspace-history.service.ts |
| Blocks and List | frontend/src/features/report-editor/ |
| Charts | ChartPlanner.java and PiePlanner.java for what is shown, LineChart.java, BarChart.java, PieChart.java and CashCharts.java for how it looks |
| Cash flow results | ReportingAdapter.java and the classes listed in CASH-FLOW.md |
| The e3value diagram | E3Reader.java, E3Scene.java and frontend/src/features/diagram/ |
| Limits | ReportLimits.java and application.properties |
| The field suggestions or matching screen | frontend/src/mapping.ts and features/mapping/ |
| How rows, parent fields and arrays are found | backend/src/main/java/org/ecosphere/srg/RecordDiscovery.java |
| What a confirmed mapping means | MappedAdapter.java, beside RecordDiscovery.java |
| What counts as a valid VPP, HVAC or series result | VppAdapter.java, HvacAdapter.java and SeriesAdapter.java in that same folder |
| How templates and figures are printed | ReportTemplate.java, Renderer.java and backend/src/main/resources/blocks/ |
| How to check a change | backend/src/test/, frontend/test/ and tests/browser.mjs. The README contains the commands. |

[ARCHITECTURE.md](ARCHITECTURE.md) shows all modules, the life of a report and the limits.

## Why there are two reusable files

A field mapping answers “What does this export mean?” A template answers “What should this reader see?” Two audiences can use the same mapped ledger and choose different report layouts. When the exporter renames a field, review the mapping. Templates that select specific measures by their original field keys also need their measure list reviewed after a rename. An all-measures template can generally be reused as it is.

**Next milestone.** Compare one real solver export with the business owner's expected report, figure by figure. Agree on the period, unit and calculation for any proposed new statistic, such as payback, before adding it to the financial sections.
