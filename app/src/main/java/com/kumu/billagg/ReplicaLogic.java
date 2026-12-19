package com.kumu.billagg;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * Pure-Java logic for the v15 replica features: budget, installments
 * （分期）, recurring entries （周期记账）, seven savings methods （存钱七法）,
 * calendar heat levels, report aggregation, search summary, reimbursement
 * and asset balance. No Android dependencies; JVM-testable.
 *
 * Conventions shared with the rest of the app:
 *   - amounts are double yuan (not cents);
 *   - directions are the stored strings "支出" / "收入"; anything else
 *     （转账/内部转账/充值/…) is a transfer and never counts in 收支；
 *   - timestamps are epoch millis in the device local timezone, and
 *     recurring occurrences keep the start time-of-day.
 *
 * All functions are defensive: null/empty inputs and non-positive
 * totals/periods yield 0 / empty results instead of throwing, so UI
 * callers can pass raw form values. Each function documents its own
 * boundary definition where one had to be chosen.
 */
public class ReplicaLogic {

    // ==================================================================
    // Budget （预算）
    // ==================================================================

    /** Remaining budget: total - spent. Negative when over budget. */
    public static double remaining(double total, double spent) {
        return total - spent;
    }

    /**
     * Percent of budget used: spent / total * 100. Not clamped, so an
     * over-budget month reports &gt; 100. Boundary: total &lt;= 0 reports
     * 100 when anything was spent, else 0.
     */
    public static double percentUsed(double total, double spent) {
        if (total <= 0) return spent > 0 ? 100.0 : 0.0;
        return spent / total * 100.0;
    }

    /** True when spending strictly exceeds the budget (spent == total is not over). */
    public static boolean overBudget(double total, double spent) {
        return spent > total && spent > 0;
    }

    /**
     * Budget alert level for UI colouring: 0 = normal (&lt; 80% used),
     * 1 = warning (80%..100%), 2 = over budget (&gt; 100%).
     */
    public static int budgetAlertLevel(double total, double spent) {
        if (overBudget(total, spent)) return 2;
        return percentUsed(total, spent) >= 80.0 ? 1 : 0;
    }

    // ==================================================================
    // Installments （分期，等额本息）
    // ==================================================================

    /**
     * Equal monthly payment （等额本息） for a principal repaid over
     * {@code periods} months at {@code annualRatePercent} percent per year
     * (e.g. 12 means 12%/year, monthly rate = 12/100/12).
     * Zero/negative rate degenerates to principal / periods.
     * Returns 0 when principal or periods is non-positive.
     */
    public static double monthlyPayment(double total, int periods,
                                        double annualRatePercent) {
        if (total <= 0 || periods <= 0) return 0.0;
        if (annualRatePercent <= 0) return total / periods;
        double r = annualRatePercent / 100.0 / 12.0;
        return total * r / (1.0 - Math.pow(1.0 + r, -periods));
    }

    /**
     * Per-period payment amounts for the rate-based schedule. Each period
     * is rounded to cents; the last period absorbs the rounding residue
     * so the schedule sums to round(monthlyPayment * periods, 2)
     * (e.g. 100 over 3 zero-rate periods -> 33.33, 33.33, 33.34).
     * Empty array when total or periods is non-positive.
     */
    public static double[] scheduleAmounts(double total, int periods,
                                           double annualRatePercent) {
        if (total <= 0 || periods <= 0) return new double[0];
        double each = monthlyPayment(total, periods, annualRatePercent);
        double[] out = new double[periods];
        double roundedEach = round2(each);
        double acc = 0.0;
        for (int i = 0; i < periods - 1; i++) {
            out[i] = roundedEach;
            acc += roundedEach;
        }
        out[periods - 1] = Math.max(0.0, round2(round2(each * periods) - acc));
        return out;
    }

    /**
     * Per-period amounts when the user supplies the fixed per-period
     * amount instead of a rate: every period pays {@code monthlyAmount}
     * (rounded to cents, last period absorbs residue). A non-positive
     * monthlyAmount falls back to an even split of the principal.
     */
    public static double[] scheduleAmountsByMonthly(double total, int periods,
                                                    double monthlyAmount) {
        if (total <= 0 || periods <= 0) return new double[0];
        double each = monthlyAmount > 0 ? monthlyAmount : total / periods;
        double[] out = new double[periods];
        double roundedEach = round2(each);
        double acc = 0.0;
        for (int i = 0; i < periods - 1; i++) {
            out[i] = roundedEach;
            acc += roundedEach;
        }
        out[periods - 1] = Math.max(0.0, round2(round2(each * periods) - acc));
        return out;
    }

