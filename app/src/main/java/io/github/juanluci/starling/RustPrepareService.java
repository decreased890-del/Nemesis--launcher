package io.github.juanluci.starling;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

import androidx.annotation.Nullable;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.concurrent.atomic.AtomicBoolean;

import git.artdeell.nemesis.R;
import git.artdeell.nemesis.rust.JavaControlsConverter;
import git.artdeell.nemesis.rust.RustClientManager;

/**
 * Headless background downloader and preparer for Rust game files.
 * Runs in {@code :rustprep} without opening Starling's UI, persists across
 * launcher tab switches, reports progress back to Nemesis Launcher, and
 * automatically launches {@link GameActivity} as soon as preparation finishes.
 */
public final class RustPrepareService extends Service {
    public static final String ACTION_START = "io.github.juanluci.starling.ACTION_PREPARE_START";
    public static final String ACTION_CANCEL = "io.github.juanluci.starling.ACTION_PREPARE_CANCEL";
    public static final String ACTION_PROGRESS = "git.artdeell.nemesis.RUST_PREPARE_PROGRESS";
    public static final String EXTRA_STAGE = "stage";
    public static final String EXTRA_PERCENT = "percent";
    public static final String EXTRA_MESSAGE = "message";

    private static final String TAG = "RustPrepareService";
    private static final String CHANNEL_ID = "rust_prepare";
    private static final int NOTIFICATION_ID = 4401;

    private final AtomicBoolean mRunning = new AtomicBoolean(false);
    /** Raised per loop: a loop that is no longer the current one stops at its next report. */
    private final java.util.concurrent.atomic.AtomicInteger mLoop =
            new java.util.concurrent.atomic.AtomicInteger();
    private volatile boolean mNativeLoaded;

    private static native void nativeStartPrepare(
            String privateDir, String nativeLibDir, String resourcesDir);
    private static native String nativePollPrepare();
    private static native void nativeCancelPrepare();

    @Override
    public void onCreate() {
        super.onCreate();
        ensureChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : ACTION_START;
        if (ACTION_CANCEL.equals(action)) {
            if (mNativeLoaded) {
                try {
                    nativeCancelPrepare();
                } catch (Throwable ignored) {}
            }
            mLoop.incrementAndGet();
            mRunning.set(false);
            broadcast("cancelled", 0, "Rust download cancelled");
            stopForegroundCompat();
            stopSelf();
            return START_NOT_STICKY;
        }

        startForegroundCompat(0, getString(R.string.rust_preparing_starting));
        // Reported before the native library loads: the launcher measures the preparation by
        // these reports, and a slow device may take a while to copy the preparer's bundle.
        broadcast("starting", 0, getString(R.string.rust_preparing_starting));
        int loop = mLoop.incrementAndGet();
        mRunning.set(true);
        new Thread(() -> runPrepareLoop(loop), "RustPrepareLoop-" + loop).start();
        return START_NOT_STICKY;
    }

    private void runPrepareLoop(int loop) {
        try {
            if (!loadNative()) {
                broadcast("failed", 0, "Rust native library is unavailable");
                return;
            }
            stagePrepareKit();
            File privateDir = getFilesDir();
            File resourcesDir = new File(privateDir, "resources");
            String nativeLibDir = getApplicationInfo().nativeLibraryDir;

            nativeStartPrepare(
                    privateDir.getAbsolutePath(),
                    nativeLibDir != null ? nativeLibDir : "",
                    resourcesDir.getAbsolutePath());

            while (mRunning.get() && mLoop.get() == loop) {
                String raw = nativePollPrepare();
                if (raw == null) raw = "idle|0|Working...";
                String[] parts = raw.split("\\|", 3);
                String stage = parts.length > 0 ? parts[0] : "idle";
                int pct = 0;
                if (parts.length > 1) {
                    try {
                        pct = Math.max(0, Math.min(100, Integer.parseInt(parts[1])));
                    } catch (NumberFormatException ignored) {}
                }
                String message = parts.length > 2 ? parts[2] : "";

                broadcast(stage, pct, message);
                updateNotification(pct, message.isEmpty() ? getString(R.string.rust_preparing_starting) : message);

                if ("done".equals(stage)) {
                    JavaControlsConverter.syncIfEnabled(this);
                    RustClientManager.ensureDirectGameConfig(this);
                    Intent gameIntent = new Intent(this, GameActivity.class);
                    gameIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(gameIntent);
                    break;
                }
                if ("failed".equals(stage) || "cancelled".equals(stage)) {
                    break;
                }
                Thread.sleep(350);
            }
        } catch (Throwable t) {
            Log.e(TAG, "Background Rust preparation failed", t);
            broadcast("failed", 0, t.getMessage() != null ? t.getMessage() : "Preparation failed");
        } finally {
            // A newer loop owns the notification now; this one leaves it alone.
            if (mLoop.get() == loop) {
                mRunning.set(false);
                stopForegroundCompat();
                stopSelf();
            }
        }
    }

