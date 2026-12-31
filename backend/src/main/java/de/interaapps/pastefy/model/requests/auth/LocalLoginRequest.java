package de.interaapps.pastefy.model.requests.auth;

import org.javawebstack.validator.rule.RequiredRule;

public class LocalLoginRequest {
    @RequiredRule
    public String username;
    @RequiredRule
    public String password;
    /** Keep the session for PASTEFY_REMEMBER_ME_DAYS instead of ending it when the browser closes. */
    public boolean remember = false;
}
