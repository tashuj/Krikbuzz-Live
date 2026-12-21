package com.krikbuzz.web;

import com.krikbuzz.domain.BallEntity;
import com.krikbuzz.repo.BallRepository;
import com.krikbuzz.service.*;
import com.krikbuzz.sim.MatchSimulator;
import com.krikbuzz.ws.Frames;
import com.krikbuzz.ws.WsHub;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/matches")
public class MatchController {
    private static final int MAX_PAGE = 2000;
    private final MatchService matches;
    private final BallRepository balls;
    private final Frames frames;
    private final MatchEngine engine;
    private final MatchSimulator simulator;
    private final SummaryService summaries;
    private final WsHub hub;

    public MatchController(MatchService matches, BallRepository balls, Frames frames, MatchEngine engine,
                           MatchSimulator simulator, SummaryService summaries, WsHub hub) {
        this.matches = matches; this.balls = balls; this.frames = frames; this.engine = engine;
        this.simulator = simulator; this.summaries = summaries; this.hub = hub;
    }

    @GetMapping
    public List<Map<String, Object>> list() { return matches.list(); }

    @GetMapping("/{id}")
    public Map<String, Object> one(@PathVariable String id) { return matches.scorecard(id); }

    /** Every ball with seq > since, ascending. `limit` pages large catch-ups (default: everything up to 2000). */
    @GetMapping("/{id}/balls")
    public Map<String, Object> balls(@PathVariable String id, @RequestParam(defaultValue = "0") long since,
                                     @RequestParam(defaultValue = "2000") int limit) {
        matches.require(id);
        List<BallEntity> list = balls.findByMatchIdAndSeqGreaterThanOrderBySeqAsc(id, Math.max(0, since), PageRequest.of(0, Math.min(Math.max(limit, 1), MAX_PAGE)));
        return Map.of("balls", list.stream().map(frames::ball).toList());
    }

    @GetMapping("/{id}/summaries")
    public List<Map<String, Object>> summaries(@PathVariable String id) { matches.require(id); return summaries.recent(id); }

    public record SimulateReq(String action) {}

    /**
     * ADMIN only (enforced in SecurityConfig). action: "ball" (default, bowl one delivery now),
     * "start" / "pause" the automatic 1-ball-per-interval loop.
     */
    @PostMapping("/{id}/simulate")
    public Map<String, Object> simulate(@PathVariable String id, @RequestBody(required = false) SimulateReq req) {
        matches.require(id);
        String action = req == null || req.action() == null ? "ball" : req.action().toLowerCase();
        if (!MatchSimulator.DEMO.equals(id) && !"ball".equals(action))
            throw new ApiException(org.springframework.http.HttpStatus.BAD_REQUEST, "unsupported", "Only the demo match has an automatic loop");
        Map<String, Object> out = new LinkedHashMap<>();
        switch (action) {
            case "start" -> simulator.setRunning(true);
            case "pause", "stop" -> simulator.setRunning(false);
            case "ball" -> out.put("ball", frames.ball(engine.bowlNext(id).ball()));
            default -> throw new ApiException(org.springframework.http.HttpStatus.BAD_REQUEST, "unsupported", "action must be ball, start or pause");
        }
        out.put("status", "ok");
        out.put("running", simulator.isRunning());
        out.put("subscribers", hub.clientCount(id));
        return out;
    }
}
