package git.artdeell.nemesis.rust;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.DocumentsContract;
import android.util.Log;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.kdt.mcgui.ProgressLayout;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import git.artdeell.nemesis.BuildConfig;
import git.artdeell.nemesis.R;
import git.artdeell.nemesis.authenticator.accounts.Account;
import git.artdeell.nemesis.authenticator.accounts.Accounts;
import io.github.juanluci.starling.DiagnosticsActivity;
import io.github.juanluci.starling.GameActivity;
import io.github.juanluci.starling.RustPrepareService;

/**
 * Manages the built-in Rust engine embedded inside Nemesis Launcher.
 * Downloads/prepares official game files silently via {@link RustPrepareService}
 * when needed and launches {@link GameActivity} directly into gameplay.
 */
public final class RustClientManager {
    public static final String ACTION_RUST_STATE_CHANGED =
            "git.artdeell.nemesis.RUST_STATE_CHANGED";
    private static final String TAG = "RustClientManager";
    private static final String ACTION_INSTALL_RESULT = "git.artdeell.nemesis.RUST_INSTALL_RESULT";
    private static final String RUST_RELEASE_TAG_URL =
            "https://api.github.com/repos/decreased890-del/Nemesis-launcher./releases/tags/preview";
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static final String[] RUST_SUBFOLDERS = {
            "saves", "backups", "resourcepacks", "datapacks",
            "shaderpacks", "nemesis-mods", "nemesis-native-mods",
            "screenshots", "logs", "crash-reports", "profiles"
    };

    private static volatile boolean sPreparing;
    private static volatile int sPreparePercent;
    private static volatile String sPrepareMessage = "";

    /** The preparer reports every 350 ms; this much silence means Android stopped it. */
    private static final long PREPARE_SILENCE_MS = 120_000;
    /** A step may be slow on a weak phone, but not this slow without moving once. */
    private static final long PREPARE_FROZEN_MS = 25 * 60_000;
    private static final long PREPARE_WATCH_MS = 15_000;
    private static volatile long sPrepareBeat;
    private static volatile String sPrepareStep = "";
    private static volatile long sPrepareStepSince;
    private static volatile Context sPrepareContext;
    private static volatile String sPrepareFailure;
    private static final Handler PREPARE_WATCHDOG = new Handler(Looper.getMainLooper());
    private static final Runnable PREPARE_WATCH = RustClientManager::watchPrepare;

    private RustClientManager() {}

    public static final class UpdateInfo {
        public final String latestVersion;
        public final String installedVersion;
        public final boolean installed;
        public final boolean updateAvailable;
        public final String error;

        private UpdateInfo(String latest, String installedVersion, boolean installed,
                           boolean updateAvailable, String error) {
            this.latestVersion = latest;
            this.installedVersion = installedVersion;
            this.installed = installed;
            this.updateAvailable = updateAvailable;
            this.error = error;
        }
    }

    public interface CheckCallback { void onComplete(UpdateInfo info); }
    public interface InstallCallback { void onState(String message); }

    public static boolean isRustMode(Context context) {
        return context.getSharedPreferences("rust_client", Context.MODE_PRIVATE)
                .getBoolean("enabled", false);
    }

    public static void setRustMode(Context context, boolean enabled) {
        context.getSharedPreferences("rust_client", Context.MODE_PRIVATE)
                .edit().putBoolean("enabled", enabled).commit();
    }

    public static boolean isInstalled(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false;
        return hasEmbeddedLibrary(context);
    }

    public static boolean hasEmbeddedLibrary(Context context) {
        if (findOtaSunriseLib(context) != null) return true;
        String nativeDir = context.getApplicationInfo().nativeLibraryDir;
        if (nativeDir == null) return false;
        return new File(nativeDir, "libsunrise_android.so").isFile();
    }

    public static boolean isResourcesPrepared(Context context) {
        return new File(context.getFilesDir(), "resources/sunrise-resources.json").isFile();
    }

    public static boolean isPreparing() {
        return sPreparing;
    }

    public static int getPreparePercent() {
        return sPreparePercent;
    }

    public static String getPrepareMessage() {
        return sPrepareMessage;
    }

