package com.krikbuzz.service;

import com.krikbuzz.domain.BallEntity;
import com.krikbuzz.domain.MatchEntity;
import com.krikbuzz.domain.PredictionEntity;
import com.krikbuzz.repo.BallRepository;
import com.krikbuzz.repo.MatchRepository;
import com.krikbuzz.repo.PredictionRepository;
import com.krikbuzz.sim.Bucket;
import com.krikbuzz.web.ApiException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PredictionService {
    private final MatchRepository matches;
    private final BallRepository balls;
    private final PredictionRepository predictions;

    public PredictionService(MatchRepository matches, BallRepository balls, PredictionRepository predictions) {
        this.matches = matches; this.balls = balls; this.predictions = predictions;
    }

    /**
     * Takes a SHARED lock on the match row. Ball appends take the EXCLUSIVE lock, so a prediction either
     * lands wholly before a ball (over not started) or is evaluated after it (over locked), never in between.
     */
    @Transactional
    public Map<String, Object> submit(long userId, String matchId, Integer innings, Integer over, String bucketLabel) {
        MatchEntity m = matches.lockForRead(matchId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "match_not_found", "No such match"));
        Bucket bucket = Bucket.parse(bucketLabel)
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "invalid_bucket", "bucket must be 0-5, 6-10 or 11+"));
        if (innings == null || over == null || innings < 1 || over < 0 || over >= m.oversLimit)
            throw new ApiException(HttpStatus.BAD_REQUEST, "invalid_over", "innings must be >= 1 and over between 0 and " + (m.oversLimit - 1));

        Optional<BallEntity> last = balls.findFirstByMatchIdOrderBySeqDesc(matchId);
        int lastInnings = last.map(b -> b.innings).orElse(0);
        boolean locked = false;
        if (innings > lastInnings + 1) throw new ApiException(HttpStatus.BAD_REQUEST, "invalid_innings", "That innings is too far ahead");
        if (innings < lastInnings) locked = true;
        else if (innings == lastInnings) locked = last.get().inningsEnd || over <= last.get().overNo; // over already has balls
        if (locked) throw new ApiException(HttpStatus.CONFLICT, "over_locked", "That over has already started");

        if (predictions.existsByUserIdAndMatchIdAndInningsAndOverNo(userId, matchId, innings, over))
            throw new ApiException(HttpStatus.CONFLICT, "already_predicted", "You already predicted this over");
        PredictionEntity p = new PredictionEntity();
        p.userId = userId; p.matchId = matchId; p.innings = innings; p.overNo = over; p.bucket = bucket.label;
        try { predictions.saveAndFlush(p); }
        catch (DataIntegrityViolationException e) { throw new ApiException(HttpStatus.CONFLICT, "already_predicted", "You already predicted this over"); }
        return view(p);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> mine(long userId, String matchId) {
        return predictions.findByUserIdAndMatchIdOrderByInningsDescOverNoDesc(userId, matchId).stream().limit(50).map(this::view).toList();
    }

    private Map<String, Object> view(PredictionEntity p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", p.id); m.put("matchId", p.matchId); m.put("innings", p.innings); m.put("over", p.overNo);
        m.put("bucket", p.bucket); m.put("points", p.points);
        return m;
    }
}
