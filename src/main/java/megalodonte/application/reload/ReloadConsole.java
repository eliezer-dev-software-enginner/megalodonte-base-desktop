package megalodonte.application.reload;

import org.fusesource.jansi.Ansi;
import org.fusesource.jansi.AnsiConsole;

import java.io.PrintStream;

/** Jansi-backed development diagnostics; regular application logging remains on SLF4J. */
final class ReloadConsole {
    private static boolean installed;

    /** Static utility; not instantiable. */
    private ReloadConsole() {}

    /**
     * Installs Jansi on {@code System.out}/{@code System.err} once, so colors work on
     * consoles that need translation. Skipped when the {@code NO_COLOR} environment
     * variable is set (any value), following the no-color convention; messages are then
     * printed without escape codes.
     */
    static synchronized void install() {
        if (installed || System.getenv().containsKey("NO_COLOR")) return;
        AnsiConsole.systemInstall();
        installed = true;
    }

    /**
     * Prints the outcome of a reload request to stdout, colored by status.
     *
     * @param message text to print, usually the request id followed by the status lines
     * @param status  first status word: {@code APPLIED}/{@code SNAPSHOT} are green,
     *                {@code RESTART_REQUIRED} yellow, {@code REJECTED}/{@code FAILED}/{@code FATAL}
     *                red, anything else cyan
     */
    static void status(String message, String status) {
        Ansi.Color color = switch (status) {
            case "APPLIED", "SNAPSHOT" -> Ansi.Color.GREEN;
            case "RESTART_REQUIRED" -> Ansi.Color.YELLOW;
            case "REJECTED", "FAILED", "FATAL" -> Ansi.Color.RED;
            default -> Ansi.Color.CYAN;
        };
        write(AnsiConsole.out(), message, color);
    }

    /**
     * Prints a live-reload diagnostic to stderr in red.
     *
     * @param message text to print
     */
    static void error(String message) {
        write(AnsiConsole.err(), message, Ansi.Color.RED);
    }

    /**
     * Prints a message with the {@code [live-reload]} prefix, colored only when Jansi was
     * installed.
     *
     * @param stream destination stream
     * @param message text to print
     * @param color   color of the message part
     */
    private static void write(PrintStream stream, String message, Ansi.Color color) {
        if (!installed) {
            stream.println("[live-reload] " + message);
            return;
        }
        stream.println(Ansi.ansi().fgCyan().a("[live-reload]").reset().a(" ")
                .fg(color).a(message).reset());
    }
}
