package megalodonte.base;

import javafx.animation.Animation;
import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.ParallelTransition;
import javafx.animation.ScaleTransition;
import javafx.animation.SequentialTransition;
import javafx.animation.TranslateTransition;
import javafx.scene.Node;
import javafx.util.Duration;
import megalodonte.base.components.Component;

/**
 * Pre-built animation utilities for components. Provides common transitions
 * (fade, slide, scale, bounce, shake, etc.) that can be composed with
 * {@link Component.Transition} for screen enter/exit animations.
 * <p>
 * Every method only builds the animation: nothing moves until the caller calls
 * {@code play()} on the result (on the JavaFX Application Thread). Unless stated
 * otherwise, transitions use JavaFX's default {@link Interpolator#EASE_BOTH} (slow
 * start, slow end). The {@code from} values are applied when the animation starts, not
 * when it is created, so an entering node is fully visible until then; set its opacity
 * to 0 first if it must not flash. Translation and scale are relative to the node's
 * layout position and size and are not reset afterwards: an exit animation leaves the
 * node transparent and/or displaced. Distances are in pixels.
 * <p>
 * Methods that take {@code (Component c, boolean entering)} match
 * {@link Component.Transition} and can be passed as method references, e.g.
 * {@code withTransition(Animations::fadeScale)}.
 */
public class Animations {

    /**
     * Rotates a raw JavaFX node between two angles around its center.
     *
     * @param node      node to rotate
     * @param fromAngle start angle in degrees, applied when the animation starts
     * @param toAngle   end angle in degrees; positive values turn clockwise
     * @param duration  total duration
     * @return the rotation, not yet played
     */
    public static Animation rotate(Node node, double fromAngle, double toAngle, Duration duration) {
        javafx.animation.RotateTransition rt = new javafx.animation.RotateTransition(duration, node);
        rt.setFromAngle(fromAngle);
        rt.setToAngle(toAngle);
        return rt;
    }

    /**
     * Spins a raw JavaFX node once clockwise (0 to 360 degrees) in 500 ms. Because 360
     * equals 0, the node ends where it started, so the animation can be replayed.
     *
     * @param node node to spin
     * @return the rotation, not yet played
     */
    public static Animation rotate360(Node node) {
        return rotate(node, 0, 360, Duration.millis(500));
    }
    /**
     * Free rotation between two angles. Useful for refresh icons, toggles, expand/collapse arrows.
     * For a toggle arrow, animate 0 to 180 to open and 180 to 0 to close.
     *
     * @param c         component whose node is rotated around its center
     * @param fromAngle start angle in degrees
     * @param toAngle   end angle in degrees; positive values turn clockwise
     * @param duration  total duration
     * @return the rotation, not yet played
     */
    public static Animation rotate(Component c, double fromAngle, double toAngle, Duration duration) {
        javafx.animation.RotateTransition rt = new javafx.animation.RotateTransition(duration, c.getJavaFxNode());
        rt.setFromAngle(fromAngle);
        rt.setToAngle(toAngle);
        return rt;
    }

    /**
     * Full 360-degree spin. Good for "refresh"/loading icon on click.
     * Takes 500 ms and ends at the original orientation.
     *
     * @param c component to spin
     * @return the rotation, not yet played
     */
    public static Animation rotate360(Component c) {
        return rotate(c, 0, 360, Duration.millis(500));
    }
    /**
     * Fade combined with a short horizontal slide, without delay. See
     * {@link #fadeSlide(Component, boolean, Duration)}.
     *
     * @param c        component to animate
     * @param entering {@code true} to appear, {@code false} to disappear
     * @return the animation, not yet played
     */
    public static Animation fadeSlide(Component c, boolean entering) {
        return fadeSlide(c, entering, Duration.ZERO);
    }

