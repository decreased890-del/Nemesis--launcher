package git.artdeell.nemesis.booster;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.BatteryManager;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import git.artdeell.nemesis.Tools;
import git.artdeell.nemesis.prefs.LauncherPreferences;
import git.artdeell.nemesis.R;

/**
 * Real performance & memory optimization engine for Java & Rust launches,
 * plus Dark UI state and per-instance playtime tracking.
 */
public final class GameBoosterEngine {
    private static final String TAG = "GameBoosterEngine";
    private static final String PREFS_NAME = "nemesis_booster";

    public static final String MODE_ULTRA = "ultra";
    public static final String MODE_PVP = "pvp";
    public static final String MODE_BALANCED = "balanced";
    public static final String MODE_SAVER = "saver";

    public static final String ACTION_BOOST_CHANGED = "git.artdeell.nemesis.BOOST_CHANGED";
    public static final String ACTION_DARK_UI_CHANGED = "git.artdeell.nemesis.DARK_UI_CHANGED";

    private static final String KEY_MODE = "booster_mode";
    private static final String KEY_PURGE_RAM = "booster_purge_ram";
    private static final String KEY_AUTO_HEAP = "booster_auto_heap";
    private static final String KEY_THERMAL_GUARD = "booster_thermal_guard";
    private static final String KEY_TURBO_LAUNCH = "booster_turbo_launch";
    private static final String KEY_PAUSE_WALLPAPER = "booster_pause_wallpaper";
    private static final String KEY_LOW_LATENCY_GC = "booster_low_latency_gc";
    private static final String KEY_REDUCE_PARTICLES = "booster_reduce_particles";
    private static final String KEY_DISABLE_MENU_BLUR = "booster_disable_menu_blur";
    private static final String KEY_FPS_CAP = "booster_fps_cap";
    private static final String KEY_DARK_UI = "ui_dark_mode";
    private static final String KEY_ONBOARDING_DONE = "nemesis_onboarding_v1_done";
    private static final String KEY_TUTORIAL_DONE = "nemesis_tutorial_v1_done";
    private static final String KEY_AUTO_SYNC_ACCOUNTS = "accounts_auto_sync_rust";

    private GameBoosterEngine() {}

