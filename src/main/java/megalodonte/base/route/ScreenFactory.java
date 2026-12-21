package megalodonte.base.route;

import megalodonte.base.components.ScreenComponent;
import megalodonte.base.route.v2.ScreenContextInterface;

/**
 * Builds the screen of a {@link Route}. Usually a constructor reference such as
 * {@code HomeScreen::new}, so the screen receives its context in the constructor.
 */
@FunctionalInterface
public interface ScreenFactory {
    /**
     * Creates a new screen instance for one mount of the route. Called by
     * {@link ScreenManager#mount} on the JavaFX Application Thread, after the previous
     * screen of the same stage has been destroyed and before {@code render()}.
     *
     * @param ctx context of the screen being created: navigation, route parameters,
     *            cancellation scope and the stage it will be shown on. On a freshly
     *            spawned window the stage has no scene yet; use
     *            {@link ScreenContextInterface#whenReady} for work that needs it
     * @return the new screen; it must not be {@code null}
     * @throws Exception any failure while building the screen; it is reported and
     *         rethrown wrapped in {@link RouteResolutionException}
     */
    ScreenComponent create(ScreenContextInterface ctx) throws Exception;
}