    /**
     * Fade combined with a 20 px horizontal slide, both lasting 200 ms. Entering, the node
     * comes from 20 px to the right while going from transparent to opaque; leaving, it
     * moves 20 px to the right while fading out.
     *
     * @param c        component to animate
     * @param entering {@code true} to appear, {@code false} to disappear
     * @param delay    wait before starting
     * @return the parallel animation, not yet played
     */
    public static Animation fadeSlide(Component c, boolean entering, Duration delay) {
        FadeTransition ft = new FadeTransition(Duration.millis(200), c.getJavaFxNode());
        TranslateTransition tt = new TranslateTransition(Duration.millis(200), c.getJavaFxNode());

        if (entering) {
            ft.setFromValue(0); ft.setToValue(1);
            tt.setFromX(20);    tt.setToX(0);
        } else {
            ft.setFromValue(1); ft.setToValue(0);
            tt.setFromX(0);     tt.setToX(20);
        }

        var p = new ParallelTransition(ft, tt);
        p.setDelay(delay);
        return p;
    }

    /**
     * Pure fade without displacement. Good for neutral content swaps (text, icon).
     * Lasts 180 ms, without delay.
     *
     * @param c        component to animate
     * @param entering {@code true} for opacity 0 to 1, {@code false} for 1 to 0
     * @return the fade, not yet played
     */
    public static Animation fade(Component c, boolean entering) {
        return fade(c, entering, Duration.ZERO);
    }

    /**
     * Pure 180 ms fade after a delay. Useful to stagger several items, e.g. a delay of
     * {@code index * 40 ms} fades a list in one item after another.
     *
     * @param c        component to animate
     * @param entering {@code true} for opacity 0 to 1, {@code false} for 1 to 0
     * @param delay    wait before starting
     * @return the fade, not yet played
     */
    public static Animation fade(Component c, boolean entering, Duration delay) {
        FadeTransition ft = new FadeTransition(Duration.millis(180), c.getJavaFxNode());
        if (entering) {
            ft.setFromValue(0);
            ft.setToValue(1);
        } else {
            ft.setFromValue(1);
            ft.setToValue(0);
        }
        ft.setDelay(delay);
        return ft;
    }

    /**
     * Slides from/to above — useful for dropdowns, menus, notifications.
     * Without delay; see {@link #fadeSlideDown(Component, boolean, Duration)}.
     *
     * @param c        component to animate
     * @param entering {@code true} to appear, {@code false} to disappear
     * @return the animation, not yet played
     */
    public static Animation fadeSlideDown(Component c, boolean entering) {
        return fadeSlideDown(c, entering, Duration.ZERO);
    }

    /**
     * Fade plus a 15 px vertical slide, both 200 ms. Entering, the node drops from 15 px
     * above its place into position; leaving, it rises 15 px while fading out.
     *
     * @param c        component to animate
     * @param entering {@code true} to appear, {@code false} to disappear
     * @param delay    wait before starting
     * @return the parallel animation, not yet played
     */
    public static Animation fadeSlideDown(Component c, boolean entering, Duration delay) {
        FadeTransition ft = new FadeTransition(Duration.millis(200), c.getJavaFxNode());
        TranslateTransition tt = new TranslateTransition(Duration.millis(200), c.getJavaFxNode());

        if (entering) {
            ft.setFromValue(0); ft.setToValue(1);
            tt.setFromY(-15);   tt.setToY(0);
        } else {
            ft.setFromValue(1); ft.setToValue(0);
            tt.setFromY(0);     tt.setToY(-15);
        }

        var p = new ParallelTransition(ft, tt);
        p.setDelay(delay);
        return p;
    }

    /**
     * Slides from/to below — useful for toasts/popups rising from the bottom of the screen.
     * Without delay; see {@link #fadeSlideUp(Component, boolean, Duration)}.
     *
     * @param c        component to animate
     * @param entering {@code true} to appear, {@code false} to disappear
     * @return the animation, not yet played
     */
    public static Animation fadeSlideUp(Component c, boolean entering) {
        return fadeSlideUp(c, entering, Duration.ZERO);
    }

