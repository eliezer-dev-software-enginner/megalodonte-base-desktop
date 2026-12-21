package megalodonte.base.async;

/**
 * A {@link Runnable} variant that allows checked exceptions.
 * Used by {@link Async#Run} and {@link Scope#run} to accept tasks
 * that may throw.
 */
@FunctionalInterface
public interface RunnableThrowing {
    /**
     * Runs the task.
     *
     * @throws Exception any failure of the task; callers such as {@link Async#Run}
     *         catch it and forward it to {@link megalodonte.application.ErrorReporter}
     */
    void run() throws Exception;
}