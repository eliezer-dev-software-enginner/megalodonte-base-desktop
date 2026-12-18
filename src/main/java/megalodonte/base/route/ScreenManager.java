package megalodonte.base.route;

import javafx.stage.Stage;
import megalodonte.application.ErrorReporter;
import megalodonte.base.components.ComponentInterface;
import megalodonte.base.components.ScreenComponent;
import megalodonte.base.route.v2.ScreenContextBase;
import megalodonte.base.route.v2.ScreenContextInterface;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Screen lifecycle manager owned by megalodonte-base. Tracks the active screen
 * per stage and the spawned windows, owning the shared mount/destroy logic so
 * that both the router (navigation) and {@link ScreenContextBase} (window
 * spawning) tear down screens the same way (scope cancel + onDestroy).
 */
public final class ScreenManager {
    private static final Logger log = LoggerFactory.getLogger(ScreenManager.class);

    /**
     * The screen mounted on a stage together with its context, kept so the screen can be
     * destroyed (scope cancelled, then {@code onDestroy()}) when it is replaced.
     *
     * @param screen the mounted screen
     * @param ctx    the context created for it, owner of its cancellation scope
     */
    private record ActiveScreen(ScreenComponent screen, ScreenContextInterface ctx) {}

    private final RouteTable table;
    private final Map<Stage, ActiveScreen> activeScreens = new HashMap<>();
    private final List<Stage> spawnedWindows = new ArrayList<>();

    /**
     * Creates a manager with no mounted screens.
     *
     * @param table routes resolved by {@link #resolve(String)}
     */
    public ScreenManager(RouteTable table) {
        this.table = table;
    }

    /**
     * Resolves a navigated path through the shared {@link RouteTable}.
     *
     * @param path navigated path, e.g. {@code "user/123"}
     * @return the matched route and its parameters
     * @throws RouteNotFoundException if no route matches
     */
    public RouteTable.ResolvedRoute resolve(String path) {
        return table.resolve(path);
    }

    /**
     * Mounts a screen on the given stage, destroying any previously active
     * screen on that stage. Calls {@code onMount()} before returning.
     * <p>
     * Must run on the JavaFX Application Thread. Order: stop live-reload tracking of
     * the stage; cancel the previous screen's scope and call its {@code onDestroy()};
     * create a new {@link ScreenContextBase} with the route parameters; build the
     * screen with the route's factory; {@code render()} it; start live-reload tracking
     * of the new root; call {@code onMount()}. Nothing is attached to the stage here:
     * when {@code onMount()} runs the view is not on screen yet, and the caller puts
     * it on the stage afterwards.
     * <p>
     * If the factory fails, the previous screen has already been destroyed and the
     * stage is left without an active screen.
     *
     * @param stage  the stage to host the screen (may be a brand-new spawned window)
     * @param route  the route to mount
     * @param params values of the route's dynamic segments
     * @param router router passed to the new context for further navigation
     * @return the mounted view and its route props
     * @throws RouteResolutionException if the route's factory throws
     * @throws IllegalStateException if the screen's {@code render()} does not return a
     *         {@link ComponentInterface}, or (in a live-reload session) its root is not
     *         a {@link javafx.scene.Parent}
     */
    public RouteResult mount(Stage stage, Route route, Map<String, String> params, RouterBase router) {
        megalodonte.application.reload.LiveReload.untrack(stage);
        ActiveScreen previous = activeScreens.remove(stage);
        if (previous != null) {
            log.debug("Destroying previous screen on stage");
            previous.ctx().scope().cancel();
            previous.screen().onDestroy();
        }

        ScreenContextBase ctx = new ScreenContextBase(stage, router, this);
        ctx.setParams(params);

        ScreenComponent screen;
        try {
            screen = route.factory().create(ctx);
            log.debug("Screen created for route '{}'", route.identification());
        } catch (Exception e) {
            log.error("Failed to create screen for route '{}'", route.identification(), e);
            ErrorReporter.handle(e);
            throw new RouteResolutionException(route.identification(), e);
        }

        activeScreens.put(stage, new ActiveScreen(screen, ctx));

        ComponentInterface<?> view = extractView(screen);
        megalodonte.application.reload.LiveReload.track(stage, screen, (javafx.scene.Parent) view.getJavaFxNode());
        log.debug("Calling onMount() for route '{}'", route.identification());
        screen.onMount();
        return new RouteResult(view, route.props());
    }

