package de.interaapps.pastefy.auth;

import de.interaapps.pastefy.Pastefy;
import de.interaapps.pastefy.auth.strategies.oauth2.OAuth2Profile;
import de.interaapps.pastefy.auth.strategies.oauth2.OAuth2Strategy;
import de.interaapps.pastefy.model.database.AuthKey;
import de.interaapps.pastefy.model.database.User;
import org.javawebstack.http.router.Exchange;
import org.javawebstack.orm.Repo;

public class OAuth2Callback implements OAuth2Strategy.HttpCallbackHandler {
    public Object handle(Exchange exchange, de.interaapps.pastefy.auth.strategies.oauth2.OAuth2Callback callback, String name) {
        User.AuthenticationProvider provider = de.interaapps.pastefy.model.database.User.AuthenticationProvider.getProviderByClass(callback.getProvider().getClass());
        OAuth2Profile profile;
        try {
            profile = callback.getProfile();
        } catch (RuntimeException e) {
            profile = null;
        }
        // A provider that didn't return an account ID (for example after a bad or reused code) must not create or
        // match an account: an empty ID would otherwise make a new blank account on every failed sign-in
        if (profile == null || profile.getId() == null || profile.getId().isBlank())
            throw new de.interaapps.pastefy.exceptions.HTTPException(400, "Sign-in failed or was cancelled. Please try again.");

        User user = Repo.get(User.class).where("authId", profile.getId()).where("authProvider", provider).first();

        if (user == null) {
            user = new de.interaapps.pastefy.model.database.User();
            int i = 1;
            String baseName = profile.getName() == null ? "" : profile.getName().replaceAll("[^a-zA-Z0-9]", "");
            // Names with no ASCII letters/digits (or very long ones) would give an empty or oversized unique name
            if (baseName.isEmpty()) baseName = "user";
            if (baseName.length() > 28) baseName = baseName.substring(0, 28);
            final String uniqueName = baseName;
            user.uniqueName = uniqueName;
            while (Repo.get(de.interaapps.pastefy.model.database.User.class).where("uniqueName", user.uniqueName).first() != null) {
                user.uniqueName = uniqueName + i++;
            }
            user.authId = profile.getId();
            user.authProvider = provider;

            if (Pastefy.getInstance().getConfig().get("pastefy.grantaccessrequired", "false").equalsIgnoreCase("true"))
                user.type = User.Type.AWAITING_ACCESS;
        }

        // On every login the username, avatar and e-mail gets updated
        user.name = profile.getName();
        user.avatar = profile.getAvatar();
        user.eMail = profile.getMail();
        user.save();

        boolean remember = Pastefy.getInstance().getOAuth2Strategy().takeRememberChoice(exchange, "/api/v2/auth/oauth2");

        AuthKey authKey = new AuthKey();
        authKey.refreshToken = callback.getRefreshToken();
        authKey.accessToken = callback.getAccessToken();
        authKey.userId = user.id;
        Pastefy.getInstance().getSessionPolicy().start(authKey, remember);
        authKey.save();

        // A single-use code, not the session key, goes in the address (see SignInCodes)
        exchange.redirect("/auth?code=" + SignInCodes.issue(authKey.getKey()) + (remember ? "&remember=1" : ""));
        return "";
    }
}
