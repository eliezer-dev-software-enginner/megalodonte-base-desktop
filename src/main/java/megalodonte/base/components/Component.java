package megalodonte.base.components;

import javafx.scene.Node;

/**
 * Base class for all UI components. Wraps a JavaFX {@link Node} and provides
 * a React-inspired API for building component trees.
 * <p>
 * Subclasses override {@link #getJavaFxNode()} to return the underlying node.
 * Use {@link #CreateFromJavaFxNode} to wrap an existing node as a component.
 * <p>
 * Unlike the Android counterpart, which is a plain description later turned into
 * views by a bridge, a desktop component creates its JavaFX node eagerly in the
 * constructor; the node is attached to a scene only when its tree is used as (or
 * inside) a scene root. Create components on the JavaFX Application Thread.
 */
public abstract class Component implements ComponentInterface<Component>, megalodonte.contracts.ComponentContract<Component> {
    /** The underlying JavaFX node. */
    protected final Node node;
    /** Optional properties applied to this component. */
    public PropsInterface props;

    /**
     * Creates a component wrapping the given node, without props.
     *
     * @param node the JavaFX node to wrap
     */
    protected Component(Node node) {
        this.node = node;
    }

    /**
     * Creates a component wrapping the given node and applies the given props.
     * The props are applied immediately, inside this constructor: a subclass's own
     * fields are not initialized yet at that point, so props must only touch the node.
     *
     * @param node  the JavaFX node to wrap
     * @param props the properties to apply; {@code null} means none
     */
    protected Component(Node node, PropsInterface props) {
        this.node = node;
        setProps(node, props);
    }

    /**
     * Stores and applies the props once, subscribing them to their states and to the
     * theme (see {@link Props#apply}).
     *
     * @param node  node that receives the props
     * @param props props to apply; ignored when {@code null}, leaving {@link #props} unset
     */
    private void setProps(Node node, PropsInterface props) {
        if(props != null){
            this.props = props;
            this.props.apply(node);
        }
    }

    /**
     * Returns the node given to the constructor.
     *
     * @return the wrapped JavaFX node
     */
    @Override
    public Node getJavaFxNode() {
        return node;
    }

    /**
     * Wraps another node in a new plain component; this component is not changed.
     *
     * @param newNode the node to wrap
     * @return a new component around {@code newNode}
     * @throws IllegalArgumentException if {@code newNode} is {@code null}
     */
    @Override
    public Component fromJavaFxNode(Node newNode) {
        return CreateFromJavaFxNode(newNode);
    }

    /**
     * Factory method to create a wrapper {@link Component} around an existing JavaFX Node.
     *
     * @param node the JavaFX node to wrap (must not be null)
     * @return a new component wrapping the given node
     * @throws IllegalArgumentException if node is null
     */
    public static Component CreateFromJavaFxNode(Node node) {
        if (node == null) {
            throw new IllegalArgumentException("Node can not be null");
        }

        // Wrapper component for an existing JavaFX Node
        return new Component(node) {
            /**
             * Returns the wrapped node.
             *
             * @return the node given to {@code CreateFromJavaFxNode}
             */
            @Override
            public Node getJavaFxNode() {
                return node; // Returns the original node
            }

            /**
             * Wraps another node in a new plain component.
             *
             * @param newNode the node to wrap
             * @return a new wrapper around {@code newNode}
             */
            @Override
            public Component fromJavaFxNode(Node newNode) {
                return CreateFromJavaFxNode(newNode); // Delegates to the static method
            }
        };
    }

    /**
     * Binds this component to a {@link Ref}, making it accessible from
     * the parent scope. The reference is assigned while the tree is built in
     * {@code render()}, so it is set before {@code onMount()} runs.
     *
     * @param ref the reference to bind to
     * @param <T> component type expected by the reference
     * @return this component for chaining
     */
    @SuppressWarnings("unchecked")
    public <T extends Component> Component ref(Ref<T> ref) {
        return ref((megalodonte.contracts.RefContract<T>) ref);
    }

    /**
     * Stores this component in a platform-neutral reference. The cast to {@code T} is
     * unchecked: binding a reference of the wrong component type fails later, when the
     * holder's value is read as {@code T}.
     *
     * @param ref the reference that receives this component
     * @param <T> component type expected by the reference
     * @return this component for chaining
     */
    @Override
    @SuppressWarnings("unchecked")
    public <T extends Component> Component ref(megalodonte.contracts.RefContract<T> ref) {
        ref.setCurrent((T) this);
        return this;
    }

    /**
     * Functional interface for screen enter/exit transition animations.
     * Implementations return a {@link javafx.animation.Animation} that will
     * be played on the component.
     */
    public interface Transition {
        /**
         * Creates the transition animation.
         *
         * @param c        the component to animate
         * @param entering true if the component is entering, false if exiting
         * @return the animation to play
         */
        javafx.animation.Animation play(Component c, boolean entering);
    }

}
