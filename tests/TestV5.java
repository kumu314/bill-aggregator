import com.kumu.billagg.ImportMergeLogic;
import com.kumu.billagg.MergeLogic;

import java.util.ArrayList;
import java.util.List;

/**
 * v5 tests (synthetic fixtures only): bill-file import backfills
 * 待填收款方 placeholders from balance-payment notifications.
 */
public class TestV5 {
    static int pass = 0, fail = 0;

    static void check(String name, boolean cond) {
        if (cond) { pass++; System.out.println("PASS " + name); }
        else { fail++; System.out.println("FAIL " + name); }
    }
    static void eq(String name, Object exp, Object act) {
        boolean ok = exp == null ? act == null : exp.equals(act);
        if (!ok) System.out.println("  expected=" + exp + " actual=" + act);
        check(name, ok);
    }

    static final long T = 1765000000000L; // arbitrary base time
    static final long MIN = 60_000L;

    static MergeLogic.Entry pending(String source, long cents, long ts) {
        String title = "微信".equals(source) ? "微信支付（待填收款方）" : "支付宝支出（待填收款方）";
        return new MergeLogic.Entry(source, cents, "支出", title, ts, "其他",
                "通知原文：已支付");
    }
    static MergeLogic.Entry csv(String source, long cents, String title, long ts, String cat) {
        return new MergeLogic.Entry(source, cents, "支出", title, ts, cat, "");
    }

