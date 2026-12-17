package git.artdeell.nemesis.fragments;

import android.content.BroadcastReceiver;

import java.io.File;
import java.io.IOException;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.SwitchCompat;
import androidx.fragment.app.Fragment;

import com.kdt.mcgui.mcVersionSpinner;

import git.artdeell.nemesis.NemesisApplication;
import git.artdeell.nemesis.R;
import git.artdeell.nemesis.Tools;
import git.artdeell.nemesis.backgrounds.WallpaperTheme;
import git.artdeell.nemesis.extra.ExtraConstants;
import git.artdeell.nemesis.extra.ExtraCore;
import git.artdeell.nemesis.instances.DisplayInstance;
import git.artdeell.nemesis.instances.Instance;
import git.artdeell.nemesis.instances.InstanceAdapterExtra;
import git.artdeell.nemesis.rust.RustClientManager;

import java.io.File;

/** Home dashboard: the selected instance (or Rust client in Rust mode), and the play button. */
public class MainMenuFragment extends Fragment {
    public static final String TAG = "MainMenuFragment";

    private mcVersionSpinner mVersionSpinner;
    private TextView mInstanceButton;
    private ImageButton mInstanceSettingsButton;
    private TextView mPlayButton;
    private TextView mName, mMeta;
    private TextView mChipLoader, mChipMods, mChipWorlds, mChipPacks;
    private View mLaunchWithRustPill;
    private SwitchCompat mLaunchWithRustSwitch;
    private String mVersion;
    private Object mLastSelection;
    private int mBindToken;
    private boolean mReceiverRegistered;
    private boolean mEntrancePlayed;

