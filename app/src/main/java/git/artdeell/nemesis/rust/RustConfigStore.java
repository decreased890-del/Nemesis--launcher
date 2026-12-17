package git.artdeell.nemesis.rust;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;


/**
 * Reads and writes Starling/Rust's native configuration files ({@code android-launcher.json},
 * {@code options.txt}, {@code nemesis-graphics.txt}, and {@code nemesis-touch.json}) cleanly
 * across both private app storage and shared {@code /sdcard/Rust} storage.
 */
public final class RustConfigStore {
    private static final String TAG = "RustConfigStore";

    private final Context mContext;

    public RustConfigStore(@NonNull Context context) {
        mContext = context.getApplicationContext();
    }

    private List<File> roots() {
        List<File> list = new ArrayList<>(2);
        // The game's own folder first: a setting is read from where the game keeps it, so the
        // pages show the game's settings and not an older copy's.
        File primary = primaryRoot();
        list.add(primary);
        File other = primary.equals(mContext.getFilesDir()) ? adoptedSharedFolder() : mContext.getFilesDir();
        if (other != null && !other.equals(primary)) list.add(other);
        return list;
    }

    private File primaryRoot() {
        File shared = adoptedSharedFolder();
        return shared != null ? shared : mContext.getFilesDir();
    }

    /**
     * The shared folder, but only once the game plays in it. The engine moves the player's files
     * there at a start and adopts the folder from then on: it takes shared storage for the game
     * folder as soon as that folder holds {@code options.txt} (android.rs {@code game_folder}).
     * A setting written there by the launcher before the move made the folder look adopted with
     * none of the player's files in it, so the next start opened an empty game folder — no worlds,
     * no settings, default controls, as if the game had just been installed. Writing here waits
     * for the move; until then the app's own files are the game folder.
     */
    private File adoptedSharedFolder() {
        File shared = RustClientManager.sharedRustFolder(mContext);
        if (shared == null) return null;
        File own = mContext.getFilesDir();
        boolean adopted = new File(shared, "options.txt").isFile()
                || !new File(own, "options.txt").isFile();
        return adopted ? shared : null;
    }

    public File activeGameDir() {
        int profile = getProfile();
        File root = primaryRoot();
        return profile <= 0 ? root : new File(root, "profiles/profile-" + profile);
    }

    /** Every directory whose {@code nemesis-touch.json} the engine may read (mirrors the write path). */
    public List<File> activeGameDirs() {
        int profile = getProfile();
        List<File> dirs = new ArrayList<>(2);
        for (File r : roots()) {
            dirs.add(profile <= 0 ? r : new File(r, "profiles/profile-" + profile));
        }
        return dirs;
    }

    // ---- android-launcher.json ----

    private JSONObject readLauncherJson() {
        for (File r : new File[]{primaryRoot(), mContext.getFilesDir()}) {
            File f = new File(r, "android-launcher.json");
            if (f.isFile()) {
                try {
                    return new JSONObject(readUtf8(f));
                } catch (Throwable ignored) {}
            }
        }
        return new JSONObject();
    }

    private void writeLauncherJson(LauncherMutator mutator) {
        for (File r : roots()) {
            File f = new File(r, "android-launcher.json");
            JSONObject obj = new JSONObject();
            if (f.isFile()) {
                try {
                    obj = new JSONObject(readUtf8(f));
                } catch (Throwable ignored) {}
            }
            try {
                mutator.apply(obj);
                obj.put("open_directly", true);
                obj.put("onboarding", "complete");
                atomicWrite(f, obj.toString(2).getBytes(StandardCharsets.UTF_8));
            } catch (Throwable t) {
                Log.w(TAG, "Failed writing android-launcher.json", t);
            }
        }
    }

    private interface LauncherMutator {
        void apply(JSONObject obj) throws Exception;
    }

    public String getRenderer() {
        return readLauncherJson().optString("renderer", "vulkan-compatibility");
    }

    public void setRenderer(String mode) {
        writeLauncherJson(o -> o.put("renderer", mode));
        String api = "open-gl".equals(mode) ? "opengl" : "auto";
        setGraphicsValue("graphicsApi", api);
    }

    public int getResolutionScale() {
        String val = getGraphicsValue("resolutionScale", "100");
        try {
            return Math.max(25, Math.min(200, Integer.parseInt(val.trim())));
        } catch (NumberFormatException e) {
            return 100;
        }
    }

    public void setResolutionScale(int percent) {
        int clamped = Math.max(25, Math.min(200, percent));
        setGraphicsValue("resolutionScale", String.valueOf(clamped));
        updateTouchJson(o -> o.put("resolution_scale_percent", Math.max(25, Math.min(100, clamped))));
    }

