package de.interaapps.pastefy.helper.logging;

import java.io.OutputStream;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.logging.ConsoleHandler;
import java.util.logging.Formatter;
import java.util.logging.Handler;
import java.util.logging.LogManager;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

/**
 * Puts a full timestamp with its time zone on every server log line, for example
 * {@code 2026-12-28T18:13:00.123-08:00[America/Los_Angeles]}. This covers java.util.logging (used by the app and by
 * Undertow) and anything written to standard output or standard error while the server runs.
 * <p>
 * The zone is {@code PASTEFY_LOG_TIMEZONE} (an IANA name) if set, otherwise the server's own zone. Use that variable
 * rather than changing {@code TZ}: the database driver reads stored times in the server's zone, so changing
 * {@code TZ} on an existing install shifts every stored time.
 */
public final class ZonedLogging {
    static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSXXX'['VV']'");

    private static boolean installed = false;
    private static ZoneId zone = ZoneId.systemDefault();

    private ZonedLogging() {
    }

    public static synchronized void install() {
        if (installed) return;
        installed = true;

        String configured = System.getenv("PASTEFY_LOG_TIMEZONE");
        boolean badZone = false;
        if (configured != null && !configured.isBlank()) {
            String name = de.interaapps.pastefy.helper.config.ConfigValidator.unquote(configured.trim()).trim();
            if (de.interaapps.pastefy.helper.time.TimeFormat.isValidZone(name))
                zone = ZoneId.of(name);
            else
                badZone = true;
        }

        // Created before System.err is replaced, so the handler keeps writing to the real stderr and its lines
        // aren't prefixed twice. (Swapping a handler's stream later would close the stream it had.)
        Handler handler = new ConsoleHandler();
        handler.setFormatter(new ZonedFormatter());

        System.setOut(new LinePrefixingPrintStream(System.out));
        System.setErr(new LinePrefixingPrintStream(System.err));

        LogManager.getLogManager().reset();
        Logger root = Logger.getLogger("");
        root.addHandler(handler);

        if (badZone)
            System.err.println("CONFIG ERROR: PASTEFY_LOG_TIMEZONE=\"" + configured.trim().replaceAll("\\p{Cntrl}", "?")
                    + "\" isn't valid (expected an IANA time zone name such as America/Los_Angeles). Using the default instead: the server's time zone (" + zone + ").");
    }

    public static ZoneId zone() {
        return zone;
    }

    public static String now() {
        return ZonedDateTime.now(zone).format(FORMAT);
    }

    static final class ZonedFormatter extends Formatter {
        @Override
        public String format(LogRecord record) {
            StringBuilder sb = new StringBuilder();
            sb.append(record.getInstant().atZone(zone).format(FORMAT))
                    .append(' ').append(record.getLevel().getName())
                    .append(' ').append(record.getLoggerName() == null ? "" : record.getLoggerName())
                    .append(" - ").append(formatMessage(record))
                    .append(System.lineSeparator());
            if (record.getThrown() != null) {
                StringWriter sw = new StringWriter();
                record.getThrown().printStackTrace(new PrintWriter(sw));
                sb.append(sw);
            }
            return sb.toString();
        }
    }

    /** Adds the zoned timestamp at the start of each line written through it. */
    static final class LinePrefixingPrintStream extends PrintStream {
        private final PrintStream target;
        private boolean atLineStart = true;

        LinePrefixingPrintStream(PrintStream target) {
            super(new OutputStream() {
                @Override
                public void write(int b) {
                    target.write(b);
                }
            }, true, StandardCharsets.UTF_8);
            this.target = target;
        }

        @Override
        public synchronized void write(int b) {
            prefixIfNeeded();
            target.write(b);
            if (b == '\n') {
                atLineStart = true;
                target.flush();
            }
        }

        @Override
        public synchronized void write(byte[] buf, int off, int len) {
            int start = off;
            int end = off + len;
            for (int i = off; i < end; i++) {
                if (buf[i] == '\n') {
                    prefixIfNeeded();
                    target.write(buf, start, i - start + 1);
                    atLineStart = true;
                    start = i + 1;
                }
            }
            if (start < end) {
                prefixIfNeeded();
                target.write(buf, start, end - start);
            }
            target.flush();
        }

        private void prefixIfNeeded() {
            if (atLineStart) {
                atLineStart = false;
                byte[] prefix = (now() + " ").getBytes(StandardCharsets.UTF_8);
                target.write(prefix, 0, prefix.length);
            }
        }

        @Override
        public void flush() {
            target.flush();
        }
    }
}
