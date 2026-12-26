package git.artdeell.nemesis.fragments;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.kdt.mcgui.mcVersionSpinner;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import git.artdeell.nemesis.NemesisApplication;
import git.artdeell.nemesis.R;
import git.artdeell.nemesis.Tools;
import git.artdeell.nemesis.backgrounds.WallpaperTheme;
import git.artdeell.nemesis.booster.GameBoosterEngine;
import git.artdeell.nemesis.extra.ExtraConstants;
import git.artdeell.nemesis.extra.ExtraCore;
import git.artdeell.nemesis.instances.DisplayInstance;
import git.artdeell.nemesis.instances.Instance;
import git.artdeell.nemesis.instances.InstanceAdapterExtra;
import git.artdeell.nemesis.instances.InstanceIconProvider;
import git.artdeell.nemesis.instances.InstanceMeta;
import git.artdeell.nemesis.instances.Instances;
import git.artdeell.nemesis.rust.RustClientManager;
import git.artdeell.nemesis.ui.Motion;

/**
 * Home dashboard: the selected instance cockpit (facts, content cards, library) and the launch
 * action. Everything on this screen animates with the shared Material 3D motion foundation.
 */
public class MainMenuFragment extends Fragment {
    public static final String TAG = "MainMenuFragment";

    private mcVersionSpinner mVersionSpinner;
    private TextView mPlayButton, mName;
    private TextView mVersionsValue;
    private TextView mFactMc, mFactLoader, mFactPlaytime, mFactLastPlayed;
    private TextView mModsSubtitle, mSavesSubtitle, mPacksSubtitle, mShaderSubtitle, mScreenshotsSubtitle;
    private LinearLayout mModAvatars;
    private View mCards;

