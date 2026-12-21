package com.krikbuzz.sim;

/** One delivery as decided by the simulator (or a test), before it becomes a stored ball. */
public record Delivery(String batter, String bowler, int runsBat, int extras, String extraType,
                       boolean wicket, String wicketKind) {
    public boolean legal() { return extraType == null; }
    public int total() { return runsBat + extras; }
}
