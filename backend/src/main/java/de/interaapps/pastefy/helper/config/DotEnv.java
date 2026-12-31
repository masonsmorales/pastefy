package de.interaapps.pastefy.helper.config;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Reads a .env file the way most .env tools do, then adds the real environment on top.
 * <p>
 * The library reader Pastefy used before failed on a line such as {@code FOO="bar" # note} and stopped the server from
 * starting. Here each line is read on its own:
 * <ul>
 *   <li>Blank lines and lines starting with {@code #} are skipped; an optional {@code export } prefix is allowed.</li>
 *   <li>{@code KEY=value}: an unquoted value ends at {@code #} that follows a space or tab, and is trimmed.</li>
 *   <li>{@code KEY="value"}: double quotes allow {@code \"}, {@code \\}, {@code \n} and {@code \t}; {@code KEY='value'}
 *   is taken literally. Only a comment may follow the closing quote.</li>
 *   <li>A line that can't be read is logged as an error with its line number (never its value, which may be a
 *   secret) and skipped, so the rest of the file still applies.</li>
 * </ul>
 * Real environment variables win over .env entries with the same name, as before.
 */
public final class DotEnv {
    private static final Pattern KEY = Pattern.compile("^[A-Za-z_][A-Za-z0-9_.]*$");

    private DotEnv() {
    }

    /** The .env entries (if the file exists) with the real environment on top. */
    public static Map<String, String> load(File file, Map<String, String> environment, Consumer<String> log) {
        Map<String, String> values = new LinkedHashMap<>();
        if (file.isFile()) {
            try {
                values.putAll(parse(Files.readAllLines(file.toPath(), StandardCharsets.UTF_8), file.getName(), log));
            } catch (IOException e) {
                log.accept("CONFIG ERROR: " + file.getName() + " couldn't be read (" + e.getClass().getSimpleName() + "). Its settings aren't used.");
            }
        }
        values.putAll(environment);
        return values;
    }

    public static Map<String, String> load(File file) {
        return load(file, System.getenv(), System.err::println);
    }

    static Map<String, String> parse(List<String> lines, String name, Consumer<String> log) {
        Map<String, String> values = new LinkedHashMap<>();
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).trim();
            if (i == 0 && line.startsWith("\uFEFF")) line = line.substring(1).trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            if (line.startsWith("export ")) line = line.substring("export ".length()).trim();

            int eq = line.indexOf('=');
            String key = eq > 0 ? line.substring(0, eq).trim() : "";
            if (eq <= 0 || !KEY.matcher(key).matches()) {
                log.accept("CONFIG ERROR: " + name + " line " + (i + 1) + " isn't KEY=value. Skipping it.");
                continue;
            }

            String value = readValue(line.substring(eq + 1));
            if (value == null) {
                log.accept("CONFIG ERROR: " + name + " line " + (i + 1) + " (" + key + ") has an unclosed quote or text after the closing quote. Skipping it.");
                continue;
            }
            values.put(key, value);
        }
        return values;
    }

    /** Returns the value, or null when the line can't be read. */
    static String readValue(String raw) {
        String rest = raw.trim();
        if (rest.isEmpty()) return "";

        char quote = rest.charAt(0);
        if (quote == '"' || quote == '\'') {
            StringBuilder out = new StringBuilder();
            int i = 1;
            boolean closed = false;
            while (i < rest.length()) {
                char c = rest.charAt(i);
                if (quote == '"' && c == '\\' && i + 1 < rest.length()) {
                    char next = rest.charAt(i + 1);
                    switch (next) {
                        case 'n': out.append('\n'); break;
                        case 't': out.append('\t'); break;
                        case '"': out.append('"'); break;
                        case '\\': out.append('\\'); break;
                        default: out.append(c).append(next);
                    }
                    i += 2;
                    continue;
                }
                if (c == quote) {
                    closed = true;
                    i++;
                    break;
                }
                out.append(c);
                i++;
            }
            if (!closed) return null;
            String after = rest.substring(i).trim();
            if (!after.isEmpty() && !after.startsWith("#")) return null;
            return out.toString();
        }

        // Unquoted: a # after a space or tab starts a comment
        for (int i = 1; i < rest.length(); i++) {
            if (rest.charAt(i) == '#' && Character.isWhitespace(rest.charAt(i - 1)))
                return rest.substring(0, i).trim();
        }
        return rest;
    }
}
