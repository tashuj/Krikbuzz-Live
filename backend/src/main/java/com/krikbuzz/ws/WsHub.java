package com.krikbuzz.ws;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.repo.BallRepository;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;

/**
 * Per-instance registry of sockets, keyed by match. A new client first buffers live frames while its
 * missed balls are replayed from the DB, then the buffer is drained with seq de-duplication, which is what
 * guarantees "every missed ball, in order, before live ones".
 */
@Component
public class WsHub {
    private static final Logger log = LoggerFactory.getLogger(WsHub.class);
    private static final int PAGE = 500;

    private final Map<String, Set<Client>> clients = new ConcurrentHashMap<>();
    private final BallRepository balls;
    private final Frames frames;
    private final ObjectMapper mapper;

    public WsHub(BallRepository balls, Frames frames, ObjectMapper mapper) {
        this.balls = balls; this.frames = frames; this.mapper = mapper;
    }

    public int clientCount(String matchId) { return clients.getOrDefault(matchId, Set.of()).size(); }

    /** Called on connect. `since` null means live only. */
    public void join(WebSocketSession raw, String matchId, Long since) throws IOException {
        Client c = new Client(new ConcurrentWebSocketSessionDecorator(raw, 3000, 512 * 1024), matchId, since == null ? -1 : since);
        raw.getAttributes().put("client", c);
        clients.computeIfAbsent(matchId, k -> new CopyOnWriteArraySet<>()).add(c); // register BEFORE replay: nothing can slip through
        if (since != null) {
            long cursor = since;
            List<com.krikbuzz.domain.BallEntity> page;
            do {
                page = balls.findByMatchIdAndSeqGreaterThanOrderBySeqAsc(matchId, cursor, PageRequest.of(0, PAGE));
                for (var b : page) { c.sendBall(b.seq, frames.json(frames.ball(b))); cursor = b.seq; }
            } while (page.size() == PAGE);
        }
        c.finishReplay();
    }

    public void leave(WebSocketSession raw) {
        Object o = raw.getAttributes().get("client");
        if (o instanceof Client c) {
            Set<Client> set = clients.get(c.matchId);
            if (set != null) set.remove(c);
        }
    }

    /** Fan a frame out to every local socket of the match. */
    public void deliver(String matchId, String json) {
        Set<Client> set = clients.get(matchId);
        if (set == null || set.isEmpty()) return;
        Long seq = null; boolean isBall = false;
        try {
            JsonNode n = mapper.readTree(json);
            isBall = "ball".equals(n.path("type").asText());
            if (isBall) seq = n.path("seq").asLong();
        } catch (IOException e) { log.warn("Bad frame dropped", e); return; }
        for (Client c : set) {
            try {
                if (isBall) c.offerBall(seq, json); else c.offerOther(json);
            } catch (Exception e) {
                log.debug("Dropping slow/broken client: {}", e.toString());
                set.remove(c);
                try { c.ws.close(CloseStatus.SESSION_NOT_RELIABLE); } catch (IOException ignored) {}
            }
        }
    }

    final class Client {
        final ConcurrentWebSocketSessionDecorator ws;
        final String matchId;
        private long lastSeq;
        private boolean replaying = true;
        private final Queue<String[]> pending = new ArrayDeque<>(); // {seq or "", json}

        Client(ConcurrentWebSocketSessionDecorator ws, String matchId, long lastSeq) {
            this.ws = ws; this.matchId = matchId; this.lastSeq = lastSeq;
        }

        synchronized void sendBall(long seq, String json) throws IOException {
            if (seq <= lastSeq) return;
            ws.sendMessage(new TextMessage(json));
            lastSeq = seq;
        }

        synchronized void offerBall(long seq, String json) throws IOException {
            if (replaying) { pending.add(new String[]{String.valueOf(seq), json}); return; }
            if (lastSeq >= 0 && seq > lastSeq + 1) fillGap(seq);   // lost message (e.g. Redis pub/sub): repair from DB
            sendBall(seq, json);
        }

        synchronized void offerOther(String json) throws IOException {
            if (replaying) { pending.add(new String[]{"", json}); return; }
            ws.sendMessage(new TextMessage(json));
        }

        synchronized void finishReplay() throws IOException {
            String[] p;
            while ((p = pending.poll()) != null) {
                if (p[0].isEmpty()) ws.sendMessage(new TextMessage(p[1]));
                else {
                    long seq = Long.parseLong(p[0]);
                    if (lastSeq >= 0 && seq > lastSeq + 1) fillGap(seq);
                    sendBall(seq, p[1]);
                }
            }
            replaying = false;
        }

        private void fillGap(long upToExclusive) throws IOException {
            for (var b : balls.findByMatchIdAndSeqGreaterThanOrderBySeqAsc(matchId, lastSeq, PageRequest.of(0, PAGE))) {
                if (b.seq >= upToExclusive) break;
                sendBall(b.seq, frames.json(frames.ball(b)));
            }
        }
    }
}
