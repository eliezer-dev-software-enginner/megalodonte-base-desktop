package megalodonte.application.messaging;

import java.util.List;
import java.util.Map;

/**
 * Experimental Java-authored native UI messages. Not a JSONC document API.
 * <p>
 * These records are the payloads exchanged between a {@link NativeWorker} and the
 * {@link NativeWindowHost}; they are serialized with Gson, so they hold only plain
 * data. The factory methods build element trees for {@link NativeWorker.Application}.
 */
public final class NativeUi {
    /** Static utility; not instantiable. */
    private NativeUi() {}
    /**
     * Element types understood by the host. {@code COLUMN} and {@code ROW} are the only
     * containers (rendered as {@code VBox}/{@code HBox} with 8 px spacing); the others
     * are leaves: {@code TEXT} is a {@code Label}, {@code BUTTON} reports {@code "click"}
     * events and {@code INPUT} is a {@code TextField} that reports {@code "change"} events.
     */
    public enum Kind { COLUMN, ROW, TEXT, BUTTON, INPUT }
    /**
     * One node of a window's UI tree.
     *
     * @param id       identity of the component, unique inside its window; 1 to 128
     *                 characters among letters, digits, {@code _}, {@code .} and {@code -}.
     *                 The host keeps typed input values by this id across snapshots
     * @param kind     element type
     * @param text     label/button text or the initial value of an input; at most 65536
     *                 characters, empty for containers
     * @param children child elements; only containers may have them. Copied into an
     *                 immutable list by the compact constructor, so {@code null} is rejected
     */
    public record Element(String id, Kind kind, String text, List<Element> children) {
        public Element { children = List.copyOf(children); }
    }
    /**
     * A top-level window described by the worker.
     *
     * @param id     window identity, kept across snapshots so the host reuses the same
     *               {@code Stage}; same character rules as {@link Element#id()}
     * @param title  window title, at most 512 characters
     * @param width  initial scene width in pixels, 1 to 8192; used only when the window is
     *               created, later snapshots keep the user's size
     * @param height initial scene height in pixels, 1 to 8192
     * @param root   root element of the window
     */
    public record Window(String id, String title, double width, double height, Element root) {}
    /**
     * Complete UI of a worker at one point in time. Every snapshot replaces the roots of
     * all windows; a window present before must still be present (removing windows is
     * rejected by the host).
     *
     * @param windows 1 to 32 windows; copied into an immutable list
     */
    public record Snapshot(List<Window> windows) {
        public Snapshot { windows = List.copyOf(windows); }
    }
    /**
     * A user interaction reported by the host to the active worker.
     *
     * @param window    id of the window where it happened
     * @param component id of the element that raised it
     * @param type      {@code "click"} for buttons or {@code "change"} for inputs
     * @param value     the new text for {@code "change"}; empty for {@code "click"}
     */
    public record Event(String window, String component, String type, String value) {}
    /**
     * Input values preserved by the host and sent to a new worker in {@code HELLO}, so a
     * replaced worker can restore what the user typed.
     *
     * @param inputs values keyed by window id and then component id; deep-copied into
     *               immutable maps by the compact constructor
     */
    public record State(Map<String, Map<String, String>> inputs) {
        public State {
            var copy = new java.util.LinkedHashMap<String, Map<String, String>>();
            inputs.forEach((key, value) -> copy.put(key, Map.copyOf(value)));
            inputs = Map.copyOf(copy);
        }
        /**
         * Returns the preserved value of an input.
         *
         * @param window    window id
         * @param component input component id
         * @param fallback  value returned when nothing was typed in that input
         * @return the last typed value, or {@code fallback}
         */
        public String input(String window, String component, String fallback) {
            return inputs.getOrDefault(window, Map.of()).getOrDefault(component, fallback);
        }
    }
    /**
     * Creates a vertical container.
     *
     * @param id       element id
     * @param children elements stacked top to bottom
     * @return a {@link Kind#COLUMN} element with empty text
     */
    public static Element column(String id, Element... children) {
        return new Element(id, Kind.COLUMN, "", List.of(children));
    }
    /**
     * Creates a horizontal container.
     *
     * @param id       element id
     * @param children elements laid out left to right
     * @return a {@link Kind#ROW} element with empty text
     */
    public static Element row(String id, Element... children) {
        return new Element(id, Kind.ROW, "", List.of(children));
    }
    /**
     * Creates a read-only text label.
     *
     * @param id   element id
     * @param text text to show
     * @return a {@link Kind#TEXT} leaf
     */
    public static Element text(String id, String text) { return leaf(id, Kind.TEXT, text); }
    /**
     * Creates a button that reports {@code "click"} events to the worker.
     *
     * @param id   element id; reported as {@link Event#component()}
     * @param text button caption
     * @return a {@link Kind#BUTTON} leaf
     */
    public static Element button(String id, String text) { return leaf(id, Kind.BUTTON, text); }
    /**
     * Creates a single-line text field that reports every change to the worker.
     *
     * @param id   element id; also the key under which the host preserves the typed value
     * @param text initial value, used only while the user has typed nothing in this input
     * @return a {@link Kind#INPUT} leaf
     */
    public static Element input(String id, String text) { return leaf(id, Kind.INPUT, text); }
    /**
     * Creates an element without children.
     *
     * @param id   element id
     * @param kind leaf kind
     * @param text element text
     * @return the new element
     */
    private static Element leaf(String id, Kind kind, String text) {
        return new Element(id, kind, text, List.of());
    }
}