    /** Total interest of the rate-based schedule: sum(schedule) - principal, >= 0. */
    public static double totalInterest(double total, int periods,
                                       double annualRatePercent) {
        if (total <= 0 || periods <= 0) return 0.0;
        double sum = 0.0;
        for (double a : scheduleAmounts(total, periods, annualRatePercent)) sum += a;
        return Math.max(0.0, round2(sum - total));
    }

    /** Total interest implied by a fixed per-period amount, >= 0. */
    public static double totalInterestByMonthly(double total, int periods,
                                                double monthlyAmount) {
        if (total <= 0 || periods <= 0 || monthlyAmount <= 0) return 0.0;
        return Math.max(0.0, round2(monthlyAmount * periods - total));
    }

    /** Amount still to pay after {@code paidCount} periods of a schedule. */
    public static double installmentRemaining(double[] schedule, int paidCount) {
        if (schedule == null) return 0.0;
        double sum = 0.0;
        for (int i = Math.max(0, paidCount); i < schedule.length; i++) sum += schedule[i];
        return round2(sum);
    }

    static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    // ==================================================================
    // Recurring entries （周期记账）
    // ==================================================================

    public static final String CYCLE_DAILY = "daily";
    public static final String CYCLE_WEEKLY = "weekly";
    public static final String CYCLE_MONTHLY = "monthly";
    public static final String CYCLE_YEARLY = "yearly";
    public static final String CYCLE_NDAYS = "ndays";
    public static final String CYCLE_WORKDAY = "workday";

    public static final String END_NEVER = "never";
    public static final String END_DATE = "date";
    public static final String END_COUNT = "count";

    /** Hard cap on generated occurrences, guards against runaway loops. */
    public static final int MAX_RECURRING = 500;

    /**
     * Occurrence timestamps for a recurring rule, ascending, keeping the
     * start time-of-day (local timezone).
     *
     * Cycle semantics ({@code interval} &lt;= 0 is treated as 1):
     *   daily   - every {@code interval} days;
     *   weekly  - every {@code interval} weeks (same weekday);
     *   monthly - every {@code interval} months on the start day-of-month,
     *             clamped to the month's last day when needed and
     *             returning to the anchor day afterwards
     *             (Jan 31 -> Feb 28 -> Mar 31 -> Apr 30);
     *   yearly  - every {@code interval} years (Feb 29 -> Feb 28 in
     *             non-leap years, back to Feb 29 in leap years);
     *   ndays   - every {@code interval} days (interval is the N);
     *   workday - Monday..Friday only （法定工作日， holidays are NOT
     *             excluded), taking every {@code interval}-th workday.
     *
     * The start day itself is the first occurrence, except for workday
     * when the start falls on a weekend: then the first occurrence is
     * the next Monday.
     *
     * End semantics:
     *   never - no end of its own; bounded by {@code untilMillis} and
     *           the {@link #MAX_RECURRING} cap;
     *   date  - occurrences up to and including {@code endMillis}
     *           (endMillis &lt;= 0 means no date bound);
     *   count - exactly {@code maxCount} occurrences
     *           (maxCount &lt;= 0 yields an empty list).
     * Additionally, {@code untilMillis} &gt; 0 is always an inclusive
     * upper bound (e.g. "generate up to today"), and {@code maxCount}
     * &gt; 0 always caps the result; the 500 cap applies on top of
     * everything. Unknown cycleType yields an empty list; unknown
     * endType is treated as "never". The function is pure/idempotent:
     * same inputs, same list.
     */
    public static List<Long> recurringDates(long startMillis, String cycleType,
                                            int interval, String endType,
                                            long endMillis, int maxCount,
                                            long untilMillis) {
        List<Long> out = new ArrayList<>();
        if (!isKnownCycle(cycleType)) return out;
        if (END_COUNT.equals(endType) && maxCount <= 0) return out;
        int limit = MAX_RECURRING;
        if (maxCount > 0) limit = Math.min(limit, maxCount);
        long hardUntil = Long.MAX_VALUE;
        if (untilMillis > 0) hardUntil = Math.min(hardUntil, untilMillis);
        if (END_DATE.equals(endType) && endMillis > 0) {
            hardUntil = Math.min(hardUntil, endMillis);
        }
        generate(startMillis, cycleType, Math.max(1, interval), limit, hardUntil, out);
        return out;
    }

