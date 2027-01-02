package megalodonte.application.reload;

import javafx.application.Platform;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;
import megalodonte.base.components.ScreenComponent;
import megalodonte.base.components.Component;
import megalodonte.base.state.SubscriptionScope;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;

/**
 * Development-only screen refresh. No class-loader replacement or lifecycle restart.
 * <p>
 * The framework calls these hooks on every run, but outside a
 * {@code megalodonte dev} session ({@link ReloadAgent#isActive()} is false) they do
 * nothing beyond the plain behavior (e.g. {@link #render} just calls
 * {@code render()}). In a session each framework-managed stage remembers its screen,
 * its current root and the subscriptions created while rendering, so after a hot swap
 * every screen can be rendered again with the new bytecode while keeping its fields,
 * {@code State} values and the native windows. All state is kept in
 * {@code Stage.getProperties()} and touched only on the JavaFX Application Thread.
 */
public final class LiveReload {
    /** Stage property: the full-screen mode required by the route currently shown. */
    private static final String ROUTE_FULL_SCREEN = "megalodonte.route.fullScreen";
    /** Stage property: set once the deferred full-screen re-application has been scheduled. */
    private static final String ROUTE_MODE_DEFERRED = "megalodonte.route.modeDeferred";
    /** Stage property key of the current {@link Binding}. */
    private static final Object KEY = new Object();
    /** Root-node property key that carries the render's subscription scope until it is tracked. */
    private static final Object CAPTURE = new Object();
    /** Stage property key of the window identity used to match saved restart state. */
    private static final Object WINDOW_ID = new Object();
    /** FX-thread-owned registry. Weak keys avoid retaining a Stage after its lifecycle ends. */
    private static final WeakHashMap<Stage, Boolean> TRACKED_STAGES = new WeakHashMap<>();
    /**
     * Counter behind the {@code "window-N"} identities of non-primary windows; restart
     * state is matched by spawn order, so windows reopened in another order get each
     * other's bounds.
     */
    private static int secondaryWindowSequence;
    /** Window state saved by the previous JVM of this session, read lazily once. */
    private static RestartWindowState.Snapshot restartSnapshot;
    /** Whether {@link #restartSnapshot} was already read (it may legitimately be {@code null}). */
    private static boolean restartSnapshotLoaded;
    /**
     * What is needed to re-render one stage.
     *
     * @param screen the mounted screen
     * @param root   the root currently installed in the stage's scene
     * @param scope  subscriptions created while rendering {@code root}; {@code null} when
     *               the root was not produced by {@link #render}
     */
    private record Binding(ScreenComponent screen, Parent root, SubscriptionScope scope) {}
    /**
     * A prepared, not yet committed, root swap for one stage.
     *
     * @param stage the stage
     * @param scene its scene
     * @param old   binding currently installed
     * @param next  binding to install
     */
    private record Replacement(Stage stage, Scene scene, Binding old, Binding next) {}

    /** Static utility; not instantiable. */
    private LiveReload() {}

    /**
     * Give the application stage a stable identity before the startup handler creates its view.
     *
     * @param stage the primary stage; gets the identity {@code "primary"} in a session
     */
    public static void markPrimary(Stage stage) {
        if (ReloadAgent.isActive()) stage.getProperties().put(WINDOW_ID, "primary");
    }

    /**
     * Render with subscription ownership only in a development-agent session.
     * <p>
     * In a session, every {@code State.subscribe} made synchronously by
     * {@code render()} is recorded in a {@link SubscriptionScope}, stored on the root
     * node until {@link #track} picks it up. Closing that scope later unsubscribes them,
     * so replaced trees stop reacting to state changes and can be garbage-collected.
     *
     * @param screen screen to render
     * @return the rendered root component
     * @throws IllegalStateException in a session, if the root node is not a
     *         {@link Parent}; the captured subscriptions are released first
     */
    public static Component render(ScreenComponent screen) {
        if (!ReloadAgent.isActive()) return screen.render();
        var captured = SubscriptionScope.capture(screen::render);
        try {
            if (!(captured.value().getJavaFxNode() instanceof Parent))
                throw new IllegalStateException("Screen render must return a Parent root");
            captured.value().getJavaFxNode().getProperties().put(CAPTURE, captured.scope());
            return captured.value();
        } catch (RuntimeException | Error failure) {
            captured.scope().close();
            throw failure;
        }
    }

