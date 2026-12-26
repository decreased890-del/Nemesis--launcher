package git.artdeell.nemesis.ui;

import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.widget.HorizontalScrollView;

import androidx.annotation.NonNull;

/**
 * Nemesis motion foundation: Material 3 emphasized easing plus real spring
 * physics for press / selection feedback, and staggered container entrances.
 *
 * <p>Every interactive surface in the launcher (rail destinations, top pills,
 * dashboard cards, launch split-button) binds {@link #bindPress(View)} so touch
 * feedback feels physical: a quick emphasized scale-down on touch, then a
 * damped-spring settle with a whisper of overshoot on release. Fragment
 * navigation uses the matching {@code @anim/m3_frag_*} resources wired in
 * {@code Tools.swapFragment}.
 */
public final class Motion {

    /** M3 emphasized easing (standard): fast in, long gentle settle. */
    public static final Interpolator EMPHASIZED =
            new PathInterpolator(0.2f, 0f, 0f, 1f);

    /** M3 emphasized decelerate: arrivals and entrances. */
    public static final Interpolator EMPHASIZED_DECELERATE =
            new PathInterpolator(0.05f, 0.7f, 0.1f, 1f);

    /** M3 emphasized accelerate: exits. */
    public static final Interpolator EMPHASIZED_ACCELERATE =
            new PathInterpolator(0.3f, 0f, 0.8f, 0.15f);

    /** Shared spring used for press release and indicator pops. */
    public static final SpringInterpolator SPRING = new SpringInterpolator(6.0, 10.0);

    private Motion() {
    }

    /**
     * Damped harmonic oscillator evaluated as a pure function of fraction, so it
     * can drive {@link ViewPropertyAnimator} exactly like any interpolator:
     * {@code 1 - e^(-ζt) * cos(ωt)} with a gentle overshoot before settling at 1.
     */
    public static final class SpringInterpolator implements Interpolator {
        private final double damping;
        private final double frequency;

        public SpringInterpolator(double damping, double frequency) {
            this.damping = damping;
            this.frequency = frequency;
        }

        @Override
        public float getInterpolation(float t) {
            if (t >= 1f) return 1f;
            if (t <= 0f) return 0f;
            double result = 1.0 - Math.exp(-damping * t) * Math.cos(frequency * t);
            return (float) result;
        }
    }

    /**
     * Physical press feedback: scales down with emphasized easing while the
     * finger is down and springs back (with overshoot) on release/cancel.
     * Returns {@code false} from the touch listener so the view's own click
     * handling (ripples, listeners) is untouched.
     */
    public static void bindPress(@NonNull final View view) {
        bindPress(view, 0.95f);
    }

    public static void bindPress(@NonNull final View view, final float pressedScale) {
        view.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    v.animate().scaleX(pressedScale).scaleY(pressedScale)
                            .setDuration(110).setInterpolator(EMPHASIZED_DECELERATE).start();
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    v.animate().scaleX(1f).scaleY(1f)
                            .setDuration(460).setInterpolator(SPRING).start();
                    break;
                default:
                    break;
            }
            return false;
        });
    }

    /** One-shot spring pop (navigation indicator, avatar arrival, badges). */
    public static void springPop(@NonNull View view) {
        view.setPivotX(view.getWidth() / 2f);
        view.setPivotY(view.getHeight() / 2f);
        view.animate().scaleX(1f).scaleY(1f).alpha(1f)
                .setStartDelay(0).setDuration(520).setInterpolator(SPRING).start();
    }

    /** Prepares a view for {@link #springPop} by starting it shrunk/faded. */
    public static void preparePop(@NonNull View view, float fromScale) {
        view.setPivotX(view.getWidth() / 2f);
        view.setPivotY(view.getHeight() / 2f);
        view.setScaleX(fromScale);
        view.setScaleY(fromScale);
        view.setAlpha(0f);
    }

    /**
     * Staggered container entrance: each visible child fades and rises into
     * place with the emphasized-decelerate curve, {@code stepMs} apart. This is
     * the shared-axis feel used by the dashboard and the shell chrome.
     */
    public static void staggerIn(@NonNull ViewGroup parent, long stepMs) {
        float rise = 26f * parent.getResources().getDisplayMetrics().density;
        int step = 0;
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            if (child.getVisibility() == View.GONE) continue;
            child.setAlpha(0f);
            child.setTranslationY(rise);
            child.animate().alpha(1f).translationY(0f)
                    .setStartDelay(stepMs * step)
                    .setDuration(360).setInterpolator(EMPHASIZED_DECELERATE).start();
            step++;
        }
    }

    /** Smoothly centers {@code target} inside a horizontal scroll container. */
    public static void centerInHorizontalScroll(@NonNull final HorizontalScrollView scroll,
                                                @NonNull final View target) {
        scroll.post(() -> {
            int viewport = scroll.getWidth();
            if (viewport <= 0) return;
            int targetCenter = target.getLeft() + target.getWidth() / 2;
            int dest = Math.max(0, targetCenter - viewport / 2);
            scroll.smoothScrollTo(dest, 0);
        });
    }
}
