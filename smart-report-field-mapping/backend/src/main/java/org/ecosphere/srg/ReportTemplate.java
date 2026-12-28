package org.ecosphere.srg;

import static org.ecosphere.srg.Problem.require;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import java.util.*;
import java.util.regex.*;

/**
 * Only this compiler emits FreeMarker directives. User text is always passed as escaped data.
 *
 * <p>Layout version 1 is the original grammar: a {@code # title}, plain text, {@code ##} headings,
 * {@code !metric} filters and {@code {{> block}}} sections. Its reports receive the recommended
 * visualizations automatically, before the Sources appendix.
 *
 * <p>Layout version 2 starts with {@code !layout 2}. It may declare visualizations with {@code
 * !visual <id> <json settings>} and place each one exactly once with {@code {{> visual <id>}}}.
 * Version 2 layouts show only the visualizations they place, at the place they are written.
 *
 * <p>Version 2 may also place single tables of a section with {@code {{> table <block> <key>}}}.
 * A section is placed whole or table by table, never both. Tables left out are not in the report.
 *
 * <p>One {@code !diagram {json}} line may hold an e3value diagram edited by the author. It replaces
 * the drawing of the diagram visualization, and nothing else in the report.
 */
record ReportTemplate(
        String program,
        List<String> literals,
        List<String> blocks,
        Set<String> measures,
        int version,
        List<VisualSpec> visuals,
        List<String> items,
        Map<String, List<String>> tables,
        E3Diagram diagram) {

    /** One visualization a version 2 layout asks for. Null lists mean "use the default". */
    record VisualSpec(
            String id,
            String type,
            String title,
            String caption,
            List<String> measures,
            List<String> participants,
            boolean confirmed) {
        VisualSpec {
            measures = measures == null ? null : List.copyOf(measures);
            participants = participants == null ? null : List.copyOf(participants);
        }
    }

    static final int MAX_VISUALS = ReportLimits.VISUALS;
    static final int MAX_TABLES = ReportLimits.SINGLE_TABLES;
    private static final Pattern BLOCK = Pattern.compile("\\{\\{> ([a-z]+)\\}\\}");
    private static final Pattern PLACE = Pattern.compile("\\{\\{> visual ([a-z][a-z0-9-]{0,23})\\}\\}");
    private static final Pattern TABLE =
            Pattern.compile("\\{\\{> table ([a-z]+) ([0-9a-f]{12})\\}\\}");
    private static final Pattern DECLARE =
            Pattern.compile("!visual ([a-z][a-z0-9-]{0,23}) (\\{.*\\})");
    private static final Pattern TYPE = Pattern.compile("[a-z][a-z-]{0,31}");
    private static final Pattern VAR = Pattern.compile("\\$\\{(modelName|currency|period)\\}");
    private static final Set<String> VISUAL_FIELDS =
            Set.of("type", "title", "caption", "measures", "participants", "confirmed");
    private static final ObjectMapper JSON =
            JsonMapper.builder()
                    .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                    .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .build();

    static ReportTemplate parse(String text, Set<String> available) {
        var lines = text.lines().toList();
        int version = 1;
        int firstLine = 0;
        while (firstLine < lines.size() && lines.get(firstLine).isBlank()) firstLine++;
        if (firstLine < lines.size() && lines.get(firstLine).strip().startsWith("!layout")) {
            require(
                    lines.get(firstLine).strip().equals("!layout 2"),
                    "Unsupported layout version at template line " + (firstLine + 1) + ".");
            version = 2;
        }

        E3Diagram diagram = null;
        // Pass 1: declarations, so a placement may come before or after its settings line.
        var declared = new LinkedHashMap<String, VisualSpec>();
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).strip();
            String loc = " at template line " + (i + 1) + ".";
            if (line.startsWith("!diagram ")) {
                require(version == 2, "An edited diagram needs !layout 2 as the first line" + loc);
                require(diagram == null, "Include one edited diagram" + loc);
                diagram = diagram(line.substring(9), loc);
            }
            if (!line.startsWith("!visual ")) continue;
            require(version == 2, "Visualization settings need !layout 2 as the first line" + loc);
            require(line.length() <= ReportLimits.SETTINGS_CHARACTERS, "Visualization settings are too long" + loc);
            var m = DECLARE.matcher(line);
            require(m.matches(), "Write visualization settings as !visual name {settings}" + loc);
            require(!declared.containsKey(m.group(1)), "Declare each visualization once" + loc);
            declared.put(m.group(1), visual(m.group(1), m.group(2), loc));
            require(declared.size() <= MAX_VISUALS, "Use at most " + MAX_VISUALS + " visualizations" + loc);
        }

        var code = new StringBuilder("<#include 'start.ftlh'>\n");
        var literals = new ArrayList<String>();
        var blocks = new LinkedHashSet<String>();
        var measures = new LinkedHashSet<String>();
        var placed = new LinkedHashSet<String>();
        var items = new ArrayList<String>();
        var tables = new LinkedHashMap<String, List<String>>();
        int tableCount = 0;
        int lineNo = 0, headings = 0;
        for (String line : lines) {
            lineNo++;
            line = line.strip();
            String loc = " at template line " + lineNo + ".";
            require(
                    lineNo <= ReportLimits.LAYOUT_LINES
                            && (line.length() <= ReportLimits.LINE_CHARACTERS || settings(line)),
                    "Template too long" + loc);
            if (line.isEmpty() || settings(line)) continue;
            if (version == 2 && line.equals("!layout 2") && lineNo == firstLine + 1) continue;
            if (line.startsWith("!metric ")) {
                require(
                        measures.add(line.substring(8)) && measures.size() <= ReportLimits.MEASURES,
                        "Repeated or excessive metric selection" + loc);
                continue;
            }
            var p = PLACE.matcher(line);
            if (p.matches()) {
                require(version == 2, "Placing a visualization needs !layout 2 as the first line" + loc);
                String id = p.group(1);
                require(declared.containsKey(id), "This visualization has no !visual settings" + loc);
                require(placed.add(id), "Place each visualization once" + loc);
                items.add("visual:" + id);
                code.append("<#assign vis=visuals[\"")
                        .append(id)
                        .append("\"]><#include 'visual.ftlh'>\n");
                continue;
            }
            var t = TABLE.matcher(line);
            if (t.matches()) {
                require(version == 2, "Placing one table needs !layout 2 as the first line" + loc);
                String name = t.group(1), key = t.group(2);
                require(
                        available.contains(name),
                        "Unknown block or required model field unavailable" + loc);
                require(
                        tables.containsKey(name) || !blocks.contains(name),
                        "Place a section whole or table by table, not both" + loc);
                var keys = tables.computeIfAbsent(name, k -> new ArrayList<>());
                require(!keys.contains(key), "Place each table once" + loc);
                require(++tableCount <= MAX_TABLES, "Use at most " + MAX_TABLES + " single tables" + loc);
                keys.add(key);
                blocks.add(name);
                items.add("table:" + name + "/" + key);
                String id = name + "-" + key;
                code.append("<#assign blockKey=\"")
                        .append(id)
                        .append("\"><#assign tables=singles[\"")
                        .append(id)
                        .append("\"]><#include 'table.ftlh'>\n");
                continue;
            }
            var b = BLOCK.matcher(line);
            if (b.matches()) {
                String name = b.group(1);
                require(
                        available.contains(name) || name.equals("actors"),
                        "Unknown block or required model field unavailable" + loc);
                require(
                        !tables.containsKey(name),
                        "Place a section whole or table by table, not both" + loc);
                require(blocks.add(name), "Include each block once" + loc);
                items.add(name);
                if (name.equals("actors")) code.append("<#include 'actors.ftlh'>\n");
                else
                    code.append("<#assign blockKey=\"")
                            .append(name)
                            .append("\"><#assign tables=blocks.")
                            .append(name)
                            .append("><#include 'table.ftlh'>\n");
                continue;
            }
            String tag = "p";
            if (line.startsWith("## ")) {
                tag = "h2";
                line = line.substring(3);
            } else if (line.startsWith("# ")) {
                tag = "h1";
                headings++;
                line = line.substring(2);
            }
            code.append("<").append(tag).append(">");
            var m = VAR.matcher(line);
            int start = 0;
            while (m.find()) {
                literal(line.substring(start, m.start()), code, literals, loc);
                code.append("${").append(m.group(1)).append("}");
                start = m.end();
            }
            literal(line.substring(start), code, literals, loc);
            code.append("</").append(tag).append(">\n");
        }
        require(
                headings == 1 && !blocks.isEmpty(),
                "Template needs exactly one # title and at least one named block.");
        require(
                measures.isEmpty() || blocks.contains("metrics"),
                "Metric selection needs a metrics block.");
        require(
                placed.size() == declared.size(),
                "Every visualization with !visual settings must be placed with {{> visual name}}.");
        require(
                diagram == null
                        || declared.values().stream().anyMatch(v -> v.type().equals("diagram")),
                "An edited diagram needs a diagram visualization in the layout.");
        tables.replaceAll((k, keys) -> List.copyOf(keys));
        code.append("<#include 'end.ftlh'>");
        return new ReportTemplate(
                code.toString(),
                List.copyOf(literals),
                List.copyOf(blocks),
                Set.copyOf(measures),
                version,
                List.copyOf(declared.values()),
                List.copyOf(items),
                Collections.unmodifiableMap(tables),
                diagram);
    }

    private static boolean settings(String line) {
        return line.startsWith("!visual ") || line.startsWith("!diagram ");
    }

    private static E3Diagram diagram(String json, String loc) {
        require(
                json.length() <= E3Diagram.MAX_JSON,
                "This e3value diagram is too large to store in a layout" + loc);
        try {
            return E3Diagram.parse(JSON.readTree(json));
        } catch (JsonProcessingException e) {
            throw Problem.input("The edited diagram must be valid JSON" + loc);
        }
    }

    private static VisualSpec visual(String id, String json, String loc) {
        JsonNode n;
        try {
            n = JSON.readTree(json);
        } catch (Exception e) {
            throw Problem.input("Visualization settings must be valid JSON" + loc);
        }
        require(n != null && n.isObject(), "Visualization settings must be a JSON object" + loc);
        n.fieldNames()
                .forEachRemaining(
                        f -> require(VISUAL_FIELDS.contains(f), "Unsupported visualization setting" + loc));
        var type = n.get("type");
        require(
                type != null && type.isTextual() && TYPE.matcher(type.textValue()).matches(),
                "Name a visualization type" + loc);
        require(Visuals.TYPES.contains(type.textValue()), "Unknown visualization type" + loc);
        require(
                !n.has("confirmed") || n.get("confirmed").isBoolean(),
                "Write true or false for confirmed" + loc);
        return new VisualSpec(
                id,
                type.textValue(),
                plain(n.get("title"), ReportLimits.TITLE_CHARACTERS, "title", loc),
                plain(n.get("caption"), ReportLimits.CAPTION_CHARACTERS, "caption", loc),
                keys(n.get("measures"), ReportLimits.CHART_MEASURES, "measures", loc),
                keys(n.get("participants"), ReportLimits.PARTICIPANTS, "participants", loc),
                n.path("confirmed").booleanValue());
    }

    private static String plain(JsonNode n, int max, String field, String loc) {
        if (n == null || n.isNull()) return "";
        require(n.isTextual(), "Visualization " + field + " must be text" + loc);
        String s = n.textValue().strip();
        require(s.length() <= max, "Visualization " + field + " is too long" + loc);
        require(isPlain(s), "Use plain text in the visualization " + field + loc);
        return s;
    }

    private static List<String> keys(JsonNode n, int max, String field, String loc) {
        if (n == null || n.isNull()) return null;
        require(n.isArray() && n.size() >= 1 && n.size() <= max, "Check the visualization " + field + loc);
        var out = new LinkedHashSet<String>();
        for (var v : n) {
            require(
                    v.isTextual() && !v.textValue().isEmpty() && v.textValue().length() <= ReportLimits.KEY_CHARACTERS,
                    "Check the visualization " + field + loc);
            require(out.add(v.textValue()), "Repeated entry in the visualization " + field + loc);
        }
        return List.copyOf(out);
    }

    static boolean isPlain(String s) {
        return !s.matches("(?s).*[<>{}].*")
                && !s.contains("[#")
                && !s.contains("[@")
                && !s.contains("[=")
                && s.codePoints()
                        .allMatch(
                                c ->
                                        c >= 32
                                                && c != 0xfffe
                                                && c != 0xffff
                                                && !(c >= 0xd800 && c <= 0xdfff));
    }

    private static void literal(String s, StringBuilder code, List<String> literals, String loc) {
        if (s.isEmpty()) return;
        require(isPlain(s), "Use plain text, a supported field, or a named block" + loc);
        code.append("${literals[").append(literals.size()).append("]}");
        literals.add(s);
    }
}
