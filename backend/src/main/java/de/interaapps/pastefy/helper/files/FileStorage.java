package de.interaapps.pastefy.helper.files;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Stores uploaded files on disk under {@code PASTEFY_UPLOAD_DIR}. Paths are built only from the paste key, never
 * from anything the uploader sent, and every path is checked to stay inside the upload directory.
 */
public class FileStorage {
    public static final long DEFAULT_MAX_SIZE = 10L * 1024 * 1024;
    private static final Pattern KEY = Pattern.compile("^[A-Za-z0-9]{1,16}$");
    private static final Pattern SIZE = Pattern.compile("^(\\d+)\\s*([kmgt]?)(i?b)?$");

    private final Path root;
    private final long maxSize;

    public FileStorage(String directory, long maxSize) {
        this.root = Paths.get(directory == null || directory.isBlank() ? "uploads" : directory).toAbsolutePath().normalize();
        this.maxSize = maxSize;
    }

    public void init() throws IOException {
        for (Path p : new Path[]{root, root.resolve("tmp"), root.resolve("files")}) {
            Files.createDirectories(p);
            ownerOnly(p);
        }
    }

    public boolean isEnabled() {
        return maxSize > 0;
    }

    public long getMaxSize() {
        return maxSize;
    }

    public Path getRoot() {
        return root;
    }

    public Path newTempFile() throws IOException {
        return Files.createTempFile(root.resolve("tmp"), "upload-", ".part");
    }

    /** Moves a finished temp file into place and returns its path relative to the upload directory. */
    public String store(Path tempFile, String pasteKey) throws IOException {
        if (!KEY.matcher(pasteKey).matches())
            throw new IOException("Invalid paste key");
        String relative = "files/" + pasteKey.substring(0, Math.min(2, pasteKey.length())).toLowerCase(Locale.ROOT) + "/" + pasteKey;
        Path target = resolve(relative);
        Files.createDirectories(target.getParent());
        try {
            Files.move(tempFile, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tempFile, target, StandardCopyOption.REPLACE_EXISTING);
        }
        return relative;
    }

    public InputStream open(String relative) throws IOException {
        return Files.newInputStream(resolve(relative));
    }

    public void delete(String relative) {
        if (relative == null) return;
        try {
            Files.deleteIfExists(resolve(relative));
        } catch (IOException ignored) {
        }
    }

    private Path resolve(String relative) throws IOException {
        Path p = root.resolve(relative).normalize();
        if (!p.startsWith(root.resolve("files")))
            throw new IOException("Path outside the upload directory");
        return p;
    }

    private static void ownerOnly(Path dir) {
        if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
            try {
                Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rwx------"));
            } catch (IOException | UnsupportedOperationException ignored) {
            }
        }
    }

    /**
     * Reads a size such as {@code 10MB}, {@code 512KB}, {@code 1GB} or a plain number of bytes. KB, MB and GB are
     * binary (1 MB = 1,048,576 bytes), so the default 10 MB is 10,485,760 bytes. Returns -1 when it can't be read.
     */
    public static long parseSize(String value) {
        if (value == null) return -1;
        Matcher m = SIZE.matcher(value.trim().toLowerCase(Locale.ROOT));
        if (!m.matches()) return -1;
        long n;
        try {
            n = Long.parseLong(m.group(1));
        } catch (NumberFormatException e) {
            return -1;
        }
        int shift;
        switch (m.group(2)) {
            case "k": shift = 10; break;
            case "m": shift = 20; break;
            case "g": shift = 30; break;
            case "t": shift = 40; break;
            default: shift = 0;
        }
        if (shift > 0 && n > (Long.MAX_VALUE >> shift)) return -1;
        return n << shift;
    }

    public static String human(long bytes) {
        if (bytes < 1024) return bytes + " bytes";
        String[] units = {"KB", "MB", "GB", "TB"};
        double v = bytes;
        int i = -1;
        do {
            v /= 1024;
            i++;
        } while (v >= 1024 && i < units.length - 1);
        return (v == Math.floor(v) ? String.valueOf((long) v) : String.format(Locale.ROOT, "%.1f", v)) + " " + units[i];
    }
}
