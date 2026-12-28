# Reading an unfamiliar export

An export can use its own field names. Upload the data JSON first. If the app recognises a built-in model signature it validates that model directly. Otherwise it reads the file with its own suggestion. Open **How we read this file**, then **Change how this file is read**, to check or change it. If there is no safe suggestion, **Check how the file is read** opens by itself. A file that claims to be one of the known formats but breaks its rules is refused. Choose one collection per report. A mapping is a small JSON file that saves your interpretation. A layout is a separate .srg file that saves what readers see.

## Walk through the ledger

1. Upload **try-it/partner-ledger.json**. Each row is one partner in one fiscal year.
2. Under **Which rows hold the figures?** choose the ledger. Choose **Partner code** under **Who or what does each row describe?** and **Fiscal year** as the time period. Under **More choices**, choose **Display name** as the full name.
3. Add **/performance/balanceAfterFees**. Set its label to **Balance after fees** and its unit to **EUR**. Add **/performance/yieldMWh** as **Energy delivered**, unit **MWh**. For this mock export both units are known. For a new export confirm units with its author.
4. You can skip those selections by choosing **Load saved choices** and opening **partner-ledger.mapping.json**. Check the suggestions and click **Use these choices**. The server verifies the full collection. **Save choices to a file** lets you reuse your own choices with another export that follows the same arrangement.
5. Choose **Pick the sections** and a purpose that compares participants. Include whichever measures answer your question. Optional opening text appears as written. Generate and click **3,150.75**. The source panel names Cedar cooperative, the 2028 period, and the stored value 3150.75. The location **/ledger/1/performance/balanceAfterFees** means the balance field inside the second ledger row. JSON list positions start at zero.

## Shapes and choices

| What the export looks like | What to choose |
|---|---|
| List of records, optionally inside an object | Choose the collection with your measurements. Map an ID, time field and numeric fields. Nested numeric fields appear as paths. |
| A participant with a nested list of observations | Choose the inner list. A caret prefix means “look in the parent record”. For the workshop log the participant is **^/team**, the period is **/bucket**, the measure name is **/what**, the number is **/reading** and the unit comes from **/uom**. |
| Similar records keyed by participant name | A collection ending in **{key}** exposes the object key as **@key**. The site example pairs each site's array of readings with the parent array of quarter labels. |
| A table with a column per year, quarter or month | Choose **The names of the number columns are the periods**. IDs and counts next to them are left out, and the setup screen lists them. Units come from a unit column or the unit you type. |
| A table with years as keys and a column per participant | Choose **Each number column is a participant**. |
| Rows without anything that identifies them | Choose **Every row is a participant of its own**. |
| One object with scalar measures, or matched arrays of values and periods | Choose the object. Choose **Whole dataset** if the values describe the entire dataset. A single scalar per participant and measure can use the single-observation option. |

The app suggests roles from familiar names, object keys and unambiguous date-shaped text. It shows sample values and lets you replace each suggestion. It offers numeric fields present throughout the collection as candidate measures. The user gives each selected measure its meaning. A field called “score” with values from zero to one might be a probability, a fraction, or a custom index. Confirm the label, unit and percentage convention with the data owner.

Rows can supply a unit as text. Different units form separate report series. Choose the fraction convention for a field of percentage fractions, such as 0.72 for 72%. Choose the stored-number convention for values already in percent, such as 72 for 72%. The fraction convention requires a percent unit on every row of that mapped value field. If every value lies between -1 and 1 the app cannot tell the two apart. Its own suggestion then shows the numbers as stored, without a % sign, and says so. Source locations follow JSON Pointer escaping, with ~1 for a slash and ~0 for a tilde in a key.

## What fits today

The mapper reads one collection and its parent context. It keeps period labels and observation order from the export. If the same figure appears twice for one participant, measure and period, it is read once. If the two differ, the file is refused with the place of the conflict. Numbers can identify participants, for example branch 101. Figures that share a name but come from other fields or have other units stay separate. The mapper also checks for inconsistent names for an ID, missing required fields, incompatible period arrays and out-of-range numbers. The mapper accepts JSON numbers and short plain decimal strings. Localised text such as “3.150,75 EUR” needs conversion before import. For numeric values the panel shows the parsed number, so equivalent spellings such as 1.0 and 1.00 can appear the same. Text-stored decimals keep their source spelling.

Defaults include a 2 MiB model, 64 record collections, 2,000 records per collection, 160 local fields per record, 32 participants, 24 mapped numeric fields, 24 periods per series and 2,500 observations. Source appendix and document-size limits can require a smaller selection. The mapper has no join operation for independent collections. Sparse optional measurements may need a separate collection or a long-form export. Graphs requiring reference resolution, undocumented codes, currency conversion and financial calculations need additional rules or upstream results. Keep the unchanged source export if you want to revisit a pointer later.

## Which numbers reach the report

The source provides candidate values. The selected purpose supplies an initial set of sections. The template, participant selection and measure choices determine the final report. The default summary uses supplied NPV for the VPP case, a single-period operating statement for HVAC and confirmed measures for mapped data. Comparisons preserve participants, periods and units. The app adds no generic averages or rankings. A layout may contain only a participant list if the author chooses it.

The baseline presentation's payback chart would require an agreed cash-flow series, investment timing and payback definition, or an explicitly supplied payback result. The current generator can present a supplied payback measure with a confirmed unit. The prototype does not derive it from the sign of a single period.

Tableau's use of grouping fields and measures, Metabase's distinction between stored types and business meaning, and Google's Data Studio guidance on reusing layouts with a changed data source informed the two-file design.

- [Tableau field roles](https://help.tableau.com/current/pro/desktop/en-us/datafields_typesandroles.htm)
- [Metabase semantic types](https://www.metabase.com/docs/latest/data-modeling/metadata/semantic-types)
- [Google Data Studio data source replacement](https://docs.cloud.google.com/data-studio/replace-the-data-source-for-a-component-page-or-report)
