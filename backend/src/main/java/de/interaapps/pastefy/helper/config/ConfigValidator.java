package de.interaapps.pastefy.helper.config;

import de.interaapps.pastefy.helper.files.FileStorage;
import org.javawebstack.webutils.config.Config;

import java.lang.reflect.Field;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Checks the values of Pastefy's environment variables (and their .env entries) at startup.
 * <p>
 * A value that isn't accepted is logged as an error, by variable name, and the variable's default is used instead, so
 * the server keeps running. Values of secrets (passwords, keys, tokens, client secrets, salts) are never logged; none
 * of them is checked here anyway.
 * <p>
 * Before a value is checked, surrounding whitespace and one pair of matching surrounding quotes ("..." or '...') are
 * removed, because Pastefy's .env reader keeps them (so {@code FOO="true"} used to read as {@code "true"}, quotes
 * included). Only the variables listed here are touched, and none of them is free text or a secret. An empty value
 * counts as unset.
 */
public final class ConfigValidator {

    enum Kind {BOOLEAN, INTEGER, SIZE, CHOICE, PATTERN, URL}

    /** One environment variable: its config key, what it accepts and the default the code uses. */
    static final class Setting {
        final String env;
        final String key;
        final Kind kind;
        /** Default as the code reads it; null means "not set" (the feature is off or the code works it out). */
        final String defaultValue;
        /** How the default is described in the log, for defaults the code works out. */
        final String defaultText;
        final long min;
        final long max;
        final List<String> choices;
        final Pattern pattern;
        final String expected;

        private Setting(String env, String key, Kind kind, String defaultValue, String defaultText, long min, long max,
                        List<String> choices, Pattern pattern, String expected) {
            this.env = env;
            this.key = key;
            this.kind = kind;
            this.defaultValue = defaultValue;
            this.defaultText = defaultText;
            this.min = min;
            this.max = max;
            this.choices = choices;
            this.pattern = pattern;
            this.expected = expected;
        }

        String describeDefault() {
            if (defaultText != null) return defaultText;
            return defaultValue == null ? "not set" : defaultValue;
        }
    }

    private static Setting bool(String env, String key, String def) {
        return new Setting(env, key, Kind.BOOLEAN, def, null, 0, 0, null, null, "true or false");
    }

    private static Setting integer(String env, String key, String def, long min, long max) {
        String expected = max == Long.MAX_VALUE ? "a whole number of at least " + min : "a whole number from " + min + " to " + max;
        return new Setting(env, key, Kind.INTEGER, def, null, min, max, null, null, expected);
    }

    private static Setting computedInteger(String env, String key, String defaultText, long min, long max) {
        Setting s = integer(env, key, null, min, max);
        return new Setting(s.env, s.key, s.kind, null, defaultText, s.min, s.max, null, null, s.expected);
    }

    private static Setting choice(String env, String key, String def, String... choices) {
        return new Setting(env, key, Kind.CHOICE, def, null, 0, 0, Arrays.asList(choices), null, "one of " + String.join(", ", choices));
    }

    private static Setting url(String env, String key, String def) {
        return new Setting(env, key, Kind.URL, def, null, 0, 0, null, null, "an http:// or https:// URL");
    }

    private static final long PORT_MAX = 65535;
    private static final long NO_MAX = Long.MAX_VALUE;

