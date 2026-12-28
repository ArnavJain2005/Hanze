# Model input and disclosure contract

## Supported adapter profiles

The additional [participant-series profile](SERIES.md) supports custom monthly, annual and single-period result tables.

The report server reads UTF-8 JSON with strict duplicate-key detection and rejects trailing content. Upload one model object or an array of record objects. Known model signatures select a validated reader. An unfamiliar file is first read by its shape and values: the app finds the records, the participant, the period, the measures and their units by itself (see [AUTO-MODEL-PLAN.md](AUTO-MODEL-PLAN.md)). [Field mapping](FIELD-MAPPING.md) is the fallback when no numeric table can be found, and the way to correct a reading. The files under `backend/src/main/resources/static/examples/` are complete working examples. Inputs are read-only. The server formats supplied values and computes coordinates for pictures. It does not run the model's formulas or add up lines, discount cash flows, infer currencies or supply missing results.

| Input signature | Report profile |
|---|---|
| `"schema": "srg-mock-e3value/0.1"` | Fictional VPP design fixture with a calendar-year axis and annual results |
| `"schema": "srg-series/1"` | Named participant measures and period labels |
| Other object or record array and a confirmed mapping | Participant or whole-dataset measures with source JSON locations |
| No `schema` field, root `@type` equal to `nl.thevalueengineers.ecosphere.e3value.metamodel.modelelement.Model`, plus the HVAC requirements below | Narrow HVAC steady-state graph profile with injected results |

For recognised models, the server validates the full supported reporting profile during inspection and repeats validation for generation. A model with a missing actor result fails even if a smaller template could hide that omission. Extra model fields are ignored. They never become a template variable. Source indices and actor order follow the uploaded file. The UI sends explicit stable actor IDs. When the API receives no selection it includes all actors in model order. Empty, duplicate or unknown selected IDs fail.

## VPP 0.1

| Part | Required fields and rules |
|---|---|
| model | Unique `id`, `name`, three-letter uppercase `currency`, `timeframe.unit="year"`, 1–10 strictly increasing integer calendar years between 1000 and 9999, and `discountRate` referencing an equal scalar percentage parameter. |
| actors | 1–32 unique records with `id`, `name`, `role` and `type` of ElementaryActor or MarketSegment. Optional `logo`. |
| valueObjects | Unique IDs and a display name for each referenced object. A transfer's own unit is authoritative for its series. |
| valueActivities | Unique ID, known `performedBy` actor and `properties`. Each property has a stable property key, label, unit and ordered values. |
| valueTransactions | Unique transaction IDs with `transfers`. Each transfer has a unique ID, known `from` and `to` actors, known `valueObject`, unit, property and ordered values. |
| parameters | ID, name, unit, `input: true`, `owner`, `visibleTo`, `perYear`. Scalar parameters carry a `value` cell. Annual parameters carry `values`. Owners may be the model, an actor, activity or transfer. |
| results | Exactly one record keyed by each actor ID. Includes `lines`, `totals`, and scalar `npv`. A line names a known activity or transfer and carries label, kind, elementId, elementType, property and ordered values. Its currency, value and formula must agree with its source. |
| totals | Required series are revenue, expenses, investment, netCashFlow, discountedCashFlow and cumulativeNpv. The corresponding source properties are cashFlow.revenue, cashFlow.expenses, cashFlow.investment, cashFlow.net, cashFlow.discounted and cashFlow.cumulativeNpv. |

Example annual result cell from the fixture:

```json
{"year":2027,"value":-7500,"input":false,"ref":{"elementId":"act-supplier","elementType":"ElementaryActor","property":"cashFlow.net","year":2027}}
```

Reference element, type, property, year and input flag must agree with the containing record. Annual arrays contain exactly one cell per year in order. Scalars omit both year fields. A missing reference fails validation. Optional `formula` text belongs to the parent series or to an NPV cell. It is for reading only. Result line lists can be empty if the required actor totals are present. An empty calendar axis is rejected. Zero is valid, including a chart whose entire series is zero.

Monetary values are in the supplied currency. Percentages are fractions in the VPP data, for example 0.08 displays as 8 in a row marked %. Quantities on transfers use their own units. Amounts must be JSON numbers, finite, below 10¹⁵ in magnitude, with at most 28 significant digits and absolute scale at most 20. Formatting uses up to two decimal places, half up, without added trailing zeros. Years, IDs, reference labels and author text are context; numeric data cells are linked to sources.

## HVAC steady-state graph

The supplied augmented export uses UUID strings and full element definitions nested in the graph. Other references may be bare IDs. The adapter indexes each typed object once, rejects duplicate IDs, and resolves every reference it uses for reporting. It validates reporting relationships; it does not certify unrelated parts of the graph against the entire historical schema.

