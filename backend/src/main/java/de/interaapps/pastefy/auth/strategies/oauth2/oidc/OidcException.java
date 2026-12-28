package de.interaapps.pastefy.auth.strategies.oauth2.oidc;

/** Thrown when an OIDC login can't be completed safely. The message is logged, not shown to the browser. */
public class OidcException extends RuntimeException {
    public OidcException(String message) {
        super(message);
    }
}