    /** Every environment variable Pastefy reads whose value has a fixed form. Free text (names, paths, secrets) isn't checked. */
    static final List<Setting> SETTINGS = Collections.unmodifiableList(Arrays.asList(
            integer("HTTP_SERVER_PORT", "http.server.port", "80", 1, PORT_MAX),
            integer("HTTP_SERVER_MIN_THREADS", "http.server.min.threads", "8", 1, NO_MAX),
            computedInteger("HTTP_SERVER_MIN_MAXTHREADS", "http.server.min.maxthreads", "CPU count x HTTP_SERVER_MIN_MAXTHREADS_CPU_MULTIPLIER", 1, NO_MAX),
            integer("HTTP_SERVER_MIN_MAXTHREADS_CPU_MULTIPLIER", "http.server.min.maxthreadscpumultiplier", "4", 1, NO_MAX),
            url("SERVER_NAME", "server.name", "http://localhost"),

            choice("DATABASE_DRIVER", "database.driver", "none", "mysql", "sqlite"),
            integer("DATABASE_PORT", "database.port", "3306", 1, PORT_MAX),
            integer("DATABASE_POOL_MIN", "database.pool.min", "20", 1, NO_MAX),
            integer("DATABASE_POOL_MAX", "database.pool.max", "50", 1, NO_MAX),
            bool("DATABASE_CUSTOMPARAMS_CACHE_PREP_STMTS", "database.customparams.cachePrepStmts", null),
            integer("DATABASE_CUSTOMPARAMS_PREP_STMT_CACHE_SIZE", "database.customparams.prepStmtCacheSize", null, 0, NO_MAX),
            integer("DATABASE_CUSTOMPARAMS_PREP_STMT_CACHE_SQL_LIMIT", "database.customparams.prepStmtCacheSqlLimit", null, 0, NO_MAX),
            bool("DATABASE_CUSTOMPARAMS_USE_SERVER_PREP_STMTS", "database.customparams.useServerPrepStmts", null),
            bool("DATABASE_CUSTOMPARAMS_CACHE_RESULT_SET_METADATA", "database.customparams.cacheResultSetMetadata", null),
            bool("DATABASE_CUSTOMPARAMS_CACHE_SERVER_CONFIGURATION", "database.customparams.cacheServerConfiguration", null),
            bool("DATABASE_CUSTOMPARAMS_MAINTAIN_TIME_STATS", "database.customparams.maintainTimeStats", null),
            bool("PASTEFY_AUTOMIGRATE", "pastefy.automigrate", "true"),

            new Setting("OAUTH2_MICROSOFT_TENANT", "oauth2.microsoft.tenant", Kind.PATTERN, "consumers", null, 0, 0, null,
                    Pattern.compile("^[A-Za-z0-9.-]{1,100}$"), "consumers, common, organizations, a tenant ID or a domain"),
            url("OAUTH2_OIDC_AUTH_ENDPOINT", "oauth2.oidc.authendpoint", null),
            url("OAUTH2_OIDC_TOKEN_ENDPOINT", "oauth2.oidc.tokenendpoint", null),
            url("OAUTH2_OIDC_USERINFO_ENDPOINT", "oauth2.oidc.userinfoendpoint", null),

            bool("PASTEFY_LOCAL_AUTH", "pastefy.localauth", "true"),
            bool("PASTEFY_LOCAL_REGISTRATION", "pastefy.localauth.registration", "true"),
            integer("PASTEFY_SESSION_IDLE_MINUTES", "pastefy.session.idleminutes", "480", 1, NO_MAX),
            integer("PASTEFY_SESSION_MAX_HOURS", "pastefy.session.maxhours", "12", 1, NO_MAX),
            integer("PASTEFY_REMEMBER_ME_DAYS", "pastefy.session.rememberdays", "30", 1, NO_MAX),
            new Setting("PASTEFY_UPLOAD_MAX_SIZE", "pastefy.upload.maxsize", Kind.SIZE, "10MB", null, 0, 0, null, null,
                    "a size such as 10MB, 512KB, 1GB or a number of bytes (0 turns uploads off)"),
            new Setting("PASTEFY_PASTE_MAX_SIZE", "pastefy.paste.maxsize", Kind.SIZE, "10MB", null, 0, 0, null, null,
                    "a size such as 10MB, 512KB, 1GB or a number of bytes (0 means no limit)"),
            new Setting("PASTEFY_TRUSTED_PROXIES", "pastefy.trustedproxies", Kind.PATTERN, null, null, 0, 0, null,
                    Pattern.compile("^\\s*[0-9A-Fa-f:.]+(/[0-9]{1,3})?(\\s*,\\s*[0-9A-Fa-f:.]+(/[0-9]{1,3})?)*\\s*,?\\s*$"),
                    "a comma-separated list of IP addresses or CIDR ranges, such as 172.16.0.0/12,127.0.0.1"),

            choice("SMTP_SECURITY", "smtp.security", "starttls", "starttls", "ssl", "none"),
            computedInteger("SMTP_PORT", "smtp.port", "587, or 465 when SMTP_SECURITY is ssl", 1, PORT_MAX),

            bool("PASTEFY_LOGIN_REQUIRED", "pastefy.loginrequired", "false"),
            bool("PASTEFY_LOGIN_REQUIRED_CREATE", "pastefy.loginrequired.create", "false"),
            bool("PASTEFY_LOGIN_REQUIRED_READ", "pastefy.loginrequired.read", "false"),
            bool("PASTEFY_GRANT_ACCESS_REQUIRED", "pastefy.grantaccessrequired", "false"),
            bool("PASTEFY_LIST_PASTES", "pastefy.listpastes", "false"),
            bool("PASTEFY_PUBLIC_STATS", "pastefy.publicstats", "false"),
            bool("PASTEFY_PUBLIC_PASTES", "pastefy.publicpastes", "true"),
            bool("PASTEFY_ANONYMOUS_TAG_EDITING", "pastefy.tags.anonymousediting", "false"),
            bool("PASTEFY_ENCRYPTION_DEFAULT", "pastefy.encryption.default", "false"),
            bool("PASTEFY_META_TAGS", "pastefy.metatags", "false"),
            integer("PASTEFY_META_TAGS_PREVIEW_LENGTH", "pastefy.metatags.previewlength", "4096", 0, NO_MAX),
            integer("PASTEFY_PAGINATION_PAGE_LIMIT", "pastefy.paginaton.pagelimit", "50", 1, NO_MAX),
            bool("PASTEFY_DEV", "pastefy.dev", "false"),
            integer("RATELIMITER_MILLIS", "ratelimiter.millis", null, 1, NO_MAX),
            integer("RATELIMITER_LIMIT", "ratelimiter.limit", "5", 1, NO_MAX),

            url("ELASTICSEARCH_URL", "elasticsearch.url", null),

            integer("REDIS_PORT", "redis.port", "6379", 1, PORT_MAX),
            integer("REDIS_POOL_MAX", "redis.pool.max", "128", 1, NO_MAX),
            integer("REDIS_POOL_MAX_IDLE", "redis.pool.maxidle", "64", 0, NO_MAX),
            integer("REDIS_POOL_MIN_IDLE", "redis.pool.minidle", "16", 0, NO_MAX),
            bool("REDIS_POOL_TEXT_ON_BORROW", "redis.pool.textonborrow", "true"),
            bool("REDIS_POOL_TEST_WHILE_IDLE", "redis.pool.testwhileitdle", "true"),
            integer("REDIS_POOL_TIME_BETWEEN_EVICTION_MILLIS", "redis.pool.timebetweenevictionrunsmillis", "30000", Integer.MIN_VALUE, Integer.MAX_VALUE),
            integer("REDIS_POOL_MIN_EVICTABLE_IDLE_TIME_MILLIS", "redis.pool.minevictableIdletimemillis", "60000", Integer.MIN_VALUE, Integer.MAX_VALUE),
            integer("REDIS_POOL_TIMEOUT", "redis.pool.timeout", "1000", 0, NO_MAX),

            integer("MINIO_POOL", "minio.pool", "50", 1, NO_MAX),
            integer("MINIO_PASTESIZE_THRESHOLD", "minio.pastesize.threshold", "-1", -1, NO_MAX),

            choice("AI_PROVIDER", "ai.provider", "", "anthropic", "google"),
            integer("AI_ENGAGEMENT_THRESHOLD", "ai.engagement.threshold", "100", 1, NO_MAX),
            integer("AI_JOB_WORKERS", "ai.jobs.workers", "2", 1, NO_MAX),
            integer("AI_JOB_POLL_INTERVAL_MILLIS", "ai.jobs.pollintervalmillis", "5000", 1, NO_MAX),
            bool("AI_JOB_SWEEPER_ENABLED", "ai.jobs.sweeperenabled", "false"),
            integer("AI_JOB_SWEEP_INTERVAL_MILLIS", "ai.jobs.sweepintervalmillis", "300000", 1, NO_MAX),
            integer("AI_JOB_LEASE_SECONDS", "ai.jobs.leaseseconds", "120", 1, NO_MAX),
            integer("AI_JOB_MAX_ATTEMPTS", "ai.jobs.maxattempts", "3", 1, NO_MAX),
            integer("AI_JOB_RETRY_DELAY_SECONDS", "ai.jobs.retrydelayseconds", "60", 0, NO_MAX),

            url("ANALYTICS_CLICKHOUSE_URL", "analytics.clickhouse.url", null),
            bool("ANALYTICS_CLICKHOUSE_AUTOMIGRATE", "analytics.clickhouse.automigrate", "true"),
            integer("ANALYTICS_RETENTION_DAYS", "analytics.retentiondays", "90", 1, NO_MAX),
            integer("ANALYTICS_BATCH_SIZE", "analytics.batchsize", "1000", 1, NO_MAX),
            integer("ANALYTICS_FLUSH_INTERVAL_MILLIS", "analytics.flushintervalmillis", "1000", 1, NO_MAX),
            integer("ANALYTICS_QUEUE_CAPACITY", "analytics.queuecapacity", "100000", 1, NO_MAX),
            integer("ANALYTICS_HTTP_CONNECT_TIMEOUT_MILLIS", "analytics.http.connecttimeoutmillis", "2000", 1, NO_MAX),
            integer("ANALYTICS_HTTP_REQUEST_TIMEOUT_MILLIS", "analytics.http.requesttimeoutmillis", "5000", 1, NO_MAX),
            choice("ANALYTICS_IP_SOURCE", "analytics.ipsource", "direct", "direct", "x-forwarded-for", "xff", "cloudflare", "cf-connecting-ip"),
            bool("ANALYTICS_TRACK_BOTS", "analytics.trackbots", "true")
    ));

