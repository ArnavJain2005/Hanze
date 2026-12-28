# Insights layer — decisions and phase plan

Status: Phase 0 (decisions). No product code is changed by this document.
Client input: this prototype is an internal test environment. The fake client has accepted
every condition in the brief below, including the derivation table and the open questions.

## 1. What the layer does

After the base report exists, the user can ask for a short list of highlights. Each highlight
describes numbers that are already in the filtered report view. The user keeps or removes each
one and applies them. Applying makes a second report. The base report is never changed.

The base report must stay byte-identical when no highlights are requested. The findings engine
is a separate Java package (`org.ecosphere.srg.findings`). It has no web, template or UI code and
it is not called by any existing code path until Phase 2.

## 2. Accepted derivations

Agreed with the client. This table is part of the contract and is kept in the docs.

| Allowed, shown as "Calculated by SRG" | Not allowed |
|---|---|
| Largest and smallest participant for a measure | NPV, IRR, payback, discounting |
| Difference between two periods | Forecasts or trend extrapolation |
| Percentage change, when defined | Converting currencies or units |
| Share of a total, for additive measures only | Adding values with different units |
| Counts (for example, how many participants are negative) | Re-deriving any value the model should supply |
| Flags: sign change, zero value, missing period | Averages across non-comparable measures |
| Checks: supplied total equals sum of supplied parts | Anything that needs data not in the file |

Percentage change is undefined when the starting value is zero or negative, or when the sign
changes. In those cases the sentence gives the absolute change and says why the percentage is not
shown. A positive value that ends at zero fell by exactly 100%, so that percentage is shown.

For a measure in percent, the absolute change is given in percentage points: from 5% to 8% is 3
percentage points and 60% relative to the start. A stored fraction (0.08) is read as 8% first.

First and last period follow the calendar when all labels are years, quarters, months or days. Other
labels keep the order of the file (`findings/Periods.java`).

## 3. Measure metadata

Each measure gets an `aggregation` value: `additive`, `non-additive` or `ratio`.

- The mapping author sets it in the field mapper (Phase 3 adds the control). The template author
  may override it only by pinning a rule; the template never changes a measure's aggregation.
- A measure with no setting is `non-additive`. Share and concentration rules then stay off. This
  is the safe default: no share of a total is computed for a measure that may not be additive.
- Units and the percentage convention (`asStored` / `fraction`) are taken from the confirmed
  mapping, as today.

## 4. Client questions, answered

1. **Percentage change of a supplied financial value.** Allowed as a description of two supplied
   figures, never as a new financial result. It is labelled calculated, carries its formula and
   operands, and is omitted when undefined. No discounting, forecast or payback is derived.
2. **Which measures are additive, and who sets it.** The mapping author, in the field mapper.
   Default is non-additive.
3. **Where highlights appear.** Both the HTML report and the PDF, from the same rendered document,
   so the two outputs agree.
4. **External AI service.** Not permitted in this test environment. Phase 5 stays off by default
   and is not built unless the client asks for it again.
5. **Who approves sentences.** The person who runs the report reviews each card before applying.
   Edited sentences keep an "Edited" tag. Nothing is sent to a third party.
6. **Languages and number formats.** The report's two existing formats, `en-GB` and `de-DE`, and
   English sentences only. Sentence templates are plain English; locale affects only numbers.
7. **Do findings survive a saved report.** Only for the current session, like the report itself.
   The applied report is a normal report ID with the same session expiry. Downloading keeps the
   PDF; the server keeps nothing after expiry.

## 5. Bugs and rough edges found while reading the code

These are fixed inside the phase that owns them, one step at a time.

The three `mapper`/`mapping` rows and the `docs` row were fixed on 28 December 2026.

| Where | Problem | Phase |
|---|---|---|
| `mapping.ts` `suggest` | The mapper suggests a participant ID only from fields on the same record. For `workshop-log.json` the ID is on the parent record (`^/team`), so the screen opens with "Choose a stable ID or unique name" and `Use these fields` stays disabled. That is the state in the attached screenshot. | 3 |
| `mapper.ts` `fields` / `suggest` | Parent (`^`) fields are not offered as participant, name or period choices, and a saved mapping that uses them loads but cannot be re-picked. | 3 |
| `mapping.ts` | Measure keys for mapped data can be an encoded JSON array (`@[...]`). The measure appears as a raw string in the report. | 3 |
| `workspace.html` | Layout screen names a section from a fixed dictionary. A new insights section has no entry and would show a blank name. | 2 |
| `docs` | The field guide says the mapper has no parent-field support, which contradicts the working `^` behavior. | 3 |

