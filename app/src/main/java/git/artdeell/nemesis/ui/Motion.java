package git.artdeell.nemesis.ui;

import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.Interpolator;
import android.widget.HorizontalScrollView;
import android.widget.ScrollView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.WeakHashMap;

/**
 * Material 3D motion foundation.
 *
 * <p>Every surface of the launcher moves with the same physical language:
 * <ul>
 *   <li><b>Springs, not curves.</b> {@link #SPRING}, {@link #SPRING_SOFT} and
 *       {@link #SPRING_BOUNCY} are real damped-harmonic-oscillator responses
 *       (x(t) = 1 - e^(-z w t) (cos(wd t) + z w / wd sin(wd t))), so a surface
 *       settles the way a weighted object does instead of easing out on a bezier.</li>
 *   <li><b>Depth.</b> {@link #press3D(View)} raises a view on touch: it leans towards
 *       the finger around a real perspective camera, compresses slightly and springs
 *       back on release, which reads as physical material rather than a fade.</li>
 *   <li><b>Choreography.</b> {@link #cascadeIn(View, int[], int, int)} enters a screen
 *       in a staggered wave, {@link #pop(View)} acknowledges a selection, and
 *       {@link #smoothScrollTo(ScrollView, int)} glides the content into place.</li>
 * </ul>
 *
 * <p>Everything here is allocation-light and safe to call from click handlers; views
 * keep their own animations so repeated taps simply re-target the running springs.
 */
public final class Motion {
    /** Snappy feedback for a press. */
    public static final int DURATION_QUICK = 150;
    /** Standard surface transition. */
    public static final int DURATION_STANDARD = 240;
    /** Longer entrance / emphasis move. */
    public static final int DURATION_EMPHASIS = 420;

    /** Under-damped: a short, springy overshoot. */
    public static final Interpolator SPRING = spring(0.62f, 9.5f);
    /** Critically damped: no overshoot, used for large surfaces. */
    public static final Interpolator SPRING_SOFT = spring(0.9f, 7.5f);
    /** Playful: visible bounce, used for selection pops. */
    public static final Interpolator SPRING_BOUNCY = spring(0.38f, 10.5f);
    /** Fast settle for press-in. */
    public static final Interpolator SPRING_QUICK = spring(0.85f, 13f);

    /** Perspective distance used for the 3D lean (in dp). */
    private static final float CAMERA_DISTANCE_DP = 12000f;
    /** How far a surface travels towards the viewer while pressed (in dp). */
    private static final float PRESS_SCALE = 0.958f;

    /** Resting elevation of every view we have lifted, so repeated presses never drift. */
    private static final WeakHashMap<View, Float> REST_ELEVATION = new WeakHashMap<>();

    private Motion() {}

    /**
     * Damped harmonic oscillator step response, sampled over a normalised timeline.
     *
     * @param damping   damping ratio (1 = critically damped, &lt;1 overshoots)
     * @param frequency angular frequency; higher values settle faster
     * @return an interpolator whose value reaches exactly 1 at the end of the animation
     */
    @NonNull
    public static Interpolator spring(final float damping, final float frequency) {
        return new Interpolator() {
            @Override
            public float getInterpolation(float t) {
                if (t <= 0f) return 0f;
                if (t >= 1f) return 1f;
                float z = Math.max(0.05f, damping);
                float w = Math.max(0.5f, frequency);
                float wd = w * (float) Math.sqrt(Math.max(0f, 1f - z * z));
                float decay = (float) Math.exp(-z * w * t);
                if (wd < 0.001f) return 1f - decay * (1f + w * t);
                return 1f - decay * (float) (Math.cos(wd * t) + (z * w / wd) * Math.sin(wd * t));
            }
        };
    }

    /** Sets the perspective camera so rotations read as depth instead of skew. */
    public static void prepare3D(@NonNull View view) {
        float density = view.getResources().getDisplayMetrics().density;
        view.setCameraDistance(CAMERA_DISTANCE_DP * density);
    }

    /**
     * Attaches the shared Material 3D press behaviour: the surface lifts towards the
     * finger, leans towards the touch point and springs back on release, cancel or drag.
     *
     * <p>The listener consumes the gesture and forwards taps through
     * {@link View#performClick()} / {@link View#performLongClick()}, so bind the click
     * listener before (or after, it is read lazily) calling this method.
     */
    public static void press3D(@NonNull final View view) {
        press3D(view, 5.5f);
    }

