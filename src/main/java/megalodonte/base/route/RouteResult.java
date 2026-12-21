package megalodonte.base.route;

import megalodonte.base.components.ComponentInterface;

/**
 * Result of resolving a route. Pairs a {@link ComponentInterface} view with
 * its {@link RouteProps} metadata.
 * <p>
 * Produced by {@link ScreenManager#mount} after the screen has rendered and its
 * {@code onMount()} has run; the view is not attached to any scene yet. The caller
 * ({@link megalodonte.application.Context#useView(RouteResult)} or
 * {@link megalodonte.base.route.v2.ScreenContextBase}) puts it on the stage.
 *
 * @param view  the screen component to render
 * @param props the route's display properties
 */
public record RouteResult(
        ComponentInterface<?> view,
        RouteProps props
) {}