    public int getDisplayHz() {
        return readLauncherJson().optInt("display_hz", 0);
    }

    public void setDisplayHz(int hz) {
        writeLauncherJson(o -> o.put("display_hz", hz));
    }

    public boolean isImmersive() {
        return readLauncherJson().optBoolean("immersive", false);
    }

    public void setImmersive(boolean v) {
        writeLauncherJson(o -> o.put("immersive", v));
    }

    public boolean isAvoidCutout() {
        return readLauncherJson().optBoolean("avoid_cutout", false);
    }

    public void setAvoidCutout(boolean v) {
        writeLauncherJson(o -> o.put("avoid_cutout", v));
        setOption("starlingDisplayCutout", v ? "1" : "0");
    }

    public String getOrientation() {
        return readLauncherJson().optString("orientation", "landscape");
    }

    public void setOrientation(String orientation) {
        writeLauncherJson(o -> o.put("orientation", orientation));
    }

    public int getProfile() {
        return Math.max(0, Math.min(4, readLauncherJson().optInt("profile", 0)));
    }

    public void setProfile(int profile) {
        int clamped = Math.max(0, Math.min(4, profile));
        writeLauncherJson(o -> o.put("profile", clamped));
    }

    public int getUiScalePercent() {
        return readLauncherJson().optInt("ui_scale_percent", 0);
    }

    public void setUiScalePercent(int pct) {
        writeLauncherJson(o -> o.put("ui_scale_percent", pct));
    }

    public int getWorkerLimit() {
        return readLauncherJson().optInt("worker_limit", 0);
    }

    public void setWorkerLimit(int workers) {
        int clamped = Math.max(0, Math.min(16, workers));
        writeLauncherJson(o -> o.put("worker_limit", clamped));
        if (clamped > 0) setGraphicsValue("workers", String.valueOf(clamped));
    }

    public int getCacheBudgetMib() {
        return readLauncherJson().optInt("cache_budget_mib", 512);
    }

    public void setCacheBudgetMib(int mib) {
        writeLauncherJson(o -> o.put("cache_budget_mib", Math.max(128, Math.min(4096, mib))));
    }

    public String getQuickJoinServer() {
        return readLauncherJson().optString("server", "");
    }

    public void setQuickJoinServer(String server) {
        writeLauncherJson(o -> o.put("server", server == null ? "" : server.trim()));
    }

    public boolean isDisableLauncherAnimations() {
        return readLauncherJson().optBoolean("disable_launcher_animations", false);
    }

    public void setDisableLauncherAnimations(boolean v) {
        writeLauncherJson(o -> o.put("disable_launcher_animations", v));
    }

    public boolean isDisableGameAnimations() {
        return readLauncherJson().optBoolean("disable_game_animations", false);
    }

    public void setDisableGameAnimations(boolean v) {
        writeLauncherJson(o -> o.put("disable_game_animations", v));
        if (v) {
            setGraphicsValue("animatedTextures", "false");
            setOption("menuBackgroundBlurriness", "0");
        }
        updateTouchJson(o -> o.put("disable_game_animations", v));
    }

    public boolean isSuperPerfMode() {
        return readLauncherJson().optBoolean("super_perf_mode", false);
    }

    public void setSuperPerfMode(boolean v) {
        writeLauncherJson(o -> {
            o.put("super_perf_mode", v);
            if (v) o.put("battery_perf_mode", false);
        });
    }

    public boolean isBatteryPerfMode() {
        return readLauncherJson().optBoolean("battery_perf_mode", false);
    }

    public void setBatteryPerfMode(boolean v) {
        writeLauncherJson(o -> {
            o.put("battery_perf_mode", v);
            if (v) o.put("super_perf_mode", false);
        });
    }

    public boolean isMaxFpsMode() {
        return readLauncherJson().optBoolean("max_fps_mode", false);
    }

    public void setMaxFpsMode(boolean v) {
        writeLauncherJson(o -> o.put("max_fps_mode", v));
        if (v) {
            setOption("maxFps", "260");
            setOption("enableVsync", "false");
        }
    }

    public boolean isZeroLatencyTouch() {
        return readLauncherJson().optBoolean("zero_latency_touch", true);
    }

    public void setZeroLatencyTouch(boolean v) {
        writeLauncherJson(o -> o.put("zero_latency_touch", v));
    }

    public boolean isFastChunkUpload() {
        return readLauncherJson().optBoolean("fast_chunk_upload", true);
    }

