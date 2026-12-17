package git.artdeell.nemesis;

import android.app.Dialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;

import com.google.gson.JsonSyntaxException;

import git.artdeell.nemesis.input.ControlData;
import git.artdeell.nemesis.input.ControlDrawerData;
import git.artdeell.nemesis.input.ControlJoystickData;
import git.artdeell.nemesis.input.ControlLayout;
import git.artdeell.nemesis.input.EditorExitable;
import git.artdeell.nemesis.prefs.LauncherPreferences;
import git.artdeell.nemesis.utils.CropperUtils;

import java.io.File;
import java.io.IOException;


public class CustomControlsActivity extends BaseActivity implements EditorExitable, CropperUtils.CropperReceiver {
	private ControlLayout mControlLayout;
	private TextView mTitleView;
	private CropperUtils.CropperReceiver mCropperReceiver;
	private ActivityResultLauncher<?> mCropperLauncher;

	/** Asked for by the Rust edition's menu: keep the game alive behind this editor. */
	public static final String KEEP_GAME_BEHIND = "git.artdeell.nemesis.KEEP_GAME_BEHIND";

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		if (getIntent().getBooleanExtra(KEEP_GAME_BEHIND, false)) {
			// A translucent window keeps the activity behind this one paused rather than stopped:
			// the Rust game keeps its surface and keeps drawing, so coming back does not lose it.
			setTheme(R.style.Nemesis_Translucent);
		}
		super.onCreate(savedInstanceState);

		mCropperLauncher = CropperUtils.registerCropper(this, this);

		setContentView(R.layout.activity_custom_controls);

		mControlLayout = findViewById(R.id.customctrl_controllayout);
		mTitleView = findViewById(R.id.controls_title);

		findViewById(R.id.controls_back).setOnClickListener(v -> onBackPressed());
		findViewById(R.id.controls_save).setOnClickListener(v -> mControlLayout.openSaveDialog(null));
		findViewById(R.id.controls_share).setOnClickListener(v -> shareLayout());
		findViewById(R.id.controls_add).setOnClickListener(v -> showMenuDialog());
		findViewById(R.id.controls_load).setOnClickListener(v -> {
			mControlLayout.openLoadDialog();
			mControlLayout.post(this::updateTitle);
		});
		findViewById(R.id.controls_default).setOnClickListener(v -> {
			mControlLayout.openSetDefaultDialog();
			mControlLayout.post(this::updateTitle);
		});
		mTitleView.setOnClickListener(v -> showMenuDialog());

