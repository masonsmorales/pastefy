package de.interaapps.pastefy.controller.pastes;

import de.interaapps.pastefy.Pastefy;
import de.interaapps.pastefy.controller.HttpController;
import de.interaapps.pastefy.exceptions.HTTPException;
import de.interaapps.pastefy.exceptions.NotFoundException;
import de.interaapps.pastefy.exceptions.PastePrivateException;
import de.interaapps.pastefy.helper.files.FileStorage;
import de.interaapps.pastefy.helper.files.FileTypes;
import de.interaapps.pastefy.model.database.AuthKey;
import de.interaapps.pastefy.model.database.Folder;
import de.interaapps.pastefy.model.database.Paste;
import de.interaapps.pastefy.model.database.PasteFile;
import de.interaapps.pastefy.model.database.User;
import de.interaapps.pastefy.model.database.algorithm.PublicPasteEngagement;
import de.interaapps.pastefy.model.responses.paste.CreatePasteResponse;
import de.interaapps.pastefy.model.responses.paste.PasteResponse;
import org.javawebstack.http.router.Exchange;
import org.javawebstack.http.router.multipart.Part;
import org.javawebstack.http.router.multipart.content.PartContent;
import org.javawebstack.http.router.multipart.content.PartContentCache;
import org.javawebstack.http.router.router.annotation.PathPrefix;
import org.javawebstack.http.router.router.annotation.With;
import org.javawebstack.http.router.router.annotation.params.Attrib;
import org.javawebstack.http.router.router.annotation.params.Path;
import org.javawebstack.http.router.router.annotation.verbs.Get;
import org.javawebstack.http.router.router.annotation.verbs.Post;
import org.javawebstack.orm.Repo;

import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

/**
 * File uploads. A file becomes a paste of type FILE, so it has the same title, tags, visibility, expiry, folder,
 * comments and stars as a text paste. The bytes are stored in the upload directory and are only ever sent back as a
 * download, except raster images (checked by their first bytes) that the paste page previews.
 */
@PathPrefix("/api/v2/paste")
public class PasteFileController extends HttpController {
    /** Room for the multipart framing and the small text fields that come with the file. */
    private static final long FORM_OVERHEAD = 64 * 1024;
    private static final int MAX_FIELD_BYTES = 16 * 1024;
    private static final int MAX_TAGS = 20;
    private static final int MAX_TAG_LENGTH = 30;

