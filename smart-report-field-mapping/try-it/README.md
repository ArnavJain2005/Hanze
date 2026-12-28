# Pick a test file

All data examples use mock results. For cash flow charts, choose **cash-flow-results.zip**, open one of its five results and choose **Make my report now**. **cash-flow-ledger.json** is one of those results on its own. **ecosphere-examples.zip** holds TVE's own 16 example results, version 1.1; start with **Growth evaluation**. On the first screen choose a data JSON. Files ending in **.mapping.json** belong in **Load saved choices** on **Check how the file is read**, after the data file has been opened. Choose **Pick the sections** or **Open a saved design** with a compatible .srg.

| JSON file | Template to upload | What to look for |
|---|---|---|
| community-solar.json | solar-review.srg | Two participants, three years, money and energy. The cooperative starts at −10,500 EUR. Try hiding the subscriber group. |
| repair-workshop.json | participant-metrics.srg | Six months, a name with accents, counts and percentages. June parts reuse displays as 72 in the % row. |
| storage-baseline.json | participant-metrics.srg | One participant, one period and two genuine zeros. Missing data would be an error. |
| vpp.json | business.srg or brief.srg | The original fictional five-year financial model. The supplier's NPV is 435,664.34 EUR. |
| hvac.json | hvac.srg | Nested graph with derived formula IDs and one contract year. The telco has −12,400,000 EUR net value. |
| partner-ledger.json | partner-review.srg | Wide rows, unfamiliar names, nested numbers. Load partner-ledger.mapping.json. Cedar cooperative reports 3,150.75 EUR in 2028. |
| site-readings.json | participant-metrics.srg | Participants are object keys. Load site-readings.mapping.json. Birch's 2028-Q2 value 0.72 represents 72%. |
| workshop-log.json | participant-metrics.srg | Nested rows use one numeric field for jobs and percentages. Load workshop-log.mapping.json. The July reuse value is already 72%. |

The first three examples follow srg-series/1. The next two use their own model formats. The last three use the same field-matching engine. Try changing a value or label in a copy, uploading it and clicking the changed figure to inspect its source.