    private final BroadcastReceiver mRustStateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (isAdded()) refreshMode();
        }
    };

    public MainMenuFragment() {
        super(R.layout.fragment_launcher);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        // Which build this is: a tester cannot tell an old apk from a new one otherwise, and a
        // report against the old build reads as "nothing changed".
        TextView buildTag = view.findViewById(R.id.home_build_tag);
        if (buildTag != null) {
            java.util.regex.Matcher matcher =
                    java.util.regex.Pattern.compile("-([0-9a-fA-F]{7,40})-")
                            .matcher(git.artdeell.nemesis.BuildConfig.VERSION_NAME);
            buildTag.setText(matcher.find() ? matcher.group(1)
                    : git.artdeell.nemesis.BuildConfig.VERSION_NAME);
            // The tag is the way into a report of what the device is actually doing: two rounds
            // of "nothing changed" were guesswork because none of this was visible.
            buildTag.setOnClickListener(v -> showDiagnostics());
        }
        mName = view.findViewById(R.id.hero_instance_name);
        mMeta = view.findViewById(R.id.hero_instance_meta);
        mChipLoader = view.findViewById(R.id.home_chip_loader);
        mChipMods = view.findViewById(R.id.home_chip_mods);
        mChipWorlds = view.findViewById(R.id.home_chip_worlds);
        mChipPacks = view.findViewById(R.id.home_chip_packs);
        mLaunchWithRustPill = view.findViewById(R.id.launch_with_rust_pill);
        mLaunchWithRustSwitch = view.findViewById(R.id.switch_launch_with_rust);
        if (mLaunchWithRustPill != null && mLaunchWithRustSwitch != null) {
            mLaunchWithRustPill.setOnClickListener(v -> mLaunchWithRustSwitch.toggle());
            mLaunchWithRustSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
                if (isAdded() && getActivity() instanceof git.artdeell.nemesis.LauncherActivity) {
                    ((git.artdeell.nemesis.LauncherActivity) getActivity()).selectEdition(isChecked);
                }
            });
        }

        mVersionSpinner = view.findViewById(R.id.mc_version_spinner);
        mInstanceButton = view.findViewById(R.id.home_instance_button);
        mInstanceSettingsButton = view.findViewById(R.id.home_instance_settings_button);
        mPlayButton = view.findViewById(R.id.play_button);

        mVersionSpinner.setSelectionChangeListener(selection -> {
            mLastSelection = selection;
            if (!isRustMode()) bind(selection);
        });

        mPlayButton.setOnClickListener(v -> onPlayClicked());
        mInstanceButton.setOnClickListener(v -> {
            if (isRustMode()) openRustLibrary();
            else openInstanceList();
        });
        mName.setOnClickListener(v -> {
            if (isRustMode()) openRustLibrary();
            else openInstanceList();
        });
        mInstanceSettingsButton.setOnClickListener(v -> {
            if (isRustMode()) openRustLibrary();
            else openInstanceManagement();
        });

        refreshMode();
        if (!mEntrancePlayed) {
            mEntrancePlayed = true;
            playEntranceAnimations(view);
        }
    }

    private void playEntranceAnimations(@NonNull View root) {
        View[] sequence = new View[]{
                root.findViewById(R.id.hero_instance_name),
                root.findViewById(R.id.hero_instance_meta),
                root.findViewById(R.id.home_chips),
                root.findViewById(R.id.home_action_row)
        };
        float offset = 44f * getResources().getDisplayMetrics().density;
        DecelerateInterpolator interp = new DecelerateInterpolator(2.0f);
        for (int i = 0; i < sequence.length; i++) {
            View v = sequence[i];
            if (v == null) continue;
            v.setAlpha(0f);
            v.setTranslationY(offset);
            v.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setStartDelay(55L * i)
                    .setDuration(400)
                    .setInterpolator(interp)
                    .start();
        }
    }

    private boolean isRustMode() {
        return isAdded() && RustClientManager.isRustMode(requireContext());
    }

    private void onPlayClicked() {
        if (!isAdded()) return;
        if (!isRustMode()) {
            ExtraCore.setValue(ExtraConstants.LAUNCH_GAME, true);
            return;
        }
        RustClientManager.launch(requireContext());
    }

    /** Syncs the Launch-with-Rust toggle with the stored mode. */
    private void syncEditionToggle() {
        if (mLaunchWithRustSwitch == null) return;
        boolean rustMode = RustClientManager.isRustMode(requireContext());
        if (mLaunchWithRustSwitch.isChecked() != rustMode) {
            mLaunchWithRustSwitch.setChecked(rustMode);
        }
        if (mLaunchWithRustPill != null) {
            mLaunchWithRustPill.setSelected(rustMode);
        }
    }

    /** Refreshes the home dashboard for the current Java vs Rust launch mode. */
    public void refreshMode() {
        if (!isAdded() || mName == null) return;
        syncEditionToggle();
        if (isRustMode()) {
            mBindToken++;
            mVersionSpinner.setVisibility(View.GONE);
            mInstanceButton.setVisibility(View.GONE);
            mInstanceSettingsButton.setVisibility(View.VISIBLE);
            mPlayButton.setText(R.string.play_rust);
            mName.setText(R.string.rust_home_title);
            if (RustClientManager.isPreparing()) {
                String msg = RustClientManager.getPrepareMessage();
                int pct = RustClientManager.getPreparePercent();
                mMeta.setText(msg.isEmpty()
                        ? getString(R.string.rust_home_downloading)
                        : (msg + (pct > 0 ? (" (" + pct + "%)") : "")));
            } else {
                mMeta.setText(RustClientManager.isResourcesPrepared(requireContext())
                        ? R.string.rust_home_ready
                        : R.string.rust_home_download_play);
            }
            setChip(mChipLoader, getString(R.string.rust_home_chip_engine));
            setChip(mChipMods, null);
            setChip(mChipWorlds, null);
            setChip(mChipPacks, null);
        } else {
            mPlayButton.setText(R.string.main_play);
            mVersionSpinner.setVisibility(View.VISIBLE);
            mInstanceButton.setVisibility(View.VISIBLE);
            mInstanceButton.setText(R.string.home_version_button);
            mInstanceButton.setCompoundDrawablesRelativeWithIntrinsicBounds(
                    0, 0, R.drawable.ic_ui_chevron_down, 0);
            mInstanceSettingsButton.setVisibility(View.VISIBLE);
            if (mLastSelection != null) {
                bind(mLastSelection);
            }
        }
        WallpaperTheme.applyToViewTree(getView(), WallpaperTheme.current(requireContext()));
    }

    private void openInstanceList() {
        Tools.swapFragment(requireActivity(), InstanceListFragment.class, InstanceListFragment.TAG, null);
    }

    private void openInstanceManagement() {
        Bundle args = new Bundle();
        args.putInt(InstanceManageFragment.ARG_SECTION, InstanceManageFragment.SECTION_MODS);
        Tools.swapFragment(requireActivity(), InstanceManageFragment.class, InstanceManageFragment.TAG, args);
    }

    /** Opens the Rust Library: worlds, resource packs and shader packs of the Starling game folder. */
    private void openRustLibrary() {
        Tools.swapFragment(requireActivity(), RustContentFragment.class, RustContentFragment.TAG, null);
    }

    private void bind(Object selection) {
        int token = ++mBindToken;
        if (selection instanceof DisplayInstance) {
            DisplayInstance instance = (DisplayInstance) selection;
            String name = Tools.validOrNullString(instance.name);
            mVersion = displayVersion(instance.versionId);
            mName.setText(name != null ? name
                    : mVersion != null ? mVersion : getString(R.string.main_menu_select_instance));
            mMeta.setText(mVersion != null
                    ? getString(R.string.main_menu_version_format, mVersion)
                    : getString(R.string.main_menu_select_instance));
            loadFacts(instance, token);
        } else if (selection instanceof InstanceAdapterExtra) {
            InstanceAdapterExtra extra = (InstanceAdapterExtra) selection;
            mVersion = null;
            mName.setText(R.string.main_menu_select_instance);
            mMeta.setText(extra.name);
            setChip(mChipLoader, null);
            setChip(mChipMods, null);
            setChip(mChipWorlds, null);
            setChip(mChipPacks, null);
        }
    }

    /** Reads the loader and the content of the instance off the main thread. */
    private void loadFacts(DisplayInstance instance, int token) {
        NemesisApplication.sExecutorService.execute(() -> {
            File root = instance.getInstanceRoot();
            String loader = null;
            int mods = 0, worlds = 0, packs = 0;
            String verLower = instance.versionId == null ? "" : instance.versionId.toLowerCase(java.util.Locale.ROOT);
            if (verLower.contains("fabric")) loader = "fabric";
            else if (verLower.contains("neoforge")) loader = "neoforge";
            else if (verLower.contains("forge")) loader = "forge";
            else if (verLower.contains("quilt")) loader = "quilt";
            if (root != null) {
                if (loader == null) {
                    if (new File(root, "libraries/net/fabricmc/fabric-loader").exists()
                            || new File(root, ".fabric").exists()) loader = "fabric";
                    else if (new File(root, "libraries/net/neoforged/neoforge").exists()) loader = "neoforge";
                    else if (new File(root, "libraries/net/minecraftforge/forge").exists()) loader = "forge";
                    else if (new File(root, "libraries/org/quiltmc/quilt-loader").exists()) loader = "quilt";
                    else loader = "vanilla";
                }
                mods = count(root, "mods", true);
                worlds = count(root, "saves", false);
                packs = count(root, "resourcepacks", true) + count(root, "shaderpacks", true);
            }
            final String foundLoader = loader;
            final int foundMods = mods, foundWorlds = worlds, foundPacks = packs;
            Tools.runOnUiThread(() -> {
                if (!isAdded() || token != mBindToken || isRustMode()) return;
                if (foundLoader == null) {
                    setChip(mChipLoader, null);
                    setChip(mChipMods, null);
                    setChip(mChipWorlds, null);
                    setChip(mChipPacks, null);
                    return;
                }
                String loaderName;
                switch (foundLoader) {
                    case "fabric": loaderName = getString(R.string.home_loader_fabric); break;
                    case "forge": loaderName = getString(R.string.home_loader_forge); break;
                    case "neoforged":
                    case "neoforge": loaderName = getString(R.string.home_loader_neoforge); break;
                    case "quilt": loaderName = getString(R.string.home_loader_quilt); break;
                    default: loaderName = getString(R.string.home_loader_vanilla); break;
                }
                mMeta.setText(mVersion != null
                        ? getString(R.string.main_menu_version_format, mVersion) + " · " + loaderName
                        : loaderName);
                setChip(mChipLoader, loaderName);
                setChip(mChipMods, foundMods > 0 ? getString(R.string.home_chip_mods, foundMods) : null);
                setChip(mChipWorlds, foundWorlds > 0 ? getString(R.string.home_chip_worlds, foundWorlds) : null);
                setChip(mChipPacks, foundPacks > 0 ? getString(R.string.home_chip_packs, foundPacks) : null);
            });
        });
    }

    private static void setChip(TextView chip, String text) {
        if (text == null) {
            chip.setVisibility(View.GONE);
        } else {
            chip.setText(text);
            chip.setVisibility(View.VISIBLE);
        }
    }

    /** @param files true to count files, false to count directories */
    private static int count(File gameDirectory, String name, boolean files) {
        File[] children = new File(gameDirectory, name).listFiles();
        if (children == null) return 0;
        int count = 0;
        for (File child : children) {
            if (child.isDirectory() != files) count++;
        }
        return count;
    }

    private String displayVersion(String versionId) {
        String version = Tools.validOrNullString(versionId);
        if (Instance.VERSION_LATEST_RELEASE.equalsIgnoreCase(version)) {
            return getString(R.string.profiles_latest_release);
        } else if (Instance.VERSION_LATEST_SNAPSHOT.equalsIgnoreCase(version)) {
            return getString(R.string.profiles_latest_snapshot);
        }
        return version;
    }

    @Override
    public void onStart() {
        super.onStart();
        IntentFilter filter = new IntentFilter(RustClientManager.ACTION_RUST_STATE_CHANGED);
        filter.addAction(io.github.juanluci.starling.RustPrepareService.ACTION_PROGRESS);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requireContext().registerReceiver(mRustStateReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            requireContext().registerReceiver(mRustStateReceiver, filter);
        }
        mReceiverRegistered = true;
        RustClientManager.prepareObserved();
    }

    @Override
    public void onStop() {
        super.onStop();
        if (mReceiverRegistered) {
            requireContext().unregisterReceiver(mRustStateReceiver);
            mReceiverRegistered = false;
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (mVersionSpinner != null) mVersionSpinner.setSelectionChangeListener(null);
        mVersionSpinner = null;
        mBindToken++;
    }

    @Override
    public void onResume() {
        super.onResume();
        ExtraCore.setValue(ExtraConstants.REFRESH_ACCOUNT_SPINNER, true);
        refreshMode();
    }

    /** What this device is really running, for a report that can be acted on. */
    private void showDiagnostics() {
        StringBuilder report = new StringBuilder();
        report.append("Build: ").append(git.artdeell.nemesis.BuildConfig.VERSION_NAME).append("\n\n");

        File ota = git.artdeell.nemesis.rust.RustClientManager.findOtaSunriseLib(requireContext());
        report.append("Rust engine: ")
                .append(ota != null ? "OTA update " + ota.getName() : "built into this APK")
                .append("\n");
        report.append("Game folder: ")
                .append(git.artdeell.nemesis.rust.RustClientManager.getActiveGameDir(requireContext()))
                .append("\n\n");

        report.append("Overlay permission: ")
                .append(android.provider.Settings.canDrawOverlays(requireContext())
                        ? "granted" : "not granted").append("\n");
        File status = new File(requireContext().getFilesDir(), "overlay-status.txt");
        report.append("Overlay window: ");
        try {
            report.append(status.isFile()
                    ? org.apache.commons.io.FileUtils.readFileToString(status,
                            java.nio.charset.StandardCharsets.UTF_8).trim()
                    : "no game session recorded yet");
        } catch (IOException e) {
            report.append("unreadable: ").append(e.getMessage());
        }
        report.append("\n\n");

        // What the game and its menu did, in order: the one record that can say why a game that
        // was only asked for its menu started again.
        String trace = git.artdeell.nemesis.overlay.OverlayStatus.traceText(requireContext());
        report.append("Game and menu trace:\n");
        report.append(trace != null ? trace : "no game session recorded yet");

        new android.app.AlertDialog.Builder(requireContext())
                .setTitle("Nemesis diagnostics")
                .setMessage(report.toString().trim())
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

}
