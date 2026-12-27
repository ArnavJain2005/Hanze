# Verification record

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

| Sample filename stem | Content | A4 pages | Number/source pairs found in both outputs |
|---|---|---:|---:|
| business | All five VPP participants, full report | 10 | 351 |
| brief | Same VPP JSON, investment brief | 2 | 30 |
| selected | VPP full template, energy supplier only | 4 | 75 |
| hvac | Four HVAC participants, one contract period | 6 | 29 |

The samples directory contains both HTML and PDF for each row. The mapped-partner-report and solar-report-design pairs show the field-mapped ledger and the native solar model. Open the HTML in a recent browser and click a figure for its source card. Use the source index in the PDF. One source label can serve several yearly values; the column supplies the year. Re-running identical inputs produced identical HTML and extracted PDF text in the repeat-generation test. A new report ID is expected. PDF timestamps and internal identifiers may change.

## Scope of the checks

These results cover the three native formats, field mapping and eight example inputs. PDF output is untagged. Screen-reader certification, general PDF/UA compliance, a Windows-native installation test, arbitrary export variants, production security validation and TVE acceptance testing are open. The spreadsheet and slide deck are comparison material. Solver-derived results for the matching real VPP scenario are still needed to verify financial and layout fidelity. The next comparison is specified in SOURCE-REVIEW.md.

Reproduce the checks using the build and browser test commands in the project README.
