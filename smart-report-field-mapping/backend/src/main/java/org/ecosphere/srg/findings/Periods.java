package org.ecosphere.srg.findings;

import java.util.Collection;
import java.util.Comparator;
import java.util.regex.Pattern;

/**
 * Order of period labels. Labels that are all years, quarters, months or days sort by date. Any
 * other labels, such as contract periods with names, keep the order in which the file gives them.
 */
final class Periods {
    private static final Pattern YEAR_FIRST =
            Pattern.compile("([1-9][0-9]{3})(?:[-/ ]?(?:(Q)([1-4])|(0[1-9]|1[0-2])(?:[-/](0[1-9]|[12][0-9]|3[01]))?))?");
    private static final Pattern QUARTER_FIRST = Pattern.compile("Q([1-4])[- ]?([1-9][0-9]{3})");
    private static final Pattern MONTH_FIRST = Pattern.compile("(0[1-9]|1[0-2])[-/]([1-9][0-9]{3})");

    private Periods() {}

    /** Meant for a stable sort: it answers "equal" when the labels cannot be dated alike. */
    static Comparator<String> order(Collection<String> labels) {
        int kind = -1;
        for (String label : labels) {
            var at = date(label);
            if (at == null || kind >= 0 && at[0] != kind) return (a, b) -> 0;
            kind = at[0];
        }
        return Comparator.comparingInt(label -> date(label)[1]);
    }

    /** What the label counts in, and a number that grows with time. */
    private static int[] date(String text) {
        String label = text.strip().toUpperCase(java.util.Locale.ROOT);
        var m = YEAR_FIRST.matcher(label);
        if (m.matches()) {
            int year = Integer.parseInt(m.group(1)) * 10_000;
            if (m.group(2) != null) return new int[] {1, year + Integer.parseInt(m.group(3))};
            if (m.group(4) == null) return new int[] {0, year};
            int month = Integer.parseInt(m.group(4)) * 100;
            return m.group(5) == null
                    ? new int[] {2, year + month}
                    : new int[] {3, year + month + Integer.parseInt(m.group(5))};
        }
        m = QUARTER_FIRST.matcher(label);
        if (m.matches())
            return new int[] {1, Integer.parseInt(m.group(2)) * 10_000 + Integer.parseInt(m.group(1))};
        m = MONTH_FIRST.matcher(label);
        if (m.matches())
            return new int[] {
                2, Integer.parseInt(m.group(2)) * 10_000 + Integer.parseInt(m.group(1)) * 100
            };
        return null;
    }
}