    public void setFastChunkUpload(boolean v) {
        writeLauncherJson(o -> o.put("fast_chunk_upload", v));
        setGraphicsValue("uploadBudgetKiB", v ? "4096" : "1024");
    }

    public boolean isPerformanceHints() {
        return readLauncherJson().optBoolean("performance_hints", false);
    }

    public void setPerformanceHints(boolean v) {
        writeLauncherJson(o -> o.put("performance_hints", v));
    }

    public boolean isGpuProfile() {
        return readLauncherJson().optBoolean("gpu_profile", false);
    }

    public void setGpuProfile(boolean v) {
        writeLauncherJson(o -> o.put("gpu_profile", v));
    }

    public boolean isExperimentalLeafCulling() {
        return readLauncherJson().optBoolean("experimental_leaf_culling", false);
    }

    public void setExperimentalLeafCulling(boolean v) {
        writeLauncherJson(o -> o.put("experimental_leaf_culling", v));
        setGraphicsValue("leafCulling", v ? "true" : "false");
    }

    public boolean isRecordPerformance() {
        return readLauncherJson().optBoolean("record_performance", false);
    }

    public void setRecordPerformance(boolean v) {
        writeLauncherJson(o -> o.put("record_performance", v));
    }

    public String getInputHost() {
        return readLauncherJson().optString("input_host", "auto");
    }

    public void setInputHost(String host) {
        writeLauncherJson(o -> o.put("input_host", host));
        updateTouchJson(o -> o.put("input_selection", host));
    }

    public boolean isKeypadControls() {
        return readLauncherJson().optBoolean("keypad_controls", false);
    }

    public void setKeypadControls(boolean v) {
        writeLauncherJson(o -> o.put("keypad_controls", v));
    }


    // ---- options.txt & nemesis-graphics.txt ----

    public String getOption(String key, String def) {
        return readKvFile("options.txt").getOrDefault(key, def);
    }

