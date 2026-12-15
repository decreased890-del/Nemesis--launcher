package git.artdeell.nemesis.fragments;

import static git.artdeell.nemesis.Tools.runOnUiThread;

import android.app.Dialog;
import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.util.DisplayMetrics;
import android.view.Window;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.kdt.mcgui.ProgressLayout;

import git.artdeell.nemesis.R;

import git.artdeell.nemesis.NemesisApplication;
import git.artdeell.nemesis.Tools;
import git.artdeell.nemesis.backgrounds.WallpaperTheme;
import git.artdeell.nemesis.modding.modpacks.ModItemAdapter;
import git.artdeell.nemesis.modding.modpacks.api.CommonApi;
import git.artdeell.nemesis.modding.modpacks.api.ContentInstaller;
import git.artdeell.nemesis.modding.modpacks.api.ModpackApi;
import git.artdeell.nemesis.modding.modpacks.models.Constants;
import git.artdeell.nemesis.modding.modpacks.models.ContentCategories;
import git.artdeell.nemesis.modding.modpacks.models.ModDetail;
import git.artdeell.nemesis.modding.modpacks.models.ModItem;
import git.artdeell.nemesis.modding.modpacks.models.SearchFilters;
import git.artdeell.nemesis.utils.profiles.VersionSelectorDialog;
import git.artdeell.nemesis.progresskeeper.ProgressKeeper;
import git.artdeell.nemesis.progresskeeper.TaskCountListener;
import git.artdeell.nemesis.rust.RustClientManager;

import org.apache.commons.io.IOUtils;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;


public class SearchModFragment extends Fragment implements ModItemAdapter.SearchResultCallback, ModItemAdapter.ItemCallback {

    public static final String TAG = "SearchModFragment";
    /** Fragment argument: set to false to browse individual mods instead of modpacks. */
    public static final String ARG_IS_MODPACK = "is_modpack";
    /** Fragment argument: one of the {@link SearchFilters#CONTENT_*} constants. */
    public static final String ARG_CONTENT_TYPE = "content_type";
    /** Optional pre-selected MC version filter. */
    public static final String ARG_MC_VERSION = "mc_version";
    /** Optional pre-selected modloader filter. */
    public static final String ARG_LOADER = "loader";

    private static final int CARD_WIDTH_DP = 180;
    /** Cards stay readable: the grid never squeezes more of them in than this. */
    private static final int MAX_SPAN = 5;
    /** Gap between two cards of the grid, shared with the cards themselves. */
    private static final int GRID_GAP_DP = 8;
    /** Width available for the category chips inside the filter dialog (238dp - 2 * 18dp) */

    private static final int[] TAB_IDS = {
            R.id.search_mod_tab_modpack, R.id.search_mod_tab_mods, R.id.search_mod_tab_resourcepacks,
            R.id.search_mod_tab_shader, R.id.search_mod_tab_world
    };
    private static final int[] TAB_TYPES = {
            SearchFilters.CONTENT_MODPACK, SearchFilters.CONTENT_MOD, SearchFilters.CONTENT_RESOURCEPACK,
            SearchFilters.CONTENT_SHADER, SearchFilters.CONTENT_WORLD
    };
    private static final int[] TAB_HINTS = {
            R.string.ui_search_modpacks, R.string.ui_search_mods, R.string.ui_search_resourcepacks,
            R.string.ui_search_shaders, R.string.ui_search_worlds
    };
    /** null means "All" */
    private static final String[] MODLOADERS = {null, "Forge", "Fabric", "Quilt", "NeoForge"};
    private static final int[] MODLOADER_LABELS = {
            R.string.ui_loader_all, R.string.ui_loader_forge, R.string.ui_loader_fabric,
            R.string.ui_loader_quilt, R.string.ui_loader_neoforge
    };

    private EditText mSearchEditText;
    private RecyclerView mRecyclerview;
    private ModItemAdapter mModItemAdapter;
    private ProgressBar mSearchProgressBar;
    private TextView mStatusTextView;
    private ModpackApi modpackApi;
    private int mSpanCount = 3;

    private final SearchFilters mSearchFilters;

