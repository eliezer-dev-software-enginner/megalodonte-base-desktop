package megalodonte.platform.javafx;

import javafx.scene.Scene;
import javafx.stage.Screen;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.EnumSet;
import megalodonte.base.scale.ScaleProvider;
import megalodonte.base.theme.ThemeManager;
import megalodonte.base.theme.ThemePlatform;
import megalodonte.contracts.BackendContract;
import megalodonte.contracts.Capability;

/**
 * Connects the toolkit-neutral {@code megalodonte-core} to JavaFX: declares what this
 * backend supports and installs the JavaFX implementations of the core's platform
 * hooks (display scale detection, font loading and scene font styling).
 */
public final class JavaFxPlatform {
    /** Static utility; not instantiable. */
    private JavaFxPlatform() { }
    /**
     * Describes this backend to code written against the portable contracts, so it can
     * check which features are available before using them.
     *
     * @return a new contract named {@code "javafx"} at
     *         {@link BackendContract#CURRENT_VERSION}, listing every {@link Capability}
     *         the JavaFX components implement (custom fonts, desktop windows, raw JavaFX
     *         nodes and CSS, keyboard shortcuts, among others)
     */
    public static BackendContract contract() {
        return new BackendContract("javafx", BackendContract.CURRENT_VERSION, EnumSet.of(
            Capability.TEXT, Capability.BUTTON, Capability.CONTAINER, Capability.REACTIVE_STATE, Capability.THEME_TOKENS,
            Capability.SPACING, Capability.INPUT, Capability.CHECKBOX, Capability.SWITCH, Capability.SELECT, Capability.DATE_PICKER,
            Capability.IMAGE, Capability.PROGRESS, Capability.ROW, Capability.COLUMN, Capability.STACK, Capability.SCROLL,
            Capability.CARD, Capability.GRID, Capability.TABLE, Capability.MENU, Capability.MODAL,
            Capability.CONDITIONAL_RENDERING, Capability.LIST_RENDERING, Capability.ROUTING, Capability.ASYNC_SCOPE,
            Capability.CUSTOM_FONTS, Capability.DESKTOP_WINDOWS, Capability.JAVAFX_NODE, Capability.JAVAFX_CSS,
            Capability.KEYBOARD_SHORTCUTS));
    }
    /**
     * Installs the JavaFX hooks into the core. Called by
     * {@link megalodonte.application.Bootstrap#dispatch} as its first step, on the
     * JavaFX Application Thread, before any scene is created; calling it again just
     * reinstalls the same hooks and resets the cached scale.
     * <ul>
     *   <li>{@link ScaleProvider} detects the scale from the primary screen's
     *       {@code outputScaleX} (e.g. 1.5 on a display set to 150%). The core clamps the
     *       detected value to 0.5..3.0 and caches it on first use.</li>
     *   <li>{@link ThemePlatform} loads fonts through {@link JavaFxFontLoader} and styles
     *       a scene by adding a base64 {@code data:} stylesheet that sets
     *       {@code -fx-font-family} on {@code .root} to the current theme's font family.
     *       Quotes in the family name are escaped for CSS. The family is read once, when
     *       the scene is styled; later theme changes do not update that stylesheet, and
     *       each call adds another stylesheet to the scene.</li>
     * </ul>
     */
    public static void initialize() {
        ScaleProvider.setDetector(() -> Screen.getPrimary().getOutputScaleX());
        ThemePlatform.install(JavaFxFontLoader::loadAll, target -> {
            if (!(target instanceof Scene scene)) throw new IllegalArgumentException("JavaFX scene required");
            String family = ThemeManager.theme().typography().fontFamily();
            String css = ".root { -fx-font-family: \"" + family.replace("\"", "\\\"") + "\"; }";
            scene.getStylesheets().add("data:text/css;base64," + Base64.getEncoder().encodeToString(css.getBytes(StandardCharsets.UTF_8)));
        });
    }
}
