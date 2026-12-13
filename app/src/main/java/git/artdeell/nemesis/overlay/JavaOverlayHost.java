package git.artdeell.nemesis.overlay;

import android.app.Activity;
import android.content.Intent;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import git.artdeell.nemesis.CustomControlsActivity;
import git.artdeell.nemesis.game.GameActivity;
import git.artdeell.nemesis.game.GameView;
import git.artdeell.nemesis.input.ControlLayout;
import git.artdeell.nemesis.instances.Instance;
import git.artdeell.nemesis.instances.Instances;
import git.artdeell.nemesis.services.GameRecordingService;
import git.artdeell.nemesis.services.RecordingService;

import java.io.File;

/** Host bridge for the Java (Minecraft) edition. */
public final class JavaOverlayHost implements InGameOverlayHost {
    private final GameActivity activity;
    private final GameView gameView;
    private final ControlLayout controlLayout;

    public JavaOverlayHost(@NonNull GameActivity activity,
                           @NonNull GameView gameView,
                           @NonNull ControlLayout controlLayout) {
        this.activity = activity;
        this.gameView = gameView;
        this.controlLayout = controlLayout;
    }

    @NonNull @Override public Activity activity() {
        return activity;
    }

    @Nullable @Override public View captureSurfaceView() {
        return gameView.getCaptureSurfaceView();
    }

    @Override public boolean hasJavaHud() {
        return true;
    }

    @Override public void setJavaHudVisible(boolean visible) {
        controlLayout.setControlVisible(visible);
    }

    @Nullable @Override public String applyAllScreens(boolean enabled) {
        // Re-run visibility with the new gate; Java applies it live.
        controlLayout.setControlVisible(controlLayout.areControlVisible());
        return null;
    }

    @NonNull @Override public Class<? extends RecordingService> recordingService() {
        return GameRecordingService.class;
    }

    @NonNull @Override public File recordingDirectory() {
        Instance instance = Instances.loadSelectedInstance();
        File gameDir = instance != null ? instance.getGameDirectory()
                : new File(git.artdeell.nemesis.Tools.DIR_GAME_NEW);
        File dir = new File(gameDir, "recordings/java");
        if (!dir.isDirectory()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return dir;
    }

    @Override public void onDefaultLayoutApplied(@NonNull File file) {
        try {
            controlLayout.loadLayout(file.getAbsolutePath());
        } catch (Exception e) {
            // Broken preset after validation races: keep the toast from the overlay and log here.
            android.util.Log.w("NemesisOverlay", "Failed to load layout into HUD", e);
        }
    }

    @NonNull @Override public QuickSettings quickSettings() {
        return new QuickSettings.JavaQuickSettings();
    }

    @NonNull @Override public Intent editControlsIntent() {
        return new Intent(activity, CustomControlsActivity.class);
    }

    @Override public boolean useFloatingWindow() {
        return false;
    }
}
