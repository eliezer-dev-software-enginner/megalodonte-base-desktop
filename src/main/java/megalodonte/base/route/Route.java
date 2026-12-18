package megalodonte.base.route;

/**
 * A route definition registered in a {@link RouteTable}: what path it answers to,
 * how to build its screen and how its window should look.
 *
 * @param identification route path, possibly with dynamic segments such as
 *                       {@code "user/${id}"}; matched segment by segment by
 *                       {@link RouteTable#resolve(String)}
 * @param factory        builds a fresh {@link megalodonte.base.components.ScreenComponent}
 *                       every time the route is mounted (each navigation and each spawned window)
 * @param props          window size, title, icon, resizability and full-screen mode applied
 *                       to the stage that shows the route
 */
public record Route(
            String identification,
            ScreenFactory factory,
            RouteProps props
    ) {}