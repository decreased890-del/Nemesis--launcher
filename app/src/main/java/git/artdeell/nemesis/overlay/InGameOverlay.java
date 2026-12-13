package git.artdeell.nemesis.overlay;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;
import android.graphics.Point;
import android.media.projection.MediaProjectionManager;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.os.Build;
import android.graphics.PixelFormat;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.app.AlertDialog;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import git.artdeell.nemesis.NemesisApplication;
import git.artdeell.nemesis.R;
import git.artdeell.nemesis.Tools;
import git.artdeell.nemesis.input.LayoutConverter;
import git.artdeell.nemesis.prefs.LauncherPreferences;
import git.artdeell.nemesis.game.platform.Platform;
import git.artdeell.nemesis.game.platform.input.PlatformGrabListener;
import git.artdeell.nemesis.services.RecordingService;

import java.io.File;
import java.io.IOException;
import java.util.Locale;

/**
 * The in-game Nemesis overlay: a floating sword FAB over the game plus a panel with Menu /
 * Overlay tabs. Identical for both game editions — the only edition differences live behind
 * {@link InGameOverlayHost}.
 *
 * <p>Menu tab: Controls (edit layout / choose default / show on all screens), Quick settings
 * (FPS, shaders, render distance), Screenshot (one tap to gallery), Screen recorder
 * (resolution/FPS chips + capture mode), Sensitivity (look/aim). Overlay tab: FAB opacity, size
 * and a session-only "hide button".
 *
 * <p>Recordings are MediaProjection captures written into {@code recording/} inside the game
 * directory. Screenshots go to {@code Pictures/Nemesis}.
 */
public final class InGameOverlay {
    private static final String PREF_ALL_SCREENS = "overlayAllScreens";
    private static final String PREF_CAPTURE_WITH = "overlayCaptureWithControls";
    private static final String PREF_REC_RES = "overlayRecRes";
    private static final String PREF_REC_FPS = "overlayRecFps";
    private static final String PREF_OPACITY = "overlayOpacity";
    private static final String PREF_SCALE = "overlayScale";
    private static final String PREF_FAB_X = "overlayFabX";
    private static final String PREF_FAB_Y = "overlayFabY";
    private static final String PREF_PANEL_X = "overlayPanelX";
    private static final String PREF_PANEL_Y = "overlayPanelY";

    /** Request code for the MediaProjection consent prompt routed through onActivityResult. */
    public static final int REQUEST_CAPTURE = 0x4F43; // 'OC'; clear of the activities' own codes (1, 2, 4101)

    private static final int[] RES_VALUES = {480, 720, 1080, 1440};
    private static final int[] FPS_VALUES = {30, 60, 90, 120, 144};

    @NonNull private final InGameOverlayHost host;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private FrameLayout root;
    private View fab;
    private View fabRecDot;
    private View panel;
    private View closeButton;

    private LinearLayout tabMenu, tabOverlay;
    private TextView tabMenuText, tabOverlayText;
    private View tabMenuIndicator, tabOverlayIndicator;

    private LinearLayout pageMenu, pageControls, pageQuickSettings, pageRecorder, pageSensitivity, pageOverlayTab;

    private TextView qsCaption;
    private TextView recState;
    private TextView recordButton;

    private volatile boolean isAttached;
    private int restoreAttempts;
    private boolean isOpen;
    private boolean sessionFabHidden;
    /** How many times the floating panel failed to attach before falling back to the decor. */
    private int attachRetries;
    private boolean rustHudNoteShown;
    /** True once the overlay window was added through the WindowManager (Rust/NativeActivity path). */
    private boolean floatingWindow;

    /** Asked to close the menu; the activity that is only the menu finishes then. */
    private Runnable closeListener;

    /** True when this overlay is a screen of its own: no floating button, the panel is the menu. */
    private boolean menuOnly;

    /** The menu's window, when the menu is a window of its own above the game. */
    private Dialog menuDialog;

    /**
     * True while the overlay is a window of its own, sized to what it shows. Such a window is
     * touchable only where it is: the rest of the screen belongs to the game, so the overlay is
     * never laid out edge to edge and its button is not dragged (it would leave the window and
     * be clipped); it sits at the top right, where the player expects it.
     */
    private boolean windowOverlay;
    private WindowManager windowManager;

    private int recRes = 720;
    private int recFps = 60;
    private boolean captureWith = true;

    /**
     * Whether this edition has its own in-game chrome, in which case the button steps aside while
     * the game holds the mouse. Decided once in {@link #attach()}: the grab listener is created
     * as a field initializer, before the constructor has handed over the host.
     */
    private boolean hideWhileGrabbing;

    private final Runnable recordingPoller = new Runnable() {
        @Override public void run() {
            if (!isAttached) return;
            refreshRecordingUi();
            if (RecordingService.isRecording()) {
                mainHandler.postDelayed(this, 700);
            }
        }
    };

    public InGameOverlay(@NonNull InGameOverlayHost host) {
        this.host = host;
    }

