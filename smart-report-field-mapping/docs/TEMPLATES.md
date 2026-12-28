# Writing a report template

Choose **Pick the sections** for a purpose, title, optional opening question, measures and ordered sections. **Open a saved design** loads a .srg file, and **Change the design on screen** edits it with blocks. A design that uses something the blocks cannot show stays in the text editor, with the reason, so that nothing is lost. The opening question is printed as supplied. **Save this design** exports your choices. For manual authoring, use a UTF-8 plain-text file with the .srg extension. Multipart uploads can also carry text/plain or an ordinary file content type. The server checks file contents. A template is one file. Bundled .srg files in the examples folder are ready to edit.

```
# Investment review
${modelName} · ${period}
## Selected participants
{{> actors}}
## Full-period value in ${currency}
{{> npv}}
```

| Syntax | Meaning |
|---|---|
| `!metric KEY` | Include this measure in the metrics block. Repeat for multiple selections. The visual editor writes the keys. With no such lines the block includes all selected participants’ measures. |
| `# Title` | One main heading, required exactly once |
| `## Heading` | A section heading |
| Plain line | One paragraph. Blank lines are ignored. |
| `${modelName}`, `${currency}`, `${period}` | Insert escaped context text. Changing the field changes both outputs. |
| `{{> name}}` | On its own line, insert one registered block. Put at least one block in the report. Use each block once. |
| `!layout 2` | First non-empty line. Turns on layout version 2: charts appear only where the layout places them. |
| `!visual ID {json}` | Version 2 only. Declares a chart or diagram and its settings: `type`, optional `title`, `caption`, `measures`, `participants` and `confirmed`. See [Visualizations](VISUALIZATIONS.md). |
| `{{> visual ID}}` | Version 2 only. On its own line, places that chart. Place each declared chart exactly once. |
| `!diagram {json}` | Version 2 only, at most once, and only with a `diagram` visual. Holds an e3value diagram that was changed in e3value mode. See [Visualizations](VISUALIZATIONS.md#e3value-diagram-and-e3value-mode). |
| `{{> table name KEY}}` | Version 2 only. On its own line, places one table of a section. Use either this or `{{> name}}` for a section, not both. Get the keys by splitting a section on screen and saving the design, or from `/api/visuals`. |

| Supported block | Profile | Contents |
|---|---|---|
| metrics | Participant series and mapped data | Participant-owned results by period |
| actors | All inputs | Selected names, roles and supported logos |
| npv | VPP | Full-period NPV per selected actor |
| cash | VPP | Annual net cash flow |
| trend | VPP | Cumulative NPV, with common-scale line charts and equivalent yearly figures |
| financials | VPP | Actor-owned result lines and all six supplied totals |
| exchanges | VPP | Transfers, direction, unit and annual amounts |
| assumptions | VPP | Visible scalar and annual inputs |
| period | HVAC | Contract-period revenue, expenses and net value, plus per-member net value on segments |
| activities | HVAC | Derived figures on a selected participant's directly owned activity |
| inputs | HVAC | Supplied numeric SIZE, INVESTMENT and EXPENSES inputs on selected participants, when present |

A source appendix is added automatically when the report contains numeric cells. A layout without `!layout 2` also gets the suggested charts automatically, before the appendix. Choosing, removing or moving a block changes the resulting document. The theme, table layout and permitted data fields are controlled by the application. A template author can supply headings and explanatory text. Numbers typed into a paragraph are author text and have no model trace.

Spring parses the small authoring language, checks the available fields, and compiles it to a FreeMarker program. Literal text is passed as escaped string data. Only the compiler can emit an include. The bundled FreeMarker table, actor and appendix templates receive maps, lists, booleans and strings projected from the selected actors. Class resolution, the API built-in and automatic template-error logging are disabled. Uploaded HTML, raw FreeMarker/Jinja, arbitrary expressions, scripts, external images, custom CSS and ZIP packages are outside the grammar. A missing block, unknown field or bad directive fails generation; error messages for line-level mistakes identify the line.

Defaults are 64 KiB per template, 120 lines, 480 characters per line (40,000 for an edited diagram) and 3,000 table cells plus table overhead per output. A design may hold up to 6 charts, 40 single tables and 60 `!metric` lines. The page checks the same limits before it saves a file, counted in bytes of UTF-8. These bounds keep template work finite. More than five year columns are split into panels. Native profiles store percentages as fractions. Mapped percentages use the convention confirmed in the field mapper. Other quantities retain their stored scale up to two decimal places, rounded half up. The locale option changes thousands and decimal separators.

