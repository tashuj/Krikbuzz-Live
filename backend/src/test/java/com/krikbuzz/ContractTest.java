package com.krikbuzz;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.service.MatchEngine;
import com.krikbuzz.sim.Delivery;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

/** End-to-end contract tests against a real server on a random port (H2 in PostgreSQL mode, simulator off). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ContractTest {
    @LocalServerPort int port;
    @Autowired MatchEngine engine;
    final ObjectMapper om = new ObjectMapper();
    final HttpClient http = HttpClient.newHttpClient();

    record Res(int status, JsonNode body) {}

    Res call(String method, String path, String token, Object body) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).header("Content-Type", "application/json");
        if (token != null) b.header("Authorization", "Bearer " + token);
        b.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(om.writeValueAsString(body)));
        HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
        return new Res(r.statusCode(), r.body().isBlank() ? om.nullNode() : om.readTree(r.body()));
    }

    String signup() throws Exception {
        Res r = call("POST", "/api/auth/signup", null, java.util.Map.of("email", UUID.randomUUID() + "@t.io", "password", "secret123", "name", "Tester"));
        assertEquals(201, r.status);
        return r.body.get("token").asText();
    }

    String login(String email, String pw) throws Exception {
        Res r = call("POST", "/api/auth/login", null, java.util.Map.of("email", email, "password", pw));
        assertEquals(200, r.status);
        return r.body.get("token").asText();
    }

    @Test @Order(1) void healthAndAuthAndRoles() throws Exception {
        assertEquals("ok", call("GET", "/api/health", null, null).body.get("status").asText());

        Res bad = call("POST", "/api/auth/login", null, java.util.Map.of("email", "fan@krikbuzz.live", "password", "wrong"));
        assertEquals(401, bad.status);

        Res signup = call("POST", "/api/auth/signup", null, java.util.Map.of("email", "new@t.io", "password", "secret123", "name", "New"));
        assertEquals("fan", signup.body.get("user").get("role").asText());
        assertEquals(409, call("POST", "/api/auth/signup", null, java.util.Map.of("email", "new@t.io", "password", "secret123", "name", "New")).status);
        assertEquals(400, call("POST", "/api/auth/signup", null, java.util.Map.of("email", "nope", "password", "1", "name", "")).status);

        String fan = login("fan@krikbuzz.live", "Fan@12345"), admin = login("admin@krikbuzz.live", "Admin@123");
        assertEquals(401, call("POST", "/api/matches/demo/simulate", null, null).status);
        assertEquals(403, call("POST", "/api/matches/demo/simulate", fan, null).status);
        Res ok = call("POST", "/api/matches/demo/simulate", admin, null);
        assertEquals(200, ok.status);
        assertEquals(1, ok.body.get("ball").get("seq").asLong());
        assertEquals(401, call("POST", "/api/matches/demo/chat", null, java.util.Map.of("text", "hi")).status);
    }

    @Test @Order(2) void ballsSinceAndScorecard() throws Exception {
        String admin = login("admin@krikbuzz.live", "Admin@123");
        for (int i = 0; i < 5; i++) call("POST", "/api/matches/demo/simulate", admin, null);
        JsonNode all = call("GET", "/api/matches/demo/balls?since=0", null, null).body.get("balls");
        assertEquals(6, all.size());
        long prev = 0;
        for (JsonNode b : all) { assertEquals("ball", b.get("type").asText()); assertTrue(b.get("seq").asLong() == prev + 1); prev = b.get("seq").asLong(); }
        JsonNode after3 = call("GET", "/api/matches/demo/balls?since=3", null, null).body.get("balls");
        assertEquals(3, after3.size());
        assertEquals(4, after3.get(0).get("seq").asLong());

        // scorecard must equal the sums over stored balls, with overs counting legal balls only
        int runs = 0, legal = 0, wk = 0;
        for (JsonNode b : all) { runs += b.get("totalRuns").asInt(); legal += b.get("legal").asBoolean() ? 1 : 0; wk += b.get("wicket").asBoolean() ? 1 : 0; }
        JsonNode card = call("GET", "/api/matches", null, null).body.get(0);
        JsonNode cur = card.get("current");
        assertEquals(runs, cur.get("runs").asInt());
        assertEquals(wk, cur.get("wickets").asInt());
        assertEquals(legal / 6 + "." + legal % 6, cur.get("overs").asText());
    }

    @Test @Order(3) void predictionsLockScoreAndLeaderboard() throws Exception {
        String t1 = signup(), t2 = signup();
        JsonNode card = call("GET", "/api/matches/demo", null, null).body;
        int innings = card.get("current").get("innings").asInt();
        // bring the innings to the start of a fresh over
        int legal = card.get("current").get("legalBalls").asInt();
        while (legal % 6 != 0) { var r = engine.bowl("demo", c -> c.delivery(0, null, false, null)); legal = r.ball().innLegal; if (r.ball().inningsEnd) { innings = r.ball().innings + 1; legal = 0; break; } }
        JsonNode now = call("GET", "/api/matches/demo", null, null).body;
        int nextInnings = now.get("current").get("completed").asBoolean() ? now.get("current").get("innings").asInt() + 1 : now.get("current").get("innings").asInt();
        int nextOver = now.get("current").get("completed").asBoolean() ? 0 : now.get("current").get("legalBalls").asInt() / 6;

        assertEquals(400, call("POST", "/api/matches/demo/predictions", t1, java.util.Map.of("innings", nextInnings, "over", nextOver, "bucket", "99")).status);
        assertEquals(401, call("POST", "/api/matches/demo/predictions", null, java.util.Map.of("innings", nextInnings, "over", nextOver, "bucket", "0-5")).status);
        assertEquals(201, call("POST", "/api/matches/demo/predictions", t1, java.util.Map.of("innings", nextInnings, "over", nextOver, "bucket", "6-10")).status);
        assertEquals(409, call("POST", "/api/matches/demo/predictions", t1, java.util.Map.of("innings", nextInnings, "over", nextOver, "bucket", "0-5")).status, "one per fan per over");
        assertEquals(201, call("POST", "/api/matches/demo/predictions", t2, java.util.Map.of("innings", nextInnings, "over", nextOver, "bucket", "0-5")).status);

        // bowl one over of exactly 8 runs: 6, 2, then dots -> bucket 6-10
        int[] runs = {6, 2, 0, 0, 0, 0};
        for (int i = 0; i < 6; i++) {
            final int rr = runs[i];
            engine.bowl("demo", c -> c.delivery(rr, null, false, null));
            if (i == 0) assertEquals(409, call("POST", "/api/matches/demo/predictions", signup(), java.util.Map.of("innings", nextInnings, "over", nextOver, "bucket", "0-5")).status, "locked once the over starts");
        }
        JsonNode lb = call("GET", "/api/matches/demo/leaderboard", null, null).body;
        assertTrue(lb.isArray());
        assertEquals(10, lb.get(0).get("points").asInt(), "exact bucket = 10");
        assertEquals(3, lb.get(1).get("points").asInt(), "adjacent bucket = 3");
        assertEquals(1, lb.get(0).get("rank").asInt());
    }

    @Test @Order(4) void chatModerationAndRateLimit() throws Exception {
        String t = signup();
        Res blocked = call("POST", "/api/matches/demo/chat", t, java.util.Map.of("text", "you are an idiot"));
        assertEquals(422, blocked.status);
        assertEquals(201, call("POST", "/api/matches/demo/chat", t, java.util.Map.of("text", "what a shot!")).status);
        int last = 0;
        for (int i = 0; i < 4; i++) last = call("POST", "/api/matches/demo/chat", t, java.util.Map.of("text", "msg " + i)).status;
        assertEquals(429, call("POST", "/api/matches/demo/chat", t, java.util.Map.of("text", "one too many")).status);
        assertTrue(last == 201 || last == 429);
        assertTrue(call("GET", "/api/matches/demo/chat", null, null).body.size() >= 1);
    }

    @Test @Order(5) void askIsGroundedAndRefusesUnknowns() throws Exception {
        String t = signup();
        String top = call("POST", "/api/matches/demo/ask", t, java.util.Map.of("question", "Who is the top scorer?")).body.get("answer").asText();
        assertTrue(top.contains("top scorer"), top);
        String score = call("POST", "/api/matches/demo/ask", t, java.util.Map.of("question", "What is the score?")).body.get("answer").asText();
        assertTrue(score.contains("/"), score);
        String refuse = call("POST", "/api/matches/demo/ask", t, java.util.Map.of("question", "Who will win the World Cup?")).body.get("answer").asText();
        assertTrue(refuse.contains("won't guess"), refuse);
        String weird = call("POST", "/api/matches/demo/ask", t, java.util.Map.of("question", "What is the capital of France?")).body.get("answer").asText();
        assertTrue(weird.contains("won't guess"), weird);
    }

    static class Collector implements WebSocket.Listener {
        final List<JsonNode> frames = new CopyOnWriteArrayList<>();
        final StringBuilder buf = new StringBuilder();
        final ObjectMapper om = new ObjectMapper();
        public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
            buf.append(data);
            if (last) { try { frames.add(om.readTree(buf.toString())); } catch (Exception ignored) {} buf.setLength(0); }
            ws.request(1);
            return null;
        }
        public void onOpen(WebSocket ws) { ws.request(1); }
        List<Long> ballSeqs() { return frames.stream().filter(f -> "ball".equals(f.get("type").asText())).map(f -> f.get("seq").asLong()).toList(); }
    }

    @Test @Order(6) void websocketReplaysMissedBallsInOrderThenGoesLive() throws Exception {
        long latest = call("GET", "/api/matches/demo", null, null).body.get("lastSeq").asLong();
        long since = latest - 3;
        Collector c = new Collector();
        WebSocket ws = HttpClient.newHttpClient().newWebSocketBuilder()
                .buildAsync(URI.create("ws://localhost:" + port + "/ws?matchId=demo&since=" + since), c).get(5, TimeUnit.SECONDS);
        Thread.sleep(500);
        assertEquals(List.of(latest - 2, latest - 1, latest), c.ballSeqs(), "missed balls replayed ascending");

        long start = System.nanoTime();
        var r = engine.bowl("demo", x -> x.delivery(1, null, false, null));
        long deadline = System.currentTimeMillis() + 1000;
        while (c.ballSeqs().size() < 4 && System.currentTimeMillis() < deadline) Thread.sleep(5);
        assertEquals(r.ball().seq, c.ballSeqs().get(3), "live ball arrives after the replay");
        assertTrue((System.nanoTime() - start) / 1_000_000 < 1000, "fan-out under 1 second");
        List<Long> seqs = new ArrayList<>(c.ballSeqs());
        assertEquals(seqs.stream().sorted().distinct().toList(), seqs, "increasing, no duplicates");
        // commentary arrives asynchronously as its own frame type
        Thread.sleep(800);
        assertTrue(c.frames.stream().anyMatch(f -> "commentary".equals(f.get("type").asText())));
        ws.sendClose(WebSocket.NORMAL_CLOSURE, "done");
    }

    @Test @Order(7) void inningsEndProducesSummaryWithThreeHighlights() throws Exception {
        // bowl until the innings ends (max 5 overs here -> at most ~40 deliveries)
        boolean ended = false;
        for (int i = 0; i < 80 && !ended; i++) ended = engine.bowl("demo", c -> c.delivery(1, null, false, null)).inningsEnded();
        assertTrue(ended);
        Thread.sleep(800);
        JsonNode s = call("GET", "/api/matches/demo/summaries", null, null).body;
        assertTrue(s.size() >= 1);
        assertEquals(3, s.get(0).get("highlights").size());
    }
}
