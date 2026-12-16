package git.artdeell.nemesis.rust;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

import git.artdeell.nemesis.authenticator.AuthType;
import git.artdeell.nemesis.authenticator.accounts.Account;
import git.artdeell.nemesis.authenticator.accounts.Accounts;
import git.artdeell.nemesis.booster.GameBoosterEngine;

/**
 * Syncs Nemesis Launcher accounts (Microsoft, Ely.by, Offline) to Starling's Rust engine.
 * Writes nemesis-accounts-sync.json into both private app files and the Rust shared directory;
 * sunrise-client reads and seals the tokens via Android Keystore SealedStore on startup.
 */
public final class RustAccountSync {
    private static final String TAG = "RustAccountSync";
    public static final String SYNC_FILE_NAME = "nemesis-accounts-sync.json";

    private RustAccountSync() {}

    public static int syncNow(@NonNull Context context) {
        try {
            Accounts loaded = Accounts.load();
            Account current = Accounts.getCurrent();

            JsonObject root = new JsonObject();
            JsonArray onlineArr = new JsonArray();
            JsonArray offlineArr = new JsonArray();

            for (Account acc : loaded.accounts) {
                if (acc == null || acc.username == null || acc.username.trim().isEmpty()) continue;
                if (acc.authType == AuthType.LOCAL || acc.isLocal()) {
                    offlineArr.add(acc.username.trim());
                } else {
                    JsonObject obj = new JsonObject();
                    obj.addProperty("provider", acc.authType == AuthType.ELY_BY ? "ely" : "microsoft");
                    String undashed = acc.profileId == null ? "" : acc.profileId.replace("-", "").toLowerCase();
                    obj.addProperty("uuid", undashed);
                    obj.addProperty("name", acc.username);
                    obj.addProperty("access_token", acc.accessToken == null ? "" : acc.accessToken);
                    obj.addProperty("refresh_token", acc.refreshToken == null ? "" : acc.refreshToken);
                    obj.addProperty("expires_at", Math.max(0L, acc.expiresAt / 1000L));
                    if (acc.xuid != null && !acc.xuid.isEmpty()) {
                        obj.addProperty("xuid", acc.xuid);
                    }
                    onlineArr.add(obj);
                }
            }

            if (current != null) {
                if (current.authType == AuthType.LOCAL || current.isLocal()) {
                    root.addProperty("selected_type", "offline");
                    root.addProperty("selected_key", current.username);
                } else {
                    String undashed = current.profileId == null ? "" : current.profileId.replace("-", "").toLowerCase();
                    String key = (current.authType == AuthType.ELY_BY ? "ely" : "") + undashed;
                    root.addProperty("selected_type", current.authType == AuthType.ELY_BY ? "ely" : "microsoft");
                    root.addProperty("selected_key", key);
                }
            }

            root.add("accounts", onlineArr);
            root.add("offline", offlineArr);
            root.addProperty("updated_at_ms", System.currentTimeMillis());

            byte[] payload = root.toString().getBytes(StandardCharsets.UTF_8);

            // Private app directory (sunrise-client private_dir)
            File privateDir = context.getFilesDir();
            writeAtomic(new File(privateDir, SYNC_FILE_NAME), payload);
            File starlingSub = new File(privateDir, "starling");
            if (starlingSub.exists() || starlingSub.mkdirs()) {
                writeAtomic(new File(starlingSub, SYNC_FILE_NAME), payload);
            }

            // Shared Rust game home
            File rustDir = RustClientManager.sharedRustFolder(context);
            if (rustDir != null && (rustDir.exists() || rustDir.mkdirs())) {
                writeAtomic(new File(rustDir, SYNC_FILE_NAME), payload);
            }

            int total = onlineArr.size() + offlineArr.size();
            GameBoosterEngine.markAccountSynced(context, total);
            git.artdeell.nemesis.skins.SkinApplier.syncActiveSkinToRust(context);
            // The cape goes with the skin: the game reads both from the same folder.
            git.artdeell.nemesis.skins.SkinApplier.syncActiveCapeToRust(context);
            Log.i(TAG, "Synced " + onlineArr.size() + " online + " + offlineArr.size() + " offline accounts to Rust");
            return total;
        } catch (Throwable t) {
            Log.w(TAG, "Failed syncing accounts to Rust", t);
            return 0;
        }
    }

    private static void writeAtomic(File target, byte[] data) throws Exception {
        File parent = target.getParentFile();
        if (parent != null && !parent.exists()) //noinspection ResultOfMethodCallIgnored
            parent.mkdirs();
        File tmp = new File(parent, target.getName() + ".part");
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            fos.write(data);
        }
        //noinspection ResultOfMethodCallIgnored
        tmp.renameTo(target);
    }
}
