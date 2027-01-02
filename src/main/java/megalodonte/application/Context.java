package megalodonte.application;

import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;
import megalodonte.base.components.ComponentInterface;
import megalodonte.base.components.ScreenComponent;
import megalodonte.base.route.RouteResult;
import megalodonte.base.route.RouterBase;
import megalodonte.base.scale.ScaleProvider;
import megalodonte.base.theme.ThemeManager;
import megalodonte.contracts.ApplicationContextContract;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;


/**
 * Application context available to the startup handler. Provides access to the
 * primary {@link Stage}, command-line arguments, and view/navigation methods.
 * <p>
 * Created once by {@link Bootstrap#dispatch} and passed to the application handler
 * via {@link MegalodonteApp#run}.
 */
public final class Context implements ApplicationContextContract {
    /**
     * Describes the JavaFX backend for portable code.
     *
     * @return a new {@link megalodonte.contracts.BackendContract} listing the capabilities
     *         of this backend (see {@link megalodonte.platform.javafx.JavaFxPlatform#contract()})
     */
    public megalodonte.contracts.BackendContract backendContract() { return megalodonte.platform.javafx.JavaFxPlatform.contract(); }

    private final Stage stage;
    private final String[] args;
    private final List<Runnable> cleanups = new ArrayList<>();
    private ScreenComponent currentScreen;
    private boolean closed;
    /**
     * Default scene size, in pixels, used by {@link #useView(ScreenComponent)} and the
     * deprecated {@link #useView(ComponentInterface)}. Not scaled by
     * {@link ScaleProvider}, unlike route sizes.
     */
    public final double width = 600, height = 500;

    /**
     * Creates the context. Only {@link Bootstrap} creates it, once per application.
     *
     * @param stage the primary stage
     * @param args  command-line arguments; {@code null} becomes an empty array
     */
    Context(Stage stage, String[] args) {
        this.stage = stage;
        this.args = args == null ? new String[0] : args;
    }

    /**
     * Creates a context without command-line arguments.
     *
     * @param stage the primary stage
     */
    Context(Stage stage) {
        this(stage, new String[0]);
    }

    /**
     * Returns the command-line arguments passed to the application.
     *
     * @return the raw arguments (never {@code null}); the internal array, not a copy
     */
    public String[] getArgs() {
        return args;
    }

    /**
     * Returns the primary JavaFX stage managed by this context. It is not shown yet
     * while the startup handler runs; {@link Bootstrap} shows it afterwards.
     *
     * @return the primary stage
     */
    public Stage javafxStage() {
        return stage;
    }

    /**
     * Instantiates a {@link ScreenComponent} by class and renders it as the current view.
     * Creates a new {@link Scene} with the default dimensions and centers the stage.
     *
     * @param componentClass the screen component class to instantiate; needs an
     *                       accessible no-argument constructor
     * @throws RuntimeException if instantiation fails; exceptions thrown while rendering
     *         are wrapped too
     */
    public void useView(Class<? extends  ScreenComponent> componentClass) {
        try {
            ScreenComponent component = componentClass.getDeclaredConstructor().newInstance();
            useView(component);
        } catch (Exception e) {
            throw new RuntimeException("Failed to instantiate: " + componentClass.getName(), e);
        }
    }

    /**
     * Renders a {@link ScreenComponent} as the current view. Creates a new {@link Scene},
     * applies the theme font, sets it on the stage, and schedules {@code onMount}.
     * Uses the default {@link #width} x {@link #height} (600 x 500).
     *
     * @param component the screen component to render
     */
    public void useView(ScreenComponent component) {
        useView(component, width, height);
    }

