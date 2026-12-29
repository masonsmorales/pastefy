package de.interaapps.pastefy.helper.files;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/** File name and media type helpers for uploads. */
public final class FileTypes {
    private static final Pattern MEDIA_TYPE = Pattern.compile("^[a-z0-9][a-z0-9!#$&^_.+-]{0,62}/[a-z0-9][a-z0-9!#$&^_.+-]{0,62}$");

    private FileTypes() {
    }

    /**
     * Raster image types found from the file's magic bytes. Only these are ever served inline. SVG is left out on
     * purpose because it can carry script.
     */
    public static String detectInlineImage(byte[] head, int len) {
        if (len >= 8 && (head[0] & 0xFF) == 0x89 && head[1] == 'P' && head[2] == 'N' && head[3] == 'G'
                && head[4] == 0x0D && head[5] == 0x0A && head[6] == 0x1A && head[7] == 0x0A)
            return "image/png";
        if (len >= 3 && (head[0] & 0xFF) == 0xFF && (head[1] & 0xFF) == 0xD8 && (head[2] & 0xFF) == 0xFF)
            return "image/jpeg";
        if (len >= 6) {
            String s = new String(head, 0, 6, StandardCharsets.ISO_8859_1);
            if (s.equals("GIF87a") || s.equals("GIF89a")) return "image/gif";
        }
        if (len >= 12 && new String(head, 0, 4, StandardCharsets.ISO_8859_1).equals("RIFF")
                && new String(head, 8, 4, StandardCharsets.ISO_8859_1).equals("WEBP"))
            return "image/webp";
        return null;
    }

    /** Keeps a declared media type only if it is well formed; parameters such as charset are dropped. */
    public static String cleanMediaType(String declared) {
        if (declared == null) return null;
        String t = declared.split(";", 2)[0].trim().toLowerCase(java.util.Locale.ROOT);
        return MEDIA_TYPE.matcher(t).matches() ? t : null;
    }

    /** Strips any directory part, control characters and characters that cause trouble in headers or file systems. */
    public static String cleanFileName(String name) {
        if (name == null) return "file";
        String n = name.replace('\\', '/');
        n = n.substring(n.lastIndexOf('/') + 1);
        StringBuilder sb = new StringBuilder();
        n.codePoints().forEach(cp -> {
            if (cp < 0x20 || cp == 0x7F || cp == '"' || cp == '<' || cp == '>' || cp == ':' || cp == '|' || cp == '?' || cp == '*'
                    || (cp >= 0x202A && cp <= 0x202E) || (cp >= 0x2066 && cp <= 0x2069))
                sb.append('_');
            else
                sb.appendCodePoint(cp);
        });
        n = sb.toString().trim();
        while (n.startsWith(".")) n = n.substring(1);
        if (n.isEmpty()) n = "file";
        if (n.length() > 200) {
            int dot = n.lastIndexOf('.');
            String ext = dot > 0 && n.length() - dot <= 16 ? n.substring(dot) : "";
            n = n.substring(0, 200 - ext.length()) + ext;
        }
        return n;
    }

    /** Content-Disposition value with an ASCII fallback name and the full UTF-8 name (RFC 6266 / RFC 8187). */
    public static String contentDisposition(String type, String fileName) {
        StringBuilder ascii = new StringBuilder();
        for (char c : fileName.toCharArray())
            ascii.append(c >= 0x20 && c < 0x7F && c != '"' && c != '\\' && c != ';' ? c : '_');
        StringBuilder encoded = new StringBuilder();
        for (byte b : fileName.getBytes(StandardCharsets.UTF_8)) {
            int c = b & 0xFF;
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || "!#$&+-.^_`|~".indexOf(c) >= 0)
                encoded.append((char) c);
            else
                encoded.append('%').append(String.format("%02X", c));
        }
        return type + "; filename=\"" + ascii + "\"; filename*=UTF-8''" + encoded;
    }
}
