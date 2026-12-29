package de.interaapps.pastefy.cli;

import de.interaapps.pastefy.Pastefy;
import de.interaapps.pastefy.auth.local.LocalAuth;
import de.interaapps.pastefy.model.database.User;
import picocli.CommandLine;

import java.io.BufferedReader;
import java.io.Console;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.Callable;

@CommandLine.Command(
        name = "admin",
        mixinStandardHelpOptions = true,
        description = "Manage local accounts",
        subcommands = {AdminCommand.SetPassword.class}
)
public class AdminCommand implements Runnable {
    @Override
    public void run() {
        CommandLine.usage(this, System.out);
    }

    @CommandLine.Command(
            name = "set-password",
            mixinStandardHelpOptions = true,
            description = "Set a local account's password (creates the admin account if it doesn't exist). "
                    + "Prompts without echo; the password is never printed or logged."
    )
    public static class SetPassword implements Callable<Integer> {
        @CommandLine.Option(names = {"-u", "--username"}, description = "Local username (default: PASTEFY_LOCAL_ADMIN_USERNAME or admin)")
        String username;

        @CommandLine.Option(names = "--stdin", description = "Read the password from the first line of standard input instead of prompting (for scripts)")
        boolean stdin;

        @Override
        public Integer call() throws Exception {
            String adminName = LocalAuth.normalizeUsername(Pastefy.getInstance().getConfig()
                    .get("pastefy.localauth.admin.username", LocalAuth.DEFAULT_ADMIN_USERNAME));
            String name = username == null ? adminName : LocalAuth.normalizeUsername(username);
            if (!LocalAuth.isValidUsername(name)) {
                System.err.println("Invalid username: " + name);
                return 2;
            }

            String password;
            if (stdin) {
                BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
                password = in.readLine();
            } else {
                Console console = System.console();
                if (console == null) {
                    System.err.println("No terminal available. Run with -it (docker exec -it ...) or pass --stdin.");
                    return 2;
                }
                char[] first = console.readPassword("New password for '%s': ", name);
                char[] second = console.readPassword("Repeat the password: ");
                if (first == null || second == null || !Arrays.equals(first, second)) {
                    System.err.println("The passwords don't match. Nothing was changed.");
                    return 1;
                }
                password = new String(first);
                Arrays.fill(first, ' ');
                Arrays.fill(second, ' ');
            }

            String problem = LocalAuth.validateNewPassword(password);
            if (problem != null) {
                System.err.println(problem + ". Nothing was changed.");
                return 1;
            }

            User user = LocalAuth.findLocalUser(name);
            if (user == null) {
                if (!name.equals(adminName)) {
                    System.err.println("No local account named '" + name + "'.");
                    return 1;
                }
                user = LocalAuth.createLocalUser(name, null, password, User.Type.ADMIN);
                System.out.println("Created local admin account '" + name + "'.");
            }
            LocalAuth.setPassword(user, password, null);
            System.out.println("Password set for '" + name + "'. Its other sessions were signed out.");
            return 0;
        }
    }
}
