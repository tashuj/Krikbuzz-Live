package com.krikbuzz;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.domain.BallEntity;
import com.krikbuzz.push.PushSender;
import com.krikbuzz.push.VapidKeys;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;
import nl.martijndwars.webpush.Encoding;
import nl.martijndwars.webpush.Notification;
import nl.martijndwars.webpush.PushService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class PushTest {
    @LocalServerPort int port;
    final ObjectMapper om = new ObjectMapper();
    final HttpClient http = HttpClient.newHttpClient();

    record Res(int status, JsonNode body) {}

    Res post(String path, Object body) throws Exception {
        HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(om.writeValueAsString(body))).build(),
                HttpResponse.BodyHandlers.ofString());
        return new Res(r.statusCode(), r.body().isBlank() ? om.nullNode() : om.readTree(r.body()));
    }

    @Test void vapidKeysAreP256AndBase64Url() {
        String[] k = VapidKeys.generate();
        byte[] pub = Base64.getUrlDecoder().decode(k[0]), priv = Base64.getUrlDecoder().decode(k[1]);
        assertEquals(65, pub.length);
        assertEquals(0x04, pub[0], "uncompressed EC point");
        assertEquals(32, priv.length);
    }

    @Test void wicketMessageIsEncryptedAndSignedForABrowserSubscription() throws Exception {
        String[] server = VapidKeys.generate(), browser = VapidKeys.generate();   // browser: its p256dh keypair
        byte[] auth = new byte[16]; new SecureRandom().nextBytes(auth);
        BallEntity b = new BallEntity();
        b.matchId = "demo"; b.seq = 9; b.batter = "Virat Kohli"; b.bowler = "Pat Cummins"; b.wicketKind = "bowled";
        b.wicket = true; b.innRuns = 45; b.innWickets = 2; b.innLegal = 19;
        Map<String, Object> payload = PushSender.wicketPayload(b);
        assertEquals("WICKET! Virat Kohli is out", payload.get("title"));
        assertTrue(payload.get("body").toString().contains("45/2 after 3.1 overs"));

        PushService svc = new PushService(server[0], server[1], "mailto:admin@krikbuzz.live");
        var req = svc.preparePost(new Notification("https://fcm.googleapis.com/fcm/send/abc", browser[0],
                Base64.getUrlEncoder().withoutPadding().encodeToString(auth), om.writeValueAsBytes(payload)), Encoding.AES128GCM);
        assertEquals("aes128gcm", req.getFirstHeader("Content-Encoding").getValue());
        assertTrue(req.getFirstHeader("Authorization").getValue().startsWith("vapid t="), "VAPID JWT attached");
        byte[] body = req.getEntity().getContent().readAllBytes();
        assertFalse(new String(body, StandardCharsets.ISO_8859_1).contains("Kohli"), "payload must not be readable in transit");
    }

    @Test void subscriptionApiStoresDedupesAndRejectsUnknownPushHosts() throws Exception {
        JsonNode key = om.readTree(http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/push/key")).build(), HttpResponse.BodyHandlers.ofString()).body());
        assertEquals(87, key.get("publicKey").asText().length());

        Map<String, Object> keys = Map.of("p256dh", VapidKeys.generate()[0], "auth", "abcdefghijklmnop");
        String ep = "https://fcm.googleapis.com/fcm/send/test-endpoint-1";
        assertEquals(201, post("/api/push/subscribe", Map.of("matchId", "demo", "endpoint", ep, "keys", keys)).status);
        assertEquals(201, post("/api/push/subscribe", Map.of("matchId", "demo", "endpoint", ep, "keys", keys)).status, "idempotent");
        assertEquals(400, post("/api/push/subscribe", Map.of("matchId", "demo", "endpoint", "https://evil.example.com/x", "keys", keys)).status, "SSRF guard");
        assertEquals(400, post("/api/push/subscribe", Map.of("matchId", "demo", "endpoint", "http://fcm.googleapis.com/x", "keys", keys)).status, "https only");
        assertEquals(404, post("/api/push/subscribe", Map.of("matchId", "nope", "endpoint", ep, "keys", keys)).status);
        assertEquals(200, post("/api/push/unsubscribe", Map.of("endpoint", ep)).status);
    }
}
