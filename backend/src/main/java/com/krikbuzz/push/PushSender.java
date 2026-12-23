package com.krikbuzz.push;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.domain.BallEntity;
import com.krikbuzz.domain.PushSubscriptionEntity;
import com.krikbuzz.repo.PushSubscriptionRepository;
import com.krikbuzz.sim.Scoreboard;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import nl.martijndwars.webpush.Notification;
import nl.martijndwars.webpush.PushService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Encrypts and delivers one Web Push message per subscription; prunes subscriptions the push service reports as gone. */
@Component
public class PushSender {
    private static final Logger log = LoggerFactory.getLogger(PushSender.class);
    private final PushSubscriptionRepository subs;
    private final ObjectMapper mapper;
    private final PushService service;

    public PushSender(PushSubscriptionRepository subs, VapidKeys keys, ObjectMapper mapper,
                      @Value("${app.push.subject:mailto:admin@krikbuzz.live}") String subject) throws Exception {
        this.subs = subs; this.mapper = mapper;
        this.service = new PushService(keys.publicKey(), keys.privateKey(), subject);
    }

    public static Map<String, Object> wicketPayload(BallEntity b) {
        return Map.of(
            "title", "WICKET! " + b.batter + " is out",
            "body", b.wicketKind + " (" + b.bowler + "). " + b.innRuns + "/" + b.innWickets + " after " + Scoreboard.overs(b.innLegal) + " overs",
            "tag", "wicket-" + b.matchId + "-" + b.seq,
            "url", "/");
    }

    private static String body(org.apache.http.HttpResponse res) {
        try { String t = org.apache.http.util.EntityUtils.toString(res.getEntity()); return t.length() > 300 ? t.substring(0, 300) : t; }
        catch (Exception e) { return "(no body)"; }
    }

    /** Sends to every subscriber of the match. Never throws: one dead endpoint must not stop the rest. */
    public int broadcast(String matchId, Map<String, Object> payload) {
        int sent = 0;
        byte[] body;
        try { body = mapper.writeValueAsString(payload).getBytes(StandardCharsets.UTF_8); }
        catch (Exception e) { return 0; }
        for (PushSubscriptionEntity s : subs.findByMatchId(matchId)) {
            try {
                var res = service.send(new Notification(s.endpoint, s.p256dh, s.auth, body), nl.martijndwars.webpush.Encoding.AES128GCM);
                int code = res.getStatusLine().getStatusCode();
                if (code == 404 || code == 410) subs.deleteByEndpoint(s.endpoint);   // unsubscribed / expired
                else if (code < 300) sent++;
                else log.warn("Push service answered {}: {}", code, body(res));
            } catch (Exception e) {
                log.warn("Push send failed: {}", e.toString());
            }
        }
        return sent;
    }
}
