package megalodonte.base.components;

import javafx.scene.Node;
import megalodonte.base.state.ReadableState;
import megalodonte.base.theme.ThemeInterface;
import megalodonte.base.theme.ThemeManager;

import java.util.function.Consumer;

/**
 * Abstract base for reactive, theme-aware component properties. Handles:
 * <ul>
 *   <li>State binding via {@link #bind}</li>
 *   <li>Automatic theme re-application when {@link ThemeManager} changes</li>
 * </ul>
 * Subclasses implement {@link #applyTheme} to define how the theme maps to
 * node styles.
 * <p>
 * Subscriptions made here are not removed by this class. When the component is
 * created inside a screen's {@code render()} during a development live-reload
 * session, {@code State.subscribe} registers them in the render's
 * {@link megalodonte.base.state.SubscriptionScope}, which is closed when the
 * screen's root is replaced or untracked. Outside that session they live as long as
 * the observed state (for {@link ThemeManager}, the whole application), keeping the
 * node reachable from it.
 */
public abstract class Props implements PropsInterface {

    /**
     * Binds this property set to the node and subscribes to theme changes. Called once
     * by the {@link Component} constructor.
     * <p>
     * Order: {@link #bindStates} first, then the theme subscription, which calls
     * {@link #applyTheme} immediately with the current theme and again on every
     * {@link ThemeManager#setTheme} with a different theme. A {@code null} theme is
     * ignored. Theme callbacks run on the thread that changes the theme; change it on
     * the JavaFX Application Thread.
     *
     * @param node the node owned by the component being created
     */
    final public void apply(Node node) {
        bindStates(node);

        ThemeManager.state().subscribe(theme -> {
            if (theme == null) return;
            applyTheme(node, this, theme);
        });
    }

    /**
     * Override to perform initial state bindings, usually with {@link #bind}. Called
     * once during {@link #apply}, before the theme is applied. Subclasses should call
     * {@code super.bindStates(node)}. Default: does nothing.
     *
     * @param node the node owned by the component being created
     */
    protected void bindStates(Node node) {}

    /**
     * Subscribes a state to a handler. The handler is called immediately with
     * the current value and again on every subsequent change.
     *
     * @param node    the node to style; not used by this implementation, the handler
     *                is expected to capture it
     * @param state   the state to observe; {@code null} means "no binding" and is ignored
     * @param handler called with each new value, on the thread that sets the state
     * @param <T>     value type of the state
     */
    protected <T> void bind(Node node, ReadableState<T> state, Consumer<T> handler) {
        if (state != null) state.subscribe(handler);
    }

    /**
     * Maps the theme onto the node's style. Called immediately by {@link #apply} and
     * again on every theme change, so it must be idempotent: overwrite styles instead of
     * appending to them.
     *
     * @param node  the node to style
     * @param props this property set (the same object as {@code this}), passed so static
     *              helpers can read its fields
     * @param theme the current theme, never {@code null}
     */
    protected abstract void applyTheme(Node node, Props props, ThemeInterface theme);
}