    /**
     * First occurrence strictly after {@code afterMillis}, or -1 when the
     * rule has ended (by date/count/until) before producing one.
     * Same parameter semantics as {@link #recurringDates}.
     */
    public static long nextRecurringAfter(long startMillis, String cycleType,
                                          int interval, String endType,
                                          long endMillis, int maxCount,
                                          long untilMillis, long afterMillis) {
        if (!isKnownCycle(cycleType)) return -1L;
        if (END_COUNT.equals(endType) && maxCount <= 0) return -1L;
        // Count-ended rules must be walked from the start; other rules
        // still walk from the start but with a generous safety bound so
        // a far-future afterMillis works (daily ~ 500 years of steps).
        int limit = maxCount > 0 ? maxCount : 200000;
        long hardUntil = Long.MAX_VALUE;
        if (untilMillis > 0) hardUntil = Math.min(hardUntil, untilMillis);
        if (END_DATE.equals(endType) && endMillis > 0) {
            hardUntil = Math.min(hardUntil, endMillis);
        }
        List<Long> buf = new ArrayList<>();
        generate(startMillis, cycleType, Math.max(1, interval), limit, hardUntil, buf);
        for (long ts : buf) {
            if (ts > afterMillis) return ts;
        }
        return -1L;
    }

    /** Convenience overload: never-ending rule, first occurrence after the given time. */
    public static long nextRecurringAfter(long startMillis, String cycleType,
                                          int interval, long afterMillis) {
        return nextRecurringAfter(startMillis, cycleType, interval,
                END_NEVER, 0L, 0, 0L, afterMillis);
    }

    private static boolean isKnownCycle(String cycleType) {
        return CYCLE_DAILY.equals(cycleType) || CYCLE_WEEKLY.equals(cycleType)
                || CYCLE_MONTHLY.equals(cycleType) || CYCLE_YEARLY.equals(cycleType)
                || CYCLE_NDAYS.equals(cycleType) || CYCLE_WORKDAY.equals(cycleType);
    }

    /**
     * Append up to {@code limit} occurrences (each &lt;= hardUntil) to out.
     * Occurrence k is always computed from the start anchor (not by
     * repeatedly adding to the previous, clamped occurrence), which is
     * what makes Jan 31 monthly return to Mar 31 after Feb 28.
     */
    private static void generate(long startMillis, String cycleType, int interval,
                                 int limit, long hardUntil, List<Long> out) {
        if (CYCLE_WORKDAY.equals(cycleType)) {
            Calendar c = Calendar.getInstance();
            c.setTimeInMillis(startMillis);
            int workdaysSeen = 0;
            // Safety bound on scanned days so a pathological limit/until
            // combination still terminates.
            long maxScanDays = (long) limit * interval * 2L + 366L;
            for (long scanned = 0; scanned <= maxScanDays && out.size() < limit; scanned++) {
                int dow = c.get(Calendar.DAY_OF_WEEK);
                if (dow != Calendar.SATURDAY && dow != Calendar.SUNDAY) {
                    if (workdaysSeen % interval == 0) {
                        long ts = c.getTimeInMillis();
                        if (ts > hardUntil) return;
                        out.add(ts);
                    }
                    workdaysSeen++;
                } else if (c.getTimeInMillis() > hardUntil) {
                    return;
                }
                c.add(Calendar.DAY_OF_MONTH, 1);
            }
            return;
        }
        for (int k = 0; k < limit; k++) {
            Calendar c = Calendar.getInstance();
            c.setTimeInMillis(startMillis);
            long steps = (long) k * interval;
            if (CYCLE_DAILY.equals(cycleType) || CYCLE_NDAYS.equals(cycleType)) {
                c.add(Calendar.DAY_OF_MONTH, (int) steps);
            } else if (CYCLE_WEEKLY.equals(cycleType)) {
                c.add(Calendar.DAY_OF_MONTH, (int) (steps * 7L));
            } else if (CYCLE_MONTHLY.equals(cycleType)) {
                c.add(Calendar.MONTH, (int) steps);
            } else if (CYCLE_YEARLY.equals(cycleType)) {
                c.add(Calendar.YEAR, (int) steps);
            }
            long ts = c.getTimeInMillis();
            if (ts > hardUntil) return;
            out.add(ts);
        }
    }