    public static SharedPreferences prefs(@NonNull Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static String getMode(@NonNull Context context) {
        return prefs(context).getString(KEY_MODE, MODE_ULTRA);
    }

    public static String getModeLabel(@NonNull Context context) {
        String mode = getMode(context);
        switch (mode) {
            case MODE_PVP: return context.getString(R.string.booster_mode_pvp);
            case MODE_BALANCED: return context.getString(R.string.booster_mode_balanced);
            case MODE_SAVER: return context.getString(R.string.booster_mode_saver);
            case MODE_ULTRA:
            default: return context.getString(R.string.booster_mode_ultra);
        }
    }

    public static void setMode(@NonNull Context context, @NonNull String mode) {
        SharedPreferences.Editor ed = prefs(context).edit().putString(KEY_MODE, mode);
        switch (mode) {
            case MODE_ULTRA:
                ed.putBoolean(KEY_PURGE_RAM, true)
                  .putBoolean(KEY_AUTO_HEAP, true)
                  .putBoolean(KEY_THERMAL_GUARD, true)
                  .putBoolean(KEY_TURBO_LAUNCH, true)
                  .putBoolean(KEY_PAUSE_WALLPAPER, true)
                  .putBoolean(KEY_LOW_LATENCY_GC, true)
                  .putBoolean(KEY_REDUCE_PARTICLES, true)
                  .putBoolean(KEY_DISABLE_MENU_BLUR, true)
                  .putInt(KEY_FPS_CAP, 0);
                break;
            case MODE_PVP:
                ed.putBoolean(KEY_PURGE_RAM, true)
                  .putBoolean(KEY_AUTO_HEAP, true)
                  .putBoolean(KEY_THERMAL_GUARD, true)
                  .putBoolean(KEY_TURBO_LAUNCH, true)
                  .putBoolean(KEY_PAUSE_WALLPAPER, true)
                  .putBoolean(KEY_LOW_LATENCY_GC, true)
                  .putBoolean(KEY_REDUCE_PARTICLES, true)
                  .putBoolean(KEY_DISABLE_MENU_BLUR, true)
                  .putInt(KEY_FPS_CAP, 120);
                break;
            case MODE_BALANCED:
                ed.putBoolean(KEY_PURGE_RAM, true)
                  .putBoolean(KEY_AUTO_HEAP, true)
                  .putBoolean(KEY_THERMAL_GUARD, true)
                  .putBoolean(KEY_TURBO_LAUNCH, false)
                  .putBoolean(KEY_PAUSE_WALLPAPER, true)
                  .putBoolean(KEY_LOW_LATENCY_GC, true)
                  .putBoolean(KEY_REDUCE_PARTICLES, false)
                  .putBoolean(KEY_DISABLE_MENU_BLUR, true)
                  .putInt(KEY_FPS_CAP, 60);
                break;
            case MODE_SAVER:
                ed.putBoolean(KEY_PURGE_RAM, true)
                  .putBoolean(KEY_AUTO_HEAP, true)
                  .putBoolean(KEY_THERMAL_GUARD, true)
                  .putBoolean(KEY_TURBO_LAUNCH, false)
                  .putBoolean(KEY_PAUSE_WALLPAPER, true)
                  .putBoolean(KEY_LOW_LATENCY_GC, false)
                  .putBoolean(KEY_REDUCE_PARTICLES, true)
                  .putBoolean(KEY_DISABLE_MENU_BLUR, true)
                  .putInt(KEY_FPS_CAP, 45);
                break;
        }
        ed.apply();
        notifyBoostChanged(context);
    }

    public static void notifyBoostChanged(@NonNull Context context) {
        Intent i = new Intent(ACTION_BOOST_CHANGED);
        i.setPackage(context.getPackageName());
        context.sendBroadcast(i);
    }

    public static boolean isPreLaunchPurge(@NonNull Context c) { return prefs(c).getBoolean(KEY_PURGE_RAM, true); }
    public static void setPreLaunchPurge(@NonNull Context c, boolean v) { prefs(c).edit().putBoolean(KEY_PURGE_RAM, v).apply(); }

    public static boolean isAutoHeapGuard(@NonNull Context c) { return prefs(c).getBoolean(KEY_AUTO_HEAP, true); }
    public static void setAutoHeapGuard(@NonNull Context c, boolean v) { prefs(c).edit().putBoolean(KEY_AUTO_HEAP, v).apply(); }

    public static boolean isThermalProtection(@NonNull Context c) { return prefs(c).getBoolean(KEY_THERMAL_GUARD, true); }
    public static void setThermalProtection(@NonNull Context c, boolean v) { prefs(c).edit().putBoolean(KEY_THERMAL_GUARD, v).apply(); }

    public static boolean isTurboLaunch(@NonNull Context c) { return prefs(c).getBoolean(KEY_TURBO_LAUNCH, true); }
    public static void setTurboLaunch(@NonNull Context c, boolean v) { prefs(c).edit().putBoolean(KEY_TURBO_LAUNCH, v).apply(); }

    public static boolean isPauseWallpaperInGame(@NonNull Context c) { return prefs(c).getBoolean(KEY_PAUSE_WALLPAPER, true); }
    public static void setPauseWallpaperInGame(@NonNull Context c, boolean v) { prefs(c).edit().putBoolean(KEY_PAUSE_WALLPAPER, v).apply(); }

    public static boolean isLowLatencyGc(@NonNull Context c) { return prefs(c).getBoolean(KEY_LOW_LATENCY_GC, true); }
    public static void setLowLatencyGc(@NonNull Context c, boolean v) { prefs(c).edit().putBoolean(KEY_LOW_LATENCY_GC, v).apply(); }

    public static boolean isReduceParticles(@NonNull Context c) { return prefs(c).getBoolean(KEY_REDUCE_PARTICLES, true); }
    public static void setReduceParticles(@NonNull Context c, boolean v) { prefs(c).edit().putBoolean(KEY_REDUCE_PARTICLES, v).apply(); }

    /**
     * The 1.20.5+ / 26.x menu background blur runs fullscreen box-blur passes behind every
     * menu screen (pause, Options, title). On mobile GPUs this is the main reason any menu
     * tanks the frame rate, so it is forced off before launch when enabled.
     */
    public static boolean isMenuBlurDisabled(@NonNull Context c) { return prefs(c).getBoolean(KEY_DISABLE_MENU_BLUR, true); }
    public static void setMenuBlurDisabled(@NonNull Context c, boolean v) { prefs(c).edit().putBoolean(KEY_DISABLE_MENU_BLUR, v).apply(); }

    public static int getFpsCap(@NonNull Context c) { return prefs(c).getInt(KEY_FPS_CAP, 0); }
    public static void setFpsCap(@NonNull Context c, int fps) { prefs(c).edit().putInt(KEY_FPS_CAP, fps).apply(); }

    public static boolean isDarkUi(@NonNull Context c) { return prefs(c).getBoolean(KEY_DARK_UI, true); }
    public static void setDarkUi(@NonNull Context c, boolean v) {
        prefs(c).edit().putBoolean(KEY_DARK_UI, v).apply();
        Intent i = new Intent(ACTION_DARK_UI_CHANGED);
        i.setPackage(c.getPackageName());
        c.sendBroadcast(i);
    }

    public static boolean isOnboardingDone(@NonNull Context c) { return prefs(c).getBoolean(KEY_ONBOARDING_DONE, false); }
    public static void setOnboardingDone(@NonNull Context c, boolean v) { prefs(c).edit().putBoolean(KEY_ONBOARDING_DONE, v).apply(); }

    public static boolean isTutorialDone(@NonNull Context c) { return prefs(c).getBoolean(KEY_TUTORIAL_DONE, false); }
    public static void setTutorialDone(@NonNull Context c, boolean v) { prefs(c).edit().putBoolean(KEY_TUTORIAL_DONE, v).apply(); }

    public static boolean isAutoSyncAccounts(@NonNull Context c) { return prefs(c).getBoolean(KEY_AUTO_SYNC_ACCOUNTS, true); }
    public static void setAutoSyncAccounts(@NonNull Context c, boolean v) { prefs(c).edit().putBoolean(KEY_AUTO_SYNC_ACCOUNTS, v).apply(); }

    public static final class MemoryStats {
        public final int freeMb;
        public final int totalMb;
        public final int usedPct;
        public MemoryStats(int freeMb, int totalMb) {
            this.freeMb = freeMb;
            this.totalMb = Math.max(1, totalMb);
            this.usedPct = Math.max(0, Math.min(100, Math.round(((this.totalMb - freeMb) * 100f) / this.totalMb)));
        }
    }

    public static MemoryStats readMemoryStats(@NonNull Context context) {
        ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        if (am != null) {
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            int freeMb = (int) (mi.availMem / (1024L * 1024L));
            int totalMb = (int) (mi.totalMem / (1024L * 1024L));
            return new MemoryStats(freeMb, totalMb);
        }
        return new MemoryStats(1024, 4096);
    }

    /** Reads live device temperature in Celsius from battery sensor or sysfs thermal zones. */
    public static float readDeviceTempCelsius(@NonNull Context context) {
        try {
            Intent battery = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (battery != null) {
                int tenths = battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1);
                if (tenths > 0) return tenths / 10f;
            }
        } catch (Throwable ignored) {}
        for (int i = 0; i < 6; i++) {
            File f = new File("/sys/class/thermal/thermal_zone" + i + "/temp");
            if (!f.canRead()) continue;
            try (BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
                String line = br.readLine();
                if (line != null) {
                    float raw = Float.parseFloat(line.trim());
                    float c = raw > 1000f ? raw / 1000f : (raw > 150f ? raw / 10f : raw);
                    if (c > 15f && c < 110f) return c;
                }
            } catch (Throwable ignored) {}
        }
        return 34.0f;
    }

