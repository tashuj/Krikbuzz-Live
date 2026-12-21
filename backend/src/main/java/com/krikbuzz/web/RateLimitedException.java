package com.krikbuzz.web;

import org.springframework.http.HttpStatus;

public class RateLimitedException extends ApiException {
    public final long retryAfterSeconds;

    public RateLimitedException(long retryAfterSeconds) {
        super(HttpStatus.TOO_MANY_REQUESTS, "rate_limited", "Too many messages, slow down");
        this.retryAfterSeconds = retryAfterSeconds;
    }
}
