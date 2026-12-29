package org.ecosphere.srg;

import com.fasterxml.jackson.core.*;
import com.fasterxml.jackson.databind.*;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import static org.ecosphere.srg.Problem.require;

import java.math.BigDecimal;
import java.nio.*;
import java.nio.charset.*;
import java.util.*;

@Component
final class Inputs {
    final ObjectMapper mapper;

    /** The rate at which evaluations are compared, as a fraction. A business default. */
    final BigDecimal comparisonRate;

    Inputs(int depth) {
        this(depth, ReportingAdapter.COMPARISON_RATE);
    }

    @Autowired
    Inputs(
            @Value("${srg.max-depth:80}") int depth,
            @Value("${srg.comparison-rate:0.05}") BigDecimal comparisonRate) {
        this.comparisonRate = comparisonRate;
        var factory =
                JsonFactory.builder()
                        .streamReadConstraints(
                                StreamReadConstraints.builder()
                                        .maxNestingDepth(depth)
                                        .maxStringLength(16000)
                                        .maxNumberLength(64)
                                        .build())
                        .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                        .build();
        mapper =
                new ObjectMapper(factory)
                        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                        .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    }

    static String utf8(byte[] bytes) {
        try {
            String text =
                    StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            return text.startsWith("\uFEFF") ? text.substring(1) : text;
        } catch (CharacterCodingException ex) {
            throw Problem.input("Use a UTF-8 file.");
        }
    }

    JsonNode json(byte[] bytes) {
        try {
            var node = mapper.readTree(utf8(bytes));
            Problem.require(node != null && !node.isMissingNode(), "The JSON file is empty.");
            return node;
        } catch (JsonProcessingException e) {
            var loc = e.getLocation();
            throw Problem.input(
                    "Invalid JSON or parser limit exceeded"
                            + (loc == null
                                    ? "."
                                    : " at line "
                                            + loc.getLineNr()
                                            + ", column "
                                            + loc.getColumnNr()
                                            + "."));
        }
    }

    record Loaded(ModelAdapter adapter, AutoPlan plan) {}

    ModelAdapter model(byte[] bytes) {
        return loaded(bytes, null).adapter();
    }

    ModelAdapter model(byte[] bytes, String mapping) {
        return loaded(bytes, mapping).adapter();
    }

    Loaded loaded(byte[] bytes, String mapping) {
        return loaded(bytes, mapping, null);
    }

    /** A ZIP holds several results: entry names the one to report, the others allow comparison. */
    Loaded loaded(byte[] bytes, String mapping, String entry) {
        if (ResultArchive.isZip(bytes))
            return new Loaded(ResultArchive.read(bytes, this).adapter(entry, this), null);
        require(entry == null || entry.isBlank(), "Choose a result only when you upload a ZIP.");
        var n = json(bytes);
        if (n.path("reporting").isObject()) return new Loaded(
                    new ReportingAdapter(n, ReportingAdapter.Context.alone(comparisonRate)), null);
        require(
                !(n.path("reports").isArray() && n.has("reportVersion")),
                "This is only the list of results. Upload the whole ZIP, or one of the files it"
                        + " names.");
        if ("srg-series/1".equals(n.path("schema").textValue()))
            return new Loaded(new SeriesAdapter(n), null);
        if ("srg-mock-e3value/0.1".equals(n.path("schema").textValue()))
            return new Loaded(new VppAdapter(n), null);
        if (!n.has("schema") && HvacAdapter.MODEL.equals(n.path("@type").textValue()))
            return new Loaded(new HvacAdapter(n), null);
        if (mapping != null) {
            Problem.require(mapping.length() <= ReportLimits.MAPPING_CHARACTERS, "Mapping exceeds 20,000 characters.");
            return new Loaded(
                    new MappedAdapter(n, json(mapping.getBytes(StandardCharsets.UTF_8))), null);
        }
        // Unfamiliar file: read it by shape and values. A saved mapping still wins above.
        // A file that names one of the app's own formats must follow it.
        require(
                !n.path("schema").asText("").startsWith("srg-"),
                "This app cannot read that version of its own file format.");
        var discovery = new RecordDiscovery(n);
        var plan = AutoPlanner.plan(discovery, n);
        if (plan != null)
            try {
                return new Loaded(new MappedAdapter(n, plan.mapping(mapper)), plan);
            } catch (Problem unsuitable) {
                // The guess did not fit. A person can still choose the fields.
            }
        throw new Problem(
                422, "MAPPING_REQUIRED", "Review the fields in this JSON to create a report.");
    }

    static String str(JsonNode n, String key) {
        var x = n.path(key);
        Problem.require(
                x.isTextual()
                        && !x.textValue().isBlank()
                        && x.textValue().length() <= 240
                        && x.textValue()
                                .codePoints()
                                .allMatch(
                                        c ->
                                                c == 10
                                                        || c == 13
                                                        || c == 9
                                                        || (c >= 32
                                                                && c != 0xfffe
                                                                && c != 0xffff
                                                                && !(c >= 0xd800 && c <= 0xdfff))),
                "Expected short text in " + key + ".");
        return x.textValue().strip().replaceAll("\\s+", " ");
    }

    static String token(JsonNode n, String key) {
        String s = str(n, key);
        Problem.require(
                s.equals(n.get(key).textValue()) && s.matches("[A-Za-z0-9_][A-Za-z0-9._-]{0,79}"),
                "Invalid identifier in " + key + ".");
        return s;
    }

    static String formula(JsonNode n) {
        return n.path("formula").isNull() || !n.has("formula") ? "" : str(n, "formula");
    }

    static List<JsonNode> array(JsonNode n, String key, int max) {
        var a = n.path(key);
        Problem.require(a.isArray() && a.size() <= max, "Expected a bounded list in " + key + ".");
        var list = new ArrayList<JsonNode>();
        a.forEach(list::add);
        return list;
    }

    static boolean bool(JsonNode n, String key) {
        Problem.require(n.path(key).isBoolean(), "Expected true or false in " + key + ".");
        return n.get(key).booleanValue();
    }

    static BigDecimal number(JsonNode v, boolean string) {
        if (string)
            Problem.require(
                    v.isTextual() && v.asText().matches("-?(0|[1-9][0-9]{0,14})(\\.[0-9]{1,12})?"),
                    "Expected a decimal string in formula.value.");
        else
            Problem.require(
                    v.isNumber()
                            && (!v.isFloatingPointNumber()
                                    || v.isBigDecimal()
                                    || Double.isFinite(v.doubleValue())),
                    "Expected a JSON number in value.");
        var b = string ? new BigDecimal(v.textValue()) : v.decimalValue();
        Problem.require(
                b.precision() <= 28
                        && Math.abs((long) b.scale()) <= 20
                        && b.abs().compareTo(new BigDecimal("1e15")) < 0,
                "Number outside the supported range.");
        return b.stripTrailingZeros();
    }
}
