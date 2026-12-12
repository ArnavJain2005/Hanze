package org.ecosphere.srg;

import static org.ecosphere.srg.Problem.require;

import java.util.*;
import java.util.regex.*;

/** Only this compiler emits FreeMarker directives. User text is always passed as escaped data. */
record ReportTemplate(
        String program, List<String> literals, List<String> blocks, Set<String> measures) {
    private static final Pattern BLOCK = Pattern.compile("\\{\\{> ([a-z]+)\\}\\}");
    private static final Pattern VAR = Pattern.compile("\\$\\{(modelName|currency|period)\\}");

    static ReportTemplate parse(String text, Set<String> available) {
        var code = new StringBuilder("<#include 'start.ftlh'>\n");
        var literals = new ArrayList<String>();
        var blocks = new LinkedHashSet<String>();
        var measures = new LinkedHashSet<String>();
        int lineNo = 0, headings = 0;
        for (String line : text.lines().toList()) {
            lineNo++;
            line = line.strip();
            String loc = " at template line " + lineNo + ".";
            require(lineNo <= 120 && line.length() <= 480, "Template too long" + loc);
            if (line.isEmpty()) continue;
            if (line.startsWith("!metric ")) {
                require(
                        measures.add(line.substring(8)) && measures.size() <= 60,
                        "Repeated or excessive metric selection" + loc);
                continue;
            }
            var b = BLOCK.matcher(line);
            if (b.matches()) {
                String name = b.group(1);
                require(
                        available.contains(name) || name.equals("actors"),
                        "Unknown block or required model field unavailable" + loc);
                require(blocks.add(name), "Include each block once" + loc);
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
        code.append("<#include 'end.ftlh'>");
        return new ReportTemplate(
                code.toString(), List.copyOf(literals), List.copyOf(blocks), Set.copyOf(measures));
    }

    private static void literal(String s, StringBuilder code, List<String> literals, String loc) {
        if (s.isEmpty()) return;
        require(
                !s.matches("(?s).*[<>{}].*")
                        && !s.contains("[#")
                        && !s.contains("[@")
                        && !s.contains("[=")
                        && s.codePoints()
                                .allMatch(
                                        c ->
                                                c >= 32
                                                        && c != 0xfffe
                                                        && c != 0xffff
                                                        && !(c >= 0xd800 && c <= 0xdfff)),
                "Use plain text, a supported field, or a named block" + loc);
        code.append("${literals[").append(literals.size()).append("]}");
        literals.add(s);
    }
}
