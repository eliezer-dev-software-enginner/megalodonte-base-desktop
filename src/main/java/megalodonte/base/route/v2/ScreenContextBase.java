package megalodonte.base.route.v2;

import javafx.animation.FadeTransition;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;
import javafx.util.Duration;
import megalodonte.application.Bootstrap;
import megalodonte.application.ErrorReporter;
import megalodonte.base.async.RunnableThrowing;
import megalodonte.base.async.Scope;
import megalodonte.base.route.RouteProps;
import megalodonte.base.route.RouteResult;
import megalodonte.base.route.RouteTable;
import megalodonte.base.route.RouterBase;
import megalodonte.base.route.ScreenManager;
import megalodonte.base.scale.ScaleProvider;
import megalodonte.base.theme.ThemeManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.function.Consumer;

/**
 * Screen-level context owned by megalodonte-base. Exposes navigation, route
 * parameters, scope, the current JavaFX scene and window spawning. Screens on
 * the router receive an instance of this via their {@code ScreenFactory}.
 * <p>
 * Created by {@link ScreenManager#mount} once per mounted screen and bound to one
 * stage for its whole life. All methods except {@link #setFullScreen(boolean)} must be
 * called on the JavaFX Application Thread.
 */
public class ScreenContextBase implements ScreenContextInterface {
    private final Stage selfStage;
    private final RouterBase router;
    private final ScreenManager screenManager;
    private final Scope scope;

    /**
     * Length of each half of the navigation cross-fade: 200 ms fade-out of the old root,
     * then 200 ms fade-in of the new one, so a navigation takes about 400 ms to settle.
     * Uses JavaFX's default {@code EASE_BOTH} interpolation.
     */
    private static final Duration TRANSITION_DURATION = Duration.millis(200);
    private Map<String, String> params;

    private static final Logger log = LoggerFactory.getLogger(ScreenContextBase.class);

    /**
     * Creates the context of one mounted screen with a fresh, uncancelled {@link Scope}.
     * Route parameters are supplied afterwards with {@link #setParams(Map)}.
     *
     * @param selfStage     stage that hosts the screen
     * @param router        router used for navigation
     * @param screenManager manager that mounts, tracks and destroys screens
     */
    public ScreenContextBase(Stage selfStage, RouterBase router, ScreenManager screenManager){
        this.selfStage = selfStage;
        this.router = router;
        this.screenManager = screenManager;
        this.scope = new Scope();
    }

    /**
     * {@inheritDoc}
     * <p>
     * Cancelled by {@link ScreenManager} before this screen's {@code onDestroy()}.
     *
     * @return the scope created with this context
     */
    @Override
    public Scope scope() {
        return scope;
    }

    /**
     * {@inheritDoc}
     * <p>
     * The router destroys this screen and mounts the new one synchronously; then the new
     * root is swapped in with a cross-fade of 200 ms out plus 200 ms in.
     *
     * @param path the route identification to navigate to
     */
    @Override
    public void navigate(String path) {
        log.debug("Navigating to '{}' within current stage", path);
        RouteResult result = router.navigateOnStage(path, selfStage);
        applyRouteResult(result, selfStage);
    }

    /**
     * {@inheritDoc}
     * <p>
     * The new root is applied to the primary stage with the same cross-fade as
     * {@link #navigate(String)}.
     *
     * @param path route identification to show on the primary stage
     */
    @Override
    public void navigateAndCloseOthers(String path) {
        log.info("Navigating to '{}' and closing all spawned windows", path);
        RouteResult result = router.navigateAndCloseOthers(path);
        applyRouteResult(result, router.mainStage());
    }

    /**
     * {@inheritDoc}
     *
     * @param path route identification to spawn
     */
    @Override
    public void spawnWindow(String path) {
        spawnWindow(path, e -> ErrorReporter.handle(e));
    }

