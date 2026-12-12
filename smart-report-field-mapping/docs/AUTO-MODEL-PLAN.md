# Read any JSON — auto-model plan

Goal: a person uploads a JSON file and gets a correct, readable report. The app works out the
participant, the period, the measures and their units by itself. The field screen becomes optional:
it opens only when the user asks to change the reading, or when the app is not sure and says so.
Templates stay optional, as today.

## 1. Why it fails now

Three root causes, not one.

1. **The app needs a field mapping before it can show anything.** `Inputs.model` throws
   `MAPPING_REQUIRED` for any JSON it does not recognise. The browser then opens a form with
   dozens of raw paths. That is the screen in the screenshot.
2. **The suggestions are name-only.** `suggest()` in `mapping.ts` looks for exact words such as
   `participantid`, `companyname`, `fiscalyear`. `workshop-log.json` puts the team on the parent
   record as `/team`, so nothing matches, the participant box stays empty, and **Use these fields**
   stays disabled. The same file offers `^/team`, but no rule prefers a parent field.
3. **Several common shapes have no reader at all.** A table keyed by participant, a table keyed by
   period, an object of objects, and a list of scalars with a sibling label array all need a
   hand-built mapping, or cannot be mapped at all.

## 2. What "any JSON" means, honestly

The app can read any JSON that contains a table of numbers somewhere. It cannot invent meaning
that is not there: it will not guess that a column is EBITDA, and it will not know that a code
`COOP-71` is a participant ID unless the shape and the values say so. So the plan has two layers:

- **Always succeeds:** the app produces *some* report from any JSON with numbers. If it cannot
  find a participant, it reports the whole dataset as one row. If it cannot find a period, it uses
  one period called "Reported value". It never dead-ends on an empty form.
- **Often exact:** shape and value rules below recover participant, period, measure name, unit and
  percentage convention for the shapes seen in `try-it/` and for the usual export styles.

Everything the app decides is written in one visible line, for example:
"Read **West workshop** as the participant, **2028-06** as the period, **Repairs** and
**Reused parts** as measures, units from **uom**." A **Change how this file is read** button opens
the old screen. Nothing is hidden, nothing is asked twice.

## 3. Engine design

New package `org.ecosphere.srg.auto`, no web or template code in it.

```
AutoPlan(title, rowsGroup, roles{owner, name, period, dimension}, measures[], notes[], confidence)
  role = (path, fromParent, confidence, reason)
  measure = (path, label, unit, unitField, unitFromName, scale, confidence, reason)
```

`AutoPlanner.plan(RecordDiscovery discovery, JsonNode root)` returns an `AutoPlan` or `null`.
`MappedAdapter` keeps working unchanged; the plan is converted into the same `srg-map/1` object it
already accepts. That keeps one code path for reading data and one for source tracing.

### 3.1 Choose the fact table

Score every group from `RecordDiscovery.describe()`:

| Signal | Score |
|---|---|
| Has at least one numeric leaf or numeric vector | required |
| More than one record (`count > 1`) | +3 |
| Has `@key` (dictionary of participants) | +3 |
| Has a parent record with fields (`^`) | +2 |
| Leaf records (no nested records of their own) | +2 |
| Name suggests rows: `rows`, `records`, `data`, `items`, `ledger`, `readings`, `observations` | +2 |
| Name suggests a dictionary or schema: `schema`, `meta`, `config`, `parameters` | −4 |
| Times a row would gain from a period field | +1 |

Highest score wins. Ties go to the earlier path in the file, so the choice is deterministic. If two
groups score the same and both are plausible, the plan keeps the first and adds a note.

### 3.2 Choose the participant

Candidates, best first:

1. `@key` when the group path ends in `{key}`. Confidence high.
2. A field on the parent record (`^/...`) where the value is short text and each parent record
   holds several rows. This covers `workshop-log.json` (`^/team`). Confidence high.
3. A local field with few distinct values (2–32), text, and at least one row per value.
   Confidence medium.
4. A local field whose name matches a synonym list: `id, code, key, ref, site, siteid, participant,
   participantid, actor, actorid, entity, entityid, company, companyid, partner, partnercode,
   team, group, unit, plant, asset, meter, member, name, displayname, label`.
   Confidence high when the name matches, medium otherwise.
5. Nothing found: whole-dataset report with one row. Confidence low, note shown.

Rules that remove mistakes:

- Reject a candidate that is numeric and has more than 32 distinct values, or is text longer than
  40 characters, or repeats a long free-text value (that is a description, not an ID).
- Prefer the field with a stable name inside each participant. If two fields look like a name and
  an ID (`COOP-71` and `Cedar cooperative`), use the code as the ID and the longer text as the
  display name. Check this by shape, not by language.
- When the participant is on the parent, the read must require the parent link for every row, and a
  missing parent fails with a clear message.

### 3.3 Choose the period

1. A local field that looks like a period: values match year, year-quarter, year-month, date, or a
   short label list that repeats across participants. Highest priority when the name also matches
   `period, date, year, fiscalyear, quarter, month, week, day, bucket, window, timeframe`.
