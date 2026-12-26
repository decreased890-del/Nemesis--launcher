package git.artdeell.nemesis;

import android.Manifest;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Outline;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.system.Os;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.constraintlayout.widget.ConstraintSet;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentContainerView;
import androidx.fragment.app.FragmentManager;

import com.kdt.mcgui.AccountSpinner;
import com.kdt.mcgui.ProgressLayout;

import git.artdeell.nemesis.authenticator.accounts.Accounts;
import git.artdeell.nemesis.backgrounds.BackgroundStore;
import git.artdeell.nemesis.backgrounds.LiveBackgroundView;
import git.artdeell.nemesis.backgrounds.WallpaperTheme;
import git.artdeell.nemesis.fragments.BackgroundsFragment;
import git.artdeell.nemesis.extra.ExtraConstants;
import git.artdeell.nemesis.extra.ExtraCore;
import git.artdeell.nemesis.extra.ExtraListener;
import git.artdeell.nemesis.contracts.OpenDocumentWithExtension;
import git.artdeell.nemesis.booster.GameBoosterEngine;
import git.artdeell.nemesis.fragments.GamepadMapperFragment;
import git.artdeell.nemesis.fragments.InstanceEditorFragment;
import git.artdeell.nemesis.fragments.InstanceListFragment;
import git.artdeell.nemesis.fragments.InstanceManageFragment;
import git.artdeell.nemesis.fragments.InventoryFragment;
import git.artdeell.nemesis.fragments.MainMenuFragment;
import git.artdeell.nemesis.fragments.RustContentFragment;
import git.artdeell.nemesis.fragments.InstallTargetFragment;
import git.artdeell.nemesis.fragments.ModDetailFragment;
import git.artdeell.nemesis.fragments.ModpackVersionsFragment;
import git.artdeell.nemesis.fragments.ModVersionListFragment;
import git.artdeell.nemesis.fragments.MicrosoftLoginFragment;
import git.artdeell.nemesis.fragments.OnboardingDialogFragment;
import git.artdeell.nemesis.fragments.ProfileTypeSelectFragment;
import git.artdeell.nemesis.fragments.SearchModFragment;
import git.artdeell.nemesis.fragments.SkinLibraryFragment;
import git.artdeell.nemesis.fragments.SelectAuthFragment;
import git.artdeell.nemesis.ui.Motion;
import git.artdeell.nemesis.ui.SpotlightTutorialOverlay;
import git.artdeell.nemesis.instances.DisplayInstance;
import git.artdeell.nemesis.instances.Instance;
import git.artdeell.nemesis.instances.InstanceIconProvider;
import git.artdeell.nemesis.instances.InstanceInstaller;
import git.artdeell.nemesis.instances.Instances;
import git.artdeell.nemesis.utils.lifecycle.ContextAwareDoneListener;
import git.artdeell.nemesis.utils.lifecycle.ContextExecutor;
import git.artdeell.nemesis.modding.modpacks.imagecache.IconCacheJanitor;
import git.artdeell.nemesis.prefs.LauncherPreferences;
import git.artdeell.nemesis.prefs.screens.LauncherPreferenceFragment;
import git.artdeell.nemesis.progresskeeper.ProgressKeeper;
import git.artdeell.nemesis.progresskeeper.TaskCountListener;
import git.artdeell.nemesis.rust.RustClientManager;
import git.artdeell.nemesis.services.ProgressServiceKeeper;
import git.artdeell.nemesis.tasks.mojson.MoJsonExtras;
import git.artdeell.nemesis.tasks.AsyncVersionList;
import git.artdeell.nemesis.tasks.mojson.MoJsonDownloader;
import git.artdeell.nemesis.utils.FileUtils;
import git.artdeell.nemesis.utils.NotificationUtils;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class LauncherActivity extends BaseActivity {
    public static final String SETTING_FRAGMENT_TAG = "SETTINGS_FRAGMENT";

    /* Geometry of the floating dock, shared with the cutout insets */
    private static final int DOCK_SIDE_MARGIN_DP = 16;
    private static final int DOCK_BOTTOM_MARGIN_DP = 8;

    /* Dock destinations, in display order. The dock is the launcher's single navigation rail. */
    private static final int[] NAV_BUTTON_IDS = {
            R.id.dock_nav_home, R.id.dock_nav_discover, R.id.dock_nav_instances,
            R.id.dock_nav_worlds, R.id.dock_nav_booster, R.id.dock_nav_skins,
            R.id.dock_nav_inventory, R.id.dock_nav_controls, R.id.dock_nav_backgrounds, R.id.dock_nav_rust_core,
            R.id.dock_nav_storage, R.id.dock_nav_logs, R.id.dock_nav_settings
    };

    /* Entries of the "more than a launcher" quick actions dialog */
    private static final int ACTION_NEWS = 0;
    private static final int ACTION_SOCIAL = 1;
    private static final int ACTION_CUSTOM_CONTROLS = 2;
    private static final int ACTION_INSTALL_JAR = 3;
    private static final int ACTION_SHARE_LOGS = 4;
    private static final int ACTION_OPEN_DIRECTORY = 5;

    private final ActivityResultLauncher<Object> mModInstallerLauncher =
            registerForActivityResult(new OpenDocumentWithExtension("jar"), data -> {
                if (data != null) Tools.launchModInstaller(this, data);
            });

    private FragmentContainerView mFragmentView;
    private AccountSpinner mAccountSpinner;
    /* The background the user downloaded, decoded once and reused on every screen */
    private Bitmap mCustomBackground;
    private String mCustomBackgroundFile;
    private View mNavDock, mWordmark, mBackgroundDim, mAccountChipTap;
    private boolean mDockShown = true;
    private int mActiveNavId = -1;
    private View mDarkUiPill, mBoostStatusPill;
    private TextView mBoostStatusLabel;
    private androidx.appcompat.widget.SwitchCompat mDarkUiSwitch;
    private boolean mUpdatingDarkSwitch;
    private int mActiveSettingsTab = -1;
    /* Guards the async instance-index reads that feed the left rail. */
    private int mRailToken;
    /* Last artwork/blur resource applied to the backdrop; avoids re-decoding full-screen bitmaps on every navigation */
    private int mAppliedArtRes, mAppliedBlurRes;
    private LiveBackgroundView mBackgroundArt;
    private ImageView mBackgroundBlur;
    private View mBackgroundScrim;
    private ProgressLayout mProgressLayout;
    private ProgressServiceKeeper mProgressServiceKeeper;
    private NotificationManager mNotificationManager;
    private static ActivityResultLauncher<String> mRequestPermissionLauncher;

    /* Allows to switch from one button "type" to another */
    private final FragmentManager.FragmentLifecycleCallbacks mFragmentCallbackListener = new FragmentManager.FragmentLifecycleCallbacks() {
        @Override
        public void onFragmentResumed(@NonNull FragmentManager fm, @NonNull Fragment f) {
            if(f instanceof DialogFragment) {
                // Dialogs float over the current screen: only soften the artwork behind them.
                // A background the user downloaded stays sharp, it is the point of the download.
                if(BackgroundStore.getCurrent(LauncherActivity.this) == null) mBackgroundBlur.setVisibility(View.VISIBLE);
                return;
            }
            updateNavSelection(f);
            updateChrome(f);
            applyWallpaperTheme(f);
        }

        @Override
        public void onFragmentStopped(@NonNull FragmentManager fm, @NonNull Fragment f) {
            if(f instanceof DialogFragment) {
                Fragment current = getCurrentFragment();
                if(current != null) updateChrome(current);
            }
        }
    };

    /* Listener for the back button in settings */
    private final ExtraListener<String> mBackPreferenceListener = (key, value) -> {
        if(value.equals("true")) onBackPressed();
        return false;
    };

    /* Listener for the auth method selection screen */
    private final ExtraListener<Boolean> mSelectAuthMethod = (key, value) -> {
        // The "false" value is used to stop auth method selection
        FragmentManager manager = getSupportFragmentManager();
        if(!value || manager.isStateSaved()) return false;
        // Never stack two dialogs
        if(manager.findFragmentByTag(SelectAuthFragment.TAG) != null) return false;

        Tools.swapFragment(this, SelectAuthFragment.class, SelectAuthFragment.TAG, null);
        return false;
    };

    /* Listener for the settings entry of the sidebar */
    private final View.OnClickListener mSettingsNavListener = v -> {
        FragmentManager manager = getSupportFragmentManager();
        if(manager.isStateSaved()) return;
        Fragment fragment = manager.findFragmentById(mFragmentView.getId());
        if(fragment instanceof LauncherPreferenceFragment){
            // Tapping the active destination again returns home
            Tools.backToMainMenu(this);
        } else {
            Tools.swapFragment(this, LauncherPreferenceFragment.class, SETTING_FRAGMENT_TAG, null);
        }
    };

    private final ExtraListener<Boolean> mLaunchGameListener = (key, value) -> {
        if(!ProgressLayout.ensureNoOngoingTasks(this)) return false;

        Instance selectedInstance = Instances.loadSelectedInstance();

        if(selectedInstance == null) {
            Toast.makeText(this, R.string.no_instance, Toast.LENGTH_LONG).show();
            return false;
        }

        if(selectedInstance.installer != null) {
            selectedInstance.installer.start();
            return false;
        }

        if (!Tools.isValidString(selectedInstance.versionId)){
            Toast.makeText(this, R.string.error_no_version, Toast.LENGTH_LONG).show();
            return false;
        }

        if(Accounts.getCurrent() == null){
            Toast.makeText(this, R.string.no_saved_accounts, Toast.LENGTH_LONG).show();
            ExtraCore.setValue(ExtraConstants.SELECT_AUTH_METHOD, true);
            return false;
        }
        String normalizedVersionId = MoJsonExtras.normalizeVersionId(selectedInstance.versionId);
        JVersionList.Version mcVersion = MoJsonExtras.getListedVersion(normalizedVersionId);
        new MoJsonDownloader().start(
                this.getAssets(),
                mcVersion,
                normalizedVersionId,
                new ContextAwareDoneListener(this, normalizedVersionId)
        );
        return false;
    };

    private final TaskCountListener mDoubleLaunchPreventionListener = taskCount -> {
        // Hide the notification that starts the game if there are tasks executing.
        // Prevents the user from trying to launch the game with tasks ongoing.
        if(taskCount > 0) {
            Tools.runOnUiThread(() ->
                    mNotificationManager.cancel(NotificationUtils.NOTIFICATION_ID_GAME_START)
            );
        }
        return false;
    };
    @Override
    protected boolean shouldIgnoreNotch() {
        // The launcher always runs in landscape: draw into the cutout area and pad the content
        // for it (see onCreate), so there is never a black bar next to the sidebar.
        return true;
    }

    @Override
    public boolean setFullscreen() {
        // Hide both the status bar and the navigation bar.
        return true;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_nemesis_ui);
        if (BuildConfig.DEBUG) {
            // Which build is on the device. A tester who installs a stale apk sees every fix as
            // "nothing changed"; this line makes the running build unmistakable.
            String build = BuildConfig.VERSION_NAME;
            java.util.regex.Matcher matcher =
                    java.util.regex.Pattern.compile("-([0-9a-fA-F]{7,40})-").matcher(build);
            Toast.makeText(this, "Nemesis " + (matcher.find() ? matcher.group(1) : build),
                    Toast.LENGTH_LONG).show();
        }
        MoJsonDownloader.prepareSubstitutionMap(getAssets());

        try {
            Os.setenv("TMPDIR", Tools.DIR_CACHE.getAbsolutePath(), true);
         }
        catch (Exception e) {
            throw new RuntimeException(e);
        }

        IconCacheJanitor.runJanitor();

        // Whatever shows under a display cutout must look like the launcher, not a black bar.
        getWindow().setBackgroundDrawableResource(R.color.background_app);
        bindViews();
        // The home screen is the root of the content area: make sure it is there on a fresh start.
        if(getSupportFragmentManager().findFragmentById(R.id.container_fragment) == null) {
            getSupportFragmentManager().beginTransaction()
                    .setReorderingAllowed(true)
                    .replace(R.id.container_fragment, new MainMenuFragment(), MainMenuFragment.TAG)
                    .commit();
        }
        // The system bars are hidden and the artwork runs edge to edge, camera cutout included.
        // Only interactive chrome (the rail, the wordmark, the account chip) is pushed out of the
        // cutout, so the launcher fills the whole screen instead of leaving a black band.
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.nemesis_root), (v, insets) -> {
            Insets cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout());
            applyCutoutInsets(cutout);
            return insets;
        });
        mRequestPermissionLauncher = this.registerForActivityResult(
                new ActivityResultContracts.RequestPermission(),
                isAllowed -> {
                    if(!isAllowed) Tools.runOnUiThread(() -> Toast.makeText(this, R.string.notification_permission_toast, Toast.LENGTH_LONG).show());
                }
        );
        checkNotificationPermission();
        if(LauncherPreferences.PREF_MIGRATION_NOTICE)
            NemesisApplication.sExecutorService.submit(this::checkPreviousInstalls);

        mNotificationManager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        ProgressKeeper.addTaskCountListener(mDoubleLaunchPreventionListener);
        ProgressKeeper.addTaskCountListener((mProgressServiceKeeper = new ProgressServiceKeeper(this)));

        bindNavRail();
        bindInstanceRail();
        ProgressKeeper.addTaskCountListener(mProgressLayout);
        ExtraCore.addExtraListener(ExtraConstants.BACK_PREFERENCE, mBackPreferenceListener);
        ExtraCore.addExtraListener(ExtraConstants.SELECT_AUTH_METHOD, mSelectAuthMethod);

        ExtraCore.addExtraListener(ExtraConstants.LAUNCH_GAME, mLaunchGameListener);

        new AsyncVersionList().getVersionList(versions -> ExtraCore.setValue(ExtraConstants.RELEASE_TABLE, versions));

        mProgressLayout.observe(ProgressLayout.DOWNLOAD_GAME);
        mProgressLayout.observe(ProgressLayout.UNPACK_RUNTIME);
        mProgressLayout.observe(ProgressLayout.INSTALL_MODPACK);
        mProgressLayout.observe(ProgressLayout.AUTHENTICATE);
        mProgressLayout.observe(ProgressLayout.DOWNLOAD_VERSION_LIST);
        mProgressLayout.observe(ProgressLayout.INSTANCE_INSTALL);
        mProgressLayout.observe(ProgressLayout.DATA_MIGRATION);
        mProgressLayout.observe(ProgressLayout.RUST_PREPARE);

        playChromeEntrance();
        maybeShowOnboarding();
    }

    /** The Java/Rust switch is the edition tile at the foot of the left rail. */
    private View findRustPill() {
        return findViewById(R.id.nav_rail_rust);
    }

    private void playChromeEntrance() {
        float offset = 28f * getResources().getDisplayMetrics().density;
        android.view.animation.DecelerateInterpolator interp = new android.view.animation.DecelerateInterpolator(1.6f);
        View[] top = new View[]{
                mWordmark, mBoostStatusPill, mAccountSpinner, mDarkUiPill
        };
        for (int i = 0; i < top.length; i++) {
            View v = top[i];
            if (v == null) continue;
            v.setAlpha(0f);
            v.setTranslationY(offset);
            v.animate().alpha(1f).translationY(0f)
                    .setStartDelay(35L * i).setDuration(320).setInterpolator(interp).start();
        }
        if (mNavDock != null) {
            mNavDock.setAlpha(0f);
            mNavDock.setTranslationY(offset);
            mNavDock.animate().alpha(1f).translationY(0f)
                    .setStartDelay(60L).setDuration(340).setInterpolator(interp).start();
        }
        ViewGroup items = findViewById(R.id.nav_dock_items);
        if (items != null) {
            for (int i = 0; i < items.getChildCount(); i++) {
                View child = items.getChildAt(i);
                child.setAlpha(0f);
                child.setTranslationY(18f * getResources().getDisplayMetrics().density);
                child.animate().alpha(1f).translationY(0f)
                        .setStartDelay(22L * i).setDuration(280).setInterpolator(interp).start();
            }
        }
    }

    private void maybeShowOnboarding() {
        if (GameBoosterEngine.isOnboardingDone(this)) return;
        FragmentManager fm = getSupportFragmentManager();
        if (fm.isStateSaved() || fm.findFragmentByTag(OnboardingDialogFragment.TAG) != null) return;
        OnboardingDialogFragment dlg = new OnboardingDialogFragment();
        dlg.setOnAcceptedListener(() -> findViewById(R.id.nemesis_root).postDelayed(this::startSpotlightTutorial, 220));
        dlg.show(fm, OnboardingDialogFragment.TAG);
    }

    private void startSpotlightTutorial() {
        if (GameBoosterEngine.isTutorialDone(this) || isFinishing() || isDestroyed()) return;
        ConstraintLayout root = findViewById(R.id.nemesis_root);
        if (root == null) return;

        java.util.List<SpotlightTutorialOverlay.Step> steps = new java.util.ArrayList<>();
        Fragment current = getCurrentFragment();
        View fragView = current != null ? current.getView() : null;
        if (fragView != null) {
            steps.add(new SpotlightTutorialOverlay.Step(
                    fragView.findViewById(R.id.play_button),
                    "Play Minecraft",
                    "Tap PLAY to launch your selected Java instance or Sunrise Rust Edition."));
            steps.add(new SpotlightTutorialOverlay.Step(
                    fragView.findViewById(R.id.dash_card_mods),
                    "Instance Management",
                    "Manage installed mods, resource packs, shaders, worlds, logs, and playtime here."));
            steps.add(new SpotlightTutorialOverlay.Step(
                    findViewById(R.id.nav_rail),
                    "Your Instances",
                    "Every instance sits in the left rail: tap one to switch, tap the edition tile to swap engines."));
        }
        View rustPill = findRustPill();
        if (rustPill != null) {
            steps.add(new SpotlightTutorialOverlay.Step(
                    rustPill,
                    "Switch Java / Rust Core",
                    "Toggle between classic Java Edition and the built-in Sunrise Rust engine anytime."));
        }
        steps.add(new SpotlightTutorialOverlay.Step(
                mBoostStatusPill,
                "Game Booster",
                "View your active performance preset or tap to optimize RAM, GC, and thermal throttling."));
        steps.add(new SpotlightTutorialOverlay.Step(
                mDarkUiPill,
                "Dark UI Toggle",
                "Turn Dark UI off to showcase your live wallpaper at 100% original brightness."));
        steps.add(new SpotlightTutorialOverlay.Step(
                mAccountSpinner,
                "Accounts",
                "Switch between Microsoft, Ely.by, and Offline profiles. Accounts sync automatically to Rust."));
        steps.add(new SpotlightTutorialOverlay.Step(
                mNavDock,
                "Quick Navigation",
                "Jump straight to Discover, Instances, Worlds, Game Booster, Skins, Controls, Wallpapers, and Settings."));

        SpotlightTutorialOverlay overlay = new SpotlightTutorialOverlay(this);
        root.addView(overlay, new ConstraintLayout.LayoutParams(
                ConstraintLayout.LayoutParams.MATCH_PARENT,
                ConstraintLayout.LayoutParams.MATCH_PARENT));
        overlay.start(steps, null);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (mBackgroundArt != null) mBackgroundArt.onResume();
        ContextExecutor.setActivity(this);
        InstanceInstaller.postInstallCheck(this);
        syncRustPrepareProgress();
        // Fragments restored before the lifecycle callback was registered do not report themselves.
        Fragment current = getCurrentFragment();
        if(current != null) {
            updateNavSelection(current);
            updateChrome(current);
        }
    }

    @Override
    protected void onPause() {
        if (mBackgroundArt != null) mBackgroundArt.onPause();
        super.onPause();
        ContextExecutor.clearActivity();
    }

    private final android.content.BroadcastReceiver mUiPrefReceiver = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            updateBoostStatusPill();
            updateDarkUiToggle();
            Fragment current = getCurrentFragment();
            if (current != null) updateChrome(current);
        }
    };

    @Override
    protected void onStart() {
        super.onStart();
        getSupportFragmentManager().registerFragmentLifecycleCallbacks(mFragmentCallbackListener, true);
        android.content.IntentFilter bgFilter = new android.content.IntentFilter(BackgroundStore.ACTION_CHANGED);
        android.content.IntentFilter prepFilter = new android.content.IntentFilter(
                io.github.juanluci.starling.RustPrepareService.ACTION_PROGRESS);
        android.content.IntentFilter uiPrefFilter = new android.content.IntentFilter(GameBoosterEngine.ACTION_BOOST_CHANGED);
        uiPrefFilter.addAction(GameBoosterEngine.ACTION_DARK_UI_CHANGED);
        if(Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(mBackgroundReceiver, bgFilter, Context.RECEIVER_NOT_EXPORTED);
            registerReceiver(mRustPrepareReceiver, prepFilter, Context.RECEIVER_NOT_EXPORTED);
            registerReceiver(mUiPrefReceiver, uiPrefFilter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(mBackgroundReceiver, bgFilter);
            registerReceiver(mRustPrepareReceiver, prepFilter);
            registerReceiver(mUiPrefReceiver, uiPrefFilter);
        }
        mBackgroundReceiverRegistered = true;
        // The window was stopped: the preparation reported to nobody while it was.
        RustClientManager.prepareObserved();
        String failure = RustClientManager.takePrepareFailure();
        if (failure != null) {
            showRustPrepareFailure(failure);
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        if(mBackgroundReceiverRegistered) {
            unregisterReceiver(mBackgroundReceiver);
            unregisterReceiver(mRustPrepareReceiver);
            unregisterReceiver(mUiPrefReceiver);
            mBackgroundReceiverRegistered = false;
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        mProgressLayout.cleanUpObservers();
        ProgressKeeper.removeTaskCountListener(mProgressLayout);
        ProgressKeeper.removeTaskCountListener(mProgressServiceKeeper);
        ExtraCore.removeExtraListenerFromValue(ExtraConstants.BACK_PREFERENCE, mBackPreferenceListener);
        ExtraCore.removeExtraListenerFromValue(ExtraConstants.SELECT_AUTH_METHOD, mSelectAuthMethod);
        ExtraCore.removeExtraListenerFromValue(ExtraConstants.LAUNCH_GAME, mLaunchGameListener);

        getSupportFragmentManager().unregisterFragmentLifecycleCallbacks(mFragmentCallbackListener);
    }

    /** Custom implementation to feel more natural when a backstack isn't present */
    @Override
    public void onBackPressed() {
        MicrosoftLoginFragment fragment = (MicrosoftLoginFragment) getVisibleFragment(MicrosoftLoginFragment.TAG);
        if(fragment != null){
            if(fragment.canGoBack()){
                fragment.goBack();
                return;
            }
        }

        super.onBackPressed();
    }

    @SuppressWarnings("SameParameterValue")
    private Fragment getVisibleFragment(String tag){
        Fragment fragment = getSupportFragmentManager().findFragmentByTag(tag);
        if(fragment != null && fragment.isVisible()) {
            return fragment;
        }
        return null;
    }

    @SuppressWarnings("unused")
    private Fragment getVisibleFragment(int id){
        Fragment fragment = getSupportFragmentManager().findFragmentById(id);
        if(fragment != null && fragment.isVisible()) {
            return fragment;
        }
        return null;
    }

    public void askForPermission(int minApi, final String permission) {
        if(Build.VERSION.SDK_INT < minApi) return;
        mRequestPermissionLauncher.launch(permission);
    }
    public boolean checkForPermission(int minApi, final String permission) {
        return Build.VERSION.SDK_INT < minApi ||
                ContextCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_DENIED;
    }
    public boolean checkForPermissionRationale(int minApi, final String permission) {
        return checkForPermission(minApi, permission) || ActivityCompat.shouldShowRequestPermissionRationale(this, permission);
    }

    private void checkNotificationPermission() {
        if(LauncherPreferences.PREF_SKIP_NOTIFICATION_PERMISSION_CHECK ||
            this.checkForPermission(33, Manifest.permission.POST_NOTIFICATIONS)) {
            return;
        }
        showNotificationPermissionReasoning();
    }

    // Call async
    private void checkPreviousInstalls(){
        /* Legacy MojoLauncher packages only. Do not add our own package here:
         * the running app always has a launch intent for itself, which would
         * make the migration notice show up on every start. */
        final String[] packages = {
                "git.artdeell.mojo", "git.artdeell.mojo.debug", "git.artdeell.mojo.pub"
        };
        for(String s : packages){
            Intent i = getPackageManager().getLaunchIntentForPackage(s);
            if(i == null) continue;
            Tools.runOnUiThread(() ->
                    new AlertDialog.Builder(this)
                        .setTitle(R.string.migration_progress_warning_title)
                        .setMessage(R.string.migration_notice)
                        .setPositiveButton(android.R.string.ok, (d, button) -> LauncherPreferences.DEFAULT_PREF.edit().putBoolean("migrationNotice", false).apply())
                        .setOnDismissListener(d -> LauncherPreferences.PREF_MIGRATION_NOTICE = false)
                        .show());
            break;
        }
    }

    private void showNotificationPermissionReasoning() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.notification_permission_dialog_title)
                .setMessage(R.string.notification_permission_dialog_text)
                .setPositiveButton(android.R.string.ok, (d, w) ->
                        askForPermission(33, Manifest.permission.POST_NOTIFICATIONS))
                .setNegativeButton(android.R.string.cancel, (d, w)-> handleNoNotificationPermission())
                .show();
    }

    private void handleNoNotificationPermission() {
        LauncherPreferences.PREF_SKIP_NOTIFICATION_PERMISSION_CHECK = true;
        LauncherPreferences.DEFAULT_PREF.edit()
                .putBoolean(LauncherPreferences.PREF_KEY_SKIP_NOTIFICATION_CHECK, true)
                .apply();
    }

    private void showQuickActions() {
        final int[] labels = {
                R.string.main_menu_news,
                R.string.mcl_button_social_media,
                R.string.mcl_option_customcontrol,
                R.string.main_install_jar_file,
                R.string.main_share_logs,
                R.string.mcl_button_open_directory
        };
        final CharSequence[] items = new CharSequence[labels.length];
        for (int i = 0; i < labels.length; i++) items[i] = getText(labels[i]);
        new AlertDialog.Builder(this)
                .setTitle(R.string.main_menu_quick_actions)
                .setItems(items, (dialog, which) -> {
                    switch (which) {
                        case ACTION_NEWS:
                            Tools.openURL(this, Tools.URL_HOME);
                            break;
                        case ACTION_SOCIAL:
                            Tools.openURL(this, getString(R.string.social_media_invite));
                            break;
                        case ACTION_CUSTOM_CONTROLS:
                            startActivity(new Intent(this, CustomControlsActivity.class));
                            break;
                        case ACTION_INSTALL_JAR:
                            if (ProgressLayout.ensureNoOngoingTasks(this)) mModInstallerLauncher.launch(null);
                            break;
                        case ACTION_SHARE_LOGS:
                            Tools.shareLog(this);
                            break;
                        case ACTION_OPEN_DIRECTORY:
                            openGameDirectory();
                            break;
                    }
                })
                .show();
    }

    private void openGameDirectory() {
        showDirectoryChooser();
    }

    /** Lets the user choose between opening the Java Minecraft directory or the Rust directory. */
    private void showDirectoryChooser() {
        CharSequence[] options = {
                getString(R.string.directory_option_java),
                getString(R.string.directory_option_rust)
        };
        new AlertDialog.Builder(this)
                .setTitle(R.string.directory_choose_title)
                .setItems(options, (dialog, which) -> {
                    if (which == 0) {
                        openJavaGameDirectory();
                    } else {
                        RustClientManager.openRustDirectory(this);
                    }
                })
                .show();
    }

    private void openJavaGameDirectory() {
        Instance instance = Instances.loadSelectedInstance();
        if (instance == null) {
            Toast.makeText(this, R.string.no_instance, Toast.LENGTH_LONG).show();
            return;
        }
        File gameDirectory = instance.getGameDirectory();
        if (FileUtils.ensureDirectorySilently(gameDirectory)) {
            Tools.openPath(this, gameDirectory, false);
        } else {
            Toast.makeText(this, R.string.gamedir_open_failed, Toast.LENGTH_LONG).show();
        }
    }

    /**
     * Bind one dock destination. The dock is a separate layout per orientation, so a destination
     * that the inflated variant does not contain is skipped instead of crashing the launcher.
     * Every item gets the shared Material 3D press physics.
     */
    private void bindNav(int id, View.OnClickListener listener) {
        View view = findViewById(id);
        if(view == null) return;
        view.setOnClickListener(listener);
        Motion.press3D(view, 6f);
    }

    /** Dock shortcuts. The floating rail is persistent while the content swaps. */
    private void bindNavRail(){
        bindNav(R.id.dock_nav_home, v -> Tools.backToMainMenu(this));
        bindNav(R.id.dock_nav_discover, v -> {
            if(isBrowsing(true)) return;
            swapNavFragment(SearchModFragment.class, SearchModFragment.TAG, modpackArguments(true));
        });
        bindNav(R.id.dock_nav_instances, v -> {
            if (RustClientManager.isRustMode(this)) {
                // Rust has no Java instances to list; its worlds and packs are the equivalent.
                if (!(getCurrentFragment() instanceof RustContentFragment)) {
                    swapNavFragment(RustContentFragment.class, RustContentFragment.TAG, null);
                }
                return;
            }
            if(getCurrentFragment() instanceof InstanceListFragment) return;
            swapNavFragment(InstanceListFragment.class, InstanceListFragment.TAG, null);
        });
        bindNav(R.id.dock_nav_worlds, v -> {
            if (RustClientManager.isRustMode(this)) {
                showDirectoryChooser();
                return;
            }
            Bundle args = new Bundle();
            args.putInt(InstanceManageFragment.ARG_SECTION, InstanceManageFragment.SECTION_WORLDS);
            swapNavFragment(InstanceManageFragment.class, InstanceManageFragment.TAG, args);
        });
        bindNav(R.id.dock_nav_booster, v ->
                openSettingsTab(LauncherPreferenceFragment.TAB_GAME_BOOSTER));
        bindNav(R.id.dock_nav_skins, v -> {
            if(getCurrentFragment() instanceof SkinLibraryFragment) return;
            swapNavFragment(SkinLibraryFragment.class, SkinLibraryFragment.TAG, null);
        });
        bindNav(R.id.dock_nav_inventory, v -> {
            if(getCurrentFragment() instanceof InventoryFragment) return;
            swapNavFragment(InventoryFragment.class, InventoryFragment.TAG, null);
        });
        bindNav(R.id.dock_nav_controls, v ->
                openSettingsTab(RustClientManager.isRustMode(this)
                        ? LauncherPreferenceFragment.TAB_RUST_CONTROLS
                        : LauncherPreferenceFragment.TAB_JAVA_CONTROLS));
        bindNav(R.id.dock_nav_backgrounds, v -> {
            if(getCurrentFragment() instanceof BackgroundsFragment) return;
            swapNavFragment(BackgroundsFragment.class, BackgroundsFragment.TAG, null);
        });
        bindNav(R.id.dock_nav_rust_core, v ->
                openSettingsTab(LauncherPreferenceFragment.TAB_RUST_LAUNCHER));
        bindNav(R.id.dock_nav_storage, v ->
                openSettingsTab(LauncherPreferenceFragment.TAB_STORAGE));
        bindNav(R.id.dock_nav_logs, v -> {
            if (RustClientManager.isRustMode(this)) {
                openSettingsTab(LauncherPreferenceFragment.TAB_RUST_DIAGNOSTICS);
            } else {
                Bundle args = new Bundle();
                args.putInt(InstanceManageFragment.ARG_SECTION, InstanceManageFragment.SECTION_LOGS);
                swapNavFragment(InstanceManageFragment.class, InstanceManageFragment.TAG, args);
            }
        });
        bindNav(R.id.dock_nav_settings, mSettingsNavListener);
    }

    /** Wires the left rail: back, the instance tiles, the edition switch and settings. */
    private void bindInstanceRail() {
        View back = findViewById(R.id.nav_rail_back);
        if (back != null) {
            back.setOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());
            Motion.press3D(back, 8f);
        }
        View rust = findViewById(R.id.nav_rail_rust);
        if (rust != null) {
            rust.setOnClickListener(v -> {
                Motion.pop(rust);
                selectEdition(!RustClientManager.isRustMode(this));
            });
            Motion.press3D(rust, 8f);
        }
        View settings = findViewById(R.id.nav_rail_settings);
        if (settings != null) {
            settings.setOnClickListener(mSettingsNavListener);
            Motion.press3D(settings, 8f);
        }
        setRustSelected(RustClientManager.isRustMode(this));
        refreshRail();
    }

    /** Marks the rail's edition tile when the Rust engine is the active one. */
    public void setRustSelected(boolean rustMode) {
        View rust = findViewById(R.id.nav_rail_rust);
        if (rust != null && rust.isSelected() != rustMode) rust.setSelected(rustMode);
    }

    /**
     * Rebuilds the rail's instance tiles from the instance index. The index lives on disk, so the
     * read happens off the main thread; a newer call invalidates an older one.
     */
    public void refreshRail() {
        if (findViewById(R.id.instance_rail_items) == null) return;
        final int token = ++mRailToken;
        NemesisApplication.sExecutorService.execute(() -> {
            Instances loaded;
            try {
                loaded = Instances.loadDisplay();
            } catch (IOException e) {
                return;
            }
            Tools.runOnUiThread(() -> {
                if (token != mRailToken || isFinishing() || isDestroyed()) return;
                populateRail(loaded);
            });
        });
    }

    /** Draws one 40dp tile per instance, the selected one ringed in amber. */
    private void populateRail(@NonNull Instances instances) {
        ViewGroup items = findViewById(R.id.instance_rail_items);
        if (items == null) return;
        items.removeAllViews();
        List<DisplayInstance> list = instances.list == null
                ? new ArrayList<>() : instances.list;
        DisplayInstance selected = null;
        if (instances.selectedIndex >= 0 && instances.selectedIndex < list.size()) {
            selected = list.get(instances.selectedIndex);
        }
        boolean landscape = getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_LANDSCAPE;
        int limit = landscape ? 5 : 4;
        int size = getResources().getDimensionPixelSize(R.dimen.rail_tile);
        int pad = dp(5);
        int shown = Math.min(list.size(), limit);
        for (int i = 0; i < shown; i++) {
            DisplayInstance instance = list.get(i);
            ImageButton tile = new ImageButton(this);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(size, size);
            if (i > 0) params.topMargin = dp(6);
            tile.setLayoutParams(params);
            tile.setBackgroundResource(R.drawable.bg_rail_tile);
            tile.setPadding(pad, pad, pad, pad);
            tile.setScaleType(ImageView.ScaleType.FIT_CENTER);
            final float corner = dp(8);
            tile.setClipToOutline(true);
            tile.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), corner);
                }
            });
            Drawable icon = InstanceIconProvider.fetchIcon(getResources(), instance);
            if (icon != null) tile.setImageDrawable(icon);
            else tile.setImageResource(R.drawable.ic_nav_instances);
            String name = Tools.validOrNullString(instance.name);
            tile.setContentDescription(name != null ? name : getString(R.string.unnamed));
            tile.setSelected(instance == selected);
            tile.setOnClickListener(v -> {
                Instances.setSelectedInstance(instance);
                Motion.pop(tile);
                Tools.backToMainMenu(this);
            });
            Motion.press3D(tile, 6f);
            items.addView(tile);
        }
        ViewGroup rail = findViewById(R.id.nav_rail_scroll);
        if (rail != null) {
            rail.setVisibility(RustClientManager.isRustMode(this)
                    ? View.GONE : (shown == 0 ? View.INVISIBLE : View.VISIBLE));
        }
    }

    private void openSettingsTab(int tabIndex) {
        mActiveSettingsTab = tabIndex;
        Bundle args = new Bundle();
        args.putInt(LauncherPreferenceFragment.ARG_INITIAL_TAB, tabIndex);
        swapNavFragment(LauncherPreferenceFragment.class, SETTING_FRAGMENT_TAG, args);
    }

    private Fragment getCurrentFragment() {
        return getSupportFragmentManager().findFragmentById(mFragmentView.getId());
    }

    /** @return true when the mod browser is already open in the requested mode */
    private boolean isBrowsing(boolean modpack) {
        Fragment fragment = getCurrentFragment();
        return fragment instanceof SearchModFragment && ((SearchModFragment) fragment).isModpack() == modpack;
    }

    private static Bundle modpackArguments(boolean isModpack) {
        Bundle bundle = new Bundle();
        bundle.putBoolean(SearchModFragment.ARG_IS_MODPACK, isModpack);
        return bundle;
    }

    private void swapNavFragment(Class<? extends Fragment> fragmentClass, String tag, Bundle args) {
        FragmentManager manager = getSupportFragmentManager();
        if(manager.isStateSaved()) return;
        Tools.swapFragment(this, fragmentClass, tag, args);
    }

    /** The wordmark, top pills and account chip belong to the home dashboard. */
    private void updateChrome(Fragment fragment) {
        boolean isHome = fragment instanceof MainMenuFragment;
        boolean modal = fragment instanceof InstanceListFragment;
        // The dock is permanent navigation chrome now: every destination stays one tap away from
        // every screen, exactly as the approved shell shows.
        boolean rail = true;
        // The approved dashboard header owns the top of the home screen, so the legacy pills
        // (boost, account, dark UI) step aside there and stay on the screens that use the wordmark.
        int homeVisibility = isHome ? View.GONE : View.VISIBLE;
        // The home dashboard carries its own header, so the shell wordmark only marks modal screens.
        mWordmark.setVisibility(modal ? View.VISIBLE : View.GONE);
        updateEditionToggle();
        if (mBoostStatusPill != null) {
            mBoostStatusPill.setVisibility(homeVisibility);
            updateBoostStatusPill();
        }
        if (mDarkUiPill != null) {
            mDarkUiPill.setVisibility(homeVisibility);
            updateDarkUiToggle();
        }
        mAccountSpinner.setVisibility(homeVisibility);
        if(mAccountChipTap != null) mAccountChipTap.setVisibility(homeVisibility);
        setDockVisible(rail);

        int art = modal ? R.drawable.bg_home_hero : artFor(fragment);
        boolean darkUi = GameBoosterEngine.isDarkUi(this);
        mBackgroundScrim.setVisibility(isHome && darkUi ? View.VISIBLE : View.GONE);
        mBackgroundDim.setVisibility(modal && darkUi ? View.VISIBLE : View.GONE);
        if(!showCustomBackground()) {
            if (mAppliedArtRes != art) {
                mBackgroundArt.setStillResource(art);
                mAppliedArtRes = art;
            }
            mBackgroundArt.setStillScaleType(ImageView.ScaleType.CENTER_CROP);
            int blur = blurFor(art);
            if (mAppliedBlurRes != blur) {
                mBackgroundBlur.setImageResource(blur);
                mAppliedBlurRes = blur;
            }
            mBackgroundBlur.setVisibility((isHome || modal || !darkUi) ? View.GONE : View.VISIBLE);
        }

        // The dock floats over the artwork at the bottom, so the content keeps the full width.
        applyWallpaperTheme(fragment);
    }

    /**
     * Reveals or hides the floating dock. The dock is chrome: it slides out of the bottom edge
     * with the shared spring so navigation never pops in and out of existence.
     */
    private void setDockVisible(boolean visible) {
        if (mNavDock == null) return;
        if (visible == mDockShown) return;
        mDockShown = visible;
        if (visible) {
            mNavDock.setVisibility(View.VISIBLE);
            Motion.slideInFromBottom(mNavDock, 26f, 0);
        } else {
            Motion.slideOutToBottom(mNavDock, 26f);
            mNavDock.postDelayed(() -> {
                if (!mDockShown && mNavDock != null) mNavDock.setVisibility(View.GONE);
            }, Motion.DURATION_STANDARD);
        }
    }

    /** Applies the active wallpaper's dynamic color theme across shell chrome and the active fragment. */
    private void applyWallpaperTheme(Fragment fragment) {
        WallpaperTheme.Palette palette = WallpaperTheme.current(this);
        WallpaperTheme.applyToLauncherChrome(
                this,
                findViewById(R.id.nemesis_root),
                mBackgroundScrim,
                // The dock is design chrome now; its panel keeps bg_dock_panel.
                null,
                null,
                mDarkUiPill,
                palette);
        if (fragment != null && fragment.getView() != null) {
            WallpaperTheme.applyToViewTree(fragment.getView(), palette);
        }
    }

    /**
     * Shows the background the user downloaded from the Backgrounds library.
     * @return true when a custom background took over from the artwork of the launcher
     */
    private boolean showCustomBackground() {
        File file = BackgroundStore.getCurrent(this);
        if(file == null || !file.canRead()) return false;
        mAppliedArtRes = 0;
        mAppliedBlurRes = 0;
        WallpaperTheme.extractAndSaveIfNeededAsync(this, file);
        // Decoding a 4K image is not free: do it once and keep the result.
        if(mCustomBackgroundFile != null && mCustomBackgroundFile.equals(file.getAbsolutePath())
                && mCustomBackground != null && !mCustomBackground.isRecycled()) {
            mBackgroundArt.setStillScaleType(ImageView.ScaleType.CENTER_CROP);
            mBackgroundArt.setStill(mCustomBackground);
            mBackgroundBlur.setVisibility(View.GONE);
            return true;
        }
        final String path = file.getAbsolutePath();
        if(isVideo(path)) {
            mCustomBackground = null;
            // Keep one decoder alive while navigating. updateChrome runs for every screen, so
            // rebuilding the player here previously flashed black and shook the whole backdrop.
            Uri uri = Uri.fromFile(file);
            if (!mBackgroundArt.isVideoUriHandled(uri)) {
                mCustomBackgroundFile = path;
                mBackgroundArt.playVideo(uri);
            }
            mBackgroundBlur.setVisibility(View.GONE);
            return true;
        }
        // A video cannot be decoded into a bitmap: once one is applied the cache is dropped.
        mBackgroundArt.stopVideo();
        NemesisApplication.sExecutorService.execute(() -> {
            Bitmap bitmap = BitmapFactory.decodeFile(path);
            if(bitmap == null) return;
            Tools.runOnUiThread(() -> {
                mCustomBackground = bitmap;
                mCustomBackgroundFile = path;
                Fragment current = getCurrentFragment();
                if(current != null) updateChrome(current);
            });
        });
        mBackgroundArt.setStillScaleType(ImageView.ScaleType.CENTER_CROP);
        mBackgroundArt.setStillResource(R.color.background_app);
        mBackgroundBlur.setVisibility(View.GONE);
        return true;
    }

    /* The backgrounds library broadcasts when the applied background changes. */
    private final android.content.BroadcastReceiver mBackgroundReceiver = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            mCustomBackground = null;
            mCustomBackgroundFile = null;
            mBackgroundArt.stopVideo();
            Fragment current = getCurrentFragment();
            if(current != null) {
                updateChrome(current);
                applyWallpaperTheme(current);
            } else {
                applyWallpaperTheme(null);
            }
        }
    };
    private boolean mBackgroundReceiverRegistered;

    private final android.content.BroadcastReceiver mRustPrepareReceiver = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String stage = intent.getStringExtra(io.github.juanluci.starling.RustPrepareService.EXTRA_STAGE);
            int pct = intent.getIntExtra(io.github.juanluci.starling.RustPrepareService.EXTRA_PERCENT, 0);
            String msg = intent.getStringExtra(io.github.juanluci.starling.RustPrepareService.EXTRA_MESSAGE);
            RustClientManager.updatePrepareStateFromService(stage, pct, msg);
            boolean terminal = "done".equals(stage) || "failed".equals(stage) || "cancelled".equals(stage);
            if (!terminal) {
                ProgressLayout.setTitle(ProgressLayout.RUST_PREPARE, getString(R.string.rust_preparing_title));
                ProgressLayout.setProgress(ProgressLayout.RUST_PREPARE, pct,
                        msg != null && !msg.isEmpty() ? msg : getString(R.string.rust_preparing_title));
            } else {
                ProgressLayout.clearProgress(ProgressLayout.RUST_PREPARE);
                String failure = RustClientManager.takePrepareFailure();
                if (failure != null) {
                    showRustPrepareFailure(failure);
                }
            }
            Fragment current = getCurrentFragment();
            if (current instanceof MainMenuFragment) {
                ((MainMenuFragment) current).refreshMode();
            }
        }
    };

    /**
     * A Rust preparation's failure, whole. A toast cannot hold the reason, and the reason is
     * what tells the player whether to free memory, wait or report the device.
     */
    private void showRustPrepareFailure(String reason) {
        if (isFinishing() || isDestroyed()) return;
        String message = git.artdeell.nemesis.rust.RustClientManager.describeFailure(this, reason);
        TextView text = new TextView(this);
        text.setText(message);
        text.setTextIsSelectable(true);
        text.setLineSpacing(0f, 1.15f);
        int pad = dp(20);
        text.setPadding(pad, dp(12), pad, dp(12));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(text);
        new AlertDialog.Builder(this)
                .setTitle(R.string.rust_prepare_failed_title)
                .setView(scroll)
                .setPositiveButton(R.string.rust_prepare_retry, (dialog, which) ->
                        git.artdeell.nemesis.rust.RustClientManager.startBackgroundPrepare(this))
                .setNegativeButton(R.string.rust_prepare_copy, (dialog, which) -> {
                    android.content.ClipboardManager clipboard =
                            (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    if (clipboard != null) {
                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText(
                                getString(R.string.rust_prepare_failed_title), message));
                        Toast.makeText(this, R.string.rust_prepare_copied, Toast.LENGTH_SHORT).show();
                    }
                })
                .setNeutralButton(R.string.rust_prepare_diagnostics, (dialog, which) ->
                        git.artdeell.nemesis.rust.RustClientManager.openDiagnostics(this))
                .show();
    }

    private void syncRustPrepareProgress() {
        if (RustClientManager.isPreparing()) {
            String msg = RustClientManager.getPrepareMessage();
            ProgressLayout.setTitle(ProgressLayout.RUST_PREPARE, getString(R.string.rust_preparing_title));
            ProgressLayout.setProgress(ProgressLayout.RUST_PREPARE,
                    RustClientManager.getPreparePercent(),
                    !msg.isEmpty() ? msg : getString(R.string.rust_preparing_title));
        } else {
            ProgressLayout.clearProgress(ProgressLayout.RUST_PREPARE);
        }
    }

    /** @return true when the file is a video rather than a picture */
    private static boolean isVideo(String path) {
        String lower = path.toLowerCase(java.util.Locale.ROOT);
        return lower.endsWith(".mp4") || lower.endsWith(".webm") || lower.endsWith(".m4v");
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private static int artFor(Fragment fragment) {
        if(fragment instanceof MainMenuFragment) return R.drawable.bg_home_hero;
        if(fragment instanceof ProfileTypeSelectFragment
                || fragment instanceof InstanceEditorFragment) return R.drawable.bg_instances;
        if(fragment instanceof SearchModFragment || fragment instanceof ModDetailFragment
                || fragment instanceof ModpackVersionsFragment || fragment instanceof ModVersionListFragment)
            return R.drawable.bg_discover;
        if(fragment instanceof SkinLibraryFragment) return R.drawable.bg_instances;
        if(fragment instanceof InventoryFragment) return R.drawable.bg_instances;
        if(fragment instanceof RustContentFragment || fragment instanceof InstallTargetFragment)
            return R.drawable.bg_instances;
        return R.drawable.bg_settings;
    }

    private static int blurFor(int art) {
        if(art == R.drawable.bg_home_hero) return R.drawable.bg_home_hero_blur;
        if(art == R.drawable.bg_instances) return R.drawable.bg_instances_blur;
        if(art == R.drawable.bg_discover) return R.drawable.bg_discover_blur;
        return R.drawable.bg_settings_blur;
    }

    /** Highlight the sidebar entry that matches the fragment currently on screen. */
    private void updateNavSelection(Fragment fragment) {
        int activeId = R.id.dock_nav_home;
        if(fragment instanceof LauncherPreferenceFragment) {
            activeId = R.id.dock_nav_settings;
        } else if(fragment instanceof InstanceListFragment
                || fragment instanceof ProfileTypeSelectFragment
                || fragment instanceof InstanceEditorFragment) {
            activeId = R.id.dock_nav_instances;
        } else if(fragment instanceof InstanceManageFragment) {
            Bundle args = fragment.getArguments();
            int sec = args != null ? args.getInt(InstanceManageFragment.ARG_SECTION, 0) : 0;
            if (sec == InstanceManageFragment.SECTION_WORLDS) activeId = R.id.dock_nav_worlds;
            else if (sec == InstanceManageFragment.SECTION_LOGS) activeId = R.id.dock_nav_logs;
            else activeId = R.id.dock_nav_instances;
        } else if(fragment instanceof SearchModFragment) {
            activeId = R.id.dock_nav_discover;
        } else if(fragment instanceof SkinLibraryFragment) {
            activeId = R.id.dock_nav_skins;
        } else if(fragment instanceof InventoryFragment) {
            activeId = R.id.dock_nav_inventory;
        } else if(fragment instanceof BackgroundsFragment) {
            activeId = R.id.dock_nav_backgrounds;
        }
        for(int id : NAV_BUTTON_IDS) {
            View v = findViewById(id);
            if (v != null) {
                boolean selected = id == activeId;
                v.setSelected(selected);
                // Only the destination that just became active pops, so the rail acknowledges
                // the move instead of jittering on every screen change.
                if (selected && id != mActiveNavId) Motion.pop(v);
            }
        }
        mActiveNavId = activeId;
    }

    /** Push the dock and the top bar out of the display cutout, leaving the artwork full bleed. */
    private void applyCutoutInsets(Insets cutout) {
        git.artdeell.nemesis.rust.JavaControlsConverter.saveDisplayCutoutInsets(
                this, cutout.left, cutout.top, cutout.right, cutout.bottom);
        View dock = findViewById(R.id.nav_dock);
        if (dock != null) {
            ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) dock.getLayoutParams();
            params.setMarginStart(dp(DOCK_SIDE_MARGIN_DP) + cutout.left);
            params.setMarginEnd(dp(DOCK_SIDE_MARGIN_DP) + cutout.right);
            params.bottomMargin = dp(DOCK_BOTTOM_MARGIN_DP) + cutout.bottom;
            dock.setLayoutParams(params);
        }
        View rail = findViewById(R.id.nav_rail);
        if (rail != null) {
            ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) rail.getLayoutParams();
            params.setMarginStart(dp(8) + cutout.left);
            params.topMargin = dp(10) + cutout.top;
            params.bottomMargin = dp(64) + cutout.bottom;
            rail.setLayoutParams(params);
        }
        View wordmark = findViewById(R.id.nav_wordmark);
        if (wordmark != null) {
            ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) wordmark.getLayoutParams();
            params.topMargin = dp(17) + cutout.top;
            wordmark.setLayoutParams(params);
        }
        for (int pillId : new int[]{R.id.boost_status_pill, R.id.account_spinner, R.id.account_chip_tap, R.id.dark_ui_pill}) {
            View p = findViewById(pillId);
            if (p != null) {
                ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) p.getLayoutParams();
                params.topMargin = dp(10) + cutout.top;
                p.setLayoutParams(params);
            }
        }
    }

    /** Stuff all the view boilerplate here */
    private void bindViews(){
        mFragmentView = findViewById(R.id.container_fragment);
        mAccountSpinner = findViewById(R.id.account_spinner);
        mAccountChipTap = findViewById(R.id.account_chip_tap);
        if(mAccountChipTap != null) {
            mAccountChipTap.setOnClickListener(v -> mAccountSpinner.showAccountMenu());
        }
        mNavDock = findViewById(R.id.nav_dock);
        mWordmark = findViewById(R.id.nav_wordmark);
        mBoostStatusPill = findViewById(R.id.boost_status_pill);
        mBoostStatusLabel = findViewById(R.id.boost_status_label);
        if (mBoostStatusPill != null) {
            updateBoostStatusPill();
            mBoostStatusPill.setOnClickListener(v -> openSettingsTab(LauncherPreferenceFragment.TAB_GAME_BOOSTER));
        }

        mDarkUiPill = findViewById(R.id.dark_ui_pill);
        mDarkUiSwitch = findViewById(R.id.switch_dark_ui);
        if (mDarkUiPill != null && mDarkUiSwitch != null) {
            updateDarkUiToggle();
            mDarkUiPill.setOnClickListener(v -> mDarkUiSwitch.toggle());
            mDarkUiSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
                if (!mUpdatingDarkSwitch) {
                    GameBoosterEngine.setDarkUi(this, isChecked);
                    Fragment current = getCurrentFragment();
                    if (current != null) updateChrome(current);
                    else applyWallpaperTheme(null);
                }
            });
        }

        mBackgroundArt = findViewById(R.id.background_art);
        mBackgroundBlur = findViewById(R.id.background_blur);
        mBackgroundScrim = findViewById(R.id.background_scrim);
        mBackgroundDim = findViewById(R.id.background_dim);
        mProgressLayout = findViewById(R.id.progress_layout);

        mWordmark.setOnLongClickListener(v -> {
            Tools.swapFragment(this, GamepadMapperFragment.class, GamepadMapperFragment.TAG, null);
            return true;
        });
        View navSettings = findViewById(R.id.dock_nav_settings);
        if(navSettings != null) {
            navSettings.setOnLongClickListener(v -> {
                showQuickActions();
                return true;
            });
        }
    }

    private void updateBoostStatusPill() {
        if (mBoostStatusLabel != null) {
            mBoostStatusLabel.setText(getString(R.string.boost_pill_format,
                    GameBoosterEngine.getModeLabel(this)));
        }
    }

    private void updateDarkUiToggle() {
        boolean darkUi = GameBoosterEngine.isDarkUi(this);
        if (mDarkUiSwitch != null && mDarkUiSwitch.isChecked() != darkUi) {
            mUpdatingDarkSwitch = true;
            mDarkUiSwitch.setChecked(darkUi);
            mUpdatingDarkSwitch = false;
        }
    }

    public void selectEdition(boolean rustMode) {
        if (RustClientManager.isRustMode(this) == rustMode) return;
        RustClientManager.setRustMode(this, rustMode);
        updateEditionToggle();
        Fragment current = getCurrentFragment();
        if (rustMode && (current instanceof InstanceListFragment
                || current instanceof ProfileTypeSelectFragment
                || current instanceof InstanceEditorFragment
                || current instanceof InstanceManageFragment
                || current instanceof RustContentFragment)) {
            Tools.backToMainMenu(this);
            return;
        }
        if (current instanceof MainMenuFragment) {
            ((MainMenuFragment) current).refreshMode();
        } else if (current instanceof SearchModFragment) {
            ((SearchModFragment) current).refreshMode();
        } else if (current instanceof LauncherPreferenceFragment) {
            ((LauncherPreferenceFragment) current).refreshMode();
        }
        applyWallpaperTheme(current);
    }

    private void updateEditionToggle() {
        boolean rustMode = RustClientManager.isRustMode(this);
        setRustSelected(rustMode);
        // Java instances have no meaning for the Rust engine, so the rail keeps only chrome.
        View railScroll = findViewById(R.id.nav_rail_scroll);
        if (railScroll != null) railScroll.setVisibility(rustMode ? View.GONE : View.VISIBLE);
        applyWallpaperTheme(getCurrentFragment());
    }
}