    /**
     * Fade plus a 15 px vertical slide, both 200 ms. Entering, the node rises from 15 px
     * below its place; leaving, it sinks 15 px while fading out.
     *
     * @param c        component to animate
     * @param entering {@code true} to appear, {@code false} to disappear
     * @param delay    wait before starting
     * @return the parallel animation, not yet played
     */
    public static Animation fadeSlideUp(Component c, boolean entering, Duration delay) {
        FadeTransition ft = new FadeTransition(Duration.millis(200), c.getJavaFxNode());
        TranslateTransition tt = new TranslateTransition(Duration.millis(200), c.getJavaFxNode());

        if (entering) {
            ft.setFromValue(0); ft.setToValue(1);
            tt.setFromY(15);    tt.setToY(0);
        } else {
            ft.setFromValue(1); ft.setToValue(0);
            tt.setFromY(0);     tt.setToY(15);
        }

        var p = new ParallelTransition(ft, tt);
        p.setDelay(delay);
        return p;
    }

    /**
     * Smooth scale up/down from center, combined with fade. Good for modals/cards.
     * Lasts 180 ms, without delay.
     *
     * @param c        component to animate
     * @param entering {@code true} to appear, {@code false} to disappear
     * @return the animation, not yet played
     */
    public static Animation fadeScale(Component c, boolean entering) {
        return fadeScale(c, entering, Duration.millis(180), Duration.ZERO);
    }

    /**
     * Fade plus scale with a custom duration and no delay.
     *
     * @param c        component to animate
     * @param entering {@code true} to appear, {@code false} to disappear
     * @param duration duration of both the fade and the scale
     * @return the animation, not yet played
     */
    public static Animation fadeScale(Component c, boolean entering, Duration duration) {
        return fadeScale(c, entering, duration, Duration.ZERO);
    }

    /**
     * Fade plus scale around the node's center. Entering, the node grows from 92% to 100%
     * of its size while becoming opaque; leaving, it shrinks to 92% while fading out. The
     * 8% change is small on purpose: noticeable without looking like a zoom.
     *
     * @param c        component to animate
     * @param entering {@code true} to appear, {@code false} to disappear
     * @param duration duration of both the fade and the scale
     * @param delay    wait before starting
     * @return the parallel animation, not yet played
     */
    public static Animation fadeScale(Component c, boolean entering, Duration duration, Duration delay) {
        FadeTransition ft = new FadeTransition(duration, c.getJavaFxNode());
        ScaleTransition st = new ScaleTransition(duration, c.getJavaFxNode());

        if (entering) {
            ft.setFromValue(0);   ft.setToValue(1);
            st.setFromX(0.92);    st.setToX(1.0);
            st.setFromY(0.92);    st.setToY(1.0);
        } else {
            ft.setFromValue(1);   ft.setToValue(0);
            st.setFromX(1.0);     st.setToX(0.92);
            st.setFromY(1.0);     st.setToY(0.92);
        }

        var p = new ParallelTransition(ft, st);
        p.setDelay(delay);
        return p;
    }

    /**
     * Emphatic "pop" — overshoots slightly before settling. Good for drawing attention (badges, alerts).
     * Note: the implementation scales 70% to 100% with the default ease-both curve, so
     * it does not actually overshoot; it is a larger, slightly longer
     * {@link #fadeScale(Component, boolean)}. Without delay.
     *
     * @param c        component to animate
     * @param entering {@code true} to appear, {@code false} to disappear
     * @return the animation, not yet played
     */
    public static Animation pop(Component c, boolean entering) {
        return pop(c, entering, Duration.ZERO);
    }

    /**
     * Fade plus scale between 70% and 100% of the node's size in 220 ms, around its center.
     *
     * @param c        component to animate
     * @param entering {@code true} to grow in, {@code false} to shrink out
     * @param delay    wait before starting
     * @return the parallel animation, not yet played
     */
    public static Animation pop(Component c, boolean entering, Duration delay) {
        ScaleTransition st = new ScaleTransition(Duration.millis(220), c.getJavaFxNode());
        FadeTransition ft = new FadeTransition(Duration.millis(220), c.getJavaFxNode());

        if (entering) {
            st.setFromX(0.7); st.setToX(1.0);
            st.setFromY(0.7); st.setToY(1.0);
            ft.setFromValue(0); ft.setToValue(1);
        } else {
            st.setFromX(1.0); st.setToX(0.7);
            st.setFromY(1.0); st.setToY(0.7);
            ft.setFromValue(1); ft.setToValue(0);
        }

        var p = new ParallelTransition(ft, st);
        p.setDelay(delay);
        return p;
    }

