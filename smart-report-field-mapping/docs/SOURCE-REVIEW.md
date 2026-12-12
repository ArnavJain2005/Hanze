# How the supplied materials affected the build

The latest implementation prompt governs this independent prototype. The attachments add evidence beyond the older design ZIP, particularly the HVAC example and the actual VPP presentation.

| Supplied material | Use in this implementation |
|---|---|
| Lead-engineer prompt (“Pasted markdown”) | Defined the two-input flow, single preview/PDF pipeline, standalone stack, disclosure rules and verification cases. |
| Smart Report Generator ZIP, original requirements v0.7, email and draft documents | Used the original requirements for traceable figures, actor selection, editable templates and local demonstration. Read the proposed v1 requirements and tool decision as design options. Staff publishing, identity infrastructure and acceptance-server deployment are outside this delivery. |
| ZIP's Python CLI, Jinja blocks, fake browser flow, original sample outputs and fixture | Ported the five-actor example and content categories. Rebuilt validation and actual upload-to-download behavior. Fixed failures around missing actor results, zero-valued charts, ignored template edits and visibility data reaching the template. Kept the fixture byte-for-byte. |
| HVAC_steady_state_v3_q.mock-results.json | Included unchanged; tested as the second supported input. The adapter reads its nested graph by stable ID and renders its supplied one-period results. |
| README (2).md and add_mock_results.txt | Established type 0 as input, type 1 as derived, the names and units of the added fields, and the boundary of the mock-generation rules. The provided producer was inspected as provenance. The application does not run or ship it. |
| HVAC steady state v3 q.xls | Reviewed the formula sheet and the actor/activity/segment profitability sheets. They distinguish occurrences, valuation, economic value and totals. Cached cells in the workbook can be zero. The uploaded JSON is the authority for report figures. |
| Virtual Power Plant e3value business case.pptx | Reviewed its 14 slides. The deck covers HVAC onboarding and steady service, a year-zero example, a financial table and a payback chart. It establishes the business question and comparison target. The one-period HVAC JSON and the fictional five-year case do not provide the entire solver-backed series behind those slides. |
| Java-only source ZIP | Reviewed Importer, FormulaType, the graph classes, example and Model-schema.json. The example and historical schema include numeric IDs and a different model generation. The narrow HVAC adapter follows the actual supplied graph file. |
| Java-only model ZIP | Reviewed the Ecore relationships for model elements, nested formulas, actors and value activities. Ownership and direct reporting references are resolved in the HVAC adapter. |
| Java-only doc ZIP | Reviewed the general JSON Schema reference and the separate schema document. Neither establishes a verified production solver-results contract for the VPP financial report. |
| Supplied pom.xml | Reviewed the upstream Java 24 settings and library dependencies. A separate Java 21 Spring Boot build keeps the internship demo independent of package credentials and the upstream build. |
| D4.2-final.pdf | Used the platform's Angular frontend, BFF, resource-server and downloadable-response descriptions to set the integration boundary. The standalone app only serves its own local UI and report endpoints. |

## What carries over and what changed

| Capability in the old demo | Delivered behavior |
|---|---|
| Mock data, financial tables, actor logos, charts and sources | Retained the data. Rebuilt reports and trace checks in Java. Known SVG logos are packaged as PNGs; the trend chart uses generated PNGs beside accessible year tables. |
| Python CLI and Jinja includes | Server-executed .srg templates, a restricted FreeMarker compiler and bundled print-safe blocks. |
| Separate browser preview and download toast | Angular submits the actual files and displays the stored report HTML. Download retrieves the PDF produced from that same HTML. |
| Staff editor, roles and publishing mockups | Simple template upload, sample selection and editable downloads. |
| Proposed platform dependencies | One local Spring Boot app, a short-lived memory store and a bounded Java PDF worker. |
| VPP reproduction goal | Direct comparisons can now use the supplied deck. Full reproduction still requires the matching computed model, mapping of periods/scenarios, and agreement about which deck content belongs in the report. |

## Smallest next validation with TVE

Ask for one real solver-produced export for the exact scenario behind one financial table in the supplied presentation. Ask the report owner to identify the table, actor, calendar/contract periods, currency, sign conventions, rounding and one expected total. Map its IDs, result names and time axis in a separate adapter, run the same upload endpoints and trace checks, then compare that table's values, row order, labels and one plotted series with the reference. Keep a matched export and expected output as a regression pair. If the required finished report is separate from the slides, obtain its approved version as well.

Until that comparison is possible, production-export coverage, solver correctness, full year-by-year VPP equivalence, payback reproduction and fidelity to the approved client's report remain unverified. The original evidence covers the two supplied fixtures. The revised build also includes three synthetic participant-series examples and three unfamiliar export shapes for field mapping.

