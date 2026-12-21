package megalodonte.base.route;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Stores the route definitions and the entrypoint. Owns route matching, so both
 * the router (navigation) and {@link megalodonte.base.route.v2.ScreenContextBase}
 * (spawn) resolve routes through the same registry.
 */
public final class RouteTable {
    /**
     * Result of {@link #resolve(String)}.
     *
     * @param route  the matched route
     * @param params values of the route's {@code ${name}} segments taken from the
     *               requested path; empty when the route has none
     */
    public record ResolvedRoute(Route route, Map<String, String> params) {}

    private final Set<Route> routes;
    private final String entrypoint;
    private final megalodonte.contracts.RouteMatcher<Route> matcher;

    /**
     * Builds an immutable table. Unlike the Android counterpart, duplicated
     * identifications and a {@code null} entrypoint are not rejected here: duplicates
     * surface later as an ambiguous-route error from {@link #resolve(String)}.
     *
     * @param routes     route definitions; copied, must not contain {@code null}
     * @param entrypoint path mounted on the primary stage by {@code Router.entrypoint()};
     *                   resolved only when the router starts, not validated here
     * @throws NullPointerException if {@code routes} or one of its elements is {@code null}
     */
    public RouteTable(Set<Route> routes, String entrypoint) {
        this.routes = Set.copyOf(routes);
        this.entrypoint = entrypoint;
        matcher = new megalodonte.contracts.RouteMatcher<>(this.routes, Route::identification);
    }

    /**
     * Returns the path of the first screen.
     *
     * @return the entrypoint path given to the constructor
     */
    public String entrypoint() {
        return entrypoint;
    }

    /**
     * Returns every registered route.
     *
     * @return immutable set of routes
     */
    public Set<Route> routes() {
        return routes;
    }

    /**
     * Resolves the given path against the registered routes, extracting
     * dynamic segment parameters ({@code ${name}}).
     * <p>Only routes with the same number of {@code /}-separated segments match; a
     * {@code ${name}} segment accepts any non-empty value. When several routes match,
     * the one with more literal segments wins, e.g. {@code "user/new"} beats
     * {@code "user/${id}"} for the path {@code "user/new"}.</p>
     *
     * @param path the route identification to resolve (e.g. "user/123")
     * @return the matched route and its parameters
     * @throws RouteNotFoundException if no route matches the given path
     * @throws IllegalArgumentException if the best matches are tied (ambiguous table)
     * @throws NullPointerException if {@code path} is {@code null}
     */
    public ResolvedRoute resolve(String path) {
        return matcher.resolve(path).map(match -> new ResolvedRoute(match.route(), match.params()))
            .orElseThrow(() -> new RouteNotFoundException(path));
    }
}
