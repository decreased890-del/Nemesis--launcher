package git.artdeell.nemesis.overlay;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.PixelCopy;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.Window;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.IOException;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * One-tap screenshots: grabs the game's rendered surface into a PNG and inserts it into the
 * device gallery (Pictures/Nemesis).
 *
 * <p>Preferred source is the game's own surface (SurfaceView via PixelCopy on API 26+, or
 * TextureView bitmaps), so the launcher's overlay and the Java HUD do not leak into the shot —
 * unless the surface cannot be read, in which case the decor view is drawn to a bitmap and
 * everything visible lands in the file.
 */
public final class ScreenshotSaver {
    public interface Callback {
        void onSaved(String displayPath);
        void onError(String message);
    }

    private static final Executor SAVE_EXECUTOR = Executors.newSingleThreadExecutor();

    private ScreenshotSaver() {}

    /**
     * A screenshot of a window that is not the caller's: the Rust edition's menu is a screen of
     * its own, so the game's window sits behind it and holds the frame to save.
     */
    public static void captureWindowAndSave(@NonNull Activity activity, @NonNull Window window,
                                            @NonNull Callback callback) {
        Handler main = new Handler(Looper.getMainLooper());
        View decor = window.getDecorView();
        int w = Math.max(1, decor.getWidth());
        int h = Math.max(1, decor.getHeight());
        Bitmap candidate = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        AtomicBoolean done = new AtomicBoolean(false);
        try {
            PixelCopy.request(window, new Rect(0, 0, w, h), candidate, result -> {
                if (done.compareAndSet(false, true)) {
                    if (result == PixelCopy.SUCCESS) {
                        saveAsync(activity, candidate, callback, main);
                    } else {
                        candidate.recycle();
                        saveAsync(activity, drawDecor(activity), callback, main);
                    }
                }
            }, main);
        } catch (Throwable t) {
            candidate.recycle();
            saveAsync(activity, drawDecor(activity), callback, main);
        }
    }

    public static void captureAndSave(@NonNull Activity activity, @Nullable View gameSurface, @NonNull Callback callback) {
        Handler main = new Handler(Looper.getMainLooper());
        try {
            Bitmap bitmap = null;
            if (gameSurface instanceof TextureView && ((TextureView) gameSurface).isAvailable()) {
                bitmap = ((TextureView) gameSurface).getBitmap();
            } else if (gameSurface == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                // NativeActivity (Rust Edition): the hierarchy has no surface view, the game
                // renders straight into the window's surface. PixelCopy on the window reads the
                // composited contents, i.e. the real game frame.
                View decor = activity.getWindow().getDecorView();
                int w = Math.max(1, decor.getWidth());
                int h = Math.max(1, decor.getHeight());
                Bitmap candidate = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                AtomicBoolean done = new AtomicBoolean(false);
                try {
                    PixelCopy.request(activity.getWindow(), new Rect(0, 0, w, h), candidate, result -> {
                        if (done.compareAndSet(false, true)) {
                            if (result == PixelCopy.SUCCESS) {
                                saveAsync(activity, candidate, callback, main);
                            } else {
                                candidate.recycle();
                                saveAsync(activity, drawDecor(activity), callback, main);
                            }
                        }
                    }, main);
                } catch (Throwable t) {
                    candidate.recycle();
                    saveAsync(activity, drawDecor(activity), callback, main);
                }
                return;
            } else if (gameSurface instanceof SurfaceView && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                SurfaceView surface = (SurfaceView) gameSurface;
                Bitmap candidate = Bitmap.createBitmap(Math.max(1, surface.getWidth()),
                        Math.max(1, surface.getHeight()), Bitmap.Config.ARGB_8888);
                AtomicBoolean done = new AtomicBoolean(false);
                PixelCopy.request(surface, candidate, result -> {
                    if (done.compareAndSet(false, true)) {
                        if (result == PixelCopy.SUCCESS) {
                            saveAsync(activity, candidate, callback, main);
                        } else {
                            candidate.recycle();
                            saveAsync(activity, drawDecor(activity), callback, main);
                        }
                    }
                }, main);
                return;
            }
            if (bitmap == null) {
                bitmap = drawDecor(activity);
            }
            saveAsync(activity, bitmap, callback, main);
        } catch (Throwable t) {
            android.util.Log.w("NemesisScreenshot", "Capture failed", t);
            main.post(() -> callback.onError("capture failed"));
        }
    }

    private static Bitmap drawDecor(Activity activity) {
        View decor = activity.getWindow().getDecorView();
        Bitmap bitmap = Bitmap.createBitmap(Math.max(1, decor.getWidth()),
                Math.max(1, decor.getHeight()), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(Color.BLACK);
        decor.draw(canvas);
        return bitmap;
    }

    private static void saveAsync(Context context, Bitmap bitmap, Callback callback, Handler main) {
        SAVE_EXECUTOR.execute(() -> {
            String name = "Nemesis_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(new Date()) + ".png";
            boolean saved = false;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                saved = saveViaMediaStore29(context, bitmap, name);
            } else {
                saved = saveViaLegacyStore(context, bitmap, name);
            }
            bitmap.recycle();
            String display = "Pictures/Nemesis/" + name;
            if (saved) {
                main.post(() -> callback.onSaved(display));
            } else {
                main.post(() -> callback.onError(display));
            }
        });
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
    private static boolean saveViaMediaStore29(Context context, Bitmap bitmap, String name) {
        ContentValues values = new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME, name);
        values.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
        values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Nemesis");
        values.put(MediaStore.Images.Media.IS_PENDING, 1);
        Uri collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        Uri uri = null;
        try {
            uri = context.getContentResolver().insert(collection, values);
            if (uri == null) return false;
            try (OutputStream out = context.getContentResolver().openOutputStream(uri)) {
                if (out == null) throw new IOException("openOutputStream returned null");
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    throw new IOException("compress failed");
                }
            }
            values.clear();
            values.put(MediaStore.Images.Media.IS_PENDING, 0);
            context.getContentResolver().update(uri, values, null, null);
            return true;
        } catch (Throwable t) {
            android.util.Log.w("NemesisScreenshot", "MediaStore insert failed", t);
            if (uri != null) {
                try { context.getContentResolver().delete(uri, null, null); } catch (Throwable ignored) {}
            }
            return false;
        }
    }

    @SuppressWarnings("deprecation")
    private static boolean saveViaLegacyStore(Context context, Bitmap bitmap, String name) {
        try {
            java.io.File dir = new java.io.File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Nemesis");
            if (!dir.isDirectory() && !dir.mkdirs()) return false;
            java.io.File out = new java.io.File(dir, name);
            try (OutputStream stream = new java.io.FileOutputStream(out)) {
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) return false;
            }
            android.media.MediaScannerConnection.scanFile(context, new String[]{out.getAbsolutePath()}, new String[]{"image/png"}, null);
            return true;
        } catch (Throwable t) {
            android.util.Log.w("NemesisScreenshot", "Legacy save failed", t);
            return false;
        }
    }

}
