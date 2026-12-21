package megalodonte.base;

import javafx.application.Platform;

/**
 * Helper for running code on the JavaFX Application Thread.
 * Wraps {@link Platform#runLater} for use from virtual threads or background work.
 */
public final class UI {

    /**
     * Executes {@code task} on the JavaFX Application Thread.
     * <p>
     * Always defers through {@link Platform#runLater}, even when called on the FX
     * thread: the task runs on a later pulse, after the current event handler returns,
     * never immediately. This is what callers such as {@code InputBase} rely on to
     * request focus only after the node has been attached and laid out. Tasks run in
     * submission order. Requires the JavaFX toolkit to be started.
     *
     * @param task the runnable to execute on the FX thread
     */
    public static void runOnUi(Runnable task){
        Platform.runLater(task);
    }
}