    @Post("/file")
    @With({"rate-limiter", "auth-login-required-create", "awaiting-access-check", "blocked-check"})
    public CreatePasteResponse upload(Exchange exchange, @Attrib("user") User user, @Attrib("authkey") AuthKey authKey) throws IOException {
        if (authKey != null)
            authKey.checkPermission("pastes:create", "pastes:write");

        FileStorage storage = Pastefy.getInstance().getFileStorage();
        if (!storage.isEnabled())
            throw new HTTPException(403, "File uploads are turned off on this server");

        String contentType = exchange.header("Content-Type");
        String boundary = boundary(contentType);
        if (boundary == null)
            throw new HTTPException(400, "Send the file as multipart/form-data in a field named \"file\"");

        long limit = storage.getMaxSize() + FORM_OVERHEAD;
        String declaredLength = exchange.header("Content-Length");
        if (declaredLength != null) {
            try {
                if (Long.parseLong(declaredLength.trim()) > limit)
                    throw tooLarge(storage);
            } catch (NumberFormatException e) {
                throw new HTTPException(400, "Invalid Content-Length");
            }
        }

        TrackingCache cache = new TrackingCache(storage);
        java.nio.file.Path temp = null;
        try {
            LimitedInputStream body = new LimitedInputStream(exchange.socket().getInputStream(), limit);
            List<Part> parts;
            try {
                parts = Part.parse(body, boundary.getBytes(StandardCharsets.ISO_8859_1), cache);
            } catch (IOException | RuntimeException e) {
                if (body.exceeded) throw tooLarge(storage);
                throw new HTTPException(400, "The upload could not be read");
            }
            if (body.exceeded) throw tooLarge(storage);

            Part filePart = null;
            String title = null, visibility = null, folderKey = null, expireAt = null;
            Set<String> tags = new LinkedHashSet<>();
            for (Part part : parts) {
                String name = part.getName();
                if (name == null) continue;
                if (name.equals("file")) {
                    if (filePart != null) throw new HTTPException(400, "Upload one file at a time");
                    filePart = part;
                    continue;
                }
                String value = readField(part);
                switch (name) {
                    case "title": title = value; break;
                    case "visibility": visibility = value; break;
                    case "folder": folderKey = value; break;
                    case "expire_at": expireAt = value; break;
                    case "tags":
                    case "tags[]":
                        for (String t : value.split(",")) {
                            String tag = t.trim();
                            if (tag.isEmpty()) continue;
                            if (tag.length() > MAX_TAG_LENGTH) tag = tag.substring(0, MAX_TAG_LENGTH);
                            if (tags.size() < MAX_TAGS) tags.add(tag);
                        }
                        break;
                    default:
                }
            }
            if (filePart == null)
                throw new HTTPException(400, "Choose a file to upload (form field \"file\")");

            String fileName = FileTypes.cleanFileName(fileNameOf(filePart));

            // Copy to a temp file while counting, hashing and reading the first bytes
            temp = storage.newTempFile();
            MessageDigest sha256 = sha256();
            byte[] head = new byte[16];
            int headLen = 0;
            long size = 0;
            try (InputStream in = filePart.getContentStream();
                 OutputStream out = new DigestOutputStream(Files.newOutputStream(temp), sha256)) {
                byte[] buf = new byte[64 * 1024];
                int r;
                while ((r = in.read(buf)) != -1) {
                    size += r;
                    if (size > storage.getMaxSize()) throw tooLarge(storage);
                    if (headLen < head.length) {
                        int n = Math.min(head.length - headLen, r);
                        System.arraycopy(buf, 0, head, headLen, n);
                        headLen += n;
                    }
                    out.write(buf, 0, r);
                }
            }
            if (size == 0)
                throw new HTTPException(400, "The file is empty");

            Paste paste = new Paste();
            paste.setType(Paste.Type.FILE);
            paste.setTitle(title == null || title.isBlank() ? fileName : title.trim());
            paste.setFileMetadata(size, HexFormat.of().formatHex(sha256.digest()));
            paste.setEncrypted(false);
            paste.setVisibility(parseVisibility(visibility));
            // Only the owner can open a private file, so a file with no owner can't be private
            if (user == null && paste.isPrivate())
                throw new HTTPException(400, "Sign in to upload a private file, or choose Unlisted to share it by link");
            if (user != null) {
                paste.setUserId(user.getId());
                if (folderKey != null && !folderKey.isBlank()) {
                    Folder folder = Repo.get(Folder.class).where("key", folderKey).first();
                    if (folder != null && Objects.equals(folder.getUserId(), user.getId()))
                        paste.setFolder(folder);
                }
            }
            if (expireAt != null && !expireAt.isBlank())
                paste.setExpireAt(expireAt);
            paste.save();

            try {
                PasteFile file = new PasteFile();
                file.paste = paste.getKey();
                file.fileName = fileName;
                file.contentType = FileTypes.cleanMediaType(filePart.getContentType());
                file.detectedType = FileTypes.detectInlineImage(head, headLen);
                file.size = size;
                file.sha256 = paste.getHash();
                file.storagePath = storage.store(temp, paste.getKey());
                temp = null;
                file.save();
            } catch (IOException | RuntimeException e) {
                paste.delete();
                throw new HTTPException(500, "The file could not be saved");
            }

            for (String tag : tags)
                paste.addTag(tag);

            CreatePasteResponse response = new CreatePasteResponse();
            response.success = true;
            response.paste = PasteResponse.create(paste, exchange, user);
            return response;
        } finally {
            if (temp != null) Files.deleteIfExists(temp);
            cache.discardAll();
        }
    }