    /**
     * Frees launcher memory, trims runtime caches, and clears expired temp files.
     * @return array [freedMb, freeMbAfter]
     */
    public static int[] purgeRam(@NonNull Context context) {
        MemoryStats before = readMemoryStats(context);
        // Clean stale temp downloads older than 2 hours in cache
        try {
            if (Tools.DIR_CACHE != null && Tools.DIR_CACHE.isDirectory()) {
                long cutoff = System.currentTimeMillis() - 2L * 3600L * 1000L;
                File[] files = Tools.DIR_CACHE.listFiles();
                if (files != null) {
                    for (File f : files) {
                        if (f.isFile() && f.getName().endsWith(".tmp") && f.lastModified() < cutoff) {
                            //noinspection ResultOfMethodCallIgnored
                            f.delete();
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
        System.gc();
        System.runFinalization();
        System.gc();
        MemoryStats after = readMemoryStats(context);
        int freed = Math.max(0, after.freeMb - before.freeMb);
        Log.i(TAG, "RAM purge: before=" + before.freeMb + "MB after=" + after.freeMb + "MB (freed=" + freed + "MB)");
        return new int[]{freed, after.freeMb};
    }

    /** Applies real JVM flags, heap caps, and Minecraft options.txt tweaks prior to Java launch. */
    public static void applyPreJavaLaunch(@NonNull Context context, @Nullable File gameDir, @NonNull List<String> jvmArgs) {
        if (isPreLaunchPurge(context)) {
            purgeRam(context);
        }

        if (isAutoHeapGuard(context)) {
            MemoryStats stats = readMemoryStats(context);
            // Leave at least ~420MB headroom for Android SurfaceFlinger & OS
            int safeCeilingMb = Math.max(512, stats.freeMb - 420);
            int configuredMax = LauncherPreferences.PREF_RAM_ALLOCATION;
            int targetMax = Math.min(configuredMax, safeCeilingMb);
            if (targetMax < configuredMax) {
                Log.i(TAG, "Auto-Heap Guard clamped -Xmx from " + configuredMax + "M to " + targetMax + "M (free=" + stats.freeMb + "MB)");
                Iterator<String> it = jvmArgs.iterator();
                while (it.hasNext()) {
                    String a = it.next();
                    if (a.startsWith("-Xmx") || a.startsWith("-Xms")) it.remove();
                }
                jvmArgs.add("-Xms" + Math.max(256, targetMax / 2) + "M");
                jvmArgs.add("-Xmx" + targetMax + "M");
            }
        }

        if (isLowLatencyGc(context)) {
            // The bundled JVM (Internal-25) treats G1NewSizePercent as an experimental VM option,
            // and refuses to start the VM when it appears without this unlock before it.
            addFlagIfMissing(jvmArgs, "-XX:+UnlockExperimentalVMOptions", "-XX:+UnlockExperimentalVMOptions");
            addFlagIfMissing(jvmArgs, "-XX:+UseG1GC", "-XX:+Use");
            addFlagIfMissing(jvmArgs, "-XX:+ParallelRefProcEnabled", "-XX:+ParallelRefProcEnabled");
            addFlagIfMissing(jvmArgs, "-XX:MaxGCPauseMillis=30", "-XX:MaxGCPauseMillis=");
            addFlagIfMissing(jvmArgs, "-XX:G1NewSizePercent=25", "-XX:G1NewSizePercent=");
            addFlagIfMissing(jvmArgs, "-XX:G1ReservePercent=15", "-XX:G1ReservePercent=");
            addFlagIfMissing(jvmArgs, "-XX:InitiatingHeapOccupancyPercent=20", "-XX:InitiatingHeapOccupancyPercent=");
        }

        if (isTurboLaunch(context)) {
            addFlagIfMissing(jvmArgs, "-Dfml.ignoreInvalidMinecraftCertificates=true", "-Dfml.ignoreInvalidMinecraftCertificates");
            addFlagIfMissing(jvmArgs, "-Dfml.ignorePatchDiscrepancies=true", "-Dfml.ignorePatchDiscrepancies");
        }

        if (gameDir != null) {
            applyMinecraftOptionsOptimization(context, new File(gameDir, "options.txt"));
        }
    }

    /** Applies pre-launch cleanup and thermal checks before Rust Engine launch. */
    public static void applyPreRustLaunch(@NonNull Context context, @Nullable File rustDir) {
        if (isPreLaunchPurge(context)) {
            purgeRam(context);
        }
        if (rustDir != null) {
            applyMinecraftOptionsOptimization(context, new File(rustDir, "options.txt"));
        }
    }

    private static void addFlagIfMissing(List<String> args, String flag, String prefix) {
        for (String s : args) {
            if (s.startsWith(prefix)) return;
        }
        args.add(flag);
    }

    private static void applyMinecraftOptionsOptimization(@NonNull Context context, @NonNull File optionsFile) {
        String mode = getMode(context);
        float temp = readDeviceTempCelsius(context);
        boolean hot = isThermalProtection(context) && temp >= 42.0f;
        int fpsCap = getFpsCap(context);
        if (hot && (fpsCap == 0 || fpsCap > 60)) {
            fpsCap = 45;
            Log.w(TAG, "Thermal Protection active (" + temp + "C): capping FPS to " + fpsCap);
        }

        if (!optionsFile.exists()) return;
        try {
            Map<String, String> map = new LinkedHashMap<>();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(optionsFile), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    int colon = line.indexOf(':');
                    if (colon > 0) {
                        map.put(line.substring(0, colon), line.substring(colon + 1));
                    }
                }
            }
            if (fpsCap > 0) {
                map.put("maxFps", String.valueOf(fpsCap));
            } else if (MODE_ULTRA.equals(mode)) {
                map.put("maxFps", "260");
            }
            if (isMenuBlurDisabled(context)) {
                // Opening any menu redraws a blurred world/panorama behind it at full resolution;
                // on mobile this drops the frame rate far below the in-game one. Off by default.
                map.put("menuBackgroundBlurriness", "0");
            }
            if (MODE_ULTRA.equals(mode) || MODE_PVP.equals(mode)) {
                map.put("enableVsync", "false");
                if (isReduceParticles(context)) {
                    map.put("particles", "1"); // Decreased
                    map.put("renderClouds", "\"fast\"");
                    map.put("entityShadows", "false");
                }
            } else if (MODE_SAVER.equals(mode) || hot) {
                map.put("particles", "2"); // Minimal
                map.put("renderClouds", "\"off\"");
                map.put("entityShadows", "false");
                map.put("ao", "0");
            }
            StringBuilder out = new StringBuilder();
            for (Map.Entry<String, String> e : map.entrySet()) {
                out.append(e.getKey()).append(':').append(e.getValue()).append('\n');
            }
            try (FileOutputStream fos = new FileOutputStream(optionsFile)) {
                fos.write(out.toString().getBytes(StandardCharsets.UTF_8));
            }
        } catch (Throwable t) {
            Log.w(TAG, "Failed writing booster options.txt tweaks", t);
        }
    }

    public static void recordPlaytime(@NonNull Context context, @NonNull String key, long durationMs) {
        if (durationMs <= 0) return;
        SharedPreferences p = prefs(context);
        long prev = p.getLong("playtime_ms_" + key, 0L);
        int sessions = p.getInt("playtime_sessions_" + key, 0);
        p.edit()
         .putLong("playtime_ms_" + key, prev + durationMs)
         .putInt("playtime_sessions_" + key, sessions + 1)
         .putLong("playtime_last_" + key, System.currentTimeMillis())
         .apply();
    }

    public static long getPlaytimeMs(@NonNull Context context, @NonNull String key) {
        return prefs(context).getLong("playtime_ms_" + key, 0L);
    }

    /** Epoch millis of the last recorded session for {@code key}, or 0 when never played. */
    public static long getLastPlayedMs(@NonNull Context context, @NonNull String key) {
        return prefs(context).getLong("playtime_last_" + key, 0L);
    }

    public static int getSessionCount(@NonNull Context context, @NonNull String key) {
        return prefs(context).getInt("playtime_sessions_" + key, 0);
    }

    public static String formatPlaytime(long ms) {
        long totalMin = ms / 60000L;
        if (totalMin < 1) return "< 1m";
        long hours = totalMin / 60L;
        long mins = totalMin % 60L;
        if (hours == 0) return mins + "m";
        return String.format(Locale.US, "%dh %02dm", hours, mins);
    }

    public static String getSyncTimestamp(@NonNull Context context) {
        long ts = prefs(context).getLong("rust_account_sync_ts", 0L);
        if (ts == 0L) return "Not synced yet";
        return android.text.format.DateUtils.getRelativeTimeSpanString(ts).toString();
    }

    public static void markAccountSynced(@NonNull Context context, int count) {
        prefs(context).edit()
                .putLong("rust_account_sync_ts", System.currentTimeMillis())
                .putInt("rust_account_sync_count", count)
                .apply();
    }
}
