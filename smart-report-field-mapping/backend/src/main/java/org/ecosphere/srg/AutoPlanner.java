package org.ecosphere.srg;

import com.fasterxml.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.*;

/**
 * Reads an unfamiliar file by shape and values: finds the records that hold the figures, then the
 * participant, the name, the period, the measure-name column and the measures. Pure and
 * deterministic. It never invents meaning and it records a note for every guess it makes.
 */
final class AutoPlanner {

    private static final Set<String> OWNER_WORDS =
            Set.of(
                    "id", "code", "key", "ref", "participant", "participantid", "actor", "actorid",
                    "entity", "entityid", "company", "companyid", "partner", "partnerid",
                    "partnercode", "site", "siteid", "meter", "meterid", "member", "memberid",
                    "team", "teamid", "group", "groupid", "unit", "plant", "asset", "department",
                    "organisation", "organization", "tenant", "customer", "supplier", "client");
    private static final Set<String> NAME_WORDS =
            Set.of(
                    "name", "displayname", "label", "participantname", "partnername", "teamname",
                    "sitename", "companyname", "entityname", "title");
    private static final Set<String> PERIOD_WORDS =
            Set.of(
                    "period", "periods", "fiscalyear", "year", "years", "quarter", "month", "week",
                    "day", "date", "bucket", "window", "windows", "timeframe", "timestamp",
                    "monthname", "yearmonth");
    private static final Set<String> DIMENSION_WORDS =
            Set.of(
                    "metric", "metrics", "metricname", "measure", "measurename", "indicator",
                    "category", "kind", "type", "what", "line", "lineitem", "item");
    private static final Set<String> UNIT_WORDS =
            Set.of("uom", "unit", "units", "unitname", "measureunit", "currency", "currencycode");
    private static final Set<String> META_WORDS =
            Set.of(
                    "id", "code", "ref", "key", "type", "version", "exportversion", "schema",
                    "index", "count", "totalrows", "sequence", "seq", "year", "years",
                    "fiscalyear", "date", "period", "quarter", "month");
    private static final Map<String, String> UNITS = units();

    private AutoPlanner() {}

    private static Map<String, String> units() {
        var map = new HashMap<String, String>();
        for (String code : List.of("EUR", "USD", "GBP", "INR", "JPY", "CHF", "AUD", "CAD", "CNY"))
            map.put(code.toLowerCase(Locale.ROOT), code);
        for (String unit :
                List.of("MWh", "kWh", "GWh", "kW", "MW", "kg", "t", "km", "m2", "m3", "l", "hours",
                        "days", "jobs", "items", "units", "people", "members", "repairs", "score"))
            map.put(unit.toLowerCase(Locale.ROOT), unit);
        map.put("pct", "%");
        map.put("percent", "%");
        map.put("percentage", "%");
        return Map.copyOf(map);
    }

