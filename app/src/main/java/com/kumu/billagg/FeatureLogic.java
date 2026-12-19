package com.kumu.billagg;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** v24 pure logic: subscriptions, AA splits, credit cards, cash-flow
 *  forecast, spendable amount, health score, anomaly detection.
 *  All money in cents. No Android dependencies (JVM testable). */
public class FeatureLogic {

    // ---------- subscriptions ----------
    public static final String SUB_WEEKLY = "weekly";
    public static final String SUB_MONTHLY = "monthly";
    public static final String SUB_QUARTERLY = "quarterly";
    public static final String SUB_YEARLY = "yearly";

    public static String subCycleName(String cycle) {
        if (SUB_WEEKLY.equals(cycle)) return "每周";
        if (SUB_QUARTERLY.equals(cycle)) return "每季";
        if (SUB_YEARLY.equals(cycle)) return "每年";
        return "每月";
    }

    /** Normalised monthly cost in cents. */
    public static long subMonthlyCost(long amountCents, String cycle) {
        if (amountCents <= 0) return 0;
        if (SUB_WEEKLY.equals(cycle)) return Math.round(amountCents * 52.0 / 12.0);
        if (SUB_QUARTERLY.equals(cycle)) return Math.round(amountCents / 3.0);
        if (SUB_YEARLY.equals(cycle)) return Math.round(amountCents / 12.0);
        return amountCents;
    }

    public static long subYearlyCost(long amountCents, String cycle) {
        return subMonthlyCost(amountCents, cycle) * 12;
    }

    /** Advance a renewal timestamp until it is >= now (start of today). */
    public static long nextRenewal(long nextTs, String cycle, long now) {
        if (nextTs <= 0) return 0;
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(nextTs);
        long today = startOfDay(now);
        int guard = 0;
        while (startOfDay(c.getTimeInMillis()) < today && guard++ < 600) {
            if (SUB_WEEKLY.equals(cycle)) c.add(Calendar.DAY_OF_MONTH, 7);
            else if (SUB_QUARTERLY.equals(cycle)) c.add(Calendar.MONTH, 3);
            else if (SUB_YEARLY.equals(cycle)) c.add(Calendar.YEAR, 1);
            else c.add(Calendar.MONTH, 1);
        }
        return c.getTimeInMillis();
    }

    public static int daysUntil(long ts, long now) {
        return (int) Math.round((startOfDay(ts) - startOfDay(now)) / 86400000.0);
    }

    public static boolean dueSoon(long nextTs, long now, int withinDays) {
        int d = daysUntil(nextTs, now);
        return d >= 0 && d <= withinDays;
    }