    public void attach() {
        if (isAttached) return;
        hideWhileGrabbing = host.hasJavaHud();
        // Marked at once: the window attempt below may be retried from a posted message, and a
        // retry that sees this still false believes the overlay was detached and quietly gives up.
        isAttached = true;
        Activity activity = host.activity();

        // Two editions, two ways in. The Rust edition gets the Minecraft EXTRA OPTIONS button;
        // the Java edition keeps the floating button it has always had, untouched.
        root = (FrameLayout) LayoutInflater.from(activity).inflate(
                host.useRustLayout() ? R.layout.view_in_game_overlay_rust
                        : R.layout.view_in_game_overlay,
                null, false);
        if (host.useFloatingWindow() && !Settings.canDrawOverlays(activity)) {
            // Without the permission the overlay depends on a sub-window that some devices accept
            // and never show. Ask once, up front, so the reliable window type is available.
            showPermissionDialog(activity);
        }
        if (host.useFloatingWindow()) {
            // Decided here, not when the window finally appears: the attempt below may be posted
            // to a later frame, and the button must not be given a drag listener meanwhile.
            windowOverlay = true;
            // NativeActivity: the game keeps drawing over its window's surface, so any view added
            // to the decor hierarchy is erased by the next frame. When the user has already
            // allowed drawing over other apps, the system overlay window is the one type that is
            // guaranteed to sit above the game on every device, so it is preferred; otherwise the
            // overlay goes into a sub-panel window (same layer family as dialogs) that passes
            // unconsumed touches through to the game and never takes keyboard focus.
            if (Settings.canDrawOverlays(activity) && addSystemOverlay(activity)) {
                android.util.Log.i("NemesisOverlay", "Overlay attached as a system overlay window");
            } else {
                try {
                    addFloatingWindow(activity);
                } catch (Throwable t) {
                    android.util.Log.w("NemesisOverlay",
                            "Floating overlay failed; falling back to the decor view", t);
                    giveUpFloating(activity, t);
                }
            }
        } else if (host.useDialogWindow()) {
            // The Rust edition: the menu is a window of its own, above the game's. The game is a
            // NativeActivity — it takes its window's surface, so nothing in its view hierarchy is
            // drawn — and a window of its own is the one thing Android composites here. The game
            // is not paused while the menu is up, so it keeps drawing behind it, and its
            // fullscreen state is untouched: the menu's window takes the whole display too.
            menuDialog = new Dialog(activity, R.style.ExtraOptions);
            menuDialog.setContentView(root);
            menuDialog.setCanceledOnTouchOutside(false);
            menuDialog.setOnCancelListener(dialog -> closePanel());
            Window menuWindow = menuDialog.getWindow();
            if (menuWindow != null) {
                menuWindow.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT);
                hideSystemBars(menuWindow);
            }
            menuDialog.show();
            if (menuWindow != null) {
                menuWindow.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT);
                hideSystemBars(menuWindow);
                // Android shows the bars again when a window takes focus; the menu's window takes
                // the whole display, so they go straight back out.
                menuWindow.getDecorView().getViewTreeObserver()
                        .addOnWindowFocusChangeListener(hasFocus -> {
                            if (hasFocus) hideSystemBars(menuWindow);
                        });
            }
            recordAttach("a window of its own above the game");
        } else {
            // The Java edition: a normal Activity window, whose view hierarchy is drawn by the
            // framework, so the overlay belongs in the decor and is ordered above the game view.
            // (A NativeActivity cannot do this at all: it takes the window's surface in onCreate
            // and the hierarchy stops drawing — see RustOverlayHost.useFloatingWindow.)
            final ViewGroup decor = (ViewGroup) activity.getWindow().getDecorView();
            decor.addView(root, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            root.bringToFront();
            decor.setOnHierarchyChangeListener(new ViewGroup.OnHierarchyChangeListener() {
                @Override public void onChildViewAdded(View parent, View child) {
                    if (root != null && root.getParent() == parent) root.bringToFront();
                }

                @Override public void onChildViewRemoved(View parent, View child) {
                    if (root != null && root.getParent() == parent) root.bringToFront();
                }
            });
            recordAttach("the game's own window");
        }

        bindViews();
        loadPrefs();
        wire();
        applyOpacity(opacityPercent());
        applyScale(scalePercent());
        refreshRecordingUi();
        Platform.addGrabListener(grabListener);
        updateFabVisibility();
        root.post(this::restorePositions);

        RecordingService.listener = new RecordingService.Listener() {
            @Override public void onRecordingStarted() {
                refreshRecordingUi();
            }
            @Override public void onRecordingStopped(@Nullable String savedPath, @Nullable String error) {
                refreshRecordingUi();
                Activity a = host.activity();
                if (error != null) {
                    toast(error);
                } else if (savedPath != null) {
                    String name = new File(savedPath).getName();
                    toast(a.getString(R.string.overlay_record_saved, name));
                }
            }
        };

        isAttached = true;
    }

    public void detach() {
        if (!isAttached) return;
        isAttached = false;
        mainHandler.removeCallbacks(recordingPoller);
        RecordingService.listener = null;
        Platform.removeGrabListener(grabListener);
        if (menuDialog != null) {
            try {
                menuDialog.dismiss();
            } catch (Throwable ignored) {
                // The window already went away with the activity.
            }
            menuDialog = null;
        }
        if (floatingWindow) {
            try {
                if (windowManager != null && root != null) windowManager.removeView(root);
            } catch (Throwable ignored) {
                // The window already went away with the activity.
            }
            floatingWindow = false;
            windowOverlay = false;
        } else {
            ViewGroup parent = root != null ? (ViewGroup) root.getParent() : null;
            if (parent != null) parent.removeView(root);
        }
        root = null;
    }

    // ------------------------------------------------------------ floating window

    private void addFloatingWindow(@NonNull Activity activity) {
        View decor = activity.getWindow().getDecorView();
        if (decor.getWindowToken() == null) {
            // attach() runs before the decor is attached to its window (onCreate), so the token
            // only appears on the first traversal. Adding a window from inside that traversal is
            // refused on some ROMs, so the attempt is posted to the next frame instead.
            if (!decor.isAttachedToWindow()) {
                decor.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                    @Override public void onViewAttachedToWindow(View v) {
                        v.removeOnAttachStateChangeListener(this);
                        mainHandler.post(() -> addFloatingWindow(activity));
                    }
                    @Override public void onViewDetachedFromWindow(View v) {
                    }
                });
                return;
            }
            mainHandler.postDelayed(() -> addFloatingWindow(activity), 120);
            return;
        }
        attemptAddFloatingWindow(activity);
    }

    /**
     * Adds the panel window, retrying a couple of times: some ROMs only accept the sub-window
     * token once the activity has been resumed for a moment.
     */
    private void attemptAddFloatingWindow(@NonNull Activity activity) {
        if (!isAttached || floatingWindow || root == null) return;
        if (windowManager == null) {
            windowManager = (WindowManager) activity.getSystemService(Context.WINDOW_SERVICE);
        }
        if (windowManager == null) {
            giveUpFloating(activity, new IllegalStateException("No WindowManager in this context"));
            return;
        }
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams();
        // Sub-panel of the game window: composited above it, no permission needed, removed when
        // the activity goes away. Not focusable (keyboard stays with the game) and not modal
        // (touches that are not consumed by the overlay fall through to the game underneath).
        lp.type = WindowManager.LayoutParams.TYPE_APPLICATION_PANEL;
        lp.token = activity.getWindow().getDecorView().getWindowToken();
        lp.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;
        lp.format = PixelFormat.TRANSLUCENT;
        // As with the system window: only as big as its content, so the rest of the screen stays
        // the game's to touch.
        lp.width = ViewGroup.LayoutParams.WRAP_CONTENT;
        lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
        lp.gravity = Gravity.TOP | Gravity.END;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        try {
            windowManager.addView(root, lp);
        } catch (Throwable t) {
            android.util.Log.w("NemesisOverlay", "Floating overlay add failed (attempt "
                    + (attachRetries + 1) + ")", t);
            if (attachRetries++ < 3) {
                mainHandler.postDelayed(() -> attemptAddFloatingWindow(activity),
                        350L * attachRetries);
                return;
            }
            giveUpFloating(activity, t);
            return;
        }
        floatingWindow = true;
        windowOverlay = true;
        attachRetries = 0;
        debugToast("Nemesis overlay: sub-window");
        recordAttach("sub-window");
        // addView() returning is no proof the panel is on screen: a token the system accepts but
        // never attaches leaves an invisible panel, and the NativeActivity keeps drawing over the
        // decor, which is exactly "the FAB is gone". Check after a few frames and re-add if so.
        mainHandler.postDelayed(() -> {
            if (!floatingWindow || root == null || !isAttached) return;
            if (root.getWindowToken() != null) return;
            android.util.Log.w("NemesisOverlay", "Floating overlay did not attach; re-adding");
            try {
                windowManager.removeView(root);
            } catch (Throwable ignored) {
                // nothing to remove
            }
            floatingWindow = false;
            // A second attempt with the same window type usually fails the same way, so try the
            // type that needs no token before spending another retry on the sub-window.
            if (Settings.canDrawOverlays(activity) && addSystemOverlay(activity)) return;
            attemptAddFloatingWindow(activity);
        }, 900);
    }

    /**
     * Every sub-window attempt failed. The overlay can still be shown as a system overlay window
     * when the user allows the launcher to draw over other apps; that is the one window type that
     * needs no token and works on every device. Without the permission the panel goes into the
     * decor view, which the Rust game overdraws — so the user is told what to allow.
     */
    private void giveUpFloating(@NonNull Activity activity, Throwable reason) {
        if (Settings.canDrawOverlays(activity)) {
            if (addSystemOverlay(activity)) return;
        }
        String detail = reason == null ? "" : " (" + reason.getClass().getSimpleName() + ")";
        toast(activity.getString(R.string.overlay_floating_failed) + detail);
        if (!Settings.canDrawOverlays(activity)) {
            showPermissionDialog(activity);
        }
        fallbackToDecor(activity);
    }

    /** The same panel as a system overlay window: no token needed, needs the overlay permission. */
    private boolean addSystemOverlay(@NonNull Activity activity) {
        if (windowManager == null) {
            windowManager = (WindowManager) activity.getSystemService(Context.WINDOW_SERVICE);
        }
        if (windowManager == null || root == null) return false;
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams();
        lp.type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        lp.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
        lp.format = PixelFormat.TRANSLUCENT;
        // Only as large as what it shows, at the top right: a full-screen window would swallow
        // every touch on the screen, and the game underneath would stop answering.
        lp.width = ViewGroup.LayoutParams.WRAP_CONTENT;
        lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
        lp.gravity = Gravity.TOP | Gravity.END;
        try {
            windowManager.addView(root, lp);
            floatingWindow = true;
            windowOverlay = true;
            debugToast("Nemesis overlay: system window");
            recordAttach("system window");
            return true;
        } catch (Throwable t) {
            android.util.Log.w("NemesisOverlay", "System overlay window failed", t);
            return false;
        }
    }

    /** One ask per process: the dialog must not come back on every launch of the game. */
    private static boolean permissionAsked;

    private void showPermissionDialog(@NonNull Activity activity) {
        if (permissionAsked) return;
        permissionAsked = true;
        // attach() runs from onCreate, while the activity's window has no token yet: a dialog
        // shown then is refused with BadTokenException, which is how the ask could go missing
        // entirely. It is shown from the first frame instead, when the token exists.
        final View decor = activity.getWindow().getDecorView();
        decor.post(() -> askPermissionNow(activity));
    }

    private void askPermissionNow(@NonNull Activity activity) {
        try {
            new AlertDialog.Builder(activity)
                    .setTitle(R.string.overlay_permission_title)
                    .setMessage(R.string.overlay_permission_message)
                    .setPositiveButton(R.string.overlay_permission_grant, (dialog, which) -> {
                        try {
                            Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:" + activity.getPackageName()));
                            activity.startActivity(intent);
                        } catch (Throwable t) {
                            try {
                                activity.startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION));
                            } catch (Throwable ignored) {
                                // no settings page on this ROM
                            }
                        }
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        } catch (Throwable t) {
            // Never silent again: the home screen says the ask was refused, and why.
            OverlayStatus.record(activity, "permission dialog failed: " + t.getClass().getSimpleName());
            android.util.Log.w("NemesisOverlay", "Overlay permission dialog failed", t);
        }
    }

    /** Last resort: the decor view. A NativeActivity overdraws it, so this is only a fallback. */
    private void fallbackToDecor(@NonNull Activity activity) {
        if (root == null || root.getParent() != null) return;
        windowOverlay = false;
        try {
            ViewGroup decor = (ViewGroup) activity.getWindow().getDecorView();
            decor.addView(root, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            // The game's surface view is a child of the same window; a later sibling draws above
            // it, so make sure the overlay really is the last one.
            root.bringToFront();
            debugToast("Nemesis overlay: standard layer");
            recordAttach("standard layer (the game draws over it)");
        } catch (Throwable t) {
            android.util.Log.w("NemesisOverlay", "Decor fallback failed too", t);
        }
    }

    // ----------------------------------------------------------- grab-state gating

    private final PlatformGrabListener grabListener = grabbing -> {
        if (grabbing && hideWhileGrabbing) {
            // The Java game draws its own HUD over the screen: there the overlay belongs to the
            // menu and title screens, so an open panel closes when the world starts.
            if (isOpen) closePanel();
        }
        updateFabVisibility();
    };

    /**
     * Whether the game wants the button out of the way right now.
     *
     * <p>The Rust edition captures the pointer for as long as the player looks around, which is
     * most of a session, and it has no Java HUD to reach a menu through — hiding the button
     * there made the overlay unreachable for exactly the time it is needed. So the grab state
     * only hides it for the edition that has its own in-game chrome.
     */
    private boolean hideButtonForGame() {
        return hideWhileGrabbing && Platform.isGrabbing();
    }

    private void updateFabVisibility() {
        if (fab == null) return;
        boolean hidden = menuOnly || sessionFabHidden || hideButtonForGame();
        fab.setVisibility(hidden ? View.GONE : View.VISIBLE);
    }

    // ---------------------------------------------------------------- binding

    private void bindViews() {
        fab = root.findViewById(R.id.overlay_fab);
        fabRecDot = root.findViewById(R.id.overlay_rec_dot);
        panel = root.findViewById(R.id.overlay_panel);
        closeButton = root.findViewById(R.id.overlay_close);

        tabMenu = root.findViewById(R.id.overlay_tab_menu);
        tabOverlay = root.findViewById(R.id.overlay_tab_overlay);
        tabMenuText = root.findViewById(R.id.overlay_tab_menu_text);
        tabOverlayText = root.findViewById(R.id.overlay_tab_overlay_text);
        tabMenuIndicator = root.findViewById(R.id.overlay_tab_menu_indicator);
        tabOverlayIndicator = root.findViewById(R.id.overlay_tab_overlay_indicator);

        pageMenu = root.findViewById(R.id.overlay_page_menu);
        pageControls = root.findViewById(R.id.overlay_page_controls);
        pageQuickSettings = root.findViewById(R.id.overlay_page_quicksettings);
        pageRecorder = root.findViewById(R.id.overlay_page_recorder);
        pageSensitivity = root.findViewById(R.id.overlay_page_sensitivity);
        pageOverlayTab = root.findViewById(R.id.overlay_page_overlaytab);

        qsCaption = root.findViewById(R.id.overlay_qs_caption);
        recState = root.findViewById(R.id.overlay_rec_state);
        recordButton = root.findViewById(R.id.overlay_record_button);
    }

    private void loadPrefs() {
        recRes = prefInt(PREF_REC_RES, 720);
        recFps = prefInt(PREF_REC_FPS, 60);
        captureWith = prefBoolean(PREF_CAPTURE_WITH, true);
    }

    private void wire() {
        View panelHeader = root.findViewById(R.id.overlay_panel_header);
        if (!windowOverlay) {
            fab.setOnTouchListener(makeDragListener(fab, PREF_FAB_X, PREF_FAB_Y, true));
            if (panelHeader != null) {
                panelHeader.setOnTouchListener(makeDragListener(panel, PREF_PANEL_X, PREF_PANEL_Y, false));
            }
        }
        closeButton.setOnClickListener(v -> closePanel());

        tabMenu.setOnClickListener(v -> selectTab(true));
        tabOverlay.setOnClickListener(v -> selectTab(false));

        root.findViewById(R.id.overlay_row_controls).setOnClickListener(v -> showPage(pageControls));
        root.findViewById(R.id.overlay_row_quicksettings).setOnClickListener(v -> { refreshQuickSettings(); showPage(pageQuickSettings); });
        root.findViewById(R.id.overlay_row_screenshot).setOnClickListener(v -> takeScreenshot());
        root.findViewById(R.id.overlay_row_recorder).setOnClickListener(v -> showPage(pageRecorder));
        root.findViewById(R.id.overlay_row_sensitivity).setOnClickListener(v -> { refreshSensitivity(); showPage(pageSensitivity); });

        root.findViewById(R.id.overlay_back_controls).setOnClickListener(v -> showPage(pageMenu));
        root.findViewById(R.id.overlay_back_quicksettings).setOnClickListener(v -> showPage(pageMenu));
        root.findViewById(R.id.overlay_back_recorder).setOnClickListener(v -> showPage(pageMenu));
        root.findViewById(R.id.overlay_back_sensitivity).setOnClickListener(v -> showPage(pageMenu));

        root.findViewById(R.id.overlay_row_edit_layout).setOnClickListener(v -> {
            try {
                host.activity().startActivity(host.editControlsIntent());
            } catch (Throwable t) {
                toast(t.getMessage() != null ? t.getMessage() : "Cannot open editor");
            }
        });
        root.findViewById(R.id.overlay_row_choose_default).setOnClickListener(v -> showDefaultLayoutChooser());

        Switch allScreens = root.findViewById(R.id.overlay_switch_screens);
        allScreens.setChecked(prefBoolean(PREF_ALL_SCREENS, false));
        allScreens.setOnCheckedChangeListener((buttonView, isChecked) -> toggleAllScreens(isChecked));

        // ---- quick settings
        SeekBar fpsSeek = root.findViewById(R.id.overlay_fps_seek);
        fpsSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int fps = progress + 30;
                TextView label = root.findViewById(R.id.overlay_fps_value);
                label.setText(fps >= QuickSettings.MAX_FPS_LIMIT
                        ? host.activity().getString(R.string.overlay_qs_fps_unlimited)
                        : fps + " FPS");
                if (fromUser) host.quickSettings().setMaxFps(fps);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        SeekBar distanceSeek = root.findViewById(R.id.overlay_distance_seek);
        distanceSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int chunks = progress + 2;
                TextView label = root.findViewById(R.id.overlay_distance_value);
                label.setText(chunks + " chunks");
                if (fromUser) host.quickSettings().setRenderDistance(chunks);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        Switch shaders = root.findViewById(R.id.overlay_switch_shaders);
        shaders.setOnCheckedChangeListener((buttonView, isChecked) -> host.quickSettings().setAllowShaders(isChecked));

        // ---- sensitivity
        wireSensitivitySeek(R.id.overlay_look_seek, R.id.overlay_look_value, true);
        wireSensitivitySeek(R.id.overlay_aim_seek, R.id.overlay_aim_value, false);

        // ---- recorder chips
        wireChips(RES_VALUES,
                new int[]{R.id.overlay_res_480, R.id.overlay_res_720, R.id.overlay_res_1080, R.id.overlay_res_1440},
                recRes,
                value -> { recRes = value; savePref(PREF_REC_RES, String.valueOf(value)); refreshChips(); });
        wireChips(FPS_VALUES,
                new int[]{R.id.overlay_fps_30, R.id.overlay_fps_60, R.id.overlay_fps_90, R.id.overlay_fps_120, R.id.overlay_fps_144},
                recFps,
                value -> { recFps = value; savePref(PREF_REC_FPS, String.valueOf(value)); refreshChips(); });
        refreshChips();

        root.findViewById(R.id.overlay_capture_with).setOnClickListener(v -> {
            captureWith = true;
            savePref(PREF_CAPTURE_WITH, "true");
            refreshCaptureMode();
        });
        root.findViewById(R.id.overlay_capture_without).setOnClickListener(v -> {
            captureWith = false;
            savePref(PREF_CAPTURE_WITH, "false");
            refreshCaptureMode();
        });
        refreshCaptureMode();

        recordButton.setOnClickListener(v -> toggleRecording());

        // ---- overlay tab
        SeekBar opacitySeek = root.findViewById(R.id.overlay_opacity_seek);
        opacitySeek.setMax(70);
        opacitySeek.setProgress(Math.max(0, Math.min(70, opacityPercent() - 30)));
        opacitySeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int pct = progress + 30;
                ((TextView) root.findViewById(R.id.overlay_opacity_value)).setText(pct + "%");
                applyOpacity(pct);
                if (fromUser) savePref(PREF_OPACITY, String.valueOf(pct));
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        ((TextView) root.findViewById(R.id.overlay_opacity_value)).setText(opacityPercent() + "%");

        SeekBar sizeSeek = root.findViewById(R.id.overlay_size_seek);
        sizeSeek.setMax(90);
        sizeSeek.setProgress(Math.max(0, Math.min(90, scalePercent() - 75)));
        sizeSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int pct = progress + 75;
                float scale = pct / 100f;
                ((TextView) root.findViewById(R.id.overlay_size_value))
                        .setText(String.format(Locale.ROOT, "%.2fx", scale));
                applyScale(pct);
                if (fromUser) savePref(PREF_SCALE, String.valueOf(pct));
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        ((TextView) root.findViewById(R.id.overlay_size_value))
                .setText(String.format(Locale.ROOT, "%.2fx", scalePercent() / 100f));

        Switch hide = root.findViewById(R.id.overlay_switch_hide);
        hide.setChecked(false);
        hide.setOnCheckedChangeListener((buttonView, isChecked) -> {
            sessionFabHidden = isChecked;
            updateFabVisibility();
            if (isChecked) closePanel();
        });
    }

    private void wireSensitivitySeek(int seekId, int labelId, boolean look) {
        SeekBar seek = root.findViewById(seekId);
        TextView label = root.findViewById(labelId);
        QuickSettings qs = host.quickSettings();
        seek.setMax(qs.sensitivityProgressMax());
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int pct = QuickSettings.clamp(progress, qs.sensitivityProgressMin(), qs.sensitivityProgressMax());
                label.setText(pct + "%");
                if (fromUser) {
                    if (look) qs.setLookPercent(pct); else qs.setAimPercent(pct);
                }
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
    }

    private interface IntConsumer { void accept(int value); }

    private void wireChips(int[] values, int[] viewIds, int current, IntConsumer onPick) {
        for (int i = 0; i < values.length; i++) {
            int value = values[i];
            TextView chip = root.findViewById(viewIds[i]);
            chip.setOnClickListener(v -> onPick.accept(value));
        }
    }

    // ---------------------------------------------------------------- dragging

    private static float clampFloat(float v, float min, float max) {
        return v < min ? min : (v > max ? max : v);
    }

    /** Persisted overlay position (absolute pixels within the root); -1 means "not stored". */
    private int prefPos(String key) {
        return prefInt(key, -1);
    }

    private void restorePositions() {
        // A menu that is a screen of its own is laid out by its window, not dragged there.
        if (root == null || windowOverlay || menuOnly) return;
        applyPos(fab, PREF_FAB_X, PREF_FAB_Y);
        applyPos(panel, PREF_PANEL_X, PREF_PANEL_Y);
    }

    private void applyPos(View view, String xKey, String yKey) {
        if (view == null) return;
        int x = prefPos(xKey);
        int y = prefPos(yKey);
        if (x < 0 || y < 0) return;
        if (root == null || root.getWidth() <= 0 || root.getHeight() <= 0) {
            // Root not laid out yet (attach() posts before the first frame): retry next frame,
            // but give up eventually so a never-attached overlay does not re-post forever.
            if (restoreAttempts++ < 30 && root != null) {
                root.post(this::restorePositions);
            }
            return;
        }
        float maxX = Math.max(0, root.getWidth() - view.getWidth());
        float maxY = Math.max(0, root.getHeight() - view.getHeight());
        view.setX(clampFloat(x, 0, maxX));
        view.setY(clampFloat(y, 0, maxY));
    }

    private View.OnTouchListener makeDragListener(@NonNull View target,
                                                  @NonNull String xKey,
                                                  @NonNull String yKey,
                                                  boolean isFab) {
        return new View.OnTouchListener() {
            private float downRawX, downRawY;
            private float startX, startY;
            private boolean dragging;
            private final float touchSlop = 8 * target.getResources().getDisplayMetrics().density;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        if (!isFab && closeButton != null) {
                            // Touches on the close button fall through to its click handler.
                            float rawX = event.getRawX();
                            float rawY = event.getRawY();
                            int[] loc = new int[2];
                            closeButton.getLocationOnScreen(loc);
                            if (rawX >= loc[0] && rawX <= loc[0] + closeButton.getWidth()
                                    && rawY >= loc[1] && rawY <= loc[1] + closeButton.getHeight()) {
                                return false;
                            }
                        }
                        downRawX = event.getRawX();
                        downRawY = event.getRawY();
                        startX = target.getX();
                        startY = target.getY();
                        dragging = false;
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        float dx = event.getRawX() - downRawX;
                        float dy = event.getRawY() - downRawY;
                        if (!dragging && (Math.abs(dx) > touchSlop || Math.abs(dy) > touchSlop)) {
                            dragging = true;
                        }
                        if (dragging && root != null) {
                            float maxX = Math.max(0, root.getWidth() - target.getWidth());
                            float maxY = Math.max(0, root.getHeight() - target.getHeight());
                            target.setX(clampFloat(startX + dx, 0, maxX));
                            target.setY(clampFloat(startY + dy, 0, maxY));
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        if (dragging) {
                            savePref(xKey, String.valueOf((int) target.getX()));
                            savePref(yKey, String.valueOf((int) target.getY()));
                        } else if (isFab && event.getActionMasked() == MotionEvent.ACTION_UP) {
                            togglePanel();
                        }
                        return true;
                    default:
                        return false;
                }
            }
        };
    }

    private void togglePanel() {
        if (sessionFabHidden) return;
        if (isOpen) closePanel(); else openPanel();
    }

    // ---------------------------------------------------------------- pages & tabs

    private void selectTab(boolean menu) {
        tabMenuText.setSelected(menu);
        tabOverlayText.setSelected(!menu);
        tabMenuIndicator.setVisibility(menu ? View.VISIBLE : View.INVISIBLE);
        tabOverlayIndicator.setVisibility(!menu ? View.VISIBLE : View.INVISIBLE);
        showPage(menu ? pageMenu : pageOverlayTab);
    }

    private void showPage(LinearLayout page) {
        for (LinearLayout candidate : new LinearLayout[]{pageMenu, pageControls, pageQuickSettings,
                pageRecorder, pageSensitivity, pageOverlayTab}) {
            if (candidate != null) candidate.setVisibility(candidate == page ? View.VISIBLE : View.GONE);
        }
    }

    private void openPanel() {
        if (sessionFabHidden || hideButtonForGame()) return;
        // Bound the panel to the decor height so it never overflows landscape screens; the
        // content scrolls inside the ScrollView. There is no maxHeight API for ScrollView, so the
        // panel measures itself against the cap and the exact height is pinned on the LayoutParams.
        int decorH = root.getHeight() > 0 && !windowOverlay ? root.getHeight()
                : Tools.currentDisplayMetrics != null ? Tools.currentDisplayMetrics.heightPixels : 1080;
        int cap = (int) (decorH * 0.92f);
        int panelWidth = Math.round(344 * root.getResources().getDisplayMetrics().density);
        panel.measure(View.MeasureSpec.makeMeasureSpec(panelWidth, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(cap, View.MeasureSpec.AT_MOST));
        int desired = panel.getMeasuredHeight();
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) panel.getLayoutParams();
        if (lp != null) {
            lp.height = desired > 0 ? Math.min(desired, cap) : cap;
            panel.setLayoutParams(lp);
        }
        panel.setVisibility(View.VISIBLE);
        isOpen = true;
        selectTab(true);
        if (RecordingService.isRecording()) mainHandler.post(recordingPoller);
    }

    private void closePanel() {
        panel.setVisibility(View.GONE);
        isOpen = false;
        // The menu's window stays, hidden: the button on the game's own menu can bring it back.
        if (menuDialog != null) menuDialog.hide();
        if (closeListener != null) closeListener.run();
    }

    /** The menu as its own screen: no floating button, the panel up from the start. */
    public void showPanelOnly() {
        menuOnly = true;
        if (fab != null) fab.setVisibility(View.GONE);
        if (menuDialog != null) {
            menuDialog.show();
            hideSystemBars(menuDialog.getWindow());
        }
        openPanel();
    }

    public void setCloseListener(@Nullable Runnable listener) {
        closeListener = listener;
    }

    /**
     * The menu's window takes the whole display, as the game's does: no status or navigation bar
     * stepping in front of it, and no letterboxing around the camera cutout.
     */
    private static void hideSystemBars(@Nullable Window window) {
        if (window == null) return;
        View decor = window.getDecorView();
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false);
            WindowInsetsController controller = window.getInsetsController();
            if (controller != null) {
                controller.hide(WindowInsets.Type.systemBars());
                controller.setSystemBarsBehavior(
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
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

    // ---------------------------------------------------------------- preferences

    private boolean prefBoolean(String key, boolean def) {
        try {
            return LauncherPreferences.DEFAULT_PREF != null && LauncherPreferences.DEFAULT_PREF.getBoolean(key, def);
        } catch (Throwable t) {
            return def;
        }
    }

    private int prefInt(String key, int def) {
        try {
            if (LauncherPreferences.DEFAULT_PREF == null) return def;
            return LauncherPreferences.DEFAULT_PREF.getInt(key, def);
        } catch (Throwable t) {
            return def;
        }
    }

    private void savePref(String key, String value) {
        try {
            if (LauncherPreferences.DEFAULT_PREF == null) return;
            if (value.equals("true") || value.equals("false")) {
                LauncherPreferences.DEFAULT_PREF.edit().putBoolean(key, value.equals("true")).apply();
                return;
            }
            try {
                LauncherPreferences.DEFAULT_PREF.edit().putInt(key, Integer.parseInt(value)).apply();
            } catch (NumberFormatException e) {
                LauncherPreferences.DEFAULT_PREF.edit().putString(key, value).apply();
            }
        } catch (Throwable t) {
            android.util.Log.w("NemesisOverlay", "Failed to persist " + key, t);
        }
    }

    private int opacityPercent() {
        return Math.max(30, Math.min(100, prefInt(PREF_OPACITY, 85)));
    }

    private int scalePercent() {
        return Math.max(75, Math.min(165, prefInt(PREF_SCALE, 100)));
    }

    private void applyOpacity(int pct) {
        float alpha = Math.max(0.30f, Math.min(1.0f, pct / 100f));
        fab.setAlpha(alpha);
        panel.setAlpha(alpha);
    }

    private void applyScale(int pct) {
        float scale = Math.max(0.75f, Math.min(1.65f, pct / 100f));
        fab.setScaleX(scale);
        fab.setScaleY(scale);
    }

    private void refreshChips() {
        selectChip(new int[]{R.id.overlay_res_480, R.id.overlay_res_720, R.id.overlay_res_1080, R.id.overlay_res_1440},
                RES_VALUES, recRes);
        selectChip(new int[]{R.id.overlay_fps_30, R.id.overlay_fps_60, R.id.overlay_fps_90, R.id.overlay_fps_120, R.id.overlay_fps_144},
                FPS_VALUES, recFps);
    }

    private void selectChip(int[] viewIds, int[] values, int selected) {
        for (int i = 0; i < values.length; i++) {
            TextView chip = root.findViewById(viewIds[i]);
            chip.setSelected(values[i] == selected);
        }
    }

    private void refreshCaptureMode() {
        View withDot = root.findViewById(R.id.overlay_capture_with_dot);
        View withoutDot = root.findViewById(R.id.overlay_capture_without_dot);
        withDot.setAlpha(captureWith ? 1.0f : 0.25f);
        withoutDot.setAlpha(!captureWith ? 1.0f : 0.25f);
        root.findViewById(R.id.overlay_capture_with).setSelected(captureWith);
        root.findViewById(R.id.overlay_capture_without).setSelected(!captureWith);
    }

    private void refreshQuickSettings() {
        QuickSettings qs = host.quickSettings();
        int fps = qs.getMaxFps();
        SeekBar fpsSeek = root.findViewById(R.id.overlay_fps_seek);
        fpsSeek.setProgress(QuickSettings.clamp(fps - 30, 0, fpsSeek.getMax()));
        TextView fpsValue = root.findViewById(R.id.overlay_fps_value);
        fpsValue.setText(fps >= QuickSettings.MAX_FPS_LIMIT
                ? host.activity().getString(R.string.overlay_qs_fps_unlimited)
                : fps + " FPS");

        int distance = qs.getRenderDistance();
        SeekBar distanceSeek = root.findViewById(R.id.overlay_distance_seek);
        distanceSeek.setProgress(QuickSettings.clamp(distance - 2, 0, distanceSeek.getMax()));
        ((TextView) root.findViewById(R.id.overlay_distance_value)).setText(distance + " chunks");

        ((Switch) root.findViewById(R.id.overlay_switch_shaders)).setChecked(qs.getAllowShaders());

        String fpsCaption = host.activity().getString(R.string.overlay_caption_qs);
        qsCaption.setText(fpsCaption);
    }

    private void refreshSensitivity() {
        QuickSettings qs = host.quickSettings();
        int look = qs.getLookPercent();
        int aim = qs.getAimPercent();
        SeekBar lookSeek = root.findViewById(R.id.overlay_look_seek);
        SeekBar aimSeek = root.findViewById(R.id.overlay_aim_seek);
        lookSeek.setProgress(QuickSettings.clamp(look, qs.sensitivityProgressMin(), qs.sensitivityProgressMax()));
        aimSeek.setProgress(QuickSettings.clamp(aim, qs.sensitivityProgressMin(), qs.sensitivityProgressMax()));
        ((TextView) root.findViewById(R.id.overlay_look_value)).setText(look + "%");
        ((TextView) root.findViewById(R.id.overlay_aim_value)).setText(aim + "%");
    }

    // ---------------------------------------------------------------- controls actions

    private void toggleAllScreens(boolean enabled) {
        savePref(PREF_ALL_SCREENS, enabled ? "true" : "false");
        String hint = host.applyAllScreens(enabled);
        if (hint != null) toast(hint);
    }

    private void showDefaultLayoutChooser() {
        Activity activity = host.activity();
        String[] labels = {
                activity.getString(R.string.overlay_layout_preset),
                activity.getString(R.string.overlay_layout_mine)
        };
        new AlertDialog.Builder(activity)
                .setTitle(R.string.overlay_choose_default_title)
                .setItems(labels, (dialog, which) -> {
                    if (which == 0) {
                        applyDefaultLayout(new File(Tools.CTRLDEF_FILE));
                    } else {
                        showLayoutPicker();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showLayoutPicker() {
        Activity activity = host.activity();
        File dir = new File(Tools.CTRLMAP_PATH);
        File[] candidates = null;
        if (dir.isDirectory()) {
            candidates = dir.listFiles(f -> f.isFile()
                    && f.getName().toLowerCase(Locale.ROOT).endsWith(".json"));
        }
        if (candidates == null) candidates = new File[0];
        java.util.Arrays.sort(candidates,
                java.util.Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
        if (candidates.length == 0) {
            toast(activity.getString(R.string.overlay_layouts_empty));
            return;
        }
        final File[] layouts = candidates;
        String[] names = new String[layouts.length];
        for (int i = 0; i < layouts.length; i++) {
            names[i] = layouts[i].getName();
        }
        new AlertDialog.Builder(activity)
                .setTitle(R.string.overlay_choose_default_title)
                .setItems(names, (dialog, which) -> applyDefaultLayout(layouts[which]))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void applyDefaultLayout(@NonNull File file) {
        Activity activity = host.activity();
        // Validation off the UI thread: big layouts would jank the game otherwise.
        NemesisApplication.sExecutorService.execute(() -> {
            String error = null;
            try {
                LayoutConverter.loadAndConvertIfNecessary(new Point(1920, 1080), file.getAbsolutePath());
            } catch (IOException | com.google.gson.JsonSyntaxException e) {
                error = e.getMessage();
            } catch (Throwable t) {
                error = t.getMessage();
            }
            final String failure = error;
            activity.runOnUiThread(() -> {
                if (failure != null) {
                    toast(failure.isEmpty() ? activity.getString(R.string.overlay_default_layout_invalid)
                            : failure);
                    return;
                }
                try {
                    LauncherPreferences.DEFAULT_PREF.edit()
                            .putString("defaultCtrl", file.getAbsolutePath()).apply();
                    LauncherPreferences.PREF_DEFAULTCTRL_PATH = file.getAbsolutePath();
                } catch (Throwable t) {
                    android.util.Log.w("NemesisOverlay", "Failed to persist defaultCtrl", t);
                }
                host.onDefaultLayoutApplied(file);
                toast(activity.getString(R.string.overlay_default_layout_applied));
            });
        });
    }

    // ---------------------------------------------------------------- screenshot

    private void takeScreenshot() {
        Activity activity = host.activity();
        Window gameWindow = host.captureWindow();
        if (gameWindow != null) {
            // The Rust edition's menu is a screen of its own: the game's window is behind it and
            // holds the frame to save. This menu's window holds only the panel.
            ScreenshotSaver.captureWindowAndSave(activity, gameWindow, new ScreenshotSaver.Callback() {
                @Override public void onSaved(String displayPath) {
                    toast(activity.getString(R.string.overlay_screenshot_saved));
                }
                @Override public void onError(String message) {
                    toast(activity.getString(R.string.overlay_screenshot_failed));
                }
            });
            return;
        }
        ScreenshotSaver.captureAndSave(activity, host.captureSurfaceView(), new ScreenshotSaver.Callback() {
            @Override public void onSaved(String displayPath) {
                toast(activity.getString(R.string.overlay_screenshot_saved));
            }
            @Override public void onError(String message) {
                toast(activity.getString(R.string.overlay_screenshot_failed));
            }
        });
    }

    // ---------------------------------------------------------------- recording

    private void toggleRecording() {
        Activity activity = host.activity();
        if (RecordingService.isRecording()) {
            RecordingService.stop(activity, host.recordingService());
            return;
        }
        MediaProjectionManager manager = (MediaProjectionManager) activity.getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        if (manager == null) {
            toast(activity.getString(R.string.overlay_record_unavailable));
            return;
        }
        // Launch the system consent dialog; capture starts from its result. Framework request code:
        // NativeActivity does not extend ComponentActivity, so androidx's registerForActivityResult is out.
        // The host activity forwards the result to onActivityResult() below.
        activity.startActivityForResult(manager.createScreenCaptureIntent(), REQUEST_CAPTURE);
    }

    /**
     * Route a host-activity result here. Both game activities forward their onActivityResult; if this
     * consumes the capture-consent result, the caller must not process it further.
     *
     * @return true if the result belongs to the capture prompt and was handled.
     */
    public boolean onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        if (requestCode != REQUEST_CAPTURE) return false;
        onCapturePermissionResult(resultCode, data);
        return true;
    }

    private void onCapturePermissionResult(int resultCode, @Nullable Intent data) {
        Activity activity = host.activity();
        if (resultCode != Activity.RESULT_OK || data == null) {
            toast(activity.getString(R.string.overlay_record_permission_denied));
            return;
        }

        // Java HUD is a separate layer above the game: MediaProjection captures it. Hide it first
        // when the player asked for a controls-free recording, and restore it when recording ends.
        boolean hudHidden = false;
        if (!captureWith && host.hasJavaHud()) {
            host.setJavaHudVisible(false);
            hudHidden = true;
        } else if (!captureWith && !rustHudNoteShown) {
            // Rust Edition renders its controls inside the game frame; Java cannot exclude them.
            rustHudNoteShown = true;
            toast(activity.getString(R.string.overlay_rust_hud_note));
        }
        if (hudHidden) {
            toast(activity.getString(R.string.overlay_hud_hidden_recording));
            RecordingService.hudRestoreHook = () -> host.setJavaHudVisible(true);
        } else {
            RecordingService.hudRestoreHook = null;
        }

        View decor = activity.getWindow().getDecorView();
        int srcW = decor.getWidth() > 0 ? decor.getWidth() : Tools.currentDisplayMetrics != null
                ? Tools.currentDisplayMetrics.widthPixels : 1920;
        int srcH = decor.getHeight() > 0 ? decor.getHeight() : Tools.currentDisplayMetrics != null
                ? Tools.currentDisplayMetrics.heightPixels : 1080;

        File targetDir = host.recordingDirectory();
        RecordingService.startFrom(activity, host.recordingService(), resultCode, data, recRes, recFps, targetDir, srcW, srcH);
        closePanel();
        mainHandler.post(recordingPoller);
    }

    private void refreshRecordingUi() {
        boolean recording = RecordingService.isRecording();
        fabRecDot.setVisibility(recording ? View.VISIBLE : View.GONE);
        recordButton.setText(recording
                ? host.activity().getString(R.string.overlay_record_stop)
                : host.activity().getString(R.string.overlay_record_start));
        recState.setText(recording ? formatElapsed(RecordingService.elapsedMs()) : "›");
    }

    private static String formatElapsed(long ms) {
        long totalSeconds = ms / 1000;
        long minutes = totalSeconds / 60;
        long seconds = totalSeconds % 60;
        return String.format(Locale.ROOT, "%02d:%02d", minutes, seconds);
    }

    /**
     * The overlay lives in the game's process; the launcher can only learn what happened there
     * through a file both processes can read.
     */
    private static final String STATUS_FILE = "overlay-status.txt";

    private void recordAttach(String outcome) {
        OverlayStatus.record(host.activity(), outcome);
    }

    /** A build-check line for the test builds: which window the overlay ended up in. */
    private void debugToast(String message) {
        if (!git.artdeell.nemesis.BuildConfig.DEBUG) return;
        toast(message);
    }

    private void toast(String message) {
        if (message != null) {
            Toast.makeText(host.activity(), message, Toast.LENGTH_LONG).show();
        }
    }
}
