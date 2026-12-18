package megalodonte.base.route.v2;

import javafx.scene.Scene;
import javafx.stage.Stage;
import megalodonte.base.async.RunnableThrowing;
import megalodonte.base.async.Scope;
import megalodonte.base.route.RouteNotFoundException;
import megalodonte.base.route.RouteProps;
import megalodonte.base.route.RouterBase;

import java.util.Map;
import java.util.function.Consumer;

/**
 * Screen-level context provided to each screen. Exposes navigation, route
 * parameters, scope and window spawning. Implemented by {@link ScreenContextBase}.
 * <p>
 * One instance is created per mount, i.e. per navigation or spawned window, and
 * passed to the route's {@code ScreenFactory}. Call its methods on the JavaFX
 * Application Thread unless stated otherwise.
 */
public interface ScreenContextInterface extends megalodonte.contracts.ScreenContextContract {

    /**
     * Cancellation scope bound to this navigation: cancelled automatically when the
     * associated screen is destroyed (by {@code ScreenManager}, on behalf of the
     * {@link RouterBase}), right before {@code onDestroy()} runs. Asynchronous work
     * started with {@code scope().run(...)} is therefore not left hanging after the
     * user navigates elsewhere.
     *
     * @return the scope of this screen; the same instance for the whole mount
     */
    Scope scope();

    /**
     * Navigates to the given route path within this screen's stage.
     *
     * <p>Mutates the existing {@link Scene} root instead of creating a new Scene,
     * preserving window listeners and state. After navigation, applies the destination
     * route's {@link RouteProps} (dimensions, title, resizability) to the stage.</p>
     *
     * <p>If no Scene exists yet on the stage, a new one is created with the route's dimensions.</p>
     *
     * <p>The current screen is destroyed and the new one is created, rendered and
     * mounted synchronously; the visible swap then happens through a 200 ms fade-out of
     * the old root followed by a 200 ms fade-in of the new one (about 400 ms in total).
     * Do not touch this context after calling it: its scope is already cancelled.</p>
     *
     * @param path the route identification to navigate to (e.g. "home", "user/${id}")
     * @throws RouteNotFoundException if no route matches the given path
     */
     void navigate(String path);

    /**
     * Closes every spawned window (including the current one, if it was spawned) and
     * navigates the primary stage to the given path. Intended for logout ("Sair"),
     * guaranteeing a clean return to the authentication screen no matter which window
     * the action came from.
     * <p>
     * The new screen is mounted on the primary stage first; then each spawned window's
     * screen is destroyed and its stage closed.
     *
     * @param path route identification to show on the primary stage
     * @throws RouteNotFoundException if no route matches the given path
     */
    void navigateAndCloseOthers(String path);

    /**
     * Runs the callback once the stage has a Scene. Covers both the case where it does
     * not exist yet (waits for it) and the case where it is already available (runs
     * immediately, on the calling thread).
     * <p>
     * Does nothing if this screen's {@link #scope()} is already cancelled, and a
     * pending wait is abandoned when the scope is cancelled. Note that "has a scene"
     * does not mean "shows this screen": during an in-window navigation the stage keeps
     * its scene, so the callback runs at once even though the new root is attached only
     * after the fade-out. Failures are reported to
     * {@link megalodonte.application.ErrorReporter}.
     *
     * @param callback work that needs the scene, e.g. attaching key bindings
     */
     void whenReady(RunnableThrowing callback);

    /**
     * Returns the scene of the stage this screen belongs to.
     *
     * @return the stage's current {@link Scene}, or {@code null} while a spawned window
     *         is still being built (inside the factory, {@code render()} and
     *         {@code onMount()})
     */
    Scene getJavaFXScene();

    /**
     * Route parameters for the current navigation, resolved from dynamic segments
     * ({@code ${param}}) — e.g. for path {@code "product/${id}"}: {@code { "id" = "123" }}.
     *
     * @return parameter values by name; empty when the route has no dynamic segment
     */
    Map<String, String> getParams();

    /**
     * The JavaFX {@link Stage} this screen is currently attached to.
     *
     * @return the primary stage or the spawned window that hosts this screen
     */
    Stage selfStage();

    /**
     * Returns whether this screen's window is currently in full-screen mode.
     *
     * @return the stage's current full-screen state
     */
    boolean isFullScreen();

    /**
     * Changes this screen's window full-screen mode without exposing JavaFX stage
     * manipulation to application code. Safe to call from any thread; off the FX
     * thread the change is posted with {@code Platform.runLater}.
     *
     * @param fullScreen {@code true} to enter full-screen mode, {@code false} to leave it
     */
    void setFullScreen(boolean fullScreen);

    /**
     * Toggles this screen's window between full-screen and windowed modes. Reads the
     * current state immediately; call it on the FX thread so a pending change posted by
     * {@link #setFullScreen} is not missed.
     */
    default void toggleFullScreen() {
        setFullScreen(!isFullScreen());
    }

    /**
     * Spawns a new window for the given route. Failures are reported to
     * {@link megalodonte.application.ErrorReporter} instead of being thrown.
     *
     * @param path route identification to spawn
     */
    void spawnWindow(String path);

    /**
     * Spawns a new window for the given route. The new stage gets its own screen,
     * context and scope; it is shown immediately (unless a development restart restores
     * it as hidden) and its screen is destroyed when the user closes it.
     *
     * @param path route identification to spawn
     * @param errorHandler callback invoked if spawning fails
     */
    void spawnWindow(String path, Consumer<Exception> errorHandler);
}
