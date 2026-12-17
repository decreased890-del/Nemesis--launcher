package git.artdeell.nemesis.overlay;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;

import androidx.annotation.Nullable;

/**
 * The launcher's menu for the Rust edition, as a screen of its own above the game.
 *
 * <p>The game draws the EXTRA OPTIONS button on its title and menu screens and asks for this
 * screen through {@code StarlingActivity.openExtraOptions}. A NativeActivity owns its window's
 * surface, so no view drawn over the game is ever composited — not in the game's own window, not
 * in a window attached to it — while a screen of its own is a window Android draws like any
 * other. That is why the menu is one.</p>
 *
 * <p>The screen is translucent, so the game stays visible behind it, and it takes the whole
 * display exactly as the game does: no status bar or navigation bar stepping in front of it, and
 * no letterboxing around the camera cutout. The game keeps drawing behind it — it is this screen
 * that pauses the game's activity, and {@code StarlingActivity} answers that pause so the game
 * does not freeze while the menu is up.</p>
 */
public class ExtraOptionsActivity extends Activity {
    private InGameOverlay overlay;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        io.github.juanluci.starling.StarlingActivity.menuAbove(true);
        OverlayStatus.trace(this, "menu: opened");
        overlay = new InGameOverlay(new RustOverlayHost(this));
        overlay.attach();
        overlay.setCloseListener(this::finish);
        overlay.showPanelOnly();
        takeTheWholeDisplay();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        // Android puts the bars back when a window takes focus; the menu's window takes the whole
        // display, so they go straight back out.
        if (hasFocus) takeTheWholeDisplay();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (overlay != null && overlay.onActivityResult(requestCode, resultCode, data)) {
            return;
        }
    }

    @Override
    protected void onStop() {
        // Home or recents while the menu is up: this screen is going away without the game's
        // activity being resumed, so the game must be told to pause for real.
        OverlayStatus.trace(this, "menu: stopped (finishing: " + isFinishing() + ")");
        if (!isFinishing()) {
            io.github.juanluci.starling.StarlingActivity.menuAbove(false);
            io.github.juanluci.starling.StarlingActivity game =
                    io.github.juanluci.starling.StarlingActivity.liveInstance();
            if (game != null) game.pauseGame();
        }
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        OverlayStatus.trace(this, "menu: destroyed (finishing: " + isFinishing() + ")");
        io.github.juanluci.starling.StarlingActivity.menuAbove(false);
        if (overlay != null) {
            try {
                overlay.detach();
            } catch (Throwable ignored) {
                // The window is going away with the activity anyway.
            }
            overlay = null;
        }
        super.onDestroy();
    }

    /** The menu's window takes the whole display, as the game's does. */
    private void takeTheWholeDisplay() {
        Window window = getWindow();
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false);
            WindowInsetsController controller = window.getInsetsController();
            if (controller != null) {
                controller.hide(WindowInsets.Type.systemBars());
                controller.setSystemBarsBehavior(
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            window.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        }
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams attributes = window.getAttributes();
            attributes.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            window.setAttributes(attributes);
        }
    }
}