    /**
     * Track the currently rendered screen on the FX thread.
     * <p>
     * Always stores the screen/root binding so framework code can refresh the
     * current screen, including outside a live-reload session. In a live-reload
     * session it also assigns a window identity for restart/reload.
     *
     * @param stage  stage that shows (or will show) {@code root}
     * @param screen screen that produced {@code root}
     * @param root   root returned by {@link #render}
     */
    public static void track(Stage stage, ScreenComponent screen, Parent root) {
        Binding binding = binding(screen, root);
        if (ReloadAgent.isActive()) {
            stage.getProperties().computeIfAbsent(WINDOW_ID, ignored -> "window-" + (++secondaryWindowSequence));
        }
        var previous = stage.getProperties().put(KEY, binding);
        TRACKED_STAGES.put(stage, Boolean.TRUE);
        if (previous instanceof Binding old) release(old);
    }

    /**
     * Re-renders the screen currently tracked on {@code stage}, keeping the stage's
     * scene, size and position. No-op when there is no tracked screen or scene.
     * <p>
     * Works outside a live-reload session: it only renders the current screen again
     * and swaps the scene root.
     *
     * @param stage stage whose current screen should be refreshed
     */
    public static void refresh(Stage stage) {
        if (stage.getScene() == null) return;
        Object value = stage.getProperties().get(KEY);
        if (!(value instanceof Binding binding)) return;
        ScreenComponent screen = binding.screen();
        Parent root = (Parent) render(screen).getJavaFxNode();
        stage.getScene().setRoot(root);
        track(stage, screen, root);
    }

    /**
     * Re-renders every tracked screen, keeping each stage's scene, size and position.
     * No-op for stages without a tracked screen or scene.
     * <p>
     * Works outside a live-reload session: it only renders tracked screens again and
     * swaps their scene roots.
     */
    public static void refreshAll() {
        for (Stage stage : List.copyOf(TRACKED_STAGES.keySet())) {
            refresh(stage);
        }
    }

    /**
     * Restore saved bounds and native mode after application code has configured the stage.
     * Called right before {@code stage.show()}; the caller shows the stage only when
     * this returns {@code true}.
     *
     * @param stage stage about to be shown
     * @return {@code false} only in a session where this window was saved as hidden;
     *         {@code true} otherwise
     */
    public static boolean restoreBeforeShow(Stage stage) {
        if (!ReloadAgent.isActive()) return true;
        String id = (String) stage.getProperties().get(WINDOW_ID);
        RestartWindowState.Snapshot snapshot = restartSnapshot();
        RestartWindowState.Window window = id == null || snapshot == null ? null : snapshot.windows().get(id);
        if (window != null) RestartWindowState.restore(stage, window);
        if (Boolean.TRUE.equals(stage.getProperties().get(ROUTE_FULL_SCREEN))) {
            stage.setFullScreen(true);
        }
        return window == null || window.showing();
    }

    /**
     * Apply route-owned window mode and remember mandatory full-screen across dev restarts.
     * Runs on every launch, not only in sessions. Leaving the full-screen flag in the
     * stage properties lets {@link #restoreBeforeShow} re-apply it after a restart.
     * A full-screen route first clears {@code maximized}, because some window managers
     * ignore the full-screen request of a maximized window.
     *
     * @param stage      stage that shows the route
     * @param fullScreen the route's {@code RouteProps.fullScreen()}
     */
    public static void applyRouteWindowMode(Stage stage, boolean fullScreen) {
        stage.getProperties().put(ROUTE_FULL_SCREEN, fullScreen);
        if (fullScreen) stage.setMaximized(false);
        stage.setFullScreen(fullScreen);

        // The entry route is mounted before the native window exists, and the window
        // manager can drop a full-screen request made at map time. Re-send it after the
        // stage is mapped. JavaFX ignores setFullScreen(true) when its property is already
        // true, so a full-screen route needs a real false -> true transition; runLater
        // (not the showing listener itself) lets the native peer finish mapping first.
        // One deferred application per stage is enough, and it reads the final route mode.
        if (Boolean.TRUE.equals(stage.getProperties().put(ROUTE_MODE_DEFERRED, true))) return;
        applyWhenShown(stage.showingProperty(), () -> Platform.runLater(() -> {
            boolean desired = Boolean.TRUE.equals(stage.getProperties().get(ROUTE_FULL_SCREEN));
            if (desired) {
                stage.setMaximized(false);
                stage.setFullScreen(false);
                stage.setFullScreen(true);
            } else if (stage.isFullScreen()) {
                stage.setFullScreen(false);
            }
        }));
    }

