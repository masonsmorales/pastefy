package de.interaapps.pastefy.auth.local;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory limiter for failed local logins: blocks a key (client IP, or username) after
 * {@code maxFailures} failures inside {@code window}. Successful logins clear the username key.
 */
public class LoginAttemptLimiter {
    private final int maxFailures;
    private final Duration window;
    private final Map<String, Deque<Instant>> failures = new ConcurrentHashMap<>();

    public LoginAttemptLimiter(int maxFailures, Duration window) {
        this.maxFailures = maxFailures;
        this.window = window;
    }

    public boolean isBlocked(String key) {
        Deque<Instant> d = failures.get(key);
        if (d == null) return false;
        synchronized (d) {
            prune(d);
            return d.size() >= maxFailures;
        }
    }

    public void recordFailure(String key) {
        if (failures.size() > 100_000) failures.clear(); // memory guard
        Deque<Instant> d = failures.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (d) {
            prune(d);
            d.addLast(Instant.now());
        }
    }

    public void reset(String key) {
        failures.remove(key);
    }

    private void prune(Deque<Instant> d) {
        Instant cutoff = Instant.now().minus(window);
        while (!d.isEmpty() && d.peekFirst().isBefore(cutoff)) d.pollFirst();
    }
}
