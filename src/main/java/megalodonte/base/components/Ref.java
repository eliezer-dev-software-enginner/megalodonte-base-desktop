package megalodonte.base.components;

/**
 * A mutable reference holder for components. Analogous to React's {@code useRef} —
 * allows a parent to access a child component after render.
 * <p>
 * Bind it with {@link Component#ref(Ref)} while building the tree in
 * {@code render()}. Unlike Android, where the reference exposes only the declarative
 * component, on desktop the held component gives direct access to its JavaFX node
 * through {@link ComponentInterface#getJavaFxNode()}. Not thread-safe: read and write
 * it on the JavaFX Application Thread.
 *
 * @param <T> the type of component held
 */
public class Ref<T> implements megalodonte.contracts.RefContract<T> {
    private T current;

    /** Creates an empty reference; {@link #current()} returns {@code null} until bound. */
    public Ref() {
    }

    /**
     * Creates a reference with an initial value, replaced when a component is bound.
     *
     * @param initial value returned by {@link #current()} before binding; may be {@code null}
     */
    public Ref(T initial) {
        this.current = initial;
    }

    /**
     * Returns the held value.
     *
     * @return the component bound last, the initial value, or {@code null}
     */
    @Override
    public T current() {
        return current;
    }

    /**
     * Replaces the held value; called by {@link Component#ref(Ref)}. Each render binds
     * the newly created component, so after a re-render (navigation back to the screen,
     * {@code Context.updateView} or a live reload) the reference points to the new
     * instance, not to the one that was on screen before.
     *
     * @param component new value; may be {@code null}
     */
    @Override
    public void setCurrent(T component) {
        this.current = component;
    }
}
