package de.interaapps.pastefy.auth;

import de.interaapps.pastefy.model.database.AuthKey;
import org.javawebstack.orm.Repo;
import org.javawebstack.webutils.config.Config;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/**
 * Lifetimes for browser sessions (auth keys of type USER). API keys and third-party access tokens are not affected.
 * <ul>
 *   <li>Without "Remember me": the browser keeps the key only until it closes, and the server ends the session after
 *   {@code PASTEFY_SESSION_IDLE_MINUTES} without a request (default 480, 8 hours) or {@code PASTEFY_SESSION_MAX_HOURS} after
 *   sign-in (default 12), whichever comes first.</li>
 *   <li>With "Remember me": the browser keeps the key across restarts and the server ends the session
 *   {@code PASTEFY_REMEMBER_ME_DAYS} after sign-in (default 30).</li>
 * </ul>
 * Signing out, a password reset and a password change end sessions on the server at once.
 */
public class SessionPolicy {
    private static final Duration TOUCH_INTERVAL = Duration.ofMinutes(1);

    private final Duration idle;
    private final Duration maxAge;
    private final Duration remember;

    public SessionPolicy(Duration idle, Duration maxAge, Duration remember) {
        this.idle = idle;
        this.maxAge = maxAge;
        this.remember = remember;
    }

    public static SessionPolicy from(Config config) {
        return new SessionPolicy(
                Duration.ofMinutes(positive(config, "pastefy.session.idleminutes", 480)),
                Duration.ofHours(positive(config, "pastefy.session.maxhours", 12)),
                Duration.ofDays(positive(config, "pastefy.session.rememberdays", 30)));
    }

    private static int positive(Config config, String key, int def) {
        try {
            int v = Integer.parseInt(config.get(key, String.valueOf(def)).trim());
            return v > 0 ? v : def;
        } catch (NumberFormatException e) {
            return def;
        }
    }

    /** Sets the lifetime of a new browser session. */
    public AuthKey start(AuthKey key, boolean rememberMe) {
        Instant now = Instant.now();
        key.type = AuthKey.Type.USER;
        key.remember = rememberMe;
        key.lastUsedAt = Timestamp.from(now);
        key.expiresAt = Timestamp.from(now.plus(rememberMe ? remember : maxAge));
        return key;
    }

    /**
     * Checks a browser session on use. Returns false, and deletes the key, when it has ended.
     */
    public boolean check(AuthKey key) {
        if (key.type != AuthKey.Type.USER) return true;
        Instant now = Instant.now();

        if (key.expiresAt == null) {
            // Sessions from before 7.0.0 had no end. Treat them as remembered from now on.
            key.remember = true;
            key.expiresAt = Timestamp.from(now.plus(remember));
            key.lastUsedAt = Timestamp.from(now);
            Map<String, Object> update = new HashMap<>();
            update.put("remember", true);
            update.put("expires_at", key.expiresAt);
            update.put("last_used_at", key.lastUsedAt);
            Repo.get(AuthKey.class).where("id", key.id).update(update);
            return true;
        }

        if (now.isAfter(key.expiresAt.toInstant())) {
            key.delete();
            return false;
        }

        boolean remembered = Boolean.TRUE.equals(key.remember);
        if (!remembered && key.lastUsedAt != null && now.isAfter(key.lastUsedAt.toInstant().plus(idle))) {
            key.delete();
            return false;
        }

        if (key.lastUsedAt == null || now.isAfter(key.lastUsedAt.toInstant().plus(TOUCH_INTERVAL))) {
            key.lastUsedAt = Timestamp.from(now);
            Map<String, Object> update = new HashMap<>();
            update.put("last_used_at", key.lastUsedAt);
            Repo.get(AuthKey.class).where("id", key.id).update(update);
        }
        return true;
    }

    /** Deletes browser sessions that have ended. */
    public void purge() {
        Instant now = Instant.now();
        Repo.get(AuthKey.class)
                .where("type", AuthKey.Type.USER)
                .whereNotNull("expiresAt")
                .where("expiresAt", "<", Timestamp.from(now))
                .delete();
        Repo.get(AuthKey.class)
                .where("type", AuthKey.Type.USER)
                .where("remember", false)
                .where("lastUsedAt", "<", Timestamp.from(now.minus(idle)))
                .delete();
    }

    public Duration getIdle() {
        return idle;
    }

    public Duration getMaxAge() {
        return maxAge;
    }

    public Duration getRemember() {
        return remember;
    }
}