    /**
     * {@inheritDoc}
     * <p>
     * Steps, on the JavaFX Application Thread: create a new {@link Stage}; resolve and
     * mount the route on it (the screen is created, rendered and its {@code onMount()} runs
     * before any scene exists); build a scene sized by the route and scaled by
     * {@link ScaleProvider}; apply title, icon, resizability and full-screen mode; show the
     * window (unless a development restart restored it as hidden); register it as spawned
     * and destroy its screen when the user closes it.
     * <p>
     * If a step after mounting fails, the mounted screen is not destroyed and the window is
     * not registered.
     *
     * @param path         route identification to spawn
     * @param errorHandler receives any exception, including
     *                     {@link megalodonte.base.route.RouteNotFoundException}
     */
    @Override
    public void spawnWindow(String path, Consumer<Exception> errorHandler) {
        try {
            log.info("Spawning window for route '{}'", path);
            Stage stage = new Stage();

            RouteTable.ResolvedRoute resolved = screenManager.resolve(path);
            RouteResult routeResult = screenManager.mount(stage, resolved.route(), resolved.params(), router);
            RouteProps props = routeResult.props();

            Parent parent = (Parent) routeResult.view().getJavaFxNode();
            Scene scene = new Scene(parent,
                    ScaleProvider.scale(props.screenWidth()),
                    ScaleProvider.scale(props.screenHeight()));
            ThemeManager.applyFontFamily(scene);

            stage.setTitle(props.name());
            Bootstrap.applyStageIcon(stage, props.iconPath());
            stage.setResizable(props.screenIsExpandable());
            stage.setScene(scene);
            megalodonte.application.reload.LiveReload.applyRouteWindowMode(stage, props.fullScreen());
            if (megalodonte.application.reload.LiveReload.restoreBeforeShow(stage)) {
                stage.show();
                megalodonte.application.reload.LiveReload.restoreFocusAfterShow(stage);
            }

            screenManager.registerSpawned(stage);
            log.info("Window spawned successfully for route '{}'", path);
            stage.setOnCloseRequest(e -> {
                log.debug("Spawned window closed for route '{}'", path);
                screenManager.destroy(stage);
            });
        } catch (Exception e) {
            log.error("Failed to spawn window for route '{}'", path, e);
            errorHandler.accept(e);
        }
    }

    /**
     * Shows a freshly mounted route on a stage.
     * <p>
     * Without a scene, one is created at the route's scaled size and the stage props are
     * applied at once. With a scene, the scene is kept (so window listeners survive) and
     * only its root is swapped: the old root fades from opacity 1 to 0 in 200 ms, then the
     * new root is installed at opacity 0, the stage props are applied, and it fades in to 1
     * in another 200 ms. During the fade-out the old screen is already destroyed but still
     * visible.
     *
     * @param result     the mounted view and its route props
     * @param targetStage stage that shows the view
     */
    private void applyRouteResult(RouteResult result, Stage targetStage) {
        RouteProps props = result.props();
        Parent newRoot = (Parent) result.view().getJavaFxNode();

        Scene current = targetStage.getScene();
        if (current == null) {
            log.debug("No scene found, creating new scene with {}x{}", props.screenWidth(), props.screenHeight());
            Scene newScene = new Scene(newRoot,
                    ScaleProvider.scale(props.screenWidth()),
                    ScaleProvider.scale(props.screenHeight()));
            ThemeManager.applyFontFamily(newScene);
            targetStage.setScene(newScene);
            applyStageProps(targetStage, props);
            return;
        }

        log.debug("Applying fade transition to swap scene root");
        Parent oldRoot = current.getRoot();

        FadeTransition fadeOut = new FadeTransition(TRANSITION_DURATION, oldRoot);
        fadeOut.setFromValue(1.0);
        fadeOut.setToValue(0.0);
        fadeOut.setOnFinished(e -> {
            newRoot.setOpacity(0.0);
            current.setRoot(newRoot);
            applyStageProps(targetStage, props);

            FadeTransition fadeIn = new FadeTransition(TRANSITION_DURATION, newRoot);
            fadeIn.setFromValue(0.0);
            fadeIn.setToValue(1.0);
            fadeIn.play();
        });
        fadeOut.play();
    }

    /**
     * Applies a route's {@link RouteProps} to a stage after navigation: scaled size, title
     * (when not {@code null}), icon, resizability and full-screen mode, then re-centers the
     * window unless it is full screen. The size is set on the stage (outer window), unlike
     * spawning, which sizes the scene; the visible content area is therefore slightly
     * smaller after an in-window navigation than in a spawned window of the same route.
     *
     * @param stage stage to configure
     * @param props properties of the route that was just shown
     */
    private void applyStageProps(Stage stage, RouteProps props) {
        double width = ScaleProvider.scale(props.screenWidth());
        double height = ScaleProvider.scale(props.screenHeight());

        stage.setWidth(width);
        stage.setHeight(height);
        // NÃO trava setMaxWidth/setMaxHeight aqui (já foi tentado — ver DECISIONS.md do app
        // consumidor). Um teto de tamanho vale pra qualquer resize, inclusive maximizar: numa
        // rota resizable=true, isso capava a janela no tamanho declarado da rota mesmo tentando
        // maximizar de propósito, o que contradiz "screenIsExpandable" — o usuário não consegue
        // mais aproveitar a tela toda. O problema original (conteúdo empurrando a janela além do
        // declarado sozinho) já tem correção no nível certo, no app consumidor: o conteúdo em si
        // precisa respeitar o espaço disponível e rolar por dentro (Show.fillHeight + ScrollPane)
        // em vez da janela ser impedida de crescer.
        if (props.name() != null) {
            stage.setTitle(props.name());
        }
        Bootstrap.applyStageIcon(stage, props.iconPath());
        stage.setResizable(props.screenIsExpandable());
        megalodonte.application.reload.LiveReload.applyRouteWindowMode(stage, props.fullScreen());
        if (!props.fullScreen()) stage.centerOnScreen();
    }

