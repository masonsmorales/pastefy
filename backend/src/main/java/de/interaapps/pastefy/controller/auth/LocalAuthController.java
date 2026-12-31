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
import de.interaapps.pastefy.model.requests.auth.PasswordResetRequest;
import de.interaapps.pastefy.model.requests.auth.RegisterRequest;
import de.interaapps.pastefy.model.responses.auth.LocalAuthResponse;
import org.javawebstack.http.router.Exchange;
import org.javawebstack.http.router.router.annotation.PathPrefix;
import org.javawebstack.http.router.router.annotation.With;
import org.javawebstack.http.router.router.annotation.params.Attrib;
import org.javawebstack.http.router.router.annotation.params.Body;
import org.javawebstack.http.router.router.annotation.verbs.Post;
import org.javawebstack.orm.Repo;

import java.util.logging.Logger;

@PathPrefix("/api/v2/auth/local")
public class LocalAuthController extends HttpController {

    @Post("/login")
    @With({"local-auth-enabled"})
    public LocalAuthResponse login(Exchange exchange, @Body LocalLoginRequest request) {
        LocalAuth localAuth = Pastefy.getInstance().getLocalAuth();
        // Longer usernames can't exist; refuse them before they're looked up or kept in the lockout counts
        if (request.username != null && request.username.length() > LocalAuth.MAX_SIGN_IN_USERNAME_LENGTH) {
            exchange.status(401);
            return LocalAuthResponse.error("Invalid username or password");
        }
        String username = LocalAuth.normalizeUsername(request.username);
        String ipKey = "ip:" + de.interaapps.pastefy.helper.net.ClientAddress.of(exchange);
        // Per account and client address: wrong passwords from someone else's address can't lock the account
        String userKey = "user:" + username + "@" + de.interaapps.pastefy.helper.net.ClientAddress.of(exchange);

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
        Pastefy.getInstance().getSessionPolicy().start(authKey, request.remember);
        authKey.save();

        LocalAuthResponse response = new LocalAuthResponse();
        response.success = true;
        response.key = authKey.getKey();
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

        String problem = LocalAuth.validateNewPassword(request.newPassword);
        if (problem == null && request.newPassword.equals(request.currentPassword))
            problem = "New password must be different from the current one";
        if (problem != null) {
            exchange.status(400);
            return LocalAuthResponse.error(problem);
        }

        // Signs out other browser sessions; keeps this one and any API keys
        LocalAuth.setPassword(user, request.newPassword, authKey.id);

        LocalAuthResponse response = new LocalAuthResponse();
        response.success = true;
        return response;
    }

    @Post("/register")
    @With({"local-auth-enabled", "local-registration-enabled"})
    public LocalAuthResponse register(Exchange exchange, @Body RegisterRequest request) {
        LocalAuth localAuth = Pastefy.getInstance().getLocalAuth();
        String ipKey = "ip:" + de.interaapps.pastefy.helper.net.ClientAddress.of(exchange);
        if (localAuth.getRegistrationLimiter().isBlocked(ipKey)) {
            exchange.status(429);
            return LocalAuthResponse.error("Too many registrations from your network. Try again later.");
        }
        localAuth.getRegistrationLimiter().recordFailure(ipKey); // counts every attempt

        String username = LocalAuth.normalizeUsername(request.username);
        String email = LocalAuth.normalizeEmail(request.email);

        if (!LocalAuth.isValidUsername(username)) {
            exchange.status(400);
            return LocalAuthResponse.error("Usernames are 3 to 32 characters: letters, numbers, dots, dashes and underscores, starting with a letter or number");
        }
        if (!LocalAuth.isValidEmail(email)) {
            exchange.status(400);
            return LocalAuthResponse.error("Enter a valid email address");
        }
        String problem = LocalAuth.validateNewPassword(request.password);
        if (problem != null) {
            exchange.status(400);
            return LocalAuthResponse.error(problem);
        }
        if (LocalAuth.findLocalUser(username) != null) {
            exchange.status(409);
            return LocalAuthResponse.error("That username is taken");
        }
        if (LocalAuth.findLocalUserByEmail(email) != null) {
            exchange.status(409);
            return LocalAuthResponse.error("An account already uses that email. Use \"Forgot password?\" to reset it.");
        }

        boolean awaiting = Pastefy.getInstance().getConfig().get("pastefy.grantaccessrequired", "false").equalsIgnoreCase("true");
        User user = LocalAuth.createLocalUser(username, email, request.password, awaiting ? User.Type.AWAITING_ACCESS : User.Type.USER);

        AuthKey authKey = new AuthKey();
        authKey.userId = user.id;
        // A new account starts with a session that ends when the browser closes
        Pastefy.getInstance().getSessionPolicy().start(authKey, false);
        authKey.save();

        LocalAuthResponse response = new LocalAuthResponse();
        response.success = true;
        response.key = authKey.getKey();
        return response;
    }

