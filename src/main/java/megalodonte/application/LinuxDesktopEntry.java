package megalodonte.application;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;

/**
 * On Linux, GNOME-based desktop environments (Zorin OS included) resolve the dock/
 * taskbar icon for a running window by matching its WM_CLASS against the
 * StartupWMClass of an <em>installed</em> {@code .desktop} file — not from whatever
 * icon the app itself sets via {@code Stage.getIcons()}. A jpackage-built install
 * ships its own {@code .desktop} file so this is normally a non-issue there, but
 * running straight from a JVM (IDE run button, {@code gradle run}, a plain
 * {@code java -jar}, ...) has no {@code .desktop} file at all, so the dock falls
 * back to a generic icon regardless of what the app does at the JavaFX level.
 * <p>
 * <b>StartupWMClass</b>: on Linux/GTK, Glass reports the window's WM_CLASS as the
 * launched {@link javafx.application.Application} subclass's fully-qualified name —
 * confirmed empirically via {@code xprop WM_CLASS}, not the app's display name or
 * {@code javafx.application.name} (that property does not affect WM_CLASS on this
 * Glass/GTK version). The caller passes that class name in explicitly (see
 * {@link MegalodonteApplication}), so apps that define their own launcher subclass
 * get their own distinct WM_CLASS/taskbar icon instead of colliding on the shared
 * {@link JavaFXHost}'s.
 * <p>
 * The extracted icon includes a content hash in its file name, so replacing the
 * bundled PNG produces a new path instead of reusing GNOME's cached image.
 * This installs a minimal per-user {@code .desktop} entry under
 * {@code ~/.local/share/applications}, re-writing it on every startup (cheap, and
 * avoids ever going stale across framework changes), purely so GNOME's icon lookup
 * has something to match against. It's marked {@code NoDisplay=true}: it isn't meant
 * to be launched from the app grid, only to exist for the WM_CLASS match. No-op on
 * non-Linux platforms, and best-effort — any I/O failure is swallowed since this is a
 * cosmetic dev-experience nicety, never something that should stop the app from
 * starting.
 */
final class LinuxDesktopEntry {
    /** Static utility; not instantiable. */
    private LinuxDesktopEntry() {}

    /**
     * Writes the icon and the {@code <slug>-dev.desktop} entry for this app. Called by
     * {@link Bootstrap#dispatch} on the JavaFX Application Thread, before the primary
     * stage is shown, so the dock finds the entry when the window is mapped.
     * Does nothing on non-Linux systems, when any argument is {@code null}, or when the
     * icon resource does not exist; I/O failures are ignored.
     *
     * @param appName          display name; also the source of the file-name slug, e.g.
     *                         {@code "My App"} becomes {@code my-app-dev.desktop}
     * @param iconResourcePath classpath path of a PNG icon, with or without leading {@code /}
     * @param startupWmClass   fully-qualified name of the launched
     *                         {@link javafx.application.Application} subclass
     */
    static void ensure(String appName, String iconResourcePath, String startupWmClass) {
        if (!isLinux() || appName == null || iconResourcePath == null || startupWmClass == null) return;

        try {
            String slug = slug(appName);
            Path iconFile = extractIcon(slug, iconResourcePath);
            if (iconFile == null) return;

            Path desktopFile = appDataPath(".local/share/applications", slug + "-dev.desktop");
            Files.createDirectories(desktopFile.getParent());
            Files.writeString(desktopFile, """
                    [Desktop Entry]
                    Type=Application
                    Name=%s (dev)
                    Exec=true
                    Icon=%s
                    StartupWMClass=%s
                    Terminal=false
                    NoDisplay=true
                    """.formatted(appName, iconFile, startupWmClass));
        } catch (IOException ignored) {
            // Best effort — never prevents the application from starting
        }
    }

    /**
     * Copies the icon resource to
     * {@code ~/.local/share/icons/hicolor/256x256/apps}, under a content-hashed name. The
     * directory says 256x256 regardless of the image's real size; the entry refers to the
     * file by absolute path, so the size directory is only a location.
     * Older hashed copies are never deleted.
     *
     * @param slug         file-name prefix derived from the app name
     * @param resourcePath classpath path of the icon
     * @return the written file, or {@code null} if the resource was not found
     * @throws IOException if reading the resource or writing the file fails
     */
    private static Path extractIcon(String slug, String resourcePath) throws IOException {
        ClassLoader classLoader = Thread.currentThread().getContextClassLoader();
        if (classLoader == null) classLoader = LinuxDesktopEntry.class.getClassLoader();

        String normalized = resourcePath.startsWith("/") ? resourcePath.substring(1) : resourcePath;
        try (InputStream in = classLoader.getResourceAsStream(normalized)) {
            if (in == null) return null;
            byte[] iconBytes = in.readAllBytes();
            Path iconFile = appDataPath(".local/share/icons/hicolor/256x256/apps", iconFileName(slug, iconBytes));
            Files.createDirectories(iconFile.getParent());
            Files.write(iconFile, iconBytes);
            return iconFile;
        }
    }

    /**
     * Builds the icon file name from the slug and the first 6 bytes of the image's SHA-256,
     * written as 12 hex characters, e.g. {@code my-app-1a2b3c4d5e6f.png}. A changed icon
     * gets a new name, so GNOME cannot serve its cached copy of the old image.
     *
     * @param slug      file-name prefix
     * @param iconBytes icon content
     * @return the file name, always with a {@code .png} extension
     * @throws IllegalStateException if the JVM has no SHA-256 implementation
     */
    static String iconFileName(String slug, byte[] iconBytes) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(iconBytes);
            return slug + "-" + HexFormat.of().formatHex(digest, 0, 6) + ".png";
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /**
     * Resolves a path under the user's home directory.
     *
     * @param relativeDir directory relative to {@code user.home}
     * @param fileName    file name inside it
     * @return the absolute path
     */
    private static Path appDataPath(String relativeDir, String fileName) {
        return Path.of(System.getProperty("user.home")).resolve(relativeDir).resolve(fileName);
    }

    /**
     * Lower-cases the app name and replaces every run of characters other than
     * {@code a-z}/{@code 0-9} with a single {@code -}, e.g. {@code "Meu App 2!"} becomes
     * {@code "meu-app-2-"}. Accented letters are replaced too.
     *
     * @param appName display name
     * @return a name safe for file names
     */
    private static String slug(String appName) {
        return appName.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-");
    }

    /**
     * Detects Linux from the {@code os.name} system property.
     *
     * @return whether the JVM runs on Linux
     */
    private static boolean isLinux() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("linux");
    }
}
