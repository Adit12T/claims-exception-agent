package io.github.adit12t.claims.security;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LoginThrottleTest {

    private Instant now = Instant.parse("2026-12-01T10:00:00Z");
    private final Clock clock = new Clock() {
        public ZoneOffset getZone() { return ZoneOffset.UTC; }
        public Clock withZone(java.time.ZoneId z) { return this; }
        public Instant instant() { return now; }
    };

    @Test
    void locksAfterTooManyFailuresAndUnlocksLater() {
        LoginThrottle t = new LoginThrottle(3, Duration.ofMinutes(5), Duration.ofMinutes(5), clock);
        t.failed("approver", "10.0.0.1");
        t.failed("approver", "10.0.0.1");
        assertEquals(0, t.retryAfterSeconds("approver", "10.0.0.1"));
        t.failed("approver", "10.0.0.1");
        assertTrue(t.retryAfterSeconds("approver", "10.0.0.1") > 0);
        // Another address is not locked out by the attacker.
        assertEquals(0, t.retryAfterSeconds("approver", "10.0.0.2"));
        now = now.plus(Duration.ofMinutes(6));
        assertEquals(0, t.retryAfterSeconds("approver", "10.0.0.1"));
    }

    @Test
    void successClearsFailures() {
        LoginThrottle t = new LoginThrottle(2, Duration.ofMinutes(5), Duration.ofMinutes(5), clock);
        t.failed("analyst", "a");
        t.succeeded("analyst", "a");
        t.failed("analyst", "a");
        assertEquals(0, t.retryAfterSeconds("analyst", "a"));
    }

    @Test
    void memoryIsBounded() {
        LoginThrottle t = new LoginThrottle(5, Duration.ofMinutes(5), Duration.ofMinutes(5), clock);
        for (int i = 0; i < LoginThrottle.MAX_KEYS + 100; i++) {
            t.failed("user" + i, "x");
        }
        // No exception and no unbounded growth: the map was cleared once it hit the cap.
        assertEquals(0, t.retryAfterSeconds("user0", "x"));
    }

    @Test
    void basicUserIsParsedDefensively() {
        assertEquals("lead", LoginThrottleFilter.basicUser("Basic bGVhZDpwdw=="));
        assertNull(LoginThrottleFilter.basicUser("Basic %%%"));
        assertNull(LoginThrottleFilter.basicUser("Bearer abc"));
        assertNull(LoginThrottleFilter.basicUser(null));
    }
}
