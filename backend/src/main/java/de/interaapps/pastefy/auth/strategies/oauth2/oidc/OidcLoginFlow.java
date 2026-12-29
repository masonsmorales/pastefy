package de.interaapps.pastefy.auth.strategies.oauth2.oidc;

import de.interaapps.pastefy.auth.strategies.oauth2.OAuth2Callback;
import org.javawebstack.http.router.Exchange;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * Runs the browser side of an OIDC login: stores the pending request server side (by state),
 * binds it to the browser with an HttpOnly SameSite=Lax cookie, and on callback checks and
 * consumes it exactly once before the code is exchanged.
 * <p>
 * Pending logins live in memory, so a multi-instance deployment needs sticky sessions.
 */
public class OidcLoginFlow {
    private static final Logger LOG = Logger.getLogger("Pastefy-OIDC");
    private static final Duration TTL = Duration.ofMinutes(10);
    private static final int MAX_PENDING = 10_000;
    private static final String COOKIE_PREFIX = "pastefy_oidc_";

    private final Map<String, PendingAuthorization> pending = new ConcurrentHashMap<>();
    private final boolean secureCookies;

    public OidcLoginFlow(String serverName) {
        this.secureCookies = serverName != null && serverName.startsWith("https://");
    }

    public void start(Exchange exchange, String providerName, OidcProvider provider, String callbackUrl, String cookiePath) {
        purgeExpired();
        if (pending.size() >= MAX_PENDING)
            throw new OidcException("Too many pending logins");

        PendingAuthorization p = provider.begin(providerName, callbackUrl);
        pending.put(p.state, p);

        exchange.header("Set-Cookie", cookie(providerName, p.browserBinding, cookiePath, TTL.toSeconds()));
        exchange.header("Cache-Control", "no-store");
        exchange.redirect(p.authorizationUrl);
    }

    /**
     * @return the verified callback, or null if the login must be rejected (reason is logged).
     */
    public OAuth2Callback finish(Exchange exchange, String providerName, OidcProvider provider, String callbackUrl, String cookiePath) {
        // Always clear the binding cookie
        exchange.header("Set-Cookie", cookie(providerName, "", cookiePath, 0));
        exchange.header("Cache-Control", "no-store");

        String error = exchange.query("error");
        if (error != null) {
            LOG.info("OIDC " + providerName + " login returned error=" + sanitize(error));
            return null;
        }

        String state = exchange.query("state");
        if (state == null) {
            LOG.warning("OIDC " + providerName + " callback without state");
            return null;
        }

        PendingAuthorization p = pending.remove(state); // single use
        if (p == null || !p.provider.equals(providerName) || p.createdAt.plus(TTL).isBefore(Instant.now())) {
            LOG.warning("OIDC " + providerName + " callback with unknown, expired or mismatched state");
            return null;
        }

        String binding = readCookie(exchange.header("Cookie"), COOKIE_PREFIX + providerName);
        if (binding == null || !MessageDigest.isEqual(p.browserBindingHash, OidcProvider.sha256(binding.getBytes(StandardCharsets.US_ASCII)))) {
            LOG.warning("OIDC " + providerName + " callback not bound to the browser that started it");
            return null;
        }

        try {
            return provider.complete(exchange.query("code"), callbackUrl, p);
        } catch (OidcException e) {
            LOG.warning("OIDC " + providerName + " login rejected: " + e.getMessage());
            return null;
        }
    }

    private String cookie(String providerName, String value, String path, long maxAge) {
        return COOKIE_PREFIX + providerName + "=" + value
                + "; Path=" + path
                + "; Max-Age=" + maxAge
                + "; HttpOnly; SameSite=Lax"
                + (secureCookies ? "; Secure" : "");
    }

    public static String readCookieValue(String header, String name) {
        return readCookie(header, name);
    }

    static String readCookie(String header, String name) {
        if (header == null) return null;
        for (String part : header.split(";")) {
            String p = part.trim();
            int eq = p.indexOf('=');
            if (eq > 0 && p.substring(0, eq).equals(name))
                return p.substring(eq + 1);
        }
        return null;
    }

    private void purgeExpired() {
        Instant cutoff = Instant.now().minus(TTL);
        for (Iterator<PendingAuthorization> it = pending.values().iterator(); it.hasNext(); ) {
            if (it.next().createdAt.isBefore(cutoff)) it.remove();
        }
    }

    private static String sanitize(String s) {
        return s.replaceAll("[^A-Za-z0-9_.-]", "").substring(0, Math.min(64, s.replaceAll("[^A-Za-z0-9_.-]", "").length()));
    }
}