    // ==================================================================
    // Savings: seven methods （存钱七法）
    // ==================================================================

    public static final String METHOD_FLEXIBLE = "flexible";
    public static final String METHOD_365 = "365";
    public static final String METHOD_52WEEK = "52week";
    public static final String METHOD_52WEEK_REVERSE = "52week_reverse";
    public static final String METHOD_FIXED = "fixed";
    public static final String METHOD_CD12 = "cd12";
    public static final String METHOD_CD36 = "cd36";

    /** The seven method keys, in display order. */
    public static final String[] SAVINGS_METHODS = {
            METHOD_FLEXIBLE, METHOD_365, METHOD_52WEEK, METHOD_52WEEK_REVERSE,
            METHOD_FIXED, METHOD_CD12, METHOD_CD36
    };

    /** Chinese display name of a savings method; "" for unknown keys. */
    public static String savingsMethodName(String method) {
        if (METHOD_FLEXIBLE.equals(method)) return "灵活存";
        if (METHOD_365.equals(method)) return "365天存钱法";
        if (METHOD_52WEEK.equals(method)) return "52周存钱法";
        if (METHOD_52WEEK_REVERSE.equals(method)) return "52周倒存法";
        if (METHOD_FIXED.equals(method)) return "定额存钱法";
        if (METHOD_CD12.equals(method)) return "12存单法";
        if (METHOD_CD36.equals(method)) return "36存单法";
        return "";
    }

    /** One-line Chinese explanation of a savings method; "" for unknown keys. */
    public static String savingsMethodDescription(String method) {
        if (METHOD_FLEXIBLE.equals(method)) return "想存多少存多少，单次金额自己定";
        if (METHOD_365.equals(method)) return "每天比前一天多存一个单位，坚持365天";
        if (METHOD_52WEEK.equals(method)) return "每周比前一周多存一个单位，坚持52周";
        if (METHOD_52WEEK_REVERSE.equals(method)) return "第一周存得最多，之后每周递减一个单位";
        if (METHOD_FIXED.equals(method)) return "每月固定存一笔，连续12个月";
        if (METHOD_CD12.equals(method)) return "每月存一张一年期存单，12个月后每月都有到期";
        if (METHOD_CD36.equals(method)) return "每月存一张三年期存单，36个月后每月都有到期";
        return "";
    }

    /**
     * Per-period deposit amounts for a savings method.
     *
     * {@code baseAmount} is the unit amount, defined per method:
     *   flexible        - 1 period of baseAmount;
     *   365             - 365 periods: base, 2*base, ..., 365*base
     *                     (base is the day-1 amount; pass 0.1 for the
     *                     classic 0.1,0.2,...,36.5 ladder, pass 1 for
     *                     1,2,...,365);
     *   52week          - 52 periods: base, 2*base, ..., 52*base;
     *   52week_reverse  - 52 periods: 52*base, 51*base, ..., base;
     *   fixed           - 12 periods of baseAmount;
     *   cd12            - 12 periods of baseAmount (one 1-year CD/month);
     *   cd36            - 36 periods of baseAmount (one 3-year CD/month).
     * Negative baseAmount is clamped to 0 (lengths preserved);
     * unknown method yields an empty array.
     */
    public static double[] savingsSchedule(String method, double baseAmount) {
        double base = Math.max(0.0, baseAmount);
        if (METHOD_FLEXIBLE.equals(method)) {
            return new double[]{base};
        }
        if (METHOD_365.equals(method)) return ladder(365, base, false);
        if (METHOD_52WEEK.equals(method)) return ladder(52, base, false);
        if (METHOD_52WEEK_REVERSE.equals(method)) return ladder(52, base, true);
        if (METHOD_FIXED.equals(method)) return flat(12, base);
        if (METHOD_CD12.equals(method)) return flat(12, base);
        if (METHOD_CD36.equals(method)) return flat(36, base);
        return new double[0];
    }

    private static double[] ladder(int periods, double base, boolean reverse) {
        double[] out = new double[periods];
        for (int i = 0; i < periods; i++) {
            out[i] = (reverse ? (periods - i) : (i + 1)) * base;
        }
        return out;
    }

