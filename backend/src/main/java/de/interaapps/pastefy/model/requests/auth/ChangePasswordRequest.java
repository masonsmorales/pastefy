package de.interaapps.pastefy.model.requests.auth;

import org.javawebstack.validator.rule.RequiredRule;

public class ChangePasswordRequest {
    @RequiredRule
    public String currentPassword;
    @RequiredRule
    public String newPassword;
}
