package git.artdeell.nemesis.overlay;

import android.app.Activity;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import git.artdeell.nemesis.CustomControlsActivity;
import git.artdeell.nemesis.rust.JavaControlsConverter;
import git.artdeell.nemesis.services.RecordingService;
import git.artdeell.nemesis.services.RustRecordingService;

import java.io.File;

/**
 * Host bridge for Rust Edition (io.github.juanluci.starling).
 *
 * <p>The Rust game is a NativeActivity: there is no Java view hierarchy to hang the HUD on, the
 * engine draws the touch controls into the game frame itself. Consequently "without controls"
 * cannot exclude the HUD from a screen capture — it stays in the recording. The game directory
 * mirrors the game's own resolution: the shared Starling folder when storage is allowed and the
 * game moved there, otherwise the app's own files dir.
 */
public final class RustOverlayHost implements InGameOverlayHost {
    private final Activity activity;

    public RustOverlayHost(@NonNull Activity activity) {
        this.activity = activity;
    }

    @NonNull @Override public Activity activity() {
        return activity;
    }

    @Nullable @Override public View captureSurfaceView() {
        View decor = activity.getWindow().getDecorView();
        View found = findRenderView(decor);
        return found;
    }

    @Override public boolean hasJavaHud() {
        return false;
    }

    @Override public void setJavaHudVisible(boolean visible) {
        // The Rust engine renders its own HUD; nothing to toggle on the Java side.
    }

    @Nullable @Override public String applyAllScreens(boolean enabled) {
        // In-place flag edit on nemesis-touch.json: never clobbers a Rust-native profile,
        // applies on next game launch (the engine does not hot-reload it).
        return RustAllScreens.apply(activity, activity.getApplicationContext(), enabled);
    }

    @NonNull @Override public Class<? extends RecordingService> recordingService() {
        return RustRecordingService.class;
    }

    @NonNull @Override public File recordingDirectory() {
        File dir = new File(gameDirectory(), "recordings/rust");
        if (!dir.isDirectory()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return dir;
    }

    /** Same resolution rule as the game folder: shared Starling folder if usable, else own files. */
    @NonNull File gameDirectory() {
        try {
            String shared = io.github.juanluci.starling.StarlingActivity.sharedFolder(activity);
            if (shared != null) {
                File folder = new File(shared);
                boolean moved = new File(folder, "options.txt").exists()
                        || !new File(activity.getFilesDir(), "options.txt").exists();
                if (folder.isDirectory() && moved) {
                    return folder;
                }
            }
        } catch (Throwable t) {
            android.util.Log.w("NemesisOverlay", "Shared folder check failed", t);
        }
        return activity.getFilesDir();
    }

    @Override public void onDefaultLayoutApplied(@NonNull File file) {
        try {
            JavaControlsConverter.syncActiveControls(activity.getApplicationContext());
        } catch (Throwable t) {
            android.util.Log.w("NemesisOverlay", "Failed to re-sync touch layout", t);
        }
    }

    @NonNull @Override public QuickSettings quickSettings() {
        return new QuickSettings.RustQuickSettings(activity.getApplicationContext());
    }

    @NonNull @Override public Intent editControlsIntent() {
        Intent intent = new Intent(activity, CustomControlsActivity.class);
        // The editor is a screen of its own, in the launcher's process. Full-screen and opaque it
        // would stop the game's activity behind it — its surface goes with it, and coming back the
        // game is gone. Asked to keep the game behind it, the editor is translucent instead: the
        // game is only paused, keeps its surface, and keeps drawing, as it does under the menu.
        intent.putExtra(CustomControlsActivity.KEEP_GAME_BEHIND, true);
        return intent;
    }

    /**
     * The overlay belongs in the activity's own window.
     *
     * <p>The game itself draws the EXTRA OPTIONS button on its title and menu screens and asks
     * for this menu through {@code StarlingActivity.openExtraOptions}; the menu is an activity
     * whose window Android draws like any other, so the panel goes straight into its decor.</p>
     */
    @Override public boolean useFloatingWindow() {
        return false;
    }

    /** The game's window, which the menu screen leaves visible behind it: a screenshot reads it. */
    @Nullable @Override public android.view.Window captureWindow() {
        io.github.juanluci.starling.StarlingActivity game =
                io.github.juanluci.starling.StarlingActivity.liveInstance();
        return game == null ? null : game.getWindow();
    }

    /** The Rust edition's pages, wherever the panel is shown. */
    @Override public boolean useRustLayout() {
        return true;
    }

    /** Depth-first search for the surface/texture view the game renders into. */
    @Nullable private static View findRenderView(View view) {
        if (view instanceof android.view.SurfaceView || view instanceof android.view.TextureView) {
            return view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findRenderView(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }
}