    @Get("/{id}/file")
    @With({"auth-login-required-read", "awaiting-access-check", "blocked-check"})
    public String download(Exchange exchange, @Path("id") String id, @Attrib("user") User signedIn, @Attrib("authkey") de.interaapps.pastefy.model.database.AuthKey authKey) {
        User user = de.interaapps.pastefy.model.database.AuthKey.pasteReader(signedIn, authKey);
        Paste paste = Repo.get(Paste.class).where("key", id).first();
        if (paste == null || !paste.isFile())
            throw new NotFoundException();
        if (paste.isPrivate() && (user == null || !Objects.equals(user.id, paste.getUserId())))
            throw new PastePrivateException();

        if (paste.isPublic() && (user == null || !Objects.equals(user.id, paste.getUserId())))
            Pastefy.getInstance().executeAsync(() -> PublicPasteEngagement.addInterestFromPaste(paste, 1));

        sendFile(exchange, paste, "true".equalsIgnoreCase(exchange.query("inline", "false")));
        return "";
    }

    /**
     * Writes the file of a FILE paste with headers that stop browsers from running or rendering it as part of the
     * app: always a download, except verified raster images when {@code inline} is asked for.
     */
    public static void sendFile(Exchange exchange, Paste paste, boolean inline) {
        PasteFile file = PasteFile.forPaste(paste.getKey());
        if (file == null)
            throw new NotFoundException();

        boolean showInline = inline && file.detectedType != null;
        exchange.header("X-Content-Type-Options", "nosniff");
        exchange.header("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'; sandbox");
        exchange.header("Cross-Origin-Resource-Policy", "same-origin");
        exchange.header("Referrer-Policy", "no-referrer");
        exchange.header("Cache-Control", paste.isPrivate() ? "private, no-store" : "private, no-cache");
        exchange.header("Content-Disposition", FileTypes.contentDisposition(showInline ? "inline" : "attachment", file.fileName));
        exchange.contentType(showInline ? file.detectedType : "application/octet-stream");
        if (file.size != null)
            exchange.header("Content-Length", String.valueOf(file.size));

        try (InputStream in = Pastefy.getInstance().getFileStorage().open(file.storagePath)) {
            exchange.write(in);
        } catch (java.nio.file.NoSuchFileException e) {
            throw new NotFoundException();
        } catch (IOException e) {
            throw new HTTPException(500, "The file could not be read");
        }
    }

    private static HTTPException tooLarge(FileStorage storage) {
        return new HTTPException(413, "The file is larger than this server's limit of " + FileStorage.human(storage.getMaxSize()));
    }

    private static Paste.Visibility parseVisibility(String value) {
        if (value == null || value.isBlank()) return Paste.Visibility.PUBLIC;
        try {
            return Paste.Visibility.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new HTTPException(400, "Visibility must be PUBLIC, UNLISTED or PRIVATE");
        }
    }

    private static String boundary(String contentType) {
        if (contentType == null) return null;
        String[] parts = contentType.split(";");
        if (!parts[0].trim().equalsIgnoreCase("multipart/form-data")) return null;
        for (int i = 1; i < parts.length; i++) {
            String p = parts[i].trim();
            if (p.toLowerCase(Locale.ROOT).startsWith("boundary=")) {
                String b = p.substring(9).trim();
                if (b.startsWith("\"") && b.endsWith("\"") && b.length() >= 2) b = b.substring(1, b.length() - 1);
                return b.isEmpty() || b.length() > 70 ? null : b;
            }
        }
        return null;
    }

