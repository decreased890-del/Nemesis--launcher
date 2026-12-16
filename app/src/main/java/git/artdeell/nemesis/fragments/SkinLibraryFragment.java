package git.artdeell.nemesis.fragments;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.apache.commons.io.IOUtils;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Future;

import git.artdeell.nemesis.NemesisApplication;
import git.artdeell.nemesis.R;
import git.artdeell.nemesis.Tools;
import git.artdeell.nemesis.authenticator.AuthType;
import git.artdeell.nemesis.authenticator.accounts.Account;
import git.artdeell.nemesis.authenticator.accounts.Accounts;
import git.artdeell.nemesis.backgrounds.WallpaperTheme;
import git.artdeell.nemesis.modding.modpacks.imagecache.ImageReceiver;
import git.artdeell.nemesis.modding.modpacks.imagecache.ModIconCache;
import git.artdeell.nemesis.skins.SkinApplier;
import git.artdeell.nemesis.skins.SkinHttp;
import git.artdeell.nemesis.skins.SkinItem;
import git.artdeell.nemesis.skins.SkinMcProvider;
import git.artdeell.nemesis.skins.SkinProvider;
import git.artdeell.nemesis.skins.SkinRenderer;
import git.artdeell.nemesis.skins.SkinRenderer3D;
import git.artdeell.nemesis.skins.SkinTexture;
import git.artdeell.nemesis.utils.FileUtils;

/** Skin library: community skins and imported skins, applied to the selected account. */
public class SkinLibraryFragment extends Fragment {
    public static final String TAG = "SkinLibraryFragment";

    private static final int[] SORT_IDS = {R.id.skins_sort_default, R.id.skins_sort_latest, R.id.skins_sort_popular};
    private static final int[] SKIN_SORT_LABELS = {
            R.string.skins_sort_default, R.string.skins_sort_latest, R.string.skins_sort_popular};
    /** 72dp image + 2 * 7dp padding + 2 * 4dp margin */
    private static final int CARD_WIDTH_DP = 94;
    private static final int SKIN_IMAGE_HEIGHT_DP = 108;

    /** Pages loaded one after another while the grid still does not scroll */
    private static final int MAX_AUTO_PAGES = 5;
    /**
     * The cards' rendered pictures, by item. A card that leaves the screen and comes back is
     * bound again, and binding rendered its picture from the beginning — the card was blank until
     * that finished, and a full list refresh (a page arriving, a card being selected) did it to
     * every card at once: the skins above the screen came back empty. Now the picture is kept.
     */
    private final android.util.LruCache<String, Bitmap> mCardImages =
            new android.util.LruCache<String, Bitmap>(32 * 1024 * 1024) {
                @Override
                protected int sizeOf(String key, Bitmap value) {
                    return value.getAllocationByteCount();
                }
            };
    /** Pages always loaded, so the grid is never a single lonely row */
    private static final int MIN_AUTO_PAGES = 2;
    /** Tries of the opening page: the source throttles bursts of requests */
    private static final int FIRST_PAGE_ATTEMPTS = 3;

    /** Shared by every instance so its download threads are not leaked */
    private static final ModIconCache ICON_CACHE = new ModIconCache();

    private final List<SkinItem> mItems = new ArrayList<>();
    private final List<SkinItem> mImported = new ArrayList<>();
    private int mSort = SkinProvider.SORT_DEFAULT;
    private String mQuery = "";
    private int mPage;
    private boolean mLoading;
    private boolean mLastPage;
    private int mRequestToken;
    private int mSpanCount = 3;
    private Future<?> mLoadFuture;
    private Future<?> mFillFuture;
    private SkinItem mSelected;
    private byte[] mSelectedTexture;
    private SkinTexture.Frames mSelectedFrames;
    private boolean mSlim;
    private ImageReceiver mPreviewReceiver;

    private EditText mSearch;
    private TextView mStatus;
    private ProgressBar mProgress;
    private RecyclerView mList;
    private SkinAdapter mAdapter;
    private View mImportButton;
    private ImageView mPreviewImage;
    private TextView mPreviewName;
    private TextView mPreviewMeta;
    private View mModelRow;
    private TextView mModelClassic;
    private TextView mModelSlim;
    private View mApplyButton;
    private View mOpenPageButton;
    private TextView mNote;