    private ConfigValidator() {
    }

    /** Checks the settings, logs each problem to standard error and returns the messages. */
    public static List<String> validate(Config config) {
        return validate(config, System.err::println);
    }

    /** @param log receives one message per problem */
    public static List<String> validate(Config config, Consumer<String> log) {
        List<String> problems = new ArrayList<>();
        for (Setting s : SETTINGS) {
            if (!config.has(s.key)) continue;
            String raw = config.get(s.key);
            if (raw == null) continue;

            String value = unquote(raw.trim()).trim();

            if (value.isEmpty()) {
                // An empty value means "not set"
                unset(config, s.key);
                continue;
            }

            String normalized = check(s, value);
            if (normalized != null) {
                if (!normalized.equals(raw)) config.set(s.key, normalized);
                continue;
            }

            String message = "CONFIG ERROR: " + s.env + "=\"" + printable(value) + "\" isn't valid (expected "
                    + s.expected + "). Using the default instead: " + s.describeDefault() + ".";
            problems.add(message);
            log.accept(message);
            if (s.defaultValue == null) unset(config, s.key);
            else config.set(s.key, s.defaultValue);
        }
        return problems;
    }

    /** Returns the value as the code should read it, or null when it isn't accepted. */
    static String check(Setting s, String value) {
        switch (s.kind) {
            case BOOLEAN: {
                String v = value.toLowerCase(Locale.ROOT);
                return v.equals("true") || v.equals("false") ? v : null;
            }
            case INTEGER: {
                long n;
                try {
                    n = Long.parseLong(value);
                } catch (NumberFormatException e) {
                    return null;
                }
                if (n < s.min || n > s.max || n > Integer.MAX_VALUE || n < Integer.MIN_VALUE) return null;
                return String.valueOf(n);
            }
            case SIZE:
                return FileStorage.parseSize(value) >= 0 ? value : null;
            case CHOICE: {
                String v = value.toLowerCase(Locale.ROOT);
                return s.choices.contains(v) ? v : null;
            }
            case PATTERN:
                return s.pattern.matcher(value).matches() ? value : null;
            case URL:
                return isHttpUrl(value) ? value : null;
            default:
                return value;
        }
    }

