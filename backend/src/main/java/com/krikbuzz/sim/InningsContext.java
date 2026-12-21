package com.krikbuzz.sim;

import java.util.List;

/** Everything a delivery chooser needs to know about the innings in progress. */
public record InningsContext(int innings, String battingTeam, String bowlingTeam, int oversLimit,
                             Integer target, InningsState state) {
    public List<String> lineup() { return Roster.batters(battingTeam); }

    public String striker() { return lineup().get(Math.min(state.striker, lineup().size() - 1)); }

    public String currentBowler() {
        List<String> b = Roster.bowlers(bowlingTeam);
        return b.get((state.legal / 6) % b.size());
    }

    /** Helper for building deterministic deliveries (used by tests and the admin API). */
    public Delivery delivery(int runsBat, String extraType, boolean wicket, String kind) {
        int extras = extraType == null ? 0 : 1;
        return new Delivery(striker(), currentBowler(), runsBat, extras, extraType, wicket, wicket ? kind : null);
    }
}
