package org.ecosphere.srg.findings;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * Suggest findings for one already-filtered report view. Deterministic: fixed rules, fixed order,
 * fixed wording. Never sees a participant that is not in the input.
 */
public final class FindingsEngine {

    private static final List<FindingRule> RULES =
            List.of(new ExtremeRule(), new PeriodChangeRule(), new FlagRule(), new CompletenessRule());

    private FindingsEngine() {}

    public static FindingSet suggest(FindingInput input) {
        return suggest(input, Limits.defaults());
    }

    public static FindingSet suggest(FindingInput input, Limits limits) {
        long start = System.nanoTime();
        int observations =
                input.series().stream().mapToInt(s -> s.points().size()).sum();
        int groupCount = input.series().stream().filter(s -> !s.points().isEmpty()).mapToInt(s -> 1).sum();
        if (observations > limits.maxObservations() || groupCount > 5_000)
            return new FindingSet(
                    List.of(),
                    List.of(
                            new FindingSet.SkippedRule(
                                    "engine",
                                    "This report has too many values to analyse. Reduce the participants or measures.")),
                    false,
                    RULES.size());
        if (input.series().stream().anyMatch(s -> s.participantName() == null || s.participantId() == null))
            return new FindingSet(
                    List.of(),
                    List.of(new FindingSet.SkippedRule("engine", "A participant has no name in the report view.")),
                    false,
                    RULES.size());

        var dataset = Dataset.of(input);
        var context = new FindingRule.Context(dataset, Dataset.Values.format(input.locale()), input.locale());
        var findings = new ArrayList<Finding>();
        var skipped = new ArrayList<FindingSet.SkippedRule>();
        boolean truncated = false;
        var ids = new LinkedHashMap<String, Integer>();

        for (var rule : RULES) {
            if (findings.size() >= limits.maxFindings()) {
                truncated = true;
                skipped.add(
                        new FindingSet.SkippedRule(
                                rule.id(),
                                "Not run: the list already holds the maximum of "
                                        + limits.maxFindings()
                                        + " highlights."));
                continue;
            }
            if (millisSince(start) > limits.maxMillis()) {
                truncated = true;
                skipped.add(
                        new FindingSet.SkippedRule(
                                rule.id(), "Not run: the analysis took longer than " + limits.maxMillis() + " ms."));
                continue;
            }
            var outcome = rule.apply(context);
            for (var finding : outcome.findings()) {
                if (findings.size() >= limits.maxFindings()) {
                    truncated = true;
                    break;
                }
                String id = finding.id();
                int seen = ids.merge(id, 1, Integer::sum);
                if (seen > 1) { // stable and unique: rule, subject, then occurrence
                    id = id + "-" + seen;
                    finding =
                            new Finding(
                                    id,
                                    finding.ruleId(),
                                    finding.priority(),
                                    finding.sentence(),
                                    finding.sentenceTemplateId(),
                                    finding.parameters(),
                                    finding.derivedNumbers(),
                                    finding.evidence(),
                                    finding.qualityNotes());
                    ids.put(id, 1);
                }
                findings.add(finding);
            }
            for (String reason : outcome.skipped()) skipped.add(new FindingSet.SkippedRule(rule.id(), reason));
        }

        var ordered = new ArrayList<>(findings);
        ordered.sort((a, b) -> Integer.compare(a.priority(), b.priority()));
        return new FindingSet(ordered, skipped, truncated, RULES.size());
    }

    private static long millisSince(long start) {
        return (System.nanoTime() - start) / 1_000_000L;
    }
}
