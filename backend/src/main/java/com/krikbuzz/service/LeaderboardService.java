package com.krikbuzz.service;

import com.krikbuzz.repo.PredictionRepository;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LeaderboardService {
    private final PredictionRepository predictions;
    private final com.krikbuzz.ws.Frames frames;

    public LeaderboardService(PredictionRepository predictions, com.krikbuzz.ws.Frames frames) {
        this.predictions = predictions; this.frames = frames;
    }

    /** Ranked by points; equal points share a rank (1,2,2,4). */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> rows(String matchId) {
        List<Map<String, Object>> out = new ArrayList<>();
        int pos = 0, rank = 0; long prev = Long.MIN_VALUE;
        for (Object[] r : predictions.leaderboard(matchId)) {
            pos++;
            long pts = ((Number) r[2]).longValue();
            if (pts != prev) rank = pos;
            prev = pts;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("rank", rank); m.put("userId", ((Number) r[0]).longValue()); m.put("name", r[1]);
            m.put("points", pts); m.put("predictions", ((Number) r[3]).longValue()); m.put("correct", ((Number) r[4]).longValue());
            out.add(m);
        }
        return out;
    }

    public Map<String, Object> frame(String matchId) { return frames.leaderboard(matchId, rows(matchId)); }
}
