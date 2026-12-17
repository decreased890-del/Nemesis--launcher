package git.artdeell.nemesis.fragments;

import android.app.Dialog;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.CheckBox;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;

import git.artdeell.nemesis.R;
import git.artdeell.nemesis.booster.GameBoosterEngine;

/**
 * First-launch Welcome & Policy agreement modal.
 * Full-bleed edge-to-edge dark scrim with scrollable policy rows and pinned "I Agree to All & Continue".
 */
public class OnboardingDialogFragment extends DialogFragment {
    public static final String TAG = "OnboardingDialog";

    public interface OnAcceptedListener {
        void onOnboardingAccepted();
    }

    private OnAcceptedListener mListener;

    public void setOnAcceptedListener(OnAcceptedListener listener) {
        mListener = listener;
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setCancelable(false);
        setStyle(STYLE_NO_FRAME, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen);
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        Dialog dialog = super.onCreateDialog(savedInstanceState);
        Window w = dialog.getWindow();
        if (w != null) {
            configureFullscreenWindow(w);
        }
        dialog.setCanceledOnTouchOutside(false);
        return dialog;
    }

    @Override
    public void onStart() {
        super.onStart();
        Dialog dialog = getDialog();
        if (dialog != null && dialog.getWindow() != null) {
            configureFullscreenWindow(dialog.getWindow());
        }
    }

    private static void configureFullscreenWindow(@NonNull Window w) {
        w.setBackgroundDrawable(new ColorDrawable(0xCC06080D));
        w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        w.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            w.setAttributes(lp);
        }
        w.getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.dialog_onboarding_welcome, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        TextView title = view.findViewById(R.id.onboarding_title);
        String prefix = getString(R.string.onboarding_title_prefix).trim() + " ";
        String brand = getString(R.string.onboarding_title_brand).trim();
        SpannableStringBuilder sb = new SpannableStringBuilder(prefix + brand);
        sb.setSpan(new ForegroundColorSpan(0xFFA78BFA), prefix.length(),
                prefix.length() + brand.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        title.setText(sb);

        View card = view.findViewById(R.id.onboarding_card);
        card.setAlpha(0f);
        card.setTranslationY(32f);
        card.animate().alpha(1f).translationY(0f).setDuration(320)
                .setInterpolator(new DecelerateInterpolator()).start();

        view.findViewById(R.id.onboarding_read_privacy).setOnClickListener(v -> showPolicy(
                getString(R.string.onboarding_privacy_title),
                "Nemesis Launcher stores all accounts, OAuth/refresh tokens, instance metadata, "
                + "resource packs, shaders, and logs strictly locally on your device.\n\n"
                + "• Account Credentials: Microsoft tokens, Ely.by session tokens, and offline usernames "
                + "are stored in private app storage and synced securely to the built-in Rust Engine.\n"
                + "• Network Requests: The launcher only contacts official Mojang/Microsoft, Ely.by, "
                + "Modrinth, CurseForge, KLauncher skins, and GitHub endpoints when you browse or sign in.\n"
                + "• Diagnostics & Logs: Crash reports and latest.log remain on your device unless you explicitly choose to share them."));

        view.findViewById(R.id.onboarding_read_terms).setOnClickListener(v -> showPolicy(
                getString(R.string.onboarding_terms_title),
                "By using Nemesis Launcher, you agree to the following terms:\n\n"
                + "• Third-Party Content: Mods, resource packs, shaders, and skins fetched via Discover "
                + "or Skin Library remain the property and responsibility of their respective creators and platforms.\n"
                + "• Game Ownership & Licenses: You are responsible for complying with the Minecraft EULA and "
                + "applicable server rules when connecting to multiplayer servers.\n"
                + "• Open-Source Components: Nemesis integrates open-source Java/Android launcher components "
                + "and the Starling / Sunrise Rust engine."));

        view.findViewById(R.id.onboarding_read_online).setOnClickListener(v -> showPolicy(
                getString(R.string.onboarding_online_title),
                "Multiplayer & Skin Services Information:\n\n"
                + "• Online Servers: Licensed servers verify your Microsoft/Mojang session. Ely.by servers "
                + "use Ely.by authentication and skin systems.\n"
                + "• Skins: Custom skins applied from the Skin Library can be "
                + "pushed to Microsoft or Ely.by profiles, or previewed locally in offline mode.\n"
                + "• Community Safety: Always verify server addresses and modpacks before joining public servers."));

        view.findViewById(R.id.onboarding_read_paid).setOnClickListener(v -> showPolicy(
                getString(R.string.onboarding_paid_title),
                "Paid Minecraft Account Notice:\n\n"
                + "• Official Minecraft: Java Edition servers (online-mode=true) require a legitimate Microsoft "
                + "account that owns Minecraft: Java Edition.\n"
                + "• Alternative & Offline Modes: Ely.by and Offline profiles are intended for compatible "
                + "community servers, LAN play, or single-player testing and cannot authenticate with official Mojang servers."));

        CheckBox agreeCheck = view.findViewById(R.id.onboarding_agree_check);
        View continueBtn = view.findViewById(R.id.onboarding_continue_btn);

        continueBtn.setOnClickListener(v -> {
            if (!agreeCheck.isChecked()) {
                agreeCheck.setChecked(true);
            }
            GameBoosterEngine.setOnboardingDone(requireContext(), true);
            dismissAllowingStateLoss();
            if (mListener != null) {
                mListener.onOnboardingAccepted();
            }
        });
    }

    private void showPolicy(String heading, String body) {
        ScrollView sv = new ScrollView(requireContext());
        TextView tv = new TextView(requireContext());
        int pad = Math.round(18 * getResources().getDisplayMetrics().density);
        tv.setPadding(pad, pad / 2, pad, pad);
        tv.setText(body);
        tv.setTextColor(0xFFEAECEF);
        tv.setTextSize(13f);
        tv.setLineSpacing(0f, 1.25f);
        sv.addView(tv);
        new AlertDialog.Builder(requireContext())
                .setTitle(heading)
                .setView(sv)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }
}
