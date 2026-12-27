# Smart Report Generator: Arnav's working version

Hanze VIP2 internship project with The Value Engineers (TVE). The app takes a file of results that are already calculated and turns it into a readable report, as a web page and a matching PDF. It never calculates business results itself.

This version builds on the team's [Smart-Report-Studio](https://github.com/inver-byte/Smart-Report-Studio). The team's code and commit history are kept, so changes can be merged in either direction.

![Running cash balance chart with both payback dates marked](smart-report-field-mapping/docs/images/running-cash-balance.png)

*Example from the invented sample data in this repository.*

## Progress

| Work | State |
|---|---|
| Charts and e3value diagrams made from the report's own tables | In this repository |
| Choosing and configuring charts, and arranging them on a report canvas | In this repository |
| Building a report from snap-together blocks | In this repository |
| Moving, splitting and joining single tables | In this repository |
| Reading Ecosphere's new result files, and picking one from a ZIP | In this repository |
| Five cash flow charts with matching tables | In this repository |
| Choosing the participant and interest rate for the cash flow view | In this repository |
| Finished UI/UX: design tokens, interactive stepper, drag-and-drop & bundled examples, ZIP filtering, mapper guidance, safe "Make my report now", split desktop / tabbed phone report workspace, cross-view Undo/Redo and keyboard shortcuts | In this repository |
| Pie charts, offered only when the parts add up to a total in the file | In this repository |
| What-if section: change one input and see the effect | Reported working on 19 December, code still to be added here |

## Updates

Newest first. Each major update to this repository gets a line here.

| Date | Update |
|---|---|
| 27 December 2026 | Added pie charts for parts of a whole, such as a cost breakdown. The app lists one only when the file has a total, the parts add up to it and none is negative. |
| 25 December 2026 | Finished the UI/UX across all three steps: sectioned CSS design system with inline SVG icons, interactive step bar, plain-English error cards with technical details, file drag-and-drop and three bundled examples, grouped/filterable ZIP picker, side-by-side field mapper with missing-field focus links, safe "Make my report now" with confirmation and Undo/Redo, split desktop & tabbed phone report workspace with in-place settings, cross-view Undo/Redo (`Ctrl+Z`/`Ctrl+Y`), and title-based PDF filenames. |
| 24 December 2026 | Added TVE's own example files as `try-it/ecosphere-examples.zip`. The app made a web report and a PDF from all 16 results in it. |
| 24 December 2026 | Merged the report canvas, snap-together blocks and movable tables with the cash flow version. |
| 23 December 2026 | Added the reader for Ecosphere's result files, five cash flow charts, and the choice of participant and interest rate. |

## Cash flow charts

These changes follow the request from TVE on 23 December 2026.

1. **Running cash balance**, nominal and discounted, with the payback dates marked and the gap between the two lines.
2. **Revenue, expenses and net cash** for each contract period.
3. **Net present value at each interest rate**, with the break-even rate (IRR) marked.
4. **Timeline** of which variant runs when.
5. **Net present value compared** across the evaluations in one ZIP.

These charts are blocks like all others: they can be moved, renamed, removed and saved in a report design.

Every figure can be traced to its place in the source file. A result that does not exist shows the reason, never a zero. Participants who are left out do not appear anywhere in the report. [How the cash flow reports work](smart-report-field-mapping/docs/CASH-FLOW.md) has the details.

## Pie charts

![Pie chart of one participant's expenses, with the amounts and the total from the file](smart-report-field-mapping/docs/images/expenses-pie.png)

A pie chart shows how one total is made up. If the data cannot support one, it is not in the list of charts. It is never added automatically.

- **Energy business case:** the expenses or revenue of FlexPool VPP in each year, by item.
- **HVAC model:** where the retailers' revenue goes. The participants with a loss have no pie chart.
- **Cash flow results:** revenue or costs per contract period, or where the revenue goes in a single period.
- **Other files:** only when one figure is the sum of the others, or when percentages make 100.

To add one, open **Pick the sections** or **Add block** and choose **draw pie chart**. Use its settings button to pick another total. [The exact rules](smart-report-field-mapping/docs/VISUALIZATIONS.md#when-a-pie-chart-is-offered) are in the docs.

## Try it

You need Java 21.

```sh
cd smart-report-field-mapping
java -jar smart-report.jar
```

Open http://127.0.0.1:8080 and either:
- click **Cash flow results** under **Try an example** (or drop/choose `try-it/cash-flow-results.zip`), open **Pickup service**, and choose **Make my report now**; or
- click **Energy business case** or **HVAC model** under **Try an example** to try the native models without hunting for files on disk.

On **Your report**, drag blocks beside the preview to rearrange them, open **Add block** to add sections, charts, or notes, adjust participants, interest rate, or number style in **Report settings**, use **Undo** / **Redo** (`Ctrl+Z` / `Ctrl+Y`), and click **Update preview** followed by **Save the PDF** (saved using the report title). On phones and small tablets, switch between **Preview** (shown first) and **Edit**.

For TVE's own examples, drop or choose `try-it/ecosphere-examples.zip`. It holds 12 single models, three evaluations over several periods and a ten-year case (all mock data), grouped by kind with a **Filter results** box. **Growth evaluation** shows all five charts.

See the [app README](smart-report-field-mapping/README.md) for building and testing, and the [run guide](smart-report-field-mapping/RUN-GUIDE.md) for step-by-step help.

## Tests on this version

| Check | Result on 27 December 2026 |
|---|---|
| Java tests | 147 passed |
| Frontend tests | 32 passed |
| Browser checks | All five passed: general flow with blocks, single tables, cash flow, the UI/UX finish suite, and pie charts |