2. A parent field that is a vector whose length equals the measure vector length
   (`site-readings.json`: `^/windows`). Confidence high.
3. Object keys that look like periods, for pivoted tables (`{"2027": 12, "2028": 15}`).
   New: allow `period: "@key"` when keys are period-shaped, and read the row as one value per key.
4. No period: one period called "Reported value". Note shown.

### 3.4 Choose the measures

- Every numeric leaf or numeric vector that is not already used as participant, period or name.
- A short text field with 2–24 distinct values that repeats inside one participant is a measure-name
  column (`/what` in the workshop log). Use it as `dimension`, so each value becomes its own series.
  Do not use it as a measure.
- Numeric fields that are clearly metadata — years, IDs with the participant role, counts of rows —
  stay out.
- Label: the field name, split from camelCase and snake_case (`balanceAfterFees` → "Balance after
  fees"). A sibling label field is not assumed unless the dimension rule applies.

### 3.5 Units and percentage convention

1. A sibling text field whose name matches `uom, unit, units, currency, measureunit` and whose value
   is short. This is `unitField` (`/uom`). One unit per value, as today.
2. A unit in brackets or after an underscore in the field name: `_mwh`, `yieldMWh`, `balance_eur`,
   `revenue (EUR)`. Recognise a fixed list: currency codes, `mwh, kwh, gwh, kw, mw, kg, t, km, m2,
   m3, l, jobs, items, units, hours, days, %, percent, score, people`.
3. A unit that is the same for the whole file (a `currency` root field).
4. No unit: leave blank, and the report shows the number without a unit. Note shown.

Percentage convention: use `fraction` when the unit is `%` and every value of that series is between
−1 and 1 with at least one value that is not an integer; otherwise `asStored`. State the choice in
the note. The user can change it.

### 3.6 Flat, nested, keyed and wide shapes

| Shape | Example | Handling |
|---|---|---|
| List of rows | `partner-ledger.json` | Local fields; the existing mapper path |
| Rows in a child list | `workshop-log.json` | Child list as the group, parent fields with `^` |
| Object of objects | `site-readings.json` | `{key}` group, `@key` as participant, parent vector as period |
| Long form with a measure-name column | `[{"kind":"a","qty":8}, ...]` | `dimension` splits into series |
| Pivoted by period | `{"Birch": {"2027": 1, "2028": 2}}` | New `period: "@key"` mode |
| Pivoted by participant | `{"2027": {"Birch": 1, "Elm": 2}}` | New `owner: "@key"` with period from the outer key |
| Parallel arrays | `{"periods":[...], "values":[...]}` | Vector measure paired with a period vector |
| One object of scalars | `{"revenue": 10, "cost": 4}` | Whole dataset, no period |
| No numbers at all | `{"notes": "..."}` | Clear message, no report; the base app already refuses this |

### 3.7 Confidence and the review line

Each role gets `high`, `medium` or `low`. The screen shows the one-line summary above the report
button. When any role is `low`, the line adds "Check how this file was read" and the button opens the
mapping screen, pre-filled with the plan. When all roles are `high`, the user can go straight to
Build a layout. The mapping screen never appears uninvited.

## 3.8 Status of the smaller fixes

Already done, with tests:

- The mapper suggests a parent record field as the participant and offers every parent field as a
  choice (`mapping.ts`, `mapper.ts`). The synonym lists are shared, and a unit field (`uom`, `unit`,
  `currency`) is attached to a new measure automatically.
- The graph profile reads the contract period, the currency and the result formulas that the file
  declares instead of requiring one fixed export (`HvacAdapter`).

Done in this step:

- `AutoPlanner` and `AutoPlan` read an unfamiliar file by shape and values: they choose the fact
  table, the participant (local, parent or dictionary key), the display name, the period, the
  measure-name column, the measures, the unit column and the percentage convention. Every guess is
  recorded as a plain note.
- `Inputs.model` tries the planner when no signature matches and no mapping is supplied. All eight
  `try-it` files now reach a report with no form: `workshop-log` (team on the parent record),
  `site-readings` (dictionary keys and a parent axis), `partner-ledger`, and the five others.
- `owner: "@row"` lets a file with no participant column still print one row per record.
- Measure keys are readable (`/reading · Repairs · jobs`), and an empty unit is allowed for an app
  plan only (a saved mapping still needs a unit).

Also done:

- **Pivoted tables.** Column names that look like periods become the period axis
  (`{"Birch":{"2027":1,"2028":2}}`). A dictionary keyed by periods becomes periods, and its inner
  names become participants (`{"2027":{"Birch":1,"Elm":2}}`). Both are read with no mapping.
- **Review line.** `/api/inspect` returns the reading as `notes` plus the `mapping` it built. The
  layout screen shows the note and a **Change how this file is read** button that opens the field
  screen pre-filled.
- **Sparse rows.** A row without the measure no longer fails the file: the row is skipped for that
  measure. A repeated participant, measure and period is accepted when the values agree.
- **More period shapes.** `2028/06`, `06/2028`, `Q1 2028` and a plain year are now recognised.

Still to do: the sparse-field warning in the field screen, a unit guess from the measure-name column,
and the browser-only checks (keyboard, 390 px, screenshots).

## 4. Code changes, step by step

| Step | Change | Files | Tests |
|---|---|---|---|
| A | Planning core: fact-table scoring, role and measure inference, notes. Pure function, no wiring. **Done** (in `org.ecosphere.srg` beside the readers). | `AutoPlanner.java`, `AutoPlan.java` | **Done**: `AutoPlanTest`, 8 cases |
| B | Unit and percentage inference, label prettifier, synonym lists in one place | `auto/Units.java`, `auto/Words.java` | Unit tests incl. `_mwh`, `(EUR)`, `uom`, fraction detection |
| C | Converter from `AutoPlan` to `srg-map/1`; `Inputs.model` tries the planner before it throws `MAPPING_REQUIRED`. **Done**: the plan carries `auto: true`, which relaxes only the empty-unit check. | `AutoPlan.java`, `Inputs.java`, `MappedAdapter.java` | **Done**: all eight `try-it/` files inspected over HTTP without a mapping, and a real report printed for `workshop-log` |
| D | New pivot modes in the reader: `period: "@key"`, `owner: "@key"` | `MappedAdapter.java`, `RecordDiscovery.Item` | Pivoted-by-period and pivoted-by-participant fixtures; bad pivot fails cleanly |
| E | API: `/api/inspect` returns the auto plan, its notes, and a `srg-map/1` object instead of throwing for unknown JSON | `ReportApi.java` | API test: upload `workshop-log.json`, get two participants, no mapping form |
| F | Browser: auto path first; one summary line; "Change how this file is read" opens the pre-filled mapper; saved mapping still wins | `main.ts`, `workspace.html`, `mapping.ts`, `mapper.ts` | Request tests for the plan payload; manual check of the four example files |
| G | Bug fixes below | as listed | Regression tests per bug |
| H | Docs: update `FIELD-MAPPING.md` and `INPUT-CONTRACT.md`; keep the old flow described as the advanced path | docs | — |

Each step is small, keeps the build green, and leaves the old mapping path working.

## 5. Bugs to fix while we are here

| Bug | Effect now | Fix |
|---|---|---|
| `suggest()` ignores parent fields | Participant and period boxes empty for child lists, as in the screenshot | Include `^` fields in candidates and pick them with the rules above |
| `suggest()` has no synonym for team/group/site/code | Same | One shared synonym list, used by both the planner and the mapper |
| `MappedAdapter.read` requires the measure and unit field in every row | Sparse exports fail with "A mapped field is missing at record …" | Skip a row only when the measure is absent, add a completeness note, keep the period |
| Unit field required even when the value is absent | Extra failure on sparse rows | Read the unit only with the value |
| `fields` getter hides fields missing from one row | User cannot map a sparse field at all | Show the field with "missing in N rows" and allow it |
| Measure keys are raw JSON arrays for dimensioned data | Report shows `@["/what","Repairs",…]` | Readable key: `measure · dimension`, stable |
| Period label list has no date-shape fallback for `2028-06` | `2028-06` is already accepted; keep, add `2028/06`, `06/2028`, `Q1 2028` | Extend the period pattern |
| Parent vector must equal the child vector length | Long exports with one shared axis per parent fail | Allow one axis per parent that covers all its child rows |
| Duplicate participant+measure+period rejected outright | Real exports with a repeated row fail | Merge when the values agree, fail when they differ |

## 6. Tests and evidence

- Unit tests per shape in 3.6, with small inline JSON.
- A table test over every file in `try-it/`: expected participant count, period list, measure labels,
  units and percentage convention. This is the main guard against surprise.
- Regression tests for each bug in section 5.
- API test: upload each `try-it/` file with no mapping and receive a normal `Inspection`.
- Disclosure test: a hidden participant never appears when a selection is made after auto-planning.
- Browser check: the four unfamiliar files reach a report without the mapping screen.
- No test data in logs: the planner never logs. Check the captured output in the API test.

## 7. Risks and limits

- A number can look like a period (`2028`) or an ID. The planner prefers a date-shaped name, then a
  date-shaped value, then the earlier field. The summary line makes a wrong choice visible.
- A column of codes and a column of names: the planner picks the code as the ID and the longer text
  as the name. When both are short codes, it uses the first and names the row by it.
- Averages, totals and currency conversion stay out. The planner labels and maps; it never derives
  a financial result. Insights remain a separate, optional layer.
- The planner is bounded: it uses the existing discovery limits (64 collections, 2,000 rows, 160
  fields per record). Planning fails with a clear message, never a half plan.

## 8. Order of work

A → B → C first. They make every file readable without the field screen, and they are pure logic
with tests, so they are the safest place to start. D and E make the new shapes usable through the
API. F is the screen work and pairs with the mapper bugs. G and H finish the job.
