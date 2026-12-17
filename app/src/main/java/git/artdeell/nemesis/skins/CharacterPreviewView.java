package git.artdeell.nemesis.skins;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.Nullable;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The player's figure, worn skin and cape on, turning on the spot.
 *
 * <p>A finger dragged sideways turns it; a fling keeps it turning and lets it run down; left
 * alone it turns slowly by itself, so the cape and the back of the skin are never out of sight.
 * Each frame is drawn on a worker thread (the renderer is a software one) and the newest frame
 * is what the view shows, so turning stays smooth while the device is busy.</p>
 */
public final class CharacterPreviewView extends View {

    /** The turn a full width of the view gives, in radians: a long drag is a full turn. */
    private static final float DRAG_TURN = 3.4f;
    /** How fast the figure turns when nothing touches it, in radians per second. */
    private static final float IDLE_TURN = 0.45f;
    /** After this long without a touch the figure turns on its own again. */
    private static final long IDLE_DELAY_MS = 2600L;
    /** The tallest the figure is rendered, in pixels: enough for the detail, little enough to be
     *  quick on a slow phone. */
    private static final int MAX_RENDER_HEIGHT_DP = 240;

    private final Paint mPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final RectF mDestination = new RectF();
    private final ExecutorService mRenderer = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "character-preview");
        thread.setDaemon(true);
        return thread;
    });
    /** Counts the frames asked for: an answer that is not the newest is dropped. */
    private final AtomicInteger mWanted = new AtomicInteger();

    private Bitmap mSkin;
    private Bitmap mCape;
    private Bitmap mFrame;
    private float mYaw = 0.62f;
    private float mFling;
    private long mIdleSince;
    private boolean mTouching;
    private float mLastX;
    private long mLastMove;
    private boolean mRendering;

    public CharacterPreviewView(Context context) {
        super(context);
    }

    public CharacterPreviewView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    public CharacterPreviewView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    /** Shows another figure. Pass null for the cape to show the skin alone. */
    public void setCharacter(@Nullable Bitmap skin, @Nullable Bitmap cape) {
        mSkin = skin;
        mCape = cape;
        mFrame = null;
        mWanted.incrementAndGet();
        requestFrame();
        invalidate();
    }

    /** Turns the figure back to its first view. */
    public void resetTurn() {
        mYaw = 0.62f;
        mFling = 0f;
        requestFrame();
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        requestFrame();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        Bitmap frame = mFrame;
        if (frame == null || frame.isRecycled()) return;
        float viewRatio = (float) getWidth() / Math.max(1, getHeight());
        float frameRatio = (float) frame.getWidth() / Math.max(1, frame.getHeight());
        int width = getWidth();
        int height = getHeight();
        if (viewRatio > frameRatio) {
            width = Math.round(height * frameRatio);
        } else {
            height = Math.round(width / frameRatio);
        }
        float left = (getWidth() - width) / 2f;
        float top = (getHeight() - height) / 2f;
        mDestination.set(left, top, left + width, top + height);
        canvas.drawBitmap(frame, null, mDestination, mPaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mTouching = true;
                mFling = 0f;
                mLastX = event.getX();
                mLastMove = event.getEventTime();
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_MOVE: {
                if (!mTouching) return true;
                float x = event.getX();
                float dx = x - mLastX;
                long now = event.getEventTime();
                long step = Math.max(1L, now - mLastMove);
                if (Math.abs(dx) > 0.5f && getWidth() > 0) {
                    mYaw += dx / getWidth() * DRAG_TURN;
                    mFling = (dx / getWidth() * DRAG_TURN) * (1000f / step);
                    mLastX = x;
                    mLastMove = now;
                    requestFrame();
                    invalidate();
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                mTouching = false;
                mFling = event.getActionMasked() == MotionEvent.ACTION_UP ? mFling : 0f;
                mIdleSince = System.currentTimeMillis() + IDLE_DELAY_MS;
                scheduleIdle();
                return true;
            default:
                return true;
        }
    }

    /** Draws the figure's current turn, unless a newer one is already being drawn. */
    private void requestFrame() {
        final Bitmap skin = mSkin;
        if (skin == null || skin.isRecycled() || getWidth() <= 0 || getHeight() <= 0) return;
        final Bitmap cape = mCape;
        final float yaw = mYaw;
        final int height = Math.max(96, Math.min(getHeight(), dp(MAX_RENDER_HEIGHT_DP)));
        final int wanted = mWanted.incrementAndGet();
        if (mRendering) return;
        mRendering = true;
        mRenderer.execute(() -> {
            Bitmap drawn = null;
            try {
                drawn = SkinRenderer3D.render(skin, cape, height, yaw);
            } catch (Throwable ignored) {
                // A frame that could not be drawn is skipped: the next one comes right after it.
            }
            final Bitmap frame = drawn;
            final boolean stale = wanted != mWanted.get();
            post(() -> {
                mRendering = false;
                if (!stale && frame != null) {
                    Bitmap old = mFrame;
                    mFrame = frame;
                    if (old != null && old != frame) old.recycle();
                    invalidate();
                } else if (frame != null) {
                    frame.recycle();
                }
                // Something turned while this frame was being drawn: draw that too.
                if (stale) requestFrame();
            });
        });
    }

    /** Turns the figure by itself once the finger has been away for a moment. */
    private void scheduleIdle() {
        postDelayed(() -> {
            if (mTouching || !isAttachedToWindow()) return;
            long now = System.currentTimeMillis();
            if (now >= mIdleSince) {
                float fling = mFling;
                if (Math.abs(fling) > 0.05f) {
                    mYaw += fling / 30f;
                    mFling = fling * 0.94f;
                } else {
                    mFling = 0f;
                    mYaw += IDLE_TURN / 30f;
                }
                requestFrame();
                invalidate();
            }
            scheduleIdle();
        }, 33L);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        mIdleSince = 0L;
        scheduleIdle();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        mWanted.incrementAndGet();
        mRenderer.shutdownNow();
        Bitmap frame = mFrame;
        if (frame != null) frame.recycle();
        mFrame = null;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
