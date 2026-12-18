package megalodonte.base.route;

import javafx.stage.Stage;
import megalodonte.application.Context;

/**
 * Contract for routers that resolve routes and produce screen views.
 * Implemented by the concrete router in {@code megalodonte-router}.
 *
 * <p>Navigation-only: route storage lives in {@link RouteTable} and window
 * spawning lives in {@code megalodonte.base.route.v2.ScreenContextBase}.</p>
 */
public interface RouterBase {
    /**
     * Binds this router to the application context, enabling navigation. Called by
     * {@link Context#useRouter(RouterBase)} before {@link #entrypoint()}.
     *
     * @param context application context that owns the primary stage
     */
    void bind(Context context);

    /**
     * Mounts the entrypoint route of the {@link RouteTable} on the primary stage.
     * The screen is created, rendered and its {@code onMount()} runs before this
     * returns; the caller then puts the view on the stage.
     *
     * @return the mounted view and its route properties
     * @throws RouteNotFoundException if the entrypoint path matches no route
     */
    RouteResult entrypoint();

    /**
     * Mounts the route for {@code path} on {@code selfStage}, destroying the screen
     * currently mounted there. Only mounts; applying the view to the stage is done by
     * the caller ({@link megalodonte.base.route.v2.ScreenContextBase}).
     *
     * @param path      navigated path, e.g. {@code "user/123"}
     * @param selfStage stage whose screen is replaced
     * @return the mounted view and its route properties
     * @throws RouteNotFoundException if no route matches {@code path}
     */
    RouteResult navigateOnStage(String path, Stage selfStage);

    /**
     * Mounts the route for {@code path} on the primary stage and then destroys and
     * closes every spawned window. Used for flows such as logout that must return to a
     * single, clean window.
     *
     * @param path navigated path
     * @return the view mounted on the primary stage and its route properties
     * @throws RouteNotFoundException if no route matches {@code path}
     */
    RouteResult navigateAndCloseOthers(String path);

    /**
     * Returns the primary stage of the bound application context.
     *
     * @return the primary JavaFX stage
     * @throws IllegalStateException if {@link #bind(Context)} has not been called yet
     */
    Stage mainStage();
}