    public static long startOfDay(long ts) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ts);
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    public static class Hist {
        public String title; public long amountCents; public long ts;
        public Hist(String t, long a, long ts) { title = t; amountCents = a; this.ts = ts; }
    }

    public static class Suggestion {
        public String name; public long amountCents; public String cycle;
        public long nextTs; public int count;
    }

    private static final String[] SUB_KEYWORDS = {
            "会员", "vip", "VIP", "订阅", "月费", "年费", "续费", "自动续",
            "网易云", "qq音乐", "QQ音乐", "爱奇艺", "腾讯视频", "优酷", "哔哩",
            "bilibili", "知乎", "百度网盘", "阿里云盘", "icloud", "iCloud",
            "chatgpt", "ChatGPT", "claude", "Claude", "spotify", "Netflix",
            "netflix", "youtube", "YouTube", "健身房", "宽带", "话费"
    };

    public static boolean looksLikeSubscription(String title) {
        if (title == null) return false;
        for (String k : SUB_KEYWORDS) if (title.contains(k)) return true;
        return false;
    }

    /** Detect suspected subscriptions from expense history: same title +
     *  same amount seen >=2 times roughly a month/year apart, or a known
     *  subscription keyword seen at least once. Excludes names already
     *  tracked (case-insensitive contains either way). */
    public static List<Suggestion> detectSubscriptions(List<Hist> hist,
                                                       List<String> trackedNames,
                                                       long now) {
        Map<String, List<Hist>> groups = new LinkedHashMap<>();
        for (Hist h : hist) {
            if (h.title == null || h.title.trim().isEmpty() || h.amountCents <= 0) continue;
            String key = h.title.trim() + "|" + h.amountCents;
            List<Hist> g = groups.get(key);
            if (g == null) { g = new ArrayList<>(); groups.put(key, g); }
            g.add(h);
        }
        List<Suggestion> out = new ArrayList<>();
        for (List<Hist> g : groups.values()) {
            Hist last = g.get(0);
            for (Hist h : g) if (h.ts > last.ts) last = h;
            String name = last.title.trim();
            if (isTracked(name, trackedNames)) continue;
            String cycle = null;
            if (g.size() >= 2) {
                long first = Long.MAX_VALUE;
                for (Hist h : g) first = Math.min(first, h.ts);
                double avgGapDays = (last.ts - first) / 86400000.0 / (g.size() - 1);
                if (avgGapDays >= 20 && avgGapDays <= 45) cycle = SUB_MONTHLY;
                else if (avgGapDays >= 300 && avgGapDays <= 430) cycle = SUB_YEARLY;
                else if (avgGapDays >= 5 && avgGapDays <= 10) cycle = SUB_WEEKLY;
            }
            if (cycle == null && looksLikeSubscription(name)) cycle = SUB_MONTHLY;
            if (cycle == null) continue;
            Suggestion s = new Suggestion();
            s.name = name; s.amountCents = last.amountCents; s.cycle = cycle;
            s.count = g.size();
            Calendar c = Calendar.getInstance();
            c.setTimeInMillis(last.ts);
            if (SUB_WEEKLY.equals(cycle)) c.add(Calendar.DAY_OF_MONTH, 7);
            else if (SUB_YEARLY.equals(cycle)) c.add(Calendar.YEAR, 1);
            else c.add(Calendar.MONTH, 1);
            s.nextTs = nextRenewal(c.getTimeInMillis(), cycle, now);
            out.add(s);
        }
        return out;
    }

    private static boolean isTracked(String name, List<String> tracked) {
        if (tracked == null) return false;
        for (String t : tracked) {
            if (t == null || t.trim().isEmpty()) continue;
            String tt = t.trim();
            if (name.contains(tt) || tt.contains(name)) return true;
        }
        return false;
    }

    // ---------- AA splits ----------
    /** Equal shares; remainder cents go to the first people. */
    public static long[] equalShares(long totalCents, int people) {
        if (people <= 0) return new long[0];
        long[] out = new long[people];
        long base = totalCents / people;
        long rem = totalCents - base * people;
        for (int i = 0; i < people; i++) out[i] = base + (i < rem ? 1 : 0);
        return out;
    }

    public static boolean customSharesValid(long totalCents, long[] shares) {
        if (shares == null || shares.length == 0) return false;
        long sum = 0;
        for (long s : shares) { if (s < 0) return false; sum += s; }
        return sum == totalCents;
    }

    /** Net per person: payer paid total, everyone owes their share.
     *  Positive = should receive, negative = should pay. */
    public static long[] splitNets(long totalCents, int payerIndex, long[] shares) {
        long[] nets = new long[shares.length];
        for (int i = 0; i < shares.length; i++) {
            nets[i] = (i == payerIndex ? totalCents : 0) - shares[i];
        }
        return nets;
    }

    /** Amount others owe the payer (receivable), excluding payer's share. */
    public static long receivable(long totalCents, int payerIndex, long[] shares) {
        long sum = 0;
        for (int i = 0; i < shares.length; i++) if (i != payerIndex) sum += shares[i];
        return sum;
    }

    // ---------- credit cards ----------
    public static long creditAvailable(long limitCents, long usedCents) {
        return Math.max(0, limitCents - Math.max(0, usedCents));
    }

    public static double creditUtilization(long limitCents, long usedCents) {
        if (limitCents <= 0) return 0;
        return Math.max(0, usedCents) * 100.0 / limitCents;
    }

    /** Next date (start of day) with the given day-of-month, today counts. */
    public static long nextDayOfMonth(int day, long now) {
        int d = Math.max(1, Math.min(31, day));
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(startOfDay(now));
        c.set(Calendar.DAY_OF_MONTH, Math.min(d, c.getActualMaximum(Calendar.DAY_OF_MONTH)));
        if (c.getTimeInMillis() < startOfDay(now)) {
            c.add(Calendar.MONTH, 1);
            c.set(Calendar.DAY_OF_MONTH, Math.min(d, c.getActualMaximum(Calendar.DAY_OF_MONTH)));
        }
        return c.getTimeInMillis();
    }

    // ---------- cash-flow forecast ----------
    public static class FlowEvent {
        public long ts; public long deltaCents; public String label;
        public FlowEvent(long ts, long delta, String label) {
            this.ts = ts; deltaCents = delta; this.label = label;
        }
    }

    /** Daily closing balances for the next {@code days} days starting today. */
    public static long[] forecastDaily(long startBalanceCents, List<FlowEvent> events,
                                       long now, int days) {
        long[] out = new long[Math.max(0, days)];
        long today = startOfDay(now);
        long bal = startBalanceCents;
        for (int i = 0; i < out.length; i++) {
            long d0 = today + i * 86400000L;
            long d1 = d0 + 86400000L;
            if (events != null) {
                for (FlowEvent e : events) {
                    if (e.ts >= d0 && e.ts < d1) bal += e.deltaCents;
                }
            }
            out[i] = bal;
        }
        return out;
    }

    public static long forecastMin(long[] daily) {
        long min = Long.MAX_VALUE;
        for (long v : daily) min = Math.min(min, v);
        return daily.length == 0 ? 0 : min;
    }

    public static int forecastMinDay(long[] daily) {
        int idx = 0;
        for (int i = 1; i < daily.length; i++) if (daily[i] < daily[idx]) idx = i;
        return idx;
    }

    // ---------- spendable (In My Pocket) ----------
    /** base (budget or income) - spent - pending bills - savings goal. */
    public static long spendable(long baseCents, long spentCents,
                                 long pendingCents, long savingsGoalCents) {
        return baseCents - spentCents - pendingCents - savingsGoalCents;
    }

    public static long spendablePerDay(long spendableCents, int remainingDays) {
        if (remainingDays <= 0) return spendableCents;
        return spendableCents / remainingDays;
    }

    // ---------- health score ----------
    /** 0-100. Weights: savings rate 40, budget execution 30,
     *  debt ratio 15, recording streak 15. Inputs are ratios 0..1+
     *  except streakDays. Documented in the insights card. */
    /** Health-score parts: [savings/40, budget/30, debt/15, streak/15].
     *  v25 insight card draws one thin bar per part. */
    public static double[] healthParts(double savingsRate, double budgetUsedRatio,
                                       double debtRatio, int streakDays) {
        double s = clamp01(savingsRate / 0.3) * 40;              // 30% saved = full
        double b;
        if (budgetUsedRatio <= 0) b = 15;                        // no budget set
        else if (budgetUsedRatio <= 1) b = 30 - budgetUsedRatio * 10;
        else b = Math.max(0, 20 - (budgetUsedRatio - 1) * 40);
        double d = clamp01(1 - debtRatio) * 15;
        double r = clamp01(streakDays / 14.0) * 15;              // 14 days = full
        return new double[]{s, b, d, r};
    }

    public static int healthScore(double savingsRate, double budgetUsedRatio,
                                  double debtRatio, int streakDays) {
        double[] p = healthParts(savingsRate, budgetUsedRatio, debtRatio, streakDays);
        return (int) Math.round(Math.max(0, Math.min(100, p[0] + p[1] + p[2] + p[3])));
    }

    private static double clamp01(double v) {
        return Math.max(0, Math.min(1, v));
    }

    public static String healthLabel(int score) {
        if (score >= 85) return "优秀";
        if (score >= 70) return "健康";
        if (score >= 50) return "一般";
        return "需注意";
    }

    // ---------- anomaly detection ----------
    public static final long ANOMALY_ABS_CENTS = 50000; // ¥500

    /** Single expense is anomalous if > ¥500 or > 3x the 90-day average
     *  single expense (average only counts when there is history). */
    public static boolean isAnomaly(long amountCents, long avgSingleCents) {
        if (amountCents > ANOMALY_ABS_CENTS) return true;
        return avgSingleCents > 0 && amountCents > avgSingleCents * 3;
    }

    public static long averageSingle(List<Long> amounts) {
        if (amounts == null || amounts.isEmpty()) return 0;
        long sum = 0;
        for (long a : amounts) sum += a;
        return sum / amounts.size();
    }

    /** Suspected duplicate charge: same title + amount within 10 minutes. */
    public static boolean isDuplicateSuspect(String titleA, long amtA, long tsA,
                                             String titleB, long amtB, long tsB) {
        if (titleA == null || titleB == null) return false;
        if (!titleA.trim().equals(titleB.trim()) || amtA != amtB) return false;
        long diff = Math.abs(tsA - tsB);
        return diff > 0 && diff <= 10 * 60 * 1000L;
    }
}