    private final ActivityResultLauncher<String> mImportLauncher = registerForActivityResult(
            new ActivityResultContracts.GetContent(), this::importSkin);

    public SkinLibraryFragment() {
        super(R.layout.fragment_skins);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        mSearch = view.findViewById(R.id.skins_search);
        mStatus = view.findViewById(R.id.skins_status);
        mProgress = view.findViewById(R.id.skins_progress);
        mList = view.findViewById(R.id.skins_list);
        mImportButton = view.findViewById(R.id.skins_import);
        mPreviewImage = view.findViewById(R.id.skins_preview_image);
        mPreviewName = view.findViewById(R.id.skins_preview_name);
        mPreviewMeta = view.findViewById(R.id.skins_preview_meta);
        mModelRow = view.findViewById(R.id.skins_model_row);
        mModelClassic = view.findViewById(R.id.skins_model_classic);
        mModelSlim = view.findViewById(R.id.skins_model_slim);
        mApplyButton = view.findViewById(R.id.skins_apply);
        mOpenPageButton = view.findViewById(R.id.skins_open_page);
        mNote = view.findViewById(R.id.skins_note);

        mAdapter = new SkinAdapter();
        mList.setLayoutManager(new GridLayoutManager(requireContext(), mSpanCount));
        // No cross-fade on updates: with an animator every card refresh re-animated the row,
        // which reads as flicker while scrolling or resting two fingers on the grid.
        mList.setItemAnimator(null);
        mList.setAdapter(mAdapter);
        mList.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                if (dy > 0 && !recyclerView.canScrollVertically(1)) loadPage(mPage + 1);
            }
        });
        // Fit as many cards as the list allows
        mList.getViewTreeObserver().addOnGlobalLayoutListener(new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
            @Override
            public void onGlobalLayout() {
                if (!isAdded()) return;
                int span = Math.max(1, mList.getWidth() / dp(CARD_WIDTH_DP));
                if (span == mSpanCount) return;
                mSpanCount = span;
                mList.setLayoutManager(new GridLayoutManager(requireContext(), mSpanCount));
            }
        });

        for (int i = 0; i < SORT_IDS.length; i++) {
            final int sort = i;
            view.findViewById(SORT_IDS[i]).setOnClickListener(v -> {
                if (mSort == sort) return;
                mSort = sort;
                updateSortChips();
                reload();
            });
        }
        mSearch.setOnEditorActionListener((v, actionId, event) -> {
            mQuery = mSearch.getText().toString();
            reload();
            mSearch.clearFocus();
            return false;
        });
        mImportButton.setOnClickListener(v -> mImportLauncher.launch("image/png"));
        mModelClassic.setOnClickListener(v -> setSlim(false));
        mModelSlim.setOnClickListener(v -> setSlim(true));
        mApplyButton.setOnClickListener(v -> apply());
        mOpenPageButton.setOnClickListener(v -> {
            if (mSelected == null || mSelected.pageUrl == null) return;
            try {
                startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,
                        Uri.parse(mSelected.pageUrl)));
            } catch (Exception e) {
                Tools.showErrorRemote(e);
            }
        });

        loadAccountNote();
        updateSortChips();
        reload();
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    /** Tells which account the selection will be applied to, and what that account allows. */
    private void loadAccountNote() {
        NemesisApplication.sExecutorService.execute(() -> {
            Account account = Accounts.getCurrent();
            final String note;
            if (account == null) {
                note = getString(R.string.skins_no_account);
            } else if (account.authType == AuthType.ELY_BY) {
                note = getString(R.string.skins_applying_to, account.username)
                        + " (Ely.by · in-launcher)";
            } else {
                note = getString(R.string.skins_applying_to, account.username);
            }
            Tools.runOnUiThread(() -> {
                if (!isAdded()) return;
                mNote.setText(note);
                mNote.setVisibility(View.VISIBLE);
            });
        });
    }

    private void updateSortChips() {
        int[] labels = SKIN_SORT_LABELS;
        for (int i = 0; i < SORT_IDS.length; i++) {
            TextView chip = requireView().findViewById(SORT_IDS[i]);
            chip.setVisibility(labels[i] == 0 ? View.GONE : View.VISIBLE);
            if (labels[i] != 0) chip.setText(labels[i]);
            chip.setSelected(i == mSort);
        }
        if (getView() != null) {
            WallpaperTheme.applyToViewTree(getView(), WallpaperTheme.current(requireContext()));
        }
    }

    private void reload() {
        mRequestToken++;
        if (mLoadFuture != null) mLoadFuture.cancel(true);
        mLoadFuture = null;
        mLoading = false;
        mLastPage = false;
        mPage = 0;
        mItems.clear();
        clearDecoded();
        mItems.addAll(mImported);
        mAdapter.notifyDataSetChanged();
        select(null);
        // A page holds far fewer cards than the grid shows, so the first screen is filled by
        // loading page after page instead of waiting for a scroll that a short page never makes.
        loadUntilFilled(1);
    }

    /** Loads pages starting at {@code page} until the grid can be scrolled or the pages run out. */
    private void loadUntilFilled(int page) {
        final int token = mRequestToken;
        if (mFillFuture != null) mFillFuture.cancel(true);
        mFillFuture = NemesisApplication.sExecutorService.submit(() -> {
            int next = page;
            int pagesLoaded = 0;
            while (pagesLoaded < MAX_AUTO_PAGES) {
                if (Thread.currentThread().isInterrupted() || token != mRequestToken) return;
                final List<SkinItem> loaded = loadPageBlocking(next, token);
                if (loaded == null) {
                    // A failed page stops the auto fill but does not fail the grid: the pages that
                    // did load stay on screen.
                    if (pagesLoaded == 0) {
                        Tools.runOnUiThread(() -> {
                            if (!isAdded() || token != mRequestToken) return;
                            mLoading = false;
                            mProgress.setVisibility(View.GONE);
                            if (mItems.isEmpty()) {
                                showLoadError(R.string.skins_error);
                                // Nothing to show: point the user at the one path that always works.
                                mImportButton.setVisibility(View.VISIBLE);
                            }
                        });
                    }
                    return;
                }
                if (loaded.isEmpty()) {
                    Tools.runOnUiThread(() -> {
                        if (!isAdded() || token != mRequestToken) return;
                        mLoading = false;
                        mProgress.setVisibility(View.GONE);
                        mLastPage = true;
                        // A first page with nothing in it must not leave a bare grid: either the
                        // reason the sources gave, or a plain "nothing found".
                        if (mItems.isEmpty()) {
                            if (mLoadError != null) {
                                showLoadError(R.string.skins_error);
                            } else {
                                showStatus(R.string.skins_no_result, false);
                            }
                        }
                    });
                    return;
                }
                pagesLoaded++;
                final int loadedCount = pagesLoaded;
                final int loadedPage = next;
                Tools.runOnUiThread(() -> {
                    if (!isAdded() || token != mRequestToken) return;
                    mLoading = false;
                    mPage = loadedPage;
                    int first = mItems.size();
                    mItems.addAll(loaded);
                    mAdapter.notifyItemRangeInserted(first, loaded.size());
                    if (loadedCount == 1) mProgress.setVisibility(View.GONE);
                    if (mItems.size() > 0) mStatus.setVisibility(View.GONE);
                });
                next++;
                if (pagesLoaded >= MAX_AUTO_PAGES) break;
                if (isGridScrollable() && pagesLoaded >= MIN_AUTO_PAGES) return;
            }
        });
    }

    /** @return true when the grid already scrolls, i.e. another page is only needed on scroll */
    private boolean isGridScrollable() {
        final boolean[] scrollable = {false};
        final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
        Tools.runOnUiThread(() -> {
            scrollable[0] = mList != null && mList.canScrollVertically(1);
            latch.countDown();
        });
        try {
            latch.await(2, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return scrollable[0];
    }

    /** Downloads one page of the current tab. Blocking, called from the fill task. */
    /** Why the last page could not be read, shown under the grid when nothing loaded. */
    private volatile String mLoadError;

    private List<SkinItem> loadPageBlocking(int page, int token) {
        if (token != mRequestToken) return null;
        mLoadError = null;
        SkinProvider provider = createProvider();
        if (provider == null) return null;
        // skinmc.net answers "this page is busy" to whole bursts of requests, so the opening page
        // is asked again a couple of times before the grid settles for an error.
        int attempts = page == 1 ? FIRST_PAGE_ATTEMPTS : 1;
        for (int attempt = 1; attempt <= attempts; attempt++) {
            if (token != mRequestToken || Thread.currentThread().isInterrupted()) return null;
            try {
                List<SkinItem> loaded = provider.load(page, mQuery, mSort);
                if (loaded != null && !loaded.isEmpty()) return loaded;
                if (attempt == attempts) return loaded;
            } catch (Exception e) {
                e.printStackTrace();
                // Keep the reason: an empty grid with no explanation is indistinguishable from
                // a library that has nothing to show.
                mLoadError = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                if (attempt == attempts) return null;
            }
            try {
                Thread.sleep(900L * attempt);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
        }
        return null;
    }

    private SkinProvider createProvider() {
        return new SkinMcProvider();
    }

    /** Loads the next page when the grid is scrolled to its end. */
    private void loadPage(int page) {
        if (mLoading || mLastPage) return;
        mLoading = true;
        if (page == 1) mProgress.setVisibility(View.VISIBLE);
        final int token = mRequestToken;
        mLoadFuture = NemesisApplication.sExecutorService.submit(() -> {
            List<SkinItem> loaded = loadPageBlocking(page, token);
            Tools.runOnUiThread(() -> {
                if (!isAdded() || token != mRequestToken) return;
                mLoading = false;
                mLoadFuture = null;
                if (loaded == null) {
                    // Only the first page reports an error; later pages just stop paging.
                    if (page == 1 && mItems.isEmpty()) showLoadError(R.string.skins_error);
                    else if (page == 1) mProgress.setVisibility(View.GONE);
                    return;
                }
                if (loaded.isEmpty()) {
                    mLastPage = true;
                    if (mItems.isEmpty()) showStatus(R.string.skins_no_result, false);
                    mProgress.setVisibility(View.GONE);
                    return;
                }
                mPage = page;
                int first = mItems.size();
                mItems.addAll(loaded);
                mAdapter.notifyItemRangeInserted(first, loaded.size());
                mProgress.setVisibility(View.GONE);
                mStatus.setVisibility(View.GONE);
            });
        });
    }

    /** The error line with the reason the sources gave, when they gave one. */
    private void showLoadError(int message) {
        String reason = mLoadError;
        if (reason == null || reason.trim().isEmpty()) {
            showStatus(message, true);
            return;
        }
        mStatus.setText(getString(message) + "\n" + reason);
        mStatus.setTextColor(getResources().getColor(R.color.ui_danger));
        mStatus.setVisibility(View.VISIBLE);
        mStatus.setClickable(true);
        mStatus.setOnClickListener(v -> reload());
    }

    private void showStatus(int message, boolean error) {
        mStatus.setText(message);
        mStatus.setTextColor(getResources().getColor(error ? R.color.ui_danger : R.color.ui_text_secondary));
        mStatus.setVisibility(View.VISIBLE);
        // A failed page must not be a dead end: tapping the message asks the source again.
        mStatus.setClickable(error);
        mStatus.setOnClickListener(error ? v -> reload() : null);
    }

    private void select(SkinItem item) {
        SkinItem before = mSelected;
        mSelected = item;
        mSelectedTexture = null;
        mSelectedFrames = null;
        // Two cards change their look: the one that was selected and the one that is now. A
        // whole-list refresh bound every card again, and each of them lost its picture until the
        // picture was drawn once more.
        if (before != item) {
            int oldPosition = mItems.indexOf(before);
            int newPosition = mItems.indexOf(item);
            if (oldPosition >= 0) mAdapter.notifyItemChanged(oldPosition);
            if (newPosition >= 0) mAdapter.notifyItemChanged(newPosition);
        }
        updatePreview();
    }

    private void updatePreview() {
        SkinItem item = mSelected;
        if (mPreviewReceiver != null) {
            ICON_CACHE.cancelImage(mPreviewReceiver);
            mPreviewReceiver = null;
        }
        mPreviewImage.setImageDrawable(null);
        mPreviewImage.setTag(null);
        mApplyButton.setEnabled(false);
        if (item == null) {
            mPreviewName.setText(R.string.skins_select_hint);
            mPreviewMeta.setVisibility(View.GONE);
            mModelRow.setVisibility(View.GONE);
            mOpenPageButton.setVisibility(View.GONE);
            return;
        }
        mPreviewName.setText(item.name == null ? getString(R.string.skins_unnamed) : item.name);
        mPreviewMeta.setText(item.meta == null ? "" : item.meta);
        mPreviewMeta.setVisibility(item.meta == null ? View.GONE : View.VISIBLE);
        mModelRow.setVisibility(View.VISIBLE);
        mOpenPageButton.setVisibility(item.pageUrl == null ? View.GONE : View.VISIBLE);
        updateModelChips();

        if (item.localFile != null) {
            showLocalPreview(item);
        } else if (item.previewBytes != null) {
            showBytesPreview(item, item.previewBytes);
        } else if (item.previewUrl != null) {
            final Object previewToken = new Object();
            mPreviewImage.setTag(previewToken);
            mPreviewReceiver = bitmap -> {
                mPreviewReceiver = null;
                // The 3D render swaps in when the texture lands; never repaint it with the site portrait.
                if (bitmap != null && mSelected == item && mPreviewImage.getTag() == previewToken) {
                    mPreviewImage.setImageBitmap(bitmap);
                }
            };
            ICON_CACHE.getImage(mPreviewReceiver, item.getCacheTag(), item.previewUrl);
        }
        loadTexture(item);
    }

    /** Shows a downloaded preview. */
    private void showBytesPreview(SkinItem item, byte[] bytes) {
        final Object tag = new Object();
        mPreviewImage.setTag(tag);
        NemesisApplication.sExecutorService.execute(() -> {
            SkinTexture.Frames frames = null;
            try {
                frames = SkinTexture.decode(bytes);
            } catch (RuntimeException e) {
                e.printStackTrace();
            }
            if (frames == null) {
                try {
                    frames = SkinTexture.decodeLoose(bytes);
                } catch (RuntimeException ignored) {
                    // fall through to the flat image
                }
            }
            final SkinTexture.Frames result = frames;
            Tools.runOnUiThread(() -> {
                if (!isAdded() || mSelected != item || mPreviewImage.getTag() != tag) return;
                if (result == null) {
                    // Show the flat card image rather than an empty preview.
                    if (item.previewUrl != null) {
                        NemesisApplication.sExecutorService.execute(() -> {
                            byte[] img = SkinHttp.getImage(item.previewUrl);
                            Bitmap bmp = img == null ? null
                                    : BitmapFactory.decodeByteArray(img, 0, img.length);
                            Tools.runOnUiThread(() -> {
                                if (!isAdded() || mSelected != item || mPreviewImage.getTag() != tag) return;
                                if (bmp != null) mPreviewImage.setImageBitmap(bmp);
                                else mPreviewImage.setImageResource(R.drawable.ic_nav_skins);
                            });
                        });
                    } else {
                        mPreviewImage.setImageResource(R.drawable.ic_nav_skins);
                    }
                    return;
                }
                mPreviewImage.setImageBitmap(result.first());
            });
        });
    }

    /** Imported skins have no preview image, it is drawn from the texture itself. */
    private void showLocalPreview(SkinItem item) {
        final Object tag = new Object();
        mPreviewImage.setTag(tag);
        NemesisApplication.sExecutorService.execute(() -> {
            Bitmap preview = null;
            try {
                Bitmap texture = BitmapFactory.decodeFile(item.localFile.getAbsolutePath());
                if (texture != null) {
                    preview = SkinRenderer3D.render(texture, dp(SKIN_IMAGE_HEIGHT_DP * 3));
                    texture.recycle();
                }
            } catch (RuntimeException e) {
                e.printStackTrace();
            }
            final Bitmap result = preview;
            Tools.runOnUiThread(() -> {
                if (result != null && mPreviewImage.getTag() == tag) mPreviewImage.setImageBitmap(result);
            });
        });
    }

    private void loadTexture(SkinItem item) {
        NemesisApplication.sExecutorService.execute(() -> {
            byte[] bytes = item.textureBytes;
            try {
                if (bytes == null && item.localFile != null) {
                    try (InputStream inputStream = new java.io.FileInputStream(item.localFile)) {
                        bytes = IOUtils.toByteArray(inputStream);
                    }
                } else if (bytes == null) {
                    bytes = SkinHttp.getTexture(item.textureUrls);
                }
            } catch (IOException | RuntimeException e) {
                e.printStackTrace();
            }
            final byte[] result = bytes;
            SkinTexture.Frames frames = null;
            try {
                frames = SkinTexture.decode(result);
            } catch (RuntimeException e) {
                e.printStackTrace();
            }
            final SkinTexture.Frames decoded = frames;
            Tools.runOnUiThread(() -> {
                if (!isAdded() || mSelected != item) return;
                if (result == null || decoded == null) {
                    // Keep APPLY tappable so a failure is loud instead of a dead button.
                    mApplyButton.setEnabled(true);
                    mPreviewMeta.setText(R.string.skins_texture_failed);
                    mPreviewMeta.setVisibility(View.VISIBLE);
                    mPreviewImage.setImageResource(R.drawable.ic_nav_skins);
                    toast(getString(R.string.skins_texture_failed), true);
                    return;
                }
                item.textureBytes = result;
                mSelectedTexture = result;
                mSelectedFrames = decoded;
                if (result != null) {
                    if (mPreviewReceiver != null) {
                        ICON_CACHE.cancelImage(mPreviewReceiver);
                        mPreviewReceiver = null;
                    }
                    Bitmap skin = BitmapFactory.decodeByteArray(result, 0, result.length);
                    Bitmap threeD = skin == null ? null : SkinRenderer3D.render(skin, dp(220));
                    if (skin != null) skin.recycle();
                    Bitmap bitmap = decoded.first();
                    if (bitmap != null) {
                        mSlim = SkinRenderer.isSlim(bitmap);
                        updateModelChips();
                    }
                    if (threeD != null) {
                        mPreviewImage.setTag(null);
                        mPreviewImage.setImageBitmap(threeD);
                    }
                }
                mApplyButton.setEnabled(true);
            });
        });
    }

    private void setSlim(boolean slim) {
        mSlim = slim;
        updateModelChips();
    }

    private void updateModelChips() {
        mModelClassic.setSelected(!mSlim);
        mModelSlim.setSelected(mSlim);
        if (getView() != null) {
            WallpaperTheme.applyToViewTree(getView(), WallpaperTheme.current(requireContext()));
        }
    }

    private void apply() {
        final SkinItem item = mSelected;
        final byte[] texture = mSelectedTexture != null ? mSelectedTexture : (item == null ? null : item.textureBytes);
        if (item == null) return;
        if (texture == null) {
            toast(getString(R.string.skins_texture_failed), true);
            return;
        }
        mApplyButton.setEnabled(false);
        SkinApplier.apply(requireContext(), texture, mSlim, (success, message, accountName) -> {
            if (!isAdded()) return;
            if (message != 0) {
                toast(accountName == null ? getString(message) : getString(message, accountName), !success);
            } else if (!success) {
                toast(getString(R.string.skins_upload_failed), true);
            }
            if (success || message != 0) mApplyButton.setEnabled(true);
            loadAccountNote();
        });
    }

    private void toast(String message, boolean longToast) {
        if (!isAdded()) return;
        Toast.makeText(requireContext(), message, longToast ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT).show();
    }

    /** Recycles the decoded frames of a previously selected skin. */
    private void clearDecoded() {
        if (mSelectedFrames == null) return;
        for (Bitmap bitmap : mSelectedFrames.bitmaps) {
            if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
        }
        mSelectedFrames = null;
    }

    private void importSkin(Uri uri) {
        if (uri == null) return;
        Context context = requireContext().getApplicationContext();
        NemesisApplication.sExecutorService.execute(() -> {
            try (InputStream inputStream = context.getContentResolver().openInputStream(uri)) {
                if (inputStream == null) return;
                byte[] bytes = IOUtils.toByteArray(inputStream);
                Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                if (bitmap == null || !SkinRenderer.isValidSkin(bitmap)) {
                    bitmap.recycle();
                    Tools.runOnUiThread(() -> toast(getString(R.string.skins_invalid_file), true));
                    return;
                }
                bitmap.recycle();
                File directory = new File(Tools.DIR_CACHE, "imported_skins");
                FileUtils.ensureDirectory(directory);
                File file = new File(directory, UUID.randomUUID() + ".png");
                try (FileOutputStream outputStream = new FileOutputStream(file)) {
                    outputStream.write(bytes);
                }
                String name = Tools.getFileName(context, uri);
                if (name != null) name = FileUtils.removeExtension(name);
                final SkinItem item = new SkinItem(file.getName(), name, null, null,
                        SkinItem.SOURCE_IMPORTED, null);
                item.localFile = file;
                item.meta = getString(R.string.skins_imported);
                Tools.runOnUiThread(() -> {
                    if (!isAdded()) return;
                    mImported.add(0, item);
                    mItems.add(0, item);
                    select(item);
                });
            } catch (IOException | RuntimeException e) {
                Tools.showErrorRemote(e);
            }
        });
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (mPreviewReceiver != null) ICON_CACHE.cancelImage(mPreviewReceiver);
        mPreviewReceiver = null;
        if (mLoadFuture != null) mLoadFuture.cancel(true);
        mLoadFuture = null;
        if (mFillFuture != null) mFillFuture.cancel(true);
        mFillFuture = null;
        clearDecoded();
        mLoading = false;
        mRequestToken++;
    }

    private class SkinAdapter extends RecyclerView.Adapter<SkinAdapter.Holder> {

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new Holder(LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_skin, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            holder.bind(mItems.get(position));
        }

        @Override
        public int getItemCount() {
            return mItems.size();
        }

        class Holder extends RecyclerView.ViewHolder {
            private final ImageView mImage;
            private final TextView mName;
            private ImageReceiver mReceiver;

            Holder(View view) {
                super(view);
                mImage = view.findViewById(R.id.skin_item_image);
                mName = view.findViewById(R.id.skin_item_name);
                view.setOnClickListener(v -> {
                    int position = getBindingAdapterPosition();
                    if (position != RecyclerView.NO_POSITION) select(mItems.get(position));
                });
            }

            void bind(SkinItem item) {
                if (mReceiver != null) {
                    ICON_CACHE.cancelImage(mReceiver);
                    mReceiver = null;
                }
                ViewGroup.LayoutParams params = mImage.getLayoutParams();
                params.height = dp(SKIN_IMAGE_HEIGHT_DP);
                mImage.setLayoutParams(params);
                mName.setText(item.name == null ? getString(R.string.skins_unnamed) : item.name);
                itemView.setSelected(item == mSelected);
                WallpaperTheme.applyToViewTree(itemView, WallpaperTheme.current(itemView.getContext()));
                String key = item.localFile != null
                        ? "file:" + item.localFile.getAbsolutePath() : item.getCacheTag();
                Bitmap kept = key == null ? null : mCardImages.get(key);
                if (kept != null && !kept.isRecycled()) {
                    mImage.setImageBitmap(kept);
                    return;
                }
                mImage.setImageDrawable(null);
                if (item.localFile != null) {
                    final Object tag = new Object();
                    mImage.setTag(tag);
                    NemesisApplication.sExecutorService.execute(() -> {
                        Bitmap preview = null;
                        try {
                            Bitmap texture = BitmapFactory.decodeFile(item.localFile.getAbsolutePath());
                            if (texture != null) {
                                preview = SkinRenderer3D.render(texture, dp(SKIN_IMAGE_HEIGHT_DP));
                                texture.recycle();
                            }
                        } catch (RuntimeException e) {
                            e.printStackTrace();
                        }
                        final Bitmap result = preview;
                        if (result != null) mCardImages.put(key, result);
                        Tools.runOnUiThread(() -> {
                            if (result != null && mImage.getTag() == tag) mImage.setImageBitmap(result);
                        });
                    });
                } else if (item.previewBytes != null) {
                    bindBytes(item, item.previewBytes);
                } else if (item.textureBytes != null) {
                    bindBytes(item, item.textureBytes);
                } else if (item.textureUrls != null) {
                    final Object tag = new Object();
                    mImage.setTag(tag);
                    final int height = dp(SKIN_IMAGE_HEIGHT_DP);
                    NemesisApplication.sExecutorService.execute(() -> {
                        // Skins are tiny 64x64 files: render them locally in 3D instead of
                        // showing the site's blurry render.
                        byte[] bytes = item.textureBytes != null
                                ? item.textureBytes : SkinHttp.getTexture(item.textureUrls);
                        Bitmap rendered = null;
                        if (bytes != null) {
                            try {
                                item.textureBytes = bytes;
                                Bitmap texture = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                                if (texture != null) {
                                    rendered = SkinRenderer3D.render(texture, height);
                                    texture.recycle();
                                }
                            } catch (RuntimeException ignored) {
                                rendered = null;
                            }
                        }
                        final Bitmap resultBitmap = rendered;
                        if (resultBitmap != null) mCardImages.put(key, resultBitmap);
                        Tools.runOnUiThread(() -> {
                            if (mImage.getTag() != tag) return;
                            if (resultBitmap != null) {
                                mImage.setImageBitmap(resultBitmap);
                            } else if (mReceiver == null && item.previewUrl != null) {
                                // Download failed: fall back to the site's preview image.
                                mReceiver = bitmap -> {
                                    mReceiver = null;
                                    if (bitmap != null) mImage.setImageBitmap(bitmap);
                                };
                                ICON_CACHE.getImage(mReceiver, item.getCacheTag(), item.previewUrl);
                            }
                        });
                    });
                } else if (item.previewUrl != null) {
                    mReceiver = bitmap -> {
                        mReceiver = null;
                        if (bitmap != null) mImage.setImageBitmap(bitmap);
                    };
                    ICON_CACHE.getImage(mReceiver, item.getCacheTag(), item.previewUrl);
                }
            }

            /** Renders a skin texture as the card image. */
            private void bindBytes(SkinItem item, byte[] bytes) {
                final Object tag = new Object();
                mImage.setTag(tag);
                final int height = dp(SKIN_IMAGE_HEIGHT_DP);
                String key = item.localFile != null
                        ? "file:" + item.localFile.getAbsolutePath() : item.getCacheTag();
                Bitmap kept = key == null ? null : mCardImages.get(key);
                if (kept != null && !kept.isRecycled()) {
                    mImage.setImageBitmap(kept);
                    return;
                }
                NemesisApplication.sExecutorService.execute(() -> {
                    Bitmap rendered = null;
                    try {
                        Bitmap texture = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                        if (texture != null) {
                            rendered = SkinRenderer3D.render(texture, height);
                            texture.recycle();
                        }
                    } catch (RuntimeException e) {
                        e.printStackTrace();
                    }
                    final Bitmap still = rendered;
                    if (still != null) mCardImages.put(key, still);
                    Tools.runOnUiThread(() -> {
                        if (mImage.getTag() != tag) return;
                        if (still != null) mImage.setImageBitmap(still);
                        else mImage.setImageResource(R.drawable.ic_nav_skins);
                    });
                });
            }
        }
    }
}