    /**
     * Creates the first scene at its intended size, avoiding native resize feedback at startup.
     * <p>
     * Must run on the JavaFX Application Thread, normally from the startup handler.
     * Steps: render the component (recording its subscriptions in a live-reload
     * session), create a scene of the given size with the theme font, set it on the
     * stage, start live-reload tracking, post {@code onMount()} with
     * {@code Platform.runLater} and center the stage if it is not showing yet.
     * Replacing an earlier view this way does not call that screen's {@code onDestroy()}.
     *
     * @param component   the screen component to render
     * @param sceneWidth  scene width in pixels (not scaled)
     * @param sceneHeight scene height in pixels (not scaled)
     * @throws IllegalArgumentException if a dimension is not finite or not positive
     * @throws ClassCastException if the rendered root is not a {@link Parent}
     */
    public void useView(ScreenComponent component, double sceneWidth, double sceneHeight) {
        if (!Double.isFinite(sceneWidth) || !Double.isFinite(sceneHeight) || sceneWidth <= 0 || sceneHeight <= 0)
            throw new IllegalArgumentException("Scene dimensions must be finite and positive");
       currentScreen = component;
       var parentLayout = (Parent) megalodonte.application.reload.LiveReload.render(component).getJavaFxNode();
        var scene = new Scene(parentLayout, sceneWidth, sceneHeight);
        ThemeManager.applyFontFamily(scene);
        stage.setScene(scene);

        megalodonte.application.reload.LiveReload.track(stage, component, parentLayout);

        // Runs after Bootstrap's stage.show(). onMount executes with the stage already
        // visible and the Scene already attached.
        Platform.runLater(component::onMount);
        centerAfterLayoutSettles(stage);
    }

    /**
     * Re-renders {@code component} in place — swaps the current {@link Scene}'s
     * root node, keeping the Stage's existing Scene, size and position
     * untouched. Unlike {@link #useView(ScreenComponent)}, which creates a
     * brand-new {@code Scene} and re-centers the window (right for the
     * <em>first</em> render, since the Stage doesn't have a size to preserve
     * yet), this is for reactive re-renders of an already-showing screen —
     * e.g. switching themes — where the window visibly jumping/resizing
     * would be a regression, not a feature.
     * <p>
     * Deliberately does NOT call {@code component.onMount()} — that hook is a
     * one-time "just mounted" signal (e.g. {@code HomeScreen.onMount()} reopens
     * the last saved layout from disk), not something that should re-fire on
     * every re-render triggered by this method.
     * <p>
     * Falls back to {@link #useView(ScreenComponent)} if the Stage has no
     * Scene yet (nothing to swap the root of).
     *
     * @param component the screen component to re-render in place
     */
    public void updateView(ScreenComponent component) {
        Scene scene = stage.getScene();
        if (scene == null) {
            useView(component);
            return;
        }
        currentScreen = component;
        var parentLayout = (Parent) megalodonte.application.reload.LiveReload.render(component).getJavaFxNode();
        scene.setRoot(parentLayout);
        megalodonte.application.reload.LiveReload.track(stage, component, parentLayout);
    }

    /**
     * Centers once after initial layout without reacting inside native resize events.
     * <p>
     * Only acts before the window is shown: it computes the position from the scene
     * size inside the primary screen's visual bounds, e.g. a 600 x 500 scene on a
     * 1920 x 1040 area at (0, 0) goes to (660, 270). {@code Math.max(0, ...)} keeps
     * the title bar on screen when the scene is larger than the screen. Window
     * decorations are not included, so the result is slightly off-center.
     *
     * @param stage stage to position
     */
    private static void centerAfterLayoutSettles(Stage stage) {
        // Set the initial position before the native window is mapped. Calling
        // centerOnScreen during GTK configure events (even in a later pulse)
        // can cause an endless configure/move loop on some window managers.
        if (!stage.isShowing() && stage.getScene() != null) {
            var bounds = javafx.stage.Screen.getPrimary().getVisualBounds();
            stage.setX(bounds.getMinX() + Math.max(0, (bounds.getWidth() - stage.getScene().getWidth()) / 2));
            stage.setY(bounds.getMinY() + Math.max(0, (bounds.getHeight() - stage.getScene().getHeight()) / 2));
        }
    }

    /** Registers cleanup to run when this context closes.
     * <p>Cleanups run in reverse registration order. A failing cleanup does not stop
     * the others; the first failure is rethrown with later ones suppressed.</p>
     * @param cleanup cleanup action
     */
    @Override
    public void onClose(Runnable cleanup) {
        cleanups.add(Objects.requireNonNull(cleanup));
    }

