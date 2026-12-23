package com.krikbuzz.service;

import com.krikbuzz.domain.BallEntity;
import com.krikbuzz.domain.MatchEntity;
import com.krikbuzz.domain.PredictionEntity;
import com.krikbuzz.repo.BallRepository;
import com.krikbuzz.repo.MatchRepository;
import com.krikbuzz.repo.PredictionRepository;
import com.krikbuzz.sim.*;
import com.krikbuzz.web.ApiException;
import com.krikbuzz.ws.Frames;
import com.krikbuzz.ws.MessageBus;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The write path for deliveries. One transaction per ball: lock the match row, rebuild innings state from
 * stored balls, assign the next seq, persist, score the over's predictions. Only AFTER the commit do we
 * publish to the bus, so a client can never see a ball that is not in the database.
 */
@Service
public class MatchEngine {
    public record BowlResult(BallEntity ball, boolean overScored, boolean inningsEnded) {}

    private final MatchRepository matches;
    private final BallRepository balls;
    private final PredictionRepository predictions;
    private final TransactionTemplate tx;
    private final BallGenerator generator;
    private final MessageBus bus;
    private final Frames frames;
    private final LeaderboardService leaderboard;
    private final AiJobs aiJobs;
    private final com.krikbuzz.push.PushJobs pushJobs;

    public MatchEngine(MatchRepository matches, BallRepository balls, PredictionRepository predictions,
                       TransactionTemplate tx, BallGenerator generator, MessageBus bus, Frames frames,
                       LeaderboardService leaderboard, AiJobs aiJobs, com.krikbuzz.push.PushJobs pushJobs) {
        this.matches = matches; this.balls = balls; this.predictions = predictions; this.tx = tx;
        this.generator = generator; this.bus = bus; this.frames = frames; this.leaderboard = leaderboard; this.aiJobs = aiJobs; this.pushJobs = pushJobs;
    }

    /** Bowl the next random delivery. */
    public BowlResult bowlNext(String matchId) { return bowl(matchId, generator::next); }

    /** Bowl a delivery chosen by the caller (tests, admin tooling). */
    public BowlResult bowl(String matchId, Function<InningsContext, Delivery> chooser) {
        BowlResult r = tx.execute(s -> append(matchId, chooser));
        // ---- after commit: nothing below can roll the ball back or delay its persistence ----
        bus.publish(matchId, frames.json(frames.ball(r.ball())));
        if (r.overScored()) bus.publish(matchId, frames.json(leaderboard.frame(matchId)));
        aiJobs.commentary(matchId, r.ball().seq);                    // async: never blocks the live feed
        if (r.ball().wicket) pushJobs.wicket(matchId, r.ball().seq);   // real Web Push, async
        if (r.inningsEnded()) aiJobs.summary(matchId, r.ball().innings);
        return r;
    }

    private BowlResult append(String matchId, Function<InningsContext, Delivery> chooser) {
        MatchEntity m = matches.lockForWrite(matchId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "match_not_found", "No such match"));
        Optional<BallEntity> last = balls.findFirstByMatchIdOrderBySeqDesc(matchId);
        int innings = last.map(b -> b.inningsEnd ? b.innings + 1 : b.innings).orElse(1);
        List<BallEntity> inn = last.isPresent() && last.get().innings == innings
                ? balls.findByMatchIdAndInningsOrderBySeqAsc(matchId, innings) : List.of();
        InningsState st = InningsState.replay(inn);

        Integer target = null;
        if (innings % 2 == 0) { // chasing: target is the first innings of this round plus one
            target = balls.findByMatchIdAndInningsOrderBySeqAsc(matchId, innings - 1).stream()
                    .mapToInt(b -> b.innRuns).max().orElse(0) + 1;
        }
        String bat = innings % 2 == 1 ? m.teamA : m.teamB, bowl = innings % 2 == 1 ? m.teamB : m.teamA;
        InningsContext ctx = new InningsContext(innings, bat, bowl, m.oversLimit, target, st);
        Delivery d = chooser.apply(ctx);

        BallEntity b = new BallEntity();
        b.matchId = matchId; b.seq = last.map(x -> x.seq + 1).orElse(1L); b.innings = innings;
        b.overNo = st.legal / 6; b.legal = d.legal();
        b.batter = d.batter(); b.bowler = d.bowler();
        b.runsBat = d.runsBat(); b.extras = d.extras(); b.extraType = d.extraType();
        b.wicket = d.wicket(); b.wicketKind = d.wicketKind();
        st.apply(d.runsBat(), d.total(), d.legal(), d.wicket());
        b.ballInOver = st.legal % 6 == 0 && d.legal() ? 6 : st.legal % 6;
        b.innRuns = st.runs; b.innWickets = st.wickets; b.innLegal = st.legal;
        b.inningsEnd = st.legal >= m.oversLimit * 6 || st.wickets >= 10 || (target != null && st.runs >= target);
        b.createdAt = Instant.now();
        balls.saveAndFlush(b);

        boolean overDone = (d.legal() && b.ballInOver == 6) || b.inningsEnd;
        if (overDone) scoreOver(matchId, innings, b.overNo, inn, b);
        return new BowlResult(b, overDone, b.inningsEnd);
    }

    /** M4: runs in the finished over decide the bucket; 10 for exact, 3 for adjacent. */
    private void scoreOver(String matchId, int innings, int over, List<BallEntity> before, BallEntity latest) {
        int runs = latest.totalRuns();
        for (BallEntity x : before) if (x.overNo == over) runs += x.totalRuns();
        Bucket actual = Bucket.ofRuns(runs);
        for (PredictionEntity p : predictions.findByMatchIdAndInningsAndOverNoAndPointsIsNull(matchId, innings, over)) {
            p.points = Bucket.parse(p.bucket).map(b -> Bucket.score(b, actual)).orElse(0);
            predictions.save(p);
        }
    }
}