    private static String fileNameOf(Part part) {
        String disposition = null;
        for (var e : part.getHeaders().entrySet())
            if (e.getKey().equalsIgnoreCase("Content-Disposition")) disposition = e.getValue();
        if (disposition == null) return null;
        String plain = null;
        for (String piece : splitParams(disposition)) {
            String p = piece.trim();
            String lower = p.toLowerCase(Locale.ROOT);
            if (lower.startsWith("filename*=")) {
                String v = p.substring(10);
                int q = v.indexOf("''");
                if (q >= 0) {
                    try {
                        return java.net.URLDecoder.decode(v.substring(q + 2).replace("+", "%2B"), StandardCharsets.UTF_8);
                    } catch (IllegalArgumentException ignored) {
                    }
                }
            } else if (lower.startsWith("filename=")) {
                String v = p.substring(9).trim();
                if (v.startsWith("\"") && v.endsWith("\"") && v.length() >= 2)
                    v = v.substring(1, v.length() - 1).replace("\\\"", "\"").replace("\\\\", "\\");
                plain = v;
            }
        }
        if (plain != null) {
            // Browsers send the name as raw UTF-8 bytes; the parser may have read them as ISO-8859-1
            byte[] raw = plain.getBytes(StandardCharsets.ISO_8859_1);
            String utf8 = new String(raw, StandardCharsets.UTF_8);
            if (!utf8.contains("\uFFFD") && plain.chars().allMatch(c -> c < 256)) return utf8;
        }
        return plain;
    }

    private static List<String> splitParams(String header) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < header.length(); i++) {
            char c = header.charAt(i);
            if (c == '"' && (i == 0 || header.charAt(i - 1) != '\\')) quoted = !quoted;
            if (c == ';' && !quoted) {
                out.add(cur.toString());
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        out.add(cur.toString());
        return out;
    }

    private static String readField(Part part) throws IOException {
        try (InputStream in = part.getContentStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int r;
            while ((r = in.read(buf)) != -1) {
                if (out.size() + r > MAX_FIELD_BYTES)
                    throw new HTTPException(400, "Form field \"" + part.getName() + "\" is too long");
                out.write(buf, 0, r);
            }
            return out.toString(StandardCharsets.UTF_8);
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Fails once more than {@code limit} bytes have been read, so an upload without Content-Length is bounded too. */
    static final class LimitedInputStream extends FilterInputStream {
        private final long limit;
        private long count;
        boolean exceeded;

        LimitedInputStream(InputStream in, long limit) {
            super(in);
            this.limit = limit;
        }

        @Override
        public int read() throws IOException {
            int b = super.read();
            if (b != -1) count(1);
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int r = super.read(b, off, len);
            if (r > 0) count(r);
            return r;
        }

        private void count(long n) throws IOException {
            count += n;
            if (count > limit) {
                exceeded = true;
                throw new IOException("Upload exceeds the size limit");
            }
        }
    }

    /** Buffers each multipart part in a temp file inside the upload directory and removes them all afterwards. */
    static final class TrackingCache implements PartContentCache {
        private final FileStorage storage;
        private final List<java.nio.file.Path> files = new ArrayList<>();

        TrackingCache(FileStorage storage) {
            this.storage = storage;
        }

        @Override
        public PartContent store(Consumer<OutputStream> writer) {
            try {
                java.nio.file.Path p = storage.newTempFile();
                files.add(p);
                try (OutputStream out = Files.newOutputStream(p)) {
                    writer.accept(out);
                }
                return new PartContent() {
                    @Override
                    public InputStream read() {
                        try {
                            return Files.newInputStream(p);
                        } catch (IOException e) {
                            throw new UncheckedIOException(e);
                        }
                    }

                    @Override
                    public void discard() {
                        try {
                            Files.deleteIfExists(p);
                        } catch (IOException ignored) {
                        }
                    }
                };
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        @Override
        public void cleanup() {
            discardAll();
        }

        void discardAll() {
            for (java.nio.file.Path p : files) {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                }
            }
            files.clear();
        }
    }
}