    /**
     * Longer horizontal slide without fade — useful for carousel/wizard screen transitions.
     * Without delay; see {@link #slideHorizontal(Component, boolean, Duration)}.
     *
     * @param c        component to animate
     * @param entering {@code true} to slide in, {@code false} to slide out
     * @return the slide, not yet played
     */
    public static Animation slideHorizontal(Component c, boolean entering) {
        return slideHorizontal(c, entering, Duration.ZERO);
    }

    /**
     * 40 px horizontal slide in 250 ms, without opacity change. Entering comes from the
     * right (+40 to 0); leaving goes to the left (0 to -40), so playing the exit on the old
     * page and the entry on the new one reads as moving forward in a wizard.
     *
     * @param c        component to animate
     * @param entering {@code true} to slide in, {@code false} to slide out
     * @param delay    wait before starting
     * @return the slide, not yet played
     */
    public static Animation slideHorizontal(Component c, boolean entering, Duration delay) {
        TranslateTransition tt = new TranslateTransition(Duration.millis(250), c.getJavaFxNode());
        if (entering) {
            tt.setFromX(40);
            tt.setToX(0);
        } else {
            tt.setFromX(0);
            tt.setToX(-40);
        }
        tt.setDelay(delay);
        return tt;
    }

    /**
     * Horizontal shake — useful for validation errors, wrong passwords, alerts.
     * Without delay.
     *
     * @param c component to shake
     * @return the animation, not yet played
     */
    public static Animation shake(Component c) {
        return shake(c, Duration.ZERO);
    }

    /**
     * Horizontal shake of five 50 ms steps (250 ms in total): 0 to -8, -8 to 8, 8 to -6,
     * -6 to 6, 6 to 0 px. The amplitude decreases so it settles, and it ends at the
     * original position.
     *
     * @param c     component to shake
     * @param delay wait before starting
     * @return the sequence, not yet played
     */
    public static Animation shake(Component c, Duration delay) {
        TranslateTransition t1 = new TranslateTransition(Duration.millis(50), c.getJavaFxNode());
        t1.setFromX(0); t1.setToX(-8);

        TranslateTransition t2 = new TranslateTransition(Duration.millis(50), c.getJavaFxNode());
        t2.setFromX(-8); t2.setToX(8);

        TranslateTransition t3 = new TranslateTransition(Duration.millis(50), c.getJavaFxNode());
        t3.setFromX(8); t3.setToX(-6);

        TranslateTransition t4 = new TranslateTransition(Duration.millis(50), c.getJavaFxNode());
        t4.setFromX(-6); t4.setToX(6);

        TranslateTransition t5 = new TranslateTransition(Duration.millis(50), c.getJavaFxNode());
        t5.setFromX(6); t5.setToX(0);

        var seq = new SequentialTransition(t1, t2, t3, t4, t5);
        seq.setDelay(delay);
        return seq;
    }

    /**
     * Vertical bounce — rises and falls with easing. Good for badges, notifications.
     * Without delay.
     *
     * @param c component to bounce
     * @return the animation, not yet played
     */
    public static Animation bounce(Component c) {
        return bounce(c, Duration.ZERO);
    }

