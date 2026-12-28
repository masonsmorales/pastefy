package de.interaapps.pastefy.auth.strategies.oauth2.providers;

import com.google.gson.JsonObject;
import de.interaapps.pastefy.auth.strategies.oauth2.oidc.OidcProvider;

import java.util.Map;

/**
 * Google sign-in via OpenID Connect (works with personal Google accounts and Workspace accounts).
 * Redirect URI to register: {SERVER_NAME}/api/v2/auth/oauth2/google/callback
 */
public class GoogleOAuth2Provider extends OidcProvider {
    public static final String DISCOVERY_URL = "https://accounts.google.com/.well-known/openid-configuration";

    public GoogleOAuth2Provider(String clientId, String secret) {
        super(clientId, secret, DISCOVERY_URL);
    }

    @Override
    protected Map<String, String> extraAuthorizationParameters() {
        // Lets you pick which signed-in Google account to use
        return Map.of("prompt", "select_account");
    }

    @Override
    protected boolean isValidIssuer(String iss, JsonObject claims) {
        // Google documents both forms for ID tokens
        return "https://accounts.google.com".equals(iss) || "accounts.google.com".equals(iss);
    }
}
