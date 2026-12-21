package com.krikbuzz.sim;

import com.krikbuzz.domain.BallEntity;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Batting and bowling tables aggregated from stored balls: the single source for Ask and summaries. */
public final class BallStats {
    private BallStats() {}

    public record BatterLine(int innings, String name, int runs, int balls, int fours, int sixes, boolean out) {}
    public record BowlerLine(int innings, String name, int legalBalls, int runs, int wickets) {
        public String overs() { return Scoreboard.overs(legalBalls); }
    }

    public static List<BatterLine> batters(List<BallEntity> balls) {
        Map<String, int[]> m = new LinkedHashMap<>(); // runs, balls, 4s, 6s, out
        Map<String, Integer> inn = new LinkedHashMap<>();
        for (BallEntity b : balls) {
            String k = b.innings + "|" + b.batter;
            int[] a = m.computeIfAbsent(k, x -> new int[5]);
            inn.put(k, b.innings);
            a[0] += b.runsBat;
            if (!"wide".equals(b.extraType)) a[1]++;
            if (b.runsBat == 4) a[2]++;
            if (b.runsBat == 6) a[3]++;
            if (b.wicket) a[4] = 1;
        }
        List<BatterLine> out = new ArrayList<>();
        m.forEach((k, a) -> out.add(new BatterLine(inn.get(k), k.substring(k.indexOf('|') + 1), a[0], a[1], a[2], a[3], a[4] == 1)));
        return out;
    }

    public static List<BowlerLine> bowlers(List<BallEntity> balls) {
        Map<String, int[]> m = new LinkedHashMap<>(); // legal, runs, wickets
        Map<String, Integer> inn = new LinkedHashMap<>();
        for (BallEntity b : balls) {
            String k = b.innings + "|" + b.bowler;
            int[] a = m.computeIfAbsent(k, x -> new int[3]);
            inn.put(k, b.innings);
            if (b.legal) a[0]++;
            a[1] += b.totalRuns();
            if (b.wicket && !"run out".equals(b.wicketKind)) a[2]++;
        }
        List<BowlerLine> out = new ArrayList<>();
        m.forEach((k, a) -> out.add(new BowlerLine(inn.get(k), k.substring(k.indexOf('|') + 1), a[0], a[1], a[2])));
        return out;
    }

    public static String fours(int n) { return n + (n == 1 ? " four" : " fours"); }

    public static String sixes(int n) { return n + (n == 1 ? " six" : " sixes"); }

    public static Comparator<BatterLine> byRuns() {
        return Comparator.comparingInt(BatterLine::runs).reversed().thenComparingInt(BatterLine::balls);
    }

    public static Comparator<BowlerLine> byWickets() {
        return Comparator.comparingInt(BowlerLine::wickets).reversed().thenComparingInt(BowlerLine::runs);
    }

    /** Runs conceded in each (innings, over). Key = innings * 1000 + over. */
    public static Map<Integer, Integer> overRuns(List<BallEntity> balls) {
        Map<Integer, Integer> m = new LinkedHashMap<>();
        for (BallEntity b : balls) m.merge(b.innings * 1000 + b.overNo, b.totalRuns(), Integer::sum);
        return m;
    }
}
