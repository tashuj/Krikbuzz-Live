package com.krikbuzz.sim;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Static squads used by the ball simulator. Unknown teams get generic names. */
public final class Roster {
    private Roster() {}

    private static final Map<String, List<String>> LINEUPS = Map.of(
        "India", List.of("Rohit Sharma", "Shubman Gill", "Virat Kohli", "Rishabh Pant", "Hardik Pandya",
                "Ravindra Jadeja", "Axar Patel", "Kuldeep Yadav", "Jasprit Bumrah", "Mohammed Siraj", "Arshdeep Singh"),
        "Australia", List.of("Travis Head", "David Warner", "Steve Smith", "Mitchell Marsh", "Glenn Maxwell",
                "Josh Inglis", "Marcus Stoinis", "Pat Cummins", "Mitchell Starc", "Adam Zampa", "Josh Hazlewood"));

    private static final Map<String, List<String>> BOWLERS = Map.of(
        "India", List.of("Jasprit Bumrah", "Mohammed Siraj", "Arshdeep Singh", "Kuldeep Yadav", "Axar Patel", "Hardik Pandya"),
        "Australia", List.of("Pat Cummins", "Mitchell Starc", "Josh Hazlewood", "Adam Zampa", "Glenn Maxwell", "Marcus Stoinis"));

    public static List<String> batters(String team) {
        List<String> l = LINEUPS.get(team);
        if (l != null) return l;
        List<String> g = new ArrayList<>();
        for (int i = 1; i <= 11; i++) g.add(team + " Batter " + i);
        return g;
    }

    public static List<String> bowlers(String team) {
        List<String> l = BOWLERS.get(team);
        if (l != null) return l;
        List<String> g = new ArrayList<>();
        for (int i = 1; i <= 5; i++) g.add(team + " Bowler " + i);
        return g;
    }
}
