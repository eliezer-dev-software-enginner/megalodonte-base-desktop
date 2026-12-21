package megalodonte.base.components;

import javafx.scene.Node;

/**
 * Contract for component property sets. Applies styles, bindings, and
 * theme rules to a JavaFX {@link Node}.
 */
public interface PropsInterface {
    /**
     * Applies this property set to the given node. Called once by the
     * {@link Component} constructor, while the component tree is being built
     * (normally on the JavaFX Application Thread, before the node is attached
     * to a scene).
     *
     * @param node the JavaFX node owned by the component being created
     */
    void apply(Node node);
}
