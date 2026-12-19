package com.kumu.billagg;

import java.util.Calendar;

/**
 * Pure-Java meal inference by local payment time (v14).
 *
 * Windows (left-inclusive, right-exclusive, local time):
 *   05:00-10:30 早餐 | 10:30-14:30 午餐 | 14:30-17:00 下午茶
 *   17:00-21:30 晚餐 | 21:30-次日05:00 夜宵
 *
 * Applied only where a meal is a sensible default: campus-card canteen
 * spending and canteen/restaurant merchants seen via WeChat/Alipay
 * notifications or accessibility recognition. Keyword categories that are
 * more specific （外卖/饮品咖啡/零食水果/聚餐请客/购物…) always win over
 * the time-based meal; recharge never participates.
 */
public class MealInference {

    public static final String BREAKFAST = "早餐";
    public static final String LUNCH = "午餐";
    public static final String AFTERNOON_TEA = "下午茶";
    public static final String DINNER = "晚餐";
    public static final String LATE_NIGHT = "夜宵";

    /** Meal second-level names in day order. */
    public static final String[] MEALS = {BREAKFAST, LUNCH, AFTERNOON_TEA, DINNER, LATE_NIGHT};

    // Window starts in minutes after local midnight.
    static final int BREAKFAST_START = 5 * 60;        // 05:00
    static final int LUNCH_START = 10 * 60 + 30;      // 10:30
    static final int TEA_START = 14 * 60 + 30;        // 14:30
    static final int DINNER_START = 17 * 60;          // 17:00
    static final int LATE_START = 21 * 60 + 30;       // 21:30

    /** Meal name for a minute-of-day (0..1439; out-of-range wraps). */
    public static String mealNameForMinuteOfDay(int minuteOfDay) {
        int m = ((minuteOfDay % 1440) + 1440) % 1440;
        if (m >= BREAKFAST_START && m < LUNCH_START) return BREAKFAST;
        if (m >= LUNCH_START && m < TEA_START) return LUNCH;
        if (m >= TEA_START && m < DINNER_START) return AFTERNOON_TEA;
        if (m >= DINNER_START && m < LATE_START) return DINNER;
        return LATE_NIGHT; // 21:30-24:00 and 00:00-05:00
    }

    /** Meal name for an epoch-millis timestamp in the device local timezone. */
    public static String mealNameForTs(long ts) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ts);
        return mealNameForMinuteOfDay(
                c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE));
    }

    /** Stored category ("餐饮-午餐") inferred from payment time. */
    public static String categoryForTs(long ts) {
        return "餐饮-" + mealNameForTs(ts);
    }

    /** True for 餐饮-早餐/午餐/下午茶/晚餐/夜宵. */
    public static boolean isMealCategory(String category) {
        if (category == null) return false;
        String c = category.trim();
        for (String meal : MEALS) if (("餐饮-" + meal).equals(c)) return true;
        return false;
    }

    /**
     * Refine a keyword-guessed category with meal inference: only the
     * generic canteen default 餐饮-正餐 becomes a meal; anything more
     * specific （外卖/饮品咖啡/零食水果/聚餐请客/购物-日用品/充值/…)
     * is returned untouched.
     */
    public static String refineGuessedCategory(String guessed, long ts) {
        if ("餐饮-正餐".equals(guessed)) return categoryForTs(ts);
        return guessed;
    }

    /**
     * Category for one campus-card bill entry.
     *
     * Recharge stays 充值 (excluded from 收支， never a meal). Keyword
     * categories win （饮品/超市/水果/外卖…); canteen/restaurant merchants
     * and the old 扫码支付 canteen default become the meal for the payment
     * time. When the page time could not be parsed (timeConfirmed=false)
     * the meal is not guessed from grab time — it stays 餐饮-正餐.
     */
    public static String cardCategory(String titleAndMethod, boolean income,
                                      long ts, boolean timeConfirmed) {
        String all = titleAndMethod == null ? "" : titleAndMethod;
        if (all.contains("充值")) return CategoryLogic.CAT_RECHARGE;
        if (income) {
            if (all.contains("转账")) return "转账收款";
            return CategoryLogic.DEFAULT_INCOME;
        }
        String guessed = CategoryLogic.guess(all, false);
        if ("餐饮-正餐".equals(guessed)
                || (CategoryLogic.DEFAULT_EXPENSE.equals(guessed)
                    && all.contains("扫码支付"))) {
            return timeConfirmed ? categoryForTs(ts) : "餐饮-正餐";
        }
        if (all.contains("转账")) return CategoryLogic.CAT_INTERNAL;
        return guessed;
    }

    /**
     * v14 stock migration predicate: only campus-card expenses still on
     * the old canteen default （餐饮-正餐 or legacy one-level 餐饮） are
     * reclassified by their payment time. Anything the user (or a more
     * specific rule) already categorised is left alone, which also makes
     * the migration idempotent — migrated rows no longer match.
     */
    public static boolean shouldMigrate(String source, String direction, String category) {
        // literals = DbHelper.SRC_CARD / DIR_OUT, kept dependency-free for JVM tests
        if (!"饭卡".equals(source)) return false;
        if (!"支出".equals(direction)) return false;
        if (category == null) return false;
        String c = category.trim();
        return "餐饮-正餐".equals(c) || "餐饮".equals(c);
    }

    /** New category for a migratable row, or null when it must not change. */
    public static String migratedCategory(String source, String direction,
                                          String category, long ts) {
        return shouldMigrate(source, direction, category) ? categoryForTs(ts) : null;
    }
}
