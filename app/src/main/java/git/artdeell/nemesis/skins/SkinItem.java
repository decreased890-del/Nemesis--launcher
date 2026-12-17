package git.artdeell.nemesis.skins;

import java.io.File;

/** A skin shown by the skin library. */
public class SkinItem {
    public static final int SOURCE_SKINMC = 0;
    public static final int SOURCE_KLAUNCHER = 1;
    public static final int SOURCE_IMPORTED = 2;

    /** Short name of the library an item came from, shown on its card. */
    public String sourceName() {
        switch (source) {
            case SOURCE_KLAUNCHER: return "KLauncher";
            case SOURCE_SKINMC: return "SkinMC";
            default: return "Imported";
        }
    }

    public final String id;
    public final String name;
    /** Preview image url, null for imported files */
    public final String previewUrl;
    /** Web page of the item, null for imported files */
    public final String pageUrl;
    public final int source;
    /** Texture urls, tried in order until one of them holds a valid texture. Null for imported files. */
    public final String[] textureUrls;
    /** Texture of an imported item */
    public File localFile;
    /** Secondary line shown under the name */
    public String meta;
    /** Texture downloaded by the provider, null when it still has to be fetched */
    public byte[] textureBytes;
    /** Preview image downloaded by the provider, null when it still has to be fetched */
    public byte[] previewBytes;

    public SkinItem(String id, String name, String previewUrl, String pageUrl, int source,
                    String[] textureUrls) {
        this.id = id;
        this.name = name;
        this.previewUrl = previewUrl;
        this.pageUrl = pageUrl;
        this.source = source;
        this.textureUrls = textureUrls;
    }

    /** Tag used to cache the preview image */
    public String getCacheTag() {
        return "skin_" + source + "_" + id;
    }
}