    private Button mImportButton;
    private TaskCountListener mTaskCountListener;

    private View mChipAll, mChipModrinth, mChipCurseforge;
    private TextView mVersionDropdown, mCategoryDropdown, mSortDropdown, mLoaderDropdown;
    private int mSource = ModItemAdapter.SOURCE_ALL;

    private static final int[] SORT_VALUES = {
            SearchFilters.SORT_RELEVANCE, SearchFilters.SORT_DOWNLOADS, SearchFilters.SORT_FOLLOWS,
            SearchFilters.SORT_NEWEST, SearchFilters.SORT_UPDATED, SearchFilters.SORT_NAME
    };
    private static final int[] SORT_LABELS = {
            R.string.ui_sort_relevance, R.string.ui_sort_downloads, R.string.ui_sort_follows,
            R.string.ui_sort_newest, R.string.ui_sort_updated, R.string.ui_sort_name
    };

    /* A row of one of the anchored menus of the filter bar */
    private static class MenuEntry {
        final String label;
        final boolean checked;
        final Runnable action;

        MenuEntry(String label, boolean checked, Runnable action) {
            this.label = label;
            this.checked = checked;
            this.action = action;
        }
    }


    ActivityResultLauncher<String> mImportLauncher = registerForActivityResult(new ActivityResultContracts.GetContent(),
            uri -> {
                if (uri == null) return;
                Context context = getContext();
                if (context == null) return;
                ContentResolver contentResolver = context.getContentResolver();
                NemesisApplication.sExecutorService.execute(() -> {
                    performLocalInstall(uri, context, contentResolver);
                });
            });

    public void performLocalInstall(Uri uri, Context context, ContentResolver contentResolver) {
            String fileName = Tools.getFileName(context, uri);
            if (fileName == null) return;
            File outFile = new File(Tools.DIR_CACHE, fileName + ".cf");
            ProgressLayout.setProgress(ProgressLayout.INSTALL_MODPACK, R.string.multirt_progress_caching);
            try (InputStream inputStream = contentResolver.openInputStream(uri);
                 OutputStream outputStream = new FileOutputStream(outFile)) {
                if (inputStream == null) return;
                IOUtils.copy(inputStream, outputStream);
                outputStream.flush();
            } catch (IOException e) {
                Tools.showErrorRemote("Error", e);
                ProgressLayout.clearProgress(ProgressLayout.INSTALL_MODPACK);
                return;
            }
            try {
                modpackApi.installLocalModpack(fileName, outFile, null);
            } catch (IOException e) {
                Tools.showErrorRemote("Error", e);
            } finally {
                outFile.delete();
                ProgressLayout.clearProgress(ProgressLayout.INSTALL_MODPACK);
            }
    }

    public SearchModFragment(){
        super(R.layout.fragment_mod_search);
        mSearchFilters = new SearchFilters();
        mSearchFilters.setContentType(SearchFilters.CONTENT_MODPACK);
    }

