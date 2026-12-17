package git.artdeell.nemesis.skins;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

/**
 * Decodes a downloaded skin texture into the frames the preview shows.
 *
 * <p>A skin is one image: 64x64 for a modern skin, 64x32 for the old layout. It is never a stack
 * of frames, so the whole file is the single frame and nothing is cut apart.</p>
 */
public class SkinTexture {
    /** Longest side of a texture the library accepts. Keeps a broken url out of memory. */
    private static final int MAX_TEXTURE_SIZE = 4096;

    /** A decoded texture: a single frame for a skin. */
    public static class Frames {
        /** Frame size in pixels */
        public final int width, height;
        /** Frames in playback order */
        public final Bitmap[] bitmaps;
        /** Playback speed of the source, in milliseconds per frame */
        public final int frameMillis;
        /** True when the source is a sprite sheet, i.e. the texture is animated */
        public final boolean animated;

        Frames(int width, int height, Bitmap[] bitmaps, int frameMillis, boolean animated) {
            this.width = width;
            this.height = height;
            this.bitmaps = bitmaps;
            this.frameMillis = frameMillis;
            this.animated = animated;
        }

        /** The flat texture of the first frame */
        public Bitmap first() {
            return bitmaps.length == 0 ? null : bitmaps[0];
        }
    }

    /** @return the frames of the texture, or null when the file is not a skin texture at all */
    public static Frames decode(byte[] bytes) {
        if (bytes == null || bytes.length == 0) return null;
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
        if (bounds.outWidth > MAX_TEXTURE_SIZE || bounds.outHeight > MAX_TEXTURE_SIZE) return null;
        if (bounds.outWidth % 64 != 0 || bounds.outHeight % 32 != 0) return null;
        // A skin is 64x64 for a modern skin, 64x32 for the old layout. Anything else is not a skin.
        int frameWidth = bounds.outWidth;
        int frameHeight = bounds.outHeight;
        if (frameHeight != frameWidth && frameHeight != frameWidth / 2) return null;
        Bitmap single;
        try {
            single = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
        } catch (RuntimeException | OutOfMemoryError e) {
            return null;
        }
        if (single == null) return null;
        return new Frames(single.getWidth(), single.getHeight(), new Bitmap[]{single}, 0, false);
    }

    /**
     * Like {@link #decode(byte[])}, but any decodable image is accepted and shown as a single
     * still frame. Used for previews, where an imperfect image beats an empty slot. Returns null
     * when the bytes are not an image at all.
     */
    public static Frames decodeLoose(byte[] bytes) {
        Frames strict = decode(bytes);
        if (strict != null) return strict;
        if (bytes == null || bytes.length == 0) return null;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
            if (bounds.outWidth > MAX_TEXTURE_SIZE || bounds.outHeight > MAX_TEXTURE_SIZE) return null;
            // Keep the whole image cheap to hold: subsample until the longest side is sane.
            int longest = Math.max(bounds.outWidth, bounds.outHeight);
            int sample = 1;
            while (longest / (sample * 2) >= 640) sample *= 2;
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sample;
            Bitmap single = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
            if (single == null) return null;
            return new Frames(single.getWidth(), single.getHeight(), new Bitmap[]{single}, 0, false);
        } catch (RuntimeException | OutOfMemoryError e) {
            return null;
        }
    }
}
