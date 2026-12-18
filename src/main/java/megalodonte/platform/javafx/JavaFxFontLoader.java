package megalodonte.platform.javafx;
import megalodonte.base.theme.ThemeTypography;

import javafx.scene.text.Font;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.net.JarURLConnection;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLConnection;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;

/**
 * Auto-discovers and registers font files with JavaFX, so their family names
 * become usable as {@code -fx-font-family} (and {@link ThemeTypography#fontFamily()})
 * without the application having to load each file by hand.
 * <p>
 * <b>Convention:</b> client applications should place their font files (.ttf/.otf) under
 * a {@code assets/fonts/} resource directory (e.g.
 * {@code src/main/resources/assets/fonts/roboto/Roboto-Regular.ttf}). Subdirectories are
 * scanned recursively, so families can be organized into their own folders. Nothing needs
 * to be registered per file or per family — dropping a font file under that directory is
 * enough for the application to be able to use its family name.
 * <p>
 * This runs automatically once at startup (see {@link megalodonte.application.Bootstrap#dispatch}), so applications
 * built on this framework normally never need to call it directly. It's safe to call more
 * than once (JavaFX simply re-registers the same family) and it's a no-op — not an error —
 * when the directory doesn't exist, so apps that don't ship custom fonts pay no cost.
 * <p>
 * It is reached through {@code megalodonte.base.theme.FontLoader}, whose hook
 * {@link JavaFxPlatform#initialize()} points here. Errors are logged and counted as
 * "not loaded"; they never stop the application.
 */
public final class JavaFxFontLoader {
    private static final Logger log = LoggerFactory.getLogger(JavaFxFontLoader.class);

    /** Conventional classpath resource directory client apps should place their fonts under. */
    public static final String DEFAULT_FONTS_DIRECTORY = "assets/fonts";

    private static final List<String> SUPPORTED_EXTENSIONS = List.of(".ttf", ".otf");

    /** Static utility; not instantiable. */
    private JavaFxFontLoader() {}

    /**
     * Scans {@link #DEFAULT_FONTS_DIRECTORY} (on every classpath root — app jar, dependency
     * jars, exploded classes dir when running from an IDE) and registers every font file
     * found with {@link Font#loadFont(InputStream, double)}.
     *
     * @return how many font files were successfully registered
     */
    public static int loadAll() {
        return loadAll(DEFAULT_FONTS_DIRECTORY);
    }

    /**
     * Same as {@link #loadAll()}, but scanning a custom resource directory instead of the
     * conventional {@link #DEFAULT_FONTS_DIRECTORY}.
     * <p>
     * Every classpath root that contains the directory is scanned, so fonts shipped by
     * several jars are all registered. Fonts are loaded at 12 pt; the size only matters
     * for the returned {@code Font} object, the registered family can be used at any
     * size.
     *
     * @param resourceDirectory classpath directory, with or without leading or trailing
     *                          {@code /}
     * @return how many font files were successfully registered; 0 if the directory is
     *         missing or cannot be listed
     */
    public static int loadAll(String resourceDirectory) {
        ClassLoader classLoader = resolveClassLoader();
        String normalized = normalize(resourceDirectory);
        log.debug("Scanning for fonts in '{}'", normalized);

        try {
            Enumeration<URL> roots = classLoader.getResources(normalized);
            int loaded = 0;
            while (roots.hasMoreElements()) {
                loaded += loadFromRoot(roots.nextElement(), normalized);
            }
            log.debug("Font scan complete: {} font(s) loaded from '{}'", loaded, normalized);
            return loaded;
        } catch (IOException e) {
            log.error("Failed to resolve fonts directory '{}': {}", normalized, e.getMessage());
            return 0;
        }
    }

    /**
     * Chooses the class loader used to find the font directory: the thread's context class
     * loader, which sees the application's resources, or this class's loader as fallback.
     *
     * @return the class loader to search
     */
    private static ClassLoader resolveClassLoader() {
        ClassLoader contextClassLoader = Thread.currentThread().getContextClassLoader();
        return contextClassLoader != null ? contextClassLoader : JavaFxFontLoader.class.getClassLoader();
    }

    /**
     * Turns a directory name into the form expected by {@link ClassLoader#getResources}
     * and by jar entry prefixes: no leading slash, exactly one trailing slash, e.g.
     * {@code "/assets/fonts"} becomes {@code "assets/fonts/"}. The trailing slash keeps
     * {@code assets/fonts-old/} from matching the prefix {@code assets/fonts}.
     *
     * @param dir directory as given by the caller
     * @return the normalized directory
     */
    private static String normalize(String dir) {
        String noLeadingSlash = dir.startsWith("/") ? dir.substring(1) : dir;
        return noLeadingSlash.endsWith("/") ? noLeadingSlash : noLeadingSlash + "/";
    }