    static boolean isHttpUrl(String value) {
        try {
            URI uri = new URI(value);
            String scheme = uri.getScheme();
            return scheme != null
                    && (scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))
                    && uri.getHost() != null && !uri.getHost().isEmpty();
        } catch (Exception e) {
            return false;
        }
    }

    /** Removes one pair of matching surrounding quotes, as .env files allow. */
    public static String unquote(String value) {
        if (value.length() >= 2) {
            char first = value.charAt(0);
            char last = value.charAt(value.length() - 1);
            if ((first == '"' || first == '\'') && first == last)
                return value.substring(1, value.length() - 1);
        }
        return value;
    }

    /** Keeps the log to one readable line, whatever the value holds. */
    private static String printable(String value) {
        String v = value.replaceAll("\\p{Cntrl}", "?").replace("\"", "\\\"");
        return v.length() > 100 ? v.substring(0, 100) + "..." : v;
    }

    @SuppressWarnings("unchecked")
    private static void unset(Config config, String key) {
        try {
            Field field = Config.class.getDeclaredField("config");
            field.setAccessible(true);
            ((Map<String, String>) field.get(config)).remove(key);
        } catch (ReflectiveOperationException | RuntimeException e) {
            // Without access to the map, an empty value is the closest to "not set"
            config.set(key, "");
        }
    }
}
