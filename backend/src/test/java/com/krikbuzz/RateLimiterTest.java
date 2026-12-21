package com.krikbuzz;

import static org.junit.jupiter.api.Assertions.*;

import com.krikbuzz.service.SlidingWindowLimiter;
import org.junit.jupiter.api.Test;

class RateLimiterTest {
    @Test void allowsFivePerTenSecondsThenBlocksThenRecovers() {
        SlidingWindowLimiter l = new SlidingWindowLimiter(5, 10_000);
        for (int i = 0; i < 5; i++) assertEquals(0, l.tryAcquire("u:1", 1000 + i));
        assertTrue(l.tryAcquire("u:1", 1010) > 0);
        assertEquals(0, l.tryAcquire("u:2", 1010), "limits are per key");
        assertEquals(0, l.tryAcquire("u:1", 11_001), "window slides");
    }
}