    /**
     * Runs {@code action} once, when a not-yet-visible window is first shown.
     * Does nothing (and never runs the action) if the window is already showing.
     *
     * @param showing the stage's {@code showing} property
     * @param action  work to run on the FX thread when it becomes {@code true}
     */
    static void applyWhenShown(ReadOnlyBooleanProperty showing, Runnable action) {
        if (showing.get()) return;
        ChangeListener<Boolean> listener = new ChangeListener<>() {
            /**
             * Waits for the first {@code true} value, then removes itself before running the
             * action, so the action runs only once even if the window is hidden and shown again.
             *
             * @param observable the {@code showing} property
             * @param oldValue   previous value
             * @param newValue   new value
             */
            @Override
            public void changed(ObservableValue<? extends Boolean> observable, Boolean oldValue, Boolean newValue) {
                if (!Boolean.TRUE.equals(newValue)) return;
                showing.removeListener(this);
                action.run();
            }
        };
        showing.addListener(listener);
    }

    /**
     * Preserve foreground/background intent after JavaFX maps the recreated native window.
     * In a session with a saved snapshot, posts (with {@code runLater}, so the native
     * window exists) either {@code toBack()} when the app was not focused, or
     * {@code requestFocus()} for the window that had the focus.
     *
     * @param stage stage that was just shown
     */
    public static void restoreFocusAfterShow(Stage stage) {
        if (!ReloadAgent.isActive()) return;
        String id = (String) stage.getProperties().get(WINDOW_ID);
        RestartWindowState.Snapshot snapshot = restartSnapshot();
        if (id == null || snapshot == null || !stage.isShowing()) return;
        Platform.runLater(() -> {
            if (!snapshot.applicationFocused()) stage.toBack();
            else if (id.equals(snapshot.focusedWindow())) stage.requestFocus();
        });
    }

    /**
     * Returns the restart snapshot, reading the file only on the first call.
     *
     * @return the saved snapshot, or {@code null} if none is available
     */
    private static RestartWindowState.Snapshot restartSnapshot() {
        if (!restartSnapshotLoaded) {
            restartSnapshot = RestartWindowState.read();
            restartSnapshotLoaded = true;
        }
        return restartSnapshot;
    }

    /**
     * Capture all framework-managed windows on the FX thread before the CLI terminates this child.
     * Called from the watcher thread; blocks it until the FX thread has written the
     * file. Never call it on the FX thread, or it deadlocks.
     *
     * @return how many windows were saved
     * @throws Exception the failure raised while capturing or writing, unwrapped
     */
    static int snapshotForRestart() throws Exception {
        var result = new CompletableFuture<Integer>();
        Platform.runLater(() -> {
            try {
                Map<String, RestartWindowState.Window> windows = new LinkedHashMap<>();
                String focused = null;
                for (Stage stage : List.copyOf(TRACKED_STAGES.keySet())) {
                    String id = (String) stage.getProperties().get(WINDOW_ID);
                    if (id == null) continue;
                    if (stage.isFocused()) focused = id;
                    windows.put(id, new RestartWindowState.Window(id, stage.getX(), stage.getY(),
                            stage.getWidth(), stage.getHeight(), stage.isMaximized(), stage.isFullScreen(),
                            stage.isIconified(), stage.isShowing()));
                }
                RestartWindowState.write(new RestartWindowState.Snapshot(focused != null, focused, windows));
                result.complete(windows.size());
            } catch (Throwable error) {
                result.completeExceptionally(error);
            }
        });
        try {
            return result.get();
        } catch (ExecutionException error) {
            if (error.getCause() instanceof Exception exception) throw exception;
            if (error.getCause() instanceof Error fatal) throw fatal;
            throw new IllegalStateException(error.getCause());
        }
    }

    /**
     * Drop a route that is being destroyed or replaced by an unmanaged view.
     * Releases its render subscriptions. Works outside sessions too (there is nothing
     * to release then).
     *
     * @param stage stage whose screen goes away
     */
    public static void untrack(Stage stage) {
        TRACKED_STAGES.remove(stage);
        if (stage.getProperties().remove(KEY) instanceof Binding old) release(old);
    }

    /**
     * Creates a binding for a freshly rendered root, taking ownership of the subscription
     * scope left on it by {@link #render} (the property is removed from the node).
     *
     * @param screen screen that rendered {@code root}
     * @param root   rendered root
     * @return the binding
     */
    private static Binding binding(ScreenComponent screen, Parent root) {
        return new Binding(screen, root, (SubscriptionScope) root.getProperties().remove(CAPTURE));
    }