    /**
     * Re-renders the currently tracked screen(s) without calling mount/destroy hooks.
     * <p>
     * Refreshes every tracked window (primary and spawned windows). Works in normal
     * execution, outside live-reload mode: it only renders the current screen again and
     * swaps the scene root.
     * <p>
     * No-op before the first screen.
     */
    @Override
    public void refreshView() {
        megalodonte.application.reload.LiveReload.refreshAll();
    }

    /**
     * Runs registered cleanups in reverse order. Called by the bootstrap when the
     * primary stage closes.
     */
    void close() {
        if (closed) return;
        closed = true;
        RuntimeException failure = null;
        for (int i = cleanups.size() - 1; i >= 0; i--) {
            try { cleanups.get(i).run(); }
            catch (RuntimeException error) {
                if (failure == null) failure = error;
                else failure.addSuppressed(error);
            }
        }
        cleanups.clear();
        if (failure != null) throw failure;
    }

    /**
     * Renders a route result, applying its {@link megalodonte.base.route.RouteProps} (dimensions, title, icon,
     * resizability) to the stage. Does not call {@code onMount} — that is handled by
     * the router.
     *
     * <p>
     * Creates a new scene sized by the route, scaled by {@link ScaleProvider} (a route
     * of 800 x 600 at scale 1.25 gives a 1000 x 750 scene), applies the theme font,
     * title, icon and window mode, and centers the stage unless the route is full
     * screen.
     *
     * @param routeResult the resolved route to display
     */
    public void useView(RouteResult routeResult) {
        var props = routeResult.props();
        var parentLayout = (Parent) routeResult.view().getJavaFxNode();
        stage.setResizable(props.screenIsExpandable());
        var scene = new Scene(parentLayout,
                ScaleProvider.scale(props.screenWidth()),
                ScaleProvider.scale(props.screenHeight()));
        ThemeManager.applyFontFamily(scene);
        stage.setScene(scene);
        stage.setTitle(routeResult.props().name());
        Bootstrap.applyStageIcon(stage, props.iconPath());
        megalodonte.application.reload.LiveReload.applyRouteWindowMode(stage, props.fullScreen());
        if (!props.fullScreen()) stage.centerOnScreen();
        // onMount was already called inside Router.resolveWithStage()
    }

    /**
     * Advise: onMount will not work using this method.
     * <p>
     * Shows a plain component in a new 600 x 500 scene. The stage is removed from
     * live-reload tracking because there is no screen to re-render.
     *
     * @param component the component to render (deprecated, use {@link #useView(ScreenComponent)})
     * @deprecated use {@link #useView(ScreenComponent)}, which has a lifecycle
     */
    @Deprecated(forRemoval = true)
    public void useView(ComponentInterface<?> component) {
        megalodonte.application.reload.LiveReload.untrack(stage);
        var scene = new Scene((Parent) component.getJavaFxNode(), width, height);
        ThemeManager.applyFontFamily(scene);
        stage.setScene(scene);
    }

    /**
     * Binds a router to this context and returns a {@link RouterBuilder} to start navigation.
     * Nothing is mounted until {@link RouterBuilder#start()} is called.
     *
     * @param router the router to bind
     * @return a builder to call {@link RouterBuilder#start()} on
     */
    public RouterBuilder useRouter(RouterBase router) {
        router.bind(this);
        return new RouterBuilder(router);
    }

    /**
     * Second step of {@link #useRouter(RouterBase)}: holds the bound router until the
     * application starts navigation.
     */
    public final class RouterBuilder {
        private final RouterBase router;

        /**
         * Creates the builder.
         *
         * @param router the router already bound to this context
         */
        RouterBuilder(RouterBase router) {
            this.router = router;
        }

        /**
         * Mounts the router's entrypoint route on the primary stage and shows it with
         * {@link Context#useView(RouteResult)}. The entry screen's {@code onMount()} runs
         * inside {@link RouterBase#entrypoint()}, before the scene exists and before the
         * stage is shown.
         *
         * @throws megalodonte.base.route.RouteNotFoundException if the entrypoint matches no route
         */
        public void start() {
            useView(router.entrypoint());
        }
    }
}