    public int getOptionInt(String key, int def, int min, int max) {
        try {
            int val = Integer.parseInt(getOption(key, String.valueOf(def)).trim());
            return Math.max(min, Math.min(max, val));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    public boolean getOptionBool(String key, boolean def) {
        String v = getOption(key, def ? "true" : "false").trim().toLowerCase(Locale.ROOT);
        if ("true".equals(v)) return true;
        if ("false".equals(v)) return false;
        return def;
    }

    public void setOption(String key, String value) {
        writeKvFile("options.txt", key, value);
    }

    public String getGraphicsValue(String key, String def) {
        return readKvFile("nemesis-graphics.txt").getOrDefault(key, def);
    }

    public void setGraphicsValue(String key, String value) {
        writeKvFile("nemesis-graphics.txt", key, value);
    }

    private Map<String, String> readKvFile(String name) {
        for (File dir : activeGameDirs()) {
            File f = new File(dir, name);
            if (f.isFile()) {
                return parseKv(readUtf8(f));
            }
        }
        return new LinkedHashMap<>();
    }

    private void writeKvFile(String name, String key, String value) {
        for (File dir : activeGameDirs()) {
            if (!dir.isDirectory()) {
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
            }
            File f = new File(dir, name);
            Map<String, String> map = f.isFile() ? parseKv(readUtf8(f)) : new LinkedHashMap<>();
            map.put(key, value);
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, String> entry : map.entrySet()) {
                sb.append(entry.getKey()).append(':').append(entry.getValue()).append('\n');
            }
            try {
                atomicWrite(f, sb.toString().getBytes(StandardCharsets.UTF_8));
            } catch (Throwable t) {
                Log.w(TAG, "Failed writing " + name, t);
            }
        }
    }

    private static Map<String, String> parseKv(String text) {
        Map<String, String> map = new LinkedHashMap<>();
        if (text == null) return map;
        String[] lines = text.split("\n");
        for (String line : lines) {
            String trimmed = line.replace("\r", "");
            int idx = trimmed.indexOf(':');
            if (idx > 0) {
                map.put(trimmed.substring(0, idx), trimmed.substring(idx + 1));
            }
        }
        return map;
    }

    // ---- nemesis-touch.json ----

    private JSONObject readTouchJson() {
        for (File dir : activeGameDirs()) {
            File f = new File(dir, "nemesis-touch.json");
            if (f.isFile()) {
                try {
                    return new JSONObject(readUtf8(f));
                } catch (Throwable ignored) {}
            }
        }
        return new JSONObject();
    }

    private interface TouchMutator {
        void apply(JSONObject obj) throws Exception;
    }

    public void updateTouchJson(TouchMutator mutator) {
        for (File dir : activeGameDirs()) {
            if (!dir.isDirectory()) {
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
            }
            File f = new File(dir, "nemesis-touch.json");
            JSONObject obj = new JSONObject();
            if (f.isFile()) {
                try {
                    obj = new JSONObject(readUtf8(f));
                } catch (Throwable ignored) {}
            }
            try {
                mutator.apply(obj);
                atomicWrite(f, obj.toString(2).getBytes(StandardCharsets.UTF_8));
            } catch (Throwable t) {
                Log.w(TAG, "Failed updating nemesis-touch.json", t);
            }
        }
    }

    public float getTouchSensitivity() {
        return (float) readTouchJson().optDouble("sensitivity", 1.0);
    }

    public void setTouchSensitivity(float sens) {
        float clamped = Math.max(0.10f, Math.min(3.00f, sens));
        updateTouchJson(o -> {
            o.put("sensitivity", clamped);
            o.put("virtual_mouse_sensitivity", clamped);
        });
    }

    /** Single-key writer for the touch (look) sensitivity only. */
    public void setLookSensitivity(float sens) {
        float clamped = Math.max(0.10f, Math.min(3.00f, sens));
        updateTouchJson(o -> o.put("sensitivity", clamped));
    }

    /** The virtual-mouse (aim) sensitivity, tracked separately from touch look speed. */
    public float getVirtualMouseSensitivity() {
        return (float) readTouchJson().optDouble("virtual_mouse_sensitivity", 1.0);
    }

    public void setVirtualMouseSensitivity(float sens) {
        float clamped = Math.max(0.10f, Math.min(3.00f, sens));
        updateTouchJson(o -> o.put("virtual_mouse_sensitivity", clamped));
    }

    public float getButtonScale() {
        return (float) readTouchJson().optDouble("button_scale", 1.0);
    }

    public void setButtonScale(float scale) {
        float clamped = Math.max(0.50f, Math.min(2.00f, scale));
        updateTouchJson(o -> o.put("button_scale", clamped));
    }

    public boolean isGyroEnabled() {
        return readTouchJson().optBoolean("gyroscope", false);
    }

    public void setGyroEnabled(boolean enabled) {
        updateTouchJson(o -> o.put("gyroscope", enabled));
    }

    public float getGyroSensitivity() {
        return (float) readTouchJson().optDouble("gyro_sensitivity", 1.0);
    }

    public void setGyroSensitivity(float sens) {
        float clamped = Math.max(0.10f, Math.min(3.00f, sens));
        updateTouchJson(o -> o.put("gyro_sensitivity", clamped));
    }

    public boolean isVirtualMouseEnabled() {
        return readTouchJson().optBoolean("virtual_mouse_enabled", true);
    }

    public void setVirtualMouseEnabled(boolean enabled) {
        updateTouchJson(o -> {
            o.put("virtual_mouse_enabled", enabled);
            o.put("virtual_mouse_hidden", !enabled);
        });
    }

    public boolean isSplitControls() {
        return readTouchJson().optBoolean("split_controls", true);
    }

    public void setSplitControls(boolean enabled) {
        updateTouchJson(o -> o.put("split_controls", enabled));
    }

    public void applyTouchOpacityMultiplier(float opacityMultiplier) {
        float clamped = Math.max(0.15f, Math.min(1.0f, opacityMultiplier));
        updateTouchJson(o -> {
            JSONArray btns = o.optJSONArray("custom_buttons");
            if (btns != null) {
                for (int i = 0; i < btns.length(); i++) {
                    JSONObject b = btns.optJSONObject(i);
                    if (b == null) continue;
                    JSONArray layouts = b.optJSONArray("layouts");
                    if (layouts == null) continue;
                    for (int l = 0; l < layouts.length(); l++) {
                        JSONObject p = layouts.optJSONObject(l);
                        if (p != null) p.put("opacity", clamped);
                    }
                }
            }
        });
    }

    // ---- Helpers ----

    @NonNull
    private static String readUtf8(File f) {
        try (FileInputStream in = new FileInputStream(f);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return "";
        }
    }

    private static void atomicWrite(File target, byte[] bytes) throws Exception {
        File parent = target.getParentFile();
        if (parent != null && !parent.isDirectory()) {
            //noinspection ResultOfMethodCallIgnored
            parent.mkdirs();
        }
        File part = new File(target.getPath() + ".part");
        try (FileOutputStream fos = new FileOutputStream(part)) {
            fos.write(bytes);
        }
        if (target.exists() && !target.delete()) {
            throw new IllegalStateException("Could not replace " + target.getName());
        }
        if (!part.renameTo(target)) {
            throw new IllegalStateException("Could not rename " + target.getName());
        }
    }
}
