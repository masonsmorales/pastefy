package de.interaapps.pastefy.model.requests.auth;

import org.javawebstack.validator.rule.RequiredRule;

public class RegisterRequest {
    @RequiredRule
    public String username;
    @RequiredRule
    public String email;
    @RequiredRule
    public String password;
}
