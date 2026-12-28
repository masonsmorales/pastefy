package de.interaapps.pastefy.model.responses.auth;

import de.interaapps.pastefy.model.responses.ActionResponse;

public class LocalAuthResponse extends ActionResponse {
    public String key;
    public boolean passwordChangeRequired;
    public String message;

    public static LocalAuthResponse error(String message) {
        LocalAuthResponse r = new LocalAuthResponse();
        r.success = false;
        r.message = message;
        return r;
    }
}
