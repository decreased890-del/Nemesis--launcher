package git.artdeell.nemesis.fragments;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.fragment.app.Fragment;

import org.apache.commons.io.IOUtils;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.URL;

import git.artdeell.nemesis.NemesisApplication;
import git.artdeell.nemesis.R;
import git.artdeell.nemesis.Tools;
import git.artdeell.nemesis.authenticator.accounts.Account;
import git.artdeell.nemesis.authenticator.accounts.Accounts;
import git.artdeell.nemesis.backgrounds.WallpaperTheme;
import git.artdeell.nemesis.rust.RustClientManager;
import git.artdeell.nemesis.skins.CharacterPreviewView;
import git.artdeell.nemesis.skins.SkinApplier;
import git.artdeell.nemesis.skins.SkinRenderer;
import git.artdeell.nemesis.utils.FileUtils;

/**
 * The player's inventory: the figure they play, in the skin and cape the launcher equips, turning
 * on the spot so the back of the skin and the cape can be seen. Imports land in the launcher's own
 * skin and cape files, which both editions read: the Java edition through CustomSkinLoader, the
 * Rust edition through the files the game keeps beside options.txt.
 */
public class InventoryFragment extends Fragment {

    public static final String TAG = "InventoryFragment";

    private CharacterPreviewView mPreview;
    private TextView mCapeState;
    private TextView mAccountLine;
    private View mImportSkin;
    private View mImportCape;
    private View mRemoveCape;

    private final ActivityResultLauncher<String> mSkinPicker = registerForActivityResult(
            new ActivityResultContracts.GetContent(), this::onSkinPicked);
    private final ActivityResultLauncher<String> mCapePicker = registerForActivityResult(
            new ActivityResultContracts.GetContent(), this::onCapePicked);

    /** The figure the preview shows now, so a refresh does not decode it twice. */
    private Bitmap mSkin;
    private Bitmap mCape;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_inventory, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        mPreview = view.findViewById(R.id.inventory_preview);
        mCapeState = view.findViewById(R.id.inventory_cape_state);
        mAccountLine = view.findViewById(R.id.inventory_account);
        mImportSkin = view.findViewById(R.id.inventory_import_skin);
        mImportCape = view.findViewById(R.id.inventory_import_cape);
        mRemoveCape = view.findViewById(R.id.inventory_remove_cape);