- The contract period comes from `contractPeriodAmount` (1 to 24 whole periods) and `contractPeriodUnit`. Each value reports the same period label, for example "Contract year" or "3 contract years".
- The money comes from the first ValueObject whose `unitOfMeasurement` states a currency. A code in brackets wins (`"Euro (EUR)"` gives EUR, `"US Dollar (USD)"` gives USD). If the export mentions several currencies, the setup screen names them and says that the first is used. Without a currency the first unit is used as it is written, but a physical unit such as kWh never labels money.
- A result is any type 1 (DERIVED) formula on the owner. The familiar names TOTAL_REVENUE, TOTAL_EXPENSES and NET_VALUE are shown when the file supplies them; otherwise every supplied derived formula is shown with its own name. A type 0 input is never shown as a result. A segment shows NET_VALUE_PER_MEMBER only when the file supplies it.
- Actors and market segments supply selectable participants. Direct `performsValueActivity` links establish ownership. Ambiguous activity or reported-formula ownership fails validation.
- Reported inputs and results come from the owner's `withFormula`. Entries must resolve to the Formula type. Results require `type: 1`. When none of the familiar names is present, each supplied derived formula is listed once under its own name. `type: 0` formulas can appear as inputs. The report never promotes an input to a missing result.
- A formula's `value` must be a signed or unsigned plain decimal string, up to 15 integral digits and 12 fractional digits, within the shared numeric bounds. No expressions are evaluated. The source link gives the owner ID, formula name and exact formula UUID. The `value` contains the supplied scalar. This export provides no separate calculation expression for those derived figures.
- Numeric SIZE, INVESTMENT and EXPENSES model inputs are shown when present. Interest, transfer-level occurrences, dependency-path detail and non-owned graph objects are outside this HVAC report. The provided formulas include more than the statement displays.
- A year here means one contract period. No start calendar year, annual sequence, NPV, discounting or payback result is inferred. The .xls is not a financial input. A VPP-only block such as `npv` fails on HVAC.

## Actor disclosure

Filtering happens in the adapter, before the author template runs. A new immutable report view contains selected actors, their owned lines and totals, eligible transfers, and authorised parameter values. The renderer only receives projection data. It never receives the uploaded JSON tree, hidden actors, ownership maps, visibility arrays, file handles or Java model objects.

- A VPP transfer is visible if at least one of its own endpoints is selected. A hidden endpoint becomes **Other party**. The amount on the selected side and the transfer's trace remain visible. A transaction cannot pull an unrelated sibling transfer into the report. A selected actor's result line referencing a crossing transfer receives a neutral label.
- A parameter is visible to a selection when at least one selected actor appears in its explicit `visibleTo` list. A null list is reserved for a model-owned global input. An empty list grants access to nobody. A parameter may legitimately be shared with a selected actor whose ID differs from its owner.
- Per-actor totals are supplied by their owner. No global financial total is exposed. Unclassified totals and auxiliary metadata are excluded. Partial reports replace the model name with **Selected actor report**. Selected-participant logos are only rendered for exact, recognised bundled logo content. An uploaded logo is never executed or fetched.
- Full VPP reports carry supplied formulas. Partial reports keep a formula when its tokens are public reporting terms, timeframe years, supported constants, readable parameter IDs or readable source properties. Other formula text is suppressed. The value keeps its element/property/year trace. HTML also receives a final check for distinctive excluded actor names, roles and IDs. Generic or shared role labels can still appear.
- The application cannot decide whether a human-authored paragraph or a deliberately misleading allowed field encodes a secret. Review custom templates before distributing a report. Actor selection is a disclosure rule for generated artifacts. The local operator already has the uploaded model and can select every actor.

## Limits, failures and storage

Default limits are 2 MiB for the model, 64 KiB for the template, JSON depth 80, 1.2 MB of UTF-8 HTML, 8 MiB of PDF, two reports at a time, 30 seconds for the work before the PDF and 45 seconds per PDF conversion. Large series and section counts are bounded independently. The operating system starts the PDF worker with a 192 MiB Java heap. Only app-generated inline PNGs can be loaded by the renderer. Browser previews carry a strict CSP and an empty iframe sandbox.

To change a configurable limit, append a Spring command-line option, e.g. `--srg.max-depth=60`, `--srg.max-template-bytes=8192`, `--srg.max-html-bytes=750000`, `--srg.work-timeout-seconds=60`, `--srg.pdf-timeout-seconds=60`, `--srg.comparison-rate=0.04`, or `--srg.ttl-seconds=600`. The multipart limits and application limits apply together. See application.properties for the exact names.

Uploads are re-sent for generation and discarded after the request. The browser immediately retrieves both outputs and keeps its own copy in tab memory while the preview is open. Making another report, opening another file, refreshing or closing the tab clears that copy. Separately, completed HTML and PDF are kept together in server memory under a random UUID for 15 minutes by default. Oldest entries are evicted at 48 reports or 32 MiB. Expiration is checked on access and swept every 30 seconds. The app uses a temporary directory during PDF layout and cleans it on success, failure or timeout. An abrupt operating-system kill can leave a temporary directory under the system temp folder. Restart clears the report store. The server binds to loopback by default; this local demo has no user accounts. Anyone with access to the local server and the unexpired report ID can retrieve that pair.

The API returns a short `code` and `message` for handled failures. Typical statuses are 400 for missing form fields, 413 for size, 422 for invalid data or template, 429 when busy, 503 when the work takes too long or the PDF fails, and 410 for a missing or expired report. Application errors report field names, known schema terms or line numbers. Inputs, uploaded template lines, actor choices and raw renderer diagnostics are not written to application logs.

## Ecosphere cash flow results

Files with a `reporting` object (version 1.x), alone or in a ZIP with an `index.json`, are described in [CASH-FLOW.md](CASH-FLOW.md).
