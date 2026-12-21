package megalodonte.application;

import megalodonte.base.components.ComponentInterface;

/**
 * Legacy contract for a renderable view, superseded by
 * {@link megalodonte.base.components.ScreenComponent}, which adds the
 * {@code onMount}/{@code onDestroy} lifecycle. Kept only for source compatibility
 * and scheduled for removal.
 */
@Deprecated(forRemoval = true)
public interface View {
    /**
     * Builds the component tree shown for this view.
     *
     * @return the root component; its JavaFX node must be a {@link javafx.scene.Parent}
     *         to be used as a scene root
     */
    ComponentInterface<?> render();
}