package megalodonte.application.messaging;

import javafx.application.Platform;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Stage;

import java.io.IOException;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/**
 * Experimental permanent JavaFX host. Owns Stage/Scene; workers own no native windows.
 * Call public methods on the FX thread. This is not yet an adapter for existing screens.
 * <p>
 * The UI is produced by a worker process (see {@link NativeWorker}). Replacing the
 * worker is transactional: the new worker (the <em>candidate</em>) gets the typed input
 * values, answers with its first snapshot, and only if that snapshot renders is it
 * committed to the existing stages and promoted to <em>active</em>; the previous worker
 * is then stopped. While a candidate is preparing, all windows are disabled so no event
 * reaches either worker. Errors are delivered to the {@code errors} callback on the FX
 * thread.
 */
public final class NativeWindowHost implements AutoCloseable {
    /**
     * A message waiting in a worker's send queue.
     *
     * @param type message type
     * @param body message payload
     */
    private record Outgoing(String type, Object body) {}
    /**
     * One worker process and its I/O. Messages to the worker are queued and written by a
     * dedicated virtual thread, so the FX thread never blocks on a slow pipe; replies are
     * read by another virtual thread. {@code inFlight} counts events sent but not yet
     * answered and is only touched on the FX thread.
     */
    private static final class Worker {
        final long generation;
        final Process process;
        final NativeWire wire;
        final BlockingQueue<Outgoing> outgoing = new ArrayBlockingQueue<>(64);
        final CompletableFuture<Long> ready = new CompletableFuture<>();
        Thread writer;
        int inFlight;
        /**
         * Wraps a started process; its stdout/stdin become the protocol wire.
         *
         * @param generation generation number assigned by the host
         * @param process    the started worker process
         */
        Worker(long generation, Process process) {
            this.generation = generation; this.process = process;
            wire = new NativeWire(process.getInputStream(), process.getOutputStream());
        }
        /**
         * Queues a message for the writer thread without blocking.
         *
         * @param type message type
         * @param body payload
         * @throws IOException if 64 messages are already waiting (the worker is not reading)
         */
        void send(String type, Object body) throws IOException {
            if (!outgoing.offer(new Outgoing(type, body))) throw new IOException("Native worker queue is full");
        }
        /**
         * Stops the writer and asks the process to terminate; a virtual thread force-kills it
         * if it is still alive after 2 seconds. Returns without waiting.
         */
        void stop() {
            if (writer != null) writer.interrupt();
            process.destroy();
            Thread.ofVirtual().start(() -> {
                try { if (!process.waitFor(2, TimeUnit.SECONDS)) process.destroyForcibly(); }
                catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
            });
        }
    }
    private final Map<String, Stage> windows = new LinkedHashMap<>();
    private final Map<String, Map<String, String>> inputs = new LinkedHashMap<>();
    private final Consumer<Throwable> errors;
    private final long timeoutMillis;
    private volatile Worker active;
    private volatile Worker candidate;
    private long generation;
    private boolean closed;