## 6. Phases

Each phase stops for approval and reports what ran.

| Phase | Content | State |
|---|---|---|
| 0 | This plan: derivation table, aggregation flag, answers, bug list | Done |
| 1 | Findings engine, rules 1 (extreme), 2 (period change), 5 (negative/zero flag), 7 (completeness), unit tests, number-integrity test, determinism test | Done |
| 2 | `suggest` and `apply` endpoints, `{{> highlights}}` and `{{> calculated}}`, HTML and PDF appendix, trace links, disclosure and byte-identical tests | Not started |
| 3 | Add highlights panel, cards, edit rules, version switch, states, 390 px layout, keyboard and reduced motion; mapper bugs above | Not started |
| 4 | Rules 3 (direction flip), 4 (share of total), 6 (consistency check), 8 (concentration) | Not started |
| 5 | Optional AI rewording, validator, fake-model tests — only on a new approval | Not started |
| 6 | Limits, log checks, documentation, user guide | Not started |

## 7. Engine contract (Phase 1)

```
FindingInput(locale, series[])
  series = (participantId, participantName, measureKey, measureLabel, unit,
            aggregation, points[])
  points = (period, exact decimal value, sourceElement, sourceProperty, sourcePointer)
```

```
FindingSet(findings[], skipped[], truncated, ruleCount)
  Finding(id, ruleId, priority, sentence, sentenceTemplateId, parameters,
          derivedNumbers[], evidence[], qualityNotes[])
  DerivedNumber(value, unit, formula, operands[])
  SkippedRule(ruleId, reason)
```

Rules are small classes with a fixed id, priority, description and a pure `apply(ctx)`.
Ordering is by priority, then by participant order in the report. There is no randomness.
Numbers use `BigDecimal` only. One rounding rule: two decimal places, half up, then the report's
number format (`#,##0.##`), the same format the report tables use, so a sentence and its table
never disagree.

## 8. Phase 1 evidence

Built, in `backend/src/main/java/org/ecosphere/srg/findings/`:

| File | Content |
|---|---|
| `FindingInput.java` | Immutable input; series, points, aggregation values |
| `Finding.java` | Finding, derived number, evidence |
| `FindingSet.java` | Findings, skipped rules, truncation flag |
| `Limits.java` | Maximum findings (8), maximum time (2 s), maximum observations (2,500) |
| `FindingRule.java` | Rule interface, rule context and outcome |
| `Dataset.java` | Grouping by measure and unit in report order; locale number format |
| `Periods.java` | Order of period labels, added on 28 December 2026 |
| `FindingsEngine.java` | Fixed rule order, priority ordering, limits, stable ids |
| `ExtremeRule.java` | Rule 1 |
| `PeriodChangeRule.java` | Rule 2 |
| `FlagRule.java` | Rule 5 |
| `CompletenessRule.java` | Rule 7 |
| `org.ecosphere.srg.FindingsSource` | Bridge from the filtered report view; reads only the `metrics` block |

No existing file was changed. The engine is not called by any endpoint, template or screen, so the
base report output is unchanged by construction. Phase 2 adds the byte-identical test that proves it.

Tests, in `backend/src/test/java/org/ecosphere/srg/`:

| Test class | Cases |
|---|---|
| `findings/FindingsEngineTest` | 13: extreme high/low and ties, mixed units, single participant, one period, percentage change shown and undefined (zero and sign change), negative and zero flags, missing period, stable ids, limit, oversized input, priority order, German format |
| `findings/NumberIntegrityTest` | 4: every number in every sentence is a supplied or declared derived value; evidence points at supplied figures; identical output on repeat; skipped reasons hold no data values |
| `FindingsSourceTest` | 4: ranked sentences from a real series model, hidden participant absent from every sentence, parameters, derived numbers and evidence, source location and measure metadata, bridge not used by the base report |

Command (Maven was not installed on this machine, so a local Maven 3.9.9 was downloaded to the
system temp folder for the run):

```sh
cd backend
mvn test                                            # 79 tests, all passed
mvn test -Dtest='FindingsEngineTest,NumberIntegrityTest,FindingsSourceTest'
```

Observed: 79 tests run, 0 failures, 0 errors, 0 skipped. That is the 58 existing tests plus the 21
new ones.

Not verified in this phase: no endpoint, template block, HTML or PDF output exists yet, so there
is no suggestion screen, no trace link, no byte-identical comparison against the previous release,
and no browser or 390 px check. Those belong to Phase 2 and Phase 3.
