package de.interaapps.pastefy.auth.local;

import de.interaapps.pastefy.model.database.User;
import org.javawebstack.orm.Repo;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.Locale;
import java.util.regex.Pattern;

/** Local username/password accounts, including the bootstrap admin account. */
public class LocalAuth {
    public static final int MIN_PASSWORD_LENGTH = 12;
    public static final int MAX_PASSWORD_LENGTH = 256;
    private static final Pattern USERNAME = Pattern.compile("^[a-z0-9][a-z0-9._-]{1,31}$");
    private static final String PASSWORD_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789";

    private final LoginAttemptLimiter ipLimiter = new LoginAttemptLimiter(20, Duration.ofMinutes(15));
    private final LoginAttemptLimiter userLimiter = new LoginAttemptLimiter(10, Duration.ofMinutes(15));

    public static String normalizeUsername(String username) {
        return username == null ? null : username.trim().toLowerCase(Locale.ROOT);
    }

    public static boolean isValidUsername(String username) {
        return username != null && USERNAME.matcher(username).matches();
    }

    public static String validateNewPassword(String password, String username) {
        if (password == null || password.length() < MIN_PASSWORD_LENGTH)
            return "Password must be at least " + MIN_PASSWORD_LENGTH + " characters";
        if (password.length() > MAX_PASSWORD_LENGTH)
            return "Password must be at most " + MAX_PASSWORD_LENGTH + " characters";
        if (username != null && password.toLowerCase(Locale.ROOT).contains(username.toLowerCase(Locale.ROOT)))
            return "Password must not contain the username";
        return null;
    }

    public static User findLocalUser(String username) {
        return Repo.get(User.class)
                .where("authProvider", User.AuthenticationProvider.LOCAL)
                .where("authId", username)
                .first();
    }

    public LoginAttemptLimiter getIpLimiter() {
        return ipLimiter;
    }

    public LoginAttemptLimiter getUserLimiter() {
        return userLimiter;
    }

    /**
     * Creates the default admin account if no local account with that username exists.
     * If {@code configuredPassword} is empty, a random one-time password is generated and printed once to the log.
     * Either way the admin must change it at first login.
     */
    public static void ensureDefaultAdmin(String username, String configuredPassword) {
        String name = normalizeUsername(username == null || username.isBlank() ? "admin" : username);
        if (!isValidUsername(name)) {
            System.err.println("LOCAL AUTH: invalid PASTEFY_LOCAL_ADMIN_USERNAME, default admin not created");
            return;
        }
        if (findLocalUser(name) != null)
            return;

        boolean generated = configuredPassword == null || configuredPassword.isBlank();
        String password = generated ? randomPassword(20) : configuredPassword;

        User user = new User();
        user.authProvider = User.AuthenticationProvider.LOCAL;
        user.authId = name;
        user.name = name;
        String unique = name.replaceAll("[^a-zA-Z0-9]", "");
        if (unique.isEmpty()) unique = "admin";
        user.uniqueName = unique;
        int i = 1;
        while (User.getByName(user.uniqueName) != null)
            user.uniqueName = unique + i++;
        user.type = User.Type.ADMIN;
        user.passwordHash = PasswordHasher.hash(password);
        user.passwordChangeRequired = true;
        user.save();

        System.out.println("==================================================================");
        System.out.println(" LOCAL AUTH: created default admin account '" + name + "'");
        if (generated) {
            System.out.println(" Initial password (shown once, change it at first login): " + password);
        } else {
            System.out.println(" Initial password: the value of PASTEFY_LOCAL_ADMIN_PASSWORD");
            System.out.println(" You will be asked to change it at first login; then remove it from your config.");
        }
        System.out.println("==================================================================");
    }

    static String randomPassword(int length) {
        SecureRandom r = new SecureRandom();
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++)
            sb.append(PASSWORD_ALPHABET.charAt(r.nextInt(PASSWORD_ALPHABET.length())));
        return sb.toString();
    }
}
