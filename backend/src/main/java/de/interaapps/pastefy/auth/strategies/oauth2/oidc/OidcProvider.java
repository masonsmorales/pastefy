package de.interaapps.pastefy.auth.strategies.oauth2.oidc;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import de.interaapps.pastefy.auth.strategies.oauth2.OAuth2Callback;
import de.interaapps.pastefy.auth.strategies.oauth2.OAuth2Profile;
import de.interaapps.pastefy.auth.strategies.oauth2.OAuth2Provider;
import org.javawebstack.abstractdata.AbstractObject;
import org.javawebstack.httpclient.HTTPClient;

import java.math.BigInteger;
import java.net.ProxySelector;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.RSAPublicKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.StringJoiner;
import java.util.concurrent.ConcurrentHashMap;

/**
 * OpenID Connect (OIDC) authorization-code provider with the protections the flow supports:
 * <ul>
 *     <li>PKCE (RFC 7636) with S256 code challenge</li>
 *     <li>state parameter, single-use, bound to the browser by an HttpOnly cookie (see {@link OidcLoginFlow})</li>
 *     <li>nonce, checked against the ID token</li>
 *     <li>ID token signature verified against the provider's published JWKS (RS256 only), plus iss, aud, azp, exp and iat checks</li>
 * </ul>
 * Endpoints come from the provider's discovery document. Provider access/refresh tokens are not kept.
 */
public abstract class OidcProvider implements OAuth2Provider {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Duration HTTP_TIMEOUT = Duration.ofSeconds(10);
    private static final long CLOCK_SKEW_SECONDS = 120;
    private static final long METADATA_TTL_SECONDS = 6 * 60 * 60;
    private static final long JWKS_MIN_REFRESH_SECONDS = 5 * 60;

    protected final String clientId;
    protected final String clientSecret;
    protected final String discoveryUrl;
    protected String[] scopes = {"openid", "email", "profile"};

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(HTTP_TIMEOUT)
            .proxy(ProxySelector.getDefault())
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    private volatile JsonObject metadata;
    private volatile long metadataFetchedAt;
    private final Map<String, PublicKey> jwks = new ConcurrentHashMap<>();
    private volatile long jwksFetchedAt;

    protected OidcProvider(String clientId, String clientSecret, String discoveryUrl) {
        if (clientId == null || clientId.isBlank())
            throw new IllegalArgumentException("OIDC client id is required");
        if (clientSecret == null || clientSecret.isBlank())
            throw new IllegalArgumentException("OIDC client secret is required for " + clientId);
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.discoveryUrl = discoveryUrl;
    }

    public OidcProvider setScopes(String... scopes) {
        this.scopes = scopes;
        return this;
    }

    /** Extra parameters for the authorization request, e.g. prompt=select_account. */
    protected Map<String, String> extraAuthorizationParameters() {
        return Map.of();
    }

    /**
     * Check the ID token's iss claim. Default: exact match with the discovery document's issuer.
     */
    protected boolean isValidIssuer(String iss, JsonObject claims) {
        return iss != null && iss.equals(metadata().get("issuer").getAsString());
    }

    // ---- Authorization request -------------------------------------------------------------

    public PendingAuthorization begin(String providerName, String callbackUrl) {
        String state = randomToken(32);
        String nonce = randomToken(32);
        String codeVerifier = randomToken(48); // 64 chars, within RFC 7636's 43-128
        String browserBinding = randomToken(32);

        Map<String, String> params = new LinkedHashMap<>();
        params.put("response_type", "code");
        params.put("client_id", clientId);
        params.put("redirect_uri", callbackUrl);
        params.put("scope", String.join(" ", scopes));
        params.put("state", state);
        params.put("nonce", nonce);
        params.put("code_challenge", base64Url(sha256(codeVerifier.getBytes(StandardCharsets.US_ASCII))));
        params.put("code_challenge_method", "S256");
        params.putAll(extraAuthorizationParameters());

        String authEndpoint = metadata().get("authorization_endpoint").getAsString();
        String url = authEndpoint + (authEndpoint.contains("?") ? "&" : "?") + formEncode(params);

        return new PendingAuthorization(providerName, state, nonce, codeVerifier, browserBinding, url, Instant.now());
    }

    // ---- Callback ----------------------------------------------------------------------------

