package git.artdeell.nemesis.backgrounds;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.media.MediaMetadataRetriever;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.SwitchCompat;

import java.io.File;

import git.artdeell.nemesis.NemesisApplication;
import git.artdeell.nemesis.R;
import git.artdeell.nemesis.Tools;

/**
 * Extracts a cohesive color palette from the currently applied live wallpaper and adapts
 * the launcher's buttons, dark glass option boxes, tabs, sidebar, and scrim to match it.
 */
public final class WallpaperTheme {
    private static final String PREFS = "backgrounds";
    private static final String KEY_ACTIVE = "theme_active";
    private static final String KEY_ACCENT = "theme_accent";
    private static final String KEY_ACCENT_LIGHT = "theme_accent_light";
    private static final String KEY_ACCENT_DARK = "theme_accent_dark";
    private static final String KEY_ON_ACCENT = "theme_on_accent";
    private static final String KEY_SURFACE = "theme_surface";
    private static final String KEY_STROKE = "theme_stroke";
    private static final String KEY_FILE_PATH = "theme_file_path";
    private static final String KEY_FILE_MTIME = "theme_file_mtime";

    public static final class Palette {
        public final boolean custom;
        public final int accent;
        public final int accentLight;
        public final int accentDark;
        public final int onAccent;
        public final int surface;
        public final int stroke;

        public Palette(boolean custom, int accent, int accentLight, int accentDark,
                       int onAccent, int surface, int stroke) {
            this.custom = custom;
            this.accent = accent;
            this.accentLight = accentLight;
            this.accentDark = accentDark;
            this.onAccent = onAccent;
            this.surface = surface;
            this.stroke = stroke;
        }

        public static Palette defaults() {
            return new Palette(
                    false,
                    0xFFF5A524,
                    0xFFFFC45E,
                    0xFFD9860F,
                    0xFF16120B,
                    0xCC0B0D11,
                    0x38FFFFFF
            );
        }
    }

    private WallpaperTheme() {}

    /**
     * GradientDrawables built from a palette are immutable to every caller and re-built on
     * every screen transition today; a screen with hundreds of themed views pays hundreds of
     * allocations per navigation for the exact same artwork. Cache them per palette.
     */
    private static final java.util.concurrent.ConcurrentHashMap<String, Drawable> sDrawableCache =
            new java.util.concurrent.ConcurrentHashMap<>();

    private static String paletteKey(Palette p) {
        return p.accent + ":" + p.accentLight + ":" + p.accentDark + ":" + p.onAccent + ":"
                + p.surface + ":" + p.stroke;
    }

    /** Assigns the background only when it differs from the current one: re-setting a background
     *  re-attaches it and invalidates the view, which is wasted work on every screen transition. */
    /** Surfaces that carry the approved design's own colours, whatever wallpaper is active. */
    private static boolean isDesignOwned(int id) {
        if (id == View.NO_ID) return false;
        if (id == R.id.dashboard_scroll || id == R.id.dashboard_content
                || id == R.id.home_hero || id == R.id.home_facts || id == R.id.home_cards
                || id == R.id.dash_title_row || id == R.id.dash_versions_chip
                || id == R.id.dash_launch_row || id == R.id.play_button
                || id == R.id.play_dropdown_button
                || id == R.id.dash_card_mods || id == R.id.dash_card_saves
                || id == R.id.dash_card_packs || id == R.id.dash_card_shaders
                || id == R.id.dash_card_screenshots
                || id == R.id.nav_dock || id == R.id.nav_rail || id == R.id.nav_rail_back
                || id == R.id.nav_rail_scroll || id == R.id.nav_rail_rust
                || id == R.id.nav_rail_settings || id == R.id.instance_rail_items
                // Screen panels are glass in the approved comp, not wallpaper-tinted slabs.
                || id == R.id.instance_list_panel || id == R.id.settings_tabs_box
                || id == R.id.inst_header || id == R.id.modpack_versions_list) {
            return true;
        }
        for (int dockId : DOCK_ITEM_IDS) {
            if (id == dockId) return true;
        }
        return false;
    }

    /** The thirteen dock destinations, which keep the dock's own selected/pressed states. */
    private static final int[] DOCK_ITEM_IDS = {
            R.id.dock_nav_home, R.id.dock_nav_discover, R.id.dock_nav_instances,
            R.id.dock_nav_worlds, R.id.dock_nav_booster, R.id.dock_nav_skins,
            R.id.dock_nav_inventory, R.id.dock_nav_controls, R.id.dock_nav_backgrounds,
            R.id.dock_nav_rust_core, R.id.dock_nav_storage, R.id.dock_nav_logs,
            R.id.dock_nav_settings
    };

