package org.ecosphere.srg.findings;

/** Hard limits for one suggestion run. */
public record Limits(int maxFindings, long maxMillis, int maxObservations) {

    public static Limits defaults() {
        return new Limits(8, 2000, 2500);
    }

    public Limits {
        if (maxFindings < 1 || maxFindings > 24) throw new IllegalArgumentException("maxFindings out of range");
        if (maxMillis < 1 || maxMillis > 30_000) throw new IllegalArgumentException("maxMillis out of range");
        if (maxObservations < 1 || maxObservations > 2500) throw new IllegalArgumentException("maxObservations out of range");
    }
}