    /**
     * A resource directory can resolve to a plain filesystem path (running from an IDE /
     * exploded classes) or to a path inside a jar (packaged app) — each needs a different
     * scanning strategy, since a "jar:" URL isn't walkable with {@link Files#walk}.
     * Other protocols (for example {@code jrt:} or custom loaders) are logged and skipped.
     *
     * @param root              URL of the directory in one classpath root
     * @param resourceDirectory normalized directory, used as entry prefix inside jars
     * @return how many fonts were registered from this root
     */
    private static int loadFromRoot(URL root, String resourceDirectory) {
        try {
            return switch (root.getProtocol()) {
                case "file" -> loadFromDirectory(Path.of(root.toURI()));
                case "jar" -> loadFromJar(root, resourceDirectory);
                default -> {
                    log.warn("Unsupported resource protocol '{}' for {}", root.getProtocol(), root);
                    yield 0;
                }
            };
        } catch (URISyntaxException e) {
            log.error("Invalid fonts directory URL '{}': {}", root, e.getMessage());
            return 0;
        }
    }

    /**
     * Walks a file-system directory recursively and registers every {@code .ttf} or
     * {@code .otf} file found.
     *
     * @param dir directory to walk
     * @return how many fonts were registered; 0 if {@code dir} is not a directory or
     *         cannot be walked
     */
    private static int loadFromDirectory(Path dir) {
        if (!Files.isDirectory(dir)) return 0;

        log.debug("Loading fonts from directory: {}", dir);
        try (Stream<Path> walk = Files.walk(dir)) {
            return (int) walk
                    .filter(Files::isRegularFile)
                    .filter(file -> hasSupportedExtension(file.getFileName().toString()))
                    .filter(JavaFxFontLoader::loadFontFile)
                    .count();
        } catch (IOException e) {
            log.error("Failed to scan fonts directory '{}': {}", dir, e.getMessage());
            return 0;
        }
    }

    /**
     * Registers one font file with JavaFX.
     *
     * @param file font file
     * @return {@code true} if JavaFX accepted the font; {@code false} if the file is not a
     *         valid font or cannot be read
     */
    private static boolean loadFontFile(Path file) {
        try (InputStream in = Files.newInputStream(file)) {
            boolean loaded = Font.loadFont(in, 12) != null;
            if (loaded) log.debug("Registered font: {}", file.getFileName());
            return loaded;
        } catch (IOException e) {
            log.error("Failed to load font '{}': {}", file, e.getMessage());
            return false;
        }
    }

    /**
     * Registers every font entry of the jar whose name starts with the directory prefix.
     * Scans all entries of the jar, since a jar has no directory index.
     * <p>
     * The {@code JarFile} is closed after the scan. Note that the connection uses URL
     * caching (the JDK default), so {@code getJarFile()} may return the instance kept in
     * the JDK's jar cache; closing it can affect later reads through cached
     * {@code jar:} URLs of the same file.
     *
     * @param root              {@code jar:} URL of the directory
     * @param resourceDirectory normalized directory prefix
     * @return how many fonts were registered from this jar
     */
    private static int loadFromJar(URL root, String resourceDirectory) {
        try {
            URLConnection connection = root.openConnection();
            if (!(connection instanceof JarURLConnection jarConnection)) return 0;

            try (JarFile jarFile = jarConnection.getJarFile()) {
                log.debug("Loading fonts from jar: {}", root);
                int loaded = 0;
                Enumeration<JarEntry> entries = jarFile.entries();
                while (entries.hasMoreElements()) {
                    JarEntry entry = entries.nextElement();
                    if (entry.isDirectory()) continue;
                    if (!entry.getName().startsWith(resourceDirectory)) continue;
                    if (!hasSupportedExtension(entry.getName())) continue;

                    try (InputStream in = jarFile.getInputStream(entry)) {
                        if (Font.loadFont(in, 12) != null) {
                            loaded++;
                            log.debug("Registered font from jar: {}", entry.getName());
                        }
                    } catch (IOException e) {
                        log.error("Failed to load font '{}' from jar: {}", entry.getName(), e.getMessage());
                    }
                }
                return loaded;
            }
        } catch (IOException e) {
            log.error("Failed to open jar for fonts scan: {}", e.getMessage());
            return 0;
        }
    }

    /**
     * Checks the file extension, ignoring case.
     *
     * @param name file or entry name
     * @return whether it ends with {@code .ttf} or {@code .otf}
     */
    private static boolean hasSupportedExtension(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return SUPPORTED_EXTENSIONS.stream().anyMatch(lower::endsWith);
    }
}

