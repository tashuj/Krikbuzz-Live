package com.krikbuzz.sim;

import java.util.Optional;

/** Prediction buckets for runs in an over, with the 10 / 3 / 0 scoring rule. */
public enum Bucket {
    LOW("0-5"), MID("6-10"), HIGH("11+");

    public final String label;
    Bucket(String label) { this.label = label; }

    public static Bucket ofRuns(int runs) { return runs <= 5 ? LOW : runs <= 10 ? MID : HIGH; }

    public static Optional<Bucket> parse(String s) {
        if (s == null) return Optional.empty();
        for (Bucket b : values()) if (b.label.equals(s.trim())) return Optional.of(b);
        return Optional.empty();
    }

    /** 10 points for the right bucket, 3 for an adjacent one, otherwise 0. */
    public static int score(Bucket predicted, Bucket actual) {
        int d = Math.abs(predicted.ordinal() - actual.ordinal());
        return d == 0 ? 10 : d == 1 ? 3 : 0;
    }
}
