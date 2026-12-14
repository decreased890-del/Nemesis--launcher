package git.artdeell.nemesis.overlay;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONObject;

import git.artdeell.nemesis.rust.RustConfigStore;

import java.util.List;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Rust Edition's "Show controls on all screens", applied in place on {@code nemesis-touch.json}.
 *
 * <p>Unlike Java there is no view gate to bypass: the engine reads the touch profile once at game
 * start. Regenerating it from the Java layout would clobber a player's Rust-native profile when
 * control sync is disabled, so instead this edits the flags directly and remembers exactly what it
 * changed in a sidecar ({@code nemesis-touch.overlay-forced.json}). Toggling off restores the
 * recorded values, so nothing else in the file — names, order, sizes, styles — is ever rewritten.
 *
 * <p>Applies on the next game launch; the engine does not reload its touch profile mid-run.
 */
public final class RustAllScreens {
    private static final String TOUCH = "nemesis-touch.json";
    private static final String SIDECAR = "nemesis-touch.overlay-forced.json";

    private RustAllScreens() {}

    /**
     * Edits every {@code nemesis-touch.json} the engine may read (the private files dir and, when a
     * storage-enabled profile is active, the shared folder and profile subdirectories) — the same
     * spread {@link RustConfigStore#updateTouchJson} writes, so all engine-visible copies update.
     * One sidecar per directory keeps restore honest per file.
     */
    @Nullable
    public static String apply(@NonNull android.content.Context context, boolean enable) {
        RustConfigStore store = new RustConfigStore(context.getApplicationContext());
        List<File> dirs = store.activeGameDirs();
        boolean failed = false;
        for (File dir : dirs) {
            File touch = new File(dir, TOUCH);
            if (!touch.isFile()) continue;
            try {
                JSONObject root = new JSONObject(readUtf8(touch));
                if (enable) {
                    forceAll(root, dir);
                } else {
                    restoreAll(root, dir);
                }
                writeAtomic(touch, root.toString(2).getBytes(StandardCharsets.UTF_8));
            } catch (Throwable t) {
                android.util.Log.w("NemesisOverlay", "Failed to update nemesis-touch.json in " + dir, t);
                failed = true;
            }
        }
        if (failed) {
            return context.getString(git.artdeell.nemesis.R.string.overlay_all_screens_failed);
        }
        // Nothing was written yet: the sync path (JavaControlsConverter) honors the same pref,
        // so the first generated profile will carry the flags.
        return context.getString(git.artdeell.nemesis.R.string.overlay_all_screens_rust_hint);
    }

    // ------------------------------------------------------------------ force

    private static void forceAll(JSONObject root, File gameDir) throws Exception {
        JSONArray buttons = root.optJSONArray("custom_buttons");
        JSONArray priorButtons = new JSONArray();
        if (buttons != null) {
            for (int i = 0; i < buttons.length(); i++) {
                JSONObject btn = buttons.optJSONObject(i);
                if (btn == null) continue;
                JSONArray priorPlacements = new JSONArray();
                JSONArray layouts = btn.optJSONArray("layouts");
                if (layouts != null) {
                    for (int j = 0; j < layouts.length(); j++) {
                        JSONObject placement = layouts.optJSONObject(j);
                        if (placement == null) continue;
                        JSONObject prior = new JSONObject();
                        prior.put("index", j);
                        prior.put("visible_in_game", placement.optBoolean("visible_in_game", true));
                        prior.put("visible_in_menu", placement.optBoolean("visible_in_menu", false));
                        priorPlacements.put(prior);
                        placement.put("visible_in_game", true);
                        placement.put("visible_in_menu", true);
                    }
                }
                JSONObject record = new JSONObject();
                record.put("index", i);
                record.put("always_visible", btn.optBoolean("always_visible", false));
                record.put("placements", priorPlacements);
                priorButtons.put(record);
                btn.put("always_visible", true);
            }
        }

        // Every built-in control lives in the top-level "layouts" grid (one row per movement
        // mode, one slot per control). All of them are forced: the joystick alone left the rest
        // of the controls — jump, use, inventory, the menu buttons — off the screens the switch
        // names, which is what "no controls on the title screen" reported.
        JSONArray topLayouts = root.optJSONArray("layouts");
        JSONArray priorJoystick = new JSONArray();
        if (topLayouts != null) {
            for (int row = 0; row < topLayouts.length(); row++) {
                JSONArray cols = topLayouts.optJSONArray(row);
                if (cols == null) continue;
                for (int col = 0; col < cols.length(); col++) {
                    JSONObject placement = cols.optJSONObject(col);
                    if (placement == null) continue;
                    JSONObject prior = new JSONObject();
                    prior.put("row", row);
                    prior.put("col", col);
                    prior.put("visible_in_game", placement.optBoolean("visible_in_game", true));
                    prior.put("visible_in_menu", placement.optBoolean("visible_in_menu", false));
                    priorJoystick.put(prior);
                    placement.put("visible_in_game", true);
                    placement.put("visible_in_menu", true);
                }
            }
        }

        // Never overwrite an existing sidecar: if the game or the sync path regenerated
        // nemesis-touch.json while the force was active, the sidecar still holds the true pre-force
        // values, and overwriting it here would restore forced values instead of the player's.
        File sidecarFile = new File(gameDir, SIDECAR);
        if (!sidecarFile.isFile()) {
            JSONObject sidecar = new JSONObject();
            sidecar.put("buttons", priorButtons);
            sidecar.put("layouts", priorJoystick);
            writeAtomic(sidecarFile, sidecar.toString(2).getBytes(StandardCharsets.UTF_8));
        } else {
            // An earlier build wrote the joystick's flags down alone, so the rest of the controls
            // were forced without a record of what they were. The record is completed from the
            // file as it is now — which is still before they were forced, since this is the first
            // start that forces them — so switching this off puts every control back.
            JSONObject sidecar = new JSONObject(readUtf8(sidecarFile));
            if (!sidecar.has("layouts")) {
                sidecar.put("layouts", priorJoystick);
                writeAtomic(sidecarFile, sidecar.toString(2).getBytes(StandardCharsets.UTF_8));
            }
        }
    }