    private static void setBg(View root, @Nullable Drawable next) {
        // The theme factories hand out cached instances, but a view owns the bounds of its
        // background: view A sets A's bounds on the shared drawable, view B sets B's right after,
        // and the next draw of A paints B's rectangle. GradientDrawable.mutate() does not fix this,
        // it mutates the shared instance in place and returns it. Every view therefore gets its own
        // drawable backed by the same (immutable) constant state — fresh, empty bounds, no sharing.
        if (next == null) {
            root.setBackground(null);
            return;
        }
        android.graphics.drawable.Drawable.ConstantState state = next.getConstantState();
        root.setBackground(state != null ? state.newDrawable() : next);
    }

    private static void setBgColor(View root, int color) {
        Drawable bg = root.getBackground();
        if (bg instanceof android.graphics.drawable.ColorDrawable
                && ((android.graphics.drawable.ColorDrawable) bg).getColor() == color) {
            return;
        }
        root.setBackgroundColor(color);
    }

    private static Drawable cachedDrawable(String key, java.util.concurrent.Callable<Drawable> factory) {
        if (sDrawableCache.size() > 240) sDrawableCache.clear();
        Drawable cached = sDrawableCache.get(key);
        if (cached != null) return cached;
        try {
            Drawable created = factory.call();
            sDrawableCache.put(key, created);
            return created;
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    @Nullable
    private static volatile Palette sCachedPalette;
    private static int sCachedActive;
    private static int sCachedAccent, sCachedAccentLight, sCachedAccentDark, sCachedOnAccent,
            sCachedSurface, sCachedStroke;
    private static final java.util.concurrent.ConcurrentHashMap<String, ColorStateList> sTintCache =
            new java.util.concurrent.ConcurrentHashMap<>();

    private static ColorStateList cachedTint(String key, int color) {
        ColorStateList csl = sTintCache.get(key);
        if (csl == null) {
            if (sTintCache.size() > 120) sTintCache.clear();
            csl = ColorStateList.valueOf(color);
            sTintCache.put(key, csl);
        }
        return csl;
    }

    private static ColorStateList cachedSwitchTint(String key, int[][] states, int[] colors) {
        ColorStateList csl = sTintCache.get(key);
        if (csl == null) {
            if (sTintCache.size() > 120) sTintCache.clear();
            csl = new ColorStateList(states, colors);
            sTintCache.put(key, csl);
        }
        return csl;
    }

    public static Palette current(@Nullable Context context) {
        if (context == null) return Palette.defaults();
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        boolean active = prefs.getBoolean(KEY_ACTIVE, false);
        if (!active) return Palette.defaults();
        Palette def = Palette.defaults();
        int accent = prefs.getInt(KEY_ACCENT, def.accent);
        int accentLight = prefs.getInt(KEY_ACCENT_LIGHT, def.accentLight);
        int accentDark = prefs.getInt(KEY_ACCENT_DARK, def.accentDark);
        int onAccent = prefs.getInt(KEY_ON_ACCENT, def.onAccent);
        int surface = prefs.getInt(KEY_SURFACE, def.surface);
        int stroke = prefs.getInt(KEY_STROKE, def.stroke);
        Palette cached = sCachedPalette;
        if (cached != null && sCachedActive == 1
                && sCachedAccent == accent && sCachedAccentLight == accentLight
                && sCachedAccentDark == accentDark && sCachedOnAccent == onAccent
                && sCachedSurface == surface && sCachedStroke == stroke) {
            return cached;
        }
        Palette fresh = new Palette(true, accent, accentLight, accentDark, onAccent, surface, stroke);
        sCachedPalette = fresh;
        sCachedActive = 1;
        sCachedAccent = accent; sCachedAccentLight = accentLight; sCachedAccentDark = accentDark;
        sCachedOnAccent = onAccent; sCachedSurface = surface; sCachedStroke = stroke;
        return fresh;
    }

    public static void clear(Context context) {
        if (context == null) return;
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_ACTIVE, false)
                .remove(KEY_ACCENT)
                .remove(KEY_ACCENT_LIGHT)
                .remove(KEY_ACCENT_DARK)
                .remove(KEY_ON_ACCENT)
                .remove(KEY_SURFACE)
                .remove(KEY_STROKE)
                .commit();
        invalidateCachedPalette();
    }

    /** Palette caches are derived from these prefs: drop them whenever the theme is rebuilt or removed. */
    private static void invalidateCachedPalette() {
        sCachedPalette = null;
        sCachedActive = 0;
        sDrawableCache.clear();
        sTintCache.clear();
    }

    /** Extracts a palette from the wallpaper file and persists it synchronously. */
    public static Palette extractAndSave(Context context, @Nullable File file) {
        if (context == null) return Palette.defaults();
        if (file == null || !file.canRead()) {
            clear(context);
            return Palette.defaults();
        }
        Bitmap sample = decodeSample(file);
        if (sample == null) {
            return current(context);
        }
        Palette palette;
        try {
            palette = computePalette(sample);
        } finally {
            if (!sample.isRecycled()) sample.recycle();
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_ACTIVE, true)
                .putInt(KEY_ACCENT, palette.accent)
                .putInt(KEY_ACCENT_LIGHT, palette.accentLight)
                .putInt(KEY_ACCENT_DARK, palette.accentDark)
                .putInt(KEY_ON_ACCENT, palette.onAccent)
                .putInt(KEY_SURFACE, palette.surface)
                .putInt(KEY_STROKE, palette.stroke)
                .putString(KEY_FILE_PATH, file.getAbsolutePath())
                .putLong(KEY_FILE_MTIME, file.lastModified())
                .commit();
        invalidateCachedPalette();
        return palette;
    }

    /** Lazily extracts and applies a palette on upgrade/startup when an existing wallpaper wasn't sampled yet. */
    public static void extractAndSaveIfNeededAsync(@Nullable Context context, @Nullable File file) {
        if (context == null || file == null || !file.canRead()) return;
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (prefs.getBoolean(KEY_ACTIVE, false)
                && file.getAbsolutePath().equals(prefs.getString(KEY_FILE_PATH, null))
                && file.lastModified() == prefs.getLong(KEY_FILE_MTIME, -1L)) {
            return;
        }
        Context app = context.getApplicationContext();
        NemesisApplication.sExecutorService.execute(() -> {
            extractAndSave(app, file);
            Tools.runOnUiThread(() -> {
                if (context instanceof android.app.Activity) {
                    android.app.Activity act = (android.app.Activity) context;
                    if (!act.isFinishing() && !act.isDestroyed()) {
                        View root = act.findViewById(android.R.id.content);
                        applyToViewTree(root, current(app));
                    }
                }
            });
        });
    }

    /** Styles the persistent launcher shell chrome (scrim, sidebar, top pills, account chip). */
    public static void applyToLauncherChrome(
            @NonNull Context context,
            @Nullable View root,
            @Nullable View scrim,
            @Nullable View sidebar,
            @Nullable View editionToggle,
            @Nullable View darkUiPill,
            @NonNull Palette palette) {
        boolean darkUi = git.artdeell.nemesis.booster.GameBoosterEngine.isDarkUi(context);
        if (scrim != null) {
            if (!darkUi) {
                scrim.setBackgroundColor(Color.TRANSPARENT);
                scrim.setAlpha(0f);
            } else {
                scrim.setAlpha(1f);
                Drawable scrimDrawable = makeScrimDrawable(palette);
                if (scrimDrawable != null) {
                    setBg(scrim, scrimDrawable);
                } else {
                    scrim.setBackgroundResource(R.drawable.bg_scrim_home);
                }
            }
        }
        if (sidebar != null) applyToViewTree(sidebar, palette);
        if (editionToggle != null) applyToViewTree(editionToggle, palette);
        if (darkUiPill != null) applyToViewTree(darkUiPill, palette);
        if (root != null) {
            View accountSpinner = root.findViewById(R.id.account_spinner);
            if (accountSpinner != null) applyToViewTree(accountSpinner, palette);
            View boostPill = root.findViewById(R.id.boost_status_pill);
            if (boostPill != null) applyToViewTree(boostPill, palette);
        }
    }

    @Nullable
    private static Bitmap decodeSample(File file) {
        String lower = file.getName().toLowerCase(java.util.Locale.ROOT);
        if (lower.endsWith(".mp4") || lower.endsWith(".webm") || lower.endsWith(".m4v")) {
            MediaMetadataRetriever retriever = new MediaMetadataRetriever();
            try {
                retriever.setDataSource(file.getAbsolutePath());
                String durStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                long durMs = durStr != null ? Long.parseLong(durStr) : 0L;
                long timeUs = durMs > 1200 ? (durMs * 250L) : 0L;
                Bitmap frame = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                if (frame == null) frame = retriever.getFrameAtTime(0);
                if (frame == null) return null;
                Bitmap scaled = Bitmap.createScaledBitmap(frame, 48, 27, true);
                if (scaled != frame && !frame.isRecycled()) frame.recycle();
                return scaled;
            } catch (Throwable ignored) {
                return null;
            } finally {
                try { retriever.release(); } catch (Exception ignored) {}
            }
        }
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
            int sampleSize = 1;
            while (opts.outWidth / sampleSize > 192 || opts.outHeight / sampleSize > 192) {
                sampleSize *= 2;
            }
            opts.inJustDecodeBounds = false;
            opts.inSampleSize = sampleSize;
            Bitmap decoded = BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
            if (decoded == null) return null;
            Bitmap scaled = Bitmap.createScaledBitmap(decoded, 48, 27, true);
            if (scaled != decoded && !decoded.isRecycled()) decoded.recycle();
            return scaled;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Palette computePalette(Bitmap sample) {
        final int w = sample.getWidth();
        final int h = sample.getHeight();
        // 18 hue buckets (20 deg each) + fallback average color
        float[] bucketScore = new float[18];
        double[] bucketR = new double[18];
        double[] bucketG = new double[18];
        double[] bucketB = new double[18];
        double[] bucketW = new double[18];

        double sumR = 0, sumG = 0, sumB = 0;
        int total = w * h;
        float[] hsv = new float[3];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int c = sample.getPixel(x, y);
                int r = Color.red(c);
                int g = Color.green(c);
                int b = Color.blue(c);
                sumR += r;
                sumG += g;
                sumB += b;
                Color.RGBToHSV(r, g, b, hsv);
                float sat = hsv[1];
                float val = hsv[2];
                if (val < 0.14f || sat < 0.18f) continue;
                int bucket = Math.min(17, Math.max(0, (int) (hsv[0] / 20f)));
                float weight = sat * sat * (0.35f + 0.65f * (1f - Math.abs(val - 0.62f)));
                bucketScore[bucket] += weight;
                bucketR[bucket] += r * weight;
                bucketG[bucket] += g * weight;
                bucketB[bucket] += b * weight;
                bucketW[bucket] += weight;
            }
        }

        int best = -1;
        float bestScore = 0f;
        for (int i = 0; i < 18; i++) {
            if (bucketScore[i] > bestScore) {
                bestScore = bucketScore[i];
                best = i;
            }
        }

        int baseColor;
        if (best >= 0 && bucketW[best] > 0.01) {
            baseColor = Color.rgb(
                    clampByte(bucketR[best] / bucketW[best]),
                    clampByte(bucketG[best] / bucketW[best]),
                    clampByte(bucketB[best] / bucketW[best])
            );
        } else {
            baseColor = Color.rgb(
                    clampByte(sumR / Math.max(1, total)),
                    clampByte(sumG / Math.max(1, total)),
                    clampByte(sumB / Math.max(1, total))
            );
        }

        // Normalize baseColor to be vivid and clearly readable against dark glass
        Color.colorToHSV(baseColor, hsv);
        hsv[1] = Math.max(0.45f, Math.min(0.88f, hsv[1] < 0.2f ? 0.45f : hsv[1] * 1.15f));
        hsv[2] = Math.max(0.70f, Math.min(0.95f, hsv[2] < 0.45f ? 0.78f : hsv[2]));
        int accent = Color.HSVToColor(hsv);
        int accentLight = mix(accent, Color.WHITE, 0.28f);
        int accentDark = mix(accent, Color.BLACK, 0.28f);
        int onAccent = relativeLuminance(accent) > 0.43 ? 0xFF121216 : 0xFFFFFFFF;

        // Deep dark glass tinted with the wallpaper hue (stays dark & high contrast!)
        int tintedBase = mix(0xFF0A0C10, accentDark, 0.22f);
        int surface = withAlpha(tintedBase, 0xCC);
        int stroke = withAlpha(accentLight, 0x52);

        return new Palette(true, accent, accentLight, accentDark, onAccent, surface, stroke);
    }