    /**
     * Creates a host whose workers have 15 seconds to deliver their first snapshot.
     *
     * @param errors receives worker failures and protocol errors on the FX thread
     */
    public NativeWindowHost(Consumer<Throwable> errors) { this(errors, Duration.ofSeconds(15)); }
    /**
     * Creates a host with a custom preparation timeout. No window exists until the first
     * worker is activated.
     *
     * @param errors             receives worker failures and protocol errors on the FX thread
     * @param preparationTimeout how long a candidate may take to deliver its first snapshot;
     *                           truncated to milliseconds
     * @throws NullPointerException if {@code errors} is {@code null}
     * @throws IllegalArgumentException if the timeout is shorter than 1 ms
     */
    public NativeWindowHost(Consumer<Throwable> errors, Duration preparationTimeout) {
        this.errors = Objects.requireNonNull(errors);
        timeoutMillis = preparationTimeout.toMillis();
        if (timeoutMillis <= 0) throw new IllegalArgumentException("Positive timeout required");
    }
    /**
     * Retains window identities. Rejects replacement until outstanding UI events finish.
     * Same as {@link #replaceWorker(List, java.nio.file.Path, Map)} with the current
     * directory and the inherited environment.
     *
     * @param command worker executable and arguments
     * @return future completed with the new generation when the worker becomes active
     */
    public CompletableFuture<Long> replaceWorker(List<String> command) {
        return replaceWorker(command, null, Map.of());
    }
    /**
     * Starts a candidate worker that will replace the active one, keeping the same windows
     * (same {@code Stage} and {@code Scene} objects; only roots and titles change).
     * <p>
     * Must run on the FX thread. The process's stderr goes to this process's stderr. The
     * windows are disabled right away and stay so until the candidate is activated or
     * fails. The candidate receives {@code HELLO} with the typed input values; if its first
     * snapshot does not arrive within the preparation timeout, or it is invalid, the
     * candidate is stopped, the previous worker keeps running and the future fails.
     *
     * @param command     worker executable and arguments; copied
     * @param directory   working directory, or {@code null} for the current one
     * @param environment variables added to the inherited environment
     * @return future completed with the new generation once the candidate is active; it
     *         fails if the candidate cannot start, is rejected or times out. It fails
     *         immediately when the host is closed, another candidate is pending, or the
     *         active worker still has unanswered events
     * @throws IllegalStateException if called off the FX thread
     */
    public CompletableFuture<Long> replaceWorker(List<String> command, java.nio.file.Path directory,
                                                  Map<String, String> environment) {
        requireFx();
        if (closed || candidate != null || (active != null && active.inFlight != 0))
            return CompletableFuture.failedFuture(new IllegalStateException("Host closed, replacing, or processing events"));
        try {
            var builder = new ProcessBuilder(List.copyOf(command)).redirectError(ProcessBuilder.Redirect.INHERIT);
            if (directory != null) builder.directory(directory.toFile());
            builder.environment().putAll(environment);
            Process process = builder.start();
            Worker next = new Worker(++generation, process);
            candidate = next;
            interactive(false);
            next.writer = Thread.ofVirtual().name("native-host-writer").start(() -> {
                try {
                    while (!Thread.currentThread().isInterrupted()) {
                        var outgoing = next.outgoing.take();
                        next.wire.send(next.generation, outgoing.type, outgoing.body);
                    }
                } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
                catch (Exception error) { Platform.runLater(() -> failed(next, error)); }
            });
            next.send("HELLO", new NativeUi.State(inputs));
            Thread.ofVirtual().name("native-host-reader").start(() -> read(next));
            CompletableFuture.delayedExecutor(timeoutMillis, TimeUnit.MILLISECONDS).execute(() ->
                    Platform.runLater(() -> {
                        if (candidate == next) failed(next, new TimeoutException("Native candidate did not become ready"));
                    }));
            return next.ready;
        } catch (IOException error) {
            if (candidate != null) failed(candidate, error);
            return CompletableFuture.failedFuture(error);
        }
    }
    /**
     * Read-only registry for host integrations; returned Stages remain host-owned.
     *
     * @return immutable copy of the windows by id
     * @throws IllegalStateException if called off the FX thread
     */
    public Map<String, Stage> windows() { requireFx(); return Map.copyOf(windows); }
    /**
     * Returns the generation of the active worker.
     *
     * @return the generation, or 0 when no worker is active
     * @throws IllegalStateException if called off the FX thread
     */
    public long activeGeneration() { requireFx(); return active == null ? 0 : active.generation; }
    /**
     * Returns the operating-system process id of the active worker.
     *
     * @return the PID, or 0 when no worker is active
     * @throws IllegalStateException if called off the FX thread
     */
    public long activeWorkerPid() { requireFx(); return active == null ? 0 : active.process.pid(); }
    /**
     * Tells whether {@link #replaceWorker(List)} would be accepted now.
     *
     * @return {@code true} when the host is open, no candidate is pending and the active
     *         worker (if any) has no unanswered events
     * @throws IllegalStateException if called off the FX thread
     */
    public boolean readyForReplacement() {
        requireFx(); return !closed && candidate == null && (active == null || active.inFlight == 0);
    }