    @Override
    public void onAttach(@NonNull Context context) {
        super.onAttach(context);
        modpackApi = new CommonApi(context.getString(R.string.curseforge_api_key));
        mSearchFilters.rustMode = RustClientManager.isRustMode(context);
        Bundle arguments = getArguments();
        if (arguments != null) {
            if (arguments.containsKey(ARG_CONTENT_TYPE)) {
                mSearchFilters.setContentType(arguments.getInt(ARG_CONTENT_TYPE, SearchFilters.CONTENT_MODPACK));
            } else {
                mSearchFilters.setContentType(arguments.getBoolean(ARG_IS_MODPACK, true)
                        ? SearchFilters.CONTENT_MODPACK : SearchFilters.CONTENT_MOD);
            }
            if (arguments.containsKey(ARG_MC_VERSION)) {
                mSearchFilters.mcVersion = arguments.getString(ARG_MC_VERSION);
            }
            if (arguments.containsKey(ARG_LOADER)) {
                mSearchFilters.loader = arguments.getString(ARG_LOADER);
            }
        }
        if (mSearchFilters.rustMode && !contentTypeAvailable(mSearchFilters.contentType)) {
            mSearchFilters.setContentType(firstRustContentType());
        }
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        // You can only access resources after attaching to current context
        mModItemAdapter = new ModItemAdapter(getResources(), modpackApi, this, this);
        ProgressKeeper.addTaskCountListener(mModItemAdapter);
        mSearchEditText = view.findViewById(R.id.search_mod_edittext);
        mSearchProgressBar = view.findViewById(R.id.search_mod_progressbar);
        mRecyclerview = view.findViewById(R.id.search_mod_list);
        mStatusTextView = view.findViewById(R.id.search_mod_status_text);

        mRecyclerview.setLayoutManager(createLayoutManager());
        mRecyclerview.setAdapter(mModItemAdapter);
        // Fit as many 180dp cards as the screen allows, then spread them over the full width so
        // the grid does not leave an empty strip on the right.
        view.post(this::fitGrid);

        mSearchEditText.setOnEditorActionListener((v, actionId, event) -> {
            searchMods(mSearchEditText.getText().toString());
            mSearchEditText.clearFocus();
            return false;
        });

        mChipAll = view.findViewById(R.id.search_mod_chip_all);
        mChipModrinth = view.findViewById(R.id.search_mod_chip_modrinth);
        mChipCurseforge = view.findViewById(R.id.search_mod_chip_curseforge);
        mChipAll.setOnClickListener(v -> selectSource(ModItemAdapter.SOURCE_ALL));
        mChipModrinth.setOnClickListener(v -> selectSource(Constants.SOURCE_MODRINTH));
        mChipCurseforge.setOnClickListener(v -> selectSource(Constants.SOURCE_CURSEFORGE));
        selectSource(ModItemAdapter.SOURCE_ALL);

        mVersionDropdown = view.findViewById(R.id.search_mod_dropdown_version);
        mCategoryDropdown = view.findViewById(R.id.search_mod_dropdown_category);
        mSortDropdown = view.findViewById(R.id.search_mod_dropdown_sort);
        mLoaderDropdown = view.findViewById(R.id.search_mod_dropdown_loader);
        mVersionDropdown.setOnClickListener(v -> showVersionMenu());
        mSortDropdown.setOnClickListener(v -> showSortMenu());
        mCategoryDropdown.setOnClickListener(v -> showCategoryMenu());
        mLoaderDropdown.setOnClickListener(v -> showLoaderMenu());
        updateDropdownLabels();

        for (int i = 0; i < TAB_IDS.length; i++) {
            final int type = TAB_TYPES[i];
            View tab = view.findViewById(TAB_IDS[i]);
            tab.setOnClickListener(v -> selectContentType(type, true));
            if (mSearchFilters.rustMode && !contentTypeAvailable(type)) {
                tab.setVisibility(View.GONE);
            }
        }
        selectContentType(mSearchFilters.contentType, false);

        mImportButton = view.findViewById(R.id.mineButton_import_local_modpack);
        // Importing a local archive only makes sense for modpacks.
        mImportButton.setVisibility(View.GONE);
        mImportButton.setOnClickListener(v -> {
            mImportLauncher.launch("*/*");
        });
        mTaskCountListener = taskCount -> {
            runOnUiThread(() -> mImportButton.setEnabled(taskCount == 0));
            return false;
        };
        ProgressKeeper.addTaskCountListener(mTaskCountListener);

        searchMods(null);
    }

    /** Spreads the card grid over the whole content width, so no empty strip is left over. */
    private void fitGrid() {
        if (!isAdded() || mRecyclerview == null) return;
        ViewGroup parent = (ViewGroup) mRecyclerview.getParent();
        int width = parent.getWidth() - parent.getPaddingStart() - parent.getPaddingEnd();
        if (width <= 0) return;
        // The cards stretch to their column: only the number of columns depends on the width
        int gap = dp(GRID_GAP_DP);
        int span = Math.max(1, Math.min(MAX_SPAN, Math.round((float) width / (dp(CARD_WIDTH_DP) + gap))));
        if (span != mSpanCount) {
            mSpanCount = span;
            mRecyclerview.setLayoutManager(createLayoutManager());
        }
    }

