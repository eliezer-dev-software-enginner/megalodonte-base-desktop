package megalodonte.base.route;

import javafx.stage.Stage;

/**
 * Marker interface for screen-level context objects provided by the router.
 * Concrete implementations (in {@code megalodonte-router}) expose navigation,
 * route parameters, and scope to individual screens.
 * <p>
 * Legacy: it declares no members and nothing in this library implements it. The
 * context actually passed to screens is
 * {@link megalodonte.base.route.v2.ScreenContextInterface}.
 */
public interface ScreenContextInterface{

}