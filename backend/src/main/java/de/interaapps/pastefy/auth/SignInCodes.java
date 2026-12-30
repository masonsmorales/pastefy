package de.interaapps.pastefy.auth;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Single-use codes that carry a new session from a provider's callback to the browser.
 * <p>
 * The callback used to redirect to {@code /auth?key=<session key>}, which put the session key in browser history and
 * in any proxy or server access log. Now it redirects to {@code /auth?code=<code>}; the page trades the code for the
 * key with {@code POST /api/v2/auth/exchange}. A code works once and only for 60 seconds, so a logged copy is useless.
 */
public final class SignInCodes {
    private static final long TTL_MILLIS = 60_000;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Map<String, Entry> CODES = new ConcurrentHashMap<>();

    private SignInCodes() {
    }

    public static String issue(String sessionKey) {
        long now = System.currentTimeMillis();
        CODES.values().removeIf(e -> e.expiresAt <= now);
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String code = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        CODES.put(code, new Entry(sessionKey, now + TTL_MILLIS));
        return code;
    }

    /** Returns the session key and forgets the code, or null when the code is unknown, used or expired. */
    public static String redeem(String code) {
        if (code == null) return null;
        Entry e = CODES.remove(code);
        if (e == null || e.expiresAt <= System.currentTimeMillis()) return null;
        return e.sessionKey;
    }

    private static final class Entry {
        final String sessionKey;
        final long expiresAt;

        Entry(String sessionKey, long expiresAt) {
            this.sessionKey = sessionKey;
            this.expiresAt = expiresAt;
        }
    }
}