    public OAuth2Callback complete(String code, String callbackUrl, PendingAuthorization pending) {
        if (code == null || code.isBlank())
            throw new OidcException("Missing authorization code");

        Map<String, String> form = new LinkedHashMap<>();
        form.put("grant_type", "authorization_code");
        form.put("code", code);
        form.put("redirect_uri", callbackUrl);
        form.put("client_id", clientId);
        form.put("client_secret", clientSecret);
        form.put("code_verifier", pending.codeVerifier);

        JsonObject tokenResponse = postForm(metadata().get("token_endpoint").getAsString(), form);
        if (!tokenResponse.has("id_token"))
            throw new OidcException("Token response has no id_token");

        JsonObject claims = verifyIdToken(tokenResponse.get("id_token").getAsString(), pending.nonce);

        OAuth2Profile profile = new OAuth2Profile();
        profile.id = string(claims, "sub");
        profile.mail = string(claims, "email");
        profile.name = string(claims, "name");
        profile.avatar = string(claims, "picture");

        // Some providers leave name/email out of the ID token; fill gaps from userinfo (same sub only).
        if ((profile.mail == null || profile.name == null) && metadata().has("userinfo_endpoint") && tokenResponse.has("access_token")) {
            try {
                JsonObject info = getJson(metadata().get("userinfo_endpoint").getAsString(), tokenResponse.get("access_token").getAsString());
                if (profile.id.equals(string(info, "sub"))) {
                    if (profile.mail == null) profile.mail = string(info, "email");
                    if (profile.name == null) profile.name = string(info, "name");
                    if (profile.avatar == null) profile.avatar = string(info, "picture");
                }
            } catch (RuntimeException ignored) {
                // Optional enrichment only
            }
        }

        if (profile.name == null || profile.name.isBlank())
            profile.name = profile.mail != null && profile.mail.contains("@") ? profile.mail.substring(0, profile.mail.indexOf('@')) : "user";

        // Provider tokens are not stored: Pastefy only needs the identity.
        return new Callback(this, profile);
    }

    JsonObject verifyIdToken(String idToken, String expectedNonce) {
        String[] parts = idToken.split("\\.");
        if (parts.length != 3)
            throw new OidcException("Malformed ID token");

        JsonObject header = JsonParser.parseString(new String(base64UrlDecode(parts[0]), StandardCharsets.UTF_8)).getAsJsonObject();
        JsonObject claims = JsonParser.parseString(new String(base64UrlDecode(parts[1]), StandardCharsets.UTF_8)).getAsJsonObject();

        if (!"RS256".equals(string(header, "alg")))
            throw new OidcException("Unsupported ID token algorithm");

        PublicKey key = signingKey(string(header, "kid"));
        try {
            Signature sig = Signature.getInstance("SHA256withRSA");
            sig.initVerify(key);
            sig.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
            if (!sig.verify(base64UrlDecode(parts[2])))
                throw new OidcException("Invalid ID token signature");
        } catch (OidcException e) {
            throw e;
        } catch (Exception e) {
            throw new OidcException("Could not verify ID token signature");
        }

        if (!isValidIssuer(string(claims, "iss"), claims))
            throw new OidcException("Unexpected ID token issuer");

        JsonElement aud = claims.get("aud");
        boolean audOk = false;
        int audCount = 0;
        if (aud != null && aud.isJsonArray()) {
            for (JsonElement a : aud.getAsJsonArray()) {
                audCount++;
                if (clientId.equals(a.getAsString())) audOk = true;
            }
        } else if (aud != null) {
            audCount = 1;
            audOk = clientId.equals(aud.getAsString());
        }
        if (!audOk)
            throw new OidcException("ID token audience mismatch");
        if (audCount > 1 && claims.has("azp") && !clientId.equals(string(claims, "azp")))
            throw new OidcException("ID token azp mismatch");

        long now = Instant.now().getEpochSecond();
        if (!claims.has("exp") || claims.get("exp").getAsLong() + CLOCK_SKEW_SECONDS < now)
            throw new OidcException("ID token expired");
        if (claims.has("iat") && claims.get("iat").getAsLong() - CLOCK_SKEW_SECONDS > now)
            throw new OidcException("ID token issued in the future");
        if (claims.has("nbf") && claims.get("nbf").getAsLong() - CLOCK_SKEW_SECONDS > now)
            throw new OidcException("ID token not yet valid");

        if (expectedNonce == null || !MessageDigest.isEqual(expectedNonce.getBytes(StandardCharsets.UTF_8),
                String.valueOf(string(claims, "nonce")).getBytes(StandardCharsets.UTF_8)))
            throw new OidcException("ID token nonce mismatch");

        if (string(claims, "sub") == null || string(claims, "sub").isBlank())
            throw new OidcException("ID token has no subject");

        return claims;
    }

    // ---- Discovery / JWKS ----------------------------------------------------------------------

    protected JsonObject metadata() {
        long now = Instant.now().getEpochSecond();
        JsonObject m = metadata;
        if (m == null || now - metadataFetchedAt > METADATA_TTL_SECONDS) {
            synchronized (this) {
                if (metadata == null || now - metadataFetchedAt > METADATA_TTL_SECONDS) {
                    JsonObject fetched = getJson(discoveryUrl, null);
                    for (String required : new String[]{"issuer", "authorization_endpoint", "token_endpoint", "jwks_uri"}) {
                        if (!fetched.has(required))
                            throw new OidcException("Discovery document missing " + required);
                    }
                    metadata = fetched;
                    metadataFetchedAt = now;
                }
                m = metadata;
            }
        }
        return m;
    }