    /**
     * Reader loop, run on a virtual thread per worker. Each message is handed to
     * {@link #receive} on the FX thread and the loop waits for it to finish before reading
     * the next one, so a chatty worker cannot flood the FX event queue (backpressure).
     * The loop always ends in {@link #failed}: when the worker closes its output the error
     * is "disconnected" and the last committed UI stays on screen, disabled.
     *
     * @param worker worker whose output is read
     */
    private void read(Worker worker) {
        try {
            for (NativeWire.Message message; (message = worker.wire.read()) != null;) {
                if (message.generation() != worker.generation) throw new IOException("Stale native generation");
                var received = message;
                var handled = new CompletableFuture<Void>();
                Platform.runLater(() -> {
                    try { receive(worker, received); handled.complete(null); }
                    catch (Exception error) { failed(worker, error); handled.completeExceptionally(error); }
                });
                handled.get(); // Backpressure: do not flood the FX event queue.
            }
            throw new IOException("Native worker disconnected; last UI retained");
        } catch (Exception error) { Platform.runLater(() -> failed(worker, error)); }
    }
    /**
     * Handles one worker message on the FX thread. Messages from a worker that is neither
     * the candidate nor the active one are ignored.
     * <ul>
     *   <li>{@code ACK} from the active worker closes one in-flight event.</li>
     *   <li>{@code SNAPSHOT} from the candidate is rendered, committed, and the candidate is
     *       promoted: it becomes active, receives {@code ACTIVATE}, windows are enabled,
     *       its future completes and the previous worker is stopped.</li>
     *   <li>{@code SNAPSHOT} from the active worker replaces the UI and closes one in-flight
     *       event.</li>
     * </ul>
     *
     * @param worker  sender of the message
     * @param message the message
     * @throws IOException for any other message type, or if the candidate exited
     * @throws IllegalArgumentException if the snapshot is invalid (see {@link #prepare})
     */
    private void receive(Worker worker, NativeWire.Message message) throws IOException {
        if (closed || (worker != candidate && worker != active)) return;
        if (message.type().equals("ACK") && worker == active && worker.inFlight > 0) {
            worker.inFlight--; return;
        }
        if (!message.type().equals("SNAPSHOT")) throw new IOException("Expected native SNAPSHOT");
        var snapshot = message.body(NativeUi.Snapshot.class);
        var prepared = prepare(snapshot, worker);
        if (worker == candidate) {
            if (!worker.process.isAlive()) throw new IOException("Candidate exited during preparation");
            Worker previous = active;
            commit(snapshot, prepared);
            active = worker; candidate = null;
            worker.send("ACTIVATE", Map.of());
            interactive(true);
            worker.ready.complete(worker.generation);
            if (previous != null) previous.stop();
        } else {
            commit(snapshot, prepared);
            if (worker.inFlight > 0) worker.inFlight--;
            interactive(candidate == null);
        }
    }
    /**
     * Validates a snapshot and builds the JavaFX roots of its windows without touching
     * any stage, so a bad snapshot leaves the screen unchanged.
     * Limits: 1 to 32 windows, titles up to 512 characters, sizes from 1 to 8192, at most
     * 5000 elements in total and 64 levels of nesting. Every existing window must be
     * present again. A leaf root is wrapped in a {@code StackPane} because a scene root
     * must be a {@code Parent}.
     *
     * @param snapshot snapshot to render
     * @param worker   worker that will receive the events of the new controls
     * @return the new roots by window id, in snapshot order
     * @throws IllegalArgumentException if any rule above is broken
     */
    private Map<String, Parent> prepare(NativeUi.Snapshot snapshot, Worker worker) {
        if (snapshot == null || snapshot.windows().isEmpty() || snapshot.windows().size() > 32)
            throw new IllegalArgumentException("Expected 1 to 32 native windows");
        Map<String, Parent> prepared = new LinkedHashMap<>();
        int[] nodes = {0};
        for (var window : snapshot.windows()) {
            id(window.id());
            if (window.title() == null || window.title().length() > 512 || !Double.isFinite(window.width())
                    || !Double.isFinite(window.height()) || window.width() < 1 || window.width() > 8192
                    || window.height() < 1 || window.height() > 8192 || prepared.containsKey(window.id()))
                throw new IllegalArgumentException("Invalid native window");
            Node node = render(window.id(), window.root(), new HashSet<>(), worker, nodes, 0);
            prepared.put(window.id(), node instanceof Parent parent ? parent : new StackPane(node));
        }
        if (!prepared.keySet().containsAll(windows.keySet()))
            throw new IllegalArgumentException("Removing existing windows requires an explicit migration");
        return prepared;
    }
    /**
     * Recursively converts an element into a JavaFX node. Buttons and inputs are wired to
     * send events to {@code worker}; an input starts with the value the user typed before
     * (kept in {@code inputs}) and reports changes only while {@code worker} is the active
     * worker and no replacement is pending.
     *
     * @param window      id of the window being built
     * @param element     element to convert
     * @param identifiers ids already used in this window, to reject duplicates
     * @param worker      worker that receives events from the created controls
     * @param count       one-element counter shared by the whole snapshot (5000 maximum)
     * @param depth       nesting level of {@code element}, 0 for the root (64 maximum)
     * @return the created node, with its JavaFX id set to the element id
     * @throws IllegalArgumentException if the element is invalid or a limit is exceeded
     */
    private Node render(String window, NativeUi.Element element, Set<String> identifiers,
                        Worker worker, int[] count, int depth) {
        if (element == null || element.kind() == null || ++count[0] > 5000 || depth > 64)
            throw new IllegalArgumentException("Invalid or excessive native component tree");
        id(element.id());
        if (!identifiers.add(element.id()) || element.text() == null || element.text().length() > 65536)
            throw new IllegalArgumentException("Duplicate component or invalid text");
        boolean container = element.kind() == NativeUi.Kind.COLUMN || element.kind() == NativeUi.Kind.ROW;
        if (!container && !element.children().isEmpty()) throw new IllegalArgumentException("Leaf has children");
        Node result = switch (element.kind()) {
            case COLUMN, ROW -> {
                Pane pane = element.kind() == NativeUi.Kind.COLUMN ? new VBox(8) : new HBox(8);
                for (var child : element.children()) pane.getChildren().add(render(window, child, identifiers, worker, count, depth + 1));
                yield pane;
            }
            case TEXT -> new Label(element.text());
            case BUTTON -> {
                var button = new Button(element.text());
                button.setOnAction(event -> event(worker, new NativeUi.Event(window, element.id(), "click", "")));
                yield button;
            }
            case INPUT -> {
                var field = new TextField(inputs.getOrDefault(window, Map.of()).getOrDefault(element.id(), element.text()));
                field.textProperty().addListener((observable, old, value) -> {
                    if (worker != active || candidate != null) return;
                    inputs.computeIfAbsent(window, key -> new LinkedHashMap<>()).put(element.id(), value);
                    event(worker, new NativeUi.Event(window, element.id(), "change", value));
                });
                yield field;
            }
        };
        result.setId(element.id());
        return result;
    }
    /**
     * Installs prepared roots: new windows get a new {@code Stage} with a scene of the
     * requested size and are shown; existing windows keep their stage and scene and only
     * swap root and title. If anything throws, new windows are closed and the old roots and
     * titles are restored before the failure propagates.
     *
     * @param snapshot snapshot being committed
     * @param roots    roots built by {@link #prepare}
     */
    private void commit(NativeUi.Snapshot snapshot, Map<String, Parent> roots) {
        var oldRoots = new LinkedHashMap<String, Parent>();
        var oldTitles = new LinkedHashMap<String, String>();
        var added = new ArrayList<String>();
        try {
            for (var window : snapshot.windows()) {
                Stage stage = windows.get(window.id());
                if (stage == null) {
                    stage = new Stage(); stage.setScene(new Scene(roots.get(window.id()), window.width(), window.height()));
                    windows.put(window.id(), stage); added.add(window.id());
                } else {
                    oldRoots.put(window.id(), stage.getScene().getRoot()); oldTitles.put(window.id(), stage.getTitle());
                    stage.getScene().setRoot(roots.get(window.id()));
                }
                stage.setTitle(window.title());
            }
            for (String id : added) windows.get(id).show();
        } catch (RuntimeException failure) {
            for (String id : added) windows.remove(id).close();
            oldRoots.forEach((id, root) -> { windows.get(id).getScene().setRoot(root); windows.get(id).setTitle(oldTitles.get(id)); });
            throw failure;
        }
    }
    /**
     * Sends a UI event to the worker that built the control, if it is still the active
     * worker and no replacement is pending, and counts it as in flight.
     *
     * @param worker worker that created the control
     * @param event  the event
     */
    private void event(Worker worker, NativeUi.Event event) {
        if (closed || worker != active || candidate != null) return;
        try { worker.send("EVENT", event); worker.inFlight++; }
        catch (IOException error) { failed(worker, error); }
    }
    /**
     * Handles a worker failure on the FX thread; ignored for workers that are no longer
     * current. A failed candidate is discarded and its future fails, re-enabling the windows
     * if an active worker remains. A failed active worker leaves the windows disabled. The
     * worker is stopped and the error is passed to the {@code errors} callback.
     *
     * @param worker the failed worker
     * @param error  the cause
     */
    private void failed(Worker worker, Throwable error) {
        if (worker != candidate && worker != active) return;
        if (worker == candidate) {
            candidate = null; worker.ready.completeExceptionally(error);
            interactive(active != null);
        } else { active = null; interactive(false); }
        worker.stop(); errors.accept(error);
    }
    /**
     * Enables or disables every window by disabling its scene root.
     *
     * @param enabled whether the user may interact
     */
    private void interactive(boolean enabled) {
        windows.values().forEach(stage -> stage.getScene().getRoot().setDisable(!enabled));
    }
    /**
     * Validates a window or element id: 1 to 128 characters among letters, digits,
     * {@code _}, {@code .} and {@code -}.
     *
     * @param id the id to check
     * @throws IllegalArgumentException if it is {@code null} or invalid
     */
    private static void id(String id) {
        if (id == null || !id.matches("[A-Za-z0-9_.-]{1,128}")) throw new IllegalArgumentException("Invalid native identity");
    }
    /**
     * Enforces the threading rule of the public API.
     *
     * @throws IllegalStateException if the caller is not the JavaFX Application Thread
     */
    private static void requireFx() {
        if (!Platform.isFxApplicationThread()) throw new IllegalStateException("Native host requires the FX thread");
    }
    /**
     * Shutdown-hook cleanup cannot rely on a responsive FX thread.
     * Force-kills the candidate and active processes immediately, without touching
     * windows or host state; may be called from any thread.
     */
    void terminateWorkers() {
        Worker first = candidate, second = active;
        if (first != null) first.process.destroyForcibly();
        if (second != null) second.process.destroyForcibly();
    }
    /**
     * Closes the host on the FX thread: fails a pending candidate's future with
     * {@link CancellationException}, stops all workers, closes every window and forgets
     * the typed inputs. Later calls to {@link #replaceWorker(List)} fail.
     *
     * @throws IllegalStateException if called off the FX thread
     */
    @Override public void close() {
        requireFx(); closed = true;
        if (candidate != null) { candidate.ready.completeExceptionally(new CancellationException("Host closed")); candidate.stop(); }
        if (active != null) active.stop();
        candidate = active = null;
        windows.values().forEach(Stage::close); windows.clear(); inputs.clear();
    }
}
