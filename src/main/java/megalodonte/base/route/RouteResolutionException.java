package megalodonte.base.route;

/**
 * Thrown by {@link ScreenManager#mount} when a route was found but its
 * {@link ScreenFactory} failed to build the screen. The original failure is kept
 * as the cause and has already been sent to
 * {@link megalodonte.application.ErrorReporter} before this exception is thrown.
 */
public class RouteResolutionException extends RuntimeException {
    /**
     * Creates the exception for a route whose screen could not be created.
     *
     * @param path  identification of the route being mounted (the declared pattern,
     *              e.g. {@code "user/${id}"}, not the navigated path)
     * @param cause the exception thrown by the route's {@link ScreenFactory}
     */
    public RouteResolutionException(String path, Throwable cause) {
        super("Falha ao resolver rota: " + path, cause);
    }
}