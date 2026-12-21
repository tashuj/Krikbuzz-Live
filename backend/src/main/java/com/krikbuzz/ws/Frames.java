package com.krikbuzz.ws;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.domain.BallEntity;
import com.krikbuzz.domain.ChatMessageEntity;
import com.krikbuzz.sim.Scoreboard;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Builds the JSON shapes shared by REST responses and WebSocket frames. */
@Component
public class Frames {
    private final ObjectMapper mapper;

    public Frames(ObjectMapper mapper) { this.mapper = mapper; }

    public Map<String, Object> ball(BallEntity b) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "ball");
        m.put("seq", b.seq);
        m.put("matchId", b.matchId);
        m.put("innings", b.innings);
        m.put("over", b.overNo);
        m.put("ball", b.ballInOver);
        m.put("legal", b.legal);
        m.put("batter", b.batter);
        m.put("bowler", b.bowler);
        m.put("runs", b.runsBat);
        m.put("extras", b.extras);
        m.put("extraType", b.extraType);
        m.put("totalRuns", b.totalRuns());
        m.put("wicket", b.wicket);
        m.put("wicketKind", b.wicketKind);
        m.put("inningsEnd", b.inningsEnd);
        Map<String, Object> score = new LinkedHashMap<>();
        score.put("runs", b.innRuns);
        score.put("wickets", b.innWickets);
        score.put("overs", Scoreboard.overs(b.innLegal));
        score.put("runRate", Scoreboard.runRate(b.innRuns, b.innLegal));
        m.put("score", score);
        m.put("commentary", b.commentary);
        m.put("ts", b.createdAt.toString());
        return m;
    }

    public Map<String, Object> commentary(String matchId, long seq, String text) {
        return Map.of("type", "commentary", "matchId", matchId, "seq", seq, "text", text);
    }

    public Map<String, Object> chat(ChatMessageEntity c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "chat");
        m.put("id", c.id);
        m.put("matchId", c.matchId);
        m.put("userId", c.userId);
        m.put("user", c.userName);
        m.put("text", c.text);
        m.put("ts", c.createdAt.toString());
        return m;
    }

    public Map<String, Object> leaderboard(String matchId, List<Map<String, Object>> rows) {
        return Map.of("type", "leaderboard", "matchId", matchId, "leaderboard", rows);
    }

    public String json(Object o) {
        try { return mapper.writeValueAsString(o); }
        catch (JsonProcessingException e) { throw new IllegalStateException(e); }
    }
}
