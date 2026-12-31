package de.interaapps.pastefy;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import com.google.gson.Gson;
import de.interaapps.pastefy.ai.PasteAI;
import de.interaapps.pastefy.ai.PasteAIInfoService;
import de.interaapps.pastefy.analytics.AnalyticsService;
import de.interaapps.pastefy.auth.*;
import de.interaapps.pastefy.auth.local.LocalAuth;
import de.interaapps.pastefy.helper.mail.MailService;
import de.interaapps.pastefy.auth.strategies.oauth2.OAuth2Strategy;
import de.interaapps.pastefy.auth.strategies.oauth2.providers.*;
import de.interaapps.pastefy.cli.PastefyCLI;
import de.interaapps.pastefy.controller.AppController;
import de.interaapps.pastefy.controller.HttpController;
import de.interaapps.pastefy.exceptions.*;
import de.interaapps.pastefy.helper.elastic.ElasticMigrator;
import de.interaapps.pastefy.jobs.BackgroundJobService;
import de.interaapps.pastefy.model.database.AuthKey;
import de.interaapps.pastefy.model.database.Paste;
import de.interaapps.pastefy.model.database.User;
import de.interaapps.pastefy.model.plugins.PastefyBackendPlugin;
import de.interaapps.pastefy.model.plugins.PastefyPlugin;
import de.interaapps.pastefy.model.responses.ExceptionResponse;
import io.minio.MinioClient;
import io.undertow.util.FileUtils;
import okhttp3.ConnectionPool;
import okhttp3.OkHttpClient;
import org.javawebstack.http.router.HTTPRouter;
import org.javawebstack.http.router.handler.RequestHandler;
import org.javawebstack.http.router.transformer.response.SerializedResponseTransformer;
import org.javawebstack.orm.ORM;
import org.javawebstack.orm.ORMConfig;
import org.javawebstack.orm.Repo;
import org.javawebstack.orm.connection.MySQL;
import org.javawebstack.orm.connection.SQL;
import org.javawebstack.orm.connection.SQLite;
import org.javawebstack.orm.connection.pool.SQLPool;
import org.javawebstack.orm.exception.ORMConfigurationException;
import org.javawebstack.orm.mapper.AbstractDataTypeMapper;
import org.javawebstack.webutils.config.Config;
import org.javawebstack.webutils.config.EnvFile;
import org.javawebstack.webutils.config.Mapping;
import org.javawebstack.webutils.config.MappingTryout;
import org.javawebstack.webutils.middleware.CORSPolicy;
import org.javawebstack.webutils.middleware.MultipartPolicy;
import picocli.CommandLine;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.JedisPoolConfig;

import java.io.File;
import java.io.IOException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.logging.ConsoleHandler;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;

public class Pastefy {

    private static Pastefy instance;
    private JedisPool redisPool;

    public static Pastefy getInstance() {
        return instance;
    }

    private final Config config;
    private Passport passport;
    private OAuth2Strategy oAuth2Strategy;
    private final HTTPRouter httpRouter;
    private boolean loginRequired = false;
    private boolean loginRequiredForRead = false;
    private boolean loginRequiredForCreate = false;
    private boolean publicPastesEnabled = false;
    private boolean localAuthEnabled = false;
    private boolean localRegistrationEnabled = false;
    private boolean anonymousTagEditing = false;
    private final LocalAuth localAuth = new LocalAuth();
    private MailService mailService;
    private de.interaapps.pastefy.helper.files.FileStorage fileStorage;
    private de.interaapps.pastefy.auth.SessionPolicy sessionPolicy;

    private ElasticsearchClient elasticsearchClient;
    private MinioClient minioClient;

    private PasteAI pasteAI;
    private BackgroundJobService backgroundJobService;
    private PasteAIInfoService pasteAIInfoService;
    private AnalyticsService analyticsService;

    private String homeHTML;

    private final Map<String, PastefyPlugin> plugins = new HashMap<>();

    public final String[] INDEXES = new String[]{"pastefy_pastes"};
    private ArrayList<String> availableIndexes = new ArrayList<>();

    private ExecutorService executor = Executors.newFixedThreadPool(30);

    public Pastefy() {
        config = new Config();

        int cpu = Runtime.getRuntime().availableProcessors();

        // Reads request bodies before they take a worker thread, so stalled uploads can't freeze the server
        de.interaapps.pastefy.helper.net.BufferedUndertowServer undertowHTTPSocketServer = new de.interaapps.pastefy.helper.net.BufferedUndertowServer();
        undertowHTTPSocketServer.setBodyLimit(this::maxRequestBodyBytes);

        httpRouter = new HTTPRouter(undertowHTTPSocketServer);

        initPlugins();

        setupConfig();

        // Read after setupConfig() so HTTP_SERVER_MIN_* take effect; the server only uses this when it starts
        undertowHTTPSocketServer.setMaxThreads(Math.max(config.getInt("http.server.min.threads", 8), config.getInt("http.server.min.maxthreads", cpu * config.getInt("http.server.min.maxthreadscpumultiplier", 4))));
        setupPassport();
        setupModels();
        setupElastic();
        setupMinio();
        setupRedis();
        analyticsService = AnalyticsService.create(this);

        pasteAI = PasteAI.create(this);
        backgroundJobService = new BackgroundJobService(this);
        pasteAIInfoService = new PasteAIInfoService(this, backgroundJobService);
    }

