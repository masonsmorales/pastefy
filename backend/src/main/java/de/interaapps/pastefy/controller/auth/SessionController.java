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
