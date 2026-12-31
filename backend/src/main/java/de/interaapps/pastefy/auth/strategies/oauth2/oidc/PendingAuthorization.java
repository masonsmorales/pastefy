package de.interaapps.pastefy.auth.strategies.oauth2.oidc;

import java.time.Instant;

/** Server-side record of an in-flight OIDC login, keyed by state. Single use, short lived. */
public class PendingAuthorization {
    public final String provider;
    public final String state;
    public final String nonce;
    public final String codeVerifier;
    /** Random value placed in an HttpOnly cookie; only its SHA-256 is kept server side. */
    final String browserBinding;
    final byte[] browserBindingHash;
    public final String authorizationUrl;
    public final Instant createdAt;

    PendingAuthorization(String provider, String state, String nonce, String codeVerifier, String browserBinding, String authorizationUrl, Instant createdAt) {
        this.provider = provider;
        this.state = state;
        this.nonce = nonce;
        this.codeVerifier = codeVerifier;
        this.browserBinding = browserBinding;
        this.browserBindingHash = OidcProvider.sha256(browserBinding.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        this.authorizationUrl = authorizationUrl;
        this.createdAt = createdAt;
    }
}