    static AutoPlan plan(RecordDiscovery discovery, JsonNode root) {
        RecordDiscovery.Group group = chooseGroup(discovery);
        if (group == null) return null;
        var notes = new ArrayList<String>();
        var fields = group.fields().stream().filter(f -> f.present() == group.count()).toList();

        var numericFields =
                fields.stream().filter(f -> f.numeric() && !f.key().equals("@key")).toList();
        // A dictionary keyed by years holds a matrix: keys are periods, inner names are participants.
        boolean transpose =
                has(group, "@key")
                        && fields.stream()
                                .anyMatch(f -> f.key().equals("@key") && f.periodLike());
        // Columns named by period are a matrix read the other way round.
        boolean columnPeriods =
                !transpose
                        && numericFields.size() >= 2
                        && numericFields.stream().allMatch(f -> periodShaped(f.key()));

        String period = period(fields), dimension = "", name = "", owner;
        String unitField = unitField(fields);
        var measures = new ArrayList<AutoPlan.Measure>();
        var skipped = new ArrayList<String>();
        if (transpose) {
            owner = "@columns";
            period = "@key";
            measures.add(new AutoPlan.Measure("/value", "Reported value", "", "", "asStored"));
            notes.add("Read the outer keys as periods and the inner names as participants.");
        } else if (columnPeriods) {
            period = "@columns";
            owner = owner(fields, group, skip(unitField));
            if (owner.isEmpty()) owner = group.count() > 1 ? "@row" : "@dataset";
            String unit = unitField.isEmpty() ? "" : "";
            measures.add(new AutoPlan.Measure("/value", "Reported value", unit, "", "asStored"));
            notes.add("Read the column names as periods.");
        } else {
            dimension = dimension(fields, period);
            name = word(fields, NAME_WORDS, skip(period, dimension));
            owner = owner(fields, group, skip(period, dimension, name, unitField));
            if (owner.isEmpty()) {
                // A long table with one number column describes one subject, split by its names.
                if (group.count() > 1 && dimension.isEmpty()) {
                    owner = "@row";
                    notes.add("No participant column was found, so each record is shown as one row.");
                } else owner = "@dataset";
            }
            for (var field : numericFields) {
                if (field.key().equals(owner) || field.key().equals(period) || field.key().equals(dimension))
                    continue;
                if (META_WORDS.contains(normalized(field.key())) && hasRealMeasure(fields, owner, period, dimension))
                    continue;
                String unit = unitField.isEmpty() ? unitFromName(field.key()) : "";
                String scale = "asStored";
                if ("%".equals(unit) && looksFractional(discovery, group.path(), field.key())) scale = "fraction";
                measures.add(
                        new AutoPlan.Measure(
                                field.key(), label(field.key()), unit, unitField, scale));
            }
        }
        if (measures.isEmpty()) return null;
        if (measures.size() > 24) {
            skipped.addAll(
                    measures.subList(24, measures.size()).stream().map(AutoPlan.Measure::field).toList());
            measures = new ArrayList<>(measures.subList(0, 24));
        }

        String title = title(root, group.path());
        var names = measures.stream().map(AutoPlan.Measure::label).limit(3).toList();
        notes.add(
                "Read "
                        + participantLabel(owner)
                        + " as the participant, "
                        + periodLabel(period)
                        + ", and "
                        + String.join(", ", names)
                        + (measures.size() > 3 ? " and " + (measures.size() - 3) + " more" : "")
                        + (dimension.isEmpty() ? "" : " split by " + leaf(dimension))
                        + ".");
        if (unitField.isEmpty() && measures.stream().allMatch(m -> m.unit().isEmpty()))
            notes.add("No unit column was found. The report shows plain numbers.");
        if (dimension.isEmpty() && measures.size() > 3)
            notes.add("Several number fields were found, so each becomes its own measure.");
        if (!skipped.isEmpty()) notes.add("Some number fields were left out to keep the report short.");
        return new AutoPlan(
                title, group.path(), owner, name, period, dimension, measures, notes);
    }

    // ---- the fact table -------------------------------------------------------------------

    private static RecordDiscovery.Group chooseGroup(RecordDiscovery discovery) {
        RecordDiscovery.Group best = null;
        int bestScore = Integer.MIN_VALUE;
        for (var group : discovery.describe()) {
            long numeric =
                    group.fields().stream()
                            .filter(f -> f.numeric() && !f.key().equals("@key"))
                            .count();
            if (numeric == 0) continue;
            int score = 0;
            if (group.count() > 1) score += 3;
            if (has(group, "@key")) score += 4;
            if (group.fields().stream().anyMatch(f -> f.key().startsWith("^/"))) score += 2;
            if (isLeafGroup(group, discovery)) score += 2;
            score += (int) Math.min(numeric, 4);
            String last = leaf(group.path()).toLowerCase(Locale.ROOT);
            if (Set.of("rows", "records", "data", "items", "ledger", "readings", "observations",
                            "entries", "values", "results", "checks", "measurements")
                    .contains(last)) score += 2;
            if (Set.of("schema", "meta", "config", "configuration", "parameters", "settings",
                            "definitions", "properties")
                    .contains(last)) score -= 5;
            if (has(group, "@key") && group.count() == 1) score -= 3;
            if (score > bestScore) {
                bestScore = score;
                best = group;
            }
        }
        return best;
    }

