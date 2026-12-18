package megalodonte.base.route;

/**
 * Immutable properties for a route. Defines the screen dimensions, title,
 * resizability, and optional icon path.
 *
 * <p>
 * Width and height are declared in unscaled units and multiplied by
 * {@link megalodonte.base.scale.ScaleProvider#scale(int)} when the scene or stage is
 * sized: a route declared as 800 x 600 opens as 1200 x 900 when the detected scale
 * factor is 1.5.
 *
 * @param screenWidth         initial screen width (before scaling)
 * @param screenHeight        initial screen height (before scaling)
 * @param name                screen title displayed in the title bar
 * @param screenIsExpandable  whether the user can resize the window
 * @param iconPath            classpath resource path for the window icon, or null
 * @param fullScreen          whether the route occupies the complete display without window chrome
 */
public record RouteProps(int screenWidth, int screenHeight, String name, boolean screenIsExpandable,
                         String iconPath, boolean fullScreen) {
    /**
     * Creates windowed route properties that use the application icon.
     *
     * @param screenWidth        initial width before scaling
     * @param screenHeight       initial height before scaling
     * @param name               window title
     * @param screenIsExpandable whether the user can resize the window
     */
    public RouteProps(int screenWidth, int screenHeight, String name, boolean screenIsExpandable) {
        this(screenWidth, screenHeight, name, screenIsExpandable, null, false);
    }

    /**
     * Creates windowed route properties with a route-specific icon.
     *
     * @param screenWidth        initial width before scaling
     * @param screenHeight       initial height before scaling
     * @param name               window title
     * @param screenIsExpandable whether the user can resize the window
     * @param iconPath           classpath path or URL passed to
     *                           {@link javafx.scene.image.Image#Image(String)}, or
     *                           {@code null} to keep the application icon
     */
    public RouteProps(int screenWidth, int screenHeight, String name, boolean screenIsExpandable,
                      String iconPath) {
        this(screenWidth, screenHeight, name, screenIsExpandable, iconPath, false);
    }

    /**
     * Creates route properties that use the application icon and may request
     * full-screen mode.
     *
     * @param screenWidth        initial width before scaling; used when the window is not
     *                           full screen
     * @param screenHeight       initial height before scaling
     * @param name               window title
     * @param screenIsExpandable whether the user can resize the window
     * @param fullScreen         whether the route occupies the whole display without window chrome
     */
    public RouteProps(int screenWidth, int screenHeight, String name, boolean screenIsExpandable,
                      boolean fullScreen) {
        this(screenWidth, screenHeight, name, screenIsExpandable, null, fullScreen);
    }
}
