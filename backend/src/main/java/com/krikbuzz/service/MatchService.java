package com.krikbuzz.service;

import com.krikbuzz.domain.BallEntity;
import com.krikbuzz.domain.MatchEntity;
import com.krikbuzz.repo.BallRepository;
import com.krikbuzz.repo.MatchRepository;
import com.krikbuzz.sim.Scoreboard;
import com.krikbuzz.web.ApiException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read side: live scorecards computed from stored balls (never cached state). */
@Service
public class MatchService {
    private final MatchRepository matches;
    private final BallRepository balls;

    public MatchService(MatchRepository matches, BallRepository balls) { this.matches = matches; this.balls = balls; }

    public MatchEntity require(String id) {
        return matches.findById(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "match_not_found", "No such match"));
    }

    /** First innings number of the round currently being played (rounds are 2 innings, loop forever). */
    public static int roundStart(Integer maxInnings) { return maxInnings == null ? 1 : ((maxInnings - 1) / 2) * 2 + 1; }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list() {
        return matches.findAll().stream().map(m -> scorecard(m)).toList();
    }

    @Transactional(readOnly = true)
    public Map<String, Object> scorecard(String id) { return scorecard(require(id)); }

    public Map<String, Object> scorecard(MatchEntity m) {
        Integer max = balls.maxInnings(m.id);
        int start = roundStart(max);
        Optional<BallEntity> last = balls.findFirstByMatchIdOrderBySeqDesc(m.id);
        List<Map<String, Object>> innings = new ArrayList<>();
        int[] totals = new int[3];
        Integer target = null;
        String status = last.isEmpty() ? "upcoming" : "live";
        String result = null;
        int firstRuns = 0;
        for (Object[] r : balls.inningsTotals(m.id, start)) {
            int no = ((Number) r[0]).intValue(), runs = ((Number) r[1]).intValue(), wk = ((Number) r[2]).intValue(), legal = ((Number) r[3]).intValue();
            boolean done = last.isPresent() && (no < last.get().innings || last.get().inningsEnd);
            String team = no % 2 == 1 ? m.teamA : m.teamB;
            Map<String, Object> i = new LinkedHashMap<>();
            i.put("innings", no); i.put("battingTeam", team); i.put("runs", runs); i.put("wickets", wk);
            i.put("overs", Scoreboard.overs(legal)); i.put("legalBalls", legal);
            i.put("runRate", Scoreboard.runRate(runs, legal)); i.put("completed", done);
            innings.add(i);
            if ((no - start) == 0) firstRuns = runs;
            totals = new int[]{runs, wk, legal};
            if ((no - start) == 1) {
                target = firstRuns + 1;
                if (done) {
                    status = "completed";
                    result = runs >= target ? m.teamB + " won by " + (10 - wk) + " wickets"
                            : runs == firstRuns ? "Match tied" : m.teamA + " won by " + (firstRuns - runs) + " runs";
                }
            }
        }
        if (innings.size() == 1 && (boolean) innings.get(0).get("completed")) target = firstRuns + 1;
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", m.id); out.put("title", m.title); out.put("teamA", m.teamA); out.put("teamB", m.teamB);
        out.put("oversLimit", m.oversLimit); out.put("status", status);
        out.put("round", (start + 1) / 2);
        out.put("lastSeq", last.map(b -> b.seq).orElse(0L));
        out.put("innings", innings);
        if (!innings.isEmpty()) out.put("current", innings.get(innings.size() - 1));
        if (target != null) out.put("target", target);
        if (result != null) out.put("result", result);
        return out;
    }
}