    @Post("/password-reset/request")
    @With({"local-auth-enabled", "password-reset-enabled"})
    public LocalAuthResponse requestPasswordReset(Exchange exchange, @Body PasswordResetRequest request) {
        LocalAuth localAuth = Pastefy.getInstance().getLocalAuth();
        String ipKey = "ip:" + de.interaapps.pastefy.helper.net.ClientAddress.of(exchange);
        if (localAuth.getResetIpLimiter().isBlocked(ipKey)) {
            exchange.status(429);
            return LocalAuthResponse.error("Too many reset requests from your network. Try again later.");
        }
        localAuth.getResetIpLimiter().recordFailure(ipKey);

        String email = LocalAuth.normalizeEmail(request.email);
        String emailKey = "email:" + email;
        if (LocalAuth.isValidEmail(email) && !localAuth.getResetEmailLimiter().isBlocked(emailKey)) {
            localAuth.getResetEmailLimiter().recordFailure(emailKey);
            // Lookup and mail happen off the request thread so the response time doesn't reveal whether the account exists
            Pastefy.getInstance().executeAsync(() -> {
                User user = LocalAuth.findLocalUserByEmail(email);
                if (user == null || user.type == User.Type.BLOCKED) return;
                String code = LocalAuth.issueResetCode(user);
                try {
                    Pastefy.getInstance().getMailService().send(email, "Your Pastefy password reset code",
                            "Hello " + user.authId + ",\n\n"
                                    + "Your password reset code is: " + code + "\n\n"
                                    + "It expires in " + LocalAuth.RESET_CODE_TTL.toMinutes() + " minutes. "
                                    + "If you didn't ask to reset your password, you can ignore this email.\n");
                } catch (Exception e) {
                    LOG.warning("Password reset email could not be sent: " + e.getClass().getSimpleName() + ": " + e.getMessage());
                }
            });
        }

        LocalAuthResponse response = new LocalAuthResponse();
        response.success = true;
        response.message = "If an account uses that email, we've sent it a reset code.";
        return response;
    }

    @Post("/password-reset/verify")
    @With({"local-auth-enabled", "password-reset-enabled"})
    public LocalAuthResponse verifyPasswordReset(Exchange exchange, @Body PasswordResetRequest request) {
        User user = LocalAuth.findLocalUserByEmail(LocalAuth.normalizeEmail(request.email));
        if (!LocalAuth.checkResetCode(user, request.code, false)) {
            exchange.status(400);
            return LocalAuthResponse.error("That code is wrong or has expired");
        }
        return new LocalAuthResponse() {{ success = true; }};
    }

    @Post("/password-reset/confirm")
    @With({"local-auth-enabled", "password-reset-enabled"})
    public LocalAuthResponse confirmPasswordReset(Exchange exchange, @Body PasswordResetRequest request) {
        String problem = LocalAuth.validateNewPassword(request.newPassword);
        if (problem != null) {
            exchange.status(400);
            return LocalAuthResponse.error(problem);
        }
        User user = LocalAuth.findLocalUserByEmail(LocalAuth.normalizeEmail(request.email));
        if (!LocalAuth.checkResetCode(user, request.code, true)) {
            exchange.status(400);
            return LocalAuthResponse.error("That code is wrong or has expired");
        }
        LocalAuth.setPassword(user, request.newPassword, null);
        Pastefy.getInstance().getLocalAuth().getUserLimiter().reset("user:" + user.authId + "@" + de.interaapps.pastefy.helper.net.ClientAddress.of(exchange));
        LocalAuthResponse response = new LocalAuthResponse();
        response.success = true;
        response.message = "Your password has been changed. Sign in with the new password.";
        return response;
    }

    private static final Logger LOG = Logger.getLogger("Pastefy-LocalAuth");
}
