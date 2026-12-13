package git.artdeell.nemesis.overlay;

import android.app.Activity;
import android.content.Intent;
import android.view.View;
import android.view.Window;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import git.artdeell.nemesis.services.RecordingService;

import java.io.File;

/**
 * Edition bridge for {@link InGameOverlay}: one implementation per game path
 * ({@code JavaOverlayHost} for the Minecraft/Java game, {@code RustOverlayHost} for Rust Edition),
 * so the overlay itself is a single shared implementation.
 */
public interface InGameOverlayHost {
    @NonNull Activity activity();

    /**
     * Whether the menu is a window of its own, above the game's. The Rust edition's game is a
     * NativeActivity: it takes its window's surface, so nothing added to its view hierarchy is
     * ever drawn, and an activity of its own would pause the game behind it. A window above the
     * game's is drawn, and the game keeps drawing underneath. The Java edition's menu shares the
     * game's own window, so it has no window of its own.
     */
    default boolean useDialogWindow() {
        return false;
    }

    /** The view that renders the game (SurfaceView/TextureView), used for screenshots. */
    @Nullable View captureSurfaceView();

    /**
     * The window the game renders into, when it is not this menu's own. The Rust edition's menu
     * is a screen of its own, so a screenshot reads the game's window behind it; the Java
     * edition's menu shares the game's window, so it has none to offer.
     */
    @Nullable default Window captureWindow() {
        return null;
    }

    /** True on Java, where the control buttons are separate Java views above the game surface. */
    boolean hasJavaHud();

    /** Java: show/hide the control layout. Rust: no-op (engine renders its own HUD). */
    void setJavaHudVisible(boolean visible);

    /**
     * Edition-specific work for the "show controls on all screens" toggle. The preference itself
     * is stored by the overlay; this hook refreshes the edition's state (Java: re-apply visibility
     * now; Rust: regenerate nemesis-touch.json) and may return a one-line hint to toast.
     */
    @Nullable String applyAllScreens(boolean enabled);

    /** Directory recordings are written into ({@code recording/} inside the game directory). */
    @NonNull File recordingDirectory();

    /** The recorder component for this edition's process ({@code :game} / {@code :rustgame}). */
    @NonNull Class<? extends RecordingService> recordingService();

    /** Apply the chosen default layout path; the overlay already validated it loads. */
    void onDefaultLayoutApplied(@NonNull File file);

    /** Quick settings + sensitivity backend for this edition. */
    @NonNull QuickSettings quickSettings();

    /** Intent for the exact in-game control editor (shared: CustomControlsActivity). */
    @NonNull Intent editControlsIntent();

    /**
     * True when the game surface cannot compose with the decor view hierarchy (a NativeActivity,
     * e.g. Rust Edition): the overlay then installs itself as its own sub-panel window on top of
     * the activity window instead of as a child of the decor view, which the game keeps drawing
     * over. Java editions keep the historical decor-view path ({@code false}).
     */
    boolean useFloatingWindow();

    /**
     * Whether the panel is the Rust edition's: its pages carry the settings that only the Rust
     * game has. Follows the window by default, so the Java edition keeps its own layout.
     */
    default boolean useRustLayout() {
        return useFloatingWindow();
    }
}
