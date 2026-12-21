package megalodonte.base.components;

/**
 * Interface for screen-level components managed by the router. A screen has
 * a lifecycle: {@link #render()} produces the component tree, {@link #onMount()}
 * is called once the stage is visible, and {@link #onDestroy()} is called
 * when the screen is navigated away from.
 * <p>
 * Lifecycle order on desktop, all on the JavaFX Application Thread:
 * constructor (by the route's {@code ScreenFactory}) &rarr; {@link #render()} &rarr;
 * {@link #onMount()} &rarr; &hellip; &rarr; {@link #onDestroy()}. There are no
 * {@code onShow}/{@code onHide} callbacks on desktop (unlike Android, where the
 * activity can go to the background); a window that is minimized keeps its screen
 * mounted. The exact moment of {@code onMount()} depends on the entry point, see
 * {@link #onMount()}.
 */
public interface ScreenComponent extends megalodonte.contracts.ScreenComponentContract<Component> {
    /**
     * Renders the screen's component tree. Called once per navigation, right after
     * the screen is constructed and before {@link #onMount()}. During a development
     * live-reload session it may be called again on the same instance to rebuild the
     * tree with new bytecode, so it should only build UI and not start work.
     *
     * @return the root component; its JavaFX node must be a {@link javafx.scene.Parent}
     *         because it becomes a scene root
     */
    Component render();
    
    /**
     * Called once per mount, after {@link #render()}. Override for one-time setup such
     * as loading data.
     * <p>
     * Timing depends on how the screen was shown. With
     * {@code Context.useView(ScreenComponent)} it is posted with
     * {@code Platform.runLater}, so it runs after the stage is shown and the scene is
     * attached. With the router ({@code ScreenManager.mount}) it runs synchronously
     * before the view is placed on the stage: the scene may not exist yet (spawned
     * windows) or may still show the previous screen during the navigation fade. Use
     * {@code ScreenContextInterface.whenReady} for work that needs the scene.
     */
    default void onMount() {
        // Empty implementation — optional method
    }

    /**
     * Called when the screen is destroyed: another route is mounted on its stage, its
     * spawned window is closed by the user, or {@code navigateAndCloseOthers} closes it.
     * Runs on the JavaFX Application Thread, after the screen's {@code scope()} has been
     * cancelled. Override to release listeners, timers and other resources.
     */
    default void onDestroy() {
        // Empty implementation — optional method
    }
}
