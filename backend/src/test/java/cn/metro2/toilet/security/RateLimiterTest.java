package cn.metro2.toilet.security;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RateLimiterTest {
    private static final long BASE = 1_000_000L;

    @Test
    void 超过阈值后拒绝请求() {
        RateLimiter limiter = new RateLimiter();
        assertTrue(limiter.tryAcquire("ip|/api/v1/feedback", 3, BASE));
        assertTrue(limiter.tryAcquire("ip|/api/v1/feedback", 3, BASE + 100));
        assertTrue(limiter.tryAcquire("ip|/api/v1/feedback", 3, BASE + 200));
        assertFalse(limiter.tryAcquire("ip|/api/v1/feedback", 3, BASE + 300));
    }

    @Test
    void 窗口滑出后恢复放行() {
        RateLimiter limiter = new RateLimiter();
        for (int i = 0; i < 5; i++) {
            limiter.tryAcquire("ip|/api/v1/admin/auth/login", 5, BASE + i);
        }
        assertFalse(limiter.tryAcquire("ip|/api/v1/admin/auth/login", 5, BASE + 1000));
        assertTrue(limiter.tryAcquire("ip|/api/v1/admin/auth/login", 5, BASE + 61_000));
    }

    @Test
    void 不同来源和路径互不影响() {
        RateLimiter limiter = new RateLimiter();
        assertTrue(limiter.tryAcquire("a|/api/v1/stations", 1, BASE));
        assertFalse(limiter.tryAcquire("a|/api/v1/stations", 1, BASE));
        assertTrue(limiter.tryAcquire("b|/api/v1/stations", 1, BASE));
        assertTrue(limiter.tryAcquire("a|/api/v1/feedback", 1, BASE));
    }

    @Test
    void 阈值非正数时不限流() {
        RateLimiter limiter = new RateLimiter();
        assertTrue(limiter.tryAcquire("any", 0, BASE));
        assertTrue(limiter.tryAcquire("any", 0, BASE));
    }
}
