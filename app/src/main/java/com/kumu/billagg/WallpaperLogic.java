package com.kumu.billagg;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;

/** v18 pure logic: home wallpaper modes, daily cache, sources. */
public final class WallpaperLogic {
    public static final String MODE_DAILY = "daily";
    public static final String MODE_CUSTOM = "custom";
    public static final String MODE_BUILTIN = "builtin";
    public static final int KEEP_CACHED = 5;
    public static final int MAX_WIDTH = 1080;

    private WallpaperLogic() {}

    public static String normalizeMode(String m) {
        if (MODE_CUSTOM.equals(m) || MODE_BUILTIN.equals(m)) return m;
        return MODE_DAILY;
    }

    public static String modeLabel(String m) {
        String n = normalizeMode(m);
        if (MODE_CUSTOM.equals(n)) return "自定义图片";
        if (MODE_BUILTIN.equals(n)) return "内置封面";
        return "每日随机";
    }

    public static String dateKey(long ts) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ts);
        return String.format(java.util.Locale.CHINA, "%04d%02d%02d",
                c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1,
                c.get(Calendar.DAY_OF_MONTH));
    }

    public static String seedForDate(String dateKey) {
        return "billagg-" + (dateKey == null ? "" : dateKey);
    }

    public static String cacheFileName(String dateKey, String suffix) {
        String s = suffix == null ? "" : suffix.replaceAll("[^A-Za-z0-9_-]", "");
        return "wallpaper-" + dateKey + (s.isEmpty() ? "" : "-" + s) + ".jpg";
    }

    public static boolean isWallpaperFile(String name) {
        return name != null && name.startsWith("wallpaper-") && name.endsWith(".jpg");
    }

    /** Daily mode fetches once per day; force (换一张) always fetches. */
    public static boolean shouldFetch(String mode, String cachedDate,
                                      String today, boolean force) {
        if (!MODE_DAILY.equals(normalizeMode(mode))) return false;
        if (force) return true;
        return cachedDate == null || !cachedDate.equals(today);
    }

    public static String bingApiUrl(int idx) {
        int i = Math.max(0, Math.min(7, idx));
        return "https://www.bing.com/HPImageArchive.aspx?format=js&idx="
                + i + "&n=1&mkt=zh-CN";
    }

    /** Extract "url" from Bing HPImageArchive JSON; shrink to 1080 wide. */
    public static String bingImageUrl(String json) {
        String url = jsonField(json, "url");
        if (url == null || url.isEmpty()) return null;
        url = url.replace("\\/", "/");
        if (url.startsWith("/")) url = "https://www.bing.com" + url;
        url = url.replace("1920x1080", "1080x720")
                 .replace("1920x1200", "1080x720")
                 .replace("1366x768", "1080x720");
        return url;
    }

    public static String bingCopyright(String json) {
        String c = jsonField(json, "copyright");
        return c == null ? "" : c;
    }

    static String jsonField(String json, String field) {
        if (json == null) return null;
        String needle = "\"" + field + "\"";
        int i = json.indexOf(needle);
        if (i < 0) return null;
        int colon = json.indexOf(':', i + needle.length());
        if (colon < 0) return null;
        int q1 = json.indexOf('"', colon);
        if (q1 < 0) return null;
        StringBuilder sb = new StringBuilder();
        for (int j = q1 + 1; j < json.length(); j++) {
            char ch = json.charAt(j);
            if (ch == '\\' && j + 1 < json.length()) {
                char n = json.charAt(++j);
                if (n == 'u' && j + 4 < json.length()) {
                    try {
                        sb.append((char) Integer.parseInt(json.substring(j + 1, j + 5), 16));
                        j += 4;
                    } catch (Exception e) { sb.append(n); }
                } else sb.append(n);
            } else if (ch == '"') {
                return sb.toString();
            } else sb.append(ch);
        }
        return null;
    }

    public static String picsumUrl(String seed) {
        String s = seed == null || seed.isEmpty() ? "billagg" : seed;
        return "https://picsum.photos/seed/" + s + "/1080/720";
    }

    /** Names to delete so only newest {@code keep} wallpaper files remain. */
    public static List<String> pruneList(List<String> names, int keep) {
        List<String> walls = new ArrayList<>();
        if (names != null) for (String n : names) if (isWallpaperFile(n)) walls.add(n);
        Collections.sort(walls, Collections.reverseOrder());
        List<String> out = new ArrayList<>();
        for (int i = Math.max(0, keep); i < walls.size(); i++) out.add(walls.get(i));
        return out;
    }

    public static int scaledHeight(int w, int h, int maxW) {
        if (w <= 0 || h <= 0) return 0;
        if (w <= maxW) return h;
        return Math.max(1, (int) Math.round(h * (double) maxW / w));
    }
}
