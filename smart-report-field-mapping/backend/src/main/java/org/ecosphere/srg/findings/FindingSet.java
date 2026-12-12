package org.ecosphere.srg.findings;

import java.util.List;

/** Result of one suggestion run: ordered findings, the rules that could not run, and limits hit. */
public record FindingSet(List<Finding> findings, List<SkippedRule> skipped, boolean truncated, int ruleCount) {

    public FindingSet {
        findings = List.copyOf(findings);
        skipped = List.copyOf(skipped);
    }

    public record SkippedRule(String ruleId, String reason) {}
}