    // ------------------------------------------------------------------ restore

    private static void restoreAll(JSONObject root, File gameDir) throws Exception {
        File sidecarFile = new File(gameDir, SIDECAR);
        if (!sidecarFile.isFile()) {
            // We never forced anything on this install: leave the file untouched.
            return;
        }
        JSONObject sidecar = new JSONObject(readUtf8(sidecarFile));

        JSONArray buttons = root.optJSONArray("custom_buttons");
        JSONArray priorButtons = sidecar.optJSONArray("buttons");
        if (buttons != null && priorButtons != null) {
            for (int i = 0; i < priorButtons.length(); i++) {
                JSONObject record = priorButtons.optJSONObject(i);
                if (record == null) continue;
                int index = record.optInt("index", -1);
                JSONObject btn = index >= 0 ? buttons.optJSONObject(index) : null;
                if (btn == null) continue;
                btn.put("always_visible", record.optBoolean("always_visible", false));
                JSONArray layouts = btn.optJSONArray("layouts");
                JSONArray priorPlacements = record.optJSONArray("placements");
                if (layouts == null || priorPlacements == null) continue;
                for (int j = 0; j < priorPlacements.length(); j++) {
                    JSONObject prior = priorPlacements.optJSONObject(j);
                    if (prior == null) continue;
                    JSONObject placement = layouts.optJSONObject(prior.optInt("index", -1));
                    if (placement == null) continue;
                    placement.put("visible_in_game", prior.optBoolean("visible_in_game", true));
                    placement.put("visible_in_menu", prior.optBoolean("visible_in_menu", false));
                }
            }
        }

        JSONArray topLayouts = root.optJSONArray("layouts");
        // "joystick" is what an earlier build called the same list, and held slot 0 only.
        JSONArray priorJoystick = sidecar.optJSONArray("layouts");
        if (priorJoystick == null) priorJoystick = sidecar.optJSONArray("joystick");
        if (topLayouts != null && priorJoystick != null) {
            for (int i = 0; i < priorJoystick.length(); i++) {
                JSONObject prior = priorJoystick.optJSONObject(i);
                if (prior == null) continue;
                JSONArray cols = topLayouts.optJSONArray(prior.optInt("row", -1));
                if (cols == null) continue;
                JSONObject placement = cols.optJSONObject(prior.optInt("col", 0));
                if (placement == null) continue;
                placement.put("visible_in_game", prior.optBoolean("visible_in_game", true));
                placement.put("visible_in_menu", prior.optBoolean("visible_in_menu", false));
            }
        }

        //noinspection ResultOfMethodCallIgnored
        sidecarFile.delete();
    }

    private static String readUtf8(File file) throws IOException {
        InputStream in = new FileInputStream(file);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            try { in.close(); } catch (IOException ignored) {}
        }
    }

    /** Same write pattern as RustConfigStore#atomicWrite (java.io only; minSdk is 21). */
    private static void writeAtomic(File target, byte[] bytes) throws IOException {
        File part = new File(target.getPath() + ".part");
        try (FileOutputStream fos = new FileOutputStream(part)) {
            fos.write(bytes);
        }
        if (target.exists() && !target.delete()) {
            throw new IOException("Could not replace " + target.getName());
        }
        if (!part.renameTo(target)) {
            throw new IOException("Could not rename " + target.getName());
        }
    }
}
