package git.artdeell.nemesis.skins;

import android.graphics.Bitmap;

/** Validity probes and the slim-model detector for skin textures. */
public class SkinRenderer {

    /** @return true when the bitmap has the size of a Minecraft skin (64x64, 64x32 or a multiple of them) */
    public static boolean isValidSkin(Bitmap bitmap) {
        if (bitmap == null) return false;
        int width = bitmap.getWidth(), height = bitmap.getHeight();
        return width > 0 && width % 64 == 0 && (height == width || height == width / 2);
    }



    /** @return true when the texture uses the slim (Alex) arm model */
    public static boolean isSlim(Bitmap texture) {
        if (!isValidSkin(texture)) return false;
        int scale = texture.getWidth() / 64;
        return (texture.getPixel(54 * scale, 20 * scale) >>> 24) == 0;
    }

}
