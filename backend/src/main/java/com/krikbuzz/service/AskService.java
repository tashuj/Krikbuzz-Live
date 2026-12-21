package com.krikbuzz.service;

import com.krikbuzz.ai.AiService;
import com.krikbuzz.ai.NumberGuard;
import com.krikbuzz.domain.BallEntity;
import com.krikbuzz.domain.MatchEntity;
import com.krikbuzz.repo.BallRepository;
import com.krikbuzz.sim.BallStats;
import com.krikbuzz.sim.BallStats.BatterLine;
import com.krikbuzz.sim.BallStats.BowlerLine;
import com.krikbuzz.sim.Scoreboard;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * "Ask the match". Pipeline: refuse out-of-scope -> deterministic intent handlers over DB aggregates
 * (the answer text is built from stored numbers) -> only for unmatched questions, an LLM that sees ONLY a
 * facts sheet, whose output is discarded unless every number in it appears in that sheet.
 */
@Service
public class AskService {
    static final String REFUSAL = "I can only answer from this match's recorded balls (scores, batters, bowlers, boundaries, "
            + "extras, overs). I don't have that information, so I won't guess.";
    private static final Pattern OUT_OF_SCOPE = Pattern.compile(
        "\\b(will|would|going to|predict\\w*|forecast|chance|chances|probability|odds|should|weather|rain|pitch|salary|net worth|"
        + "born|age|career|yesterday|tomorrow|history|world cup|ipl|ranking|wife|girlfriend|injur\\w*|bet|price)\\b");

    private final MatchService matches;
    private final BallRepository balls;
    private final AiService ai;

    public AskService(MatchService matches, BallRepository balls, AiService ai) { this.matches = matches; this.balls = balls; this.ai = ai; }

    @Transactional(readOnly = true)
    public String answer(String matchId, String question) {
        MatchEntity m = matches.require(matchId);
        String q = question.toLowerCase(Locale.ROOT).replaceAll("[?!.,]", " ").replaceAll("\\s+", " ").trim();
        if (q.isEmpty() || OUT_OF_SCOPE.matcher(q).find()) return REFUSAL;
        Integer max = balls.maxInnings(matchId);
        if (max == null) return "No balls have been bowled in this match yet, so there is no data to answer from.";
        List<BallEntity> all = balls.findByMatchIdAndInningsGreaterThanEqualOrderBySeqAsc(matchId, MatchService.roundStart(max));

        Integer only = inningsFilter(q);
        List<BallEntity> scope = only == null ? all : all.stream().filter(b -> b.innings == MatchService.roundStart(max) + only - 1).toList();
        if (scope.isEmpty()) return "There is no data for that innings yet.";

        Optional<String> det = deterministic(m, q, all, scope);
        if (det.isPresent()) return det.get();

        // Unmatched wording: let the LLM try, but only against a facts sheet and with the number guard.
        if (ai.llmAvailable()) {
            String facts = factsSheet(m, all);
            Optional<String> out = ai.ask("You answer questions about ONE cricket match using ONLY the FACTS provided. "
                    + "If the facts do not contain the answer, reply exactly: UNKNOWN. Never invent or estimate numbers. "
                    + "Answer in at most two sentences.", "FACTS:\n" + facts + "\n\nQUESTION: " + question);
            if (out.isPresent() && !out.get().trim().toUpperCase().startsWith("UNKNOWN") && NumberGuard.grounded(out.get(), facts))
                return out.get().replaceAll("\\s+", " ").trim();
        }
        return REFUSAL;
    }

    private static Integer inningsFilter(String q) {
        if (q.matches(".*\\b(first|1st|1) innings\\b.*") || q.contains("innings 1")) return 1;
        if (q.matches(".*\\b(second|2nd|2) innings\\b.*") || q.contains("innings 2")) return 2;
        return null;
    }