    /**
     * Closes a binding's subscription scope, printing (not propagating) cleanup failures.
     *
     * @param binding binding to release
     */
    private static void release(Binding binding) {
        if (binding.scope() == null) return;
        try { binding.scope().close(); }
        catch (RuntimeException error) { ReloadConsole.error("Subscription cleanup failed: " + error); }
    }

    /**
     * Run bytecode replacement and prepare all new roots in one FX turn. Commit roots
     * only after every render succeeds. Existing screen fields/State and Stages survive.
     * render() must be side-effect free; arbitrary user side effects cannot be undone.
     * <p>
     * Called from the watcher thread, which blocks until the FX thread finishes, with
     * no timeout. If {@code change} or the refresh fails, {@code rollback} runs in the
     * same FX turn.
     *
     * @param change   redefines classes and syncs the class directory
     * @param rollback restores the previous classes and files
     * @return how many windows were re-rendered
     * @throws ReloadAgent.RollbackFailure if the rollback itself fails
     * @throws Exception the original failure after a successful rollback
     */
    static int apply(ReloadAgent.Change change, ReloadAgent.Change rollback) throws Exception {
        var result = new CompletableFuture<Integer>();
        Platform.runLater(() -> {
            try {
                change.run();
                result.complete(refresh());
            } catch (Throwable error) {
                try {
                    rollback.run();
                } catch (Throwable rollbackFailure) {
                    var fatal = new ReloadAgent.RollbackFailure("Rollback failed; restart the development application", error);
                    fatal.addSuppressed(rollbackFailure);
                    result.completeExceptionally(fatal);
                    return;
                }
                result.completeExceptionally(error);
            }
        });
        // Never abandon a queued transaction on timeout: that would permit a late
        // commit after the supervisor has already declared the reload failed.
        try {
            return result.get();
        } catch (ExecutionException error) {
            if (error.getCause() instanceof Exception exception) throw exception;
            if (error.getCause() instanceof Error fatal) throw fatal;
            throw new IllegalStateException(error.getCause());
        }
    }

    /**
     * Re-renders every tracked stage in two phases.
     * <ol>
     *   <li>Prepare: render each screen again; fail if a stage is mid-navigation (its scene
     *       root is not the tracked root, e.g. during the 400 ms cross-fade), or if the new
     *       root is reused or already attached somewhere. On failure the new roots'
     *       subscriptions are released and nothing changes on screen.</li>
     *   <li>Commit: install every new root and binding; if that throws, all stages get
     *       their old roots back.</li>
     * </ol>
     * Only after a full commit are the old roots' subscriptions released.
     *
     * @return how many stages were re-rendered
     * @throws IllegalStateException if called off the FX thread or a rule above is broken
     */
    static int refresh() {
        if (!Platform.isFxApplicationThread()) throw new IllegalStateException("FX thread required");
        List<Replacement> replacements = new ArrayList<>();
        try {
            for (Stage stage : List.copyOf(TRACKED_STAGES.keySet())) {
                if (!(stage.getProperties().get(KEY) instanceof Binding binding)) continue;
                Scene scene = stage.getScene();
                // Do not replace a stale screen during an asynchronous navigation transition.
                if (scene == null || scene.getRoot() != binding.root())
                    throw new IllegalStateException("Window is navigating; save again after the transition");
                Parent root = (Parent) render(binding.screen()).getJavaFxNode();
                Binding next = binding(binding.screen(), root);
                replacements.add(new Replacement(stage, scene, binding, next));
                if (root == binding.root() || root.getScene() != null || root.getParent() != null)
                    throw new IllegalStateException("render() must return an unattached root");
                for (Replacement previous : replacements) {
                    if (previous.stage() != stage && previous.next().root() == root)
                        throw new IllegalStateException("Windows cannot share a root");
                }
            }
        } catch (RuntimeException | Error failure) {
            replacements.forEach(item -> release(item.next()));
            throw failure;
        }
        try {
            for (Replacement item : replacements) {
                item.scene().setRoot(item.next().root());
                item.stage().getProperties().put(KEY, item.next());
            }
        } catch (RuntimeException | Error failure) {
            for (Replacement item : replacements) {
                item.scene().setRoot(item.old().root());
                item.stage().getProperties().put(KEY, item.old());
                release(item.next());
            }
            throw failure;
        }
        replacements.forEach(item -> release(item.old()));
        return replacements.size();
    }
}
