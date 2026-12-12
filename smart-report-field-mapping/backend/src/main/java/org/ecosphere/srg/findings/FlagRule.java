package org.ecosphere.srg.findings;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/** Rule 5: which participants report a negative or a zero value, and in which periods. */
final class FlagRule implements FindingRule {

    public String id() {
        return "flag";
    }

    public int priority() {
        return 30;
    }

    public String description() {
        return "Negative and zero values, with their periods.";
    }

    public Outcome apply(Context context) {
        var findings = new ArrayList<Finding>();
        var format = context.format();
        for (var group : context.dataset().groups) {
            for (var participant : group.participants()) {
                var negative = new ArrayList<Dataset.Point>();
                var zero = new ArrayList<Dataset.Point>();
                for (var point : participant.points()) {
                    if (point.value().signum() < 0) negative.add(point);
                    else if (point.value().signum() == 0) zero.add(point);
                }
                if (!negative.isEmpty()) findings.add(negative(group, participant, negative, format));
                if (!zero.isEmpty()) findings.add(zero(group, participant, zero, format));
            }
        }
        return new Outcome(findings, List.of());
    }

    private Finding negative(
            Dataset.Group group,
            Dataset.Participant participant,
            List<Dataset.Point> points,
            DecimalFormat format) {
        String name = participant.series().participantName();
        String count = points.size() == 1 ? "1 period" : points.size() + " periods";
        var parts = new ArrayList<String>();
        for (var point : points)
            parts.add(
                    point.period()
                            + " ("
                            + Dataset.Values.text(point.value(), group.unit(), format)
                            + ")");
        String sentence =
                name
                        + " reports a negative "
                        + group.label()
                        + " in "
                        + count
                        + ": "
                        + String.join(", ", parts)
                        + ".";
        var parameters = new LinkedHashMap<String, String>();
        parameters.put("participant", name);
        parameters.put("measure", group.label());
        parameters.put("periods", count);
        parameters.put("values", String.join(", ", parts));
        parameters.put("unit", group.unit());
        var derived =
                new Finding.DerivedNumber(
                        BigDecimal.valueOf(points.size()),
                        "",
                        "count of periods where " + name + " reports a negative " + group.label(),
                        points.stream().map(p -> evidence(participant, p)).toList());
        return new Finding(
                "flag-negative:"
                        + Dataset.slug(group.measureKey())
                        + ":"
                        + Dataset.slug(participant.series().participantId()),
                id(),
                priority(),
                sentence,
                "flag.negative",
                parameters,
                List.of(derived),
                points.stream().map(p -> evidence(participant, p)).toList(),
                List.of());
    }

    private Finding zero(
            Dataset.Group group,
            Dataset.Participant participant,
            List<Dataset.Point> points,
            DecimalFormat format) {
        String name = participant.series().participantName();
        String count = points.size() == 1 ? "1 period" : points.size() + " periods";
        var parts = new ArrayList<String>();
        for (var point : points) parts.add(point.period());
        String sentence =
                name
                        + " reports "
                        + group.label()
                        + " as zero in "
                        + count
                        + ": "
                        + String.join(", ", parts)
                        + ".";
        var parameters = new LinkedHashMap<String, String>();
        parameters.put("participant", name);
        parameters.put("measure", group.label());
        parameters.put("periods", count);
        parameters.put("periodList", String.join(", ", parts));
        var derived =
                new Finding.DerivedNumber(
                        BigDecimal.valueOf(points.size()),
                        "",
                        "count of periods where " + name + " reports zero " + group.label(),
                        points.stream().map(p -> evidence(participant, p)).toList());
        return new Finding(
                "flag-zero:"
                        + Dataset.slug(group.measureKey())
                        + ":"
                        + Dataset.slug(participant.series().participantId()),
                id(),
                priority(),
                sentence,
                "flag.zero",
                parameters,
                List.of(derived),
                points.stream().map(p -> evidence(participant, p)).toList(),
                List.of());
    }

    private static Finding.Evidence evidence(Dataset.Participant participant, Dataset.Point point) {
        var series = participant.series();
        return new Finding.Evidence(
                series.participantId(),
                series.participantName(),
                series.measureKey(),
                point.period(),
                point.in().sourceProperty(),
                point.in().sourcePointer());
    }
}
