package megalodonte.base.v2;

import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import megalodonte.base.components.Component;
import megalodonte.base.route.v2.ScreenContextInterface;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Keyboard shortcut binding utility. Registers key combinations (with optional
 * modifiers) and attaches them to a {@link Scene} or {@link Node}.
 * Currently only {@link #attach(ScreenContextInterface)} exists, which attaches to the
 * screen's {@link Scene}; there is no overload for a single {@link Node}.
 * <p>
 * Usage:
 * <pre>{@code
 * new KeyBind()
 *     .on(KeyCode.DIGIT1, () -> showPopup("Shortcut SHIFT+1!"), KeyBind.Modifier.SHIFT)
 *     .on(KeyCode.S,      () -> save(),                        KeyBind.Modifier.CTRL)
 *     .on(KeyCode.F5,     () -> reload())
 *     .attach(screenContext);
 * }</pre>
 * <p>
 * Matching is exact on SHIFT, CTRL and ALT: {@code CTRL+S} does not fire while SHIFT
 * is also held. The META (Command) key is not considered at all. Matching events are
 * not consumed, so the focused control still receives them.
 */

public final class KeyBind {

    /** Available keyboard modifiers. */
    public enum Modifier { SHIFT, CTRL, ALT }

    /**
     * Key plus the exact set of modifiers that must be held; used as the map key, so two
     * registrations of the same combination replace each other.
     *
     * @param key       the key code
     * @param modifiers the modifiers held; immutable
     */
    private record Combo(KeyCode key, Set<Modifier> modifiers) {}

    private final Map<Combo, Runnable> bindings = new HashMap<>();

    /**
     * Registers a key combination with an action.
     *
     * @param key       the key code
     * @param action    the action to run when the combo is pressed
     * @param modifiers optional modifiers (SHIFT, CTRL, ALT); repeating a modifier
     *                  throws {@link IllegalArgumentException}
     * @return this instance for chaining
     */
    public KeyBind on(KeyCode key, Runnable action, Modifier... modifiers) {
        var combo = new Combo(key, Set.of(modifiers));
        bindings.put(combo, action);
        return this;
    }

    /**
     * Attaches the key bindings to a screen context's key event filter.
     * <p>
     * Uses an event filter on the scene, so shortcuts fire during the capturing phase,
     * before the focused node handles the key. The scene must already exist: with the
     * router, call it from {@code ScreenContextInterface.whenReady} (on a spawned
     * window the scene is created after {@code onMount()}). The filter stays on the
     * scene; since navigation keeps the same scene and only swaps its root, bindings
     * attached by one screen remain active after navigating to another. Bindings added
     * with {@link #on} after attaching are also honored.
     *
     * @param screenContext context whose current scene receives the filter
     * @throws NullPointerException if the screen's stage has no scene yet
     */
    public void attach(ScreenContextInterface screenContext) {
        Scene scene = screenContext.getJavaFXScene();
        scene.addEventFilter(KeyEvent.KEY_PRESSED, this::handle);
    }

    /**
     * Runs the action registered for the pressed key and the modifiers currently held,
     * if any. Runs on the JavaFX Application Thread.
     *
     * @param e the {@code KEY_PRESSED} event
     */
    private void handle(KeyEvent e) {
        Set<Modifier> pressed = activeModifiers(e);
        var combo = new Combo(e.getCode(), pressed);
        Runnable action = bindings.get(combo);
        if (action != null) action.run();
    }

    /**
     * Collects the modifiers held during the event.
     *
     * @param e the key event
     * @return the held modifiers among SHIFT, CTRL and ALT
     */
    private Set<Modifier> activeModifiers(KeyEvent e) {
        return Arrays.stream(Modifier.values())
                .filter(m -> switch (m) {
                    case SHIFT -> e.isShiftDown();
                    case CTRL  -> e.isControlDown();
                    case ALT   -> e.isAltDown();
                })
                .collect(Collectors.toSet());
    }
}