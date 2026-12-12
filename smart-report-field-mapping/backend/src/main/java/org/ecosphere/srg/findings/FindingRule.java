package org.ecosphere.srg.findings;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.List;
import java.util.Locale;

/** One rule. Pure: the same context always gives the same outcome. */
public interface FindingRule {

    String id();

    int priority();

    String description();

    Outcome apply(Context context);

    record Outcome(List<Finding> findings, List<String> skipped) {

        public Outcome {
            findings = List.copyOf(findings);
            skipped = List.copyOf(skipped);
        }

        static Outcome none(String reason) {
            return new Outcome(List.of(), List.of(reason));
        }
    }

    record Context(Dataset dataset, DecimalFormat format, String locale) {}
}
