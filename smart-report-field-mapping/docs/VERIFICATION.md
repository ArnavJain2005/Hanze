# Verification record

**29 December 2026 (India time), after the review of the whole codebase.** Run on Linux with Java 21.0.13, Maven 3.9.11, Node 22.24 and Chromium, on the `smart-report.jar` in this folder.

| Check | Command | Result |
|---|---|---|
| Frontend build and unit tests | `npm ci`, `npm run build`, `npm test` | 76 passed (42 before the review) |
| Java tests | `mvn clean package` | 265 passed, none skipped (157 before the review) |
| Browser tests on the packaged JAR | the seven suites of `npm run e2e` | All passed. `browser-state.mjs` is new |
| Figures against their files | a one-time script over 37 reports from every file in `try-it/`, all 21 results in the two ZIP files and the bundled templates | All 2,448 figures equal the value at the place that their source card names, and all of them are in the PDF text |
| Page layout | PDF pages of the energy, HVAC and cash flow reports, checked by eye | No clipped charts, overlapping labels or cut tables |
| Accessibility rules | a one-time axe-core run (WCAG 2 A and AA rules) on 11 screens, at 1366 and 390 px | One label problem, fixed |
| Known vulnerabilities in npm packages | `npm audit` | None (6 before the review) |
| Reproducible build | two clean builds | Same JAR, byte for byte |

Two tests changed because the app now asks before it replaces unsaved changes, and a few chart and comparison tests changed because their rule changed on purpose. Each has a comment with the reason.

**After the review, also on 29 December 2026.** Two faults with fast typing were fixed: a report title typed right after switching between Blocks and List, and a name typed right after adding a part in e3value mode. The same 265 Java tests, 76 frontend tests and seven browser suites passed on the new `smart-report.jar`.

**Windows 11, tested by a team member with Chrome and Edge.** Making reports, PDF, charts, undo and e3value mode worked. After the title fix, 200 switches between Blocks and List kept the title. The UI/UX suite reports console errors on that computer. The member replayed the page with and without the script that Kaspersky adds: only the changed page gave the errors.

Not checked: a screen reader, macOS, real solver exports, and acceptance by TVE.

## Earlier records

**27 December 2026, version with e3value mode:** 157 Java tests, 42 frontend tests and all six browser checks passed on Linux with Java 21.

**27 December 2026, version with pie charts:** 147 Java tests, 32 frontend tests and all five browser checks passed on Linux with Java 21.

**24 December 2026, merged version with blocks, movable tables and cash flow charts:** 140 Java tests, 24 frontend tests and all three browser checks passed on Linux with Java 21. The record below describes the earlier version.

The packaged app was run as a local Java 21 process on Linux. The Angular build and Java build used the supplied project files, the npm lockfile and a clean Maven package. Tests reached the normal multipart endpoints and the browser's actual Download PDF control.

| Check | Observed result |
|---|---|
| Clean Angular build and frontend request tests | Passed. Three tests cover the real file payload, explicit actor selection, and consistent preview/download URLs. |
| Spring integration and validation tests | 58 passed, zero failures or skips. Six field-mapping tests, six Spring MVC integration tests, forty existing validation cases and six participant-series cases covered data, templates, projection, storage, timeout handling, period alignment, actor isolation and UTF-8 with a byte-order mark. |
| Browser flow | The packaged JAR served all eight data examples in Chromium. The test checked manual field matching, saved mappings, both percentage conventions, participant selection, purpose and measure choices, editing an uploaded template, reopening a visual layout, invalid layouts, a narrow viewport, figure source cards and the PDF download. It also advanced the browser clock by 20 minutes and used the open preview and matching PDF offline. |
| VPP numeric trace | Checked all 351 numeric cells in the full report against input JSON by element ID, property and year, including percentage formatting and repeated values. All 351 formatted value/source-label pairs appeared in extracted PDF text with the expected multiplicity. |
| Selection and concurrent requests | Verified single, multiple, all, invalid and empty selections. The single-actor test checked HTML, extracted PDF text, title metadata and embedded logo colours. Separate concurrent requests retained distinct reports. |
| Real edits | A changed NPV, changed number format, different section list and a changed template heading reached the generated outputs. A missing derived result, private or unknown selection, mismatched reference, inconsistent line value, invalid template and exceeded limits failed cleanly. |
| Printed layout | Verified A4 page dimensions, embedded DejaVu fonts, page footers and continuing tables. Inspected rendered pages of the full VPP report, including the trend lines, exchange rows, numbers and reference labels. |

## Delivered samples

Made again on 29 December 2026 with the current app.

| Sample filename stem | Content | A4 pages | Number/source pairs found in both outputs |
|---|---|---:|---:|
| business | All five VPP participants, full report | 11 | 351 |
| brief | Same VPP JSON, investment brief | 3 | 30 |
| selected | VPP full template, energy supplier only | 4 | 75 |
| hvac | Four HVAC participants, one contract period | 6 | 29 |

The samples directory contains both HTML and PDF for each row. The mapped-partner-report and solar-report-design pairs show the field-mapped ledger and the native solar model. Open the HTML in a recent browser and click a figure for its source card. Use the source index in the PDF. One source label can serve several yearly values; the column supplies the year. Re-running identical inputs produced identical HTML and extracted PDF text in the repeat-generation test. A new report ID is expected. PDF timestamps and internal identifiers may change.

## Scope of the checks

These results cover the three native formats, field mapping and eight example inputs. PDF output is untagged. Screen-reader certification, general PDF/UA compliance, arbitrary export variants, production security validation and TVE acceptance testing are open. The spreadsheet and slide deck are comparison material. Solver-derived results for the matching real VPP scenario are still needed to verify financial and layout fidelity. The next comparison is specified in SOURCE-REVIEW.md.

Reproduce the checks using the build and browser test commands in the project README.