    private static boolean isLeafGroup(RecordDiscovery.Group group, RecordDiscovery discovery) {
        String prefix = group.path() + "/";
        return discovery.groups.keySet().stream().noneMatch(p -> p.startsWith(prefix));
    }

    private static boolean has(RecordDiscovery.Group group, String key) {
        return group.fields().stream().anyMatch(f -> f.key().equals(key));
    }

    // ---- roles ----------------------------------------------------------------------------

    private static String period(List<RecordDiscovery.Field> fields) {
        for (var field : fields)
            if (PERIOD_WORDS.contains(normalized(field.key())) && !field.key().equals("@key"))
                return field.key();
        var local = fields.stream().filter(f -> f.periodLike() && !f.key().equals("@key")).toList();
        if (local.size() == 1) return local.getFirst().key();
        for (var field : fields)
            if (field.key().startsWith("^/") && field.periodLike()) return field.key();
        return "";
    }

    private static String dimension(List<RecordDiscovery.Field> fields, String period) {
        for (var field : fields) {
            if (field.numeric() || field.vector() || field.key().equals("@key")) continue;
            if (field.key().equals(period)) continue;
            if (DIMENSION_WORDS.contains(normalized(field.key()))) return field.key();
        }
        return "";
    }

    private static String word(
            List<RecordDiscovery.Field> fields, Set<String> words, Set<String> skip) {
        for (var field : fields) {
            if (field.numeric() || field.vector() || field.key().equals("@key")) continue;
            if (skip.contains(field.key())) continue;
            if (words.contains(normalized(field.key()))) return field.key();
        }
        return "";
    }

    private static String owner(
            List<RecordDiscovery.Field> fields, RecordDiscovery.Group group, Set<String> skip) {
        // A unit column describes the numbers. It never names the participant.
        if (has(group, "@key")) return "@key";
        for (var field : fields) {
            if (field.numeric() || field.vector() || field.key().equals("@key")) continue;
            if (skip.contains(field.key()) || field.periodLike()) continue;
            if (UNIT_WORDS.contains(normalized(field.key()))) continue;
            if (OWNER_WORDS.contains(normalized(field.key()))) return field.key();
        }
        var parents =
                fields.stream()
                        .filter(
                                f ->
                                        f.key().startsWith("^/")
                                                &&                                         !f.numeric()
                                                && !f.vector()
                                                && !f.periodLike()
                                                && !skip.contains(f.key())
                                                && !UNIT_WORDS.contains(normalized(f.key())))
                        .toList();
        if (parents.size() == 1) return parents.getFirst().key();
        var locals =
                fields.stream()
                        .filter(
                                f ->
                                        !f.key().startsWith("^/")
                                                && !f.key().equals("@key")
                                                && !f.numeric()
                                                && !f.vector()
                                                && !f.periodLike()
                                                && !skip.contains(f.key())
                                                && !UNIT_WORDS.contains(normalized(f.key())))
                        .toList();
        return locals.size() == 1 ? locals.getFirst().key() : "";
    }

    // ---- measures -------------------------------------------------------------------------

    private static boolean hasRealMeasure(
            List<RecordDiscovery.Field> fields, String owner, String period, String dimension) {
        return fields.stream()
                .anyMatch(
                        f ->
                                f.numeric()
                                        && !f.key().equals(owner)
                                        && !f.key().equals(period)
                                        && !f.key().equals(dimension)
                                        && !META_WORDS.contains(normalized(f.key())));
    }

    private static String unitField(List<RecordDiscovery.Field> fields) {
        var hits =
                fields.stream()
                        .filter(
                                f ->
                                        !f.numeric()
                                                && !f.vector()
                                                && UNIT_WORDS.contains(normalized(f.key())))
                        .toList();
        return hits.size() == 1 ? hits.getFirst().key() : "";
    }

    static String unitFromName(String key) {
        var tokens = split(leaf(key));
        for (int i = tokens.size() - 1; i >= 0; i--) {
            var unit = UNITS.get(tokens.get(i).toLowerCase(Locale.ROOT));
            if (unit != null) return unit;
        }
        return "";
    }

