package git.artdeell.nemesis.skins;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;

import org.apache.commons.io.IOUtils;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import git.artdeell.nemesis.NemesisApplication;
import git.artdeell.nemesis.R;
import git.artdeell.nemesis.Tools;
import git.artdeell.nemesis.authenticator.AuthType;
import git.artdeell.nemesis.authenticator.accounts.Account;
import git.artdeell.nemesis.authenticator.accounts.Accounts;
import git.artdeell.nemesis.authenticator.listener.LoginListener;
import git.artdeell.nemesis.instances.Instance;
import git.artdeell.nemesis.instances.Instances;
import git.artdeell.nemesis.rust.RustClientManager;
import git.artdeell.nemesis.rust.RustConfigStore;
import git.artdeell.nemesis.utils.FileUtils;

/**
 * Puts a skin or a cape on the selected account.
 * Microsoft accounts upload skins to Mojang, while Ely.by / Offline skins — and capes on every
 * account — are equipped inside the launcher for both Rust (wardrobe, local skin and cape
 * files beside options.txt) and Java (CustomSkinLoader).
 */
public class SkinApplier {
    private static final String SKIN_UPLOAD_URL = "https://api.minecraftservices.com/minecraft/profile/skins";
    private static final String CUSTOM_SKIN_LOADER = "CustomSkinLoader";
    /** The skin file the Rust edition reads from `skins/` (the global fallback choice, see SkinChoice). */
    public static final String RUST_SKIN_FILE = "nemesis-skin.png";
    /** The cape file the Rust edition reads beside options.txt (its wardrobe takes it from there). */
    public static final String RUST_CAPE_FILE = "nemesis-cape.png";
    /** The cape's own model part, which the game hides every cape without. */
    private static final String CAPE_MODEL_PART = "modelPart_cape";

    /** Called on the main thread when the operation is over. */
    public interface Callback {
        /**
         * @param success true when the skin was applied
         * @param message a string resource to show as a toast, 0 for none
         * @param accountName name of the account the message refers to, may be null
         */
        void onResult(boolean success, int message, String accountName);
    }

    public static void apply(Context context, byte[] png, boolean slim, Callback callback) {
        Context applicationContext = context.getApplicationContext();
        NemesisApplication.sExecutorService.execute(() -> {
            try {
                Account account = Accounts.getCurrent();
                if (account == null) {
                    post(callback, false, R.string.skins_no_account, null);
                    return;
                }
                if (account.authType == AuthType.MICROSOFT) {
                    uploadToMicrosoft(account, png, slim);
                    post(callback, true, R.string.skins_applied_toast, account.username);
                } else {
                    applyLocal(applicationContext, account, png, slim);
                    post(callback, true, R.string.skins_applied_local_toast, account.username);
                }
            } catch (Exception e) {
                Tools.showErrorRemote(applicationContext.getString(R.string.skins_upload_failed), e);
                post(callback, false, 0, null);
            }
        });
    }

    /** Equips a cape on the selected account: a local file on every account type. */
    public static void applyCape(Context context, byte[] png, Callback callback) {
        Context applicationContext = context.getApplicationContext();
        NemesisApplication.sExecutorService.execute(() -> {
            try {
                Account account = Accounts.getCurrent();
                if (account == null) {
                    post(callback, false, R.string.skins_no_account, null);
                    return;
                }
                byte[] texture = capeTexture(png);
                File directory = new File(Tools.DIR_DATA, "skins");
                FileUtils.ensureDirectory(directory);
                File stored = new File(directory, account.getStorageKey() + "_cape.png");
                try (FileOutputStream outputStream = new FileOutputStream(stored)) {
                    outputStream.write(texture);
                }
                syncCapeBytesToRust(applicationContext, texture);
                writeCapeForJava(account, stored);
                post(callback, true, R.string.capes_applied_local_toast, account.username);
            } catch (Exception e) {
                Tools.showErrorRemote(applicationContext.getString(R.string.skins_upload_failed), e);
                post(callback, false, 0, null);
            }
        });
    }

