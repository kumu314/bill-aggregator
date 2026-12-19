package com.kumu.billagg;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** v26 usability fixes: pure logic for onboarding, save feedback,
 *  food-total aggregation and delete-undo window. JVM-tested. */
public final class UsabilityLogic {
    private UsabilityLogic() { }

    public static final long UNDO_WINDOW_MS = 6000L;
    public static final int ONBOARDING_MAX_TX = 3;

    /** Show the 3-step starter card only for near-empty books that
     *  have not dismissed it. Existing users never see it. */
    public static boolean showOnboarding(int totalTx, boolean dismissed) {
        return !dismissed && totalTx < ONBOARDING_MAX_TX;
    }

    /** Specific save feedback instead of a bare 已保存. */
    public static String saveFeedback(boolean income, String categoryLabel,
                                      long cents, boolean isNew) {
        String cat = categoryLabel == null || categoryLabel.trim().isEmpty()
                ? (income ? "收入" : "支出") : categoryLabel.trim();
        return (isNew ? "已记 " : "已改 ") + cat + " "
                + (income ? "+" : "-") + "¥"
                + String.format(Locale.CHINA, "%.2f", cents / 100.0);
    }

    /** 吃喝 total = 三餐 + 零食饮品 (+ legacy 餐饮), so "本月餐饮
     *  花了多少" has one answer even though the taxonomy splits it. */
    public static boolean isFoodGroup(String aggregateKey) {
        if (aggregateKey == null) return false;
        String k = aggregateKey.trim();
        return k.equals("三餐") || k.equals("零食饮品") || k.equals("餐饮")
                || k.equals("零食");
    }

    public static boolean undoStillValid(long deletedAtMs, long nowMs) {
        return deletedAtMs > 0 && nowMs >= deletedAtMs
                && nowMs - deletedAtMs <= UNDO_WINDOW_MS;
    }

    /** Budget card should guide, not show a scary ¥0.00, when there
     *  is neither budget nor income to compute 还能花 from. */
    public static boolean budgetNeedsGuide(long budgetCents, long incomeCents) {
        return budgetCents <= 0 && incomeCents <= 0;
    }

    // ---- v27 friction fixes ----

    /** Advance one subscription cycle from a base timestamp. */
    public static long advanceCycle(long baseTs, String cycle) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(baseTs);
        if ("weekly".equals(cycle)) c.add(Calendar.DAY_OF_MONTH, 7);
        else if ("quarterly".equals(cycle)) c.add(Calendar.MONTH, 3);
        else if ("yearly".equals(cycle)) c.add(Calendar.YEAR, 1);
        else c.add(Calendar.MONTH, 1);
        return c.getTimeInMillis();
    }

    /** Default next renewal when the cycle is picked: one cycle from now,
     *  so switching cycle re-derives the date instead of asking the user
     *  to count days. */
    public static long defaultRenewal(String cycle, long now) {
        return advanceCycle(now, cycle);
    }

    /** "下次续费 2027-01-15（还有27天）" / 今天 / 已过期. */
    public static String renewalLabel(long nextTs, long now) {
        if (nextTs <= 0) return "下次续费 未设，点此选择日期";
        String day = new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)
                .format(new Date(nextTs));
        int d = FeatureLogic.daysUntil(nextTs, now);
        String tail = d == 0 ? "（今天续费）" : d > 0 ? "（还有" + d + "天）"
                : "（已过" + (-d) + "天）";
        return "下次续费 " + day + tail;
    }

    /** Parse legacy comma people text into chips (compat: old AA data and
     *  pasted "我,小明,小红" still work). Dedupes, trims, drops empties. */
    public static List<String> parsePeople(String raw) {
        List<String> out = new ArrayList<>();
        if (raw == null) return out;
        for (String part : raw.split("[,，、;；\\s]+")) {
            String n = part.trim();
            if (!n.isEmpty() && !out.contains(n)) out.add(n);
        }
        return out;
    }

    /** Add one chip person; returns false if empty/duplicate. */
    public static boolean addPerson(List<String> people, String name) {
        if (people == null || name == null) return false;
        String n = name.trim();
        if (n.isEmpty() || people.contains(n)) return false;
        people.add(n);
        return true;
    }

    /** Import page groups: status + import open by default, logs folded. */
    public static boolean importGroupDefaultExpanded(String group) {
        return "自动记账状态".equals(group) || "导入账单".equals(group)
                || "扫描录入".equals(group);
    }

    /** Detail-card actions in reading order; 修改 is the primary. */
    public static String[] detailActions() {
        return new String[]{"修改", "复制", "退款", "删除"};
    }

    /** Day-of-month fields (账单日/还款日): 1..31, empty = unset. */
    public static int parseDayOfMonth(String s) {
        if (s == null || s.trim().isEmpty()) return 0;
        try {
            int v = Integer.parseInt(s.trim());
            return (v >= 1 && v <= 31) ? v : -1;
        } catch (Exception e) { return -1; }
    }
}
