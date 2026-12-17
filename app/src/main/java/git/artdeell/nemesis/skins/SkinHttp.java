package git.artdeell.nemesis.skins;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Small http helper for the skin library sources. */
public class SkinHttp {
    private static final String USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36";
    private static final int TIMEOUT_MS = 15000;
    private static final int MAX_REDIRECTS = 5;

    /**
     * Header set of a browser opening a page. The skin and wallpaper libraries sit behind bot
     * protection that looks at more than the user agent: a request for an html listing that
     * announces {@code Accept: image/...} reads as a scraper and is answered with a challenge
     * page, which parses to nothing. Pages and images therefore introduce themselves differently.
     */
    private static final String ACCEPT_DOCUMENT =
            "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8";
    private static final String ACCEPT_IMAGE =
            "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8";

    /** Status line of the last response this thread read, -1 when no server was reached. */
    private static final ThreadLocal<int[]> LAST_STATUS = ThreadLocal.withInitial(() -> new int[]{-1});

    /**
     * Status code of the last request made on this thread, or -1 when the connection itself
     * failed (no dns, no route, timeout). Used to tell the user why a library did not load.
     */
    public static int lastStatus() {
        return LAST_STATUS.get()[0];
    }

    /** Forgets the last status, so a new request cannot be reported with the previous one's code. */
    public static void resetStatus() {
        LAST_STATUS.get()[0] = -1;
    }

    /** @return the response body as text, or null when the server did not answer with a success code */
    public static String getString(String url) throws IOException {
        byte[] body = getBytes(url, USER_AGENT, true);
        return body == null ? null : new String(body, "UTF-8");
    }

    /** @return the response body as text, asked with the given user agent */
    public static String getString(String url, String userAgent) throws IOException {
        byte[] body = getBytes(url, userAgent, true);
        return body == null ? null : new String(body, "UTF-8");
    }

    /**
     * Downloads an image used only as a preview, without any validation.
     * @return the bytes of the image, or null when the url did not answer with an image
     */
    public static byte[] getImage(String url) {
        if (url == null) return null;
        try {
            byte[] bytes = getBytes(url);
            if (bytes == null || bytes.length < 64) return null;
            boolean png = bytes[0] == (byte) 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G';
            boolean webp = bytes.length > 12 && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F'
                    && bytes[3] == 'F' && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P';
            boolean jpeg = bytes[0] == (byte) 0xFF && bytes[1] == (byte) 0xD8;
            return png || webp || jpeg || bytes[0] == 'G' ? bytes : null;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** @return the response body, or null when the server did not answer with a success code */
    public static byte[] getBytes(String url) throws IOException {
        return getBytes(url, USER_AGENT, false);
    }

    /** @return the response body asked with the given user agent, or null on a non-success code */
    public static byte[] getBytes(String url, String userAgent) throws IOException {
        return getBytes(url, userAgent, false);
    }

    private static byte[] getBytes(String url, String userAgent, boolean document) throws IOException {
        String current = url;
        resetStatus();
        for (int redirect = 0; redirect <= MAX_REDIRECTS; redirect++) {
            HttpURLConnection connection = (HttpURLConnection) new URL(current).openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setRequestProperty("User-Agent", userAgent == null ? USER_AGENT : userAgent);
            String referer = refererFor(current);
            if (referer != null) connection.setRequestProperty("Referer", referer);
            connection.setRequestProperty("Accept", document ? ACCEPT_DOCUMENT : ACCEPT_IMAGE);
            connection.setRequestProperty("Accept-Language", "en-US,en;q=0.9");
            // The fetch metadata a real browser sends; without it a document request is graded
            // as automated even when its user agent says otherwise.
            connection.setRequestProperty("Sec-Fetch-Dest", document ? "document" : "image");
            connection.setRequestProperty("Sec-Fetch-Mode", document ? "navigate" : "no-cors");
            connection.setRequestProperty("Sec-Fetch-Site", "none");
            if (document) {
                connection.setRequestProperty("Sec-Fetch-User", "?1");
                connection.setRequestProperty("Upgrade-Insecure-Requests", "1");
            }
            int code;
            try {
                code = connection.getResponseCode();
            } catch (IOException e) {
                LAST_STATUS.get()[0] = -1;
                connection.disconnect();
                throw e;
            }
            LAST_STATUS.get()[0] = code;
            if (code == HttpURLConnection.HTTP_MOVED_PERM || code == HttpURLConnection.HTTP_MOVED_TEMP
                    || code == HttpURLConnection.HTTP_SEE_OTHER || code == 307 || code == 308) {
                String location = connection.getHeaderField("Location");
                connection.disconnect();
                if (location == null) return null;
                current = new URL(new URL(current), location).toString();
                continue;
            }
            if (code < 200 || code >= 300) {
                connection.disconnect();
                return null;
            }
            try (InputStream inputStream = connection.getInputStream()) {
                ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                byte[] chunk = new byte[8192];
                int read;
                while ((read = inputStream.read(chunk)) != -1) buffer.write(chunk, 0, read);
                return buffer.toByteArray();
            } finally {
                connection.disconnect();
            }
        }
        return null;
    }

    /** Longest side of a texture the library will load, in pixels. */
    private static final int MAX_TEXTURE_SIZE = 4096;
    /**
     * Longest side accepted when the caller asked for "any decodable image" (strict == false).
     * BitmapFactory is queried bounds-only first, and the full decode happens only on the frame
     * the caller keeps.
     */
    private static final int MAX_LOOSE_TEXTURE_SIZE = 8192;
    /** Hotlink-protected CDNs: they answer 403/503 to clients that send no Referer. */
    private static String refererFor(String url) {
        if (url == null) return null;
        if (url.contains("klauncher.gg")) return "https://klauncher.gg/";
        if (url.contains("namemc.com")) return "https://namemc.com/";
        if (url.contains("skinmc.net")) return "https://skinmc.net/";
        return null;
    }

    /**
     * Downloads the first url that holds a texture of the wanted kind.
     * @return the png bytes, or null when none of the urls could be used
     */
    public static byte[] getTexture(String[] urls) {
        return getTexture(urls, true);
    }

    /**
     * Downloads the first url that yields an image. With {@code strict} the skin-shape rules
     * still apply; without it any decodable image is accepted, which is what the previews want:
     * a card with the wrong-looking texture is more useful than an empty slot.
     */
    public static byte[] getTexture(String[] urls, boolean strict) {
        if (urls == null) return null;
        for (String url : urls) {
            try {
                byte[] bytes = getBytes(url);
                if (bytes == null || bytes.length < 64) continue;
                // The library re-serves some of its images as webp even under a .png name, so
                // validity is judged by decoding, not by the file signature.
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) continue;
                int maxSide = strict ? MAX_TEXTURE_SIZE : MAX_LOOSE_TEXTURE_SIZE;
                if (bounds.outWidth > maxSide || bounds.outHeight > maxSide) continue;
                if (strict) {
                    Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                    if (bitmap == null) continue;
                    boolean valid = SkinRenderer.isValidSkin(bitmap);
                    bitmap.recycle();
                    if (!valid) continue;
                }
                return bytes;
            } catch (IOException | RuntimeException e) {
                // try the next url
            }
        }
        return null;
    }
}
