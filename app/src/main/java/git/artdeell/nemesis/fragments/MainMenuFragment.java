package git.artdeell.nemesis.fragments;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.SwitchCompat;
import androidx.fragment.app.Fragment;

import com.kdt.mcgui.mcVersionSpinner;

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
import git.artdeell.nemesis.instances.Instances;
import git.artdeell.nemesis.rust.RustClientManager;
import git.artdeell.nemesis.ui.Motion;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Home dashboard (Material 3 foundation): the selected instance title and meta
 * facts (Minecraft / loader / playtime / last played), the green LAUNCH
 * split-button, and the Mods / Resource Packs / Shader Pack / Saves /
 * Screenshots cards. In Rust mode the same cards open the Rust Library.
 */
public class MainMenuFragment extends Fragment {
    public static final String TAG = "MainMenuFragment";

    private static final Pattern MC_VERSION_PATTERN =
            Pattern.compile("(\\d+\\.\\d+(?:\\.\\d+)?)");
    private static final int[] AVATAR_COLORS = {
            0xFFF5A524, 0xFF9C7DFF, 0xFF2EC4B6, 0xFFFF6B9D, 0xFF4CCB5A, 0xFF5B8DEF
    };

    private mcVersionSpinner mVersionSpinner;
    private TextView mInstanceButton;
    private ImageButton mInstanceSettingsButton;
    private TextView mPlayButton;
    private View mLaunchDropdown;
    private TextView mName, mMeta;
    private View mMetaRow, mVersionsChip;
    private TextView mMetaMcLabel, mMetaLoaderLabel, mMetaPlaytimeLabel, mMetaLastLabel;
    private TextView mMetaMc, mMetaLoader, mMetaPlaytime, mMetaLast;
    private TextView mModsSubtitle, mPacksSubtitle, mShaderSubtitle, mSavesSubtitle, mShotsSubtitle;
    private LinearLayout mModAvatars;
    private View mCardMods, mCardPacks, mCardShaders, mCardSaves, mCardShots;
    private ImageView mShotLatest;
    private View mShotsEmpty;
    private ImageButton mShotsRefresh;
    private View mLaunchWithRustPill;
    private SwitchCompat mLaunchWithRustSwitch;
    private String mVersion;
    private Object mLastSelection;
    private DisplayInstance mCurrentDisplay;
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
        mMetaRow = view.findViewById(R.id.dash_meta_row);
        mMetaMc = view.findViewById(R.id.dash_meta_mc_value);
        mMetaLoader = view.findViewById(R.id.dash_meta_loader_value);
        mMetaPlaytime = view.findViewById(R.id.dash_meta_playtime_value);
        mMetaLast = view.findViewById(R.id.dash_meta_last_value);
        mMetaMcLabel = view.findViewById(R.id.dash_meta_mc_label);
        mMetaLoaderLabel = view.findViewById(R.id.dash_meta_loader_label);
        mMetaPlaytimeLabel = view.findViewById(R.id.dash_meta_playtime_label);
        mMetaLastLabel = view.findViewById(R.id.dash_meta_last_label);
        mVersionsChip = view.findViewById(R.id.dash_versions_chip);
        mModsSubtitle = view.findViewById(R.id.dash_mods_subtitle);
        mPacksSubtitle = view.findViewById(R.id.dash_packs_subtitle);
        mShaderSubtitle = view.findViewById(R.id.dash_shader_subtitle);
        mSavesSubtitle = view.findViewById(R.id.dash_saves_subtitle);
        mShotsSubtitle = view.findViewById(R.id.dash_shots_subtitle);
        mModAvatars = view.findViewById(R.id.dash_mods_avatars);
        mCardMods = view.findViewById(R.id.dash_card_mods);
        mCardPacks = view.findViewById(R.id.dash_card_packs);
        mCardShaders = view.findViewById(R.id.dash_card_shaders);
        mCardSaves = view.findViewById(R.id.dash_card_saves);
        mCardShots = view.findViewById(R.id.dash_card_shots);
        mShotLatest = view.findViewById(R.id.dash_shot_latest);
        mShotsEmpty = view.findViewById(R.id.dash_shots_empty);
        mShotsRefresh = view.findViewById(R.id.dash_shots_refresh);
        mLaunchWithRustPill = view.findViewById(R.id.launch_with_rust_pill);
        mLaunchWithRustSwitch = view.findViewById(R.id.switch_launch_with_rust);
        if (mLaunchWithRustPill != null && mLaunchWithRustSwitch != null) {
            mLaunchWithRustPill.setOnClickListener(v -> mLaunchWithRustSwitch.toggle());
            Motion.bindPress(mLaunchWithRustPill);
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
        mLaunchDropdown = view.findViewById(R.id.launch_dropdown);

        mVersionSpinner.setSelectionChangeListener(selection -> {
            mLastSelection = selection;
            if (!isRustMode()) bind(selection);
        });

        mPlayButton.setOnClickListener(v -> onPlayClicked());
        if (mLaunchDropdown != null) {
            mLaunchDropdown.setOnClickListener(v -> {
                if (isRustMode()) openRustLibrary();
                else openInstanceList();
            });
            Motion.bindPress(mLaunchDropdown);
        }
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

        // Dashboard cards: spring press physics + open the matching manage section.
        bindCard(mCardMods, InstanceManageFragment.SECTION_MODS);
        bindCard(mCardPacks, InstanceManageFragment.SECTION_RESOURCEPACKS);
        bindCard(mCardShaders, InstanceManageFragment.SECTION_SHADERPACKS);
        bindCard(mCardSaves, InstanceManageFragment.SECTION_WORLDS);
        if (mCardShots != null) {
            mCardShots.setOnClickListener(v -> openScreenshotsFolder());
            Motion.bindPress(mCardShots);
        }
        if (mShotsRefresh != null) {
            mShotsRefresh.setOnClickListener(v -> {
                Motion.springPop(mShotsRefresh);
                if (mCurrentDisplay != null && !isRustMode()) {
                    loadFacts(mCurrentDisplay, ++mBindToken);
                }
            });
            Motion.bindPress(mShotsRefresh);
        }
        Motion.bindPress(mPlayButton);
        Motion.bindPress(mInstanceButton);
        Motion.bindPress(mInstanceSettingsButton);

        refreshMode();
        if (!mEntrancePlayed) {
            mEntrancePlayed = true;
            View content = view.findViewById(R.id.dash_content);
            if (content instanceof ViewGroup) {
                Motion.staggerIn((ViewGroup) content, 55);
            }
        }
    }

