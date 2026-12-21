package megalodonte.application.messaging;

import javafx.application.Platform;
import java.util.List;

/**
 * Experimental standalone host. Arguments are the worker executable and arguments.
 * <p>
 * Runs a single worker without a supervisor: if the worker fails to start, or when
 * the user closes any of its windows, the host and JavaFX are shut down.
 */
public final class NativeHostLauncher {
    /** Static utility; not instantiable. */
    private NativeHostLauncher() {}
    /**
     * Starts JavaFX, creates a {@link NativeWindowHost} that logs errors to stderr and
     * launches the worker. Window close handlers are installed only after the first
     * snapshot is active, because the windows do not exist before that.
     *
     * @param args worker executable followed by its arguments
     * @throws IllegalArgumentException if no arguments are given
     */
    static void main(String[] args) {
        if (args.length == 0) throw new IllegalArgumentException("Pass a worker executable and its arguments");
        Platform.startup(() -> {
            Platform.setImplicitExit(false);
            var host = new NativeWindowHost(error -> System.err.println("[native-host] " + error.getMessage()));
            host.replaceWorker(List.of(args)).whenComplete((generation, error) -> {
                if (error != null) { host.close(); Platform.exit(); return; }
                // Prototype session lifecycle: closing any window closes this host session.
                host.windows().values().forEach(stage -> stage.setOnCloseRequest(event -> {
                    event.consume(); host.close(); Platform.exit();
                }));
            });
        });
    }
}
