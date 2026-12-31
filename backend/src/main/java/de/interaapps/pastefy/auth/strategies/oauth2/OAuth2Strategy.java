package de.interaapps.pastefy.auth.strategies.oauth2;

import de.interaapps.pastefy.auth.strategies.Strategy;
import de.interaapps.pastefy.auth.strategies.oauth2.oidc.OidcLoginFlow;
import de.interaapps.pastefy.auth.strategies.oauth2.oidc.OidcProvider;
import de.interaapps.pastefy.exceptions.HTTPException;
import org.javawebstack.http.router.Exchange;
import org.javawebstack.http.router.HTTPRouter;

import java.util.HashMap;
import java.util.Map;

public class OAuth2Strategy extends Strategy {

    private Map<String, OAuth2Provider> providers = new HashMap<>();
    private HttpCallbackHandler httpCallbackHandler;
    private String host;
    private final OidcLoginFlow oidcLoginFlow;


    public OAuth2Strategy(String host) {

        this.host = host;
        this.oidcLoginFlow = new OidcLoginFlow(host);
    }

    public OAuth2Strategy use(String name, OAuth2Provider oAuth2Provider) {
        providers.put(name, oAuth2Provider);
        return this;
    }

    public void createRoutes(String prefixUrl, HTTPRouter httpRouter) {
        providers.forEach((name, oauth2) -> {
            final String callbackUrl = prefixUrl + "/" + name + "/callback";

            if (oauth2 instanceof OidcProvider) {
                // OIDC providers: state + nonce + PKCE, bound to the browser by cookie
                final OidcProvider oidc = (OidcProvider) oauth2;
                final String cookiePath = prefixUrl + "/" + name;
                httpRouter.get(prefixUrl + "/" + name, e -> {
                    oidcLoginFlow.start(e, name, oidc, host + callbackUrl, cookiePath);
                    setRememberCookie(e, prefixUrl);
                    return "";
                });
                httpRouter.get(callbackUrl, e -> {
                    OAuth2Callback callback = oidcLoginFlow.finish(e, name, oidc, host + callbackUrl, cookiePath);
                    if (callback == null)
                        throw new HTTPException(400, "Sign-in failed or was cancelled. Please try again.");
                    return httpCallbackHandler.handle(e, callback, name);
                });
                return;
            }

            // Plain OAuth 2.0 providers (Discord, GitHub, Twitch, InteraApps, custom): a single-use state value bound to the
            // browser by cookie stops another site from finishing a sign-in in the visitor's browser (login CSRF)
            final String cookiePath = prefixUrl + "/" + name;
            httpRouter.get(prefixUrl + "/" + name, e -> {
                String state = newState();
                String url = oauth2.redirect(host + callbackUrl);
                e.redirect(url + (url.contains("?") ? "&" : "?") + "state=" + state);
                e.socket().addResponseHeader("Set-Cookie", stateCookie(name, state, cookiePath, STATE_TTL_SECONDS));
                setRememberCookie(e, prefixUrl);
                return "";
            });

            httpRouter.get(callbackUrl, e -> {
                String expected = OidcLoginFlow.readCookieValue(e.header("Cookie"), STATE_COOKIE_PREFIX + name);
                e.socket().addResponseHeader("Set-Cookie", stateCookie(name, "", cookiePath, 0));
                String state = e.query("state");
                if (expected == null || expected.isEmpty() || state == null
                        || !java.security.MessageDigest.isEqual(expected.getBytes(java.nio.charset.StandardCharsets.US_ASCII), state.getBytes(java.nio.charset.StandardCharsets.US_ASCII)))
                    throw new HTTPException(400, "Sign-in failed or was cancelled. Please try again.");
                if (e.query("error") != null || e.query("code") == null || e.query("code").isBlank())
                    throw new HTTPException(400, "Sign-in failed or was cancelled. Please try again.");
                OAuth2Callback callback;
                try {
                    callback = oauth2.callback(e.getQueryParameters(), host + callbackUrl);
                } catch (RuntimeException ex) {
                    throw new HTTPException(400, "Sign-in failed or was cancelled. Please try again.");
                }
                if (callback == null || callback.getAccessToken() == null || callback.getAccessToken().isBlank())
                    throw new HTTPException(400, "Sign-in failed or was cancelled. Please try again.");
                return httpCallbackHandler.handle(e, callback, name);
            });
        });
    }

    public static final String REMEMBER_COOKIE = "pastefy_remember";
    public static final String STATE_COOKIE_PREFIX = "pastefy_oauth_state_";
    private static final int STATE_TTL_SECONDS = 600;
    private static final java.security.SecureRandom RANDOM = new java.security.SecureRandom();

    private static String newState() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String stateCookie(String providerName, String value, String path, int maxAge) {
        return STATE_COOKIE_PREFIX + providerName + "=" + value + "; Path=" + path + "; Max-Age=" + maxAge + "; HttpOnly; SameSite=Lax"
                + (host != null && host.startsWith("https://") ? "; Secure" : "");
    }

    /**
     * Carries the "Remember me" choice through the provider's redirect. It only lengthens the session created for
     * the browser that started the sign-in, so it needs no other protection.
     */
    private void setRememberCookie(Exchange e, String prefixUrl) {
        boolean remember = "true".equalsIgnoreCase(e.query("remember", "false"));
        e.socket().addResponseHeader("Set-Cookie", rememberCookie(remember ? "1" : "", remember ? 600 : 0, prefixUrl));
    }

    public String rememberCookie(String value, int maxAge, String path) {
        return REMEMBER_COOKIE + "=" + value + "; Path=" + path + "; Max-Age=" + maxAge + "; HttpOnly; SameSite=Lax"
                + (host != null && host.startsWith("https://") ? "; Secure" : "");
    }

    /** Reads and clears the "Remember me" choice on the provider's callback. */
    public boolean takeRememberChoice(Exchange e, String prefixUrl) {
        boolean remember = "1".equals(OidcLoginFlow.readCookieValue(e.header("Cookie"), REMEMBER_COOKIE));
        e.socket().addResponseHeader("Set-Cookie", rememberCookie("", 0, prefixUrl));
        return remember;
    }

    public Map<String, OAuth2Provider> getProviders() {
        return providers;
    }

    public void setHttpCallbackHandler(HttpCallbackHandler httpCallbackHandler) {
        this.httpCallbackHandler = httpCallbackHandler;
    }

    public interface HttpCallbackHandler {
        Object handle(Exchange exchange, OAuth2Callback callback, String provider);
    }
}
