package com.kumu.billagg;

import java.util.List;

/**
 * Pure-Java payee-backfill rule for bill-file import (v5).
 *
 * Why: WeChat 零钱 / Alipay 余额 payments produce platform notifications with
 * amount+time but NO payee, and no bank 动账通知 arrives (the bank is not
 * involved). Those auto-record as 待填收款方 placeholders. The payee only
 * shows up later in the exported WeChat/Alipay bill file, so importing that
 * file must BACKFILL the placeholder instead of inserting a second entry.
 *
 * Rule: a CSV row with a real merchant/payer title first looks for an
 * existing 待填 placeholder （待填收款方 expense / 待填付款方 income, v7)
 * with same source + same amount + same direction + time within 15 minutes
 * of the CSV row time. The closest-in-time placeholder is updated
 * (title=merchant/payer, time=CSV exact time, category from CSV/guess,
 * note keeps the original notification text and appends
 * 账单导入补全收款方/付款方）. One CSV row consumes at most one placeholder.
 *
 * Guards:
 * - If an existing entry already has the same real merchant title (same
 *   source/amount/direction, within the window) the CSV row is that same
 *   transaction: DUPLICATE, and no placeholder is consumed.
 * - Entries with a real merchant are never merge targets.
 * - Meal-card （饭卡） entries never participate.
 * - A CSV row without a real merchant title （待填/empty/账单导入） never merges.
 */
public class ImportMergeLogic {

    public static final long WINDOW_MS = 15L * 60 * 1000;
    public static final String SRC_CARD = "饭卡";
    public static final String BACKFILL_NOTE = "账单导入补全收款方";
    public static final String BACKFILL_NOTE_IN = "账单导入补全付款方";

    public enum Outcome { MERGED_UPDATED, INSERTED, DUPLICATE }

    public static class Result {
        public final Outcome outcome;
        /** The merged placeholder entry (MERGED_UPDATED only), already mutated. */
        public final MergeLogic.Entry mergedEntry;

        Result(Outcome o, MergeLogic.Entry e) { outcome = o; mergedEntry = e; }
    }

    static boolean hasRealMerchant(String title) {
        if (title == null) return false;
        String t = title.trim();
        return !t.isEmpty() && !t.contains("待填") && !"账单导入".equals(t);
    }

    /**
     * Apply one imported CSV row against a store list (mutated in place:
     * merged placeholder is updated, inserted row is appended).
     * The caller (DbHelper) passes same-amount/direction/source candidates
     * around the row time and mirrors the outcome into SQLite; tests pass
     * the whole list directly.
     */
    public static Result apply(List<MergeLogic.Entry> store, MergeLogic.Entry csv) {
        // Exact duplicate (same dedup key) anywhere in the store.
        String csvKey = MergeLogic.dedupKey(csv.source, csv.ts, csv.amountCents, csv.title);
        for (MergeLogic.Entry e : store) {
            if (csvKey.equals(MergeLogic.dedupKey(e.source, e.ts, e.amountCents, e.title))) {
                return new Result(Outcome.DUPLICATE, null);
            }
        }

        if (hasRealMerchant(csv.title) && !SRC_CARD.equals(csv.source)) {
            // Already-known merchant entry for this same transaction (e.g.
            // bank 动账 already filled it, CSV time a few minutes off):
            // duplicate — do not consume a placeholder, do not insert.
            for (MergeLogic.Entry e : store) {
                if (sameTxShape(e, csv) && hasRealMerchant(e.title)
                        && e.title.trim().equals(csv.title.trim())) {
                    return new Result(Outcome.DUPLICATE, null);
                }
            }
            // Closest-in-time 待填 placeholder with same source/amount/direction.
            MergeLogic.Entry best = null;
            long bestDiff = Long.MAX_VALUE;
            for (MergeLogic.Entry e : store) {
                if (!e.payeeMissing()) continue;
                if (!sameTxShape(e, csv)) continue;
                long diff = Math.abs(e.ts - csv.ts);
                if (diff < bestDiff || (diff == bestDiff && best != null && e.ts < best.ts)) {
                    best = e;
                    bestDiff = diff;
                }
            }
            if (best != null) {
                best.title = csv.title;
                best.ts = csv.ts; // CSV time is the exact transaction time
                String cat = guessCategory(csv.title, csv.category, csv.direction, csv.ts);
                // specific CSV category wins; generic/empty keeps the
                // placeholder's category (e.g. 红包收入 from the notification)
                if (!CategoryLogic.isGeneric(cat)) best.category = cat;
                else if (CategoryLogic.isGeneric(best.category)
                        && cat != null && !cat.isEmpty()) best.category = cat;
                best.note = appendNote(best.note,
                        "收入".equals(csv.direction) ? BACKFILL_NOTE_IN : BACKFILL_NOTE);
                return new Result(Outcome.MERGED_UPDATED, best);
            }
        }

        store.add(csv);
        return new Result(Outcome.INSERTED, null);
    }

    private static boolean sameTxShape(MergeLogic.Entry e, MergeLogic.Entry csv) {
        if (e == null || csv == null) return false;
        if (SRC_CARD.equals(e.source) || SRC_CARD.equals(csv.source)) return false;
        if (e.source == null || !e.source.equals(csv.source)) return false;
        if (e.amountCents != csv.amountCents) return false;
        if (e.direction == null || !e.direction.equals(csv.direction)) return false;
        return Math.abs(e.ts - csv.ts) <= WINDOW_MS;
    }

    static String appendNote(String note, String add) {
        if (note == null || note.isEmpty()) return add;
        if (note.contains(add)) return note;
        return note + "；" + add;
    }

    /**
     * Category for an imported row (v7 two-level): keyword inference over
     * CSV category + title to a 二级 category （餐饮美食->餐饮-正餐，
     * 交通出行->交通-公交地铁， 话费/充值缴费->生活-话费流量 — never 充值，
     * which is excluded from 收支 stats); legacy/unknown raw CSV categories
     * are kept as-is; empty stays empty. Direction-aware: income rows map
     * to 红包收入/转账收入/退款返现 etc.
     */
    public static String guessCategory(String title, String csvCategory, String direction) {
        return CategoryLogic.guessFromBill(title, csvCategory, "收入".equals(direction));
    }

    /** v14: canteen/restaurant rows get a meal by the row's exact time. */
    public static String guessCategory(String title, String csvCategory,
                                       String direction, long ts) {
        return CategoryLogic.guessFromBillAt(title, csvCategory,
                "收入".equals(direction), ts);
    }

    /** Expense-direction convenience kept for older callers/tests. */
    public static String guessCategory(String title, String csvCategory) {
        return guessCategory(title, csvCategory, "支出");
    }

}