    public static void updatePrepareState(String stage, int percent, String message) {
        if ("done".equals(stage) || "failed".equals(stage) || "cancelled".equals(stage)) {
            sPreparing = false;
            sPreparePercent = "done".equals(stage) ? 100 : 0;
        } else {
            sPreparing = true;
            sPreparePercent = percent;
        }
        sPrepareMessage = message != null ? message : "";
    }

    @Nullable
    public static String getInstalledVersion(Context context) {
        String otaVer = context.getSharedPreferences("rust_client", Context.MODE_PRIVATE)
                .getString("ota_version", null);
        if (otaVer != null && !otaVer.isEmpty() && findOtaSunriseLib(context) != null) {
            return "OTA (" + otaVer + ")";
        }
        return isInstalled(context) ? ("Built-in (" + BuildConfig.VERSION_NAME + ")") : null;
    }

    public static void launch(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            Toast.makeText(context, R.string.rust_requires_android_8, Toast.LENGTH_LONG).show();
            return;
        }
        if (!hasEmbeddedLibrary(context)) {
            Toast.makeText(context, R.string.rust_mode_unavailable, Toast.LENGTH_LONG).show();
            return;
        }
        try {
            JavaControlsConverter.syncIfEnabled(context);
            // A profile written before "Show controls on all screens" forced every control still
            // carries the old flags: the switch is applied again at each start, so the title
            // screen and the other menus get the controls without the player toggling it twice.
            try {
                if (git.artdeell.nemesis.prefs.LauncherPreferences.DEFAULT_PREF != null
                        && git.artdeell.nemesis.prefs.LauncherPreferences.DEFAULT_PREF
                                .getBoolean("overlayAllScreens", false)) {
                    git.artdeell.nemesis.overlay.RustAllScreens.apply(
                            context.getApplicationContext(), true);
                }
            } catch (Throwable ignored) {
                // The layout file stays as it is; the menu's switch can still write it.
            }
            if (git.artdeell.nemesis.booster.GameBoosterEngine.isAutoSyncAccounts(context)) {
                RustAccountSync.syncNow(context);
            }
            git.artdeell.nemesis.booster.GameBoosterEngine.applyPreRustLaunch(
                    context, getActiveGameDir(context));
            ensureDirectGameConfig(context);

            if (isResourcesPrepared(context)) {
                Intent launch = new Intent(context, GameActivity.class);
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(launch);
            } else {
                startBackgroundPrepare(context);
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to launch Rust", e);
            Toast.makeText(context, R.string.rust_mode_unavailable, Toast.LENGTH_LONG).show();
        }
    }

    /**
     * Ends a preparation that stopped on its own. Android stops a background process that grew
     * too big without a word, and a hung exporter answers nothing: without this the dialog keeps
     * the last percentage it was given, for good.
     */
    private static void watchPrepare() {
        if (!sPreparing) return;
        long now = SystemClock.elapsedRealtime();
        boolean silent = now - sPrepareBeat > PREPARE_SILENCE_MS
                && !preparerAlive(sPrepareContext);
        String step = sPrepareStep;
        boolean frozen = !step.isEmpty() && now - sPrepareStepSince > PREPARE_FROZEN_MS;
        if (!silent && !frozen) {
            PREPARE_WATCHDOG.postDelayed(PREPARE_WATCH, PREPARE_WATCH_MS);
            return;
        }
        String reason = silent
                ? "Rust's background preparation stopped reporting "
                        + ((now - sPrepareBeat) / 1000) + " s ago. Android may have stopped it to"
                        + " free memory: close other apps and try again."
                : "Rust's preparation stayed at " + step + " for "
                        + (PREPARE_FROZEN_MS / 60_000) + " minutes without moving."
                        + " This device may be too short of memory for it: close other apps and"
                        + " try again.";
        stopPrepareWatchdog();
        updatePrepareStateFromService("failed", 0, reason);
        Context context = sPrepareContext;
        if (context == null) return;
        ProgressLayout.clearProgress(ProgressLayout.RUST_PREPARE);
        context.stopService(new Intent(context, RustPrepareService.class));
        // Reading the exporter's log walks the preparer's folders: not on the interface thread.
        EXECUTOR.execute(() -> {
            String message = describeFailure(context, reason);
            MAIN.post(() -> context.sendBroadcast(new Intent(RustPrepareService.ACTION_PROGRESS)
                    .setPackage(context.getPackageName())
                    .putExtra(RustPrepareService.EXTRA_STAGE, "failed")
                    .putExtra(RustPrepareService.EXTRA_PERCENT, 0)
                    .putExtra(RustPrepareService.EXTRA_MESSAGE, message)));
        });
    }

