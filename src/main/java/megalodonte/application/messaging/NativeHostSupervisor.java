package megalodonte.application.messaging;

import javafx.application.Platform;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;

/**
 * CLI control channel for the experimental native host; stdout is JSON protocol.
 * <p>
 * A supervising tool starts this class as a process and sends, over stdin,
 * {@code REPLACE} requests (a worker command line) and finally {@code CLOSE}. For every
 * request it answers on stdout with a {@code RESULT} envelope whose status is
 * {@code APPLIED} or {@code REJECTED}. All envelopes of this channel use generation 1.
 */
public final class NativeHostSupervisor {
    /** Static utility; not instantiable. */
    private NativeHostSupervisor() {}
    /**
     * Body of a {@code REPLACE} request.
     *
     * @param command     worker executable and its arguments
     * @param directory   working directory of the worker; must not be {@code null}
     * @param environment variables added to the inherited environment
     */
    record Launch(List<String> command, String directory, Map<String, String> environment) {}
    /**
     * Runs {@code callback} on the JavaFX Application Thread and waits for its result.
     * Must not be called from the FX thread itself, or it deadlocks.
     *
     * @param callback work to run on the FX thread
     * @param <T>      result type
     * @return the callback's result
     * @throws Exception {@link ExecutionException} wrapping the callback's failure, or
     *         {@link InterruptedException} if the waiting thread is interrupted
     */
    private static <T> T fx(Callable<T> callback) throws Exception {
        var task = new FutureTask<>(callback);
        Platform.runLater(task);
        return task.get();
    }
    /**
     * Starts JavaFX without a primary stage, keeps it alive when windows close
     * ({@code implicitExit=false}) and serves supervisor requests until {@code CLOSE} or
     * the end of stdin.
     * <p>
     * For each {@code REPLACE} it starts the new worker and waits for it to become active;
     * then it makes closing any host window exit the whole process, and replies with the
     * generation, the number of windows, an identity per window
     * ({@code stageHash:sceneHash}, so the supervisor can verify the same native windows
     * were reused) and the worker's PID. A shutdown hook force-kills workers if the JVM
     * exits abruptly; it is removed after the normal cleanup in {@code finally}.
     *
     * @throws Exception protocol violations or failures that end the session
     */
    static void main() throws Exception {
        var started = new CountDownLatch(1);
        Platform.startup(() -> { Platform.setImplicitExit(false); started.countDown(); });
        started.await();
        var host = fx(() -> new NativeWindowHost(error -> System.err.println("[native-host] " + error.getMessage())));
        var shutdown = new Thread(host::terminateWorkers, "native-host-shutdown");
        Runtime.getRuntime().addShutdownHook(shutdown);
        var wire = new NativeWire(System.in, System.out);
        try {
            for (NativeWire.Message message; (message = wire.read()) != null;) {
                if (message.generation() != 1) throw new IOException("Invalid native supervisor session");
                if (message.type().equals("CLOSE")) break;
                if (!message.type().equals("REPLACE")) throw new IOException("Expected REPLACE or CLOSE");
                try {
                    Launch launch = message.body(Launch.class);
                    long generation = fx(() -> host.replaceWorker(launch.command(), Path.of(launch.directory()), launch.environment())).get();
                    Map<String, String> windows = fx(() -> {
                        host.windows().values().forEach(stage -> stage.setOnCloseRequest(event -> {
                            event.consume(); host.close(); Platform.exit(); System.exit(0);
                        }));
                        var identities = new LinkedHashMap<String, String>();
                        host.windows().forEach((id, stage) -> identities.put(id,
                                Integer.toHexString(System.identityHashCode(stage)) + ":" + Integer.toHexString(System.identityHashCode(stage.getScene()))));
                        return identities;
                    });
                    wire.send(1, "RESULT", Map.of("request", message.sequence(), "status", "APPLIED",
                            "generation", generation, "windows", windows.size(), "identities", windows,
                            "workerPid", fx(host::activeWorkerPid)));
                } catch (Exception error) {
                    Throwable cause = error instanceof ExecutionException ? error.getCause() : error;
                    wire.send(1, "RESULT", Map.of("request", message.sequence(), "status", "REJECTED",
                            "detail", String.valueOf(cause.getMessage())));
                }
            }
        } finally {
            host.terminateWorkers();
            fx(() -> { host.close(); return null; });
            Platform.exit();
            Runtime.getRuntime().removeShutdownHook(shutdown);
        }
    }
}