        mImportSkin.setOnClickListener(v -> mSkinPicker.launch("image/png"));
        mImportCape.setOnClickListener(v -> mCapePicker.launch("image/png"));
        mRemoveCape.setOnClickListener(v -> {
            mRemoveCape.setEnabled(false);
            SkinApplier.removeCape(requireContext(), (success, message, accountName) -> {
                if (!isAdded()) return;
                mRemoveCape.setEnabled(true);
                if (message != 0) {
                    toast(accountName == null ? getString(message) : getString(message, accountName));
                } else if (!success) {
                    toast(getString(R.string.skins_upload_failed));
                }
                refresh();
            });
        });
        refresh();
    }

    @Override
    public void onStart() {
        super.onStart();
        if (getView() != null) {
            WallpaperTheme.applyToViewTree(getView(), WallpaperTheme.current(requireContext()));
        }
    }

    /** Reads what the selected account wears now and shows it. */
    private void refresh() {
        Account account = Accounts.getCurrent();
        if (account == null) {
            mCapeState.setText(R.string.inventory_no_account);
            mAccountLine.setText("");
            mRemoveCape.setVisibility(View.GONE);
            showFigure(null, null);
            return;
        }
        File cape = SkinApplier.capeFile(account);
        boolean wearingCape = cape != null && cape.isFile();
        mCapeState.setText(wearingCape ? R.string.inventory_cape_on : R.string.inventory_cape_off);
        mRemoveCape.setVisibility(wearingCape ? View.VISIBLE : View.GONE);
        mAccountLine.setText(getString(R.string.inventory_worn_by, account.username));

        Context context = requireContext().getApplicationContext();
        NemesisApplication.sExecutorService.execute(() -> {
            Bitmap skin = readSkin(context, account);
            Bitmap capeBitmap = wearingCape ? decodeCape(cape) : null;
            Tools.runOnUiThread(() -> {
                if (!isAdded()) return;
                if (skin != null && SkinRenderer.isSlim(skin)) {
                    mAccountLine.setText(getString(R.string.inventory_worn_by_slim, account.username));
                }
                showFigure(skin, capeBitmap);
            });
        });
    }

    private void showFigure(@Nullable Bitmap skin, @Nullable Bitmap cape) {
        // The preview draws these on its own thread, so they are left to the collector: recycling
        // one here could take it away from a frame still being drawn.
        mSkin = skin;
        mCape = cape;
        mPreview.setCharacter(skin, cape);
        mPreview.setVisibility(skin == null ? View.INVISIBLE : View.VISIBLE);
    }

    /** The account's skin: the one the launcher equipped, else the one the Rust edition wears. */
    private static Bitmap readSkin(Context context, Account account) {
        File stored = new File(new File(Tools.DIR_DATA, "skins"), account.getStorageKey() + ".png");
        if (stored.isFile()) {
            Bitmap bitmap = decode(stored);
            if (bitmap != null) return bitmap;
        }
        File rust = new File(new File(RustClientManager.getActiveGameDir(context), "skins"),
                SkinApplier.RUST_SKIN_FILE);
        if (rust.isFile()) {
            Bitmap bitmap = decode(rust);
            if (bitmap != null) return bitmap;
        }
        // A Microsoft or Ely.by account's skin is the one on its profile.
        if (account.authType != null && account.authType.skinUrl != null) {
            Bitmap bitmap = downloadSkin(account);
            if (bitmap != null) return bitmap;
        }
        return null;
    }

    private static Bitmap downloadSkin(Account account) {
        try {
            File cache = new File(Tools.DIR_CACHE, "inventory");
            FileUtils.ensureDirectory(cache);
            File file = new File(cache, account.getStorageKey() + ".png");
            if (!file.isFile() || System.currentTimeMillis() - file.lastModified() > 6 * 60 * 60 * 1000L) {
                byte[] bytes = IOUtils.toByteArray(
                        new URL(String.format(account.authType.skinUrl, account.username)));
                Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                if (bitmap == null || !SkinRenderer.isValidSkin(bitmap)) return null;
                bitmap.recycle();
                try (FileOutputStream outputStream = new FileOutputStream(file)) {
                    outputStream.write(bytes);
                }
            }
            return decode(file);
        } catch (Throwable t) {
            android.util.Log.w("Inventory", "Could not read the account's skin", t);
            return null;
        }
    }

    private static Bitmap decode(File file) {
        try {
            return BitmapFactory.decodeFile(file.getAbsolutePath());
        } catch (Throwable t) {
            return null;
        }
    }

    private static Bitmap decodeCape(File file) {
        try {
            return BitmapFactory.decodeFile(file.getAbsolutePath());
        } catch (Throwable t) {
            return null;
        }
    }

    private void onSkinPicked(Uri uri) {
        if (uri == null) return;
        Context context = requireContext().getApplicationContext();
        NemesisApplication.sExecutorService.execute(() -> {
            byte[] bytes = read(context, uri);
            Bitmap bitmap = bytes == null ? null
                    : BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            if (bitmap == null || !SkinRenderer.isValidSkin(bitmap)) {
                if (bitmap != null) bitmap.recycle();
                Tools.runOnUiThread(() -> toast(getString(R.string.skins_invalid_file)));
                return;
            }
            final boolean slim = SkinRenderer.isSlim(bitmap);
            bitmap.recycle();
            Tools.runOnUiThread(() -> {
                if (!isAdded()) return;
                mImportSkin.setEnabled(false);
                SkinApplier.apply(requireContext(), bytes, slim, (success, message, accountName) -> {
                    if (!isAdded()) return;
                    mImportSkin.setEnabled(true);
                    if (message != 0) {
                        toast(accountName == null ? getString(message) : getString(message, accountName));
                    } else if (!success) {
                        toast(getString(R.string.skins_upload_failed));
                    }
                    if (success) refresh();
                });
            });
        });
    }

    private void onCapePicked(Uri uri) {
        if (uri == null) return;
        Context context = requireContext().getApplicationContext();
        NemesisApplication.sExecutorService.execute(() -> {
            byte[] bytes = read(context, uri);
            Bitmap bitmap = bytes == null ? null
                    : BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            if (bitmap == null) {
                Tools.runOnUiThread(() -> toast(getString(R.string.capes_invalid_file)));
                return;
            }
            bitmap.recycle();
            Tools.runOnUiThread(() -> {
                if (!isAdded()) return;
                mImportCape.setEnabled(false);
                SkinApplier.applyCape(requireContext(), bytes, (success, message, accountName) -> {
                    if (!isAdded()) return;
                    mImportCape.setEnabled(true);
                    if (message != 0) {
                        toast(accountName == null ? getString(message) : getString(message, accountName));
                    } else if (!success) {
                        toast(getString(R.string.skins_upload_failed));
                    }
                    if (success) refresh();
                });
            });
        });
    }

    private static byte[] read(Context context, Uri uri) {
        try (InputStream inputStream = context.getContentResolver().openInputStream(uri)) {
            return inputStream == null ? null : IOUtils.toByteArray(inputStream);
        } catch (Exception e) {
            return null;
        }
    }

    private void toast(String message) {
        if (!isAdded()) return;
        Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        mSkin = null;
        mCape = null;
    }
}
