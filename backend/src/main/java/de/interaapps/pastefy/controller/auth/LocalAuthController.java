package de.interaapps.pastefy.controller.auth;

import de.interaapps.pastefy.Pastefy;
import de.interaapps.pastefy.auth.local.LocalAuth;
import de.interaapps.pastefy.auth.local.PasswordHasher;
import de.interaapps.pastefy.controller.HttpController;
import de.interaapps.pastefy.exceptions.PermissionsDeniedException;
import de.interaapps.pastefy.model.database.AuthKey;
import de.interaapps.pastefy.model.database.User;
import de.interaapps.pastefy.model.requests.auth.ChangePasswordRequest;
import de.interaapps.pastefy.model.requests.auth.LocalLoginRequest;
import de.interaapps.pastefy.model.responses.auth.LocalAuthResponse;
import org.javawebstack.http.router.Exchange;
import org.javawebstack.http.router.router.annotation.PathPrefix;
import org.javawebstack.http.router.router.annotation.With;
import org.javawebstack.http.router.router.annotation.params.Attrib;
import org.javawebstack.http.router.router.annotation.params.Body;
import org.javawebstack.http.router.router.annotation.verbs.Post;
import org.javawebstack.orm.Repo;

@PathPrefix("/api/v2/auth/local")
public class LocalAuthController extends HttpController {

    @Post("/login")
    @With({"local-auth-enabled"})
    public LocalAuthResponse login(Exchange exchange, @Body LocalLoginRequest request) {
        LocalAuth localAuth = Pastefy.getInstance().getLocalAuth();
        String username = LocalAuth.normalizeUsername(request.username);
        String ipKey = "ip:" + exchange.remoteAddr();
        String userKey = "user:" + username;

        if (localAuth.getIpLimiter().isBlocked(ipKey) || localAuth.getUserLimiter().isBlocked(userKey)) {
            exchange.status(429);
            return LocalAuthResponse.error("Too many failed sign-in attempts. Try again in 15 minutes.");
        }

        User user = LocalAuth.isValidUsername(username) ? LocalAuth.findLocalUser(username) : null;
        boolean ok = PasswordHasher.verify(request.password, user == null ? null : user.passwordHash);

        if (!ok) {
            localAuth.getIpLimiter().recordFailure(ipKey);
            localAuth.getUserLimiter().recordFailure(userKey);
            exchange.status(401);
            return LocalAuthResponse.error("Invalid username or password");
        }

        if (user.type == User.Type.BLOCKED) {
            exchange.status(403);
            return LocalAuthResponse.error("This account is blocked");
        }

        localAuth.getUserLimiter().reset(userKey);

        AuthKey authKey = new AuthKey();
        authKey.userId = user.id;
        authKey.type = AuthKey.Type.USER;
        authKey.save();

        LocalAuthResponse response = new LocalAuthResponse();
        response.success = true;
        response.key = authKey.getKey();
        response.passwordChangeRequired = user.isPasswordChangeRequired();
        return response;
    }

    @Post("/password")
    @With({"local-auth-enabled", "auth"})
    public LocalAuthResponse changePassword(Exchange exchange, @Body ChangePasswordRequest request, @Attrib("user") User user, @Attrib("authkey") AuthKey authKey) {
        // Only an interactive session may change the password, not API keys or third-party access tokens
        if (authKey == null || authKey.type != AuthKey.Type.USER)
            throw new PermissionsDeniedException();

        if (user.authProvider != User.AuthenticationProvider.LOCAL) {
            exchange.status(400);
            return LocalAuthResponse.error("This account signs in with " + user.authProvider.getName() + " and has no local password");
        }

        LocalAuth localAuth = Pastefy.getInstance().getLocalAuth();
        String userKey = "user:" + user.authId;
        if (localAuth.getUserLimiter().isBlocked(userKey)) {
            exchange.status(429);
            return LocalAuthResponse.error("Too many failed attempts. Try again in 15 minutes.");
        }

        if (!PasswordHasher.verify(request.currentPassword, user.passwordHash)) {
            localAuth.getUserLimiter().recordFailure(userKey);
            exchange.status(400);
            return LocalAuthResponse.error("Current password is incorrect");
        }

        String problem = LocalAuth.validateNewPassword(request.newPassword, user.authId);
        if (problem == null && request.newPassword.equals(request.currentPassword))
            problem = "New password must be different from the current one";
        if (problem != null) {
            exchange.status(400);
            return LocalAuthResponse.error(problem);
        }

        user.passwordHash = PasswordHasher.hash(request.newPassword);
        user.passwordChangeRequired = false;
        user.save();

        // Sign out other browser sessions; keep this one and any API keys
        Repo.get(AuthKey.class)
                .where("userId", user.id)
                .where("type", AuthKey.Type.USER)
                .where("id", "!=", authKey.id)
                .delete();

        LocalAuthResponse response = new LocalAuthResponse();
        response.success = true;
        response.passwordChangeRequired = false;
        return response;
    }
}