    /** Takes the cape off the selected account, in the launcher and in both editions. */
    public static void removeCape(Context context, Callback callback) {
        Context applicationContext = context.getApplicationContext();
        NemesisApplication.sExecutorService.execute(() -> {
            try {
                Account account = Accounts.getCurrent();
                if (account == null) {
                    post(callback, false, R.string.skins_no_account, null);
                    return;
                }
                File stored = capeFile(account);
                if (stored.isFile()) //noinspection ResultOfMethodCallIgnored
                    stored.delete();
                for (File dir : rustPlayerDirs(applicationContext)) {
                    removeRustCapeFile(dir);
                }
                File gameDirectory = gameDirectory();
                if (gameDirectory != null) {
                    File cape = new File(new File(gameDirectory, CUSTOM_SKIN_LOADER), "capes/"
                            + account.username + ".png");
                    if (cape.isFile()) //noinspection ResultOfMethodCallIgnored
                        cape.delete();
                }
                post(callback, true, R.string.capes_removed_toast, account.username);
            } catch (Exception e) {
                Tools.showErrorRemote(applicationContext.getString(R.string.skins_upload_failed), e);
                post(callback, false, 0, null);
            }
        });
    }

    /** The cape the selected account wears, or null when it wears none. */
    public static File capeFile(Account account) {
        return account == null ? null
                : new File(new File(Tools.DIR_DATA, "skins"), account.getStorageKey() + "_cape.png");
    }

    /**
     * The game plays a cape as a single texture in the usual 64x32 layout (its multiples keep the
     * layout too). Cape files are sometimes animated sprite sheets — frames stacked one under the
     * other — and a stacked file is not a valid cape: stacked ghost frames stretched over the cape
     * UVs. The first frame of a sheet is a proper cape texture, so that is what is stored.
     */
    private static byte[] capeTexture(byte[] png) {
        if (png == null) return null;
        SkinTexture.Frames frames = SkinTexture.decode(png);
        if (frames == null || frames.bitmaps.length == 0) return png;
        if (frames.bitmaps.length == 1) {
            frames.bitmaps[0].recycle();
            return png;
        }
        Bitmap first = frames.bitmaps[0];
        try {
            ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
            first.compress(Bitmap.CompressFormat.PNG, 100, outputStream);
            return outputStream.toByteArray();
        } finally {
            for (Bitmap frame : frames.bitmaps) {
                if (frame != null && !frame.isRecycled()) frame.recycle();
            }
        }
    }

    private static void post(Callback callback, boolean success, int message, String accountName) {
        Tools.runOnUiThread(() -> callback.onResult(success, message, accountName));
    }