    /**
     * The interface watches the preparation again. It could not see the reports made while its
     * window was stopped, so the silence and the frozen step are measured from now.
     */
    public static void prepareObserved() {
        if (!sPreparing) return;
        long now = SystemClock.elapsedRealtime();
        sPrepareBeat = now;
        sPrepareStep = "";
        sPrepareStepSince = now;
        PREPARE_WATCHDOG.removeCallbacks(PREPARE_WATCH);
        PREPARE_WATCHDOG.postDelayed(PREPARE_WATCH, PREPARE_WATCH_MS);
    }

    /** The failure nothing has shown yet, and forgets it. */
    @Nullable
    public static String takePrepareFailure() {
        String failure = sPrepareFailure;
        sPrepareFailure = null;
        return failure;
    }

    /**
     * Whether the preparer's own process is still there. Only its death is final: a report the
     * interface has not seen yet may still be on its way.
     */
    private static boolean preparerAlive(Context context) {
        if (context == null) return true;
        try {
            android.app.ActivityManager manager =
                    (android.app.ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (manager == null) return true;
            String preparer = context.getPackageName() + ":rustprep";
            for (android.app.ActivityManager.RunningAppProcessInfo process
                    : manager.getRunningAppProcesses()) {
                if (preparer.equals(process.processName)) return true;
            }
            return false;
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static void stopPrepareWatchdog() {
        PREPARE_WATCHDOG.removeCallbacks(PREPARE_WATCH);
    }

    /** A preparation failure's reason, with what the exporter wrote last. */
    public static String describeFailure(Context context, String reason) {
        String tail = prepareLogTail(context);
        return tail.isEmpty() ? reason : reason + "\n\nExporter log:\n" + tail;
    }

    /** The newest exporter log's end: the reason of a failure names a file, not its content. */
    private static String prepareLogTail(Context context) {
        File files = context.getFilesDir();
        File newest = newestLog(new File(files, "kit"), 4, null);
        newest = newestLog(new File(files, "resources"), 1, newest);
        if (newest == null) return "";
        try (RandomAccessFile file = new RandomAccessFile(newest, "r")) {
            long size = file.length();
            int bytes = (int) Math.min(900, size);
            byte[] data = new byte[bytes];
            file.seek(size - bytes);
            int read = file.read(data);
            return read <= 0 ? "" : new String(data, 0, read, StandardCharsets.UTF_8).trim();
        } catch (IOException e) {
            return "";
        }
    }

    private static File newestLog(File dir, int depth, File newest) {
        File[] entries = dir.listFiles();
        if (entries == null) return newest;
        for (File entry : entries) {
            if (entry.isDirectory()) {
                if (depth > 0) newest = newestLog(entry, depth - 1, newest);
            } else if (entry.getName().equals("export.log")
                    || entry.getName().endsWith("-worker.log")) {
                if (newest == null || entry.lastModified() > newest.lastModified()) {
                    newest = entry;
                }
            }
        }
        return newest;
    }

    public static void startBackgroundPrepare(Context context) {
        if (sPreparing) {
            Toast.makeText(context, R.string.rust_home_downloading, Toast.LENGTH_SHORT).show();
            return;
        }
        sPreparing = true;
        sPreparePercent = 0;
        sPrepareMessage = context.getString(R.string.rust_preparing_starting);
        sPrepareContext = context.getApplicationContext();
        sPrepareFailure = null;
        sPrepareStep = "";
        sPrepareStepSince = SystemClock.elapsedRealtime();
        sPrepareBeat = sPrepareStepSince;
        stopPrepareWatchdog();
        PREPARE_WATCHDOG.postDelayed(PREPARE_WATCH, PREPARE_WATCH_MS);
        ProgressLayout.setTitle(ProgressLayout.RUST_PREPARE, context.getString(R.string.rust_preparing_title));
        ProgressLayout.setProgress(ProgressLayout.RUST_PREPARE, 0, sPrepareMessage);
        Intent service = new Intent(context, RustPrepareService.class)
                .setAction(RustPrepareService.ACTION_START);
        ContextCompat.startForegroundService(context, service);
    }

    public static void cancelBackgroundPrepare(Context context) {
        stopPrepareWatchdog();
        sPreparing = false;
        sPreparePercent = 0;
        sPrepareMessage = "";
        ProgressLayout.clearProgress(ProgressLayout.RUST_PREPARE);
        Intent cancelBroadcast = new Intent(RustPrepareService.ACTION_PROGRESS)
                .setPackage(context.getPackageName())
                .putExtra(RustPrepareService.EXTRA_STAGE, "cancelled")
                .putExtra(RustPrepareService.EXTRA_PERCENT, 0)
                .putExtra(RustPrepareService.EXTRA_MESSAGE, "");
        context.sendBroadcast(cancelBroadcast);
        Intent service = new Intent(context, RustPrepareService.class)
                .setAction(RustPrepareService.ACTION_CANCEL);
        context.startService(service);
    }

    public static void updatePrepareStateFromService(String stage, int pct, @Nullable String msg) {
        boolean terminal = "done".equals(stage) || "failed".equals(stage) || "cancelled".equals(stage);
        if (terminal) {
            stopPrepareWatchdog();
            if ("failed".equals(stage) && msg != null && !msg.isEmpty()) {
                sPrepareFailure = msg;
            }
        } else {
            long now = SystemClock.elapsedRealtime();
            sPrepareBeat = now;
            String step = stage + " " + pct + "%";
            if (!step.equals(sPrepareStep)) {
                sPrepareStep = step;
                sPrepareStepSince = now;
            }
        }
        sPreparing = !terminal;
        sPreparePercent = terminal ? 0 : Math.max(0, Math.min(100, pct));
        sPrepareMessage = terminal || msg == null ? "" : msg;
    }

    private static volatile boolean sPortNativeLoaded;
    private static native String nativePortJavaMod(String jarPath, String gameDir);

    public static String portJavaMod(Context context, File jarFile) throws java.io.IOException {
        if (!sPortNativeLoaded) {
            File otaLib = findOtaSunriseLib(context);
            try {
                if (otaLib != null && otaLib.isFile()) {
                    System.load(otaLib.getAbsolutePath());
                } else {
                    System.loadLibrary("sunrise_android");
                }
                sPortNativeLoaded = true;
            } catch (Throwable t) {
                throw new java.io.IOException("Rust mod porter library unavailable", t);
            }
        }
        File gameDir = getActiveGameDir(context);
        String result = nativePortJavaMod(jarFile.getAbsolutePath(), gameDir.getAbsolutePath());
        if (result == null) {
            throw new java.io.IOException("Failed to port Java mod for Rust");
        }
        if (result.startsWith("OK|")) {
            String[] parts = result.split("\\|", 3);
            return parts.length > 1 ? parts[1] : jarFile.getName();
        }
        String err = result.startsWith("ERR|") ? result.substring(4) : result;
        throw new java.io.IOException(err);
    }

    public static void clearPreparedCache(Context context) {
        deleteRecursive(new File(context.getFilesDir(), "resources"));
        deleteRecursive(new File(context.getFilesDir(), "preparer"));
    }

    public static void openDiagnostics(Context context) {
        try {
            Intent intent = new Intent(context, DiagnosticsActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
        } catch (Exception e) {
            Log.e(TAG, "Failed to open Rust diagnostics", e);
        }
    }

    /** Ensures all Rust game directory folders exist and returns the active Rust game folder. */
    public static File getActiveGameDir(Context context) {
        RustConfigStore store = new RustConfigStore(context);
        File dir = store.activeGameDir();
        ensureRustSubfolders(dir);
        File base = sharedRustFolder(context);
        if (base != null) ensureRustSubfolders(base);
        ensureRustSubfolders(context.getFilesDir());
        // One-time migration of legacy engine file/folder names to the Nemesis ones.
        LegacyNameMigration.sweep(dir);
        if (base != null && base != dir) LegacyNameMigration.sweep(base);
        if (!context.getFilesDir().equals(dir)) LegacyNameMigration.sweep(context.getFilesDir());
        return dir;
    }

    public static void ensureRustSubfolders(@Nullable File root) {
        if (root == null) return;
        if (!root.isDirectory()) {
            //noinspection ResultOfMethodCallIgnored
            root.mkdirs();
        }
        for (String sub : RUST_SUBFOLDERS) {
            File child = new File(root, sub);
            if (!child.isDirectory()) {
                //noinspection ResultOfMethodCallIgnored
                child.mkdirs();
            }
        }
    }

    /** Opens the Rust game directory in the system Files app under the "Rust" root. */
    public static void openRustDirectory(Context context) {
        ensureRustSubfolders(context.getFilesDir());
        File shared = sharedRustFolder(context);
        if (shared != null) ensureRustSubfolders(shared);
        LegacyNameMigration.sweep(context.getFilesDir());
        if (shared != null) LegacyNameMigration.sweep(shared);

        Uri docUri = DocumentsContract.buildDocumentUri(
                context.getPackageName() + ".documents", "starling");
        String[] packages = {"com.google.android.documentsui", "com.android.documentsui", null};
        for (String pkg : packages) {
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(docUri, DocumentsContract.Document.MIME_TYPE_DIR);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            if (pkg != null) intent.setPackage(pkg);
            try {
                context.startActivity(intent);
                return;
            } catch (ActivityNotFoundException | SecurityException ignored) {}
        }
        if (shared != null) {
            String rel = "primary:" + shared.getName();
            Uri extUri = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", rel);
            Intent intent = new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(extUri, DocumentsContract.Document.MIME_TYPE_DIR)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try {
                context.startActivity(intent);
                return;
            } catch (Exception ignored) {}
        }
        Toast.makeText(context, R.string.open_folder_failed, Toast.LENGTH_LONG).show();
    }

    @Nullable
    public static File findOtaSunriseLib(Context context) {
        String abi = primaryAbi();
        File f = new File(context.getFilesDir(), "rust-ota/" + abi + "/libsunrise_android.so");
        return f.isFile() && f.length() > 1024 * 1024 ? f : null;
    }

    public static String primaryAbi() {
        if (Build.SUPPORTED_ABIS != null && Build.SUPPORTED_ABIS.length > 0) {
            return Build.SUPPORTED_ABIS[0];
        }
        return "arm64-v8a";
    }

    public static void checkForUpdate(Context context, CheckCallback callback) {
        Context app = context.getApplicationContext();
        EXECUTOR.execute(() -> {
            String installed = getInstalledVersion(app);
            boolean embedded = isInstalled(app);
            try {
                JSONObject release = fetchJson(RUST_RELEASE_TAG_URL);
                String target = release.optString("target_commitish", "");
                String shortCommit = target.length() >= 7 ? target.substring(0, 7) : target;
                boolean newer = !shortCommit.isEmpty()
                        && !BuildConfig.VERSION_NAME.contains(shortCommit);
                UpdateInfo info = new UpdateInfo(
                        shortCommit.isEmpty() ? installed : shortCommit,
                        installed,
                        embedded,
                        newer,
                        null);
                MAIN.post(() -> callback.onComplete(info));
            } catch (Exception e) {
                UpdateInfo info = new UpdateInfo(installed, installed, embedded, false, e.getMessage());
                MAIN.post(() -> callback.onComplete(info));
            }
        });
    }

    /**
     * Checks for a standalone OTA Rust engine bundle ({@code rust-ota-<abi>.zip}) first so Rust
     * updates stay lightweight and independent, falling back to full launcher update if unavailable.
     */
    public static void installLatest(Activity activity, InstallCallback callback) {
        Context app = activity.getApplicationContext();
        callback.onState(app.getString(R.string.rust_ota_checking));
        EXECUTOR.execute(() -> {
            try {
                JSONObject release = fetchJson(RUST_RELEASE_TAG_URL);
                JSONArray assets = release.optJSONArray("assets");
                String wantedOta = "rust-ota-" + primaryAbi() + ".zip";
                JSONObject otaAsset = null;
                if (assets != null) {
                    for (int i = 0; i < assets.length(); i++) {
                        JSONObject candidate = assets.optJSONObject(i);
                        if (candidate != null && wantedOta.equals(candidate.optString("name"))) {
                            otaAsset = candidate;
                            break;
                        }
                    }
                }
                if (otaAsset != null) {
                    String otaTag = release.optString("target_commitish", "");
                    String shortSha = otaTag.length() >= 7 ? otaTag.substring(0, 7) : otaTag;
                    String currentOta = app.getSharedPreferences("rust_client", Context.MODE_PRIVATE)
                            .getString("ota_version", "");
                    if (!shortSha.isEmpty() && (shortSha.equals(currentOta)
                            || BuildConfig.VERSION_NAME.contains(shortSha))) {
                        MAIN.post(() -> callback.onState(app.getString(R.string.rust_ota_up_to_date)));
                        return;
                    }
                    MAIN.post(() -> callback.onState("Downloading Rust engine update (" + primaryAbi() + ")…"));
                    File zipFile = new File(app.getCacheDir(), wantedOta);
                    downloadFile(otaAsset.getString("browser_download_url"), zipFile);
                    String digest = otaAsset.optString("digest", "");
                    if (digest.startsWith("sha256:")
                            && !digest.substring("sha256:".length()).equalsIgnoreCase(sha256(zipFile))) {
                        throw new IllegalStateException("Rust OTA checksum mismatch");
                    }
                    installOtaZip(app, zipFile, shortSha);
                    //noinspection ResultOfMethodCallIgnored
                    zipFile.delete();
                    MAIN.post(() -> callback.onState(app.getString(R.string.rust_ota_updated)));
                    return;
                }
            } catch (Exception e) {
                Log.w(TAG, "Standalone Rust OTA check failed, trying full launcher update", e);
            }
            MAIN.post(() -> NemesisUpdateChecker.installLatest(activity, callback::onState));
        });
    }

    private static void installOtaZip(Context context, File zipFile, String versionTag) throws Exception {
        File otaDir = new File(context.getFilesDir(), "rust-ota");
        File staging = new File(context.getFilesDir(), "rust-ota-staging");
        deleteRecursive(staging);
        //noinspection ResultOfMethodCallIgnored
        staging.mkdirs();

        String abiPrefix = primaryAbi() + "/";
        try (ZipInputStream zis = new ZipInputStream(new FileInputStream(zipFile))) {
            ZipEntry entry;
            byte[] buf = new byte[32 * 1024];
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.isDirectory()) continue;
                String name = entry.getName().replace('\\', '/');
                if (name.contains("..")) continue;
                File out;
                if (name.endsWith(".so")) {
                    String base = new File(name).getName();
                    out = new File(staging, abiPrefix + base);
                } else if ("prepare-kit.zip".equals(new File(name).getName())) {
                    out = new File(staging, "prepare-kit.zip");
                } else {
                    continue;
                }
                File parent = out.getParentFile();
                if (parent != null && !parent.isDirectory()) {
                    //noinspection ResultOfMethodCallIgnored
                    parent.mkdirs();
                }
                try (FileOutputStream fos = new FileOutputStream(out)) {
                    int n;
                    while ((n = zis.read(buf)) != -1) fos.write(buf, 0, n);
                }
            }
        }
        deleteRecursive(otaDir);
        if (!staging.renameTo(otaDir)) {
            throw new IllegalStateException("Could not activate Rust OTA files");
        }
        context.getSharedPreferences("rust_client", Context.MODE_PRIVATE)
                .edit().putString("ota_version", versionTag).apply();
    }

    private static JSONObject fetchJson(String url) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(12000);
        conn.setReadTimeout(15000);
        conn.setRequestProperty("Accept", "application/vnd.github+json");
        conn.setRequestProperty("User-Agent", "Nemesis-Rust-Updater");
        int code = conn.getResponseCode();
        if (code < 200 || code >= 300) throw new IllegalStateException("GitHub returned HTTP " + code);
        try (InputStream in = conn.getInputStream();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return new JSONObject(new String(out.toByteArray(), StandardCharsets.UTF_8));
        } finally {
            conn.disconnect();
        }
    }

    private static void downloadFile(String url, File target) throws Exception {
        File part = new File(target.getPath() + ".part");
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(20000);
        conn.setReadTimeout(120000);
        conn.setRequestProperty("User-Agent", "Nemesis-Rust-Updater");
        try (InputStream in = conn.getInputStream();
             FileOutputStream fos = new FileOutputStream(part)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) != -1) fos.write(buf, 0, n);
        } finally {
            conn.disconnect();
        }
        if (target.exists()) {
            //noinspection ResultOfMethodCallIgnored
            target.delete();
        }
        if (!part.renameTo(target)) throw new IllegalStateException("Could not write " + target.getName());
    }

    public static String sha256(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream input = new FileInputStream(file)) {
            byte[] buffer = new byte[64 * 1024];
            int count;
            while ((count = input.read(buffer)) != -1) digest.update(buffer, 0, count);
        }
        StringBuilder output = new StringBuilder();
        for (byte value : digest.digest()) output.append(String.format(Locale.ROOT, "%02x", value & 0xff));
        return output.toString();
    }

    static String installAction() { return ACTION_INSTALL_RESULT; }

    public static void ensureDirectGameConfig(Context context) {
        try {
            File privatePlay = new File(context.getFilesDir(), "launcher-play");
            if (!privatePlay.exists()) {
                try (FileOutputStream fos = new FileOutputStream(privatePlay)) {
                    fos.write('1');
                }
            }
            Account selected = Accounts.getCurrent();
            String playerName = selected != null && selected.username != null && !selected.username.isEmpty()
                    ? selected.username : null;

            seedLauncherConfig(context.getFilesDir(), playerName);
            File shared = sharedRustFolder(context);
            if (shared != null) {
                seedLauncherConfig(shared, playerName);
            }
        } catch (Throwable t) {
            Log.w(TAG, "Could not seed direct game config", t);
        }
    }

    private static void seedLauncherConfig(File folder, @Nullable String playerName) {
        File configFile = new File(folder, "android-launcher.json");
        try {
            JSONObject obj;
            if (configFile.isFile()) {
                byte[] bytes = new byte[(int) Math.min(configFile.length(), 256 * 1024)];
                try (FileInputStream fis = new FileInputStream(configFile)) {
                    int read = fis.read(bytes);
                    String text = read > 0 ? new String(bytes, 0, read, StandardCharsets.UTF_8) : "{}";
                    obj = new JSONObject(text);
                }
            } else {
                obj = new JSONObject();
            }
            boolean changed = !obj.optBoolean("open_directly", false)
                    || !"complete".equals(obj.optString("onboarding", ""));
            obj.put("open_directly", true);
            obj.put("onboarding", "complete");
            if (playerName != null && obj.optString("name", "").trim().isEmpty()) {
                obj.put("name", playerName);
                changed = true;
            }
            if (!changed) return;

            File part = new File(folder, "android-launcher.partial");
            try (FileOutputStream fos = new FileOutputStream(part)) {
                fos.write(obj.toString(2).getBytes(StandardCharsets.UTF_8));
            }
            if (configFile.exists()) {
                //noinspection ResultOfMethodCallIgnored
                configFile.delete();
            }
            //noinspection ResultOfMethodCallIgnored
            part.renameTo(configFile);
        } catch (Throwable ignored) {}
    }

    @Nullable
    public static File sharedRustFolder(Context context) {
        boolean allowed = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                ? Environment.isExternalStorageManager()
                : context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        == PackageManager.PERMISSION_GRANTED;
        if (!allowed) return null;
        File dir = new File(Environment.getExternalStorageDirectory(), "Rust");
        if (!dir.isDirectory()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return dir.isDirectory() ? dir : null;
    }

    private static void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File c : children) deleteRecursive(c);
            }
        }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }
}
