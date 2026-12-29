package org.ecosphere.srg.findings;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** The filtered series grouped by measure and unit. Order follows the report. */
final class Dataset {

    record Point(String period, BigDecimal value, FindingInput.PointInput in) {}

    record Participant(FindingInput.SeriesInput series, List<Point> points) {}

    record Group(
            String key,
            String measureKey,
            String label,
            String unit,
            FindingInput.Aggregation aggregation,
            List<Participant> participants) {

        List<String> periods() {
            Set<String> seen = new LinkedHashSet<>();
            for (var p : participants) for (var point : p.points()) seen.add(point.period());
            var periods = new ArrayList<>(seen);
            periods.sort(Periods.order(periods));
            return List.copyOf(periods);
        }

        Point at(Participant participant, String period) {
            for (var point : participant.points()) if (point.period().equals(period)) return point;
            return null;
        }
    }

    final List<Group> groups;

    private Dataset(List<Group> groups) {
        this.groups = List.copyOf(groups);
    }

    static Dataset of(FindingInput input) {
        var order = new LinkedHashMap<String, List<Participant>>();
        var meta = new LinkedHashMap<String, Object[]>();
        for (var s : input.series()) {
            if (s.points().isEmpty()) continue;
            String key = s.measureKey() + "\u0000" + s.unit();
            var points = new ArrayList<Point>();
            for (var p : s.points()) {
                if (p.period() == null || p.period().isBlank() || p.period().length() > 120)
                    throw new IllegalArgumentException("A period label is missing or too long.");
                points.add(new Point(p.period(), decimal(p.value()), p));
            }
            points.sort(
                    java.util.Comparator.comparing(
                            Point::period, Periods.order(points.stream().map(Point::period).toList())));
            order.computeIfAbsent(key, k -> new ArrayList<>()).add(new Participant(s, List.copyOf(points)));
            meta.putIfAbsent(key, new Object[] {s.measureLabel(), s.unit(), s.aggregation()});
        }
        var groups = new ArrayList<Group>();
        order.forEach(
                (key, participants) -> {
                    var m = meta.get(key);
                    groups.add(
                            new Group(
                                    key,
                                    participants.getFirst().series().measureKey(),
                                    (String) m[0],
                                    (String) m[1],
                                    (FindingInput.Aggregation) m[2],
                                    List.copyOf(participants)));
                });
        return new Dataset(groups);
    }

    static BigDecimal decimal(String text) {
        try {
            return new BigDecimal(text.trim());
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("A report figure is not a plain decimal.");
        }
    }

    /** A stable ID part. Text in another script gets a digest, since its letters are dropped. */
    static String slug(String text) {
        String plain =
                text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
        if (text.codePoints().allMatch(c -> c < 128)) return plain;
        String digest = Integer.toHexString(text.hashCode());
        return plain.isEmpty() ? digest : plain + "-" + digest;
    }

    static final class Values {
        static final java.math.RoundingMode ROUNDING = java.math.RoundingMode.HALF_UP;
        static final int SCALE = 2;

        private Values() {}

        static DecimalFormat format(String locale) {
            if (!Set.of("en-GB", "de-DE").contains(locale))
                throw new IllegalArgumentException("Unsupported number format.");
            var format =
                    new DecimalFormat("#,##0.##", DecimalFormatSymbols.getInstance(Locale.forLanguageTag(locale)));
            format.setRoundingMode(ROUNDING);
            return format;
        }

        /** Two decimals, or two significant digits when that would turn a figure into zero. */
        static BigDecimal round(BigDecimal value) {
            var rounded = value.setScale(SCALE, ROUNDING);
            if (rounded.signum() == 0 && value.signum() != 0)
                rounded = value.round(new java.math.MathContext(2, ROUNDING));
            return rounded.stripTrailingZeros();
        }

        static String number(BigDecimal value, DecimalFormat format) {
            var rounded = round(value);
            if (rounded.scale() <= format.getMaximumFractionDigits()) return format.format(rounded);
            var precise = (DecimalFormat) format.clone();
            precise.setMaximumFractionDigits(rounded.scale());
            return precise.format(rounded);
        }

        static String text(BigDecimal value, String unit, DecimalFormat format) {
            String number = number(value, format);
            return unit == null || unit.isBlank() ? number : number + " " + unit;
        }

        static String signed(BigDecimal value, DecimalFormat format) {
            if (value.signum() == 0) return "0";
            String number = number(value.abs(), format);
            return (value.signum() < 0 ? "-" : "+") + number;
        }

        static String signedText(BigDecimal value, String unit, DecimalFormat format) {
            String number = signed(value, format);
            return unit == null || unit.isBlank() ? number : number + " " + unit;
        }
    }
}
