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
| What-if section: change one input and see the effect | Reported working on 19 December, code still to be added here |

## New in this version

These changes follow the request from TVE on 23 December 2026.

1. **Running cash balance**, nominal and discounted, with the payback dates marked and the gap between the two lines.
2. **Revenue, expenses and net cash** for each contract period.
3. **Net present value at each interest rate**, with the break-even rate (IRR) marked.
4. **Timeline** of which variant runs when.
5. **Net present value compared** across the evaluations in one ZIP.

These charts are blocks like all others: they can be moved, renamed, removed and saved in a report design.

Every figure can be traced to its place in the source file. A result that does not exist shows the reason, never a zero. Participants who are left out do not appear anywhere in the report. [How the cash flow reports work](smart-report-field-mapping/docs/CASH-FLOW.md) has the details.

## Try it

You need Java 21.

```sh
cd smart-report-field-mapping
java -jar smart-report.jar
```

Open http://127.0.0.1:8080 and choose `try-it/cash-flow-results.zip`. Open **Pickup service**, then choose **Make my report now**. Drag the blocks beside the report to rearrange it, then choose **Update preview**.

See the [app README](smart-report-field-mapping/README.md) for building and testing, and the [run guide](smart-report-field-mapping/RUN-GUIDE.md) for step-by-step help.

## Tests on this version

| Check | Result on 24 December 2026 |
|---|---|
| Java tests | 140 passed |
| Frontend tests | 24 passed |
| Browser checks | All three passed: the general flow with blocks, single tables, and cash flow |
