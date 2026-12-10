package io.github.adit12t.claims.security;

import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.event.AuthenticationFailureBadCredentialsEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Slows password guessing: after {@code maxFailures} bad passwords for one user name from one address, that pair
 * is locked for {@code lockFor}. Keying on the pair means an attacker cannot lock a real user out from elsewhere.
 * Memory is bounded: expired entries are dropped, and the map never grows past {@link #MAX_KEYS}.
 */
public class LoginThrottle {

    static final int MAX_KEYS = 10_000;

    private record Attempts(int failures, Instant firstFailure, Instant lockedUntil) {}

    private final Map<String, Attempts> attempts = new ConcurrentHashMap<>();
    private final int maxFailures;
    private final Duration window;
    private final Duration lockFor;
    private final Clock clock;

    public LoginThrottle(int maxFailures, Duration window, Duration lockFor, Clock clock) {
        this.maxFailures = maxFailures;
        this.window = window;
        this.lockFor = lockFor;
        this.clock = clock;
    }

    /** Seconds until the pair may try again, or 0 when it is not locked. */
    public long retryAfterSeconds(String user, String address) {
        Attempts a = attempts.get(key(user, address));
        Instant now = clock.instant();
        if (a == null || a.lockedUntil() == null || !now.isBefore(a.lockedUntil())) {
            return 0;
        }
        return Duration.between(now, a.lockedUntil()).toSeconds() + 1;
    }

    public void failed(String user, String address) {
        Instant now = clock.instant();
        if (attempts.size() >= MAX_KEYS) {
            evictExpired(now);
            if (attempts.size() >= MAX_KEYS) {
                attempts.clear();
            }
        }
        attempts.compute(key(user, address), (k, a) -> {
            if (a == null || now.isAfter(a.firstFailure().plus(window))
                    || (a.lockedUntil() != null && now.isAfter(a.lockedUntil()))) {
                a = new Attempts(0, now, null);
            }
            int failures = a.failures() + 1;
            return new Attempts(failures, a.firstFailure(), failures >= maxFailures ? now.plus(lockFor) : null);
        });
    }

    public void succeeded(String user, String address) {
        attempts.remove(key(user, address));
    }

    @EventListener
    public void onFailure(AuthenticationFailureBadCredentialsEvent event) {
        failed(String.valueOf(event.getAuthentication().getName()), RequestAddress.current());
    }

    @EventListener
    public void onSuccess(AuthenticationSuccessEvent event) {
        succeeded(event.getAuthentication().getName(), RequestAddress.current());
    }

    private void evictExpired(Instant now) {
        attempts.entrySet().removeIf(e -> now.isAfter(e.getValue().firstFailure().plus(window))
                && (e.getValue().lockedUntil() == null || now.isAfter(e.getValue().lockedUntil())));
    }

    private static String key(String user, String address) {
        return user + "|" + address;
    }
}
