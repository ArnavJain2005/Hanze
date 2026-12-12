package org.ecosphere.srg.findings;

import java.util.List;

/**
 * Immutable input for the findings engine: the already-filtered report series, with exact
 * decimal text and the source location of every supplied figure.
 */
public record FindingInput(String locale, List<SeriesInput> series) {

    public FindingInput {
        series = List.copyOf(series);
    }

    /** How a measure may be combined with itself. */
    public enum Aggregation {
        ADDITIVE,
        NON_ADDITIVE,
        RATIO
    }

    public record SeriesInput(
            String participantId,
            String participantName,
            String measureKey,
            String measureLabel,
            String unit,
            Aggregation aggregation,
            List<PointInput> points) {

        public SeriesInput {
            points = List.copyOf(points);
        }
    }

    public record PointInput(
            String period, String value, String sourceElement, String sourceProperty, String sourcePointer) {}
}
