package megalodonte.application;

import javafx.application.Application;
import javafx.scene.image.Image;
import javafx.stage.Stage;
import megalodonte.base.theme.FontLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URL;
import java.util.function.Consumer;

/**
 * Internal bootstrap that wires the JavaFX lifecycle to the Megalodonte framework.
 * <p>
 * Called by {@link MegalodonteApplication#start} once JavaFX is ready. Handles:
 * <ol>
 *   <li>App name and {@code .desktop} entry (Linux dev mode)</li>
 *   <li>Custom font loading via {@link FontLoader}</li>
 *   <li>{@link Context} creation and registration</li>
 *   <li>Application handler invocation</li>
 *   <li>Stage show</li>
 * </ol>
 * The static fields are written by {@link MegalodonteApp} before
 * {@link Application#launch} and read here on the JavaFX Application Thread.
 */
public final class Bootstrap {
    private static final Logger log = LoggerFactory.getLogger(Bootstrap.class);

    // Context and Event have different lifecycles — context arrives once at startup,
    // events arrive later, asynchronously.
    /** Application startup handler, called once with the {@link Context}. */
    public static Consumer<Context> handler;
    /** Framework event handler (e.g. {@link MegalodonteApp.Event#CloseRequest}). */
    public static Consumer<MegalodonteApp.Event> eventHandler;
    /** Application display name, or null if not set. */
    public static String appName = null;
    /** Classpath resource path for the app icon, or null if not set. */
    public static String appIconResourcePath = null;

    /**
     * Main bootstrap entry point. Wires the stage, loads fonts, creates the context,
     * invokes the application handler, and shows the stage.
     * <p>
     * Runs on the JavaFX Application Thread. The handler normally sets the first view
     * (through {@link Context#useView} or a router), so the stage already has a scene
     * when it is shown here. During a live-reload restart, saved bounds are applied
     * before showing, and a primary window that was hidden stays hidden.
     *
     * @param appClass the concrete {@link Application} class (determines WM_CLASS on Linux)
     * @param stage    the primary JavaFX stage
     * @param args     command-line arguments
     */
    public static void dispatch(Class<? extends Application> appClass, Stage stage, String[] args) {
        megalodonte.platform.javafx.JavaFxPlatform.initialize();
        megalodonte.application.reload.LiveReload.markPrimary(stage);
        log.info("Bootstrap dispatch starting for {}", appClass.getSimpleName());

        applyAppIcon(stage);

        if (appName != null) {
            log.info("Setting application name: '{}'", appName);
            applyAppName(stage);

            // Ensures a .desktop entry exists for running directly from JVM (IDE, gradle run, ...)
            // — without an installed package, GNOME/Zorin has nothing to match the WM_CLASS
            // and the dock falls back to the generic Java icon. StartupWMClass uses
            // appClass.getName(): that, not appName, is what Glass/GTK actually reports
            // as WM_CLASS (confirmed via xprop). See LinuxDesktopEntry.
            LinuxDesktopEntry.ensure(appName, appIconResourcePath, appClass.getName());
        }

        // Registers fonts from assets/fonts/ (see FontLoader) before any Scene is created —
        // this is what makes family names usable in ThemeTypography.fontFamily().
        // Silent no-op if the app doesn't have this directory.
        log.debug("Loading custom fonts from assets/fonts/");
        int fontsLoaded = FontLoader.loadAll();
        log.debug("Font loading complete: {} font(s) registered", fontsLoaded);

        var context = new Context(stage, args);
        MegalodonteApp.setCurrentContext(context);
        stage.setOnCloseRequest(e -> {
            context.close();
            dispatchEvent(MegalodonteApp.Event.CloseRequest);
        });

        if (handler != null) {
            log.debug("Invoking application handler");
            handler.accept(context);
        } else {
            log.warn("No application handler registered");
        }

        if (megalodonte.application.reload.LiveReload.restoreBeforeShow(stage)) {
            stage.show();
            megalodonte.application.reload.LiveReload.restoreFocusAfterShow(stage);
        }
        log.info("Bootstrap dispatch complete, stage shown");
    }

