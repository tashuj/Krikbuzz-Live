package com.krikbuzz.service;

import com.krikbuzz.ai.AiService;
import com.krikbuzz.config.AppProps;
import com.krikbuzz.domain.ChatMessageEntity;
import com.krikbuzz.repo.ChatRepository;
import com.krikbuzz.security.AuthUser;
import com.krikbuzz.web.ApiException;
import com.krikbuzz.web.RateLimitedException;
import com.krikbuzz.ws.Frames;
import com.krikbuzz.ws.MessageBus;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class ChatService {
    private static final int MAX_LEN = 500;
    private final ChatRepository chats;
    private final AiService ai;
    private final MessageBus bus;
    private final Frames frames;
    private final MatchService matches;
    private final SlidingWindowLimiter limiter;

    public ChatService(ChatRepository chats, AiService ai, MessageBus bus, Frames frames, MatchService matches, AppProps props) {
        this.chats = chats; this.ai = ai; this.bus = bus; this.frames = frames; this.matches = matches;
        this.limiter = new SlidingWindowLimiter(props.chat().maxPerWindow(), props.chat().windowSeconds() * 1000L);
    }

    /** Order matters: auth (controller) -> rate limit (cheap, protects the LLM) -> validate -> moderate -> store -> fan out. */
    public Map<String, Object> post(AuthUser user, String matchId, String rawText) {
        matches.require(matchId);
        long retry = limiter.tryAcquire(user.id() + ":" + matchId, System.currentTimeMillis());
        if (retry > 0) throw new RateLimitedException(retry);
        String text = rawText == null ? "" : rawText.trim();
        if (text.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "empty_message", "Message cannot be empty");
        if (text.length() > MAX_LEN) throw new ApiException(HttpStatus.BAD_REQUEST, "too_long", "Max " + MAX_LEN + " characters");
        if (!ai.allowMessage(text))
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "message_blocked", "Message blocked by moderation");
        ChatMessageEntity c = new ChatMessageEntity();
        c.matchId = matchId; c.userId = user.id(); c.userName = user.name(); c.text = text;
        chats.save(c);
        Map<String, Object> frame = frames.chat(c);
        bus.publish(matchId, frames.json(frame));
        return frame;
    }

    public List<Map<String, Object>> recent(String matchId) {
        matches.require(matchId);
        List<Map<String, Object>> out = new ArrayList<>();
        for (var c : chats.findByMatchIdOrderByIdDesc(matchId, PageRequest.of(0, 50))) out.add(frames.chat(c));
        Collections.reverse(out);
        return out;
    }

    @Scheduled(fixedDelay = 60_000)
    void evict() { limiter.evictIdle(System.currentTimeMillis()); }
}
