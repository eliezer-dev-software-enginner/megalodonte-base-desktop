/**
 * JavaFX desktop base of the Megalodonte framework: application bootstrap and
 * context, screen and route lifecycle, the component/props base classes, async
 * helpers, animations and keyboard shortcuts, plus the development-only live reload
 * and the experimental native window host.
 * <p>
 * {@code java.instrument} is a static (compile-time only) dependency: it is needed
 * only when the live-reload agent is loaded with {@code -javaagent}.
 * {@code megalodonte.application.messaging} is opened to Gson so it can deserialize
 * the protocol records reflectively.
 */
module megalodonte.base.desktop {
    requires static java.instrument;
    requires transitive megalodonte.core;
    requires java.desktop;
    requires transitive javafx.base;
    requires transitive javafx.graphics;
    requires transitive javafx.controls;

    requires org.slf4j;
    requires com.google.gson;
    requires org.fusesource.jansi;
    exports megalodonte.application.messaging;
    opens megalodonte.application.messaging to com.google.gson;

    exports megalodonte.application;
    exports megalodonte.application.reload;
    exports megalodonte.base;
    exports megalodonte.base.async;
    exports megalodonte.base.components;
    exports megalodonte.base.route;
    exports megalodonte.base.route.v2;
    exports megalodonte.platform.javafx;
    exports megalodonte.base.v2;
    exports megalodonte.utils;
}