    private String mVersion;
    private Object mLastSelection;
    private int mBindToken;
    private boolean mReceiverRegistered;
    private boolean mEntrancePlayed;
    private DisplayInstance mBoundInstance;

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
            // The tag is the way into a report of what the device is actually doing.
            buildTag.setOnClickListener(v -> showDiagnostics());
        }

        mName = view.findViewById(R.id.hero_instance_name);
        mVersionsValue = view.findViewById(R.id.dash_versions_value);
        mFactMc = view.findViewById(R.id.fact_mc_value);
        mFactLoader = view.findViewById(R.id.fact_loader_value);
        mFactPlaytime = view.findViewById(R.id.fact_playtime_value);
        mFactLastPlayed = view.findViewById(R.id.fact_last_played_value);
        mModsSubtitle = view.findViewById(R.id.dash_mods_subtitle);
        mSavesSubtitle = view.findViewById(R.id.dash_saves_subtitle);
        mPacksSubtitle = view.findViewById(R.id.dash_packs_subtitle);
        mShaderSubtitle = view.findViewById(R.id.dash_shader_subtitle);
        mScreenshotsSubtitle = view.findViewById(R.id.dash_screenshots_subtitle);
        mModAvatars = view.findViewById(R.id.dash_mod_avatars);
        mCards = view.findViewById(R.id.home_cards);
        mVersionSpinner = view.findViewById(R.id.mc_version_spinner);
        mPlayButton = view.findViewById(R.id.play_button);

        mVersionSpinner.setSelectionChangeListener(selection -> {
            mLastSelection = selection;
            if (!isRustMode()) bind(selection);
        });

        bindActions(view);

        refreshMode();
        if (!mEntrancePlayed) {
            mEntrancePlayed = true;
            playEntranceAnimations(view);
        }
        refreshRail();
        WallpaperTheme.applyToViewTree(view, WallpaperTheme.current(requireContext()));
    }

    /** Binds every interactive surface of the dashboard. */
    private void bindActions(@NonNull View view) {
        mPlayButton.setOnClickListener(v -> onPlayClicked());

        View launchOptions = view.findViewById(R.id.play_dropdown_button);
        if (launchOptions != null) {
            launchOptions.setOnClickListener(v -> openInstanceList());
            Motion.press3D(launchOptions, 7f);
        }

        // The title and its version caption are the way into the instance list, as in the reference.
        mName.setOnClickListener(v -> {
            if (isRustMode()) openRustLibrary();
            else openInstanceList();
        });
        Motion.press3D(mName, 3f);
        View versions = view.findViewById(R.id.dash_versions_chip);
        if (versions != null) {
            versions.setOnClickListener(v -> {
                if (isRustMode()) openRustLibrary();
                else openInstanceList();
            });
        }

        bindCard(view, R.id.dash_card_mods, R.id.dash_manage_mods,
                InstanceManageFragment.SECTION_MODS);
        bindCard(view, R.id.dash_card_saves, R.id.dash_manage_saves,
                InstanceManageFragment.SECTION_WORLDS);
        bindCard(view, R.id.dash_card_packs, R.id.dash_manage_packs,
                InstanceManageFragment.SECTION_RESOURCEPACKS);
        bindCard(view, R.id.dash_card_shaders, R.id.dash_manage_shaders,
                InstanceManageFragment.SECTION_SHADERPACKS);

        View screenshots = view.findViewById(R.id.dash_card_screenshots);
        if (screenshots != null) {
            screenshots.setOnClickListener(v -> openScreenshots());
            Motion.press3D(screenshots, 4f);
        }
        View expand = view.findViewById(R.id.dash_screenshots_expand);
        if (expand != null) expand.setOnClickListener(v -> openScreenshots());

        ImageButton copy = view.findViewById(R.id.dash_copy_version);
        if (copy != null) {
            copy.setOnClickListener(v -> copyVersion());
            Motion.press3D(copy, 9f);
        }

        Motion.press3D(mPlayButton, 6f);
    }

    /** Binds a content card and its "manage" link to the matching instance section. */
    private void bindCard(@NonNull View root, int cardId, int linkId, int section) {
        View card = root.findViewById(cardId);
        if (card != null) {
            card.setOnClickListener(v -> openSection(section));
            Motion.press3D(card, 4.5f);
        }
        View link = root.findViewById(linkId);
        if (link != null) link.setOnClickListener(v -> openSection(section));
    }

    private void playEntranceAnimations(@NonNull View root) {
        // A single choreographed wave: header, facts, mosaic, then the library panel.
        Motion.cascadeIn(root, new int[]{
                R.id.home_hero,
                R.id.home_facts,
                R.id.home_cards
        }, 30, 75);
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

    /** Keeps the shell rail's edition tile in step with the stored launch mode. */
    private void syncRailEdition() {
        if (getActivity() instanceof git.artdeell.nemesis.LauncherActivity) {
            ((git.artdeell.nemesis.LauncherActivity) getActivity())
                    .setRustSelected(RustClientManager.isRustMode(requireContext()));
        }
    }

    /** Refreshes the home dashboard for the current Java vs Rust launch mode. */
    public void refreshMode() {
        if (!isAdded() || mName == null) return;
        syncRailEdition();
        if (isRustMode()) {
            mBindToken++;
            mBoundInstance = null;
            mVersionSpinner.setVisibility(View.GONE);
            mPlayButton.setText(R.string.play_rust);
            mName.setText(R.string.rust_home_title);
            // The caption stays as short as a version id; the engine's state is a word, not a
            // sentence, or it pushes the launch button off the header.
            if (mVersionsValue != null) {
                if (RustClientManager.isPreparing()) {
                    int pct = RustClientManager.getPreparePercent();
                    mVersionsValue.setText(pct > 0
                            ? getString(R.string.dash_rust_preparing_percent, pct)
                            : getString(R.string.dash_rust_preparing));
                } else {
                    mVersionsValue.setText(RustClientManager.isResourcesPrepared(requireContext())
                            ? R.string.dash_rust_ready
                            : R.string.dash_rust_not_installed);
                }
            }
            setFact(mFactMc, getString(R.string.rust_home_chip_engine));
            setFact(mFactLoader, getString(R.string.rust_home_chip_engine));
            setFact(mFactPlaytime, null);
            setFact(mFactLastPlayed, null);
            // The mosaic stays: it is the dashboard's shape. In Rust mode its cards open the
            // Rust library instead of a Java instance folder.
            if (mCards != null) mCards.setVisibility(View.VISIBLE);
            if (mModsSubtitle != null) mModsSubtitle.setText(R.string.dash_mods_none);
            if (mSavesSubtitle != null) mSavesSubtitle.setText(R.string.dash_worlds_none);
            if (mPacksSubtitle != null) mPacksSubtitle.setText(R.string.dash_packs_none);
            if (mShaderSubtitle != null) mShaderSubtitle.setText(R.string.dash_shader_none);
            if (mScreenshotsSubtitle != null) {
                mScreenshotsSubtitle.setText(R.string.dash_screenshots_none);
            }
            if (mModAvatars != null) mModAvatars.removeAllViews();
        } else {
            mPlayButton.setText(R.string.dash_launch);
            mVersionSpinner.setVisibility(View.VISIBLE);
            if (mCards != null) mCards.setVisibility(View.VISIBLE);
            if (mLastSelection != null) bind(mLastSelection);
            refreshRail();
        }
        WallpaperTheme.applyToViewTree(getView(), WallpaperTheme.current(requireContext()));
    }

    private void openInstanceList() {
        Tools.swapFragment(requireActivity(), InstanceListFragment.class,
                InstanceListFragment.TAG, null);
    }

    /** Opens one section of the instance manager (mods, packs, shaders, worlds...). */
    private void openSection(int section) {
        if (!isAdded()) return;
        if (isRustMode()) {
            openRustLibrary();
            return;
        }
        Bundle args = new Bundle();
        args.putInt(InstanceManageFragment.ARG_SECTION, section);
        Tools.swapFragment(requireActivity(), InstanceManageFragment.class,
                InstanceManageFragment.TAG, args);
    }

    /** Opens the Rust Library: worlds, resource packs and shader packs of the Starling folder. */
    private void openRustLibrary() {
        Tools.swapFragment(requireActivity(), RustContentFragment.class,
                RustContentFragment.TAG, null);
    }

    private void bind(Object selection) {
        int token = ++mBindToken;
        if (selection instanceof DisplayInstance) {
            DisplayInstance instance = (DisplayInstance) selection;
            mBoundInstance = instance;
            String name = Tools.validOrNullString(instance.name);
            mVersion = displayVersion(instance.versionId);
            mName.setText(name != null ? name
                    : mVersion != null ? mVersion : getString(R.string.main_menu_select_instance));
            if (mVersionsValue != null) {
                mVersionsValue.setText(Tools.validOrNullString(instance.versionId) != null
                        ? instance.versionId : getString(R.string.dash_fact_unknown));
            }
            bindFacts(instance);
            loadFacts(instance, token);
        } else if (selection instanceof InstanceAdapterExtra) {
            InstanceAdapterExtra extra = (InstanceAdapterExtra) selection;
            mVersion = null;
            mBoundInstance = null;
            mName.setText(R.string.main_menu_select_instance);
            setFact(mFactMc, null);
            setFact(mFactLoader, null);
            setFact(mFactPlaytime, null);
            setFact(mFactLastPlayed, null);
            if (mVersionsValue != null) {
                mVersionsValue.setText(getString(R.string.dash_fact_unknown));
            }
            if (mModsSubtitle != null) mModsSubtitle.setText(R.string.dash_mods_none);
            if (mSavesSubtitle != null) mSavesSubtitle.setText(R.string.dash_worlds_none);
            if (mPacksSubtitle != null) mPacksSubtitle.setText(R.string.dash_packs_none);
            if (mShaderSubtitle != null) mShaderSubtitle.setText(R.string.dash_shader_none);
            if (mScreenshotsSubtitle != null) {
                mScreenshotsSubtitle.setText(R.string.dash_screenshots_none);
            }
            if (mModAvatars != null) mModAvatars.removeAllViews();
        }
    }

    /** Binds the facts that do not need a directory scan (versions, playtime statistics). */
    private void bindFacts(@NonNull DisplayInstance instance) {
        String gameVersion = gameVersion(instance.versionId);
        setFact(mFactMc, gameVersion);
        setFact(mFactLoader, loaderVersionLabel(instance.versionId));
        String key = instanceKey(instance);
        long ms = GameBoosterEngine.getPlaytimeMs(requireContext(), key);
        setFact(mFactPlaytime, ms > 0
                ? GameBoosterEngine.formatPlaytime(ms)
                : getString(R.string.dash_playtime_none));
        long last = GameBoosterEngine.getLastPlayedMs(requireContext(), key);
        setFact(mFactLastPlayed, last > 0 ? formatDate(last)
                : getString(R.string.dash_last_played_never));
    }

    /** Reads the loader, the content counts and the shader name off the main thread. */
    private void loadFacts(@NonNull DisplayInstance instance, int token) {
        NemesisApplication.sExecutorService.execute(() -> {
            final File root = instance.getInstanceRoot();
            final String loader = detectLoader(instance, root);
            int modCount = 0, worldCount = 0, packCount = 0, shotCount = 0;
            String shaderName = null;
            ArrayList<String> modNames = new ArrayList<>();
            if (root != null) {
                modCount = count(root, "mods", true);
                worldCount = count(root, "saves", false);
                packCount = count(root, "resourcepacks", true);
                shotCount = count(root, "screenshots", true);
                shaderName = firstName(new File(root, "shaderpacks"));
                modNames = firstNames(new File(root, "mods"), 4);
            }
            final int mods = modCount, worlds = worldCount, packs = packCount;
            final int shots = shotCount;
            final String foundShader = shaderName;
            final ArrayList<String> foundMods = modNames;
            Tools.runOnUiThread(() -> {
                if (!isAdded() || token != mBindToken || isRustMode()) return;
                // "Versions / 1.20.1-forge-47.3.22" in the reference is this caption.
                if (mVersionsValue != null) {
                    String id = Tools.validOrNullString(instance.versionId);
                    mVersionsValue.setText(id != null ? id : loaderDisplayName(loader));
                }
                setFact(mFactLoader, loaderVersionLabelFor(loader, instance.versionId));
                if (mModsSubtitle != null) {
                    mModsSubtitle.setText(mods > 0
                            ? getString(R.string.dash_mods_enabled, mods)
                            : getString(R.string.dash_mods_none));
                }
                if (mSavesSubtitle != null) {
                    mSavesSubtitle.setText(worlds > 0
                            ? getString(R.string.dash_worlds_count, worlds)
                            : getString(R.string.dash_worlds_none));
                }
                if (mPacksSubtitle != null) {
                    mPacksSubtitle.setText(packs > 0
                            ? getString(R.string.dash_packs_enabled, packs)
                            : getString(R.string.dash_packs_none));
                }
                if (mShaderSubtitle != null) {
                    mShaderSubtitle.setText(foundShader != null
                            ? getString(R.string.dash_shader_using, stripExtension(foundShader))
                            : getString(R.string.dash_shader_none));
                }
                if (mScreenshotsSubtitle != null) {
                    mScreenshotsSubtitle.setText(shots > 0
                            ? getString(R.string.dash_screenshots_count, shots)
                            : getString(R.string.dash_screenshots_none));
                }
                renderAvatars(foundMods, mods);
            });
        });
    }

    /** Builds the little stack of mod avatars shown on the mods card. */
    private void renderAvatars(@Nullable List<String> names, int totalMods) {
        if (!isAdded() || mModAvatars == null) return;
        mModAvatars.removeAllViews();
        if (names == null || names.isEmpty() || totalMods <= 0) return;
        float density = getResources().getDisplayMetrics().density;
        int size = Math.round(22 * density);
        int margin = Math.round(4 * density);
        int[] palette = {0xFF9BD0FF, 0xFFF7B8D8, 0xFFFFE2A0, 0xFFA8EFC8, 0xFFC9B8FF, 0xFFFFC6A0};
        int shown = Math.min(names.size(), totalMods > 4 ? 3 : 4);
        for (int i = 0; i < shown; i++) {
            TextView avatar = new TextView(requireContext());
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(size, size);
            params.setMarginEnd(margin);
            avatar.setLayoutParams(params);
            avatar.setGravity(Gravity.CENTER);
            avatar.setText(initialOf(names.get(i)));
            avatar.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.5f);
            avatar.setTextColor(0xFF10131A);
            avatar.setIncludeFontPadding(false);
            avatar.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(palette[i % palette.length]);
            circle.setStroke(Math.max(1, Math.round(density)), 0x40FFFFFF);
            avatar.setBackground(circle);
            mModAvatars.addView(avatar);
        }
        if (totalMods > shown) {
            TextView more = new TextView(requireContext());
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, size);
            more.setLayoutParams(params);
            more.setGravity(Gravity.CENTER);
            more.setPadding(Math.round(6 * density), 0, Math.round(6 * density), 0);
            more.setText(getString(R.string.dash_mod_avatars_more, totalMods - shown));
            more.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8f);
            more.setTextColor(0xCCFFFFFF);
            more.setIncludeFontPadding(false);
            GradientDrawable pill = new GradientDrawable();
            pill.setCornerRadius(size / 2f);
            pill.setColor(0x2EFFFFFF);
            pill.setStroke(Math.max(1, Math.round(density)), 0x40FFFFFF);
            more.setBackground(pill);
            mModAvatars.addView(more);
        }
    }

    /**
     * The instance tiles now live in the shell's left rail, so the dashboard just asks the shell
     * to redraw it after a selection or a mode change.
     */
    private void refreshRail() {
        if (getActivity() instanceof git.artdeell.nemesis.LauncherActivity) {
            ((git.artdeell.nemesis.LauncherActivity) getActivity()).refreshRail();
        }
    }

    /** Copies the selected version id to the clipboard. */
    private void copyVersion() {
        if (!isAdded() || mBoundInstance == null) return;
        String version = Tools.validOrNullString(mBoundInstance.versionId);
        if (version == null) return;
        ClipboardManager clipboard =
                (ClipboardManager) requireContext().getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null) return;
        clipboard.setPrimaryClip(ClipData.newPlainText("version", version));
        Toast.makeText(requireContext(), R.string.dash_version_copied, Toast.LENGTH_SHORT).show();
    }

    /** Opens the screenshots folder of the selected instance. */
    private void openScreenshots() {
        if (!isAdded() || mBoundInstance == null) return;
        File root = mBoundInstance.getInstanceRoot();
        if (root == null) return;
        File shots = new File(root, "screenshots");
        if (!shots.isDirectory() || count(root, "screenshots", true) == 0) {
            Toast.makeText(requireContext(), R.string.dash_screenshots_none,
                    Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Tools.openPath(requireContext(), shots, false);
        } catch (Exception e) {
            Toast.makeText(requireContext(), R.string.dash_screenshots_open_failed,
                    Toast.LENGTH_SHORT).show();
        }
    }

    private static void setFact(TextView view, @Nullable String value) {
        if (view == null) return;
        view.setText(value == null || value.isEmpty() ? "—" : value);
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

    @Nullable
    private static String firstName(File directory) {
        File[] children = directory.listFiles();
        if (children == null) return null;
        for (File child : children) {
            if (child.isHidden()) continue;
            return child.getName();
        }
        return null;
    }

    @NonNull
    private static ArrayList<String> firstNames(File directory, int max) {
        ArrayList<String> names = new ArrayList<>();
        File[] children = directory.listFiles();
        if (children == null) return names;
        for (File child : children) {
            if (child.isHidden()) continue;
            names.add(stripExtension(child.getName()));
            if (names.size() >= max) break;
        }
        return names;
    }

    @NonNull
    private static String stripExtension(@Nullable String name) {
        if (name == null) return "";
        int dot = name.lastIndexOf('.');
        if (dot > 0) return name.substring(0, dot);
        return name;
    }

    @NonNull
    private static String initialOf(@Nullable String name) {
        if (name == null) return "?";
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (Character.isLetterOrDigit(c)) {
                return String.valueOf(Character.toUpperCase(c));
            }
        }
        return "?";
    }

    /** The key the booster uses for per-instance playtime. */
    @NonNull
    private static String instanceKey(@NonNull DisplayInstance instance) {
        File root = instance.getInstanceRoot();
        return root != null ? root.getName() : "default";
    }

    /** Extracts the Minecraft version (the 1.x token) from a version id. */
    @Nullable
    private static String gameVersion(@Nullable String versionId) {
        if (versionId == null) return null;
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("\\b(\\d+\\.\\d+(?:\\.\\d+)?)\\b").matcher(versionId);
        String fallback = null;
        while (matcher.find()) {
            String token = matcher.group(1);
            try {
                int major = Integer.parseInt(token.substring(0, token.indexOf('.')));
                if (major == 1) return token;
            } catch (Exception ignored) {
                // Not a version token we can reason about; keep the first one as fallback.
            }
            if (fallback == null) fallback = token;
        }
        return fallback;
    }

    /** Detects the mod loader from the version id, then from the instance directory. */
    @NonNull
    private static String detectLoader(@NonNull DisplayInstance instance, @Nullable File root) {
        String lower = instance.versionId == null
                ? "" : instance.versionId.toLowerCase(Locale.ROOT);
        if (lower.contains("fabric")) return "fabric";
        if (lower.contains("neoforge")) return "neoforge";
        if (lower.contains("forge")) return "forge";
        if (lower.contains("quilt")) return "quilt";
        if (root != null) {
            if (new File(root, "libraries/net/fabricmc/fabric-loader").exists()
                    || new File(root, ".fabric").exists()) return "fabric";
            if (new File(root, "libraries/net/neoforged/neoforge").exists()) return "neoforge";
            if (new File(root, "libraries/net/minecraftforge/forge").exists()) return "forge";
            if (new File(root, "libraries/org/quiltmc/quilt-loader").exists()) return "quilt";
        }
        return "vanilla";
    }

    /** Human readable loader, or "Vanilla" when the instance runs unmodded. */
    @NonNull
    private String loaderDisplayName(@Nullable String loader) {
        if (loader == null) return getString(R.string.home_loader_vanilla);
        switch (loader) {
            case "fabric": return getString(R.string.home_loader_fabric);
            case "forge": return getString(R.string.home_loader_forge);
            case "neoforge": return getString(R.string.home_loader_neoforge);
            case "quilt": return getString(R.string.home_loader_quilt);
            default: return getString(R.string.home_loader_vanilla);
        }
    }

    /** "Forge 47.3.22" style label, matching the reference dashboard fact strip. */
    @NonNull
    private String loaderVersionLabel(@Nullable String versionId) {
        return loaderVersionLabelFor(detectLoaderFromVersion(versionId), versionId);
    }

    @NonNull
    private static String detectLoaderFromVersion(@Nullable String versionId) {
        String lower = versionId == null ? "" : versionId.toLowerCase(Locale.ROOT);
        if (lower.contains("fabric")) return "fabric";
        if (lower.contains("neoforge")) return "neoforge";
        if (lower.contains("forge")) return "forge";
        if (lower.contains("quilt")) return "quilt";
        return "vanilla";
    }

    @NonNull
    private String loaderVersionLabelFor(@Nullable String loader, @Nullable String versionId) {
        String name = loaderDisplayName(loader);
        if (versionId == null) return name;
        String pattern;
        if ("fabric".equals(loader)) pattern = "fabric-loader-([0-9][0-9A-Za-z.\\-]*)";
        else if ("quilt".equals(loader)) pattern = "quilt-loader-([0-9][0-9A-Za-z.\\-]*)";
        else if ("neoforge".equals(loader)) pattern = "neoforge-([0-9][0-9A-Za-z.\\-]*)";
        else if ("forge".equals(loader)) pattern = "forge-([0-9][0-9A-Za-z.\\-]*)";
        else return name;
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile(pattern, java.util.regex.Pattern.CASE_INSENSITIVE)
                .matcher(versionId);
        if (!matcher.find()) return name;
        return name + " " + matcher.group(1);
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

    @NonNull
    private static String formatDate(long millis) {
        return new SimpleDateFormat("yyyy/M/d", Locale.US).format(new Date(millis));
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
        mModAvatars = null;
        mCards = null;
        mName = null;
        mBindToken++;
    }

    @Override
    public void onResume() {
        super.onResume();
        ExtraCore.setValue(ExtraConstants.REFRESH_ACCOUNT_SPINNER, true);
        refreshMode();
        // Re-reads the instance list so facts and the library reflect what changed off-screen.
        if (!isRustMode() && mVersionSpinner != null) mVersionSpinner.reloadProfiles();
        refreshRail();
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

        // What the game and its menu did, in order.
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
