# Automatic Visualizations and e3value Diagrams

Every generated report automatically includes a **Visualizations** section right before the **Sources** appendix—no template changes or extra `.srg` blocks are required, and all existing `.srg` templates continue to work unchanged.

## 1. Simple e3value diagram (included in all reports)

- **e3value models (`HvacAdapter`, `VppAdapter`)**: Extracts actors, market segments, performed value activities, and value-exchange transfers into an immutable `ValueGraph`.
  - **Actors** are drawn as single-border rectangles; **Market segments** use stacked layered rectangles; **Value activities** appear as rounded rectangles nested inside their owning actor; **Value exchanges** are drawn as directional curves with value-port circles and color-coded labels (amber for monetary flows, teal for non-monetary value objects).
  - **Disclosure safety**: When only a subset of actors is selected, excluded actors and their activities are omitted completely, and any exchange touching an excluded actor is routed to a dashed **Other party** box.
- **Generic / mapped models (`MappedAdapter`, `SeriesAdapter`)**: Renders a clean e3value-style **Participant overview** diagram showing the model boundary and all selected participants with their roles.

## 2. Smart, data-driven chart selection

`Visuals.java` inspects **only** the blocks and measures actually included in the current template (so unrequested blocks or filtered-out metrics never leak) and selects up to two complementary charts when the data supports them:

1. **Multi-period line chart**: Chosen when an active block (`trend`, `cash`, or multi-period `metrics`) spans 2+ time periods with comparable units.
2. **Comparison bar chart**:
   - **Grouped bar chart** when 2+ participants share common single-period result measures (e.g., HVAC `TOTAL REVENUE`, `TOTAL EXPENSES`, `NET VALUE`).
   - **Horizontal diverging bar chart** for cross-participant `npv` comparisons, single-period mapped/series participant comparisons, or a single participant's multi-measure breakdown (same unit).
3. **Relevance gate**: If a report contains only a single scalar value or non-comparable mixed units, no chart is forced—only the simple e3value diagram is shown.

## Cash flow charts

Ecosphere cash flow results bring five charts of their own: running balance, results per period, NPV by interest rate, variant timeline and evaluation comparison. Each one appears only when its section is in the report. See [CASH-FLOW.md](CASH-FLOW.md).

## 3. Security, determinism, and PDF compatibility

All diagrams and charts are rendered deterministically in Java2D using the bundled `DejaVuSans` fonts and embedded as `data:image/png;base64,...` images. This keeps the strict `Content-Security-Policy` (`default-src 'none'; img-src data:;`) and `PdfWorker` external resource whitelist intact while producing identical visuals in both the browser preview and the downloaded A4 PDF.
