package megalodonte.application.messaging;

import java.io.*;

/**
 * Worker-side entry point of the experimental native host protocol. A worker is a
 * separate process started by {@link NativeWindowHost}; it describes windows as
 * {@link NativeUi.Snapshot}s and reacts to UI events, while the host owns the real
 * JavaFX windows. Logging must use stderr, never protocol stdout.
 */
public final class NativeWorker {
    /** Static utility; not instantiable. */
    private NativeWorker() {}
    /**
     * Application logic run inside a worker process. All callbacks run on the thread that
     * called {@link NativeWorker#run}, one at a time.
     */
    public interface Application {
        /**
         * Builds the first UI of this worker. Prepare without business side effects:
         * the candidate is not active yet and may be discarded if the host rejects it
         * or another worker is still active.
         *
         * @param state input values typed by the user so far, keyed by window id and
         *              then component id, so a replacement worker can keep them
         * @return the initial windows; the host requires 1 to 32 windows
         * @throws Exception any failure; it ends the worker and the host keeps the
         *         previous UI
         */
        NativeUi.Snapshot prepare(NativeUi.State state) throws Exception;
        /**
         * Handles one UI event of the active worker.
         *
         * @param event the click or text change reported by the host
         * @return the new UI to show, or {@code null} when nothing changed (the host then
         *         receives only an acknowledgement)
         * @throws Exception any failure; it ends the worker loop
         */
        NativeUi.Snapshot onEvent(NativeUi.Event event) throws Exception;
        /**
         * Called once when the host has committed this worker's UI and made it the active
         * worker. Start business side effects here. Default: does nothing.
         *
         * @throws Exception any failure; it ends the worker loop
         */
        default void activated() throws Exception {}
    }
    /**
     * Runs the worker protocol over this process's standard input and output. Blocks
     * until the host closes the input stream.
     *
     * @param application the worker logic
     * @throws Exception protocol violations ({@link IOException}) or failures of the
     *         application callbacks
     */
    public static void run(Application application) throws Exception {
        run(application, System.in, System.out);
    }
    /**
     * Runs the worker protocol over the given streams. Blocks until {@code input} ends.
     * <p>
     * Sequence: wait for {@code HELLO}, answer with the {@code SNAPSHOT} from
     * {@link Application#prepare}; then accept a single {@code ACTIVATE} and, only after
     * it, {@code EVENT} messages, each answered with a {@code SNAPSHOT} or an
     * {@code ACK}. Every message must carry the generation received in {@code HELLO}.
     *
     * @param application the worker logic
     * @param input       stream of host messages, one JSON envelope per line
     * @param output      stream for worker messages; nothing else may be written to it
     * @throws IOException if the first message is not {@code HELLO}, a message has another
     *         generation, or a message arrives out of order (an event before activation,
     *         a second activation or an unknown type)
     * @throws Exception failures of the application callbacks
     */
    public static void run(Application application, InputStream input, OutputStream output) throws Exception {
        var wire = new NativeWire(input, output);
        var hello = wire.read();
        if (hello == null || !hello.type().equals("HELLO")) throw new IOException("Expected native HELLO");
        long generation = hello.generation();
        wire.send(generation, "SNAPSHOT", application.prepare(hello.body(NativeUi.State.class)));
        boolean active = false;
        for (NativeWire.Message message; (message = wire.read()) != null;) {
            if (message.generation() != generation) throw new IOException("Stale native generation");
            if (message.type().equals("ACTIVATE") && !active) {
                active = true;
                application.activated();
            } else if (message.type().equals("EVENT") && active) {
                var next = application.onEvent(message.body(NativeUi.Event.class));
                if (next != null) wire.send(generation, "SNAPSHOT", next);
                else wire.send(generation, "ACK", java.util.Map.of());
            } else throw new IOException("Unexpected native message: " + message.type());
        }
    }
}
