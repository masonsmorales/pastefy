package de.interaapps.pastefy.model.requests.auth;

import org.javawebstack.validator.rule.RequiredRule;

public class LocalLoginRequest {
    @RequiredRule
    public String username;
    @RequiredRule
    public String password;
}