    private Optional<String> deterministic(MatchEntity m, String q, List<BallEntity> all, List<BallEntity> scope) {
        BallEntity last = all.get(all.size() - 1);
        String where = scope == all ? "this match" : "that innings";

        // Named player questions ("how many runs did kohli score")
        Optional<String> named = namedPlayer(q, scope);
        if (named.isPresent()) return named;

        if (has(q, "top scorer", "highest scorer", "most runs", "leading run", "best batter", "best batsman", "top run", "scored the most", "top batter", "top batsman")) {
            List<BatterLine> l = BallStats.batters(scope).stream().sorted(BallStats.byRuns()).toList();
            BatterLine b = l.get(0);
            return Optional.of(b.name() + " is the top scorer in " + where + " with " + b.runs() + " off " + b.balls() + " balls ("
                    + BallStats.fours(b.fours()) + ", " + BallStats.sixes(b.sixes()) + ").");
        }
        if (has(q, "most wickets", "top bowler", "best bowler", "wicket taker", "wicket-taker", "took the most wickets", "leading wicket")) {
            List<BowlerLine> l = BallStats.bowlers(scope).stream().sorted(BallStats.byWickets()).toList();
            BowlerLine b = l.get(0);
            if (b.wickets() == 0) return Optional.of("No bowler has taken a wicket in " + where + " yet.");
            return Optional.of(b.name() + " leads the bowlers with " + b.wickets() + " wicket" + (b.wickets() == 1 ? "" : "s") + " for " + b.runs()
                    + " runs in " + b.overs() + " overs.");
        }
        if (has(q, "run rate", "rr", "scoring rate")) {
            return Optional.of(perInnings(m, scope, (team, i) -> team + ": run rate " + Scoreboard.runRate(i[0], i[2]) + " (" + i[0] + " runs in " + Scoreboard.overs(i[2]) + " overs)."));
        }
        if (has(q, "target", "need to win", "required", "chasing", "chase", "to win")) {
            return Optional.of(target(m, all));
        }
        if (has(q, "sixes", "six ")  || q.endsWith("six")) return Optional.of("There " + have(count(scope, 6)) + " been " + BallStats.sixes((int) count(scope, 6)) + " in " + where + ".");
        if (has(q, "fours")) return Optional.of("There " + have(count(scope, 4)) + " been " + BallStats.fours((int) count(scope, 4)) + " in " + where + ".");
        if (has(q, "boundar")) return Optional.of("There " + have(count(scope, 4) + count(scope, 6)) + " been " + BallStats.fours((int) count(scope, 4)) + " and " + BallStats.sixes((int) count(scope, 6)) + " in " + where + ".");
        if (has(q, "wide")) return Optional.of(scope.stream().filter(b -> "wide".equals(b.extraType)).count() + " wides have been bowled in " + where + ".");
        if (has(q, "no ball", "no-ball", "noball")) return Optional.of(scope.stream().filter(b -> "noball".equals(b.extraType)).count() + " no-balls have been bowled in " + where + ".");
        if (has(q, "extras")) return Optional.of("Extras in " + where + ": " + scope.stream().mapToInt(b -> b.extras).sum() + " runs.");
        if (has(q, "dot ball")) return Optional.of(scope.stream().filter(b -> b.legal && b.totalRuns() == 0).count() + " dot balls in " + where + ".");
        if (has(q, "last ball", "latest ball", "previous ball", "what just happened", "last delivery")) {
            return Optional.of("Last ball (over " + last.overNo + "." + last.ballInOver + "): " + last.bowler + " to " + last.batter + ", "
                    + (last.wicket ? "WICKET (" + last.wicketKind + ")" : last.totalRuns() + " run" + (last.totalRuns() == 1 ? "" : "s")
                    + (last.extraType != null ? " (" + last.extraType + ")" : "")) + ".");
        }
        if (has(q, "expensive over", "best over", "most runs in an over", "biggest over")) {
            var e = BallStats.overRuns(scope).entrySet().stream().max(Map.Entry.comparingByValue()).orElseThrow();
            return Optional.of("The highest-scoring over was over " + (e.getKey() % 1000 + 1) + " of innings " + (e.getKey() / 1000) + " with " + e.getValue() + " runs.");
        }
        if (has(q, "wicket", "wickets", "fallen", "dismissed", "out")) {
            return Optional.of(perInnings(m, scope, (team, i) -> team + ": " + i[1] + " wicket" + (i[1] == 1 ? "" : "s") + " down."));
        }
        if (has(q, "overs", "how many balls")) {
            return Optional.of(perInnings(m, scope, (team, i) -> team + ": " + Scoreboard.overs(i[2]) + " overs bowled."));
        }
        if (has(q, "who is batting", "batting now", "on strike", "at the crease", "who's batting")) {
            return Optional.of(last.inningsEnd ? "The innings has just ended." : "Last delivery was faced by " + last.batter + " (bowler " + last.bowler + ").");
        }
        if (has(q, "score", "total", "how many runs", "runs so far", "scoreboard", "status", "who is winning", "who's winning", "who is leading")) {
            return Optional.of(perInnings(m, scope, (team, i) -> team + ": " + i[0] + "/" + i[1] + " in " + Scoreboard.overs(i[2]) + " overs."));
        }
        return Optional.empty();
    }