    private static void openWebsite(Context context, String url) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
        } catch (Exception e) {
            Tools.showErrorRemote(e);
        }
    }

    private static void applyLocal(Context context, Account account, byte[] png, boolean slim) throws IOException {
        File directory = new File(Tools.DIR_DATA, "skins");
        FileUtils.ensureDirectory(directory);
        String key = account.getStorageKey();
        File stored = new File(directory, key + ".png");
        try (FileOutputStream outputStream = new FileOutputStream(stored)) {
            outputStream.write(png);
        }
        try (FileOutputStream outputStream = new FileOutputStream(new File(directory, key + ".model"))) {
            outputStream.write((slim ? "slim" : "classic").getBytes(StandardCharsets.UTF_8));
        }
        account.setSkinFaceFromTexture(BitmapFactory.decodeByteArray(png, 0, png.length));
        // The Rust edition reads a global fallback skin from `skins/` (per-account wardrobe
        // choices made in-game take precedence over this one). Best effort: a failure here
        // must not fail the skin apply itself.
        try {
            syncSkinBytesToRust(context, png, slim);
        } catch (Throwable t) {
            android.util.Log.w("SkinApplier", "Could not sync equipped skin to Rust", t);
        }
        // CustomSkinLoader and similar mods read <game dir>/CustomSkinLoader/skins/<name>.png
        File gameDirectory = gameDirectory();
        if (gameDirectory != null) {
            File cslRoot = new File(gameDirectory, CUSTOM_SKIN_LOADER);
            File target = new File(cslRoot, "skins");
            FileUtils.ensureDirectory(target);
            try (InputStream inputStream = new FileInputStream(stored);
                 OutputStream outputStream = new FileOutputStream(new File(target, account.username + ".png"))) {
                IOUtils.copy(inputStream, outputStream);
            }
            ensureCustomSkinLoaderConfig(cslRoot);
        }
    }

    /** Ensures CustomSkinLoader prioritizes local skins equipped in-launcher. */
    private static void ensureCustomSkinLoaderConfig(File cslRoot) {
        try {
            File cfg = new File(cslRoot, "CustomSkinLoader.json");
            if (cfg.exists()) return;
            String json = "{\n"
                    + "  \"enable\": true,\n"
                    + "  \"enableDynamicSkull\": true,\n"
                    + "  \"enableTransparentSkin\": true,\n"
                    + "  \"loadlist\": [\n"
                    + "    {\"name\": \"LocalSkin\", \"type\": \"Legacy\", \"skin\": \"CustomSkinLoader/skins/{USERNAME}.png\", \"cape\": \"CustomSkinLoader/capes/{USERNAME}.png\"},\n"
                    + "    {\"name\": \"ElyBy\", \"type\": \"ElyByAPI\"},\n"
                    + "    {\"name\": \"Mojang\", \"type\": \"MojangAPI\"}\n"
                    + "  ]\n"
                    + "}\n";
            try (FileOutputStream fos = new FileOutputStream(cfg)) {
                fos.write(json.getBytes(StandardCharsets.UTF_8));
            }
        } catch (Throwable ignored) {}
    }

    /** Syncs the current account's locally equipped skin (if any) into Rust's player directories. */
    public static void syncActiveSkinToRust(Context context) {
        try {
            Account account = Accounts.getCurrent();
            if (account == null) return;
            File skinsDir = new File(Tools.DIR_DATA, "skins");
            String key = account.getStorageKey();
            File stored = new File(skinsDir, key + ".png");
            File modelFile = new File(skinsDir, key + ".model");
            if (stored.isFile()) {
                byte[] bytes = org.apache.commons.io.FileUtils.readFileToByteArray(stored);
                boolean slim = false;
                if (modelFile.isFile()) {
                    try {
                        slim = new String(org.apache.commons.io.FileUtils.readFileToByteArray(modelFile),
                                StandardCharsets.UTF_8).trim().equalsIgnoreCase("slim");
                    } catch (Throwable ignored) {
                        // fall back to classic
                    }
                }
                syncSkinBytesToRust(context, bytes, slim);
                return;
            }
            removeRustSkinFile(context.getFilesDir());
            removeRustSkinFile(new File(context.getFilesDir(), "starling"));
            removeRustSkinFile(RustClientManager.sharedRustFolder(context));
            removeRustSkinFile(RustClientManager.getActiveGameDir(context));
        } catch (Throwable ignored) {}
    }

    private static void syncSkinBytesToRust(Context context, byte[] png, boolean slim) throws IOException {
        for (File dir : rustPlayerDirs(context)) {
            writeSkinFile(dir, png, slim);
        }
    }

    private static void writeSkinFile(File dir, byte[] png, boolean slim) throws IOException {
        if (dir == null) return;
        FileUtils.ensureDirectory(dir);
        File skinsDir = new File(dir, "skins");
        FileUtils.ensureDirectory(skinsDir);
        org.apache.commons.io.FileUtils.writeByteArrayToFile(new File(skinsDir, RUST_SKIN_FILE), png);
        writeSunrisePlayerSkin(dir, slim);
    }

    /** Sets the global fallback skin choice in nemesis-player.txt (`key:value` lines, no spaces). */
    private static void writeSunrisePlayerSkin(File dir, boolean slim) throws IOException {
        File target = new File(dir, "nemesis-player.txt");
        java.util.List<String> kept = new java.util.ArrayList<>();
        if (target.isFile()) {
            try (java.io.BufferedReader reader = new java.io.BufferedReader(
                    new java.io.InputStreamReader(new FileInputStream(target), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    String l = line.trim();
                    if (l.startsWith("skin:") || l.startsWith("model:")) continue;
                    if (!l.isEmpty()) kept.add(l);
                }
            }
        }
        kept.add("skin:" + RUST_SKIN_FILE);
        kept.add("model:" + (slim ? "slim" : "classic"));
        File tmp = new File(dir, "nemesis-player.txt.part");
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            for (String line : kept) {
                fos.write((line + "\n").getBytes(StandardCharsets.UTF_8));
            }
        }
        //noinspection ResultOfMethodCallIgnored
        tmp.renameTo(target);
    }

    private static void removeRustSkinFile(File dir) {
        if (dir == null) return;
        File target = new File(new File(dir, "skins"), RUST_SKIN_FILE);
        if (target.exists()) //noinspection ResultOfMethodCallIgnored
            target.delete();
        // Drop only the global skin line when it is exactly ours; keep everything else.
        File playerTxt = new File(dir, "nemesis-player.txt");
        try {
            if (!playerTxt.isFile()) return;
            java.util.List<String> kept = new java.util.ArrayList<>();
            boolean changed = false;
            try (java.io.BufferedReader reader = new java.io.BufferedReader(
                    new java.io.InputStreamReader(new FileInputStream(playerTxt), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    String l = line.trim();
                    if (l.equals("skin:" + RUST_SKIN_FILE)) { changed = true; continue; }
                    if (!l.isEmpty()) kept.add(l);
                }
            }
            if (!changed) return;
            File tmp = new File(dir, "nemesis-player.txt.part");
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                for (String line : kept) {
                    fos.write((line + "\n").getBytes(StandardCharsets.UTF_8));
                }
            }
            //noinspection ResultOfMethodCallIgnored
            tmp.renameTo(playerTxt);
        } catch (Throwable ignored) {}
    }

    /** Syncs the current account's cape (if any) into the Rust edition's player directories. */
    public static void syncActiveCapeToRust(Context context) {
        try {
            Account account = Accounts.getCurrent();
            if (account == null) return;
            File stored = capeFile(account);
            if (stored.isFile()) {
                byte[] raw = org.apache.commons.io.FileUtils.readFileToByteArray(stored);
                byte[] bytes = capeTexture(raw);
                if (!java.util.Arrays.equals(raw, bytes)) {
                    try {
                        org.apache.commons.io.FileUtils.writeByteArrayToFile(stored, bytes);
                    } catch (Throwable ignored) {
                        // the normalized bytes are still forwarded below
                    }
                }
                syncCapeBytesToRust(context, bytes);
                return;
            }
            for (File dir : rustPlayerDirs(context)) {
                removeRustCapeFile(dir);
            }
        } catch (Throwable ignored) {}
    }

    private static void syncCapeBytesToRust(Context context, byte[] png) throws IOException {
        byte[] normalized = normalizeCapeForRust(png);
        for (File dir : rustPlayerDirs(context)) {
            writeCapeFile(dir, normalized);
        }
        ensureCapeModelPart(context);
    }

    /**
     * The Rust engine reads a cape only at 64x32 (or the older 22x17): its {@code read_cape}
     * rejects every other size with "A cape is 64x32 (or the older 22x17) pixels". Cape files
     * come as HD sheets — a 128x64 or larger frame is normal — and such a file was written as it
     * came, so the engine refused it and no cape appeared in game. The file for the engine is
     * therefore always scaled to 64x32; the Java edition keeps the original through
     * CustomSkinLoader, which has no such limit.
     */
    private static byte[] normalizeCapeForRust(byte[] png) {
        if (png == null) return null;
        Bitmap bitmap = BitmapFactory.decodeByteArray(png, 0, png.length);
        if (bitmap == null) return png;
        try {
            int width = bitmap.getWidth();
            int height = bitmap.getHeight();
            if ((width == 64 && height == 32) || (width == 22 && height == 17)) return png;
            Bitmap scaled = Bitmap.createScaledBitmap(bitmap, 64, 32, true);
            if (scaled == null) return png;
            try {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                if (!scaled.compress(Bitmap.CompressFormat.PNG, 100, out)) return png;
                return out.toByteArray();
            } finally {
                if (scaled != bitmap) scaled.recycle();
            }
        } catch (RuntimeException e) {
            android.util.Log.w("SkinApplier", "Could not scale the cape for the Rust engine", e);
            return png;
        } finally {
            bitmap.recycle();
        }
    }

    /**
     * The engine hides every cape while Options &gt; Skin Customization &gt; Cape is off, and an
     * options.txt without the key (a fresh profile, or one the game rewrote before this existed)
     * reads as off — the equipped cape was written to disk but never rendered. Equipping a cape
     * means the player wants to see it, so turn the model part on before the game next reads it.
     */
    private static void ensureCapeModelPart(Context context) {
        try {
            new RustConfigStore(context).setOption(CAPE_MODEL_PART, "true");
        } catch (Throwable t) {
            android.util.Log.w("SkinApplier", "Could not enable the cape model part", t);
        }
    }

    private static void writeCapeFile(File dir, byte[] png) throws IOException {
        if (dir == null || png == null) return;
        FileUtils.ensureDirectory(dir);
        File tmp = new File(dir, RUST_CAPE_FILE + ".part");
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            fos.write(png);
        }
        //noinspection ResultOfMethodCallIgnored
        tmp.renameTo(new File(dir, RUST_CAPE_FILE));
    }

    private static void removeRustCapeFile(File dir) {
        if (dir == null) return;
        File target = new File(dir, RUST_CAPE_FILE);
        if (target.exists()) //noinspection ResultOfMethodCallIgnored
            target.delete();
    }

    /** CustomSkinLoader reads a cape from {@code CustomSkinLoader/capes/<name>.png}. */
    private static void writeCapeForJava(Account account, File stored) {
        try {
            File gameDirectory = gameDirectory();
            if (gameDirectory == null) return;
            File cslRoot = new File(gameDirectory, CUSTOM_SKIN_LOADER);
            File target = new File(cslRoot, "capes");
            FileUtils.ensureDirectory(target);
            try (InputStream inputStream = new FileInputStream(stored);
                 OutputStream outputStream = new FileOutputStream(new File(target, account.username + ".png"))) {
                IOUtils.copy(inputStream, outputStream);
            }
            ensureCustomSkinLoaderConfig(cslRoot);
        } catch (Throwable t) {
            android.util.Log.w("SkinApplier", "Could not write the cape for the Java edition", t);
        }
    }

    static List<File> rustPlayerDirs(Context context) {
        List<File> dirs = new ArrayList<>();
        File files = context.getFilesDir();
        dirs.add(files);
        dirs.add(new File(files, "starling"));
        File shared = RustClientManager.sharedRustFolder(context);
        if (shared != null) dirs.add(shared);
        dirs.add(RustClientManager.getActiveGameDir(context));
        int profile = new RustConfigStore(context).getProfile();
        if (profile > 0) {
            String sub = "profiles/profile-" + profile;
            dirs.add(new File(files, sub));
            if (shared != null) dirs.add(new File(shared, sub));
        }
        return dirs;
    }

    private static File gameDirectory() {
        Instance instance = Instances.loadSelectedInstance();
        return instance != null ? instance.getGameDirectory() : new File(Tools.DIR_GAME_NEW);
    }

    private static void uploadToMicrosoft(Account account, byte[] png, boolean slim) throws IOException {
        int response = postSkin(account.accessToken, png, slim);
        if (response == HttpURLConnection.HTTP_UNAUTHORIZED) {
            if (!refresh(account)) throw new IOException("The account session expired, sign in again");
            response = postSkin(account.accessToken, png, slim);
        }
        if (response < 200 || response >= 300) {
            throw new IOException("Mojang rejected the skin (HTTP " + response + ")");
        }
        // Show the new skin right away, the skin services can take a while to catch up
        account.setSkinFaceFromTexture(BitmapFactory.decodeByteArray(png, 0, png.length));
    }

    private static int postSkin(String accessToken, byte[] png, boolean slim) throws IOException {
        String boundary = "----NemesisSkin" + System.currentTimeMillis();
        ByteArrayOutputStream body = new ByteArrayOutputStream(png.length + 512);
        writeAscii(body, "--" + boundary + "\r\nContent-Disposition: form-data; name=\"variant\"\r\n\r\n");
        writeAscii(body, (slim ? "slim" : "classic") + "\r\n");
        writeAscii(body, "--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"skin.png\"\r\n"
                + "Content-Type: image/png\r\n\r\n");
        body.write(png);
        writeAscii(body, "\r\n--" + boundary + "--\r\n");

        HttpURLConnection connection = (HttpURLConnection) new URL(SKIN_UPLOAD_URL).openConnection();
        connection.setRequestMethod("POST");
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(30000);
        connection.setDoOutput(true);
        connection.setRequestProperty("Authorization", "Bearer " + accessToken);
        connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
        connection.setRequestProperty("Content-Length", Integer.toString(body.size()));
        try (OutputStream outputStream = connection.getOutputStream()) {
            outputStream.write(body.toByteArray());
        }
        int response = connection.getResponseCode();
        if (response < 200 || response >= 300) {
            String error = connection.getErrorStream() == null ? "" : Tools.read(connection.getErrorStream());
            if (!error.isEmpty()) throw new IOException("Mojang rejected the skin (HTTP " + response + "): " + error);
        }
        connection.disconnect();
        return response;
    }

    private static void writeAscii(OutputStream outputStream, String text) throws IOException {
        outputStream.write(text.getBytes(StandardCharsets.UTF_8));
    }

    /** Renews the Minecraft token of the account. Blocks until the login flow is over. */
    private static boolean refresh(Account account) {
        if (account.refreshToken == null || "0".equals(account.refreshToken)) return false;
        CountDownLatch latch = new CountDownLatch(1);
        boolean[] refreshed = {false};
        try {
            account.authType.createAuth().refreshAccount(new LoginListener() {
                @Override
                public void onLoginDone(Account account) {
                    refreshed[0] = true;
                    latch.countDown();
                }

                @Override
                public void onLoginError(Throwable errorMessage) {
                    latch.countDown();
                }

                @Override
                public void onLoginProgress(int step) {
                }

                @Override
                public void setMaxLoginProgress(int max) {
                }
            }, account);
            latch.await(90, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            return false;
        }
        return refreshed[0];
    }
}
