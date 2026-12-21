package com.kumu.billagg;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;

/**
 * Pure-Java merge rule for notification-sourced entries (v3).
 *
 * The same real transaction often arrives twice: e.g. Alipay says
 * "你有一笔6.81元的支出" (no payee) and the bank app's 动账通知 says
 * "…支出(消费支付宝-上海拉扎斯信息科技有限公司)6.81元" (with payee).
 * Those must become ONE entry carrying the merchant name.
 *
 * Rule: an incoming notification entry merges with an existing entry when
 *   same amount + same direction + time within 20 minutes
 *   + (same source OR one of them is 银行卡)
 *   + exactly one side has a 待填 placeholder title （待填收款方 for expense,
 *     待填付款方 for income — v7 income arrivals merge the same way)
 *     and the other a real merchant/payer name.
 * The placeholder entry is updated with the merchant info; if the existing
 * entry already has the merchant and the incoming one is 待填, insertion is skipped.
 *
 * Meal-card （饭卡） entries are never merge candidates, and meal-card imports
 * never go through this logic (two -13.00 meals on different days, or
 * -4.00/-10.00 in the same minute, must both survive via the normal dedup key).
 */
public class MergeLogic {

    public static final String SRC_CARD = "饭卡";
    public static final String SRC_BANK = "银行卡";
    public static final long MERGE_WINDOW_MS = 20L * 60 * 1000;
    /** v35: accessibility hits for the same payment arrive from many
     *  windows with different titles; cross-title dup window. */
    public static final long A11Y_DUP_WINDOW_MS = 10L * 60 * 1000;

    public enum Result { INSERTED, MERGED_UPDATED, SKIPPED_HAS_MERCHANT, DUPLICATE,
        /** v35: same amount/source/direction already recorded within
         *  the a11y window under another title; not inserted, the
         *  caller parks it as 疑似重复待确认 for the user. */
        SUSPECT_DUPLICATE }

    public static class Entry {
        public long id; // db id, 0 if not persisted / in tests
        public String source;
        public long amountCents;
        public String direction;
        public String title;
        public long ts;
        public String category;
        public String note;
        /** v35: "a11y" for accessibility-recognized entries, else "". */
        public String origin = "";

        public Entry() { }

        public Entry(String source, long amountCents, String direction, String title,
                     long ts, String category, String note) {
            this.source = source;
            this.amountCents = amountCents;
            this.direction = direction;
            this.title = title;
            this.ts = ts;
            this.category = category;
            this.note = note;
        }

        public boolean payeeMissing() {
            return title != null && title.contains("待填");
        }
    }

    public static String dedupKey(String source, long ts, long amountCents, String title) {
        long minute = ts / 60000L;
        String raw = source + "|" + minute + "|" + amountCents + "|" + (title == null ? "" : title.trim());
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] h = md.digest(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : h) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return raw;
        }
    }

    private static boolean sourceCompatible(Entry a, Entry b) {
        if (a.source == null || b.source == null) return false;
        return a.source.equals(b.source) || SRC_BANK.equals(a.source) || SRC_BANK.equals(b.source);
    }

    private static boolean isCandidate(Entry existing, Entry incoming) {
        if (existing == null || incoming == null) return false;
        if (SRC_CARD.equals(existing.source) || SRC_CARD.equals(incoming.source)) return false;
        if (existing.amountCents != incoming.amountCents) return false;
        if (existing.direction == null || !existing.direction.equals(incoming.direction)) return false;
        if (Math.abs(existing.ts - incoming.ts) > MERGE_WINDOW_MS) return false;
        return sourceCompatible(existing, incoming);
    }

    /**
     * Apply the merge rule against a store list (mutated in place).
     * The caller (DbHelper) mirrors the outcome into SQLite; tests use the list directly.
     * @return what happened; on MERGED_UPDATED the updated entry is the one already in the list.
     */
    public static Result apply(List<Entry> store, Entry incoming) {
        // exact duplicate (same dedup key) anywhere in the store
        String inKey = dedupKey(incoming.source, incoming.ts, incoming.amountCents, incoming.title);
        for (Entry e : store) {
            if (inKey.equals(dedupKey(e.source, e.ts, e.amountCents, e.title))) return Result.DUPLICATE;
        }
        for (Entry e : store) {
            if (!isCandidate(e, incoming)) continue;
            if (e.payeeMissing() && !incoming.payeeMissing()) {
                // upgrade the placeholder entry with the merchant info
                e.title = incoming.title;
                if (SRC_BANK.equals(e.source) && !SRC_BANK.equals(incoming.source)) e.source = incoming.source;
                // Specific category wins over generic; a generic incoming
                // category （其他支出/其他收入…) never overwrites a specific
                // placeholder category (e.g. 红包收入 stays 红包收入）.
                if (!CategoryLogic.isGeneric(incoming.category)) {
                    e.category = incoming.category;
                } else if (CategoryLogic.isGeneric(e.category)
                        && incoming.category != null && !incoming.category.isEmpty()) {
                    e.category = incoming.category;
                }
                e.note = mergeNote(e.note, incoming.note);
                e.ts = incoming.ts; // merchant-side time (e.g. bank text time) is the tx time
                return Result.MERGED_UPDATED;
            }
            if (!e.payeeMissing() && incoming.payeeMissing()) {
                // we already know the merchant; the placeholder adds nothing
                e.note = mergeNote(e.note, incoming.note);
                return Result.SKIPPED_HAS_MERCHANT;
            }
            // v35: an existing chrome/group title （服务通知/群名/加载中）
            // is a false merchant from an earlier window; a real
            // merchant arriving later upgrades it in place.
            if (!e.payeeMissing() && !incoming.payeeMissing()
                    && DupGuardLogic.badMerchantTitle(e.title)
                    && !DupGuardLogic.badMerchantTitle(incoming.title)) {
                e.title = incoming.title;
                if (!CategoryLogic.isGeneric(incoming.category)) {
                    e.category = incoming.category;
                }
                e.note = mergeNote(e.note, incoming.note);
                return Result.MERGED_UPDATED;
            }
            // v35 cross-title dedup: the same payment seen by the
            // accessibility service on several windows (success page,
            // official-account chat, group chat…) carries a different
            // guessed title each time, so title-bearing dedup keys
            // cannot stop it. One a11y entry per source+amount+
            // direction per 10 minutes; later hits are parked as
            // 疑似重复待确认 instead of inserted or silently dropped,
            // so a true second same-amount payment stays recoverable.
            if ("a11y".equals(incoming.origin)
                    && !e.payeeMissing() && !incoming.payeeMissing()
                    && Math.abs(e.ts - incoming.ts) <= A11Y_DUP_WINDOW_MS) {
                return Result.SUSPECT_DUPLICATE;
            }
            // both placeholder or both real merchant (non-a11y):
            // not a merge case, fall through and insert
        }
        store.add(incoming);
        return Result.INSERTED;
    }

    private static String mergeNote(String a, String b) {
        if (b == null || b.isEmpty()) return a == null ? "" : a;
        if (a == null || a.isEmpty()) return b;
        if (a.contains(b)) return a;
        return a + "；" + b;
    }
}