    /**
     * Two decreasing hops: up 15 px and back (200 ms each), then up 6 px and back (150 ms
     * each), 700 ms in total. Each step eases in and out, which gives the slowdown at the
     * top of each hop. Ends at the original position.
     *
     * @param c     component to bounce
     * @param delay wait before starting
     * @return the sequence, not yet played
     */
    public static Animation bounce(Component c, Duration delay) {
        TranslateTransition up = new TranslateTransition(Duration.millis(200), c.getJavaFxNode());
        up.setFromY(0); up.setToY(-15);

        TranslateTransition down = new TranslateTransition(Duration.millis(200), c.getJavaFxNode());
        down.setFromY(-15); down.setToY(0);

        TranslateTransition up2 = new TranslateTransition(Duration.millis(150), c.getJavaFxNode());
        up2.setFromY(0); up2.setToY(-6);

        TranslateTransition down2 = new TranslateTransition(Duration.millis(150), c.getJavaFxNode());
        down2.setFromY(-6); down2.setToY(0);

        var seq = new SequentialTransition(up, down, up2, down2);
        seq.setDelay(delay);
        return seq;
    }

    /**
     * Scale pulse (heartbeat) — grows and returns. Good for action buttons, like icons.
     * Two 150 ms cycles (grow, then shrink back), without delay.
     *
     * @param c component to pulse
     * @return the animation, not yet played
     */
    public static Animation pulse(Component c) {
        return pulse(c, 2, Duration.millis(150), Duration.ZERO);
    }

    /**
     * Scale pulse with a custom number of cycles, 150 ms each, without delay.
     *
     * @param c      component to pulse
     * @param cycles number of half-pulses; use an even number to end at normal size
     * @return the animation, not yet played
     */
    public static Animation pulse(Component c, int cycles) {
        return pulse(c, cycles, Duration.millis(150), Duration.ZERO);
    }

    /**
     * One full pulse (two 150 ms cycles) after a delay.
     *
     * @param c     component to pulse
     * @param delay wait before starting
     * @return the animation, not yet played
     */
    public static Animation pulse(Component c, Duration delay) {
        return pulse(c, 2, Duration.millis(150), delay);
    }

    /**
     * Scale pulse with custom cycles, 150 ms each, after a delay.
     *
     * @param c      component to pulse
     * @param cycles number of half-pulses; use an even number to end at normal size
     * @param delay  wait before starting
     * @return the animation, not yet played
     */
    public static Animation pulse(Component c, int cycles, Duration delay) {
        return pulse(c, cycles, Duration.millis(150), delay);
    }

    /**
     * Scales the node between 100% and 115% with auto-reverse. Each cycle is one direction,
     * so {@code cycles = 2} is one grow-and-return taking {@code 2 * speed} (300 ms with the
     * default 150 ms). An odd count ends enlarged at 115%; {@link Animation#INDEFINITE}
     * pulses until stopped.
     *
     * @param c      component to pulse
     * @param cycles number of half-pulses (grow or shrink)
     * @param speed  duration of each half-pulse
     * @param delay  wait before the first cycle (not repeated between cycles)
     * @return the scale transition, not yet played
     */
    public static Animation pulse(Component c, int cycles, Duration speed, Duration delay) {
        ScaleTransition st = new ScaleTransition(speed, c.getJavaFxNode());
        st.setFromX(1.0); st.setToX(1.15);
        st.setFromY(1.0); st.setToY(1.15);
        st.setAutoReverse(true);
        st.setCycleCount(cycles);
        st.setDelay(delay);
        return st;
    }

    /**
     * Opacity flash — quick blink. Good for urgent alerts, new messages.
     * Without delay.
     *
     * @param c component to flash
     * @return the animation, not yet played
     */
    public static Animation flash(Component c) {
        return flash(c, Duration.ZERO);
    }

