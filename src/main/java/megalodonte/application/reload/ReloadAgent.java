package megalodonte.application.reload;

import java.io.IOException;
import java.lang.instrument.ClassDefinition;
import java.lang.instrument.Instrumentation;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Opt-in premain agent used by `megalodonte dev`. File protocol is local to one session.
 * <p>
 * The CLI compiles each change into {@code <session>/generations/<id>} and writes the
 * id to {@code <session>/request}. The agent polls that file, hot-swaps the changed
 * classes with {@link Instrumentation#redefineClasses}, re-renders every tracked screen
 * through {@link LiveReload} and answers in {@code <session>/response} with
 * {@code <id>\n<STATUS>\n<detail>}. {@code <session>/active} is the class directory
 * the application actually runs from; it is kept in sync with the applied generation.
 */
public final class ReloadAgent {
    private static volatile boolean active;
    /** Static utility; not instantiable. */
    private ReloadAgent() {}

    /**
     * True only when launched with this agent; normal applications do not watch files.
     * All live-reload hooks in {@link LiveReload} return early when this is false.
     *
     * @return whether {@link #premain} has completed its setup in this JVM
     */
    public static boolean isActive() { return active; }

    /**
     * A step of a reload transaction (apply or roll back) that may throw checked
     * exceptions.
     */
    @FunctionalInterface
    interface Change { void run() throws Exception; }

    /**
     * Rolling back a failed reload also failed: the JVM may now mix old and new classes,
     * so the watcher reports {@code FATAL} and stops; the developer must restart.
     */
    static final class RollbackFailure extends Exception {
        /**
         * Creates the failure.
         *
         * @param message description shown to the developer
         * @param cause   the original reload failure; the rollback failure is added as
         *                suppressed
         */
        RollbackFailure(String message, Throwable cause) { super(message, cause); }
    }

    /**
     * The change cannot be hot-swapped (for example a changed class shape, or a class
     * outside the application's class directory); reported as {@code RESTART_REQUIRED} so
     * the CLI restarts the application JVM instead.
     */
    static final class IncompatibleChange extends Exception {
        /**
         * Creates the failure with a description.
         *
         * @param message why the change needs a restart
         */
        IncompatibleChange(String message) { super(message); }
        /**
         * Wraps the JVM's refusal to redefine a class.
         *
         * @param cause exception thrown by {@link Instrumentation#redefineClasses}
         */
        IncompatibleChange(UnsupportedOperationException cause) { super(cause.getMessage(), cause); }
    }

    /**
     * JVM agent entry point. The session directory is private to the CLI invocation.
     * <p>
     * Runs before the application's {@code main}: installs the colored console,
     * publishes the session directory in {@link RestartWindowState#SESSION_PROPERTY},
     * snapshots the current class tree of {@code <session>/active}, marks the agent
     * active and starts the watcher on a daemon platform thread named
     * {@code megalodonte-live-reload}, so it never keeps the JVM alive.
     *
     * @param directory       agent argument: the session directory
     * @param instrumentation instrumentation provided by the JVM
     * @throws IllegalArgumentException if no session directory is given
     * @throws IllegalStateException if the JVM cannot redefine classes
     * @throws IOException if the session or its {@code active} directory cannot be read
     */
    public static void premain(String directory, Instrumentation instrumentation) throws IOException {
        if (directory == null || directory.isBlank()) throw new IllegalArgumentException("Reload session required");
        if (!instrumentation.isRedefineClassesSupported())
            throw new IllegalStateException("This JVM does not support class redefinition");
        Path session = Path.of(directory).toRealPath();
        ReloadConsole.install();
        System.setProperty(RestartWindowState.SESSION_PROPERTY, session.toString());
        Path runtime = session.resolve("active").toRealPath();
        Map<String, byte[]> initial = readTree(runtime);
        active = true;
        Thread.ofPlatform().daemon().name("megalodonte-live-reload").start(() -> watch(session, runtime, initial, instrumentation));
    }

    /**
     * Polling loop of the watcher thread. Every 150 ms it reads {@code request}; a new id
     * (digits, optionally prefixed with {@code snapshot:}) is handled once:
     * <ul>
     *   <li>{@code snapshot:<n>} saves window state for a restart and answers
     *       {@code SNAPSHOT};</li>
     *   <li>a generation id hot-swaps {@code generations/<id>} and answers {@code APPLIED},
     *       {@code RESTART_REQUIRED}, {@code REJECTED} or {@code FATAL}.</li>
     * </ul>
     * The answer is written to {@code response.tmp} and renamed to {@code response}, so the
     * CLI never reads a partial answer. The loop ends on interruption or after a
     * {@code FATAL} answer; other errors are printed and polling continues.
     *
     * @param session         session directory
     * @param runtime         real path of the active class directory
     * @param current         class tree currently loaded; replaced after each applied change
     * @param instrumentation instrumentation used to redefine classes
     */
    private static void watch(Path session, Path runtime, Map<String, byte[]> current, Instrumentation instrumentation) {
        String last = "";
        while (!Thread.currentThread().isInterrupted()) {
            try {
                Thread.sleep(150);
                Path request = session.resolve("request");
                if (!Files.isRegularFile(request)) continue;
                String id = Files.readString(request).strip();
                if (id.equals(last) || !id.matches("(?:snapshot:)?[0-9]{1,20}")) continue;
                last = id;
                String status;
                try {
                    if (id.startsWith("snapshot:")) {
                        status = "SNAPSHOT\n" + LiveReload.snapshotForRestart() + " windows";
                    } else {
                        Path generation = session.resolve("generations").resolve(id).toRealPath();
                        if (!generation.startsWith(session.resolve("generations"))) throw new IOException("Invalid generation");
                        Map<String, byte[]> next = readTree(generation);
                        status = replace(instrumentation, runtime, current, next);
                        if (status.startsWith("APPLIED")) current = next;
                    }
                } catch (RollbackFailure failure) {
                    status = "FATAL\n" + describe(failure);
                } catch (IncompatibleChange failure) {
                    status = "RESTART_REQUIRED\n" + describe(failure);
                } catch (Throwable failure) {
                    status = "REJECTED\n" + describe(failure);
                }
                Files.writeString(session.resolve("response.tmp"), id + "\n" + status);
                Files.move(session.resolve("response.tmp"), session.resolve("response"), StandardCopyOption.REPLACE_EXISTING);
                ReloadConsole.status(id + " " + status.replace('\n', ' '), status.lines().findFirst().orElse(""));
                if (status.startsWith("FATAL")) return;
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            } catch (Exception failure) {
                ReloadConsole.error(describe(failure));
            }
        }
    }

    /**
     * Hot-swaps the classes that differ between {@code current} and {@code next}, then
     * re-renders the tracked screens; rolls everything back if any step fails.
     * <p>
     * Every changed class is first loaded with its old bytecode (without running its
     * static initializer), so it is part of the redefinition and of a rollback. A class
     * first loaded during the re-render, after the new files were copied into
     * {@code runtime}, would otherwise keep the new bytecode after a rollback.
     * Changed classes must come from {@code runtime}; a same-named class of a
     * dependency is never redefined.
     *
     * @param instrumentation instrumentation used to redefine classes
     * @param runtime         active class directory, updated to {@code next} on success
     * @param current         file tree (relative path to bytes) currently in effect
     * @param next            file tree of the new generation
     * @return {@code "APPLIED\n<n> classes; <m> windows"}, or
     *         {@code "RESTART_REQUIRED\n..."} when class files were added or removed
     * @throws IncompatibleChange if a changed class cannot be redefined in place
     * @throws RollbackFailure if the change failed and restoring the old state failed too
     * @throws Exception the render or I/O failure that caused a successful rollback
     */
    static String replace(Instrumentation instrumentation, Path runtime,
                          Map<String, byte[]> current, Map<String, byte[]> next) throws Exception {
        // Adding/deleting classes, including synthetic lambda helpers, needs a fresh
        // process in this first protocol. No partially appended, irreversible classpaths.
        if (!classFiles(current).equals(classFiles(next)))
            return "RESTART_REQUIRED\nClass files were added or removed";
        // Load old definitions without initialization before exposing changed files.
        // Otherwise a class first loaded during a failed render could escape rollback.
        for (String file : classFiles(current)) {
            if (!Arrays.equals(current.get(file), next.get(file))) {
                Class.forName(file.substring(0, file.length() - 6).replace('/', '.'), false,
                        ClassLoader.getSystemClassLoader());
            }
        }
        var definitions = new ArrayList<ClassDefinition>();
        var rollback = new ArrayList<ClassDefinition>();
        for (Class<?> type : instrumentation.getAllLoadedClasses()) {
            String file = type.getName().replace('.', '/') + ".class";
            if (!current.containsKey(file) || Arrays.equals(current.get(file), next.get(file))) continue;
            // Never redefine a class from a plugin/dependency that happens to share a name.
            var source = type.getProtectionDomain().getCodeSource();
            if (source == null || !Path.of(source.getLocation().toURI()).toRealPath().equals(runtime))
                throw new IncompatibleChange("Class outside active world: " + type.getName());
            if (!instrumentation.isModifiableClass(type))
                throw new IncompatibleChange("Unmodifiable class: " + type.getName());
            definitions.add(new ClassDefinition(type, next.get(file)));
            rollback.add(new ClassDefinition(type, current.get(file)));
        }
        boolean[] redefined = {false};
        int windows = LiveReload.apply(() -> {
            try {
                instrumentation.redefineClasses(definitions.toArray(ClassDefinition[]::new));
            } catch (UnsupportedOperationException incompatible) {
                throw new IncompatibleChange(incompatible);
            }
            redefined[0] = true;
            syncTree(runtime, current, next);
        }, () -> {
            if (redefined[0]) {
                instrumentation.redefineClasses(rollback.toArray(ClassDefinition[]::new));
                syncTree(runtime, next, current);
            }
        });
        return "APPLIED\n" + definitions.size() + " classes; " + windows + " windows";
    }

    /**
     * Selects the compiled classes of a tree.
     *
     * @param tree file tree keyed by relative path
     * @return the paths ending in {@code .class}
     */
    private static Set<String> classFiles(Map<String, byte[]> tree) {
        return tree.keySet().stream().filter(name -> name.endsWith(".class")).collect(Collectors.toSet());
    }

    /**
     * Reads every regular file under {@code root} into memory, keyed by its relative path
     * with {@code /} separators.
     *
     * @param root real path of the directory to read
     * @return file contents by relative path
     * @throws IOException if reading fails or a symbolic link points outside {@code root}
     */
    static Map<String, byte[]> readTree(Path root) throws IOException {
        Map<String, byte[]> result = new HashMap<>();
        try (var paths = Files.walk(root)) {
            for (Path file : paths.filter(Files::isRegularFile).toList()) {
                if (!file.toRealPath().startsWith(root)) throw new IOException("Symlink escapes world: " + file);
                result.put(root.relativize(file).toString().replace('\\', '/'), Files.readAllBytes(file));
            }
        }
        return result;
    }

    /**
     * Makes the files under {@code root} match {@code next}: deletes files that are only
     * in {@code old} and rewrites files whose bytes changed, each through a temporary file
     * and an atomic rename.
     *
     * @param root directory to update
     * @param old  tree currently on disk
     * @param next tree to write
     * @throws IOException if a file cannot be written, moved or deleted
     */
    private static void syncTree(Path root, Map<String, byte[]> old, Map<String, byte[]> next) throws IOException {
        for (String file : old.keySet()) if (!next.containsKey(file)) Files.deleteIfExists(root.resolve(file));
        for (var file : next.entrySet()) {
            if (Arrays.equals(old.get(file.getKey()), file.getValue())) continue;
            Path target = root.resolve(file.getKey());
            Files.createDirectories(target.getParent());
            Path temporary = Files.createTempFile(target.getParent(), ".reload-", ".tmp");
            try {
                Files.write(temporary, file.getValue());
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } finally {
                Files.deleteIfExists(temporary);
            }
        }
    }

    /**
     * Formats a failure on a single line for the response file and the console.
     *
     * @param error the failure
     * @return {@code SimpleClassName: message} with line breaks replaced by spaces
     */
    private static String describe(Throwable error) {
        return error.getClass().getSimpleName() + ": " + String.valueOf(error.getMessage()).replace('\n', ' ');
    }
}
