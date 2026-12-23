package com.krikbuzz.web;

import com.krikbuzz.domain.PushSubscriptionEntity;
import com.krikbuzz.push.VapidKeys;
import com.krikbuzz.repo.MatchRepository;
import com.krikbuzz.repo.PushSubscriptionRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

/** Web Push subscription management. Public: a fan does not need an account to get wicket alerts. */
@RestController
@RequestMapping("/api/push")
public class PushController {
    /** The server will POST to the subscription endpoint, so only genuine browser push services are accepted (SSRF guard). */
    private static final List<String> ALLOWED_HOSTS = List.of("fcm.googleapis.com", "updates.push.services.mozilla.com",
            "push.apple.com", "notify.windows.com", "push.services.mozilla.com");
    private static final long MAX_PER_MATCH = 5000;

    public record Keys(@NotBlank @Size(max = 200) String p256dh, @NotBlank @Size(max = 100) String auth) {}
    public record SubscribeReq(@NotBlank @Size(max = 64) String matchId, @NotBlank @Size(max = 1000) String endpoint, @NotNull @Valid Keys keys) {}
    public record UnsubscribeReq(@NotBlank String endpoint) {}

    private final VapidKeys vapid;
    private final PushSubscriptionRepository subs;
    private final MatchRepository matches;

    public PushController(VapidKeys vapid, PushSubscriptionRepository subs, MatchRepository matches) {
        this.vapid = vapid; this.subs = subs; this.matches = matches;
    }

    @GetMapping("/key")
    public Map<String, String> key() { return Map.of("publicKey", vapid.publicKey()); }

    @PostMapping("/subscribe")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, String> subscribe(@Valid @RequestBody SubscribeReq r) {
        if (!allowed(r.endpoint())) throw new ApiException(HttpStatus.BAD_REQUEST, "invalid_endpoint", "Unsupported push service");
        if (!matches.existsById(r.matchId())) throw new ApiException(HttpStatus.NOT_FOUND, "match_not_found", "No such match");
        PushSubscriptionEntity s = subs.findByEndpoint(r.endpoint()).orElseGet(() -> {
            if (subs.countByMatchId(r.matchId()) >= MAX_PER_MATCH) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "too_many", "Subscription limit reached");
            return new PushSubscriptionEntity();
        });
        s.matchId = r.matchId(); s.endpoint = r.endpoint(); s.p256dh = r.keys().p256dh(); s.auth = r.keys().auth();
        subs.save(s);
        return Map.of("status", "subscribed");
    }

    @PostMapping("/unsubscribe")
    public Map<String, String> unsubscribe(@Valid @RequestBody UnsubscribeReq r) {
        subs.deleteByEndpoint(r.endpoint());
        return Map.of("status", "unsubscribed");
    }

    static boolean allowed(String endpoint) {
        try {
            URI u = URI.create(endpoint);
            if (!"https".equals(u.getScheme()) || u.getHost() == null) return false;
            String h = u.getHost().toLowerCase();
            return ALLOWED_HOSTS.stream().anyMatch(a -> h.equals(a) || h.endsWith("." + a));
        } catch (IllegalArgumentException e) { return false; }
    }
}
