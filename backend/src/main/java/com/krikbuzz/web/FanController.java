package com.krikbuzz.web;

import com.krikbuzz.security.AuthUser;
import com.krikbuzz.service.AskService;
import com.krikbuzz.service.ChatService;
import com.krikbuzz.service.LeaderboardService;
import com.krikbuzz.service.MatchService;
import com.krikbuzz.service.PredictionService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/** Predictions, leaderboard, chat and Ask: the fan-facing endpoints of a match. */
@RestController
@RequestMapping("/api/matches/{id}")
public class FanController {
    public record PredictionReq(@NotNull Integer innings, @NotNull Integer over, @NotBlank String bucket) {}
    public record ChatReq(@NotNull String text) {}
    public record AskReq(@NotBlank @Size(max = 300) String question) {}

    private final PredictionService predictions;
    private final LeaderboardService leaderboard;
    private final ChatService chat;
    private final AskService ask;
    private final MatchService matches;
    private final com.krikbuzz.service.SlidingWindowLimiter askLimiter = new com.krikbuzz.service.SlidingWindowLimiter(20, 60_000);

    public FanController(PredictionService predictions, LeaderboardService leaderboard, ChatService chat, AskService ask, MatchService matches) {
        this.predictions = predictions; this.leaderboard = leaderboard; this.chat = chat; this.ask = ask; this.matches = matches;
    }

    @PostMapping("/predictions")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> predict(@AuthenticationPrincipal AuthUser u, @PathVariable String id, @Valid @RequestBody PredictionReq r) {
        return predictions.submit(u.id(), id, r.innings(), r.over(), r.bucket());
    }

    @GetMapping("/predictions/me")
    public List<Map<String, Object>> mine(@AuthenticationPrincipal AuthUser u, @PathVariable String id) {
        matches.require(id);
        return predictions.mine(u.id(), id);
    }

    @GetMapping("/leaderboard")
    public List<Map<String, Object>> leaderboard(@PathVariable String id) {
        matches.require(id);
        return leaderboard.rows(id);
    }

    @PostMapping("/chat")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> post(@AuthenticationPrincipal AuthUser u, @PathVariable String id, @Valid @RequestBody ChatReq r) {
        return chat.post(u, id, r.text());
    }

    @GetMapping("/chat")
    public List<Map<String, Object>> history(@PathVariable String id) { return chat.recent(id); }

    /** Public (any fan can ask) but rate limited per user/IP, because each call may cost an LLM request. */
    @PostMapping("/ask")
    public Map<String, String> ask(@AuthenticationPrincipal AuthUser u, jakarta.servlet.http.HttpServletRequest req,
                                   @PathVariable String id, @Valid @RequestBody AskReq r) {
        long retry = askLimiter.tryAcquire(u != null ? "u" + u.id() : "ip" + req.getRemoteAddr(), System.currentTimeMillis());
        if (retry > 0) throw new RateLimitedException(retry);
        return Map.of("answer", ask.answer(id, r.question()));
    }
}
