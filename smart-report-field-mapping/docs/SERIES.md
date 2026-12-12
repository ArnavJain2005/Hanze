# Simple participant series (srg-series/1)

For results that already exist in a table, this profile accepts JSON with a common period axis. See try-it/community-solar.json for a complete example. This is a prototype interchange format, independent of Ecosphere's graph schema.

- Required root fields are schema (exactly srg-series/1), name, currency (three uppercase letters), periods and participants. Use 1–24 distinct period labels in display order. Periods are text, 1–24 characters, starting with a letter or digit and using letters, digits, spaces, slashes, periods or hyphens.
- Each participant has a unique id, name, role and 1–60 metrics. Supply 1–32 participants. Each metric has a key unique to its participant, a label, a unit and one finite JSON number per period, in the same order. A formula string is optional and is displayed only for the full selection. Use a fraction for a percentage and "%" as its unit. Units on individual metrics control their interpretation.
- Each source reference consists of the participant ID, metric key and period label. A missing value, duplicate participant, duplicate key or inconsistent length fails validation. All fields follow the existing upload, identifier and number bounds.
- The metrics block prints only selected participants. The actors block lists their names and roles. Neither derives a financial metric or implies a time period that the file did not supply.
