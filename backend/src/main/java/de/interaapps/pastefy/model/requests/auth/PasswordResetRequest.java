package de.interaapps.pastefy.model.requests.auth;

import org.javawebstack.validator.rule.RequiredRule;

/** Used by all three reset steps: request (email), verify (email + code) and confirm (email + code + new password). */
public class PasswordResetRequest {
    @RequiredRule
    public String email;
    public String code;
    public String newPassword;
}