    /** Styles a dark container box (surface + subtle accent border) with given corner radius in dp. */
    public static Drawable makeBoxDrawable(Context context, Palette palette, float radiusDp) {
        float density = context.getResources().getDisplayMetrics().density;
        String key = "box|" + paletteKey(palette) + "|" + radiusDp + "|" + Math.round(density);
        return cachedDrawable(key, () -> {
            GradientDrawable gd = new GradientDrawable();
            gd.setShape(GradientDrawable.RECTANGLE);
            gd.setColor(palette.surface);
            gd.setStroke(Math.max(1, Math.round(density)), palette.stroke);
            gd.setCornerRadius(radiusDp * density);
            return gd;
        });
    }

    /** Styles a primary CTA gradient button (e.g., PLAY, Download, Launch) matching the wallpaper. */
    public static Drawable makePrimaryButtonDrawable(Context context, Palette palette, float radiusDp) {
        float density = context.getResources().getDisplayMetrics().density;
        String key = "primary|" + paletteKey(palette) + "|" + radiusDp + "|" + Math.round(density);
        return cachedDrawable(key, () -> {
            GradientDrawable gd = new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{palette.accentLight, palette.accent, palette.accentDark});
            gd.setCornerRadius(radiusDp * density);
            return gd;
        });
    }

    /** Styles a pill outline button matching the wallpaper stroke. */
    public static Drawable makeOutlineButtonDrawable(Context context, Palette palette, float radiusDp) {
        float density = context.getResources().getDisplayMetrics().density;
        String key = "outline|" + paletteKey(palette) + "|" + radiusDp + "|" + Math.round(density);
        return cachedDrawable(key, () -> {
            GradientDrawable gd = new GradientDrawable();
            gd.setShape(GradientDrawable.RECTANGLE);
            gd.setColor(withAlpha(palette.surface, 0xB8));
            gd.setStroke(Math.max(1, Math.round(density)), withAlpha(palette.accentLight, 0x70));
            gd.setCornerRadius(radiusDp * density);
            return gd;
        });
    }

    /** Styles a recessed search/input well matching the wallpaper. */
    public static Drawable makeWellDrawable(Context context, Palette palette, float radiusDp) {
        float density = context.getResources().getDisplayMetrics().density;
        String key = "well|" + paletteKey(palette) + "|" + radiusDp + "|" + Math.round(density);
        return cachedDrawable(key, () -> {
            GradientDrawable gd = new GradientDrawable();
            gd.setShape(GradientDrawable.RECTANGLE);
            gd.setColor(withAlpha(mix(0xFF06070A, palette.accentDark, 0.16f), 0xD8));
            gd.setStroke(Math.max(1, Math.round(density)), withAlpha(palette.accentLight, 0x45));
            gd.setCornerRadius(radiusDp * density);
            return gd;
        });
    }

    /** Styles a selected card (e.g. skin, wallpaper, or instance card) with an accent ring. */
    public static Drawable makeSelectedCardDrawable(Context context, Palette palette, float radiusDp) {
        float density = context.getResources().getDisplayMetrics().density;
        String key = "selcard|" + paletteKey(palette) + "|" + radiusDp + "|" + Math.round(density);
        return cachedDrawable(key, () -> {
            GradientDrawable gd = new GradientDrawable();
            gd.setShape(GradientDrawable.RECTANGLE);
            gd.setColor(withAlpha(mix(palette.surface, palette.accent, 0.18f), 0xE2));
            gd.setStroke(Math.max(2, Math.round(2f * density)), palette.accentLight);
            gd.setCornerRadius(radiusDp * density);
            return gd;
        });
    }

    /** Styles a chip/tab pill (accent-tinted when selected, dark glass when idle). */
    public static Drawable makeChipDrawable(Context context, Palette palette, boolean selected, float radiusDp) {
        float density = context.getResources().getDisplayMetrics().density;
        String key = "chip|" + paletteKey(palette) + "|" + selected + "|" + radiusDp + "|" + Math.round(density);
        return cachedDrawable(key, () -> {
            GradientDrawable gd = new GradientDrawable();
            gd.setShape(GradientDrawable.RECTANGLE);
            if (selected) {
                gd.setColor(withAlpha(palette.accent, 0x42));
                gd.setStroke(Math.max(1, Math.round(density)), withAlpha(palette.accentLight, 0x99));
            } else {
                gd.setColor(withAlpha(palette.surface, 0xB8));
                gd.setStroke(Math.max(1, Math.round(density)), palette.stroke);
            }
            gd.setCornerRadius(radiusDp * density);
            return gd;
        });
    }

    /** Styles a circular accent FAB (e.g. create instance button). */
    public static Drawable makeCircleAccentDrawable(Palette palette) {
        String key = "circle|" + paletteKey(palette);
        return cachedDrawable(key, () -> {
            GradientDrawable gd = new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{palette.accentLight, palette.accent, palette.accentDark});
            gd.setShape(GradientDrawable.OVAL);
            return gd;
        });
    }

    /** Applies the current wallpaper palette recursively to buttons, progress bars, switches, chips, cards, and search wells. */
    public static void applyToViewTree(@Nullable View root, @NonNull Palette palette) {
        if (root == null) return;
        // The dashboard and the shell chrome paint themselves. The approved comp's near-black
        // glass, teal links, lit green launch and amber selection must survive every wallpaper,
        // so those subtrees are left exactly as the layout declares them.
        if (isDesignOwned(root.getId())) return;
        Context context = root.getContext();
        int id = root.getId();
        Object tag = root.getTag();

        if (id == R.id.play_button
                || id == R.id.settings_java_manage
                || id == R.id.mod_install_button
                || id == R.id.mod_detail_install
                || id == R.id.skins_apply
                || id == R.id.vprof_editor_save_button
                || id == R.id.mineButton_import_local_modpack
                || id == R.id.instance_card_play
                || id == R.id.inst_play_btn
                || id == R.id.inst_add_btn
                || id == R.id.onboarding_continue_btn
                || "theme_primary_btn".equals(tag)) {
            float radius = id == R.id.play_button ? 10f : 7f;
            setBg(root, makePrimaryButtonDrawable(context, palette, radius));
            if (root instanceof TextView) {
                ((TextView) root).setTextColor(palette.onAccent);
            }
        } else if (id == R.id.boost_status_pill) {
            // The top-bar boost pill shares the solid capsule of the other top-bar pills;
            // the translucent chip was effectively invisible on most wallpapers.
            setBg(root, makeBoxDrawable(context, palette, 100f));
            if (root instanceof TextView) {
                ((TextView) root).setTextColor(0xFFFFFFFF);
            } else if (root instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) root;
                for (int i = 0; i < g.getChildCount(); i++) {
                    View ch = g.getChildAt(i);
                    if (ch instanceof TextView) ((TextView) ch).setTextColor(0xFFFFFFFF);
                    else if (ch instanceof ImageView) ((ImageView) ch).setImageTintList(cachedTint("tint|" + paletteKey(palette) + "|accentLight", palette.accentLight));
                }
            }
        } else if (id == R.id.inst_playtime_chip
                || "theme_status_pill".equals(tag)) {
            setBg(root, makeChipDrawable(context, palette, true, 100f));
            if (root instanceof TextView) {
                ((TextView) root).setTextColor(palette.accentLight);
            } else if (root instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) root;
                for (int i = 0; i < g.getChildCount(); i++) {
                    View ch = g.getChildAt(i);
                    if (ch instanceof TextView) ((TextView) ch).setTextColor(0xFFFFFFFF);
                    else if (ch instanceof ImageView) ((ImageView) ch).setImageTintList(cachedTint("tint|" + paletteKey(palette) + "|accentLight", palette.accentLight));
                }
            }
        } else if (id == R.id.instance_list_create) {
            setBg(root, makeCircleAccentDrawable(palette));
            if (root instanceof ImageView) {
                ((ImageView) root).setImageTintList(cachedTint("tint|" + paletteKey(palette) + "|onAccent", palette.onAccent));
            }
        } else if (id == R.id.inst_back_btn
                || id == R.id.settings_controls_edit
                || id == R.id.skins_import
                || id == R.id.mod_detail_download
                || id == R.id.backgrounds_reset
                || id == R.id.vprof_editor_version_button
                || id == R.id.vprof_editor_ctrl_button
                || id == R.id.search_mod_filter
                || "theme_outline_btn".equals(tag)) {
            setBg(root, makeOutlineButtonDrawable(context, palette, 7f));
            if (root instanceof TextView) {
                ((TextView) root).setTextColor(0xFFFFFFFF);
            } else if (root instanceof ImageView) {
                ((ImageView) root).setImageTintList(cachedTint("tint|" + paletteKey(palette) + "|accentLight", palette.accentLight));
            }
        } else if (id == R.id.nav_rail_rust || id == R.id.dark_ui_pill) {
            setBg(root, makeBoxDrawable(context, palette, 100f));
        } else if (id == R.id.account_chip_pill) {
            setBg(root, makeBoxDrawable(context, palette, 16f));
        } else if (id == R.id.dock_nav_home
                || id == R.id.dock_nav_discover
                || id == R.id.dock_nav_instances
                || id == R.id.dock_nav_worlds
                || id == R.id.dock_nav_booster
                || id == R.id.dock_nav_skins
                || id == R.id.dock_nav_inventory
                || id == R.id.dock_nav_controls
                || id == R.id.dock_nav_backgrounds
                || id == R.id.dock_nav_rust_core
                || id == R.id.dock_nav_storage
                || id == R.id.dock_nav_logs
                || id == R.id.dock_nav_settings) {
            // The dock is the launcher's primary navigation: a downloaded wallpaper recolours
            // its pill and caption, while the stock theme keeps the amber selection selector.
            if (palette.custom) {
                root.setBackground(makeNavPillDrawable(context, palette));
                if (root instanceof ViewGroup) {
                    ViewGroup group = (ViewGroup) root;
                    for (int i = 0; i < group.getChildCount(); i++) {
                        View child = group.getChildAt(i);
                        if (child instanceof TextView) {
                            ((TextView) child).setTextColor(palette.accentLight);
                        } else if (child instanceof ImageView) {
                            ((ImageView) child).setImageTintList(cachedTint(
                                    "tint|" + paletteKey(palette) + "|accentLight",
                                    palette.accentLight));
                        }
                    }
                }
            } else {
                root.setBackgroundResource(R.drawable.bg_dock_item);
                if (root instanceof ViewGroup) {
                    ViewGroup group = (ViewGroup) root;
                    for (int i = 0; i < group.getChildCount(); i++) {
                        View child = group.getChildAt(i);
                        if (child instanceof TextView) {
                            ((TextView) child).setTextColor(androidx.core.content.ContextCompat
                                    .getColorStateList(context, R.color.dock_label_tint));
                        } else if (child instanceof ImageView) {
                            ((ImageView) child).setImageTintList(androidx.core.content.ContextCompat
                                    .getColorStateList(context, R.color.dock_icon_tint));
                        }
                    }
                }
            }
        } else if (id == R.id.nav_dock
                || id == R.id.settings_tabs_box
                || id == R.id.instance_list_panel
                || id == R.id.modpack_versions_list
                || id == R.id.inst_header
                || "dark_box".equals(tag)) {
            float radius = (id == R.id.nav_dock) ? 21f : 10f;
            setBg(root, makeBoxDrawable(context, palette, radius));
        } else if (id == R.id.skin_item_root
                || id == R.id.background_item_root
                || "theme_selectable_card".equals(tag)) {
            setBg(root, root.isSelected()
                    ? makeSelectedCardDrawable(context, palette, 10f)
                    : makeBoxDrawable(context, palette, 10f));
        } else if ("theme_preset_card".equals(tag)) {
            setBg(root, root.isSelected()
                    ? makeSelectedCardDrawable(context, palette, 9f)
                    : makeBoxDrawable(context, palette, 9f));
        } else if (id == R.id.skins_search
                || id == R.id.backgrounds_search
                || id == R.id.modpack_versions_search
                || id == R.id.inst_search_input
                || "theme_search".equals(tag)) {
            setBg(root, makeWellDrawable(context, palette, 8f));
        } else if (id == R.id.search_mod_dropdown_version
                || id == R.id.search_mod_dropdown_category
                || id == R.id.search_mod_dropdown_sort
                || id == R.id.search_mod_dropdown_loader
                || id == R.id.settings_java_runtime
                || id == R.id.vprof_editor_spinner_runtime
                || id == R.id.vprof_editor_instance_renderer
                || "theme_dropdown".equals(tag)) {
            setBg(root, makeBoxDrawable(context, palette, 7f));
        } else if (id == R.id.mod_loader_chip
                || id == R.id.background_item_badge) {
            setBg(root, makeChipDrawable(context, palette, true, 100f));
            // Clear the one-shot marker so the stock selector is re-applied if the palette is removed later.
            root.setTag(null);
            if (root instanceof TextView) {
                ((TextView) root).setTextColor(palette.accentLight);
            }
        } else if (id == R.id.search_mod_chip_all
                || id == R.id.search_mod_chip_modrinth
                || id == R.id.search_mod_chip_curseforge
                || id == R.id.skins_sort_default
                || id == R.id.skins_sort_latest
                || id == R.id.skins_sort_popular
                || id == R.id.skins_model_classic
                || id == R.id.skins_model_slim
                || "theme_chip".equals(tag)) {
            setBg(root, makeChipDrawable(context, palette, root.isSelected(), 100f));
            if (root instanceof TextView) {
                ((TextView) root).setTextColor(root.isSelected() ? 0xFFFFFFFF : 0xFFD0D4DC);
            }
        } else if (id == R.id.settings_tab_video
                || id == R.id.settings_tab_controls
                || id == R.id.settings_tab_java
                || id == R.id.settings_tab_booster
                || id == R.id.settings_tab_jvm_tuning
                || id == R.id.settings_tab_appearance
                || id == R.id.settings_tab_perf_hud
                || id == R.id.settings_tab_audio_haptics
                || id == R.id.settings_tab_accounts_sync
                || id == R.id.settings_tab_network
                || id == R.id.settings_tab_storage
                || id == R.id.settings_tab_misc
                || id == R.id.settings_tab_experimental
                || id == R.id.settings_rust_tab_video
                || id == R.id.settings_rust_tab_controls
                || id == R.id.settings_rust_tab_launcher
                || id == R.id.settings_rust_tab_experimental
                || id == R.id.settings_rust_tab_diagnostics
                || id == R.id.search_mod_tab_modpack
                || id == R.id.search_mod_tab_mods
                || id == R.id.search_mod_tab_resourcepacks
                || id == R.id.search_mod_tab_shader
                || id == R.id.search_mod_tab_world
                || id == R.id.modpack_versions_segment_release
                || id == R.id.modpack_versions_segment_beta
                || id == R.id.modpack_versions_segment_alpha
                || id == R.id.inst_tab_mods
                || id == R.id.inst_tab_resourcepacks
                || id == R.id.inst_tab_shaderpacks
                || id == R.id.inst_tab_worlds
                || id == R.id.inst_tab_settings
                || id == R.id.inst_tab_loader
                || id == R.id.inst_tab_logs
                || id == R.id.inst_tab_files
                || id == R.id.inst_tab_playtime
                || "theme_tab".equals(tag)) {
            if (root instanceof TextView) {
                TextView tv = (TextView) root;
                if (tv.isSelected()) {
                    setBg(tv, makeChipDrawable(context, palette, true, 8f));
                    tv.setTextColor(0xFFFFFFFF);
                } else {
                    setBg(tv, null);
                    tv.setTextColor(0xFFCCCCCC);
                }
            }
        } else if (id == R.id.mod_detail_tab_description_underline
                || id == R.id.mod_detail_tab_versions_underline
                || id == R.id.mod_detail_tab_gallery_underline) {
            setBgColor(root, palette.accentLight);
        }

        if (root instanceof SeekBar) {
            SeekBar sb = (SeekBar) root;
            sb.setProgressTintList(cachedTint("tint|" + paletteKey(palette) + "|accent", palette.accent));
            sb.setThumbTintList(cachedTint("tint|" + paletteKey(palette) + "|accentLight", palette.accentLight));
        } else if (root instanceof ProgressBar) {
            ProgressBar pb = (ProgressBar) root;
            pb.setProgressTintList(cachedTint("tint|" + paletteKey(palette) + "|accent", palette.accent));
            pb.setIndeterminateTintList(cachedTint("tint|" + paletteKey(palette) + "|accentLight", palette.accentLight));
        } else if (root instanceof SwitchCompat) {
            SwitchCompat sw = (SwitchCompat) root;
            sw.setThumbTintList(cachedSwitchTint("switchThumb|" + paletteKey(palette),
                    new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                    new int[]{palette.accentLight, 0xFFEAEAEA}));
            sw.setTrackTintList(cachedSwitchTint("switchTrack|" + paletteKey(palette),
                    new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                    new int[]{withAlpha(palette.accent, 0x88), 0x44FFFFFF}));
        } else if (root instanceof Button && id == View.NO_ID) {
            // Leave generic dialog/list buttons untouched unless tagged.
        }

        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                applyToViewTree(group.getChildAt(i), palette);
            }
        }
    }

    /** Creates a dynamic nav-rail pill drawable using the active wallpaper accent. Built fresh
     *  every time: the rail buttons used to share one cached StateListDrawable with shared child
     *  drawables, so they all painted with the bounds of whichever button laid out last. */
    private static Drawable makeNavPillDrawable(Context context, Palette palette) {
        float radius = 8f * context.getResources().getDisplayMetrics().density;
        GradientDrawable selected = new GradientDrawable();
        selected.setShape(GradientDrawable.RECTANGLE);
        selected.setColor(palette.accent);
        selected.setCornerRadius(radius);
        GradientDrawable idle = new GradientDrawable();
        idle.setShape(GradientDrawable.RECTANGLE);
        idle.setColor(Color.TRANSPARENT);
        idle.setCornerRadius(radius);

        StateListDrawable sld = new StateListDrawable();
        sld.addState(new int[]{android.R.attr.state_selected}, selected);
        sld.addState(new int[]{}, idle);
        return sld;
    }

    /** Creates an atmospheric scrim matching the active wallpaper palette. */
    public static Drawable makeScrimDrawable(Palette palette) {
        if (!palette.custom) return null;
        String key = "scrim|" + paletteKey(palette);
        return cachedDrawable(key, () -> {
            int top = withAlpha(mix(0xFF000000, palette.accentDark, 0.25f), 0x55);
            int mid = withAlpha(mix(0xFF050608, palette.accentDark, 0.20f), 0x40);
            int bot = withAlpha(mix(0xFF06070A, palette.accentDark, 0.30f), 0xCC);
            return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{top, mid, bot});
        });
    }

    private static int mix(int a, int b, float ratio) {
        float inv = 1f - ratio;
        int r = Math.round(Color.red(a) * inv + Color.red(b) * ratio);
        int g = Math.round(Color.green(a) * inv + Color.green(b) * ratio);
        int bl = Math.round(Color.blue(a) * inv + Color.blue(b) * ratio);
        return Color.rgb(clampByte(r), clampByte(g), clampByte(bl));
    }

    private static int withAlpha(int color, int alpha) {
        return (alpha << 24) | (color & 0x00FFFFFF);
    }

    private static int clampByte(double v) {
        return Math.max(0, Math.min(255, (int) Math.round(v)));
    }

    private static double relativeLuminance(int color) {
        return (0.299 * Color.red(color) + 0.587 * Color.green(color) + 0.114 * Color.blue(color)) / 255.0;
    }
}