    private PublicKey signingKey(String kid) {
        PublicKey key = kid == null ? null : jwks.get(kid);
        if (key == null) {
            long now = Instant.now().getEpochSecond();
            synchronized (jwks) {
                if (jwks.isEmpty() || now - jwksFetchedAt > JWKS_MIN_REFRESH_SECONDS)
                    refreshJwks();
            }
            key = kid == null ? (jwks.size() == 1 ? jwks.values().iterator().next() : null) : jwks.get(kid);
        }
        if (key == null)
            throw new OidcException("Unknown ID token signing key");
        return key;
    }

    private void refreshJwks() {
        JsonObject doc = getJson(metadata().get("jwks_uri").getAsString(), null);
        Map<String, PublicKey> fresh = new ConcurrentHashMap<>();
        JsonArray keys = doc.getAsJsonArray("keys");
        if (keys != null) {
            for (JsonElement el : keys) {
                JsonObject k = el.getAsJsonObject();
                if (!"RSA".equals(string(k, "kty")) || !k.has("n") || !k.has("e") || !k.has("kid")) continue;
                if (k.has("use") && !"sig".equals(string(k, "use"))) continue;
                try {
                    RSAPublicKeySpec spec = new RSAPublicKeySpec(
                            new BigInteger(1, base64UrlDecode(string(k, "n"))),
                            new BigInteger(1, base64UrlDecode(string(k, "e"))));
                    fresh.put(string(k, "kid"), KeyFactory.getInstance("RSA").generatePublic(spec));
                } catch (Exception ignored) {
                }
            }
        }
        jwks.clear();
        jwks.putAll(fresh);
        jwksFetchedAt = Instant.now().getEpochSecond();
    }

    // ---- HTTP helpers ----------------------------------------------------------------------------

    protected JsonObject getJson(String url, String bearer) {
        requireHttps(url);
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url))
                .timeout(HTTP_TIMEOUT)
                .header("Accept", "application/json")
                .header("User-Agent", "PastefyOIDCClient/2")
                .GET();
        if (bearer != null) b.header("Authorization", "Bearer " + bearer);
        return send(b.build());
    }

    private JsonObject postForm(String url, Map<String, String> form) {
        requireHttps(url);
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(HTTP_TIMEOUT)
                .header("Accept", "application/json")
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("User-Agent", "PastefyOIDCClient/2")
                .POST(HttpRequest.BodyPublishers.ofString(formEncode(form)))
                .build();
        return send(req);
    }

    private JsonObject send(HttpRequest req) {
        try {
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() / 100 != 2)
                throw new OidcException("HTTP " + res.statusCode() + " from " + req.uri().getHost());
            return JsonParser.parseString(res.body()).getAsJsonObject();
        } catch (OidcException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new OidcException("Interrupted calling " + req.uri().getHost());
        } catch (Exception e) {
            throw new OidcException("Request to " + req.uri().getHost() + " failed: " + e.getClass().getSimpleName());
        }
    }

    private static void requireHttps(String url) {
        if (url == null || !url.startsWith("https://"))
            throw new OidcException("OIDC endpoints must use https");
    }

    // ---- Utilities -------------------------------------------------------------------------------

    static String string(JsonObject o, String key) {
        if (o == null || !o.has(key) || o.get(key).isJsonNull()) return null;
        JsonElement e = o.get(key);
        return e.isJsonPrimitive() ? e.getAsString() : e.toString();
    }

    static String randomToken(int bytes) {
        byte[] b = new byte[bytes];
        RANDOM.nextBytes(b);
        return base64Url(b);
    }

    static byte[] sha256(byte[] in) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(in);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static String base64Url(byte[] b) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    static byte[] base64UrlDecode(String s) {
        return Base64.getUrlDecoder().decode(s);
    }

    private static String formEncode(Map<String, String> params) {
        StringJoiner j = new StringJoiner("&");
        params.forEach((k, v) -> j.add(URLEncoder.encode(k, StandardCharsets.UTF_8) + "=" + URLEncoder.encode(v, StandardCharsets.UTF_8)));
        return j.toString();
    }

    // ---- OAuth2Provider (legacy, stateless) interface: not used for OIDC providers --------------

    @Override
    public OAuth2Callback callback(AbstractObject queryParameters, String callbackUrl) {
        throw new UnsupportedOperationException("OIDC providers use the state-bound flow");
    }

    @Override
    public String redirect(String callbackUrl) {
        throw new UnsupportedOperationException("OIDC providers use the state-bound flow");
    }

    public static class Callback extends OAuth2Callback {
        private final OAuth2Profile profile;

        public Callback(OAuth2Provider provider, OAuth2Profile profile) {
            super(provider, null, null);
            this.profile = profile;
        }

        @Override
        public HTTPClient createApiClient() {
            throw new UnsupportedOperationException("Provider tokens are not retained");
        }

        @Override
        public OAuth2Profile getProfile() {
            return profile;
        }
    }
}