    /**
     * Bootstraps with the shared {@link JavaFXHost} class as the WM_CLASS source.
     *
     * @param stage the primary JavaFX stage
     * @param args  command-line arguments
     * @see #dispatch(Class, Stage, String[])
     */
    public static void dispatch(Stage stage, String[] args) {
        dispatch(JavaFXHost.class, stage, args);
    }

    /**
     * Bootstraps with {@link JavaFXHost} and no command-line arguments.
     *
     * @param stage the primary JavaFX stage
     * @see #dispatch(Class, Stage, String[])
     */
    public static void dispatch(Stage stage) {
        dispatch(stage, new String[0]);
    }

    /**
     * Applies the icon configured through {@link MegalodonteApp#appIcon(String)} to a stage.
     * Framework-created secondary stages call this method so they inherit the application icon.
     *
     * @param stage stage that should receive the application icon
     */
    public static void applyAppIcon(Stage stage) {
        applyStageIcon(stage, null);
    }

    /**
     * Applies a route icon when one is provided, otherwise falls back to the application icon.
     * Replacing the icon list also prevents stale route icons from accumulating while navigating.
     *
     * @param stage             stage whose icon should be updated
     * @param routeIconPath     route-specific image URL or classpath path, as accepted by
     *                          {@link Image#Image(String)}; {@code null} or blank uses
     *                          the app icon. The image is loaded synchronously
     * @throws IllegalArgumentException if {@code routeIconPath} is not a valid URL and no
     *         classpath resource has that name
     */
    public static void applyStageIcon(Stage stage, String routeIconPath) {
        stage.getIcons().clear();

        if (routeIconPath != null && !routeIconPath.isBlank()) {
            stage.getIcons().add(new Image(routeIconPath));
            return;
        }

        URL iconResource = findAppIconResource();
        if (iconResource != null) {
            stage.getIcons().add(new Image(iconResource.toExternalForm()));
        }
    }

    /**
     * Looks up the icon configured with {@link MegalodonteApp#appIcon(String)} on the
     * classpath. A leading {@code /} is removed because {@link ClassLoader#getResource}
     * expects names without it; the thread's context class loader is preferred so
     * resources of the application module are found.
     *
     * @return the icon URL, or {@code null} when no icon is configured or it does not
     *         exist (a warning is logged)
     */
    private static URL findAppIconResource() {
        if (appIconResourcePath == null || appIconResourcePath.isBlank()) {
            return null;
        }

        String normalizedPath = appIconResourcePath.startsWith("/")
                ? appIconResourcePath.substring(1)
                : appIconResourcePath;
        ClassLoader classLoader = Thread.currentThread().getContextClassLoader();
        if (classLoader == null) {
            classLoader = Bootstrap.class.getClassLoader();
        }

        URL resource = classLoader.getResource(normalizedPath);
        if (resource == null) {
            log.warn("Application icon resource not found: '{}'", appIconResourcePath);
        }
        return resource;
    }

    /**
     * Publishes the display name as the {@code javafx.application.name} system property.
     *
     * @param stage primary stage; currently unused
     */
    private static void applyAppName(Stage stage) {
        // JavaFX windows use Glass for their native identity. Initializing AWT here
        // starts a second X11 toolkit inside GTK startup and can leave the native
        // event loop spinning (black, unresponsive window on Linux).
        // Bootstrap already assigns the JavaFX name; LinuxDesktopEntry matches Glass.
        System.setProperty("javafx.application.name", appName);
    }


    /**
     * Dispatches a framework event to the registered event handler. Runs synchronously
     * on the caller's thread (the JavaFX Application Thread for
     * {@link MegalodonteApp.Event#CloseRequest}); events are dropped when no handler is
     * registered.
     *
     * @param event the event to dispatch (e.g. {@link MegalodonteApp.Event#CloseRequest})
     */
    public static void dispatchEvent(MegalodonteApp.Event event) {
        log.debug("Dispatching event: {}", event);
        if (eventHandler != null) {
            eventHandler.accept(event);
        } else {
            log.debug("No event handler registered, ignoring event: {}", event);
        }
    }
}
