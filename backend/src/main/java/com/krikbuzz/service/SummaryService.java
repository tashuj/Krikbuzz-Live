package com.krikbuzz.service;

import com.krikbuzz.ai.AiService;
import com.krikbuzz.ai.NumberGuard;
import com.krikbuzz.domain.BallEntity;
import com.krikbuzz.domain.InningsSummaryEntity;
import com.krikbuzz.domain.MatchEntity;
import com.krikbuzz.repo.BallRepository;
import com.krikbuzz.repo.SummaryRepository;
import com.krikbuzz.sim.BallStats;
import com.krikbuzz.sim.Scoreboard;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

/** G2: innings summary with exactly 3 highlights. Highlights are computed; the LLM only polishes prose. */
@Service
public class SummaryService {
    private final BallRepository balls;
    private final SummaryRepository summaries;
    private final MatchService matches;
    private final AiService ai;

    public SummaryService(BallRepository balls, SummaryRepository summaries, MatchService matches, AiService ai) {
        this.balls = balls; this.summaries = summaries; this.matches = matches; this.ai = ai;
    }

    public Map<String, Object> generate(String matchId, int innings) {
        Optional<InningsSummaryEntity> existing = summaries.findByMatchIdAndInnings(matchId, innings);
        if (existing.isPresent()) return frame(existing.get());
        MatchEntity m = matches.require(matchId);
        List<BallEntity> list = balls.findByMatchIdAndInningsOrderBySeqAsc(matchId, innings);
        if (list.isEmpty()) throw new IllegalStateException("no balls for innings");
        BallEntity last = list.get(list.size() - 1);
        String team = innings % 2 == 1 ? m.teamA : m.teamB;

        List<String> hl = highlights(list);
        String facts = team + " finished on " + last.innRuns + "/" + last.innWickets + " in " + Scoreboard.overs(last.innLegal)
                + " overs, run rate " + Scoreboard.runRate(last.innRuns, last.innLegal) + ". " + String.join(" ", hl);
        String text = team + " finished on " + last.innRuns + "/" + last.innWickets + " in " + Scoreboard.overs(last.innLegal)
                + " overs at a run rate of " + Scoreboard.runRate(last.innRuns, last.innLegal) + ".";
        if (ai.llmAvailable()) {
            Optional<String> out = ai.ask("You write a two-sentence cricket innings summary. Use ONLY the facts given; "
                    + "never add a number that is not in the facts.", facts);
            if (out.isPresent() && NumberGuard.grounded(out.get(), facts)) text = out.get().replaceAll("\\s+", " ").trim();
        }
        InningsSummaryEntity e = new InningsSummaryEntity();
        e.matchId = matchId; e.innings = innings;
        e.summary = text.length() > 990 ? text.substring(0, 990) : text;
        e.highlights = String.join("\n", hl);
        try { summaries.saveAndFlush(e); }
        catch (org.springframework.dao.DataIntegrityViolationException dup) { return frame(summaries.findByMatchIdAndInnings(matchId, innings).orElseThrow()); }
        return frame(e);
    }

    /** Exactly three highlights, always grounded in the stored balls. */
    static List<String> highlights(List<BallEntity> list) {
        List<String> hl = new ArrayList<>();
        var bat = BallStats.batters(list).stream().sorted(BallStats.byRuns()).findFirst().orElseThrow();
        hl.add(bat.name() + " top-scored with " + bat.runs() + " off " + bat.balls() + " balls (" + BallStats.fours(bat.fours()) + ", " + BallStats.sixes(bat.sixes()) + ").");
        var bowl = BallStats.bowlers(list).stream().sorted(BallStats.byWickets().thenComparing(Comparator.comparingInt(BallStats.BowlerLine::legalBalls).reversed())).findFirst().orElseThrow();
        hl.add(bowl.name() + " bowled best: " + bowl.wickets() + " wicket" + (bowl.wickets() == 1 ? "" : "s") + " for " + bowl.runs() + " runs in " + bowl.overs() + " overs.");
        var overs = BallStats.overRuns(list).entrySet().stream().max(Map.Entry.comparingByValue()).orElseThrow();
        int fours = (int) list.stream().filter(b -> b.runsBat == 4).count(), sixes = (int) list.stream().filter(b -> b.runsBat == 6).count();
        hl.add("The most expensive over was over " + (overs.getKey() % 1000 + 1) + " with " + overs.getValue() + " runs; the innings had " + BallStats.fours(fours) + " and " + BallStats.sixes(sixes) + ".");
        return hl;
    }

    public Map<String, Object> frame(InningsSummaryEntity e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "summary"); m.put("matchId", e.matchId); m.put("innings", e.innings);
        m.put("summary", e.summary); m.put("highlights", List.of(e.highlights.split("\n")));
        return m;
    }

    public List<Map<String, Object>> recent(String matchId) {
        return summaries.findByMatchIdOrderByInningsDesc(matchId, PageRequest.of(0, 4)).stream().map(this::frame).toList();
    }
}