    /**
     * Stores the values of the route's dynamic segments. Called by
     * {@link ScreenManager#mount} right after construction, before the screen factory runs.
     *
     * @param params parameter values by name
     */
    public void setParams(Map<String, String> params) {
        this.params = params;
    }

    /**
     * {@inheritDoc}
     *
     * @return the stage given to the constructor
     */
    public Stage selfStage(){
        return this.selfStage;
    }

    /**
     * {@inheritDoc}
     *
     * @return the stage's current full-screen state
     */
    @Override
    public boolean isFullScreen() {
        return selfStage.isFullScreen();
    }

    /**
     * {@inheritDoc}
     *
     * @param fullScreen {@code true} to enter full-screen mode, {@code false} to leave it
     */
    @Override
    public void setFullScreen(boolean fullScreen) {
        if (Platform.isFxApplicationThread()) selfStage.setFullScreen(fullScreen);
        else Platform.runLater(() -> selfStage.setFullScreen(fullScreen));
    }

    /**
     * Returns the router that mounted this screen.
     *
     * @return the router given to the constructor
     */
    public RouterBase router(){
        return this.router;
    }

    /**
     * {@inheritDoc}
     *
     * @return the map given to {@link #setParams(Map)}; {@code null} before it is called
     */
    public Map<String, String> getParams() {
        return params;
    }

    /**
     * {@inheritDoc}
     *
     * @return the stage's current scene, or {@code null} if it has none yet
     */
    @Override
    public Scene getJavaFXScene() {
        return selfStage().getScene();
    }

    /**
     * {@inheritDoc}
     * <p>
     * When waiting, a one-shot listener on the stage's {@code scene} property runs the
     * callback on the first non-null scene and removes itself. Cancelling the scope removes
     * the listener, on the FX thread, so a closed screen never runs the callback.
     *
     * @param runnableThrowing work that needs the scene
     */
    @Override
    public void whenReady(RunnableThrowing runnableThrowing) {
        if (scope.isCancelled()) return;
        Scene current = selfStage.getScene();
        if (current != null) {
            log.debug("Scene already available, executing callback immediately");
            runReadyCallback(runnableThrowing);
            return;
        }

        log.debug("Scene not yet available, registering listener");
        ChangeListener<Scene> listener = new ChangeListener<>() {
            /**
             * Runs the callback on the first non-null scene, removing this listener first so it
             * fires only once; skipped if the screen was destroyed meanwhile.
             *
             * @param observable the stage's {@code scene} property
             * @param oldScene   previous scene
             * @param newScene   new scene
             */
            @Override
            public void changed(javafx.beans.value.ObservableValue<? extends Scene> observable,
                                Scene oldScene, Scene newScene) {
                if (newScene == null) return;
                selfStage.sceneProperty().removeListener(this);
                if (!scope.isCancelled()) runReadyCallback(runnableThrowing);
            }
        };
        selfStage.sceneProperty().addListener(listener);
        scope.onCancel(() -> {
            if (Platform.isFxApplicationThread()) {
                selfStage.sceneProperty().removeListener(listener);
            } else {
                Platform.runLater(() -> selfStage.sceneProperty().removeListener(listener));
            }
        });
    }

    /**
     * Runs a {@link #whenReady} callback, logging and reporting its failure to
     * {@link ErrorReporter} instead of propagating it into JavaFX's event dispatch.
     *
     * @param callback the callback to run
     */
    private static void runReadyCallback(RunnableThrowing callback) {
        try {
            callback.run();
        } catch (Throwable t) {
            log.error("Ready callback failed", t);
            ErrorReporter.handle(t);
        }
    }

}
