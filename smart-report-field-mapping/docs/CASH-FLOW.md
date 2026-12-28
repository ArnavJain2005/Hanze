# Cash flow reports

The app reads Ecosphere result files that have a `reporting` object, version 1.x. Upload one JSON file, or the whole ZIP. Only the ZIP allows evaluations to be compared.

## Kinds of result

| Kind | What it holds | Sections offered |
|---|---|---|
| One contract period | One variant and what each participant earns and spends | Statement, comparison with the other variants of the same model |
| Several contract periods | A sequence of variants with dated payments | All sections below |
| Dated payments only | Payments without contract periods | Payments, balance, results, rates, returns |

## Sections

| Block | Table | Chart |
|---|---|---|
| `statement` | Revenue, expenses, equipment, net cash | Grouped bars; optional pie chart |
| `timeline` | Variant and dates for each period | Lanes, one for each evaluation |
| `payments` | Every payment, its discount factor and present value | |
| `balances` | Running balance, nominal and discounted | Step lines, payback dates and the gap |
| `indicators` | NPV, IRR, payback, highest funding and more | |
| `rates` | NPV at the rates in the file | Curve with the chosen rate and the IRR |
| `returns` | Each participant's results at their own rate | |
| `comparison` | NPV for each evaluation, at its own and a common rate | Grouped bars |

A saved design uses them like any other block, for example `{{> balances}}`. The charts can be chosen, renamed and moved like all others. [VISUALIZATIONS.md](VISUALIZATIONS.md) lists their type names. A chart is offered only while the tables it draws from are in the report.

## Rules the code follows

- **Nothing is calculated.** Every number is copied from the file with its location. Only rates that are in the file can be chosen.
- **Net cash comes from `netCashFlow`.** `netValue` leaves out money from selling equipment.
- **The balance line uses `balances`,** which has one closing figure for each date. The payment table uses `events`.
- **Changing the rate** changes present values. Payments, nominal balances and the IRR stay the same.
- **Missing is not zero.** A missing result shows its reason. A participant who takes no part in a period is left out of that period.
- **Privacy.** Figures and names of participants who are not selected are left out. With a partial selection the report title is neutral and market names are omitted, because both can reveal others.
- **Common rate.** Evaluations are compared at each one's own rate and at 5%, or at the rate you chose. The 5% can be changed with `--srg.comparison-rate=0.04`. An evaluation without results at that rate shows the reason, never a number.
- **Break-even rate.** The curve marks the supplied IRR only where the supplied points really cross zero. Otherwise the text states the IRR and says that it lies outside the curve.
- **Dates and periods.** Dates must lie between 1900 and 2200, and a period must end after it starts.
- **Models.** If a model returns after another one (A, B, A), the diagram starts with the one that applies last.

## Which results are compared

Two results stand next to each other only if they describe the same business: the same model name, currency, counting conventions, valuation dates and contract dates, with at least one participant in common. Prices, customer numbers, variants and rates may differ, because showing their effect is the point. The report says how many results of the ZIP were left out, and why. A damaged result that you did not open does not block the one you did.

## ZIP files

A ZIP needs an `index.json` that lists its results. Only listed files can be opened. Limits: 300 files, 2 MiB for each file, 20 MiB in total. The ZIP is read in memory and never unpacked to disk.

## API

| Request | Fields |
|---|---|
| `POST /api/catalogue` | `model`: lists the results in a ZIP |
| `POST /api/inspect` | `model`, and `entry` for a ZIP |
| `POST /api/visuals` | as before, plus optional `entry`, `focus` and `rate` |
| `POST /api/reports` | as before, plus optional `entry`, `focus` (participant ID) and `rate` (for example `0.05`) |

## Sample data

`try-it/cash-flow-results.zip` and `try-it/cash-flow-ledger.json` describe an invented bike repair business. Recreate them with `python3 tests/make_cash_flow_sample.py`.

`try-it/ecosphere-examples.zip` holds TVE's Ecosphere reporting data 1.1, unchanged and with its original README files: 12 single models, three evaluations and a ten-year ledger. It is mock data.

## Code

| File | Job |
|---|---|
| `ReportingAdapter.java` | Coordinates the reading of a result file |
| `ReportingInput.java`, `ReportingCells.java` | Checks the input; makes cells with their source |
| `CashFlowSections.java`, `SingleResultSections.java` | Tables and chart data |
| `EvaluationMatcher.java`, `ResultComparison.java` | Which results may be compared, and the comparison |
| `ContractModels.java` | The value model of each contract period |
| `ResultArchive.java` | Reads the ZIP |
| `CashChart.java`, `CashCharts.java` | Chart data types and drawing |
| `ReportingTest.java`, `ReportingRulesTest.java`, `tests/browser-cash-flow.mjs` | Tests |
