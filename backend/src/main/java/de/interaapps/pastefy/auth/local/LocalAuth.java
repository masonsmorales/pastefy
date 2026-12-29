package de.interaapps.pastefy.auth.local;

import de.interaapps.pastefy.model.database.AuthKey;
import de.interaapps.pastefy.model.database.PasswordResetCode;
import de.interaapps.pastefy.model.database.User;
import org.javawebstack.orm.Repo;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;
import java.util.regex.Pattern;

/** Local username/password accounts: sign-in, registration, password reset and the bootstrap admin account. */
public class LocalAuth {
    /** No password rules for now; only an upper bound so a single request can't be made arbitrarily expensive. */
    public static final int MAX_PASSWORD_LENGTH = 1024;
    public static final Duration RESET_CODE_TTL = Duration.ofMinutes(15);
    public static final int RESET_CODE_MAX_ATTEMPTS = 5;

    private static final Pattern USERNAME = Pattern.compile("^[a-z0-9][a-z0-9._-]{2,31}$");
    private static final Pattern EMAIL = Pattern.compile("^[^\\s@\"<>,;:()\\[\\]\\\\]{1,64}@[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?(?:\\.[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?)+$");
    private static final String CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final LoginAttemptLimiter ipLimiter = new LoginAttemptLimiter(20, Duration.ofMinutes(15));
    private final LoginAttemptLimiter userLimiter = new LoginAttemptLimiter(10, Duration.ofMinutes(15));
    private final LoginAttemptLimiter registrationLimiter = new LoginAttemptLimiter(10, Duration.ofHours(1));
    private final LoginAttemptLimiter resetIpLimiter = new LoginAttemptLimiter(10, Duration.ofHours(1));
    private final LoginAttemptLimiter resetEmailLimiter = new LoginAttemptLimiter(3, Duration.ofHours(1));

    public static String normalizeUsername(String username) {
        return username == null ? null : username.trim().toLowerCase(Locale.ROOT);
    }

    public static String normalizeEmail(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }

    public static boolean isValidUsername(String username) {
        return username != null && USERNAME.matcher(username).matches();
    }

    public static boolean isValidEmail(String email) {
        return email != null && email.length() <= 254 && EMAIL.matcher(email).matches();
    }

    /** @return an error message, or null if the password is acceptable. */
    public static String validateNewPassword(String password) {
        if (password == null || password.isEmpty())
            return "Enter a password";
        if (password.length() > MAX_PASSWORD_LENGTH)
            return "Password must be at most " + MAX_PASSWORD_LENGTH + " characters";
        return null;
    }

    public static User findLocalUser(String username) {
        return Repo.get(User.class)
                .where("authProvider", User.AuthenticationProvider.LOCAL)
                .where("authId", username)
                .first();
    }

    public static User findLocalUserByEmail(String email) {
        return Repo.get(User.class)
                .where("authProvider", User.AuthenticationProvider.LOCAL)
                .where("eMail", email)
                .first();
    }

    public LoginAttemptLimiter getIpLimiter() {
        return ipLimiter;
    }

    public LoginAttemptLimiter getUserLimiter() {
        return userLimiter;
    }

    public LoginAttemptLimiter getRegistrationLimiter() {
        return registrationLimiter;
    }

    public LoginAttemptLimiter getResetIpLimiter() {
        return resetIpLimiter;
    }

    public LoginAttemptLimiter getResetEmailLimiter() {
        return resetEmailLimiter;
    }

    /** Creates a local account. Caller has validated username, email and password and checked they're free. */
    public static User createLocalUser(String username, String email, String password, User.Type type, boolean mustChangePassword) {
        User user = new User();
        user.authProvider = User.AuthenticationProvider.LOCAL;
        user.authId = username;
        user.name = username;
        user.eMail = email;
        String unique = username.replaceAll("[^a-zA-Z0-9]", "");
        if (unique.isEmpty()) unique = "user";
        if (unique.length() > 28) unique = unique.substring(0, 28);
        user.uniqueName = unique;
        int i = 1;
        while (User.getByName(user.uniqueName) != null)
            user.uniqueName = unique + i++;
        user.type = type;
        user.passwordHash = PasswordHasher.hash(password);
        user.passwordChangeRequired = mustChangePassword;
        user.save();
        return user;
    }