    private GridLayoutManager createLayoutManager() {
        GridLayoutManager gridLayoutManager = new GridLayoutManager(requireContext(), mSpanCount);
        gridLayoutManager.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override
            public int getSpanSize(int position) {
                return mModItemAdapter.getItemViewType(position) == ModItemAdapter.VIEW_TYPE_LOADING ? mSpanCount : 1;
            }
        });
        return gridLayoutManager;
    }

    private void selectSource(int source) {
        if (source == Constants.SOURCE_MODRINTH && mSearchFilters.contentType == SearchFilters.CONTENT_WORLD) {
            // Modrinth does not host worlds
            return;
        }
        mSource = source;
        mChipAll.setSelected(source == ModItemAdapter.SOURCE_ALL);
        mChipModrinth.setSelected(source == Constants.SOURCE_MODRINTH);
        mChipCurseforge.setSelected(source == Constants.SOURCE_CURSEFORGE);
        mModItemAdapter.setSourceFilter(source);
        if (getView() != null) {
            WallpaperTheme.applyToViewTree(getView(), WallpaperTheme.current(requireContext()));
        }
    }

    /** Switches the browser to another kind of content and reloads the results */
    private void selectContentType(int contentType, boolean search) {
        mSearchFilters.setContentType(contentType);
        // Categories and mod loaders only make sense for some kinds of content
        mSearchFilters.categories.clear();
        if (!mSearchFilters.usesLoader()) mSearchFilters.loader = null;
        int hint = TAB_HINTS[0];
        for (int i = 0; i < TAB_IDS.length; i++) {
            View tab = requireView().findViewById(TAB_IDS[i]);
            tab.setSelected(TAB_TYPES[i] == contentType);
            if (TAB_TYPES[i] == contentType) hint = TAB_HINTS[i];
        }
        // Rust Mode searches Modrinth and CurseForge as well, so the source chips behave
        // exactly like they do in Java Mode.
        mSearchEditText.setHint(hint);
        mVersionDropdown.setVisibility(mSearchFilters.rustMode ? View.GONE : View.VISIBLE);
        mLoaderDropdown.setVisibility(!mSearchFilters.rustMode && mSearchFilters.usesLoader() ? View.VISIBLE : View.GONE);
        updateDropdownLabels();

        boolean modrinthAvailable = contentType != SearchFilters.CONTENT_WORLD;
        mChipModrinth.setEnabled(modrinthAvailable);
        mChipModrinth.setAlpha(modrinthAvailable ? 1f : 0.4f);
        if (!modrinthAvailable && mSource == Constants.SOURCE_MODRINTH) {
            selectSource(ModItemAdapter.SOURCE_ALL);
        }
        if (getView() != null) {
            WallpaperTheme.applyToViewTree(getView(), WallpaperTheme.current(requireContext()));
        }
        if (search) searchMods(mSearchEditText.getText().toString());
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    /** Refreshes Discover tabs and results when Launch with Rust is toggled while browsing. */
    public void refreshMode() {
        if (!isAdded() || getView() == null) return;
        boolean rustMode = RustClientManager.isRustMode(requireContext());
        if (mSearchFilters.rustMode == rustMode) return;
        mSearchFilters.rustMode = rustMode;
        for (int i = 0; i < TAB_IDS.length; i++) {
            View tab = requireView().findViewById(TAB_IDS[i]);
            if (tab != null) {
                tab.setVisibility(rustMode && !contentTypeAvailable(TAB_TYPES[i])
                        ? View.GONE : View.VISIBLE);
            }
        }
        int nextType = mSearchFilters.contentType;
        if (rustMode && !contentTypeAvailable(nextType)) {
            nextType = firstRustContentType();
        }
        selectContentType(nextType, true);
    }

    /**
     * Whether Discover offers this kind of content in the edition being browsed. The Rust edition
     * has no modpacks and no mods of its own, and takes no worlds from a browser: it plays resource
     * packs and shaders only.
     */
    private boolean contentTypeAvailable(int contentType) {
        if (!mSearchFilters.rustMode) return true;
        return contentType == SearchFilters.CONTENT_RESOURCEPACK
                || contentType == SearchFilters.CONTENT_SHADER;
    }

    /** What Discover shows first in the Rust edition: the first kind of content it offers. */
    private static int firstRustContentType() {
        return SearchFilters.CONTENT_RESOURCEPACK;
    }

    /** @return true when this fragment browses modpacks, false when it browses mods */
    public boolean isModpack() {
        return mSearchFilters.isModpack;
    }

    /** @return one of the {@link SearchFilters#CONTENT_*} constants */
    public int getContentType() {
        return mSearchFilters.contentType;
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        ProgressKeeper.removeTaskCountListener(mModItemAdapter);
        if (mTaskCountListener != null) { ProgressKeeper.removeTaskCountListener(mTaskCountListener); }
    }

    @Override
    public void onSearchFinished() {
        // The search task posts to the UI thread, so this can run after the fragment is gone.
        if (!isAdded() || getView() == null) return;
        mSearchProgressBar.setVisibility(View.GONE);
        mStatusTextView.setVisibility(View.GONE);
    }

    @Override
    public void onSearchError(int error) {
        // The search task posts to the UI thread, so this can run after the fragment is gone.
        if (!isAdded() || getView() == null) return;
        mSearchProgressBar.setVisibility(View.GONE);
        mStatusTextView.setVisibility(View.VISIBLE);
        switch (error) {
            case ERROR_INTERNAL:
                if (mSearchFilters.contentType == SearchFilters.CONTENT_SHADER) {
                    // Shaders have no hosted registry the launcher may read; the in-game
                    // Iris screen is the supported path. Keep the note neutral, not red.
                    mStatusTextView.setTextColor(getResources().getColor(R.color.ui_text_secondary));
                    mStatusTextView.setText(R.string.search_content_shaders_ingame);
                } else {
                    mStatusTextView.setTextColor(getResources().getColor(R.color.ui_danger));
                    mStatusTextView.setText(R.string.search_content_error);
                }
                break;
            case ERROR_NO_RESULTS:
                mStatusTextView.setTextColor(getResources().getColor(R.color.ui_text_secondary));
                mStatusTextView.setText(R.string.search_content_no_result);
                break;
        }
    }

    private void searchMods(String name) {
        // Rust Edition ships shaders in-game only; Java shader projects are not usable there.
        // Show the in-game note instead of querying a registry that cannot help the user.
        if (mSearchFilters.rustMode && mSearchFilters.contentType == SearchFilters.CONTENT_SHADER) {
            mModItemAdapter.clearResults();
            mSearchProgressBar.setVisibility(View.GONE);
            mStatusTextView.setTextColor(getResources().getColor(R.color.ui_text_secondary));
            mStatusTextView.setText(R.string.search_content_shaders_ingame);
            mStatusTextView.setVisibility(View.VISIBLE);
            return;
        }
        mSearchProgressBar.setVisibility(View.VISIBLE);
        mSearchFilters.name = name == null ? "" : name;
        mModItemAdapter.performSearchQuery(mSearchFilters);
    }

    @Override
    public void onModItemClicked(ModItem item) {
        ModDetailFragment.open(requireActivity(), item);
    }

    @Override
    public void onModItemInstallClicked(ModItem item) {
        if(!ProgressLayout.ensureNoOngoingTasks(requireContext())) return;
        if (!item.isModpack) {
            ModpackVersionsFragment.open(requireActivity(), item, null);
            return;
        }
        installLatest(item);
    }

    /** Downloads the mod(pack) details and installs the newest version */
    private void installLatest(ModItem item) {
        ProgressLayout.setProgress(ProgressLayout.INSTALL_MODPACK, 0, R.string.global_waiting);
        Context context = requireContext().getApplicationContext();
        NemesisApplication.sExecutorService.execute(() -> {
            ModDetail detail = modpackApi.getModDetails(item);
            if (detail == null || detail.versionUrls == null || detail.versionUrls.length == 0) {
                runOnUiThread(() -> {
                    ProgressLayout.clearProgress(ProgressLayout.INSTALL_MODPACK);
                    if (isAdded()) {
                        Tools.showError(requireContext(), R.string.search_content_download_error,
                                new IOException("Failed to load the mod(pack) details"));
                    }
                });
                return;
            }
            // Modpacks install their newest version, everything else picks the one that fits the instance
            modpackApi.handleInstallation(context, detail,
                    detail.isModpack ? 0 : ContentInstaller.VERSION_AUTO);
        });
    }

    /** Reflects the active filters on the filter row under the search field. */
    private void updateDropdownLabels() {
        if (mVersionDropdown == null) return;
        String effectiveVer = (mSearchFilters.mcVersion != null && !mSearchFilters.mcVersion.isEmpty())
                ? mSearchFilters.mcVersion
                : (mSearchFilters.rustMode ? "1.21.11" : null);
        mVersionDropdown.setText(effectiveVer == null
                ? getString(R.string.ui_version_label) : effectiveVer);
        mVersionDropdown.setSelected(effectiveVer != null);

        String category = categoryLabel();
        mCategoryDropdown.setText(category == null ? getString(R.string.ui_category_label) : category);
        mCategoryDropdown.setSelected(category != null);

        mSortDropdown.setText(sortLabel());
        mSortDropdown.setSelected(mSearchFilters.sort != SearchFilters.SORT_RELEVANCE);

        mLoaderDropdown.setText(mSearchFilters.loader == null || mSearchFilters.loader.isEmpty()
                ? getString(R.string.ui_modloader) : mSearchFilters.loader);
        mLoaderDropdown.setSelected(mSearchFilters.loader != null && !mSearchFilters.loader.isEmpty());
    }

    /** @return the label of the active sort mode; the default mode only reads "Sort" */
    private String sortLabel() {
        if (mSearchFilters.sort == SearchFilters.SORT_RELEVANCE) return getString(R.string.ui_sort);
        for (int i = 0; i < SORT_VALUES.length; i++) {
            if (SORT_VALUES[i] == mSearchFilters.sort) return getString(SORT_LABELS[i]);
        }
        return getString(R.string.ui_sort);
    }

    /** @return the label of the single selected category, or null when every category is shown */
    @Nullable
    private String categoryLabel() {
        if (mSearchFilters.categories.size() != 1) return null;
        String key = mSearchFilters.categories.get(0);
        for (ContentCategories.Category category : ContentCategories.forType(mSearchFilters.contentType)) {
            if (category.key().equals(key)) return getString(category.label);
        }
        return null;
    }

    private void showSortMenu() {
        List<MenuEntry> entries = new ArrayList<>();
        for (int i = 0; i < SORT_VALUES.length; i++) {
            final int sort = SORT_VALUES[i];
            entries.add(new MenuEntry(getString(SORT_LABELS[i]), mSearchFilters.sort == sort,
                    () -> applySort(sort)));
        }
        showMenu(mSortDropdown, R.string.ui_sort, entries);
    }

    private void applySort(int sort) {
        if (mSearchFilters.sort == sort) return;
        mSearchFilters.sort = sort;
        updateDropdownLabels();
        searchMods(mSearchEditText.getText().toString());
    }

    private void showCategoryMenu() {
        List<MenuEntry> entries = new ArrayList<>();
        entries.add(new MenuEntry(getString(R.string.ui_category_all),
                mSearchFilters.categories.isEmpty(),
                () -> applyCategories(null)));
        for (ContentCategories.Category category : ContentCategories.forType(mSearchFilters.contentType)) {
            final String key = category.key();
            entries.add(new MenuEntry(getString(category.label), mSearchFilters.categories.contains(key),
                    () -> applyCategories(key)));
        }
        showMenu(mCategoryDropdown, R.string.ui_categories, entries);
    }

    /** @param key the category to filter by, null to show every category */
    private void applyCategories(@Nullable String key) {
        mSearchFilters.categories.clear();
        if (key != null) mSearchFilters.categories.add(key);
        updateDropdownLabels();
        searchMods(mSearchEditText.getText().toString());
    }

    private void showLoaderMenu() {
        List<MenuEntry> entries = new ArrayList<>();
        for (int i = 0; i < MODLOADERS.length; i++) {
            final String loader = MODLOADERS[i];
            boolean checked = loader == null
                    ? mSearchFilters.loader == null || mSearchFilters.loader.isEmpty()
                    : loader.equals(mSearchFilters.loader);
            entries.add(new MenuEntry(getString(MODLOADER_LABELS[i]), checked, () -> {
                mSearchFilters.loader = loader;
                updateDropdownLabels();
                searchMods(mSearchEditText.getText().toString());
            }));
        }
        showMenu(mLoaderDropdown, R.string.ui_modloader, entries);
    }

    private void showVersionMenu() {
        List<MenuEntry> entries = new ArrayList<>();
        entries.add(new MenuEntry(getString(R.string.ui_any_game_version),
                mSearchFilters.mcVersion == null || mSearchFilters.mcVersion.isEmpty(),
                () -> applyVersion(null)));
        entries.add(new MenuEntry(getString(R.string.ui_choose_game_version), false,
                this::openMinecraftVersionPicker));
        entries.add(new MenuEntry(getString(R.string.ui_show_incompatible),
                mSearchFilters.showIncompatible, this::toggleIncompatible));
        showMenu(mVersionDropdown, R.string.ui_game_version, entries);
    }

    private void toggleIncompatible() {
        mSearchFilters.showIncompatible = !mSearchFilters.showIncompatible;
        searchMods(mSearchEditText.getText().toString());
    }

    /** Opens the full screen game version list of Minecraft. */
    private void openMinecraftVersionPicker() {
        VersionSelectorDialog.open(this, true, mSearchFilters.mcVersion, (id, snapshot) -> {
            mSearchFilters.mcVersion = id;
            updateDropdownLabels();
            searchMods(mSearchEditText.getText().toString());
        });
    }

    private void applyVersion(@Nullable String version) {
        mSearchFilters.mcVersion = version;
        updateDropdownLabels();
        searchMods(mSearchEditText.getText().toString());
    }

    /**
     * Anchors a small menu under one of the filter chips. The list of game versions is too long
     * for a menu, so entries may also open another screen themselves.
     */
    private void showMenu(View anchor, int title, List<MenuEntry> entries) {
        if (!isAdded()) return;
        Dialog dialog = new Dialog(requireContext(), R.style.Nemesis_Ui_Dialog);
        dialog.setContentView(R.layout.dialog_search_menu);

        ((TextView) dialog.findViewById(R.id.search_menu_title)).setText(title);
        LinearLayout list = dialog.findViewById(R.id.search_menu_list);
        LayoutInflater inflater = LayoutInflater.from(requireContext());
        for (MenuEntry entry : entries) {
            View row = inflater.inflate(R.layout.item_search_menu_row, list, false);
            ((TextView) row.findViewById(R.id.search_menu_row_label)).setText(entry.label);
            row.findViewById(R.id.search_menu_row_check)
                    .setVisibility(entry.checked ? View.VISIBLE : View.INVISIBLE);
            row.setOnClickListener(v -> {
                dialog.dismiss();
                entry.action.run();
            });
            list.addView(row);
        }

        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            // The panel floats just under the chip that opened it, kept inside the screen
            int[] anchorLocation = new int[2];
            anchor.getLocationOnScreen(anchorLocation);
            DisplayMetrics metrics = getResources().getDisplayMetrics();
            int width = dp(212);
            int height = Math.min(dp(210), (int) (metrics.heightPixels * 0.55f));
            int x = Math.min(anchorLocation[0], Math.max(0, metrics.widthPixels - width - dp(6)));
            int y = Math.max(0, Math.min(anchorLocation[1] + anchor.getHeight() + dp(4),
                    metrics.heightPixels - height - dp(4)));
            window.setGravity(android.view.Gravity.TOP | android.view.Gravity.START);
            window.setLayout(width, height);
            // getAttributes() hands out a copy: editing it in place does nothing, the window keeps
            // gravity CENTER of its default and opens in the top left corner of the screen.
            android.view.WindowManager.LayoutParams attributes = window.getAttributes();
            attributes.gravity = android.view.Gravity.TOP | android.view.Gravity.START;
            attributes.x = x;
            attributes.y = y;
            window.setAttributes(attributes);
        }
    }

}