    private void setupRedis() {
        if (!config.has("redis.host")) return;

        String host = config.get("redis.host");
        int port = config.getInt("redis.port", 6379);

        JedisPoolConfig poolConfig = new JedisPoolConfig();
        poolConfig.setMaxTotal(config.getInt("redis.pool.max", 128));
        poolConfig.setMaxIdle(config.getInt("redis.pool.maxidle", 64));
        poolConfig.setMinIdle(config.getInt("redis.pool.minidle", 16));
        poolConfig.setTestOnBorrow(config.get("redis.pool.textonborrow", "true").equalsIgnoreCase("true"));
        poolConfig.setTestWhileIdle(config.get("redis.pool.testwhileitdle", "true").equalsIgnoreCase("true"));
        poolConfig.setMinEvictableIdleTimeMillis(config.getInt("redis.pool.minevictableIdletimemillis", 60000));
        poolConfig.setTimeBetweenEvictionRunsMillis(config.getInt("redis.pool.timebetweenevictionrunsmillis", 30000));
        poolConfig.setNumTestsPerEvictionRun(-1);


        this.redisPool = new JedisPool(poolConfig, host, port, config.getInt("redis.pool.timeout", 1000));
    }

    private void setupMinio() {
        if (!config.has("minio.server") || !config.has("minio.access.key") || !config.has("minio.secret.key")) {
            return;
        }

        OkHttpClient httpClient = new OkHttpClient.Builder()
                .connectionPool(new ConnectionPool(config.getInt("minio.pool", 50), 2, TimeUnit.MINUTES))
                .connectTimeout(4, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build();

        minioClient = MinioClient.builder()
            .region(config.get("minio.region"))
            .endpoint(config.get("minio.server"))
            .credentials(config.get("minio.access.key"), config.get("minio.secret.key"))
            .httpClient(httpClient)
            .build();
    }

    protected void setupConfig() {
        Mapping mapping = new Mapping()
                .map("HTTP_SERVER_MIN_THREADS", "http.server.min.threads")
                .map("HTTP_SERVER_MIN_MAXTHREADS", "http.server.min.maxthreads")
                .map("HTTP_SERVER_MIN_MAXTHREADS_CPU_MULTIPLIER", "http.server.min.maxthreadscpumultiplier")

                .map("OAUTH2_INTERAAPPS_CLIENT_ID", "oauth2.interaapps.id")
                .map("OAUTH2_INTERAAPPS_CLIENT_SECRET", "oauth2.interaapps.secret")
                .map("OAUTH2_TWITCH_CLIENT_ID", "oauth2.twitch.id")
                .map("OAUTH2_TWITCH_CLIENT_SECRET", "oauth2.twitch.secret")
                .map("OAUTH2_GITHUB_CLIENT_ID", "oauth2.github.id")
                .map("OAUTH2_GITHUB_CLIENT_SECRET", "oauth2.github.secret")
                .map("OAUTH2_GOOGLE_CLIENT_ID", "oauth2.google.id")
                .map("OAUTH2_GOOGLE_CLIENT_SECRET", "oauth2.google.secret")
                .map("OAUTH2_DISCORD_CLIENT_ID", "oauth2.discord.id")
                .map("OAUTH2_DISCORD_CLIENT_SECRET", "oauth2.discord.secret")
                .map("OAUTH2_MICROSOFT_CLIENT_ID", "oauth2.microsoft.id")
                .map("OAUTH2_MICROSOFT_CLIENT_SECRET", "oauth2.microsoft.secret")
                .map("OAUTH2_MICROSOFT_TENANT", "oauth2.microsoft.tenant")

                .map("PASTEFY_LOCAL_AUTH", "pastefy.localauth")
                .map("PASTEFY_LOCAL_ADMIN_USERNAME", "pastefy.localauth.admin.username")
                .map("PASTEFY_LOCAL_ADMIN_PASSWORD", "pastefy.localauth.admin.password")
                .map("PASTEFY_LOCAL_ADMIN_PASSWORD_FILE", "pastefy.localauth.admin.passwordfile")
                .map("PASTEFY_LOCAL_REGISTRATION", "pastefy.localauth.registration")

                .map("PASTEFY_SESSION_IDLE_MINUTES", "pastefy.session.idleminutes")
                .map("PASTEFY_SESSION_MAX_HOURS", "pastefy.session.maxhours")
                .map("PASTEFY_REMEMBER_ME_DAYS", "pastefy.session.rememberdays")

                .map("PASTEFY_UPLOAD_MAX_SIZE", "pastefy.upload.maxsize")
                .map("PASTEFY_UPLOAD_DIR", "pastefy.upload.dir")
                .map("PASTEFY_PASTE_MAX_SIZE", "pastefy.paste.maxsize")
                .map("PASTEFY_TRUSTED_PROXIES", "pastefy.trustedproxies")

                .map("SMTP_HOST", "smtp.host")
                .map("SMTP_PORT", "smtp.port")
                .map("SMTP_USERNAME", "smtp.username")
                .map("SMTP_PASSWORD", "smtp.password")
                .map("SMTP_FROM", "smtp.from")
                .map("SMTP_SECURITY", "smtp.security")

                .map("OAUTH2_OIDC_CLIENT_ID", "oauth2.oidc.id")
                .map("OAUTH2_OIDC_CLIENT_SECRET", "oauth2.oidc.secret")
                .map("OAUTH2_OIDC_AUTH_ENDPOINT", "oauth2.oidc.authendpoint")
                .map("OAUTH2_OIDC_TOKEN_ENDPOINT", "oauth2.oidc.tokenendpoint")
                .map("OAUTH2_OIDC_USERINFO_ENDPOINT", "oauth2.oidc.userinfoendpoint")


                .map("PASTEFY_GRANT_ACCESS_REQUIRED", "pastefy.grantaccessrequired")
                .map("PASTEFY_LOGIN_REQUIRED", "pastefy.loginrequired")
                .map("PASTEFY_LOGIN_REQUIRED_CREATE", "pastefy.loginrequired.create")
                .map("PASTEFY_LIST_PASTES", "pastefy.listpastes")
                .map("PASTEFY_PUBLIC_STATS", "pastefy.publicstats")
                .map("PASTEFY_PUBLIC_PASTES", "pastefy.publicpastes")
                .map("PASTEFY_ANONYMOUS_TAG_EDITING", "pastefy.tags.anonymousediting")
                .map("PASTEFY_META_TAGS", "pastefy.metatags")
                .map("PASTEFY_META_TAGS_PREVIEW_LENGTH", "pastefy.metatags.previewlength")
                .map("PASTEFY_CUSTOM_BODY", "pastefy.custombody")
                .map("PASTEFY_CUSTOM_HEADER", "pastefy.customheader")
                .map("PASTEFY_PAGINATION_PAGE_LIMIT", "pastefy.paginaton.pagelimit")
                .map("PASTEFY_DEV", "pastefy.dev")

                .map("PASTEFY_AUTOMIGRATE", "pastefy.automigrate")

                .map("ELASTICSEARCH_URL", "elasticsearch.url")
                 .map("ELASTICSEARCH_USER", "elasticsearch.user")
                .map("ELASTICSEARCH_PASSWORD", "elasticsearch.password")
                .map("ELASTICSEARCH_API_KEY", "elasticsearch.apikey")

                .map("REDIS_HOST", "redis.host")
                .map("REDIS_PORT", "redis.port")
                .map("REDIS_POOL_MAX", "redis.pool.max")
                .map("REDIS_POOL_MAX_IDLE", "redis.pool.maxidle")
                .map("REDIS_POOL_MIN_IDLE", "redis.pool.minidle")
                .map("REDIS_POOL_TEXT_ON_BORROW", "redis.pool.textonborrow")
                .map("REDIS_POOL_TEST_WHILE_IDLE", "redis.pool.testwhileitdle")
                .map("REDIS_POOL_TIME_BETWEEN_EVICTION_MILLIS", "redis.pool.timebetweenevictionrunsmillis")
                .map("REDIS_POOL_MIN_EVICTABLE_IDLE_TIME_MILLIS", "redis.pool.minevictableIdletimemillis")
                .map("REDIS_POOL_TIMEOUT", "redis.pool.timeout")

                .map("MINIO_SERVER", "minio.server")
                .map("MINIO_BUCKET", "minio.bucket")
                .map("MINIO_ACCESS_KEY", "minio.access.key")
                .map("MINIO_SECRET_KEY", "minio.secret.key")
                .map("MINIO_POOL", "minio.pool")

                .map("MINIO_PASTESIZE_THRESHOLD", "minio.pastesize.threshold")

                .map("AI_ANTHROPIC_TOKEN", "ai.antrophic.token")
                .map("AI_GOOGLE_TOKEN", "ai.google.token")
                .map("AI_PROVIDER", "ai.provider")
                .map("AI_MODEL", "ai.model")
                .map("AI_ENGAGEMENT_THRESHOLD", "ai.engagement.threshold")
                .map("AI_JOB_WORKERS", "ai.jobs.workers")
                .map("AI_JOB_POLL_INTERVAL_MILLIS", "ai.jobs.pollintervalmillis")
                .map("AI_JOB_SWEEPER_ENABLED", "ai.jobs.sweeperenabled")
                .map("AI_JOB_SWEEP_INTERVAL_MILLIS", "ai.jobs.sweepintervalmillis")
                .map("AI_JOB_LEASE_SECONDS", "ai.jobs.leaseseconds")
                .map("AI_JOB_MAX_ATTEMPTS", "ai.jobs.maxattempts")
                .map("AI_JOB_RETRY_DELAY_SECONDS", "ai.jobs.retrydelayseconds")

                .map("ANALYTICS_CLICKHOUSE_URL", "analytics.clickhouse.url")
                .map("ANALYTICS_CLICKHOUSE_DATABASE", "analytics.clickhouse.database")
                .map("ANALYTICS_CLICKHOUSE_TABLE", "analytics.clickhouse.table")
                .map("ANALYTICS_CLICKHOUSE_USER", "analytics.clickhouse.user")
                .map("ANALYTICS_CLICKHOUSE_PASSWORD", "analytics.clickhouse.password")
                .map("ANALYTICS_CLICKHOUSE_AUTOMIGRATE", "analytics.clickhouse.automigrate")
                .map("ANALYTICS_RETENTION_DAYS", "analytics.retentiondays")
                .map("ANALYTICS_BATCH_SIZE", "analytics.batchsize")
                .map("ANALYTICS_FLUSH_INTERVAL_MILLIS", "analytics.flushintervalmillis")
                .map("ANALYTICS_QUEUE_CAPACITY", "analytics.queuecapacity")
                .map("ANALYTICS_HTTP_CONNECT_TIMEOUT_MILLIS", "analytics.http.connecttimeoutmillis")
                .map("ANALYTICS_HTTP_REQUEST_TIMEOUT_MILLIS", "analytics.http.requesttimeoutmillis")
                .map("ANALYTICS_IP_HASH_SALT", "analytics.iphashsalt")
                .map("ANALYTICS_IP_SOURCE", "analytics.ipsource")
                .map("ANALYTICS_IP_HEADER", "analytics.ipheader")
                .map("ANALYTICS_GEOIP_MMDB_PATH", "analytics.geoip.mmdbpath")
                .map("ANALYTICS_TRACK_BOTS", "analytics.trackbots")

                .map("DATABASE_CUSTOMPARAMS_CACHE_PREP_STMTS", "database.customparams.cachePrepStmts")
                .map("DATABASE_CUSTOMPARAMS_PREP_STMT_CACHE_SIZE", "database.customparams.prepStmtCacheSize")
                .map("DATABASE_CUSTOMPARAMS_PREP_STMT_CACHE_SQL_LIMIT", "database.customparams.prepStmtCacheSqlLimit")
                .map("DATABASE_CUSTOMPARAMS_USE_SERVER_PREP_STMTS", "database.customparams.useServerPrepStmts")
                .map("DATABASE_CUSTOMPARAMS_CACHE_RESULT_SET_METADATA", "database.customparams.cacheResultSetMetadata")
                .map("DATABASE_CUSTOMPARAMS_CACHE_SERVER_CONFIGURATION", "database.customparams.cacheServerConfiguration")
                .map("DATABASE_CUSTOMPARAMS_MAINTAIN_TIME_STATS", "database.customparams.maintainTimeStats");

        getBackendPlugins().forEach(p -> p.customConfigMapping(mapping));

        // .env entries (read line by line; a bad line is logged and skipped) with the real environment on top
        config.add(new EnvFile(de.interaapps.pastefy.helper.config.DotEnv.load(new File(".env"))), new MappingTryout(mapping, Config::basicEnvMapping));
        // Log unaccepted values (by variable name) and fall back to each variable's default; see ConfigValidator
        de.interaapps.pastefy.helper.config.ConfigValidator.validate(config);

        loginRequired = config.get("pastefy.loginrequired", "false").toLowerCase(Locale.ROOT).equals("true");

        sessionPolicy = de.interaapps.pastefy.auth.SessionPolicy.from(config);

        java.util.List<String> badProxies = de.interaapps.pastefy.helper.net.ClientAddress.configure(config.get("pastefy.trustedproxies", ""));
        if (!badProxies.isEmpty())
            System.err.println("CONFIG ERROR: PASTEFY_TRUSTED_PROXIES has entries that aren't IP addresses or CIDR ranges: " + String.join(", ", badProxies) + ". They are ignored.");
        if (de.interaapps.pastefy.helper.net.ClientAddress.hasTrustedProxies())
            System.out.println("CLIENT ADDRESSES: read from X-Forwarded-For on connections from PASTEFY_TRUSTED_PROXIES");

        String uploadMax = config.get("pastefy.upload.maxsize", "10MB");
        long uploadMaxBytes = de.interaapps.pastefy.helper.files.FileStorage.parseSize(uploadMax);
        if (uploadMaxBytes < 0) {
            System.err.println("PASTEFY_UPLOAD_MAX_SIZE '" + uploadMax + "' can't be read (use for example 10MB, 512KB or a number of bytes). Using 10MB.");
            uploadMaxBytes = de.interaapps.pastefy.helper.files.FileStorage.DEFAULT_MAX_SIZE;
        }
        fileStorage = new de.interaapps.pastefy.helper.files.FileStorage(config.get("pastefy.upload.dir", "uploads"), uploadMaxBytes);
        // Largest text paste; 0 means no limit (upstream behavior). Checked again by ConfigValidator.
        pasteMaxBytes = de.interaapps.pastefy.helper.files.FileStorage.parseSize(config.get("pastefy.paste.maxsize", "10MB"));
        if (pasteMaxBytes < 0) pasteMaxBytes = de.interaapps.pastefy.helper.files.FileStorage.DEFAULT_MAX_SIZE;
        loginRequiredForCreate = loginRequired || config.get("pastefy.loginrequired.create", "false").toLowerCase(Locale.ROOT).equals("true");
        // Reading needs sign-in only when the whole site does (PASTEFY_LOGIN_REQUIRED)
        loginRequiredForRead = loginRequired;
        publicPastesEnabled = config.get("pastefy.publicpastes", "true").toLowerCase(Locale.ROOT).equals("true");
        localAuthEnabled = config.get("pastefy.localauth", "true").toLowerCase(Locale.ROOT).equals("true");
        localRegistrationEnabled = localAuthEnabled && config.get("pastefy.localauth.registration", "true").toLowerCase(Locale.ROOT).equals("true");
        // Off by default: only signed-in users may edit tags on public pastes
        anonymousTagEditing = config.get("pastefy.tags.anonymousediting", "false").trim().toLowerCase(Locale.ROOT).equals("true");
        mailService = new MailService(config);
    }

    protected void initPlugins() {
        // Go through plugins folder and register everything
        File pluginsFolder = new File("plugins");
        if (!pluginsFolder.exists() || !pluginsFolder.isDirectory())
            return;

        for (File file : pluginsFolder.listFiles()) {
            File pluginFolder = new File(file.getPath());
            if (!pluginsFolder.exists() || !pluginsFolder.isDirectory())
                continue;

            try {
                PastefyPlugin pastefyPlugin = new PastefyPlugin(pluginFolder.getPath());
                System.out.println("Registered plugin " + pastefyPlugin.config.name);
                plugins.put(pastefyPlugin.config.name, pastefyPlugin);
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
    }

    protected void setupModels() {
        try {
            Supplier<SQL> factory;
            String driverName = config.get("database.driver", "none");
            switch (driverName) {
                case "mysql": {
                    factory = () -> {
                        MySQL sql = new MySQL(
                                config.get("database.host", "localhost"),
                                config.getInt("database.port", 3306),
                                config.get("database.name", "app"),
                                config.get("database.user", "root"),
                                config.get("database.password", "")
                        );

                        if (config.getObject("database.customparams") != null) {
                            config.getObject("database.customparams").forEach((key, value) -> {
                                sql.setCustomParam(key, value.string());
                            });
                        }
                        return sql;
                    };


                    break;
                }
                case "sqlite": {
                    factory = () -> new SQLite(config.get("database.file", "sb.sqlite"));
                    break;
                }
                default: {
                    throw new ORMConfigurationException("Unknown database driver " + driverName);
                }
            }


            // Grows with demand but never shrinks: the library's shrinking races with requests taking connections (NPE under bursts)
            SQLPool sqlPool = new SQLPool(new de.interaapps.pastefy.helper.db.GrowOnlyPoolScaling(config.getInt("database.pool.min", 20), config.getInt("database.pool.max", 50)), factory);


            /*if (this.isDevMode()) sqlPool.addQueryLogger((query, parameters) -> {
                System.out.println(query + " | " + Arrays.toString(parameters));
            });*/

            Handler handler = new ConsoleHandler();
            handler.setLevel(Level.ALL);
            // Logger.getLogger("ORM").addHandler(handler);
            // Logger.getLogger("ORM").setLevel(Level.ALL);
            ORMConfig ormConfig = new ORMConfig()
                    .setTablePrefix("pastefy_")
                    .addTypeMapper(new AbstractDataTypeMapper());

            ORM.register(Paste.class.getPackage(), sqlPool, ormConfig);

            if (config.get("pastefy.automigrate", "true").equals("true")) {
                ORM.autoMigrate();
            }

        } catch (ORMConfigurationException e) {
            e.printStackTrace();
        }

        getBackendPlugins().forEach(PastefyBackendPlugin::setupModels);
    }

    protected void setupElastic() {
        if (config.has("elasticsearch.url")) {
            String host = config.get("elasticsearch.url");

            elasticsearchClient = ElasticsearchClient.of(b -> {
                b = b.host(host);
                if (config.has("elasticsearch.user") && config.has("elasticsearch.password")) {
                    System.out.println("ELASTIC: Using username and password for authentication");
                    b = b.usernameAndPassword(config.get("elasticsearch.user", "elastic"), config.get("elasticsearch.password", "changeme"));
                } else {
                    System.out.println("ELASTIC: Using API key for authentication");
                    b = b.apiKey(config.get("elasticsearch.apikey", "elastic"));
                }
                return b;
            });

            for (String index : INDEXES) {
                try {
                    if (elasticsearchClient.indices().exists(e -> e.index(index)).value()) {
                        availableIndexes.add(index);
                    }
                } catch (IOException e) {
                    System.out.println("ELASTIC: Index " + index + " does not exist");
                }
            }

            if (config.get("pastefy.automigrate", "true").equals("true")) {
                ElasticMigrator elasticMigrator = new ElasticMigrator(this, elasticsearchClient);
                try {
                    elasticMigrator.migrateAll();
                } catch (IOException e) {
                    throw new RuntimeException(e);
                }
            }
        }
    }

    protected void setupPassport() {
        passport = new Passport("/api/v2/auth");
        oAuth2Strategy = new OAuth2Strategy(getConfig().get("server.name", "http://localhost"));
        oAuth2Strategy.setHttpCallbackHandler(new OAuth2Callback());

        if (!getConfig().get("oauth2.interaapps.id", "NONE").equalsIgnoreCase("NONE"))
            oAuth2Strategy.use("interaapps", new InteraAppsOAuth2Provider(getConfig().get("oauth2.interaapps.id"), getConfig().get("oauth2.interaapps.secret")).setScopes("user:read", "contacts.accepted:read"));
        if (!getConfig().get("oauth2.google.id", "NONE").equalsIgnoreCase("NONE"))
            oAuth2Strategy.use("google", new GoogleOAuth2Provider(getConfig().get("oauth2.google.id"), getConfig().get("oauth2.google.secret")));
        if (!getConfig().get("oauth2.microsoft.id", "NONE").equalsIgnoreCase("NONE"))
            oAuth2Strategy.use("microsoft", new MicrosoftOAuth2Provider(getConfig().get("oauth2.microsoft.id"), getConfig().get("oauth2.microsoft.secret"), getConfig().get("oauth2.microsoft.tenant", "consumers")));
        if (!getConfig().get("oauth2.discord.id", "NONE").equalsIgnoreCase("NONE"))
            oAuth2Strategy.use("discord", new DiscordOAuth2Provider(getConfig().get("oauth2.discord.id"), getConfig().get("oauth2.discord.secret")));
        if (!getConfig().get("oauth2.github.id", "NONE").equalsIgnoreCase("NONE"))
            oAuth2Strategy.use("github", new GitHubOAuth2Provider(getConfig().get("oauth2.github.id"), getConfig().get("oauth2.github.secret")));
        if (!getConfig().get("oauth2.twitch.id", "NONE").equalsIgnoreCase("NONE"))
            oAuth2Strategy.use("twitch", new TwitchOAuth2Provider(getConfig().get("oauth2.twitch.id"), getConfig().get("oauth2.twitch.secret")));
        if (!getConfig().get("oauth2.oidc.id", "NONE").equalsIgnoreCase("NONE")) {
            oAuth2Strategy.use("oidc", new CustomOAuth2Provider(
                    getConfig().get("oauth2.oidc.id"),
                    getConfig().get("oauth2.oidc.secret"),
                    getConfig().get("oauth2.oidc.authendpoint"),
                    getConfig().get("oauth2.oidc.tokenendpoint"),
                    getConfig().get("oauth2.oidc.userinfoendpoint")
            ));
        }

        getBackendPlugins().forEach(PastefyBackendPlugin::setupPassport);
        passport.use("oauth2", oAuth2Strategy);
    }

    public void setupServer() {
        httpRouter.port(config.getInt("http.server.port", 80));

        if (config.has("http.server.cors")) {
            httpRouter.beforeInterceptor(new CORSPolicy(config.get("http.server.cors")));
        }

        httpRouter.beforeInterceptor(new MultipartPolicy(config.get("http.server.tmp", null)));

        // Request bodies are read into memory, so refuse ones larger than any paste or upload could be before reading
        httpRouter.beforeInterceptor(exchange -> {
            String length = exchange.header("Content-Length");
            String type = exchange.header("Content-Type");
            boolean multipart = type != null && type.toLowerCase(Locale.ROOT).startsWith("multipart/");
            long overhead = BODY_OVERHEAD_BYTES;
            long textCap = textBodyCap();
            long cap = multipart ? maxRequestBodyBytes() : textCap;
            if (length == null) {
                String chunked = exchange.header("Transfer-Encoding");
                // Only the file upload reads its body as a stream with its own limit
                if (chunked != null && chunked.toLowerCase(Locale.ROOT).contains("chunked") && cap >= 0
                        && !"/api/v2/paste/file".equals(exchange.getPath())) {
                    return rejectBody(exchange, 411, "Send a Content-Length header with this request.");
                }
                return false;
            }
            long n;
            try {
                n = Long.parseLong(length.trim());
            } catch (NumberFormatException e) {
                return rejectBody(exchange, 400, "Invalid Content-Length");
            }
            if (cap >= 0 && n > cap)
                return rejectBody(exchange, 413, "The request is larger than this server accepts ("
                        + de.interaapps.pastefy.helper.files.FileStorage.human(cap - overhead) + ").");
            return false;
        });

        if (fileStorage.isEnabled()) {
            try {
                fileStorage.init();
                System.out.println("FILE UPLOADS: up to " + de.interaapps.pastefy.helper.files.FileStorage.human(fileStorage.getMaxSize())
                        + " per file, stored in " + fileStorage.getRoot());
            } catch (java.io.IOException e) {
                System.err.println("FILE UPLOADS: can't use the upload directory " + fileStorage.getRoot() + " (" + e.getMessage() + "). Uploads will fail until it is writable.");
            }
        } else {
            System.out.println("FILE UPLOADS: turned off (PASTEFY_UPLOAD_MAX_SIZE=0)");
        }
        httpRouter.responseTransformer(new SerializedResponseTransformer().ignoreStrings());

        oAuth2Strategy.getProviders().forEach((name, authService) -> {
            System.out.println("ADDED " + name + " as auth provider");
        });

        httpRouter.exceptionHandler((exchange, throwable) -> {
            if (throwable instanceof RuntimeException) {
                if (throwable.getCause() != null)
                    throwable = throwable.getCause();
            }

            exchange.status(500);

            if (throwable instanceof HTTPException) {
                HTTPException httpException = (HTTPException) throwable;
                exchange.status(httpException.status);
            }
            // A request body that fails its field rules is the client's mistake, not a server error
            if (throwable instanceof org.javawebstack.validator.ValidationException)
                exchange.status(400);

            return new ExceptionResponse(throwable);
        });
        httpRouter.middleware("auth", new AuthMiddleware());
        httpRouter.middleware("admin", new AdminMiddleware());


        httpRouter.middleware("blocked-check", new BlockedMiddleware());
        httpRouter.middleware("awaiting-access-check", new AwaitingAccessMiddleware());

        httpRouter.middleware("auth-login-required-read", exchange -> {
            if (!canReadSignedIn(exchange))
                throw new AuthenticationException();
            return null;
        });
        httpRouter.middleware("auth-login-required-create", exchange -> {
            if (loginRequiredForCreate && (exchange.attrib("user") == null || !((User) exchange.attrib("user")).roleCheck()))
                throw new AuthenticationException();
            return null;
        });

        httpRouter.middleware("local-auth-enabled", exchange -> {
            if (!localAuthEnabled)
                throw new FeatureDisabledException();
            return null;
        });

        httpRouter.middleware("local-registration-enabled", exchange -> {
            if (!localRegistrationEnabled)
                throw new FeatureDisabledException();
            return null;
        });

        httpRouter.middleware("password-reset-enabled", exchange -> {
            if (!isPasswordResetEnabled())
                throw new FeatureDisabledException();
            return null;
        });

        if (localAuthEnabled) {
            System.out.println("ADDED local as auth provider" + (localRegistrationEnabled ? " (registration on)" : "") + (isPasswordResetEnabled() ? " (password reset by email on)" : ""));
            LocalAuth.ensureDefaultAdmin(
                    config.get("pastefy.localauth.admin.username", "admin"),
                    config.get("pastefy.localauth.admin.password", ""),
                    config.get("pastefy.localauth.admin.passwordfile", LocalAuth.DEFAULT_ADMIN_PASSWORD_FILE));
        }

        httpRouter.middleware("public-pastes-endpoint", exchange -> {
            if (!publicPastesEnabled)
                throw new FeatureDisabledException();
            // With PASTEFY_LOGIN_REQUIRED, the public lists (Explore, tags, profiles) need sign-in like a paste does
            if (!canReadSignedIn(exchange))
                throw new AuthenticationException();
            return null;
        });

        if (getConfig().has("ratelimiter.millis"))
            httpRouter.middleware("rate-limiter", new de.interaapps.pastefy.helper.net.RequestRateLimiter(getConfig().getInt("ratelimiter.millis", 5000), getConfig().getInt("ratelimiter.limit", 5)));
        else
            httpRouter.middleware("rate-limiter", e -> null);

        httpRouter.middleware("image-rate-limiter", new de.interaapps.pastefy.helper.net.RequestRateLimiter(5000, 3));

        httpRouter.beforeInterceptor(exchange -> {
            exchange.header("Server", "InteraApps-Pastefy");

            exchange.attrib("loggedIn", false);
            exchange.attrib("user", null);
            String accessToken = null;
            if (exchange.header("x-auth-key") != null)
                accessToken = exchange.header("x-auth-key");

            if (exchange.bearerAuth() != null) {
                accessToken = exchange.bearerAuth();
            } else if (exchange.header("Authorization") != null) {
                if (exchange.header("Authorization").startsWith("Basic ")) {
                    try {
                        String authorization = new String(Base64.getDecoder().decode(exchange.header("Authorization").substring(6).trim()));
                        String[] parts = authorization.split(":");
                        if (parts.length == 2) {
                            accessToken = parts[1];
                        }
                    } catch (IllegalArgumentException e) {
                        // Not valid Base64: treat the request as signed out instead of failing with a 500
                    }
                }
            }

            if (accessToken != null) {
                AuthKey authKey = Repo.get(AuthKey.class).where("key", accessToken).first();
                // Browser sessions end after their idle or absolute limit (see SessionPolicy)
                if (authKey != null && !sessionPolicy.check(authKey))
                    authKey = null;
                if ((!oAuth2Strategy.getProviders().isEmpty() || localAuthEnabled) && authKey != null) {
                    User user = Repo.get(User.class).get(authKey.userId);

                    if (user != null) {
                        exchange.attrib("loggedIn", true);
                        exchange.attrib("user", user);
                        exchange.attrib("authkey", authKey);
                    }
                }
            }

            return false;
        });

        List<PastefyPlugin> list = plugins.values().stream().filter(p -> p.config.frontend != null).collect(Collectors.toList());
        list.forEach(p -> {
            if (p.config.frontend.folder != null && p.config.frontend.entrypoint != null) {
                System.out.println("Registered plugin " + p.config.name + " frontend directory");
                System.out.println("- Public: " + p.getPublicFolder());
                System.out.println("- Path: " + p.path + "/" + p.config.frontend.folder);
                httpRouter.staticDirectory(p.getPublicFolder(), p.path + "/" + p.config.frontend.folder);
            }
        });


        try {
            homeHTML = FileUtils.readFile(getClass().getClassLoader().getResourceAsStream("static/index.html"));

            StringBuilder registerPlugins = new StringBuilder();
            list.forEach(p -> {
                if (p.config.frontend != null && p.config.frontend.folder != null && p.config.frontend.entrypoint != null) {
                    registerPlugins
                            .append("{")
                            .append("\"config\": ")
                            .append(new Gson().toJson(p.config))
                            .append(", \"entrypoint\": \"")
                            .append(p.getPublicFolder())
                            .append("/")
                            .append(p.config.frontend.entrypoint)
                            .append('"')
                            .append("},\n");
                }
            });

            String customHeaders = config.get("pastefy.customheader", "");
            String customBody = config.get("pastefy.custombody", "");

            homeHTML = homeHTML
                    .replace("/*PASTEFY_PLUGINS*/", registerPlugins.toString())
                    .replaceAll("<!--CUSTOM_HEADERS-->", customHeaders)
                    .replaceAll("<!--CUSTOM_BODY-->", customBody);
        } catch (RuntimeException e) {
            e.printStackTrace();
        }

        RequestHandler requestHandler = exchange -> {
            if (homeHTML == null) {
                throw new NotFoundException();
            }

            exchange.header("Content-Type", "text/html; charset=UTF-8");
            exchange.write(homeHTML);
            return "";
        };

        httpRouter.controller(HttpController.class, AppController.class.getPackage());

        passport.createRoutes(httpRouter);

        getBackendPlugins().forEach(PastefyBackendPlugin::beforeRoutes);

        httpRouter.get("/assets/{*:path}", e -> {
            e.header("Cache-Control", "public, max-age=604800, immutable");
            return null;
        });

        httpRouter.get("/", requestHandler);
        httpRouter.staticResourceDirectory("/", "static");
        httpRouter.get("/assets/{*:path}", e -> {
            throw new NotFoundException();
        });

        httpRouter.get("/api/{*:path}", e -> {
            throw new NotFoundException();
        });

        httpRouter.get("/{*:path}", requestHandler);

        Timer timer = new Timer();

        timer.schedule(new TimerTask() {
            public void run() {
                // Delete expired pastes
                Repo.get(Paste.class)
                        .where("expireAt", "<", Timestamp.from(Instant.now()))
                        .whereNotNull("expireAt")
                        .all()
                        .forEach(Paste::delete);

                try {
                    sessionPolicy.purge();
                } catch (Exception e) {
                    e.printStackTrace();
                }
                try {
                    de.interaapps.pastefy.model.elastic.ElasticPaste.retryPending();
                } catch (Exception e) {
                    e.printStackTrace();
                }
                purgeStaleUploads();
            }
        }, 0, 1000 * 60);
        if (aiEnabled()) {
            backgroundJobService.start();
            pasteAIInfoService.start();
        }
        getBackendPlugins().forEach(PastefyBackendPlugin::setupServer);
    }

    public void start() {
        // Fill the mapper's type cache on one thread before requests arrive (see MapperWarmup)
        de.interaapps.pastefy.helper.mapper.MapperWarmup.warm();
        httpRouter.start();
        httpRouter.join();
    }

    public static void main(String[] args) {
        // Log lines carry a full timestamp with time zone. Interactive commands and help output are left as they are.
        if (args.length > 0 && !args[0].equals("admin") && !args[0].startsWith("-"))
            de.interaapps.pastefy.helper.logging.ZonedLogging.install();
        instance = new Pastefy();
        int exitCode = new CommandLine(new PastefyCLI()).execute(args);
        System.exit(exitCode);
    }

    public Passport getPassport() {
        return passport;
    }

    public OAuth2Strategy getOAuth2Strategy() {
        return oAuth2Strategy;
    }

    public LocalAuth getLocalAuth() {
        return localAuth;
    }

    public boolean isLocalAuthEnabled() {
        return localAuthEnabled;
    }

    public boolean isLocalRegistrationEnabled() {
        return localRegistrationEnabled;
    }

    private long pasteMaxBytes;

    /** Largest text paste in bytes (PASTEFY_PASTE_MAX_SIZE); 0 means no limit. */
    public long getPasteMaxBytes() {
        return pasteMaxBytes;
    }

    private static final long BODY_OVERHEAD_BYTES = 1024L * 1024;

    /** True when the database is MySQL or MariaDB, whose TIMESTAMP columns end in January 2038. */
    public boolean usesMySQL() {
        return "mysql".equalsIgnoreCase(config.get("database.driver", "none"));
    }

    /** Largest non-multipart body: the paste limit plus room for the JSON around it, or -1 for no limit. */
    private long textBodyCap() {
        return pasteMaxBytes > 0 ? pasteMaxBytes + BODY_OVERHEAD_BYTES : -1;
    }

    /** Largest body of any kind the server accepts, or -1 when the text paste limit is off. */
    public long maxRequestBodyBytes() {
        long textCap = textBodyCap();
        if (textCap < 0) return -1;
        long uploadCap = fileStorage != null && fileStorage.isEnabled() ? fileStorage.getMaxSize() + BODY_OVERHEAD_BYTES : 0;
        return Math.max(uploadCap, textCap);
    }

    /** Throws 413 when a paste's text is over PASTEFY_PASTE_MAX_SIZE. */
    public void checkPasteSize(String content) {
        if (pasteMaxBytes <= 0 || content == null) return;
        if (content.length() > pasteMaxBytes || content.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > pasteMaxBytes)
            throw new HTTPException(413, "The paste is larger than this server's limit of "
                    + de.interaapps.pastefy.helper.files.FileStorage.human(pasteMaxBytes) + ".");
    }

    private static boolean rejectBody(org.javawebstack.http.router.Exchange exchange, int status, String message) {
        exchange.status(status);
        exchange.contentType("application/json");
        exchange.header("Connection", "close");
        exchange.write(new Gson().toJson(java.util.Map.of("success", false, "error", true, "message", message)).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return true;
    }

    /** Whether signed-out visitors may add, change or remove tags on public pastes (PASTEFY_ANONYMOUS_TAG_EDITING). */
    public boolean isAnonymousTagEditingEnabled() {
        return anonymousTagEditing;
    }

    public boolean isPasswordResetEnabled() {
        return localAuthEnabled && mailService != null && mailService.isEnabled();
    }

    public MailService getMailService() {
        return mailService;
    }

    public Config getConfig() {
        return config;
    }

    public boolean isLoginRequired() {
        return loginRequired;
    }

    public boolean isLoginRequiredForCreate() {
        return loginRequiredForCreate;
    }

    /** False when PASTEFY_LOGIN_REQUIRED is on and the request has no signed-in user allowed in. */
    public boolean canReadSignedIn(org.javawebstack.http.router.Exchange exchange) {
        if (!loginRequiredForRead) return true;
        User user = exchange.attrib("user");
        return user != null && user.roleCheck();
    }

    public boolean isLoginRequiredForRead() {
        return loginRequiredForRead;
    }


    public boolean publicPastesEnabled() {
        return publicPastesEnabled;
    }

    public de.interaapps.pastefy.helper.files.FileStorage getFileStorage() {
        return fileStorage;
    }

    public de.interaapps.pastefy.auth.SessionPolicy getSessionPolicy() {
        return sessionPolicy;
    }

    /** Removes partial uploads left behind by interrupted requests. */
    private void purgeStaleUploads() {
        java.nio.file.Path tmp = fileStorage.getRoot().resolve("tmp");
        if (!java.nio.file.Files.isDirectory(tmp)) return;
        long cutoff = System.currentTimeMillis() - 60L * 60 * 1000;
        try (java.util.stream.Stream<java.nio.file.Path> files = java.nio.file.Files.list(tmp)) {
            files.filter(f -> {
                try {
                    return java.nio.file.Files.getLastModifiedTime(f).toMillis() < cutoff;
                } catch (java.io.IOException e) {
                    return false;
                }
            }).forEach(f -> {
                try {
                    java.nio.file.Files.deleteIfExists(f);
                } catch (java.io.IOException ignored) {
                }
            });
        } catch (java.io.IOException ignored) {
        }
    }

    public PasteAI getPasteAI() {
        return pasteAI;
    }
    public boolean aiEnabled() {
        return pasteAI != null;
    }

    public PasteAIInfoService getPasteAIInfoService() {
        return pasteAIInfoService;
    }

    public String getHomeHTML() {
        return homeHTML;
    }

    public List<PastefyBackendPlugin> getBackendPlugins() {
        return plugins.values().stream()
                .filter(p -> p.backendPlugin != null)
                .map(p -> p.backendPlugin)
                .collect(Collectors.toList());
    }

    public ElasticsearchClient getElasticsearchClient() {
        return elasticsearchClient;
    }

    public boolean isElasticsearchEnabled() {
        return elasticsearchClient != null;
    }

    public MinioClient getMinioClient() {
        return minioClient;
    }

    public boolean isMinioEnabled() {
        return minioClient != null;
    }

    public String getMinioBucket() {
        return config.get("minio.bucket");
    }

    public boolean isIndexAvailable(String index) {
        return availableIndexes.contains(index);
    }

    public boolean isDevMode() {
        return config.get("pastefy.dev", "false").toLowerCase(Locale.ROOT).equals("true");
    }

    public Jedis getRedisClient() {
        return redisPool.getResource();
    }
    public boolean isRedisEnabled() {
        return redisPool != null;
    }

    public AnalyticsService getAnalyticsService() {
        return analyticsService;
    }

    public boolean analyticsEnabled() {
        return analyticsService != null;
    }

    public ExecutorService getExecutor() {
        return executor;
    }

    public void executeAsync(Runnable task) {
        executor.submit(task);
    }
}
