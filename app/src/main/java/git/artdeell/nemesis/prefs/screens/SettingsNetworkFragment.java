package git.artdeell.nemesis.prefs.screens;

import android.widget.LinearLayout;

import androidx.annotation.NonNull;

import git.artdeell.nemesis.prefs.LauncherPreferences;

public class SettingsNetworkFragment extends SettingsBaseGlassFragment {
    @Override
    protected void buildContent(@NonNull LinearLayout root) {
        addHeader(root, "Network", "Configure mod catalog mirrors, verification, and download behavior.");
        addSwitch(root, "Verify Downloaded Jar & Asset Checksums",
                "Checks SHA-1/SHA-256 hashes after downloading mods and game files.",
                LauncherPreferences.PREF_VERIFY_MANIFEST,
                v -> {
                    LauncherPreferences.PREF_VERIFY_MANIFEST = v;
                    LauncherPreferences.DEFAULT_PREF.edit().putBoolean("verifyManifest", v).apply();
                });
        addSwitch(root, "Force Modrinth + Sunrise Rust Catalog",
                "Combine Sunrise native catalog with Modrinth mods in Rust Discover.",
                LauncherPreferences.DEFAULT_PREF.getBoolean("rustCombinedCatalog", true),
                v -> LauncherPreferences.DEFAULT_PREF.edit().putBoolean("rustCombinedCatalog", v).apply());
        addInfoRow(root, "Mod Repositories", "Modrinth · CurseForge · Sunrise");
        addInfoRow(root, "Skin Services", "Microsoft · Ely.by · KLauncher");
    }
}
