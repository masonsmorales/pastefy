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

            httpRouter.get(prefixUrl + "/" + name, e -> {
                e.redirect(oauth2.redirect(host + callbackUrl));
                return "";
            });

            httpRouter.get(callbackUrl, e -> {
                return httpCallbackHandler.handle(e, oauth2.callback(e.getQueryParameters(), host + callbackUrl), name);
            });
        });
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
