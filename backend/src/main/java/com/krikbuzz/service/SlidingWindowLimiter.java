package com.krikbuzz.service;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Sliding-window rate limiter (e.g. 5 per 10 s). In-memory, per instance. */
public class SlidingWindowLimiter {
    private final int max;
    private final long windowMs;
    private final Map<String, Deque<Long>> hits = new ConcurrentHashMap<>();

    public SlidingWindowLimiter(int max, long windowMs) { this.max = max; this.windowMs = windowMs; }

    /** @return 0 if allowed (and counted), else seconds until the oldest hit leaves the window. */
    public long tryAcquire(String key, long nowMs) {
        Deque<Long> q = hits.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (q) {
            while (!q.isEmpty() && nowMs - q.peekFirst() >= windowMs) q.pollFirst();
            if (q.size() >= max) return Math.max(1, (windowMs - (nowMs - q.peekFirst()) + 999) / 1000);
            q.addLast(nowMs);
            return 0;
        }
    }

    /** Drop idle keys so memory does not grow with every user ever seen. */
    public void evictIdle(long nowMs) {
        hits.entrySet().removeIf(e -> { synchronized (e.getValue()) {
            return e.getValue().isEmpty() || nowMs - e.getValue().peekLast() >= windowMs; } });
    }
}