    /**
     * Registers a window spawned via {@link ScreenContextBase#spawnWindow(String)}, so
     * {@link #closeAllSpawned()} can close it later. Called after the window is shown.
     *
     * @param stage the spawned window
     */
    public void registerSpawned(Stage stage) {
        spawnedWindows.add(stage);
    }

    /**
     * Removes a spawned window from tracking and destroys its active screen.
     * Does not close the stage (used when the user closes the window).
     * <p>
     * Cancels the screen's scope before calling {@code onDestroy()}, like
     * {@link #mount}. Safe to call for a stage that has no active screen.
     *
     * @param stage the window being closed
     */
    public void destroy(Stage stage) {
        megalodonte.application.reload.LiveReload.untrack(stage);
        spawnedWindows.removeIf(w -> w == stage);
        ActiveScreen active = activeScreens.remove(stage);
        if (active != null) {
            active.ctx().scope().cancel();
            active.screen().onDestroy();
        }
    }

    /**
     * Destroys every spawned window's screen and closes its stage. Iterates over a copy
     * because {@link #destroy(Stage)} removes entries. {@code Stage.close()} does not
     * fire the window's close-request handler, so screens are not destroyed twice.
     */
    public void closeAllSpawned() {
        log.info("Closing {} spawned window(s)", spawnedWindows.size());
        List<Stage> toClose = new ArrayList<>(spawnedWindows);
        for (Stage stage : toClose) {
            destroy(stage);
            stage.close();
        }
    }

    /**
     * Gets the view to show for a newly created screen.
     * <p>
     * A screen that is itself a {@link ComponentInterface} is used directly. A
     * {@link ScreenComponent} is rendered through {@code LiveReload.render}, which in a
     * development session also records the subscriptions created by {@code render()}.
     * Any other object is rendered by calling its public {@code render()} method
     * reflectively. Every failure is reported to {@link ErrorReporter} before being
     * thrown.
     *
     * @param screen the screen returned by the route's factory
     * @return the root component of the screen
     * @throws IllegalStateException if the screen has no {@code render()}, it fails, or
     *         it returns something other than a {@link ComponentInterface}
     */
    private ComponentInterface<?> extractView(Object screen) {
        if (screen instanceof ComponentInterface<?> view) {
            log.debug("Screen implements ComponentInterface directly");
            return view;
        }

        try {
            Object result;
            if (screen instanceof ScreenComponent component) {
                result = megalodonte.application.reload.LiveReload.render(component);
            } else {
                var method = screen.getClass().getMethod("render");
                result = method.invoke(screen);
            }

            if (!(result instanceof ComponentInterface<?> component)) {
                var e = new IllegalStateException(
                        "render() de " + screen.getClass().getSimpleName()
                                + " deve retornar ComponentInterface"
                );
                log.error("render() did not return ComponentInterface for {}", screen.getClass().getSimpleName(), e);
                ErrorReporter.handle(e);
                throw e;
            }

            return component;
        } catch (NoSuchMethodException e) {
            var wrapped = new IllegalStateException(
                    "Screen " + screen.getClass().getSimpleName()
                            + " deve expor render() retornando ComponentInterface",
                    e
            );
            log.error("Screen {} does not expose render() returning ComponentInterface", screen.getClass().getSimpleName(), e);
            ErrorReporter.handle(wrapped);
            throw wrapped;
        } catch (Exception e) {
            var wrapped = new IllegalStateException(
                    "Falha ao invocar render() em " + screen.getClass().getSimpleName(),
                    e
            );
            log.error("Failed to invoke render() on {}", screen.getClass().getSimpleName(), e);
            ErrorReporter.handle(wrapped);
            throw wrapped;
        }
    }
}
