package com.krikbuzz.ws;

import com.krikbuzz.repo.MatchRepository;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.util.UriComponentsBuilder;

/** Native WebSocket endpoint: /ws?matchId=<id>&since=<seq>. No STOMP, no SockJS. */
@Component
public class MatchSocketHandler extends TextWebSocketHandler {
    private static final Logger log = LoggerFactory.getLogger(MatchSocketHandler.class);
    private final WsHub hub;
    private final MatchRepository matches;

    public MatchSocketHandler(WsHub hub, MatchRepository matches) { this.hub = hub; this.matches = matches; }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        var params = UriComponentsBuilder.fromUri(session.getUri()).build().getQueryParams();
        String matchId = params.getFirst("matchId");
        if (matchId == null || !matches.existsById(matchId)) {
            session.close(CloseStatus.POLICY_VIOLATION.withReason("unknown matchId"));
            return;
        }
        Long since = null;
        String s = params.getFirst("since");
        if (s != null && !s.isBlank()) {
            try { since = Math.max(0, Long.parseLong(s.trim())); }
            catch (NumberFormatException e) { session.close(CloseStatus.BAD_DATA.withReason("since must be an integer")); return; }
        }
        hub.join(session, matchId, since);
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws IOException {
        // Server-push only. Answer a client "ping" so apps can keep proxies awake.
        if ("ping".equalsIgnoreCase(message.getPayload().trim())) session.sendMessage(new TextMessage("{\"type\":\"pong\"}"));
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) { hub.leave(session); }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable ex) {
        log.debug("WS transport error: {}", ex.toString());
        hub.leave(session);
    }
}
