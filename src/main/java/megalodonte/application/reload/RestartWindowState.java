package megalodonte.application.reload;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import javafx.geometry.Rectangle2D;
import javafx.stage.Screen;
import javafx.stage.Stage;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Session-local window metadata used only when a development child JVM restarts.
 * <p>
 * When a change cannot be hot-swapped, {@code megalodonte dev} asks the running app
 * for a snapshot (see {@link LiveReload#snapshotForRestart()}), kills it and starts a
 * new JVM, which reads the snapshot back so its windows reopen where they were. The
 * file lives in the reload session directory given by {@link #SESSION_PROPERTY}.
 */
final class RestartWindowState {
    /** System property, set by {@link ReloadAgent#premain}, holding the session directory. */
    static final String SESSION_PROPERTY = "megalodonte.live.session";
    private static final String FILE = "window-state.json";

    /**
     * Saved state of one framework-managed window.
     *
     * @param id         stable window identity: {@code "primary"} or {@code "window-N"}
     *                   in spawn order
     * @param x          screen x of the window, in JavaFX (logical) pixels
     * @param y          screen y of the window
     * @param width      window width, including decorations
     * @param height     window height, including decorations
     * @param maximized  whether the window was maximized
     * @param fullScreen whether the window was in full-screen mode
     * @param iconified  whether the window was minimized
     * @param showing    whether the window was visible; a hidden window is not shown again
     */
    record Window(String id, double x, double y, double width, double height,
                  boolean maximized, boolean fullScreen, boolean iconified, boolean showing) {}
    /**
     * Saved state of all windows of the application.
     *
     * @param applicationFocused whether one of the windows had the keyboard focus
     * @param focusedWindow      id of that window, or {@code null}
     * @param windows            saved windows by id, in capture order
     */
    record Snapshot(boolean applicationFocused, String focusedWindow, Map<String, Window> windows) {}

    /** Static utility; not instantiable. */
    private RestartWindowState() {}

    /**
     * Locates the snapshot file of the current session.
     *
     * @return {@code <session>/window-state.json}, or {@code null} outside a live-reload
     *         session
     */
    static Path file() {
        String session = System.getProperty(SESSION_PROPERTY);
        return session == null || session.isBlank() ? null : Path.of(session).resolve(FILE);
    }

    /**
     * Writes the snapshot as JSON (format version 1). Does nothing outside a session.
     * <p>
     * The JSON is written to a temporary file in the same directory and then moved over
     * the target, atomically when the file system supports it, so the next JVM never
     * reads a half-written file. The temporary file is deleted if anything fails.
     *
     * @param snapshot state to persist
     * @throws IOException if the file cannot be written or moved
     */
    static void write(Snapshot snapshot) throws IOException {
        Path target = file();
        if (target == null) return;
        JsonObject root = new JsonObject();
        root.addProperty("version", 1);
        root.addProperty("applicationFocused", snapshot.applicationFocused());
        if (snapshot.focusedWindow() != null) root.addProperty("focusedWindow", snapshot.focusedWindow());
        JsonArray windows = new JsonArray();
        snapshot.windows().values().forEach(window -> {
            JsonObject item = new JsonObject();
            item.addProperty("id", window.id());
            item.addProperty("x", window.x());
            item.addProperty("y", window.y());
            item.addProperty("width", window.width());
            item.addProperty("height", window.height());
            item.addProperty("maximized", window.maximized());
            item.addProperty("fullScreen", window.fullScreen());
            item.addProperty("iconified", window.iconified());
            item.addProperty("showing", window.showing());
            windows.add(item);
        });
        root.add("windows", windows);
        Files.createDirectories(target.getParent());
        Path temporary = Files.createTempFile(target.getParent(), ".window-state-", ".tmp");
        try {
            Files.writeString(temporary, root.toString(), StandardCharsets.UTF_8);
            try {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    /**
     * Reads the snapshot written by the previous JVM of this session.
     * Windows with a blank id, non-finite coordinates or a non-positive size are dropped.
     *
     * @return the snapshot, or {@code null} outside a session, when no file exists, when
     *         its version is not 1, or when it cannot be parsed (a diagnostic is printed)
     */
    static Snapshot read() {
        Path target = file();
        if (target == null || !Files.isRegularFile(target)) return null;
        try {
            JsonObject root = JsonParser.parseString(Files.readString(target, StandardCharsets.UTF_8)).getAsJsonObject();
            if (!root.has("version") || root.get("version").getAsInt() != 1) return null;
            Map<String, Window> windows = new LinkedHashMap<>();
            for (var element : root.getAsJsonArray("windows")) {
                JsonObject item = element.getAsJsonObject();
                Window window = new Window(item.get("id").getAsString(), item.get("x").getAsDouble(),
                        item.get("y").getAsDouble(), item.get("width").getAsDouble(),
                        item.get("height").getAsDouble(), item.get("maximized").getAsBoolean(),
                        item.get("fullScreen").getAsBoolean(), item.get("iconified").getAsBoolean(),
                        item.get("showing").getAsBoolean());
                if (valid(window)) windows.put(window.id(), window);
            }
            String focusedWindow = root.has("focusedWindow") ? root.get("focusedWindow").getAsString() : null;
            return new Snapshot(root.get("applicationFocused").getAsBoolean(), focusedWindow, windows);
        } catch (RuntimeException | IOException invalid) {
            ReloadConsole.error("Ignoring invalid window restart state: " + invalid.getMessage());
            return null;
        }
    }

    /**
     * Applies saved bounds and modes to a stage before it is shown. Bounds are set first,
     * so un-maximizing or leaving full screen later returns to the saved size. Must run on
     * the JavaFX Application Thread.
     *
     * @param stage  stage to configure
     * @param window saved state; {@code null} leaves the stage unchanged
     */
    static void restore(Stage stage, Window window) {
        if (window == null) return;
        Rectangle2D bounds = visibleBounds(window);
        stage.setX(bounds.getMinX());
        stage.setY(bounds.getMinY());
        stage.setWidth(bounds.getWidth());
        stage.setHeight(bounds.getHeight());
        stage.setMaximized(window.maximized());
        stage.setFullScreen(window.fullScreen());
        stage.setIconified(window.iconified());
    }

    /**
     * Checks that a decoded window can be applied to a stage.
     *
     * @param window decoded window
     * @return whether it has an id, finite coordinates and a positive size
     */
    private static boolean valid(Window window) {
        return window.id() != null && !window.id().isBlank()
                && Double.isFinite(window.x()) && Double.isFinite(window.y())
                && Double.isFinite(window.width()) && Double.isFinite(window.height())
                && window.width() > 0 && window.height() > 0;
    }

    /**
     * Keep a restored window reachable when monitors were disconnected between restarts.
     * <p>
     * If the saved rectangle intersects the visual bounds (screen minus task bars) of
     * any current screen, it is used as is. Otherwise the window is centered on the
     * primary screen, shrunk to fit: with a 1920 x 1040 visual area at (0, 0), a
     * 2400 x 800 window saved on a monitor that is gone becomes 1920 x 800 at
     * (0, (1040 - 800) / 2 = 120).
     *
     * @param window saved window
     * @return bounds to apply
     */
    private static Rectangle2D visibleBounds(Window window) {
        Rectangle2D requested = new Rectangle2D(window.x(), window.y(), window.width(), window.height());
        boolean visible = Screen.getScreens().stream().map(Screen::getVisualBounds)
                .anyMatch(screen -> screen.intersects(requested));
        if (visible) return requested;
        Rectangle2D screen = Screen.getPrimary().getVisualBounds();
        double width = Math.min(window.width(), screen.getWidth());
        double height = Math.min(window.height(), screen.getHeight());
        return new Rectangle2D(screen.getMinX() + (screen.getWidth() - width) / 2,
                screen.getMinY() + (screen.getHeight() - height) / 2, width, height);
    }
}
