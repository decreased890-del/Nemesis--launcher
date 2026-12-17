package git.artdeell.nemesis.skins;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Community skins listed on skinmc.net.
 *
 * <p>The listing page is a plain html grid. Every card links to the page of a skin and shows its
 * render; the actual texture comes from the render api, which hands out the real 64x64 skin:
 * {@code /api/v1/renders/skins/<uuid>/skin}.</p>
 *
 * <p>The site throttles clients it does not like with a 503 "This page is busy" body instead of
 * an error code it explains, so every good listing is kept on disk. When the site refuses a page,
 * the last listing that was read is served instead of failing the whole grid.</p>
 */
public class SkinMcProvider implements SkinProvider {
    public static final String BASE = "https://skinmc.net";
    /** Pages tried when the listing throttles the client */
    private static final int MAX_ATTEMPTS = 3;
    /** The last good listing, per sort order */
    private static File cacheDir() {
        return new File(git.artdeell.nemesis.Tools.DIR_CACHE, "skinmc");
    }

    private static final Pattern SKIN_LINK = Pattern.compile(
            "href=\"(?:https?://(?:www\\.)?skinmc\\.net)?(?:/[a-z]{2})?/skins/([0-9a-fA-F-]{36})\"");
    /** The render that belongs to a card: it sits right next to the link of the same skin */
    private static final Pattern RENDER = Pattern.compile(
            "renders/skins/([0-9a-fA-F-]{36})/(?:full|skin)");

    @Override
    public List<SkinItem> load(int page, String query, int sort) throws IOException {
        StringBuilder url = new StringBuilder(BASE).append("/skins?page=").append(Math.max(1, page));
        if (sort == SORT_LATEST) url.append("&latest=1");
        else if (sort == SORT_POPULAR) url.append("&profiles=1");
        if (query != null && !query.trim().isEmpty()) {
            url.append("&search=").append(URLEncoder.encode(query.trim(), "UTF-8"));
        }
        File cache = cacheFile(page, sort, query);
        String html = readCache(cache);
        if (html != null && !isListing(html)) html = null;
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            if (attempt > 0) {
                try {
                    Thread.sleep(600L * attempt);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            String body = SkinHttp.getString(url.toString());
            if (isListing(body)) {
                html = body;
                writeCache(cache, body);
                break;
            }
        }
        if (html == null) throw new IOException("skinmc.net did not return a listing");
        List<SkinItem> items = parse(html);
        // Do not download every full-size skin sheet while loading the listing. That used to
        // serialize up to twelve image requests before returning a single row to the UI, which
        // made the library appear empty on slow/mobile connections. The selected item's texture
        // is fetched lazily when its preview is opened.
        return items;
    }

    /** @return true when the body is a listing page and not the "this page is busy" throttling page */
    static boolean isListing(String body) {
        return body != null && body.length() > 20000 && body.contains("/skins/");
    }

    private static File cacheFile(int page, int sort, String query) {
        String name = "page" + page + "_sort" + sort;
        if (query != null && !query.trim().isEmpty()) {
            name += "_" + Integer.toHexString(query.trim().toLowerCase().hashCode());
        }
        return new File(cacheDir(), name + ".html");
    }

    /** @return the cached listing, or null when this page was never read successfully */
    private static String readCache(File file) {
        if (!file.canRead()) return null;
        try (RandomAccessFile access = new RandomAccessFile(file, "r")) {
            byte[] bytes = new byte[(int) Math.min(Integer.MAX_VALUE, access.length())];
            access.readFully(bytes);
            return new String(bytes, "UTF-8");
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static void writeCache(File file, String body) {
        try {
            File directory = file.getParentFile();
            if (directory != null && !directory.exists()) //noinspection ResultOfMethodCallIgnored
                directory.mkdirs();
            try (FileOutputStream outputStream = new FileOutputStream(file)) {
                outputStream.write(body.getBytes("UTF-8"));
            }
        } catch (IOException | RuntimeException e) {
            // a cache that cannot be written only means the next throttling is visible
        }
    }

    /**
     * Reads the skin cards of a listing page. Every card links to its skin page and shows the render
     * of that skin; the tag cloud of the page shows renders too, so a link only counts as a card
     * when the render of the same skin sits right next to it.
     */
    public static List<SkinItem> parse(String html) {
        Map<String, Integer> firstAt = new LinkedHashMap<>();
        Matcher matcher = SKIN_LINK.matcher(html);
        while (matcher.find()) {
            String id = matcher.group(1).toLowerCase();
            if (!firstAt.containsKey(id)) firstAt.put(id, matcher.start());
        }
        List<SkinItem> items = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : firstAt.entrySet()) {
            String id = entry.getKey();
            int start = entry.getValue();
            // The card is the link plus the image it wraps; both are within a couple of hundred chars.
            int windowStart = Math.max(0, start - 700);
            int windowEnd = Math.min(html.length(), start + 1500);
            String window = html.substring(windowStart, windowEnd);
            if (!hasRender(window, id)) continue;
            String name = findName(window);
            SkinItem item = new SkinItem(id, name, BASE + "/api/v1/renders/skins/" + id + "/full",
                    BASE + "/skins/" + id, SkinItem.SOURCE_SKINMC,
                    new String[]{
                            BASE + "/api/v1/renders/skins/" + id + "/skin",
                            BASE + "/api/v1/renders/skins/" + id + "/full",
                    });
            items.add(item);
        }
        return items;
    }

    /** @return true when a render of this very skin is part of the card */
    private static boolean hasRender(String window, String id) {
        Matcher render = RENDER.matcher(window);
        while (render.find()) {
            if (render.group(1).equalsIgnoreCase(id)) return true;
        }
        return false;
    }

    /**
     * The name of a card is the alternative text or the caption of its render. The card of a skin
     * does not always carry one, so the owner name of the render is used when it does.
     */
    private static String findName(String window) {
        Matcher alt = Pattern.compile("alt=\"([^\"<>]{2,40})\"").matcher(window);
        while (alt.find()) {
            String text = clean(alt.group(1));
            if (isName(text)) return text;
        }
        Matcher caption = Pattern.compile(">([^<>]{2,40})</(?:span|h[1-6]|div)>").matcher(window);
        while (caption.find()) {
            String text = clean(caption.group(1));
            if (isName(text)) return text;
        }
        return null;
    }

    private static boolean isName(String text) {
        if (text == null || text.isEmpty()) return false;
        if ("minecraft skin".equalsIgnoreCase(text) || "skin".equalsIgnoreCase(text)) return false;
        if (text.startsWith("http") || text.contains("/") || text.contains("{") || text.contains("=")) return false;
        // "565 profiles" and similar counters are not names
        if (text.matches("^[\\d.,]+\\s*\\w*$")) return false;
        return true;
    }

    private static String clean(String text) {
        return text.replaceAll("<[^>]*>", " ")
                .replace("&amp;", "&")
                .replace("&quot;", "\"")
                .replace("&#039;", "'")
                .replace("&nbsp;", " ")
                .trim();
    }
}