    private static double[] flat(int periods, double base) {
        double[] out = new double[periods];
        for (int i = 0; i < periods; i++) out[i] = base;
        return out;
    }

    /** Total target of a savings plan: sum of its schedule. */
    public static double savingsTarget(String method, double baseAmount) {
        double sum = 0.0;
        for (double a : savingsSchedule(method, baseAmount)) sum += a;
        return sum;
    }

    /** Number of periods in a savings plan; 0 for unknown methods. */
    public static int savingsPeriods(String method) {
        return savingsSchedule(method, 1.0).length;
    }

    /**
     * Progress percent toward a target, clamped to 0..100 for progress
     * bars. Boundary: target &lt;= 0 reports 100 when anything is saved,
     * else 0; negative saved reports 0.
     */
    public static double progressPercent(double saved, double target) {
        if (target <= 0) return saved > 0 ? 100.0 : 0.0;
        double pct = saved / target * 100.0;
        if (pct < 0) return 0.0;
        return Math.min(100.0, pct);
    }

    // ==================================================================
    // Calendar heat map （日历热力）
    // ==================================================================

    /**
     * Heat level 0..4 for a day's amount relative to the month's max:
     *   0 = no spending (amount &lt;= 0 or maxAmount &lt;= 0),
     *   1 = (0, 25%], 2 = (25%, 50%], 3 = (50%, 75%], 4 = (75%, ...].
     */
    public static int heatLevel(double amount, double maxAmount) {
        if (amount <= 0 || maxAmount <= 0) return 0;
        double ratio = amount / maxAmount;
        if (ratio <= 0.25) return 1;
        if (ratio <= 0.50) return 2;
        if (ratio <= 0.75) return 3;
        return 4;
    }

    // ==================================================================
    // Report aggregation （报表聚合）
    // ==================================================================

    /**
     * Per-day expense totals for one calendar month.
     * {@code month} is 1..12; the result length is the number of days in
     * that month, index 0 = day 1. Only rows whose direction is "支出"
     * and whose local date falls in the month are summed (amounts taken
     * as absolute values); income/transfer rows are ignored. Parallel
     * arrays may be null or of differing length (shortest wins).
     */
    public static double[] dailyTotals(long[] timestamps, double[] amounts,
                                       String[] directions, int year, int month) {
        return dailyTotals(timestamps, amounts, directions, year, month, "支出");
    }

    /** Same as {@link #dailyTotals(long[], double[], String[], int, int)}
     *  but summing the given direction ("支出" or "收入"). */
    public static double[] dailyTotals(long[] timestamps, double[] amounts,
                                       String[] directions, int year, int month,
                                       String direction) {
        Calendar cal = Calendar.getInstance();
        cal.clear();
        cal.set(year, month - 1, 1);
        double[] out = new double[cal.getActualMaximum(Calendar.DAY_OF_MONTH)];
        if (timestamps == null || amounts == null || directions == null) return out;
        int n = Math.min(timestamps.length,
                Math.min(amounts.length, directions.length));
        for (int i = 0; i < n; i++) {
            if (direction == null || !direction.equals(directions[i])) continue;
            cal.setTimeInMillis(timestamps[i]);
            if (cal.get(Calendar.YEAR) != year
                    || cal.get(Calendar.MONTH) != month - 1) continue;
            out[cal.get(Calendar.DAY_OF_MONTH) - 1] += Math.abs(amounts[i]);
        }
        return out;
    }

    /**
     * Each amount's share of the total, in percent (summing to ~100).
     * Negative amounts count as 0. All zeros when the total is 0;
     * empty array for null/empty input.
     */
    public static double[] categoryShares(double[] amounts) {
        if (amounts == null || amounts.length == 0) return new double[0];
        double total = 0.0;
        for (double a : amounts) total += Math.max(0.0, a);
        double[] out = new double[amounts.length];
        if (total <= 0) return out;
        for (int i = 0; i < amounts.length; i++) {
            out[i] = Math.max(0.0, amounts[i]) / total * 100.0;
        }
        return out;
    }

