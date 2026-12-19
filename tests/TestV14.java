import com.kumu.billagg.AccessibilityPayParser;
import com.kumu.billagg.CardParser;
import com.kumu.billagg.CategoryLogic;
import com.kumu.billagg.ImportMergeLogic;
import com.kumu.billagg.MealInference;
import com.kumu.billagg.MergeLogic;
import com.kumu.billagg.NotifParser;
import com.kumu.billagg.StatsLogic;
import com.kumu.billagg.UiLogic;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * v14 tests: meal inference by payment time.
 * Windows (left-inclusive): 05:00-10:30 早餐， 10:30-14:30 午餐，
 * 14:30-17:00 下午茶， 17:00-21:30 晚餐， 21:30-次日05:00 夜宵.
 * Keyword categories （外卖/饮品/超市/水果） win; recharge never a meal;
 * stock migration only touches 饭卡支出 still on 餐饮-正餐/餐饮.
 */
public class TestV14 {
    static int pass = 0, fail = 0;

    static void check(String name, boolean cond) {
        if (cond) { pass++; System.out.println("PASS " + name); }
        else { fail++; System.out.println("FAIL " + name); }
    }

    static void eq(String name, String want, String got) {
        check(name + " [" + want + "=" + got + "]",
                want == null ? got == null : want.equals(got));
    }