    /**
     * Two blinks: opacity 1 to 0 to 1, twice, in four 100 ms steps (400 ms in total).
     * Ends fully opaque.
     *
     * @param c     component to flash
     * @param delay wait before starting
     * @return the sequence, not yet played
     */
    public static Animation flash(Component c, Duration delay) {
        FadeTransition f1 = new FadeTransition(Duration.millis(100), c.getJavaFxNode());
        f1.setFromValue(1.0); f1.setToValue(0.0);

        FadeTransition f2 = new FadeTransition(Duration.millis(100), c.getJavaFxNode());
        f2.setFromValue(0.0); f2.setToValue(1.0);

        FadeTransition f3 = new FadeTransition(Duration.millis(100), c.getJavaFxNode());
        f3.setFromValue(1.0); f3.setToValue(0.0);

        FadeTransition f4 = new FadeTransition(Duration.millis(100), c.getJavaFxNode());
        f4.setFromValue(0.0); f4.setToValue(1.0);

        var seq = new SequentialTransition(f1, f2, f3, f4);
        seq.setDelay(delay);
        return seq;
    }

    /**
     * Wobble — lateral oscillation with fade out. Good for elements being dismissed.
     * Without delay.
     *
     * @param c component to wobble
     * @return the animation, not yet played
     */
    public static Animation wobble(Component c) {
        return wobble(c, Duration.ZERO);
    }

    /**
     * Five 100 ms lateral steps (0, -10, 10, -5, 5, 0 px), then a 400 ms fade-out:
     * 900 ms in total. The node ends invisible (opacity 0) but still in the layout; remove
     * it in {@code setOnFinished}. Each step is wrapped in a one-child
     * {@code ParallelTransition}, which has no visible effect.
     *
     * @param c     component to dismiss
     * @param delay wait before starting
     * @return the sequence, not yet played
     */
    public static Animation wobble(Component c, Duration delay) {
        TranslateTransition t1 = new TranslateTransition(Duration.millis(100), c.getJavaFxNode());
        t1.setFromX(0); t1.setToX(-10);

        TranslateTransition t2 = new TranslateTransition(Duration.millis(100), c.getJavaFxNode());
        t2.setFromX(-10); t2.setToX(10);

        TranslateTransition t3 = new TranslateTransition(Duration.millis(100), c.getJavaFxNode());
        t3.setFromX(10); t3.setToX(-5);

        TranslateTransition t4 = new TranslateTransition(Duration.millis(100), c.getJavaFxNode());
        t4.setFromX(-5); t4.setToX(5);

        TranslateTransition t5 = new TranslateTransition(Duration.millis(100), c.getJavaFxNode());
        t5.setFromX(5); t5.setToX(0);

        FadeTransition fade = new FadeTransition(Duration.millis(400), c.getJavaFxNode());
        fade.setFromValue(1.0); fade.setToValue(0.0);

        var seq = new SequentialTransition(
                new ParallelTransition(t1),
                new ParallelTransition(t2),
                new ParallelTransition(t3),
                new ParallelTransition(t4),
                new ParallelTransition(t5),
                fade
        );
        seq.setDelay(delay);
        return seq;
    }

    /**
     * Slide in from the left — useful for side menus, drawers.
     * Without delay.
     *
     * @param c        component to animate
     * @param entering {@code true} to slide in, {@code false} to slide back out
     * @return the animation, not yet played
     */
    public static Animation slideInLeft(Component c, boolean entering) {
        return slideInLeft(c, entering, Duration.ZERO);
    }

    /**
     * Fade plus a 60 px horizontal slide in 250 ms. Entering, the node comes from 60 px to
     * the left; leaving, it returns 60 px to the left while fading out.
     *
     * @param c        component to animate
     * @param entering {@code true} to slide in, {@code false} to slide back out
     * @param delay    wait before starting
     * @return the parallel animation, not yet played
     */
    public static Animation slideInLeft(Component c, boolean entering, Duration delay) {
        TranslateTransition tt = new TranslateTransition(Duration.millis(250), c.getJavaFxNode());
        FadeTransition ft = new FadeTransition(Duration.millis(250), c.getJavaFxNode());

        if (entering) {
            tt.setFromX(-60); tt.setToX(0);
            ft.setFromValue(0); ft.setToValue(1);
        } else {
            tt.setFromX(0); tt.setToX(-60);
            ft.setFromValue(1); ft.setToValue(0);
        }

        var p = new ParallelTransition(tt, ft);
        p.setDelay(delay);
        return p;
    }

