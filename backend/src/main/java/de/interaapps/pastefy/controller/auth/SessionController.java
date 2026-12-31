package de.interaapps.pastefy.controller.auth;

import de.interaapps.pastefy.controller.HttpController;
import de.interaapps.pastefy.model.database.AuthKey;
import de.interaapps.pastefy.model.responses.ActionResponse;
import org.javawebstack.http.router.router.annotation.PathPrefix;
import org.javawebstack.http.router.router.annotation.With;
import org.javawebstack.http.router.router.annotation.params.Attrib;
import org.javawebstack.http.router.router.annotation.verbs.Post;

@PathPrefix("/api/v2/auth")
public class SessionController extends HttpController {

    public static class ExchangeRequest {
        public String code;
    }

    public static class ExchangeResponse {
        public boolean success;
        public String key;
    }

    /** Trades the single-use code from a provider sign-in for the session key (see SignInCodes). */
    @Post("/exchange")
    public ExchangeResponse exchange(@org.javawebstack.http.router.router.annotation.params.Body ExchangeRequest request, org.javawebstack.http.router.Exchange exchange) {
        String key = de.interaapps.pastefy.auth.SignInCodes.redeem(request == null ? null : request.code);
        if (key == null)
            throw new de.interaapps.pastefy.exceptions.HTTPException(400, "This sign-in link has expired or was already used. Please sign in again.");
        exchange.header("Cache-Control", "no-store");
        ExchangeResponse response = new ExchangeResponse();
        response.success = true;
        response.key = key;
        return response;
    }

    /** Ends the current browser session on the server, so its key stops working even if a copy of it remains. */
    @Post("/logout")
    @With({"auth"})
    public ActionResponse logout(@Attrib("authkey") AuthKey authKey) {
        ActionResponse response = new ActionResponse();
        if (authKey != null && authKey.type == AuthKey.Type.USER)
            authKey.delete();
        response.success = true;
        return response;
    }
}