    /** Local-time ts on 2026-12-18 at h:m. */
    static long ts(int h, int m) {
        Calendar c = Calendar.getInstance();
        c.set(2026, Calendar.DECEMBER, 18, h, m, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    public static void main(String[] args) {
        // ---- window boundaries (含左不含右） ----
        eq("04:59 夜宵", "夜宵", MealInference.mealNameForTs(ts(4, 59)));
        eq("05:00 早餐", "早餐", MealInference.mealNameForTs(ts(5, 0)));
        eq("10:29 早餐", "早餐", MealInference.mealNameForTs(ts(10, 29)));
        eq("10:30 午餐", "午餐", MealInference.mealNameForTs(ts(10, 30)));
        eq("14:29 午餐", "午餐", MealInference.mealNameForTs(ts(14, 29)));
        eq("14:30 下午茶", "下午茶", MealInference.mealNameForTs(ts(14, 30)));
        eq("16:59 下午茶", "下午茶", MealInference.mealNameForTs(ts(16, 59)));
        eq("17:00 晚餐", "晚餐", MealInference.mealNameForTs(ts(17, 0)));
        eq("21:29 晚餐", "晚餐", MealInference.mealNameForTs(ts(21, 29)));
        eq("21:30 夜宵", "夜宵", MealInference.mealNameForTs(ts(21, 30)));
        eq("00:00 夜宵", "夜宵", MealInference.mealNameForTs(ts(0, 0)));
        eq("23:59 夜宵", "夜宵", MealInference.mealNameForTs(ts(23, 59)));
        eq("categoryForTs 午餐", "餐饮-午餐", MealInference.categoryForTs(ts(12, 0)));
        eq("minute-of-day 300 早餐", "早餐", MealInference.mealNameForMinuteOfDay(300));
        eq("minute-of-day wraps 1440", "夜宵", MealInference.mealNameForMinuteOfDay(1440));

        // ---- taxonomy / picker / icons ----
        List<String> exp = CategoryLogic.expenseCategories();
        for (String meal : MealInference.MEALS) {
            check("picker has 餐饮-" + meal, exp.contains("餐饮-" + meal));
            check("valid expense 餐饮-" + meal,
                    CategoryLogic.isValidForDirection("餐饮-" + meal, false));
            check("isMealCategory 餐饮-" + meal,
                    MealInference.isMealCategory("餐饮-" + meal));
        }
        check("正餐 retained", exp.contains("餐饮-正餐"));
        check("外卖 retained", exp.contains("餐饮-外卖"));
        check("饮品咖啡 retained", exp.contains("餐饮-饮品咖啡"));
        check("meal not valid income",
                !CategoryLogic.isValidForDirection("餐饮-午餐", true));
        check("正餐 is not meal category", !MealInference.isMealCategory("餐饮-正餐"));
        eq("icon 早餐", "早", CategoryLogic.iconChar("餐饮-早餐"));
        eq("icon 午餐", "午", CategoryLogic.iconChar("餐饮-午餐"));
        eq("icon 下午茶", "茶", CategoryLogic.iconChar("餐饮-下午茶"));
        eq("icon 晚餐", "晚", CategoryLogic.iconChar("餐饮-晚餐"));
        eq("icon 夜宵", "夜", CategoryLogic.iconChar("餐饮-夜宵"));
        eq("topLevel 午餐=餐饮", "餐饮", CategoryLogic.topLevel("餐饮-午餐"));

        // ---- refine: only generic 正餐 becomes a meal ----
        eq("refine 正餐->午餐", "餐饮-午餐",
                MealInference.refineGuessedCategory("餐饮-正餐", ts(12, 0)));
        eq("refine 外卖 stays", "餐饮-外卖",
                MealInference.refineGuessedCategory("餐饮-外卖", ts(12, 0)));
        eq("refine 饮品 stays", "餐饮-饮品咖啡",
                MealInference.refineGuessedCategory("餐饮-饮品咖啡", ts(15, 0)));
        eq("refine 充值 stays", "充值",
                MealInference.refineGuessedCategory("充值", ts(12, 0)));

        // ---- campus-card category ----
        eq("card 食堂 12:00 午餐", "餐饮-午餐", MealInference.cardCategory(
                "第二餐厅一楼-扫码支付 二维码支付", false, ts(12, 0), true));
        eq("card 食堂 07:30 早餐", "餐饮-早餐", MealInference.cardCategory(
                "第一食堂-扫码支付", false, ts(7, 30), true));
        eq("card 食堂 19:19 晚餐", "餐饮-晚餐", MealInference.cardCategory(
                "第二餐厅一楼-扫码支付 二维码支付", false, ts(19, 19), true));
        eq("card 食堂 22:10 夜宵", "餐饮-夜宵", MealInference.cardCategory(
                "夜宵档口食堂", false, ts(22, 10), true));
        eq("card 充值 never meal", "充值", MealInference.cardCategory(
                "微信支付转账 充值", true, ts(12, 0), true));
        eq("card 充值 expense-side stays 充值", "充值", MealInference.cardCategory(
                "校园卡充值", false, ts(12, 0), true));
        eq("card 饮品 keyword wins at tea time", "餐饮-饮品咖啡",
                MealInference.cardCategory("蜜雪冰城奶茶", false, ts(15, 0), true));
        eq("card 超市 keyword wins", "购物-日用品", MealInference.cardCategory(
                "校园超市", false, ts(12, 0), true));
        eq("card 水果 keyword wins", "零食饮品-水果", MealInference.cardCategory(
                "水果店", false, ts(12, 0), true));
        eq("card 外卖 wins", "餐饮-外卖", MealInference.cardCategory(
                "美团外卖", false, ts(12, 0), true));
        eq("card unknown 扫码支付 default meal", "餐饮-晚餐",
                MealInference.cardCategory("某某档口 扫码支付", false, ts(18, 30), true));
        eq("card unknown merchant stays 其他支出", "其他支出",
                MealInference.cardCategory("某某服务", false, ts(12, 0), true));
        eq("card unconfirmed time stays 正餐", "餐饮-正餐",
                MealInference.cardCategory("第二餐厅一楼-扫码支付", false, ts(12, 0), false));
        eq("card income transfer", "转账收款", MealInference.cardCategory(
                "微信支付转账", true, ts(12, 0), true));

        // CardParser.normalize end-to-end (real bill-list shape)
        long now = ts(20, 0);
        CardParser.Entry lunch = CardParser.normalize(
                "第二餐厅一楼-扫码支付", "-12.00", "二维码支付", "今天 12:05", "", now);
        check("normalize lunch entry", lunch != null);
        if (lunch != null) eq("normalize lunch category", "餐饮-午餐", lunch.category);
        CardParser.Entry recharge = CardParser.normalize(
                "微信支付转账", "+100.00", "充值", "今天 12:00", "", now);
        check("normalize recharge entry", recharge != null);
        if (recharge != null) eq("normalize recharge category", "充值", recharge.category);

        // ---- WeChat/Alipay/accessibility/import paths ----
        eq("guessAt 食堂 08:00 早餐", "餐饮-早餐",
                CategoryLogic.guessAt("第一食堂", false, ts(8, 0)));
        eq("guessAt 餐厅 18:00 晚餐", "餐饮-晚餐",
                CategoryLogic.guessAt("某餐厅", false, ts(18, 0)));
        eq("guessAt 外卖 priority at lunch", "餐饮-外卖",
                CategoryLogic.guessAt("美团外卖", false, ts(12, 0)));
        eq("guessAt 奶茶 priority", "餐饮-饮品咖啡",
                CategoryLogic.guessAt("蜜雪冰城奶茶", false, ts(15, 30)));
        eq("guessAt income untouched", "红包",
                CategoryLogic.guessAt("微信红包", true, ts(12, 0)));
        eq("guess (no time) still 正餐", "餐饮-正餐",
                CategoryLogic.guess("第二餐厅一楼-扫码支付", false));
        eq("notif guessCategory ts meal", "餐饮-午餐",
                NotifParser.guessCategory("第二餐厅一楼", false, ts(11, 45)));
        eq("import guessCategory ts meal", "餐饮-晚餐",
                ImportMergeLogic.guessCategory("某餐厅", "餐饮美食", "支出", ts(18, 20)));
        eq("import guessCategory no-ts unchanged", "餐饮-正餐",
                ImportMergeLogic.guessCategory("某店", "餐饮美食"));
        eq("accessibility history wins over meal", "餐饮-聚餐请客",
                AccessibilityPayParser.chooseCategory("某餐厅", false, "餐饮-聚餐请客", ts(12, 0)));
        eq("accessibility meal inference", "餐饮-早餐",
                AccessibilityPayParser.chooseCategory("第一食堂", false, null, ts(7, 0)));

        // ---- stock migration predicate ----
        check("migrate 饭卡支出正餐", MealInference.shouldMigrate("饭卡", "支出", "餐饮-正餐"));
        check("migrate 饭卡支出旧餐饮", MealInference.shouldMigrate("饭卡", "支出", "餐饮"));
        check("no migrate 微信正餐", !MealInference.shouldMigrate("微信", "支出", "餐饮-正餐"));
        check("no migrate 饭卡收入", !MealInference.shouldMigrate("饭卡", "收入", "餐饮-正餐"));
        check("no migrate manual 外卖", !MealInference.shouldMigrate("饭卡", "支出", "餐饮-外卖"));
        check("no migrate manual 饮品", !MealInference.shouldMigrate("饭卡", "支出", "餐饮-饮品咖啡"));
        check("no migrate 充值", !MealInference.shouldMigrate("饭卡", "收入", "充值"));
        check("no migrate 购物", !MealInference.shouldMigrate("饭卡", "支出", "购物-日用品"));
        check("no migrate null category", !MealInference.shouldMigrate("饭卡", "支出", null));
        eq("migratedCategory lunch", "餐饮-午餐",
                MealInference.migratedCategory("饭卡", "支出", "餐饮-正餐", ts(12, 30)));
        eq("migratedCategory legacy dinner", "餐饮-晚餐",
                MealInference.migratedCategory("饭卡", "支出", "餐饮", ts(19, 19)));
        check("migratedCategory null when untouched",
                MealInference.migratedCategory("饭卡", "支出", "餐饮-外卖", ts(12, 0)) == null);
        String once = MealInference.migratedCategory("饭卡", "支出", "餐饮-正餐", ts(12, 0));
        check("migration idempotent",
                !MealInference.shouldMigrate("饭卡", "支出", once));

        // ---- display helpers: search + overview aggregation ----
        check("search 午餐 hits", UiLogic.matchesSearch(
                "第二餐厅一楼-扫码支付", "餐饮-午餐", "饭卡", "", "午餐"));
        check("search 早餐 misses lunch", !UiLogic.matchesSearch(
                "第二餐厅一楼-扫码支付", "餐饮-午餐", "饭卡", "", "早餐"));
        List<MergeLogic.Entry> entries = new ArrayList<>();
        entries.add(new MergeLogic.Entry("饭卡", 800, "支出", "食堂", ts(7, 30), "餐饮-早餐", ""));
        entries.add(new MergeLogic.Entry("饭卡", 1200, "支出", "食堂", ts(12, 0), "餐饮-午餐", ""));
        entries.add(new MergeLogic.Entry("微信", 2000, "支出", "美团外卖", ts(18, 0), "餐饮-外卖", ""));
        StatsLogic.Stats st = StatsLogic.compute(entries, ts(0, 0) - 86400000L);
        check("overview aggregates meals into 三餐",
                st.outByCategory.containsKey("三餐")
                        && st.outByCategory.get("三餐") == 4000L);
        check("overview no separate 午餐 bucket",
                !st.outByCategory.containsKey("餐饮-午餐"));

        System.out.println("TestV14: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
