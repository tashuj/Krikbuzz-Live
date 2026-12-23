package com.krikbuzz.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.config.AppProps;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * One LLM_API_KEY, three providers (gemini | groq | openrouter). Every failure (no key, timeout,
 * 429, bad JSON) returns Optional.empty(), and a short circuit breaker avoids hammering a provider
 * that is rate-limiting us.
 */
@Component
public class HttpLlmClient implements LlmClient {
    private static final Logger log = LoggerFactory.getLogger(HttpLlmClient.class);
    private static final long BREAKER_MS = 30_000;       // real errors: bad key, retired model, quota
    private static final long TRANSIENT_MS = 5_000;      // timeouts / network blips

    private final AppProps.Llm cfg;
    private final ObjectMapper mapper;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private volatile long blockedUntil = 0;

    public HttpLlmClient(AppProps props, ObjectMapper mapper) { this.cfg = props.llm(); this.mapper = mapper; }

    @Override
    public boolean available() {
        return cfg.apiKey() != null && !cfg.apiKey().isBlank() && System.currentTimeMillis() >= blockedUntil;
    }

    @Override
    public Optional<String> complete(String system, String user, long timeoutMs) {
        if (!available()) return Optional.empty();
        try {
            String provider = cfg.provider() == null ? "gemini" : cfg.provider().toLowerCase();
            HttpRequest req = switch (provider) {
                case "groq" -> openAi("https://api.groq.com/openai/v1/chat/completions", model("llama-3.1-8b-instant"), system, user, timeoutMs);
                case "openrouter" -> openAi("https://openrouter.ai/api/v1/chat/completions", model("meta-llama/llama-3.1-8b-instruct"), system, user, timeoutMs);
                default -> gemini(model("gemini-3.5-flash-lite"), system, user, timeoutMs);
            };
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() == 429 || res.statusCode() >= 500) { trip("status " + res.statusCode()); return Optional.empty(); }
            if (res.statusCode() >= 300) { trip("status " + res.statusCode()); return Optional.empty(); }
            JsonNode root = mapper.readTree(res.body());
            JsonNode text = List.of("groq", "openrouter").contains(provider)
                    ? root.at("/choices/0/message/content")
                    : root.at("/candidates/0/content/parts/0/text");
            if (text.isMissingNode() || text.asText().isBlank()) { log.warn("LLM returned an empty answer, using fallback for this call"); return Optional.empty(); }
            return Optional.of(text.asText().trim());
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            trip(e.toString(), TRANSIENT_MS);
            return Optional.empty();
        }
    }

    private void trip(String why) { trip(why, BREAKER_MS); }

    private void trip(String why, long ms) {
        blockedUntil = System.currentTimeMillis() + ms;
        log.warn("LLM unavailable ({}), using deterministic fallbacks for {}s", why, ms / 1000);
    }

    private String model(String def) { return cfg.model() == null || cfg.model().isBlank() ? def : cfg.model(); }

    private HttpRequest openAi(String url, String model, String system, String user, long timeoutMs) throws Exception {
        String body = mapper.writeValueAsString(Map.of("model", model, "temperature", 0.2, "max_tokens", 220,
                "messages", List.of(Map.of("role", "system", "content", system), Map.of("role", "user", "content", user))));
        return HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMillis(timeoutMs))
                .header("Authorization", "Bearer " + cfg.apiKey()).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
    }

    private HttpRequest gemini(String model, String system, String user, long timeoutMs) throws Exception {
        String body = mapper.writeValueAsString(Map.of(
                "systemInstruction", Map.of("parts", List.of(Map.of("text", system))),
                "contents", List.of(Map.of("role", "user", "parts", List.of(Map.of("text", user)))),
                "generationConfig", Map.of("temperature", 0.2, "maxOutputTokens", 220)));
        return HttpRequest.newBuilder(URI.create("https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent"))
                .timeout(Duration.ofMillis(timeoutMs)).header("x-goog-api-key", cfg.apiKey())
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build();
    }
}
