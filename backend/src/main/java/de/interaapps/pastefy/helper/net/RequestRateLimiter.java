package de.interaapps.pastefy.helper.net;

import de.interaapps.pastefy.exceptions.HTTPException;
import org.javawebstack.http.router.Exchange;
import org.javawebstack.http.router.handler.Middleware;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-client request limit (RATELIMITER_LIMIT requests per RATELIMITER_MILLIS), keyed by {@link ClientAddress}.
 * <p>
 * Replaces the library's limiter, which keyed on the raw {@code X-Forwarded-For} header whenever a request carried
 * one, so any client could get a fresh limit on every request by writing a new value there.
 */
public class RequestRateLimiter implements Middleware {
    private final long windowMillis;
    private final int limit;
    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    public RequestRateLimiter(long windowMillis, int limit) {
        this.windowMillis = Math.max(1, windowMillis);
        this.limit = Math.max(1, limit);
        Thread cleaner = new Thread(() -> {
            while (true) {
                try {
                    Thread.sleep(Math.max(60_000, this.windowMillis));
                } catch (InterruptedException e) {
                    return;
                }
                long now = System.currentTimeMillis();
                windows.values().removeIf(w -> w.start + this.windowMillis <= now);
            }
        }, "pastefy-rate-limit-cleaner");
        cleaner.setDaemon(true);
        cleaner.start();
    }

    @Override
    public Object handle(Exchange exchange) {
        String key = ClientAddress.of(exchange);
        long now = System.currentTimeMillis();
        Window w = windows.compute(key, (k, old) -> old == null || old.start + windowMillis <= now ? new Window(now) : old);
        int used;
        synchronized (w) {
            used = ++w.count;
        }
        exchange.header("X-Rate-Limit-Limit", String.valueOf(limit));
        exchange.header("X-Rate-Limit-Remaining", String.valueOf(Math.max(0, limit - used)));
        exchange.header("X-Rate-Limit-Reset", String.valueOf((w.start + windowMillis) / 1000));
        if (used > limit)
            throw new HTTPException(429, "Too many requests. Try again in a few seconds.");
        return null;
    }

    private static final class Window {
        final long start;
        int count;

        Window(long start) {
            this.start = start;
        }
    }
}