    private static boolean looksFractional(
            RecordDiscovery discovery, String groupPath, String fieldKey) {
        var rows = discovery.groups.get(groupPath);
        if (rows == null) return false;
        int samples = 0;
        boolean fractional = false;
        for (var row : rows) {
            var leaf = row.lookup(fieldKey);
            if (leaf == null) continue;
            var values = new ArrayList<JsonNode>();
            if (leaf.value().isArray()) leaf.value().forEach(values::add);
            else values.add(leaf.value());
            for (var value : values) {
                BigDecimal number = decimal(value.asText());
                if (number == null) continue;
                if (number.abs().compareTo(BigDecimal.ONE) > 0) return false;
                if (number.signum() != 0 && number.stripTrailingZeros().scale() > 0) fractional = true;
                if (++samples >= 40) break;
            }
            if (samples >= 40) break;
        }
        return samples > 0 && fractional;
    }

    private static BigDecimal decimal(String text) {
        try {
            return text == null ? null : new BigDecimal(text.trim());
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String title(JsonNode root, String collection) {
        var name = root.path("name");
        if (name.isTextual() && !name.textValue().isBlank() && name.textValue().length() <= 110)
            return name.textValue().strip().replaceAll("\\s+", " ");
        String last = leaf(collection).replace("{key}", "").replace("[]", "").replace("$", "");
        if (last.isBlank()) return "Reported values";
        return label(last) + " report";
    }

    private static boolean periodShaped(String key) {
        String text = leaf(key).strip();
        return text.matches(
                "(?i)(?:[1-9][0-9]{3}[-/_]?(?:Q[1-4]|(?:0[1-9]|1[0-2]))"
                        + "|Q[1-4][-_ ]?[1-9][0-9]{3}"
                        + "|(?:0[1-9]|1[0-2])[-/_][1-9][0-9]{3}"
                        + "|(?:19|20)[0-9]{2})");
    }

    private static String participantLabel(String owner) {
        if (owner.equals("@key")) return "each object key";
        if (owner.equals("@columns")) return "each column name";
        if (owner.equals("@row")) return "each record";
        if (owner.equals("@dataset")) return "the whole file";
        return "'" + leaf(owner) + "'";
    }

    private static String periodLabel(String period) {
        if (period.isEmpty()) return "one reported period";
        if (period.equals("@columns")) return "the column names as the period";
        if (period.equals("@key")) return "the object keys as the period";
        return "'" + leaf(period) + "' as the period";
    }

    // ---- words ----------------------------------------------------------------------------

    private static Set<String> skip(String... keys) {
        var set = new HashSet<String>();
        for (var key : keys) if (key != null && !key.isEmpty()) set.add(key);
        return set;
    }

    private static String normalized(String key) {
        return leaf(key).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private static String leaf(String key) {
        int slash = key.lastIndexOf('/');
        String text = slash >= 0 ? key.substring(slash + 1) : key;
        return text.replace("~1", "/").replace("~0", "~");
    }

    private static List<String> split(String text) {
        var parts = new ArrayList<String>();
        for (var piece : text.split("[^A-Za-z0-9]+")) {
            if (piece.isEmpty()) continue;
            var camel = piece.split("(?<=[a-z0-9])(?=[A-Z])");
            parts.addAll(List.of(camel));
        }
        return parts;
    }

    private static String label(String key) {
        var tokens = split(leaf(key));
        var words = new ArrayList<String>();
        for (int i = 0; i < tokens.size(); i++) {
            String token = tokens.get(i);
            // Keep short all-capital tokens such as MWh or EUR; lowercase the rest of a phrase.
            boolean acronym =
                    token.length() > 1
                            && token.substring(1).codePoints().anyMatch(Character::isUpperCase);
            String word = acronym ? token : token.toLowerCase(Locale.ROOT);
            words.add(i == 0 ? word.substring(0, 1).toUpperCase(Locale.ROOT) + word.substring(1) : word);
        }
        return words.isEmpty() ? "Reported value" : String.join(" ", words);
    }
}