    /** Sets a new password, clears the forced-change flag and signs out all other browser sessions. */
    public static void setPassword(User user, String newPassword, Integer keepAuthKeyId) {
        user.passwordHash = PasswordHasher.hash(newPassword);
        user.passwordChangeRequired = false;
        user.save();
        var query = Repo.get(AuthKey.class)
                .where("userId", user.id)
                .where("type", AuthKey.Type.USER);
        if (keepAuthKeyId != null)
            query = query.where("id", "!=", keepAuthKeyId);
        query.delete();
    }

    // ---- Password reset codes --------------------------------------------------------------

    /** Creates a new reset code for the user (replacing any earlier one) and returns it in display form. */
    public static String issueResetCode(User user) {
        Repo.get(PasswordResetCode.class).where("userId", user.id).delete();
        StringBuilder sb = new StringBuilder(8);
        for (int i = 0; i < 8; i++)
            sb.append(CODE_ALPHABET.charAt(RANDOM.nextInt(CODE_ALPHABET.length())));
        String code = sb.toString();
        PasswordResetCode rc = new PasswordResetCode();
        rc.userId = user.id;
        rc.codeHash = hashCode(code);
        rc.expiresAt = Timestamp.from(Instant.now().plus(RESET_CODE_TTL));
        rc.attempts = 0;
        rc.save();
        return code.substring(0, 4) + "-" + code.substring(4);
    }

    /**
     * Checks a reset code. A wrong guess counts against the code; after
     * {@link #RESET_CODE_MAX_ATTEMPTS} wrong guesses, or once expired, the code is deleted.
     */
    public static boolean checkResetCode(User user, String code, boolean consume) {
        if (user == null || code == null) return false;
        PasswordResetCode rc = Repo.get(PasswordResetCode.class).where("userId", user.id).first();
        if (rc == null) return false;
        if (rc.expiresAt == null || rc.expiresAt.toInstant().isBefore(Instant.now())
                || (rc.attempts != null && rc.attempts >= RESET_CODE_MAX_ATTEMPTS)) {
            rc.delete();
            return false;
        }
        boolean ok = MessageDigest.isEqual(
                rc.codeHash.getBytes(StandardCharsets.US_ASCII),
                hashCode(normalizeCode(code)).getBytes(StandardCharsets.US_ASCII));
        if (!ok) {
            rc.attempts = (rc.attempts == null ? 0 : rc.attempts) + 1;
            if (rc.attempts >= RESET_CODE_MAX_ATTEMPTS) rc.delete();
            else rc.save();
            return false;
        }
        if (consume) rc.delete();
        return true;
    }

    static String normalizeCode(String code) {
        return code.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
    }

    private static String hashCode(String code) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(code.getBytes(StandardCharsets.US_ASCII)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    // ---- Bootstrap admin -----------------------------------------------------------------------

    /**
     * Creates the local admin account from PASTEFY_LOCAL_ADMIN_PASSWORD if no local account with that
     * username exists yet (fresh installs and databases migrated from upstream Pastefy alike).
     * The admin must change the password at first login. Passwords are never written to the log.
     */
    public static void ensureDefaultAdmin(String username, String configuredPassword) {
        String name = normalizeUsername(username == null || username.isBlank() ? "admin" : username);
        if (!isValidUsername(name)) {
            System.err.println("LOCAL AUTH: invalid PASTEFY_LOCAL_ADMIN_USERNAME, default admin not created");
            return;
        }
        if (findLocalUser(name) != null)
            return;

        if (configuredPassword == null || configuredPassword.isBlank()) {
            System.out.println("LOCAL AUTH: no local admin account '" + name + "' exists. Set PASTEFY_LOCAL_ADMIN_PASSWORD"
                    + " to an initial password and restart to create it (you'll be asked to change it at first login).");
            return;
        }

        createLocalUser(name, null, configuredPassword, User.Type.ADMIN, true);
        System.out.println("LOCAL AUTH: created local admin account '" + name + "' from PASTEFY_LOCAL_ADMIN_PASSWORD."
                + " Change the password at first login, then remove the variable from your configuration.");
    }
}
