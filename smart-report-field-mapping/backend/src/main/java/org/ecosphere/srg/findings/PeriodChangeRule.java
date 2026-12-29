package org.ecosphere.srg.findings;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/** Rule 2: change between the first and last period for one participant and measure. */
final class PeriodChangeRule implements FindingRule {

    public String id() {
        return "period-change";
    }

    public int priority() {
        return 20;
    }

    public String description() {
        return "Change between the first and last period, absolute and as a percentage when defined.";
    }

    public Outcome apply(Context context) {
        var findings = new ArrayList<Finding>();
        var skipped = new ArrayList<String>();
        var format = context.format();
        for (var group : context.dataset().groups) {
            for (var participant : group.participants()) {
                if (participant.points().size() < 2) {
                    skipped.add(
                            participant.series().participantName()
                                    + " has a single period of "
                                    + group.label()
                                    + ", so no change can be shown.");
                    continue;
                }
                var first = participant.points().getFirst();
                var last = participant.points().getLast();
                if (first.period().equals(last.period())) continue;
                BigDecimal change = last.value().subtract(first.value());
                BigDecimal roundedChange = Dataset.Values.round(change);
                BigDecimal percentage = null;
                String undefined = null;
                if (first.value().signum() == 0) undefined = "the starting value is zero";
                else if (first.value().signum() * last.value().signum() < 0) undefined = "the sign changed";
                else if (first.value().signum() < 0) undefined = "the starting value is negative";
                // A positive figure that ends at zero fell by exactly 100%.
                else {
                    percentage =
                            Dataset.Values.round(
                                    change.multiply(BigDecimal.valueOf(100))
                                            .divide(first.value(), 10, Dataset.Values.ROUNDING));
                }

                // The distance between 5% and 8% is 3 percentage points, not 3%.
                boolean share = "%".equals(group.unit());
                String changeUnit = share ? "percentage points" : group.unit();
                String name = participant.series().participantName();
                String label = group.label();
                String sentence =
                        name
                                + "'s "
                                + label
                                + " moved from "
                                + Dataset.Values.text(first.value(), group.unit(), format)
                                + " in "
                                + first.period()
                                + " to "
                                + Dataset.Values.text(last.value(), group.unit(), format)
                                + " in "
                                + last.period()
                                + ", a change of "
                                + Dataset.Values.signedText(roundedChange, changeUnit, format)
                                + ".";
                if (percentage != null)
                    sentence +=
                            (share ? " Relative to the starting value, that is " : " The percentage change is ")
                                    + Dataset.Values.signed(percentage, format) + "%.";
                else sentence += " A percentage change is not shown because " + undefined + ".";

                var derived = new ArrayList<Finding.DerivedNumber>();
                derived.add(
                        new Finding.DerivedNumber(
                                roundedChange,
                                changeUnit,
                                formula(last.value(), first.value(), format, group.unit()),
                                List.of(evidence(participant, last), evidence(participant, first))));
                if (percentage != null)
                    derived.add(
                            new Finding.DerivedNumber(
                                    percentage,
                                    "%",
                                    "("
                                            + Dataset.Values.text(last.value(), group.unit(), format)
                                            + " − "
                                            + wrapped(first.value(), format, group.unit())
                                            + ") ÷ "
                                            + wrapped(first.value(), format, group.unit())
                                            + " × 100",
                                    List.of(evidence(participant, last), evidence(participant, first))));

                var parameters = new LinkedHashMap<String, String>();
                parameters.put("participant", name);
                parameters.put("measure", label);
                parameters.put("firstPeriod", first.period());
                parameters.put("lastPeriod", last.period());
                parameters.put("firstValue", Dataset.Values.number(first.value(), format));
                parameters.put("lastValue", Dataset.Values.number(last.value(), format));
                parameters.put("change", Dataset.Values.signed(roundedChange, format));
                parameters.put("unit", group.unit());
                parameters.put(
                        "percentage", percentage == null ? "" : Dataset.Values.signed(percentage, format));

                var notes = new ArrayList<String>();
                if (undefined != null) notes.add(undefined);

                findings.add(
                        new Finding(
                                "period-change:"
                                        + Dataset.slug(group.measureKey())
                                        + ":"
                                        + Dataset.slug(participant.series().participantId()),
                                id(),
                                priority(),
                                sentence,
                                "period-change.absolute",
                                parameters,
                                derived,
                                List.of(evidence(participant, first), evidence(participant, last)),
                                notes));
            }
        }
        return new Outcome(findings, skipped);
    }

    private static String wrapped(BigDecimal value, DecimalFormat format, String unit) {
        String text = Dataset.Values.text(value, unit, format);
        return value.signum() < 0 ? "(" + text + ")" : text;
    }

    private static String formula(
            BigDecimal last, BigDecimal first, DecimalFormat format, String unit) {
        return Dataset.Values.text(last, unit, format) + " − " + wrapped(first, format, unit);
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
