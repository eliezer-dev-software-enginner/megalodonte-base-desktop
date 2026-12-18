package megalodonte.base.components;

import javafx.scene.Node;

/**
 * Contract for components that wrap a JavaFX {@link Node}. Provides bidirectional
 * conversion between the component abstraction and the underlying node.
 *
 * @param <T> the concrete component type (self-referencing)
 */
public interface ComponentInterface <T extends ComponentInterface<T>> {
    /**
     * Returns the JavaFX node this component wraps. The node exists as soon as the
     * component is constructed; it is attached to a scene only when its tree becomes
     * a scene root (or a child of one).
     *
     * @return the JavaFX node, never {@code null} for framework components
     */
    Node getJavaFxNode();

    /**
     * Creates a new component wrapping the given node. Used to bring a node built
     * directly with JavaFX back into the component API; the node is not copied.
     *
     * @param node the JavaFX node to wrap
     * @return a new component wrapping the node
     */
    T fromJavaFxNode(Node node);
}
