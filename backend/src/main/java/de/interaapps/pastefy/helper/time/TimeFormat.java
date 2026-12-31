package de.interaapps.pastefy.helper.time;

import java.sql.Timestamp;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.Set;

/**
 * Timestamps in API responses are ISO-8601 instants in UTC (for example {@code 2026-12-29T02:13:00Z}), so a client
 * in any time zone reads the same moment. Before 7.0.0 they were the server's local wall-clock time with no zone.
 */
public final class TimeFormat {
    private static final Set<String> ZONE_IDS = ZoneId.getAvailableZoneIds();

    private TimeFormat() {
    }

    public static String iso(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant().toString();
    }

    /**
     * Parses a client-supplied time. Accepts an ISO-8601 time with an offset or {@code Z}
     * ({@code 2026-12-30T02:00:00Z}, {@code 2026-12-29T18:00:00-08:00}), or the older zoneless
     * {@code yyyy-MM-dd HH:mm[:ss]} form, which is read in the server's time zone as it was before.
     *
     * @return the instant, or null when the value can't be read
     */
    public static Instant parse(String value) {
        if (value == null) return null;
        String v = value.trim();
        if (v.isEmpty()) return null;
        try {
            return OffsetDateTime.parse(v.replace(' ', 'T')).toInstant();
        } catch (DateTimeParseException ignored) {
        }
        try {
            return Instant.parse(v.replace(' ', 'T'));
        } catch (DateTimeParseException ignored) {
        }
        try {
            String local = v.replace(' ', 'T');
            if (local.length() == 16) local += ":00";
            return LocalDateTime.parse(local).atZone(ZoneId.systemDefault()).toInstant();
        } catch (DateTimeParseException ignored) {
        }
        return null;
    }

    /** True for an IANA time zone name such as {@code America/Los_Angeles}. */
    public static boolean isValidZone(String zone) {
        if (zone == null || zone.isEmpty() || zone.length() > 64 || !ZONE_IDS.contains(zone)) return false;
        try {
            ZoneId.of(zone);
            return true;
        } catch (DateTimeException e) {
            return false;
        }
    }
}
