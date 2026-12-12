package org.ecosphere.srg.findings;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;

/** Rule 1: who reports the highest and the lowest value of a measure in a period. */
final class ExtremeRule implements FindingRule {

    public String id() {
        return "extreme";
    }

    public int priority() {
        return 10;
    }

    public String description() {
        return "Highest and lowest participant for a measure in a period.";
    }

    public Outcome apply(Context context) {
        var findings = new ArrayList<Finding>();
        var skipped = new ArrayList<String>();
        var format = context.format();
        for (var group : context.dataset().groups) {
            String period = latestSharedPeriod(group);
            if (period == null) {
                skipped.add("Only one participant reports " + group.label() + ".");
                continue;
            }
            var ranked = new ArrayList<Dataset.Participant>();
            for (var participant : group.participants())
                if (group.at(participant, period) != null) ranked.add(participant);
            if (ranked.size() < 2) {
                skipped.add("Only one participant reports " + group.label() + " in " + period + ".");
                continue;
            }
            ranked.sort(
                    Comparator.comparing(
                            (Dataset.Participant p) -> group.at(p, period).value(), Comparator.reverseOrder()));

            var high = ranked.get(0);
            var next = ranked.get(1);
            BigDecimal highValue = group.at(high, period).value();
            BigDecimal nextValue = group.at(next, period).value();
            if (highValue.compareTo(nextValue) == 0) {
                skipped.add(
                        "Several participants report the same highest "
                                + group.label()
                                + " in "
                                + period
                                + ".");
            } else {
                findings.add(high(group, period, high, highValue, next, nextValue, format));
            }

            var low = ranked.getLast();
            var above = ranked.get(ranked.size() - 2);
            BigDecimal lowValue = group.at(low, period).value();
            BigDecimal aboveValue = group.at(above, period).value();
            if (lowValue.compareTo(aboveValue) == 0) {
                skipped.add(
                        "Several participants report the same lowest "
                                + group.label()
                                + " in "
                                + period
                                + ".");
            } else {
                findings.add(low(group, period, low, lowValue, above, aboveValue, format));
            }
        }
        return new Outcome(findings, skipped);
    }

    private Finding high(
            Dataset.Group group,
            String period,
            Dataset.Participant top,
            BigDecimal value,
            Dataset.Participant second,
            BigDecimal secondValue,
            java.text.DecimalFormat format) {
        String topName = top.series().participantName();
        String secondName = second.series().participantName();
        String sentence =
                topName
                        + " reports the highest "
                        + group.label()
                        + " in "
                        + period
                        + " ("
                        + Dataset.Values.text(value, group.unit(), format)
                        + "), ahead of "
                        + secondName
                        + " ("
                        + Dataset.Values.text(secondValue, group.unit(), format)
                        + ").";
        var parameters = new LinkedHashMap<String, String>();
        parameters.put("participant", topName);
        parameters.put("secondParticipant", secondName);
        parameters.put("measure", group.label());
        parameters.put("period", period);
        parameters.put("value", Dataset.Values.number(value, format));
        parameters.put("secondValue", Dataset.Values.number(secondValue, format));
        parameters.put("unit", group.unit());
        return new Finding(
                "extreme-highest:" + Dataset.slug(group.measureKey()) + ":" + Dataset.slug(period),
                id(),
                priority(),
                sentence,
                "extreme.highest",
                parameters,
                List.of(),
                List.of(
                        evidence(top.series(), group.at(top, period)),
                        evidence(second.series(), group.at(second, period))),
                List.of());
    }

    private Finding low(
            Dataset.Group group,
            String period,
            Dataset.Participant bottom,
            BigDecimal value,
            Dataset.Participant above,
            BigDecimal aboveValue,
            java.text.DecimalFormat format) {
        String bottomName = bottom.series().participantName();
        String aboveName = above.series().participantName();
        String sentence =
                bottomName
                        + " reports the lowest "
                        + group.label()
                        + " in "
                        + period
                        + " ("
                        + Dataset.Values.text(value, group.unit(), format)
                        + "), behind "
                        + aboveName
                        + " ("
                        + Dataset.Values.text(aboveValue, group.unit(), format)
                        + ").";
        var parameters = new LinkedHashMap<String, String>();
        parameters.put("participant", bottomName);
        parameters.put("secondParticipant", aboveName);
        parameters.put("measure", group.label());
        parameters.put("period", period);
        parameters.put("value", Dataset.Values.number(value, format));
        parameters.put("secondValue", Dataset.Values.number(aboveValue, format));
        parameters.put("unit", group.unit());
        return new Finding(
                "extreme-lowest:" + Dataset.slug(group.measureKey()) + ":" + Dataset.slug(period),
                id(),
                priority(),
                sentence,
                "extreme.lowest",
                parameters,
                List.of(),
                List.of(
                        evidence(bottom.series(), group.at(bottom, period)),
                        evidence(above.series(), group.at(above, period))),
                List.of());
    }

    private static Finding.Evidence evidence(
            FindingInput.SeriesInput series, Dataset.Point point) {
        var in = point.in();
        return new Finding.Evidence(
                series.participantId(),
                series.participantName(),
                series.measureKey(),
                point.period(),
                in.sourceProperty(),
                in.sourcePointer());
    }

    static String latestSharedPeriod(Dataset.Group group) {
        var periods = group.periods();
        for (int i = periods.size() - 1; i >= 0; i--) {
            int count = 0;
            for (var participant : group.participants())
                if (group.at(participant, periods.get(i)) != null) count++;
            if (count >= 2) return periods.get(i);
        }
        return null;
    }
}