    /**
     * @param maxTilt maximum rotation in degrees applied around the touch point
     */
    public static void press3D(@NonNull final View view, final float maxTilt) {
        prepare3D(view);
        final int touchSlop = ViewConfiguration.get(view.getContext()).getScaledTouchSlop();
        view.setOnTouchListener(new View.OnTouchListener() {
            private float downX;
            private float downY;
            private boolean dragging;
            private boolean longPressed;
            private final Runnable longPress = new Runnable() {
                @Override
                public void run() {
                    longPressed = true;
                    view.performLongClick();
                }
            };

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = event.getX();
                        downY = event.getY();
                        dragging = false;
                        longPressed = false;
                        v.removeCallbacks(longPress);
                        v.postDelayed(longPress, ViewConfiguration.getLongPressTimeout());
                        lean(v, event, maxTilt, true);
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if (Math.abs(event.getX() - downX) > touchSlop
                                || Math.abs(event.getY() - downY) > touchSlop) {
                            if (!dragging) {
                                dragging = true;
                                v.removeCallbacks(longPress);
                                release(v);
                            }
                        } else {
                            lean(v, event, maxTilt, false);
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        v.removeCallbacks(longPress);
                        if (!dragging && !longPressed) v.performClick();
                        release(v);
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        v.removeCallbacks(longPress);
                        release(v);
                        return true;
                    default:
                        return true;
                }
            }
        });
    }

    /** Leans a surface towards the finger. */
    private static void lean(@NonNull View view, @NonNull MotionEvent event, float maxTilt,
                             boolean enter) {
        float w = Math.max(1f, view.getWidth());
        float h = Math.max(1f, view.getHeight());
        // -1..1 from the centre of the surface; the surface tips towards the touch point.
        float nx = (event.getX() / w) * 2f - 1f;
        float ny = (event.getY() / h) * 2f - 1f;
        float tilt = enter ? maxTilt * 0.55f : maxTilt;
        if (!REST_ELEVATION.containsKey(view)) REST_ELEVATION.put(view, view.getElevation());
        float lift = 2.5f * view.getResources().getDisplayMetrics().density;
        view.animate()
                .scaleX(PRESS_SCALE)
                .scaleY(PRESS_SCALE)
                .rotationX(-ny * tilt)
                .rotationY(nx * tilt)
                .translationZ(lift)
                .setDuration(enter ? DURATION_QUICK : 120)
                .setInterpolator(SPRING_QUICK)
                .start();
    }

    /** Springs the surface back to rest. */
    private static void release(@NonNull View view) {
        Float rest = REST_ELEVATION.get(view);
        view.animate()
                .scaleX(1f)
                .scaleY(1f)
                .rotationX(0f)
                .rotationY(0f)
                .translationZ(rest != null ? rest : 0f)
                .setDuration(DURATION_STANDARD)
                .setInterpolator(SPRING)
                .start();
    }

    /** Staggered Material entrance for a fixed set of view ids. */
    public static void cascadeIn(@Nullable View root, @NonNull int[] ids, int startDelay,
                                 int stepDelay) {
        if (root == null) return;
        for (int i = 0; i < ids.length; i++) {
            View view = root.findViewById(ids[i]);
            if (view == null) continue;
            view.setAlpha(0f);
            view.setTranslationY(dp(view, 22f));
            view.setScaleX(0.982f);
            view.setScaleY(0.982f);
            view.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setStartDelay(startDelay + (long) i * stepDelay)
                    .setDuration(DURATION_EMPHASIS)
                    .setInterpolator(SPRING_SOFT)
                    .start();
        }
    }

    /** Single surface entrance. */
    public static void enter(@Nullable View view, int delay, float offsetDp) {
        if (view == null) return;
        view.setAlpha(0f);
        view.setTranslationY(dp(view, offsetDp));
        view.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(delay)
                .setDuration(DURATION_EMPHASIS)
                .setInterpolator(SPRING_SOFT)
                .start();
    }

    /** Acknowledges a selection with a quick physical pop. */
    public static void pop(@Nullable View view) {
        if (view == null) return;
        prepare3D(view);
        view.animate().cancel();
        view.setScaleX(0.88f);
        view.setScaleY(0.88f);
        view.animate()
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(DURATION_EMPHASIS)
                .setInterpolator(SPRING_BOUNCY)
                .start();
    }

    /** Reveals chrome (a dock, a bar) by sliding it up out of the edge with a spring. */
    public static void slideInFromBottom(@Nullable View view, float offsetDp, int delay) {
        if (view == null) return;
        view.setAlpha(0f);
        view.setTranslationY(dp(view, offsetDp));
        view.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(delay)
                .setDuration(DURATION_EMPHASIS)
                .setInterpolator(SPRING_SOFT)
                .start();
    }

    /** Hides chrome by sliding it back out of the edge. */
    public static void slideOutToBottom(@Nullable View view, float offsetDp) {
        if (view == null) return;
        view.animate()
                .alpha(0f)
                .translationY(dp(view, offsetDp))
                .setDuration(DURATION_STANDARD)
                .setInterpolator(SPRING_SOFT)
                .start();
    }

    /** Glides a scroll view to a position with spring physics instead of a linear fling. */
    public static void smoothScrollTo(@NonNull final ScrollView scrollView, final int targetY) {
        final int startY = scrollView.getScrollY();
        final int delta = targetY - startY;
        if (delta == 0) return;
        final long startTime = System.currentTimeMillis();
        final Interpolator spring = SPRING_SOFT;
        scrollView.post(new Runnable() {
            @Override
            public void run() {
                long elapsed = System.currentTimeMillis() - startTime;
                float t = Math.min(1f, elapsed / (float) DURATION_EMPHASIS);
                scrollView.scrollTo(0, startY + Math.round(delta * spring.getInterpolation(t)));
                if (t < 1f) scrollView.post(this);
            }
        });
    }

    /** Bounces the edges of a horizontal strip when it is dragged past its end. */
    public static void overscrollBounce(@Nullable final HorizontalScrollView view) {
        if (view == null) return;
        view.post(new Runnable() {
            @Override
            public void run() {
                view.animate()
                        .translationX(dp(view, 2f))
                        .setDuration(90)
                        .withEndAction(new Runnable() {
                            @Override
                            public void run() {
                                view.animate()
                                        .translationX(0f)
                                        .setDuration(DURATION_STANDARD)
                                        .setInterpolator(SPRING)
                                        .start();
                            }
                        })
                        .start();
            }
        });
    }

    /** Converts dp to px against a view's display metrics. */
    public static float dp(@Nullable View view, float value) {
        if (view == null) return value;
        return value * view.getResources().getDisplayMetrics().density;
    }
}
