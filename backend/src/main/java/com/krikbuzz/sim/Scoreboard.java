package com.krikbuzz.sim;

/** Pure scoreboard arithmetic: overs count legal balls only. */
public final class Scoreboard {
    private Scoreboard() {}

    /** 1 over 4 legal balls = "1.4"; 6 legal balls = "1.0". */
    public static String overs(int legalBalls) { return (legalBalls / 6) + "." + (legalBalls % 6); }

    /** Runs per over, 2 decimals; 0 before the first legal ball. */
    public static double runRate(int runs, int legalBalls) {
        if (legalBalls == 0) return 0.0;
        return Math.round(runs * 6.0 / legalBalls * 100.0) / 100.0;
    }
}