    public static void main(String[] args) {
        // ---- 1) 待填 + CSV same amount 3 min apart => merged, one entry ----
        {
            List<MergeLogic.Entry> store = new ArrayList<>();
            store.add(pending("微信", 990, T));
            ImportMergeLogic.Result r = ImportMergeLogic.apply(store,
                    csv("微信", 990, "茶瀑布", T + 3 * MIN, "餐饮美食"));
            eq("merge: outcome", ImportMergeLogic.Outcome.MERGED_UPDATED, r.outcome);
            eq("merge: still one entry", 1, store.size());
            eq("merge: title backfilled", "茶瀑布", store.get(0).title);
            eq("merge: time = CSV exact time", T + 3 * MIN, store.get(0).ts);
            eq("merge: category from CSV mapped", "餐饮-饮品咖啡", store.get(0).category); // v7: 茶瀑布 is a tea-drink shop
            check("merge: original notification note kept",
                    store.get(0).note.contains("通知原文"));
            check("merge: backfill note appended",
                    store.get(0).note.contains("账单导入补全收款方"));
            check("merge: mergedEntry is the placeholder", r.mergedEntry == store.get(0));
        }

        // ---- 2) CSV row with no 待填 match => inserted ----
        {
            List<MergeLogic.Entry> store = new ArrayList<>();
            ImportMergeLogic.Result r = ImportMergeLogic.apply(store,
                    csv("支付宝", 681, "上海拉扎斯信息科技有限公司", T, "商户消费"));
            eq("insert: outcome", ImportMergeLogic.Outcome.INSERTED, r.outcome);
            eq("insert: one entry", 1, store.size());

            // unrelated pending (different amount) is not consumed
            List<MergeLogic.Entry> store2 = new ArrayList<>();
            store2.add(pending("支付宝", 1000, T));
            ImportMergeLogic.Result r2 = ImportMergeLogic.apply(store2,
                    csv("支付宝", 681, "某商户", T + MIN, ""));
            eq("insert: different amount not merged", ImportMergeLogic.Outcome.INSERTED, r2.outcome);
            eq("insert: pending untouched + new row", 2, store2.size());
            check("insert: pending still 待填", store2.get(0).payeeMissing());
        }

        // ---- 3) two 待填 same amount, two CSV rows => closest-time pairing ----
        {
            List<MergeLogic.Entry> store = new ArrayList<>();
            store.add(pending("微信", 1300, T));            // payment A at T
            store.add(pending("微信", 1300, T + 10 * MIN)); // payment B at T+10
            ImportMergeLogic.Result r1 = ImportMergeLogic.apply(store,
                    csv("微信", 1300, "商户甲", T + MIN, ""));
            ImportMergeLogic.Result r2 = ImportMergeLogic.apply(store,
                    csv("微信", 1300, "商户乙", T + 9 * MIN, ""));
            eq("pair: first merged", ImportMergeLogic.Outcome.MERGED_UPDATED, r1.outcome);
            eq("pair: second merged", ImportMergeLogic.Outcome.MERGED_UPDATED, r2.outcome);
            eq("pair: still two entries", 2, store.size());
            eq("pair: A got 商户甲 (closest)", "商户甲", store.get(0).title);
            eq("pair: B got 商户乙 (closest)", "商户乙", store.get(1).title);

            // reverse CSV order still pairs by closest time
            List<MergeLogic.Entry> s2 = new ArrayList<>();
            s2.add(pending("微信", 1300, T));
            s2.add(pending("微信", 1300, T + 10 * MIN));
            ImportMergeLogic.apply(s2, csv("微信", 1300, "商户乙", T + 9 * MIN, ""));
            ImportMergeLogic.apply(s2, csv("微信", 1300, "商户甲", T + MIN, ""));
            eq("pair-rev: A got 商户甲", "商户甲", s2.get(0).title);
            eq("pair-rev: B got 商户乙", "商户乙", s2.get(1).title);
            eq("pair-rev: still two entries", 2, s2.size());
        }

        // ---- 4) existing real-merchant entry: not merged, not duplicated ----
        {
            // bank 动账 already filled the merchant; CSV row a few minutes off
            List<MergeLogic.Entry> store = new ArrayList<>();
            store.add(new MergeLogic.Entry("支付宝", 681, "支出",
                    "上海拉扎斯信息科技有限公司", T, "餐饮", "银行卡动账"));
            store.add(pending("支付宝", 681, T + 2 * MIN)); // a second legit payment
            ImportMergeLogic.Result r = ImportMergeLogic.apply(store,
                    csv("支付宝", 681, "上海拉扎斯信息科技有限公司", T + 3 * MIN, "餐饮美食"));
            eq("real: CSV duplicate of known merchant", ImportMergeLogic.Outcome.DUPLICATE, r.outcome);
            eq("real: no new entry", 2, store.size());
            check("real: other pending NOT consumed", store.get(1).payeeMissing());

            // re-importing the same file after a merge is a duplicate
            List<MergeLogic.Entry> s2 = new ArrayList<>();
            s2.add(pending("微信", 990, T));
            ImportMergeLogic.apply(s2, csv("微信", 990, "茶瀑布", T + 3 * MIN, ""));
            ImportMergeLogic.Result again = ImportMergeLogic.apply(s2,
                    csv("微信", 990, "茶瀑布", T + 3 * MIN, ""));
            eq("real: re-import after merge = duplicate",
                    ImportMergeLogic.Outcome.DUPLICATE, again.outcome);
            eq("real: re-import adds nothing", 1, s2.size());
        }

        // ---- guards ----
        {
            // outside 15-min window: insert, pending untouched
            List<MergeLogic.Entry> store = new ArrayList<>();
            store.add(pending("微信", 990, T));
            ImportMergeLogic.Result r = ImportMergeLogic.apply(store,
                    csv("微信", 990, "茶瀑布", T + 16 * MIN, ""));
            eq("guard: >15min not merged", ImportMergeLogic.Outcome.INSERTED, r.outcome);
            check("guard: >15min pending untouched", store.get(0).payeeMissing());

            // exactly 15 min: merges
            List<MergeLogic.Entry> s15 = new ArrayList<>();
            s15.add(pending("微信", 990, T));
            eq("guard: exactly 15min merges", ImportMergeLogic.Outcome.MERGED_UPDATED,
                    ImportMergeLogic.apply(s15, csv("微信", 990, "茶瀑布", T + 15 * MIN, "")).outcome);

            // different source: no merge
            List<MergeLogic.Entry> sSrc = new ArrayList<>();
            sSrc.add(pending("支付宝", 990, T));
            eq("guard: cross-source not merged", ImportMergeLogic.Outcome.INSERTED,
                    ImportMergeLogic.apply(sSrc, csv("微信", 990, "茶瀑布", T + MIN, "")).outcome);

            // different direction: no merge
            List<MergeLogic.Entry> sDir = new ArrayList<>();
            MergeLogic.Entry inPending = pending("微信", 990, T);
            sDir.add(inPending);
            MergeLogic.Entry inCsv = csv("微信", 990, "茶瀑布", T + MIN, "");
            inCsv.direction = "收入";
            eq("guard: cross-direction not merged", ImportMergeLogic.Outcome.INSERTED,
                    ImportMergeLogic.apply(sDir, inCsv).outcome);

            // meal-card entries never participate
            List<MergeLogic.Entry> sCard = new ArrayList<>();
            sCard.add(new MergeLogic.Entry("饭卡", 1300, "支出",
                    "饭卡（待填收款方）", T, "餐饮", ""));
            eq("guard: meal-card pending not merged", ImportMergeLogic.Outcome.INSERTED,
                    ImportMergeLogic.apply(sCard, csv("饭卡", 1300, "第二餐厅", T + MIN, "")).outcome);

            // CSV row without a real merchant never merges
            List<MergeLogic.Entry> sNoTitle = new ArrayList<>();
            sNoTitle.add(pending("微信", 990, T));
            eq("guard: CSV 待填 title not merged", ImportMergeLogic.Outcome.INSERTED,
                    ImportMergeLogic.apply(sNoTitle,
                            csv("微信", 990, "微信支付（待填收款方）", T + MIN, "")).outcome);
            List<MergeLogic.Entry> sGeneric = new ArrayList<>();
            sGeneric.add(pending("微信", 990, T));
            eq("guard: CSV generic 账单导入 title not merged", ImportMergeLogic.Outcome.INSERTED,
                    ImportMergeLogic.apply(sGeneric,
                            csv("微信", 990, "账单导入", T + MIN, "")).outcome);
        }

        // ---- category guessing ----
        // v7: inference lands on 二级 categories (was one-level 餐饮/交通/购物)
        eq("cat: 餐饮美食->餐饮-正餐", "餐饮-正餐", ImportMergeLogic.guessCategory("某店", "餐饮美食"));
        eq("cat: 交通出行->交通-公交地铁", "交通-公交地铁", ImportMergeLogic.guessCategory("某出行", "交通出行"));
        eq("cat: 购物->购物-日用品", "购物-日用品", ImportMergeLogic.guessCategory("某店", "购物"));
        eq("cat: 商户消费 kept raw", "商户消费", ImportMergeLogic.guessCategory("某公司", "商户消费"));
        // v7: 话费充值缴费 is real spending -> 生活-话费流量 (counted),
        // still NEVER 充值 (which is excluded from stats)
        eq("cat: 话费充值 NOT mapped to 充值 (stats exclusion guard)",
                "生活-话费流量", ImportMergeLogic.guessCategory("中国移动", "充值缴费"));
        eq("cat: empty stays empty", "", ImportMergeLogic.guessCategory("某公司", ""));

        System.out.println("\nTestV5: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
