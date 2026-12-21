package com.krikbuzz.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Typed view of the `app.*` settings in application.yml (all overridable via env vars). */
@ConfigurationProperties(prefix = "app")
public record AppProps(String jwtSecret, int jwtTtlHours, String corsOrigins, String redisUrl,
                       Seed seed, Sim sim, Llm llm, Chat chat) {
    public record Seed(String adminEmail, String adminPassword, String fanEmail, String fanPassword) {}
    public record Sim(boolean enabled, long intervalMs, long inningsBreakMs, int overs) {}
    public record Llm(String apiKey, String provider, String model, long timeoutMs) {}
    public record Chat(int maxPerWindow, int windowSeconds) {}
}
