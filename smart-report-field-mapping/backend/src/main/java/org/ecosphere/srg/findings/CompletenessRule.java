package org.ecosphere.srg.findings;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;

/** Rule 7: periods or measures that are present for some selected participants and not others. */
final class CompletenessRule implements FindingRule {

    public String id() {
        return "completeness";
    }

    public int priority() {
        return 40;
    }

    public String description() {
        return "Data completeness for the selected participants.";
    }

    public Outcome apply(Context context) {
        var findings = new ArrayList<Finding>();
        var skipped = new LinkedHashSet<String>();
        var format = context.format();

        var everyParticipant = new LinkedHashMap<String, String>();
        for (var group : context.dataset().groups)
            for (var participant : group.participants())
                everyParticipant.putIfAbsent(
                        participant.series().participantId(), participant.series().participantName());
        if (everyParticipant.size() < 2) {
            skipped.add("Only one participant is selected, so completeness cannot be compared.");
            return new Outcome(findings, List.copyOf(skipped));
        }

        for (var group : context.dataset().groups) {
            var periods = group.periods();
            for (var participant : group.participants()) {
                var missing = new ArrayList<String>();
                for (String period : periods) {
                    if (group.at(participant, period) != null) continue;
                    int reported = 0;
                    for (var other : group.participants())
                        if (!other.series().participantId().equals(participant.series().participantId())
                                && group.at(other, period) != null)
                            reported++;
                    if (reported >= 2) missing.add(period);
                }
                if (missing.isEmpty()) continue;
                findings.add(missingPeriods(group, participant, missing));
            }

            var present = new LinkedHashSet<String>();
            for (var participant : group.participants()) present.add(participant.series().participantId());
            if (group.participants().size() < 2) continue;
            for (var entry : everyParticipant.entrySet()) {
                if (present.contains(entry.getKey())) continue;
                findings.add(missingMeasure(group, entry.getKey(), entry.getValue()));
            }
        }
        return new Outcome(findings, List.copyOf(skipped));
    }

    private Finding missingPeriods(
            Dataset.Group group, Dataset.Participant participant, List<String> missing) {
        String name = participant.series().participantName();
        String sentence;
        if (missing.size() == 1) {
            sentence = name + " has no " + group.label() + " value for " + missing.getFirst() + ".";
        } else {
            sentence =
                    name
                            + " has no "
                            + group.label()
                            + " value for "
                            + missing.size()
                            + " periods: "
                            + String.join(" and ", missing)
                            + ".";
        }
        var parameters = new LinkedHashMap<String, String>();
        parameters.put("participant", name);
        parameters.put("measure", group.label());
        parameters.put("periods", String.join(", ", missing));
        var derived =
                new Finding.DerivedNumber(
                        BigDecimal.valueOf(missing.size()),
                        "",
                        "count of periods where " + name + " has no " + group.label() + " value",
                        List.of());
        var evidence = new ArrayList<Finding.Evidence>();
        for (var other : group.participants()) {
            if (other.series().participantId().equals(participant.series().participantId())) continue;
            for (String period : missing) {
                var point = group.at(other, period);
                if (point == null) continue;
                evidence.add(
                        new Finding.Evidence(
                                other.series().participantId(),
                                other.series().participantName(),
                                other.series().measureKey(),
                                period,
                                point.in().sourceProperty(),
                                point.in().sourcePointer()));
            }
        }
        return new Finding(
                "completeness-missing-period:"
                        + Dataset.slug(group.measureKey())
                        + ":"
                        + Dataset.slug(participant.series().participantId()),
                id(),
                priority(),
                sentence,
                "completeness.missing-period",
                parameters,
                List.of(derived),
                evidence,
                List.of());
    }

    private Finding missingMeasure(Dataset.Group group, String participantId, String name) {
        var parameters = new LinkedHashMap<String, String>();
        parameters.put("participant", name);
        parameters.put("measure", group.label());
        return new Finding(
                "completeness-missing-measure:"
                        + Dataset.slug(group.measureKey())
                        + ":"
                        + Dataset.slug(participantId),
                id(),
                priority(),
                name + " has no " + group.label() + " values in this report.",
                "completeness.missing-measure",
                parameters,
                List.of(),
                List.of(),
                List.of());
    }
}