    private void bindCard(View card, final int section) {
        if (card == null) return;
        card.setOnClickListener(v -> {
            if (isRustMode()) openRustLibrary();
            else openSection(section);
        });
        Motion.bindPress(card);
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
            if (mVersionsChip != null) mVersionsChip.setVisibility(View.GONE);
            if (mLaunchDropdown != null) mLaunchDropdown.setVisibility(View.GONE);
            if (mMetaRow != null) mMetaRow.setVisibility(View.VISIBLE);
            if (mMetaMcLabel != null) mMetaMcLabel.setText(R.string.dash_meta_engine);
            if (mMetaLoaderLabel != null) mMetaLoaderLabel.setText(R.string.dash_meta_runtime);
            if (mMetaPlaytimeLabel != null) mMetaPlaytimeLabel.setText(R.string.dash_meta_playtime);
            if (mMetaLastLabel != null) mMetaLastLabel.setText(R.string.dash_meta_last_played);
            if (mMetaMc != null) mMetaMc.setText(R.string.dash_rust_engine_value);
            if (mMetaLoader != null) mMetaLoader.setText(R.string.dash_rust_runtime_value);
            long rustPlayMs = GameBoosterEngine.getPlaytimeMs(requireContext(), "default");
            long rustLastMs = GameBoosterEngine.getLastPlayedMs(requireContext(), "default");
            if (mMetaPlaytime != null) {
                mMetaPlaytime.setText(rustPlayMs > 0
                        ? GameBoosterEngine.formatPlaytime(rustPlayMs) : "\u2014");
            }
            if (mMetaLast != null) {
                mMetaLast.setText(rustLastMs > 0
                        ? new SimpleDateFormat("yyyy/M/d", Locale.US).format(new Date(rustLastMs))
                        : "\u2014");
            }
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
            setSubtitle(mModsSubtitle, R.string.dash_rust_card_sub);
            setSubtitle(mPacksSubtitle, R.string.dash_rust_card_sub);
            setSubtitle(mShaderSubtitle, R.string.dash_rust_card_sub);
            setSubtitle(mSavesSubtitle, R.string.dash_rust_card_sub);
            if (mModAvatars != null) mModAvatars.setVisibility(View.GONE);
            if (mShotsSubtitle != null) mShotsSubtitle.setText("");
            if (mShotLatest != null) mShotLatest.setVisibility(View.GONE);
            if (mShotsEmpty != null) mShotsEmpty.setVisibility(View.VISIBLE);
        } else {
            mPlayButton.setText(R.string.dash_launch);
            mVersionSpinner.setVisibility(View.GONE);
            if (mVersionsChip != null) mVersionsChip.setVisibility(View.VISIBLE);
            if (mLaunchDropdown != null) mLaunchDropdown.setVisibility(View.VISIBLE);
            if (mMetaRow != null) mMetaRow.setVisibility(View.VISIBLE);
            if (mMetaMcLabel != null) mMetaMcLabel.setText(R.string.dash_meta_minecraft);
            if (mMetaLoaderLabel != null) mMetaLoaderLabel.setText(R.string.dash_meta_loader);
            if (mMetaPlaytimeLabel != null) mMetaPlaytimeLabel.setText(R.string.dash_meta_playtime);
            if (mMetaLastLabel != null) mMetaLastLabel.setText(R.string.dash_meta_last_played);
            mInstanceSettingsButton.setVisibility(View.VISIBLE);
            if (mLastSelection != null) {
                bind(mLastSelection);
            } else if (mCurrentDisplay != null) {
                bind(mCurrentDisplay);
            }
        }
        WallpaperTheme.applyToViewTree(getView(), WallpaperTheme.current(requireContext()));
    }

    /** Re-reads the persisted selected instance (used by the left version rail). */
    public void rebindToSelected() {
        if (!isAdded() || isRustMode()) return;
        NemesisApplication.sExecutorService.execute(() -> {
            DisplayInstance target = null;
            try {
                target = Instances.loadSelectedInstance();
            } catch (Exception ignored) {
            }
            final DisplayInstance selected = target;
            Tools.runOnUiThread(() -> {
                if (selected != null && isAdded() && !isRustMode()) {
                    mLastSelection = selected;
                    bind(selected);
                }
            });
        });
    }

    private void openInstanceList() {
        Tools.swapFragment(requireActivity(), InstanceListFragment.class, InstanceListFragment.TAG, null);
    }

    private void openInstanceManagement() {
        openSection(InstanceManageFragment.SECTION_MODS);
    }

    private void openSection(int section) {
        Bundle args = new Bundle();
        args.putInt(InstanceManageFragment.ARG_SECTION, section);
        Tools.swapFragment(requireActivity(), InstanceManageFragment.class, InstanceManageFragment.TAG, args);
    }

    /** Opens the Rust Library: worlds, resource packs and shader packs of the Starling game folder. */
    private void openRustLibrary() {
        Tools.swapFragment(requireActivity(), RustContentFragment.class, RustContentFragment.TAG, null);
    }

    private void openScreenshotsFolder() {
        if (!isAdded() || mCurrentDisplay == null || isRustMode()) return;
        File root = mCurrentDisplay.getInstanceRoot();
        File dir = root != null ? new File(root, "screenshots") : null;
        if (dir != null && dir.isDirectory()) {
            Tools.openPath(requireContext(), dir, false);
        } else {
            Toast.makeText(requireContext(), R.string.dash_no_screenshots, Toast.LENGTH_SHORT).show();
        }
    }

    private void bind(Object selection) {
        int token = ++mBindToken;
        if (selection instanceof DisplayInstance) {
            DisplayInstance instance = (DisplayInstance) selection;
            mCurrentDisplay = instance;
            String name = Tools.validOrNullString(instance.name);
            String rawVersion = Tools.validOrNullString(instance.versionId);
            mVersion = displayVersion(instance.versionId);
            boolean latestKeyword = Instance.VERSION_LATEST_RELEASE.equalsIgnoreCase(rawVersion)
                    || Instance.VERSION_LATEST_SNAPSHOT.equalsIgnoreCase(rawVersion);
            if (name != null) {
                mName.setText(!latestKeyword && rawVersion != null ? name + " " + rawVersion : name);
            } else {
                mName.setText(mVersion != null ? mVersion : getString(R.string.main_menu_select_instance));
            }
            mMeta.setText(mVersion != null
                    ? getString(R.string.main_menu_version_format, mVersion)
                    : getString(R.string.main_menu_select_instance));
            if (mInstanceButton != null) {
                mInstanceButton.setText(rawVersion != null ? rawVersion
                        : (mVersion != null ? mVersion : getString(R.string.home_version_button)));
            }
            loadFacts(instance, token);
        } else if (selection instanceof InstanceAdapterExtra) {
            InstanceAdapterExtra extra = (InstanceAdapterExtra) selection;
            mCurrentDisplay = null;
            mVersion = null;
            mName.setText(R.string.main_menu_select_instance);
            mMeta.setText(extra.name);
            if (mInstanceButton != null) mInstanceButton.setText(R.string.home_version_button);
            clearFacts();
        }
    }

    private void clearFacts() {
        setMetaText(mMetaMc, null);
        setMetaText(mMetaLoader, null);
        setMetaText(mMetaPlaytime, null);
        setMetaText(mMetaLast, getString(R.string.dash_never));
        setSubtitle(mModsSubtitle, R.string.dash_mods_none);
        setSubtitle(mPacksSubtitle, R.string.dash_packs_none);
        setSubtitle(mShaderSubtitle, R.string.dash_shader_none);
        setSubtitle(mSavesSubtitle, R.string.dash_worlds_count, 0);
        if (mModAvatars != null) {
            mModAvatars.removeAllViews();
            mModAvatars.setVisibility(View.GONE);
        }
        if (mShotsSubtitle != null) mShotsSubtitle.setText("");
        if (mShotLatest != null) mShotLatest.setVisibility(View.GONE);
        if (mShotsEmpty != null) mShotsEmpty.setVisibility(View.VISIBLE);
    }

    /** Reads the loader and the content of the instance off the main thread. */
    private void loadFacts(final DisplayInstance instance, final int token) {
        final Context context = requireContext();
        NemesisApplication.sExecutorService.execute(() -> {
            File root = instance.getInstanceRoot();
            String loaderKey = null;
            String verLower = instance.versionId == null ? "" : instance.versionId.toLowerCase(Locale.ROOT);
            if (verLower.contains("fabric")) loaderKey = "fabric";
            else if (verLower.contains("neoforge")) loaderKey = "neoforge";
            else if (verLower.contains("forge")) loaderKey = "forge";
            else if (verLower.contains("quilt")) loaderKey = "quilt";
            List<String> modNames = new ArrayList<>();
            int packs = 0;
            String shaderName = null;
            int worlds = 0;
            int shots = 0;
            Bitmap latestShot = null;
            if (root != null) {
                if (loaderKey == null) {
                    if (new File(root, "libraries/net/fabricmc/fabric-loader").exists()
                            || new File(root, ".fabric").exists()) loaderKey = "fabric";
                    else if (new File(root, "libraries/net/neoforged/neoforge").exists()) loaderKey = "neoforge";
                    else if (new File(root, "libraries/net/minecraftforge/forge").exists()) loaderKey = "forge";
                    else if (new File(root, "libraries/org/quiltmc/quilt-loader").exists()) loaderKey = "quilt";
                    else loaderKey = "vanilla";
                }
                modNames = enabledModNames(root);
                packs = countEntries(new File(root, "resourcepacks"));
                worlds = count(root, "saves", false);
                shaderName = firstEnabledShader(root);
                File[] shotFiles = imageFiles(new File(root, "screenshots"));
                shots = shotFiles.length;
                if (shotFiles.length > 0) {
                    latestShot = decodeSampled(shotFiles[0], 512);
                }
            }
            long playtimeMs = 0;
            long lastPlayedMs = 0;
            if (root != null) {
                String key = root.getName();
                playtimeMs = GameBoosterEngine.getPlaytimeMs(context, key);
                lastPlayedMs = GameBoosterEngine.getLastPlayedMs(context, key);
            }
            final String foundLoaderKey = loaderKey;
            final List<String> foundMods = modNames;
            final int foundPacks = packs;
            final int foundWorlds = worlds;
            final String foundShader = shaderName;
            final int foundShots = shots;
            final Bitmap foundShotBitmap = latestShot;
            final long foundPlaytime = playtimeMs;
            final long foundLastPlayed = lastPlayedMs;
            Tools.runOnUiThread(() -> {
                if (!isAdded() || token != mBindToken || isRustMode()) return;
                if (foundLoaderKey == null) {
                    clearFacts();
                    return;
                }
                String loaderName;
                switch (foundLoaderKey) {
                    case "fabric": loaderName = getString(R.string.home_loader_fabric); break;
                    case "forge": loaderName = getString(R.string.home_loader_forge); break;
                    case "neoforged":
                    case "neoforge": loaderName = getString(R.string.home_loader_neoforge); break;
                    case "quilt": loaderName = getString(R.string.home_loader_quilt); break;
                    default: loaderName = getString(R.string.home_loader_vanilla); break;
                }
                String loaderVersion = parseLoaderVersion(instance.versionId, foundLoaderKey);
                String mcVersion = parseMcVersion(instance.versionId);
                mMeta.setText(mVersion != null
                        ? getString(R.string.main_menu_version_format, mVersion) + " · " + loaderName
                        : loaderName);
                setMetaText(mMetaMc, mcVersion != null ? mcVersion : mVersion);
                setMetaText(mMetaLoader, loaderVersion != null ? loaderName + " " + loaderVersion : loaderName);
                setMetaText(mMetaPlaytime, GameBoosterEngine.formatPlaytime(foundPlaytime));
                setMetaText(mMetaLast, foundLastPlayed > 0
                        ? new SimpleDateFormat("yyyy/M/d", Locale.US).format(new Date(foundLastPlayed))
                        : getString(R.string.dash_never));
                if (foundMods.isEmpty()) {
                    setSubtitle(mModsSubtitle, R.string.dash_mods_none);
                } else {
                    setSubtitle(mModsSubtitle, R.string.dash_mods_enabled, foundMods.size());
                }
                buildModAvatars(foundMods);
                if (foundPacks <= 0) {
                    setSubtitle(mPacksSubtitle, R.string.dash_packs_none);
                } else {
                    setSubtitle(mPacksSubtitle, R.string.dash_packs_enabled, foundPacks);
                }
                if (foundShader != null) {
                    setSubtitle(mShaderSubtitle, R.string.dash_shader_using, foundShader);
                } else {
                    setSubtitle(mShaderSubtitle, R.string.dash_shader_none);
                }
                if (foundWorlds == 1) {
                    setSubtitle(mSavesSubtitle, R.string.dash_world_one);
                } else {
                    setSubtitle(mSavesSubtitle, R.string.dash_worlds_count, foundWorlds);
                }
                if (mShotsSubtitle != null) {
                    mShotsSubtitle.setText(foundShots > 0
                            ? getString(R.string.dash_screenshots_count, foundShots) : "");
                }
                if (foundShotBitmap != null && mShotLatest != null) {
                    mShotLatest.setImageBitmap(foundShotBitmap);
                    mShotLatest.setVisibility(View.VISIBLE);
                    if (mShotsEmpty != null) mShotsEmpty.setVisibility(View.GONE);
                } else {
                    if (mShotLatest != null) mShotLatest.setVisibility(View.GONE);
                    if (mShotsEmpty != null) mShotsEmpty.setVisibility(View.VISIBLE);
                }
            });
        });
    }

    private void buildModAvatars(List<String> names) {
        if (mModAvatars == null) return;
        mModAvatars.removeAllViews();
        if (names.isEmpty()) {
            mModAvatars.setVisibility(View.GONE);
            return;
        }
        mModAvatars.setVisibility(View.VISIBLE);
        float density = getResources().getDisplayMetrics().density;
        int size = (int) (26 * density);
        int overlap = (int) (-7 * density);
        int show = Math.min(names.size(), 6);
        for (int i = 0; i < show; i++) {
            mModAvatars.addView(avatarCircle(initialOf(names.get(i)),
                    AVATAR_COLORS[i % AVATAR_COLORS.length], size, i == 0 ? 0 : overlap, density));
        }
        if (names.size() > show) {
            mModAvatars.addView(avatarCircle("+" + (names.size() - show),
                    0xFF3A3F4A, size, overlap, density));
        }
    }

    private TextView avatarCircle(String label, int color, int sizePx, int marginStartPx, float density) {
        TextView avatar = new TextView(requireContext());
        avatar.setText(label);
        avatar.setTextColor(0xFFFFFFFF);
        avatar.setTextSize(10f);
        avatar.setGravity(android.view.Gravity.CENTER);
        avatar.setIncludeFontPadding(false);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(color);
        avatar.setBackground(bg);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(sizePx, sizePx);
        params.leftMargin = marginStartPx;
        avatar.setLayoutParams(params);
        avatar.setElevation(1.5f * density);
        return avatar;
    }

    private static String initialOf(String modName) {
        for (int i = 0; i < modName.length(); i++) {
            char c = modName.charAt(i);
            if (Character.isLetterOrDigit(c)) return String.valueOf(Character.toUpperCase(c));
        }
        return "?";
    }

    private void setMetaText(TextView view, String text) {
        if (view == null) return;
        view.setText(text != null && !text.isEmpty() ? text : "—");
    }

    private void setSubtitle(TextView view, int stringRes) {
        if (view != null) view.setText(stringRes);
    }

    private void setSubtitle(TextView view, int stringRes, Object... args) {
        if (view != null) view.setText(getString(stringRes, args));
    }

    private static String parseMcVersion(String versionId) {
        if (versionId == null) return null;
        Matcher matcher = MC_VERSION_PATTERN.matcher(versionId);
        return matcher.find() ? matcher.group(1) : null;
    }

    private static String parseLoaderVersion(String versionId, String loaderKey) {
        if (versionId == null || loaderKey == null) return null;
        String lower = versionId.toLowerCase(Locale.ROOT);
        Pattern pattern;
        switch (loaderKey) {
            case "forge":
                pattern = Pattern.compile("forge-([0-9][0-9.]*)");
                break;
            case "neoforge":
                pattern = Pattern.compile("neoforge-([0-9][0-9.]*)");
                break;
            case "fabric":
                pattern = Pattern.compile("fabric-loader-([0-9][0-9.]*)");
                if (!pattern.matcher(lower).find()) {
                    pattern = Pattern.compile("fabric-([0-9][0-9.]*)");
                }
                break;
            case "quilt":
                pattern = Pattern.compile("quilt-loader-([0-9][0-9.]*)");
                break;
            default:
                return null;
        }
        Matcher matcher = pattern.matcher(lower);
        return matcher.find() ? matcher.group(1) : null;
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

    /** Counts non-disabled entries (files or folders) directly inside {@code dir}. */
    private static int countEntries(File dir) {
        File[] children = dir.listFiles();
        if (children == null) return 0;
        int count = 0;
        for (File child : children) {
            if (!child.getName().toLowerCase(Locale.ROOT).endsWith(".disabled")) count++;
        }
        return count;
    }

    /** Enabled mod jar names (without extension), sorted for stable avatars. */
    private static List<String> enabledModNames(File root) {
        List<String> names = new ArrayList<>();
        File[] children = new File(root, "mods").listFiles();
        if (children == null) return names;
        for (File child : children) {
            String name = child.getName();
            String lower = name.toLowerCase(Locale.ROOT);
            if (child.isFile() && lower.endsWith(".jar")) {
                names.add(name.substring(0, name.length() - 4));
            }
        }
        Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
        return names;
    }

    private static String firstEnabledShader(File root) {
        File[] children = new File(root, "shaderpacks").listFiles();
        if (children == null) return null;
        List<String> names = new ArrayList<>();
        for (File child : children) {
            String lower = child.getName().toLowerCase(Locale.ROOT);
            if (!lower.endsWith(".disabled")) names.add(child.getName());
        }
        if (names.isEmpty()) return null;
        Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
        String name = names.get(0);
        return name.toLowerCase(Locale.ROOT).endsWith(".zip")
                ? name.substring(0, name.length() - 4) : name;
    }

    /** Image files in {@code dir}, newest first. */
    private static File[] imageFiles(File dir) {
        File[] children = dir.listFiles();
        if (children == null) return new File[0];
        List<File> images = new ArrayList<>();
        for (File child : children) {
            if (!child.isFile()) continue;
            String lower = child.getName().toLowerCase(Locale.ROOT);
            if (lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg")) {
                images.add(child);
            }
        }
        images.sort((a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        return images.toArray(new File[0]);
    }

    private static Bitmap decodeSampled(File file, int maxWidth) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
            int sample = 1;
            while (bounds.outWidth / (sample * 2) >= maxWidth) sample *= 2;
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sample;
            return BitmapFactory.decodeFile(file.getAbsolutePath(), options);
        } catch (Exception ignored) {
            return null;
        }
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
        mCurrentDisplay = null;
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
