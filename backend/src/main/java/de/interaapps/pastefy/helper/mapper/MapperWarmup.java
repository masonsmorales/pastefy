package de.interaapps.pastefy.helper.mapper;

import org.javawebstack.abstractdata.mapper.MapperTypeSpec;

import java.io.IOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;

/**
 * Fills the abstract-data mapper's type cache before the server takes requests.
 * <p>
 * {@link MapperTypeSpec} keeps its per-class cache in a static, unsynchronized {@code HashMap} and fills it with
 * {@code computeIfAbsent} the first time a class is mapped. When two request threads map classes for the first time at
 * once (the Explore page loads several lists in parallel), {@code HashMap.computeIfAbsent} throws
 * {@code ConcurrentModificationException} and the request fails with a 500. Once a class is cached, later lookups only
 * read the map, which is safe from many threads. So this class maps every Pastefy class once, on one thread, at
 * startup.
 */
public final class MapperWarmup {
    private static final String PACKAGE_PATH = "de/interaapps/pastefy/";

    private MapperWarmup() {
    }

    /** Caches the mapper spec of every class in the Pastefy package. Returns how many classes were cached. */
    public static int warm() {
        ClassLoader loader = MapperWarmup.class.getClassLoader();
        int count = 0;
        for (String name : classNames()) {
            try {
                Class<?> type = Class.forName(name, false, loader);
                if (type.isInterface() || type.isAnnotation() || type.isAnonymousClass() || type.isSynthetic())
                    continue;
                if (MapperTypeSpec.get(type) != null)
                    count++;
            } catch (Throwable ignored) {
                // A class the mapper can't describe is never serialized, so there is nothing to cache.
            }
        }
        return count;
    }

    static List<String> classNames() {
        List<String> names = new ArrayList<>();
        try {
            URL location = MapperWarmup.class.getProtectionDomain().getCodeSource().getLocation();
            Path path = Paths.get(location.toURI());
            if (Files.isDirectory(path)) {
                Path root = path.resolve(PACKAGE_PATH);
                if (!Files.isDirectory(root)) return names;
                try (Stream<Path> files = Files.walk(root)) {
                    files.filter(p -> p.toString().endsWith(".class"))
                            .forEach(p -> names.add(toClassName(path.relativize(p).toString().replace('\\', '/'))));
                }
            } else {
                try (JarFile jar = new JarFile(path.toFile())) {
                    Enumeration<JarEntry> entries = jar.entries();
                    while (entries.hasMoreElements()) {
                        String entry = entries.nextElement().getName();
                        if (entry.startsWith(PACKAGE_PATH) && entry.endsWith(".class"))
                            names.add(toClassName(entry));
                    }
                }
            }
        } catch (IOException | URISyntaxException | SecurityException | NullPointerException e) {
            // Without a list the cache fills lazily as before.
        }
        return names;
    }

    private static String toClassName(String entry) {
        return entry.substring(0, entry.length() - ".class".length()).replace('/', '.');
    }
}
