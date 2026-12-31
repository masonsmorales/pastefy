package de.interaapps.pastefy.auth.strategies.oauth2.providers;

import com.google.gson.JsonObject;
import de.interaapps.pastefy.auth.strategies.oauth2.oidc.OidcProvider;

import java.util.Map;
import java.util.regex.Pattern;

/**
 * Microsoft identity platform (v2.0) sign-in via OpenID Connect.
 * <p>
 * Tenant ("authority") is configurable:
 * <ul>
 *   <li>consumers (default): personal Microsoft accounts only (outlook.com, hotmail.com, live.com, ...)</li>
 *   <li>common: personal and work/school accounts</li>
 *   <li>organizations, or a tenant ID/domain: work/school accounts</li>
 * </ul>
 * Redirect URI to register: {SERVER_NAME}/api/v2/auth/oauth2/microsoft/callback
 */
public class MicrosoftOAuth2Provider extends OidcProvider {
    private static final Pattern TENANT = Pattern.compile("^[A-Za-z0-9.-]{1,100}$");
    private static final Pattern GUID = Pattern.compile("^[0-9a-fA-F-]{36}$");

    public MicrosoftOAuth2Provider(String clientId, String secret, String tenant) {
        super(clientId, secret, discoveryUrl(tenant));
    }

    private static String discoveryUrl(String tenant) {
        String t = (tenant == null || tenant.isBlank()) ? "consumers" : tenant.trim();
        if (!TENANT.matcher(t).matches())
            throw new IllegalArgumentException("Invalid Microsoft tenant: " + t);
        return "https://login.microsoftonline.com/" + t + "/v2.0/.well-known/openid-configuration";
    }

    @Override
    protected Map<String, String> extraAuthorizationParameters() {
        return Map.of("prompt", "select_account");
    }

    @Override
    protected boolean isValidIssuer(String iss, JsonObject claims) {
        String expected = metadata().get("issuer").getAsString();
        if (expected.contains("{tenantid}")) {
            // common / organizations: issuer is per tenant; take it from the signed tid claim
            if (!claims.has("tid")) return false;
            String tid = claims.get("tid").getAsString();
            if (!GUID.matcher(tid).matches()) return false;
            expected = expected.replace("{tenantid}", tid);
        }
        return expected.equals(iss);
    }
}