    private boolean loadNative() {
        if (mNativeLoaded) return true;
        try {
            File otaLib = RustClientManager.findOtaSunriseLib(this);
            if (otaLib != null && otaLib.isFile()) {
                try {
                    System.load(otaLib.getAbsolutePath());
                    mNativeLoaded = true;
                    return true;
                } catch (Throwable t) {
                    Log.w(TAG, "Failed loading OTA Rust library, falling back to bundled", t);
                }
            }
            System.loadLibrary("sunrise_android");
            mNativeLoaded = true;
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "Could not load libsunrise_android.so", t);
            return false;
        }
    }

    private void stagePrepareKit() throws Exception {
        File preparerDir = new File(getFilesDir(), "preparer");
        if (!preparerDir.isDirectory()) {
            //noinspection ResultOfMethodCallIgnored
            preparerDir.mkdirs();
        }
        File outKit = new File(preparerDir, "prepare-kit.zip");
        File otaKit = new File(getFilesDir(), "rust-ota/prepare-kit.zip");
        if (otaKit.isFile() && otaKit.length() > 0) {
            copyFile(otaKit, outKit);
            return;
        }
        try (InputStream in = getAssets().open("prepare-kit.zip");
             FileOutputStream out = new FileOutputStream(outKit)) {
            byte[] buf = new byte[32 * 1024];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
        }
    }

    private static void copyFile(File src, File dst) throws Exception {
        try (InputStream in = new java.io.FileInputStream(src);
             FileOutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[32 * 1024];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
        }
    }

    private void broadcast(String stage, int percent, String message) {
        Intent i = new Intent(ACTION_PROGRESS);
        i.setPackage(getPackageName());
        i.putExtra(EXTRA_STAGE, stage);
        i.putExtra(EXTRA_PERCENT, percent);
        i.putExtra(EXTRA_MESSAGE, message);
        sendBroadcast(i);
    }

    private void ensureChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID, "Rust downloads", NotificationManager.IMPORTANCE_LOW);
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(ch);
        }
    }

    private Notification buildNotification(int pct, String text) {
        Intent cancelIntent = new Intent(this, RustPrepareService.class).setAction(ACTION_CANCEL);
        PendingIntent cancelPi = PendingIntent.getService(
                this, 1, cancelIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));

        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        b.setContentTitle(getString(R.string.rust_preparing_title))
                .setContentText(text)
                .setSmallIcon(R.drawable.notif_icon)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(0, getString(android.R.string.cancel), cancelPi);
        if (pct > 0) {
            b.setProgress(100, pct, false);
        } else {
            b.setProgress(100, 0, true);
        }
        return b.build();
    }

    private void startForegroundCompat(int pct, String text) {
        Notification n = buildNotification(pct, text);
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(NOTIFICATION_ID, n);
        }
    }

    private void updateNotification(int pct, String text) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify(NOTIFICATION_ID, buildNotification(pct, text));
        }
    }

    private void stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= 24) {
            stopForeground(STOP_FOREGROUND_REMOVE);
        } else {
            stopForeground(true);
        }
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
