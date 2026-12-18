package megalodonte.base;
import java.awt.Desktop;
import java.net.URI;
import java.util.function.Consumer;

/**
 * Opens a URL in the system's default browser. Each call spawns a new thread
 * to avoid blocking the JavaFX Application Thread.
 * <p>
 * Uses AWT's {@link Desktop}, which initializes the AWT toolkit on first use; the
 * callbacks run on that new (platform) thread, not on the FX thread.
 */
final public class Redirect {

    /**
     * Opens the given URL in the default browser. Logs the error to stderr on failure.
     * Returns immediately; a malformed URL or an unsupported desktop is reported
     * only through that log.
     *
     * @param url the URL to open
     */
    public static void to(String url){
        new Thread(()->{
            try {
                Desktop.getDesktop().browse(new URI(url));
            } catch (Exception e) {
                e.printStackTrace();
            }
        }).start();
    }

    /**
     * Opens the given URL in the default browser, notifying the callback on failure.
     * Returns immediately. The callback runs on the background thread; use
     * {@link UI#runOnUi(Runnable)} inside it to update the UI.
     *
     * @param url              the URL to open
     * @param exceptionCallback called with the exception if the browse fails
     */
    public static void to(String url, Consumer<Exception> exceptionCallback){
        new Thread(()->{
            try {
                Desktop.getDesktop().browse(new URI(url));
            } catch (Exception e) {
                exceptionCallback.accept(e);
            }
        }).start();
    }
}