    /**
     * Slide in from the right — useful for detail panels, sidebar.
     * Without delay.
     *
     * @param c        component to animate
     * @param entering {@code true} to slide in, {@code false} to slide back out
     * @return the animation, not yet played
     */
    public static Animation slideInRight(Component c, boolean entering) {
        return slideInRight(c, entering, Duration.ZERO);
    }

    /**
     * Fade plus a 60 px horizontal slide in 250 ms. Entering, the node comes from 60 px to
     * the right; leaving, it returns 60 px to the right while fading out.
     *
     * @param c        component to animate
     * @param entering {@code true} to slide in, {@code false} to slide back out
     * @param delay    wait before starting
     * @return the parallel animation, not yet played
     */
    public static Animation slideInRight(Component c, boolean entering, Duration delay) {
        TranslateTransition tt = new TranslateTransition(Duration.millis(250), c.getJavaFxNode());
        FadeTransition ft = new FadeTransition(Duration.millis(250), c.getJavaFxNode());

        if (entering) {
            tt.setFromX(60); tt.setToX(0);
            ft.setFromValue(0); ft.setToValue(1);
        } else {
            tt.setFromX(0); tt.setToX(60);
            ft.setFromValue(1); ft.setToValue(0);
        }

        var p = new ParallelTransition(tt, ft);
        p.setDelay(delay);
        return p;
    }

    /**
     * Gentle entrance for card grids: fade + slight rise + slight scale, with
     * EASE_OUT easing and longer duration (450ms by default) — designed to not
     * feel like a harsh "pop".
     *
     * @param c        component to animate
     * @param entering {@code true} to appear, {@code false} to disappear
     * @return the animation, not yet played
     */
    public static Animation riseIn(Component c, boolean entering) {
        return riseIn(c, entering, Duration.millis(450));
    }

    /**
     * Gentle entrance with a custom duration and no delay.
     *
     * @param c        component to animate
     * @param entering {@code true} to appear, {@code false} to disappear
     * @param duration duration of the fade, rise and scale
     * @return the animation, not yet played
     */
    public static Animation riseIn(Component c, boolean entering, Duration duration) {
        return riseIn(c, entering, duration, Duration.ZERO);
    }

    /**
     * Fade, 18 px rise and 96% to 100% scale played together with {@link Interpolator#EASE_OUT}
     * (fast start, slow end), so most of the movement happens early and the card settles
     * softly. Leaving reverses the values (sink 18 px, shrink to 96%, fade out), still with
     * ease-out. For a grid, a growing delay per card (e.g. {@code index * 60 ms}) makes
     * cards appear in a wave.
     *
     * @param c        component to animate
     * @param entering {@code true} to appear, {@code false} to disappear
     * @param duration duration of the three parts
     * @param delay    wait before starting
     * @return the parallel animation, not yet played
     */
    public static Animation riseIn(Component c, boolean entering, Duration duration, Duration delay) {
        FadeTransition ft = new FadeTransition(duration, c.getJavaFxNode());
        TranslateTransition tt = new TranslateTransition(duration, c.getJavaFxNode());
        ScaleTransition st = new ScaleTransition(duration, c.getJavaFxNode());

        ft.setInterpolator(Interpolator.EASE_OUT);
        tt.setInterpolator(Interpolator.EASE_OUT);
        st.setInterpolator(Interpolator.EASE_OUT);

        if (entering) {
            ft.setFromValue(0); ft.setToValue(1);
            tt.setFromY(18);    tt.setToY(0);
            st.setFromX(0.96);  st.setToX(1.0);
            st.setFromY(0.96);  st.setToY(1.0);
        } else {
            ft.setFromValue(1); ft.setToValue(0);
            tt.setFromY(0);     tt.setToY(18);
            st.setFromX(1.0);   st.setToX(0.96);
            st.setFromY(1.0);   st.setToY(0.96);
        }

        var p = new ParallelTransition(ft, tt, st);
        p.setDelay(delay);
        return p;
    }
}