    private Optional<String> namedPlayer(String q, List<BallEntity> scope) {
        Set<String> names = new LinkedHashSet<>();
        for (BallEntity b : scope) { names.add(b.batter); names.add(b.bowler); }
        for (String n : names) {
            for (String part : n.toLowerCase(Locale.ROOT).split(" ")) {
                if (part.length() < 3 || !Pattern.compile("\\b" + Pattern.quote(part) + "\\b").matcher(q).find()) continue;
                Optional<BatterLine> bl = BallStats.batters(scope).stream().filter(x -> x.name().equals(n))
                        .reduce((a, b) -> new BatterLine(a.innings(), a.name(), a.runs() + b.runs(), a.balls() + b.balls(), a.fours() + b.fours(), a.sixes() + b.sixes(), a.out() || b.out()));
                Optional<BowlerLine> wl = BallStats.bowlers(scope).stream().filter(x -> x.name().equals(n))
                        .reduce((a, b) -> new BowlerLine(a.innings(), a.name(), a.legalBalls() + b.legalBalls(), a.runs() + b.runs(), a.wickets() + b.wickets()));
                boolean askBowl = has(q, "wicket", "bowl", "economy", "conceded");
                if (askBowl && wl.isPresent()) {
                    BowlerLine w = wl.get();
                    return Optional.of(n + " has bowled " + w.overs() + " overs: " + w.wickets() + " wicket" + (w.wickets() == 1 ? "" : "s") + " for " + w.runs() + " runs.");
                }
                if (bl.isPresent()) {
                    BatterLine b = bl.get();
                    return Optional.of(n + " has " + b.runs() + " runs off " + b.balls() + " balls (" + BallStats.fours(b.fours()) + ", " + BallStats.sixes(b.sixes()) + ")" + (b.out() ? ", dismissed." : ", not out."));
                }
                if (wl.isPresent()) {
                    BowlerLine w = wl.get();
                    return Optional.of(n + " has bowled " + w.overs() + " overs: " + w.wickets() + " wicket" + (w.wickets() == 1 ? "" : "s") + " for " + w.runs() + " runs.");
                }
            }
        }
        return Optional.empty();
    }

    private String target(MatchEntity m, List<BallEntity> all) {
        int start = all.get(0).innings;
        List<BallEntity> first = all.stream().filter(b -> b.innings == start).toList();
        BallEntity f = first.get(first.size() - 1);
        if (!f.inningsEnd) return "The first innings is still in progress, so there is no target yet.";
        int target = f.innRuns + 1;
        List<BallEntity> second = all.stream().filter(b -> b.innings == start + 1).toList();
        if (second.isEmpty()) return m.teamB + " need " + target + " to win.";
        BallEntity s = second.get(second.size() - 1);
        if (s.inningsEnd) return m.teamB + " finished on " + s.innRuns + "/" + s.innWickets + " chasing " + target + ".";
        int balls = m.oversLimit * 6 - s.innLegal;
        return m.teamB + " need " + (target - s.innRuns) + " more runs from " + balls + " balls (target " + target + ").";
    }

    private interface Line { String fmt(String team, int[] runsWktsLegal); }

    private String perInnings(MatchEntity m, List<BallEntity> scope, Line fmt) {
        Map<Integer, int[]> t = new TreeMap<>();
        for (BallEntity b : scope) t.put(b.innings, new int[]{b.innRuns, b.innWickets, b.innLegal}); // last ball's snapshot wins
        return t.entrySet().stream().map(e -> fmt.fmt(e.getKey() % 2 == 1 ? m.teamA : m.teamB, e.getValue())).collect(Collectors.joining(" "));
    }

    private static String have(long n) { return n == 1 ? "has" : "have"; }

    private static long count(List<BallEntity> l, int runs) { return l.stream().filter(b -> b.runsBat == runs).count(); }

    private static boolean has(String q, String... keys) {
        for (String k : keys) if (k.endsWith(" ") ? (q + " ").contains(k) : q.contains(k)) return true;
        return false;
    }

    /** Compact fact sheet for the LLM fallback. Every figure the model may cite is in here. */
    String factsSheet(MatchEntity m, List<BallEntity> all) {
        StringBuilder sb = new StringBuilder();
        sb.append(m.teamA).append(" vs ").append(m.teamB).append(" (").append(m.oversLimit).append(" overs per side)\n");
        sb.append(perInnings(m, all, (team, i) -> team + ": " + i[0] + "/" + i[1] + " in " + Scoreboard.overs(i[2]) + " overs.")).append('\n');
        for (BatterLine b : BallStats.batters(all)) sb.append("Batter ").append(b.name()).append(": ").append(b.runs()).append(" off ").append(b.balls())
                .append(", ").append(BallStats.fours(b.fours())).append(", ").append(BallStats.sixes(b.sixes())).append("\n");
        for (BowlerLine b : BallStats.bowlers(all)) sb.append("Bowler ").append(b.name()).append(": ").append(b.wickets()).append("/").append(b.runs())
                .append(" in ").append(b.overs()).append(" overs\n");
        return sb.toString();
    }
}
