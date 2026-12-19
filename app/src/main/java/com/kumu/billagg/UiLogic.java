package com.kumu.billagg;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

/**
 * Pure-Java UI helper logic (v12): recently-used category ordering for
 * the fastest 记一笔 path, detail search matching, and pending-entry
 * （待填收款方/付款方） detection. No Android imports; JVM-tested in
 * tests/TestV12.java.
 */
public final class UiLogic {

    private UiLogic() { }

    public static final int RECENT_CATEGORY_LIMIT = 6;

    /**
     * Most-recently-used categories first: history is newest-first,
     * duplicates and categories not in {@code valid} are dropped,
     * result capped at {@code limit}.
     */
    public static List<String> recentCategories(List<String> historyNewestFirst,
                                                Collection<String> valid,
                                                int limit) {
        List<String> out = new ArrayList<>();
        if (historyNewestFirst == null || limit <= 0) return out;
        for (String c : historyNewestFirst) {
            if (c == null || c.trim().isEmpty()) continue;
            String cat = c.trim();
            if (valid != null && !valid.contains(cat)) continue;
            if (out.contains(cat)) continue;
            out.add(cat);
            if (out.size() >= limit) break;
        }
        return out;
    }

    /** New newest-first history with {@code category} moved to the front. */
    public static List<String> pushRecent(List<String> historyNewestFirst,
                                          String category, int cap) {
        List<String> out = new ArrayList<>();
        if (category != null && !category.trim().isEmpty()) out.add(category.trim());
        if (historyNewestFirst != null) {
            for (String c : historyNewestFirst) {
                if (c == null || c.trim().isEmpty()) continue;
                if (out.contains(c.trim())) continue;
                out.add(c.trim());
                if (out.size() >= cap) break;
            }
        }
        return out.size() > cap ? new ArrayList<>(out.subList(0, cap)) : out;
    }

    /** Serialize a recent-category history for SharedPreferences. */
    public static String joinRecent(List<String> history) {
        if (history == null) return "";
        StringBuilder sb = new StringBuilder();
        for (String c : history) {
            if (c == null || c.trim().isEmpty()) continue;
            if (sb.length() > 0) sb.append('\n');
            sb.append(c.trim());
        }
        return sb.toString();
    }

    public static List<String> splitRecent(String stored) {
        List<String> out = new ArrayList<>();
        if (stored == null || stored.trim().isEmpty()) return out;
        for (String line : stored.split("\n")) {
            if (!line.trim().isEmpty()) out.add(line.trim());
        }
        return out;
    }

    /** Placeholder entries waiting for a counterparty name. */
    public static boolean isPending(String title) {
        return title != null && title.contains("待填");
    }

    /**
     * Detail search: case-insensitive substring over title, category,
     * source and note. Empty query matches everything.
     */
    public static boolean matchesSearch(String title, String category,
                                        String source, String note, String query) {
        if (query == null || query.trim().isEmpty()) return true;
        String q = query.trim().toLowerCase(Locale.ROOT);
        return contains(title, q) || contains(category, q)
                || contains(source, q) || contains(note, q);
    }

    private static boolean contains(String s, String qLower) {
        return s != null && s.toLowerCase(Locale.ROOT).contains(qLower);
    }
}