		mControlLayout.setModifiable(true);
	}

	private void updateTitle() {
		String name = mControlLayout.mLayoutFileName;
		if (name != null && !name.isEmpty()) {
			mTitleView.setText(new File(name).getName());
		} else {
			mTitleView.setText(R.string.ui_controls_title);
		}
	}

	/** The "+" menu: add controls, load, save, share. */
	private void showMenuDialog() {
		Dialog dialog = new Dialog(this, R.style.Nemesis_Ui_Dialog);
		dialog.setContentView(R.layout.dialog_controls_menu);
		Window window = dialog.getWindow();
		if (window != null) {
			window.setLayout(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
		}

		dialog.findViewById(R.id.controls_menu_add_button).setOnClickListener(v -> {
			mControlLayout.addControlButton(new ControlData("New"));
			dialog.dismiss();
		});
		dialog.findViewById(R.id.controls_menu_add_drawer).setOnClickListener(v -> {
			mControlLayout.addDrawer(new ControlDrawerData());
			dialog.dismiss();
		});
		dialog.findViewById(R.id.controls_menu_add_joystick).setOnClickListener(v -> {
			mControlLayout.addJoystickButton(new ControlJoystickData());
			dialog.dismiss();
		});
		dialog.findViewById(R.id.controls_menu_load).setOnClickListener(v -> {
			dialog.dismiss();
			mControlLayout.openLoadDialog();
			mControlLayout.post(this::updateTitle);
		});
		dialog.findViewById(R.id.controls_menu_save).setOnClickListener(v -> {
			dialog.dismiss();
			mControlLayout.openSaveDialog(null);
		});
		dialog.findViewById(R.id.controls_menu_default).setOnClickListener(v -> {
			dialog.dismiss();
			mControlLayout.openSetDefaultDialog();
			mControlLayout.post(this::updateTitle);
		});
		dialog.findViewById(R.id.controls_menu_share).setOnClickListener(v -> {
			dialog.dismiss();
			shareLayout();
		});
		dialog.show();
	}

	private void shareLayout() {
		try {
			Uri contentUri = DocumentsContract.buildDocumentUri(getString(R.string.storageProviderAuthorities),
					mControlLayout.saveToDirectory(mControlLayout.mLayoutFileName));

			Intent shareIntent = new Intent();
			shareIntent.setAction(Intent.ACTION_SEND);
			shareIntent.putExtra(Intent.EXTRA_STREAM, contentUri);
			shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
			shareIntent.setType("application/json");
			startActivity(shareIntent);

			Intent sendIntent = Intent.createChooser(shareIntent, mControlLayout.mLayoutFileName);
			startActivity(sendIntent);
		} catch (Exception e) {
			Tools.showError(this, e);
		}
	}

	@Override
	public void onAttachedToWindow() {
		mControlLayout.post(() -> {
			try {
				mControlLayout.loadLayout(LauncherPreferences.PREF_DEFAULTCTRL_PATH);
			} catch (IOException | JsonSyntaxException e) {
				// A configured default that cannot load (e.g. a truncated import) would otherwise
				// fail identically on every single open. Fall back to the built-in layout and only
				// clear the preference; the broken file is left untouched for the user to inspect.
				// A configured default that is a Rust Edition touch profile can never load as a
				// Java layout: import it as the active Rust touch profile instead of discarding it.
				String configured = LauncherPreferences.PREF_DEFAULTCTRL_PATH;
				boolean rustTouchImported = false;
				if (configured != null && !configured.equals(Tools.CTRLDEF_FILE)) {
					java.io.File configuredFile = new java.io.File(configured);
					if (git.artdeell.nemesis.input.ExternalLayoutConverter.isRustTouchProfile(configuredFile)) {
						rustTouchImported = git.artdeell.nemesis.rust.JavaControlsConverter
								.writeRustTouchProfile(getApplicationContext(), configuredFile) > 0;
					}
				}
				if (recoverBrokenDefault()) {
					try {
						mControlLayout.loadLayout(Tools.CTRLDEF_FILE);
					} catch (IOException | JsonSyntaxException ignored) {
						// the built-in default failing is not recoverable here
					}
					// The configured default could not be loaded, so it was reset to the built-in
					// layout. This is a one-time, non-fatal notice: show a toast instead of blocking
					// the editor behind an error dialog.
					String message = e.getMessage();
					Toast.makeText(this,
							rustTouchImported ? getString(R.string.import_rust_touch_reset)
									: (message != null ? message : getString(R.string.customctrl_default_unreadable)),
							Toast.LENGTH_LONG).show();
				} else {
					// Not recoverable (e.g. the built-in default itself failed to load).
					Tools.showError(this, e);
				}
			}
			updateTitle();
		});
	}

	/** Clears a configured default-layout preference whose file cannot be loaded. */
	private boolean recoverBrokenDefault() {
		String configured = LauncherPreferences.PREF_DEFAULTCTRL_PATH;
		String stored = LauncherPreferences.DEFAULT_PREF.getString("defaultCtrl", null);
		if (stored == null || configured == null || configured.equals(Tools.CTRLDEF_FILE)) {
			return false;
		}
		LauncherPreferences.DEFAULT_PREF.edit().remove("defaultCtrl").apply();
		LauncherPreferences.PREF_DEFAULTCTRL_PATH = Tools.CTRLDEF_FILE;
		LauncherPreferences.loadPreferences(this);
		return true;
	}

	public void startCropping(CropperUtils.CropperReceiver cropperReceiver) {
		mCropperReceiver = cropperReceiver;
		CropperUtils.startCropper(mCropperLauncher);
	}

	@Override
	public void onBackPressed() {
		mControlLayout.askToExit(this);
	}

	@Override
	public void exitEditor() {
		super.onBackPressed();
	}

	@Override
	public float getAspectRatio() {
		if (mCropperReceiver != null) return mCropperReceiver.getAspectRatio();
		return 1f;
	}

	@Override
	public int getTargetMaxSide() {
		if (mCropperReceiver != null) return mCropperReceiver.getTargetMaxSide();
		return 128;
	}

	@Override
	public void onCropped(Bitmap contentBitmap) {
		if (mCropperReceiver != null) mCropperReceiver.onCropped(contentBitmap);
	}

	@Override
	public void onFailed(Exception exception) {
		if (mCropperReceiver != null) mCropperReceiver.onFailed(exception);
	}
}
