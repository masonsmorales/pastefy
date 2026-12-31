package de.interaapps.pastefy.helper.net;

import org.javawebstack.http.router.Exchange;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The address of the client that made a request, for rate limits and sign-in limits.
 * <p>
 * By default this is the address of the connection. Behind a reverse proxy (for example the one on a Synology NAS)
 * every connection comes from the proxy, so every visitor would share one address and one set of limits. List the
 * proxy's addresses in {@code PASTEFY_TRUSTED_PROXIES}: for a connection from one of them, the client is the
 * right-most address in {@code X-Forwarded-For} that isn't a trusted proxy. {@code X-Forwarded-For} from any other
 * connection is ignored, because a client can write anything there.
 */
public final class ClientAddress {
    private static volatile List<Cidr> trusted = Collections.emptyList();

    private ClientAddress() {
    }

    /** Sets the trusted proxies from a comma-separated list of addresses and CIDR ranges. Returns the bad entries. */
    public static List<String> configure(String list) {
        List<Cidr> parsed = new ArrayList<>();
        List<String> bad = new ArrayList<>();
        if (list != null) {
            for (String entry : list.split(",")) {
                String e = entry.trim();
                if (e.isEmpty()) continue;
                Cidr c = Cidr.parse(e);
                if (c == null) bad.add(e);
                else parsed.add(c);
            }
        }
        trusted = Collections.unmodifiableList(parsed);
        return bad;
    }

    public static boolean hasTrustedProxies() {
        return !trusted.isEmpty();
    }

    public static String of(Exchange exchange) {
        String remote = stripPort(exchange.socket().getRemoteAddress());
        if (trusted.isEmpty() || !isTrusted(remote))
            return remote;
        String forwarded = exchange.header("X-Forwarded-For");
        if (forwarded == null || forwarded.isBlank())
            return remote;
        String[] hops = forwarded.split(",");
        for (int i = hops.length - 1; i >= 0; i--) {
            String hop = stripPort(hops[i].trim());
            if (hop.isEmpty()) continue;
            if (!isTrusted(hop)) return Cidr.parse(hop) == null ? remote : hop;
        }
        return remote;
    }

    static boolean isTrusted(String address) {
        Cidr single = Cidr.parse(address);
        if (single == null) return false;
        for (Cidr c : trusted)
            if (c.contains(single.address)) return true;
        return false;
    }

    static String stripPort(String address) {
        if (address == null) return "";
        String a = address.trim();
        if (a.startsWith("/")) a = a.substring(1);
        if (a.startsWith("[")) {
            int end = a.indexOf(']');
            return end > 0 ? a.substring(1, end) : a;
        }
        // IPv4 with a port ("1.2.3.4:5678"); an IPv6 address has more than one colon
        if (a.indexOf(':') > 0 && a.indexOf(':') == a.lastIndexOf(':')) return a.substring(0, a.indexOf(':'));
        return a;
    }

    /** An address with a prefix length. Only IP literals are accepted, so nothing is looked up in DNS. */
    static final class Cidr {
        final byte[] address;
        final int prefix;

        private Cidr(byte[] address, int prefix) {
            this.address = address;
            this.prefix = prefix;
        }

        static Cidr parse(String text) {
            String ip = text;
            int prefix = -1;
            int slash = text.indexOf('/');
            if (slash >= 0) {
                ip = text.substring(0, slash);
                try {
                    prefix = Integer.parseInt(text.substring(slash + 1));
                } catch (NumberFormatException e) {
                    return null;
                }
            }
            if (!ip.matches("[0-9A-Fa-f:.]+") || !(ip.contains(".") || ip.contains(":"))) return null;
            byte[] bytes;
            try {
                bytes = InetAddress.getByName(ip).getAddress();
            } catch (Exception e) {
                return null;
            }
            int bits = bytes.length * 8;
            if (prefix == -1) prefix = bits;
            if (prefix < 0 || prefix > bits) return null;
            return new Cidr(bytes, prefix);
        }

        boolean contains(byte[] other) {
            byte[] a = address, b = other;
            // Compare an IPv4-mapped IPv6 address (::ffff:1.2.3.4) with IPv4 ranges
            if (a.length == 4 && b.length == 16 && isMapped(b)) b = java.util.Arrays.copyOfRange(b, 12, 16);
            if (a.length != b.length) return false;
            int full = prefix / 8, rest = prefix % 8;
            for (int i = 0; i < full; i++) if (a[i] != b[i]) return false;
            if (rest == 0) return true;
            int mask = (0xFF << (8 - rest)) & 0xFF;
            return (a[full] & mask) == (b[full] & mask);
        }

        private static boolean isMapped(byte[] b) {
            for (int i = 0; i < 10; i++) if (b[i] != 0) return false;
            return (b[10] & 0xFF) == 0xFF && (b[11] & 0xFF) == 0xFF;
        }
    }
}