    /**
     * Period-over-period change in percent （环比/同比）:
     * (current - previous) / |previous| * 100.
     * Boundary previous == 0 (undefined mathematically) is defined as:
     * 0 when current is also 0, +100 when current &gt; 0, -100 when
     * current &lt; 0 — a capped sentinel the UI can display as-is.
     */
    public static double yoyChange(double current, double previous) {
        if (previous == 0) {
            if (current == 0) return 0.0;
            return current > 0 ? 100.0 : -100.0;
        }
        return (current - previous) / Math.abs(previous) * 100.0;
    }

    // ==================================================================
    // Search summary / reimbursement / asset balance
    // ==================================================================

    /** Summary of a filtered entry list （搜索汇总）. */
    public static class Summary {
        public int count;           // income + expense rows counted
        public double totalExpense; // sum of 支出 amounts (>= 0)
        public double totalIncome;  // sum of 收入 amounts (>= 0)
        public double balance;      // totalIncome - totalExpense
    }

    /**
     * Summarize parallel amount/direction arrays. Only "支出" and "收入"
     * rows are counted (amounts as absolute values); transfer rows
     * （转账/内部转账/充值/anything else) are excluded entirely,
     * including from {@code count}. Null arrays yield a zero summary.
     */
    public static Summary summarize(double[] amounts, String[] directions) {
        Summary s = new Summary();
        if (amounts == null || directions == null) return s;
        int n = Math.min(amounts.length, directions.length);
        for (int i = 0; i < n; i++) {
            if ("支出".equals(directions[i])) {
                s.count++;
                s.totalExpense += Math.abs(amounts[i]);
            } else if ("收入".equals(directions[i])) {
                s.count++;
                s.totalIncome += Math.abs(amounts[i]);
            }
        }
        s.balance = s.totalIncome - s.totalExpense;
        return s;
    }

    /** Reimbursement totals （报销汇总）. */
    public static class ReimburseSummary {
        public int pendingCount;
        public double pendingAmount; // 待报销
        public int doneCount;
        public double doneAmount;    // 已报销
        public double totalAmount;   // pending + done
    }

    /**
     * Summarize reimbursement rows by status string: a status containing
     * "已" counts as reimbursed （已报销）, containing "待" counts as
     * pending （待报销）; any other/null status is ignored. Amounts are
     * taken as absolute values.
     */
    public static ReimburseSummary reimburseSummary(double[] amounts,
                                                    String[] statuses) {
        ReimburseSummary r = new ReimburseSummary();
        if (amounts == null || statuses == null) return r;
        int n = Math.min(amounts.length, statuses.length);
        for (int i = 0; i < n; i++) {
            String st = statuses[i];
            if (st == null) continue;
            if (st.contains("已")) {
                r.doneCount++;
                r.doneAmount += Math.abs(amounts[i]);
            } else if (st.contains("待")) {
                r.pendingCount++;
                r.pendingAmount += Math.abs(amounts[i]);
            }
        }
        r.totalAmount = r.pendingAmount + r.doneAmount;
        return r;
    }

    /** Same, with a boolean reimbursed flag per row (true = 已报销）. */
    public static ReimburseSummary reimburseSummary(double[] amounts,
                                                    boolean[] reimbursed) {
        ReimburseSummary r = new ReimburseSummary();
        if (amounts == null || reimbursed == null) return r;
        int n = Math.min(amounts.length, reimbursed.length);
        for (int i = 0; i < n; i++) {
            if (reimbursed[i]) {
                r.doneCount++;
                r.doneAmount += Math.abs(amounts[i]);
            } else {
                r.pendingCount++;
                r.pendingAmount += Math.abs(amounts[i]);
            }
        }
        r.totalAmount = r.pendingAmount + r.doneAmount;
        return r;
    }

    /** Amount still waiting for reimbursement （待报销总额）. */
    public static double pendingReimbursement(double[] amounts, String[] statuses) {
        return reimburseSummary(amounts, statuses).pendingAmount;
    }

    /**
     * Asset balance from an opening balance and entry rows:
     * initial + income - expense. Transfer rows （转账/内部转账/充值）
     * do not move the balance.
     */
    public static double assetBalance(double initial, double[] amounts,
                                      String[] directions) {
        Summary s = summarize(amounts, directions);
        return initial + s.totalIncome - s.totalExpense;
    }

    /** Asset balance from pre-aggregated totals: initial + income - expense. */
    public static double assetBalance(double initial, double totalIncome,
                                      double totalExpense) {
        return initial + totalIncome - totalExpense;
    }
}
