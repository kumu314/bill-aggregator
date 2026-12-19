import com.kumu.billagg.ReplicaLogic;

import java.util.Calendar;
import java.util.List;

/**
 * v15 replica-logic tests: budget, installments （等额本息）, recurring
 * dates (daily/weekly/monthly/yearly/ndays/workday, end never/date/count),
 * seven savings methods, calendar heat, report aggregation, search
 * summary, reimbursement and asset balance. Pure JVM, no Android.
 */
public class TestV15Logic {
    static int pass = 0, fail = 0;

    static void check(String name, boolean cond) {
        if (cond) { pass++; System.out.println("PASS " + name); }
        else { fail++; System.out.println("FAIL " + name); }
    }

    static void eq(String name, String want, String got) {
        check(name + " [" + want + "=" + got + "]",
                want == null ? got == null : want.equals(got));
    }

    static void near(String name, double want, double got) {
        near(name, want, got, 1e-6);
    }

    static void near(String name, double want, double got, double eps) {
        check(name + " [" + want + "~" + got + "]", Math.abs(want - got) <= eps);
    }

    /** Local-time ts at 09:30 on the given date. */
    static long ts(int y, int month1to12, int d) {
        Calendar c = Calendar.getInstance();
        c.set(y, month1to12 - 1, d, 9, 30, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    static String ymd(long ts) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ts);
        return c.get(Calendar.YEAR) + "-" + (c.get(Calendar.MONTH) + 1)
                + "-" + c.get(Calendar.DAY_OF_MONTH);
    }

    static void eqDates(String name, List<Long> got, String... wantYmd) {
        boolean ok = got.size() == wantYmd.length;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < got.size(); i++) {
            if (i > 0) sb.append(",");
            sb.append(ymd(got.get(i)));
            if (ok && !wantYmd[i].equals(ymd(got.get(i)))) ok = false;
        }
        check(name + " [" + sb + "]", ok);
    }

    static double sum(double[] a) {
        double s = 0;
        for (double v : a) s += v;
        return s;
    }

    public static void main(String[] args) {
        // ---- budget ----
        near("remaining normal", 300, ReplicaLogic.remaining(1000, 700));
        near("remaining exact zero", 0, ReplicaLogic.remaining(1000, 1000));
        near("remaining negative over", -50, ReplicaLogic.remaining(1000, 1050));
        near("percentUsed half", 50, ReplicaLogic.percentUsed(1000, 500));
        near("percentUsed over 100 not clamped", 120, ReplicaLogic.percentUsed(1000, 1200));
        near("percentUsed zero total spent>0", 100, ReplicaLogic.percentUsed(0, 10));
        near("percentUsed zero total zero spent", 0, ReplicaLogic.percentUsed(0, 0));
        check("overBudget spent==total false", !ReplicaLogic.overBudget(1000, 1000));
        check("overBudget spent>total true", ReplicaLogic.overBudget(1000, 1000.01));
        check("overBudget zero/zero false", !ReplicaLogic.overBudget(0, 0));
        check("overBudget zero total spent true", ReplicaLogic.overBudget(0, 1));
        check("alert normal <80", ReplicaLogic.budgetAlertLevel(1000, 799) == 0);
        check("alert warning 80", ReplicaLogic.budgetAlertLevel(1000, 800) == 1);
        check("alert warning 100 exact", ReplicaLogic.budgetAlertLevel(1000, 1000) == 1);
        check("alert over", ReplicaLogic.budgetAlertLevel(1000, 1001) == 2);

        // ---- installments ----
        // 12000 over 12 months at 12%/yr: known 等额本息 payment ~1066.19
        near("monthlyPayment 12k/12/12%", 1066.19,
                ReplicaLogic.monthlyPayment(12000, 12, 12), 0.01);
        near("monthlyPayment zero rate", 1000,
                ReplicaLogic.monthlyPayment(12000, 12, 0));
        near("monthlyPayment negative rate as zero", 1000,
                ReplicaLogic.monthlyPayment(12000, 12, -5));
        near("monthlyPayment bad periods", 0, ReplicaLogic.monthlyPayment(12000, 0, 12));
        near("monthlyPayment bad total", 0, ReplicaLogic.monthlyPayment(0, 12, 12));
        double[] sched = ReplicaLogic.scheduleAmounts(12000, 12, 12);
        check("schedule length 12", sched.length == 12);
        near("schedule each ~1066.19", 1066.19, sched[0], 0.01);
        near("schedule sum = principal+interest", 12794.23, sum(sched), 0.05);
        near("totalInterest 12k/12/12%", 794.23,
                ReplicaLogic.totalInterest(12000, 12, 12), 0.05);
        near("totalInterest zero rate", 0, ReplicaLogic.totalInterest(12000, 12, 0));
        double[] third = ReplicaLogic.scheduleAmounts(100, 3, 0);
        check("zero-rate schedule length 3", third.length == 3);
        near("zero-rate 100/3 first", 33.33, third[0]);
        near("zero-rate 100/3 last absorbs residue", 33.34, third[2]);
        near("zero-rate 100/3 sum exact", 100, sum(third));
        check("schedule bad input empty",
                ReplicaLogic.scheduleAmounts(0, 12, 12).length == 0);
        double[] byMonthly = ReplicaLogic.scheduleAmountsByMonthly(12000, 12, 1100);
        check("byMonthly length 12", byMonthly.length == 12);
        near("byMonthly each", 1100, byMonthly[0]);
        near("byMonthly sum", 13200, sum(byMonthly));
        near("totalInterestByMonthly", 1200,
                ReplicaLogic.totalInterestByMonthly(12000, 12, 1100));
        near("totalInterestByMonthly underpay clamps 0", 0,
                ReplicaLogic.totalInterestByMonthly(12000, 12, 900));
        near("installmentRemaining after 10 of 12x1100", 2200,
                ReplicaLogic.installmentRemaining(byMonthly, 10));
        near("installmentRemaining all paid", 0,
                ReplicaLogic.installmentRemaining(byMonthly, 12));

        // ---- recurring: daily / weekly / ndays ----
        eqDates("daily count 3 incl start",
                ReplicaLogic.recurringDates(ts(2026, 12, 18), "daily", 1,
                        "count", 0, 3, 0),
                "2026-12-18", "2026-12-19", "2026-12-20");
        eqDates("daily interval 2",
                ReplicaLogic.recurringDates(ts(2026, 12, 18), "daily", 2,
                        "count", 0, 3, 0),
                "2026-12-18", "2026-12-20", "2026-12-22");
        eqDates("weekly count 3",
                ReplicaLogic.recurringDates(ts(2026, 12, 18), "weekly", 1,
                        "count", 0, 3, 0),
                "2026-12-18", "2026-12-25", "2027-1-1");
        eqDates("weekly interval 2",
                ReplicaLogic.recurringDates(ts(2026, 12, 18), "weekly", 2,
                        "count", 0, 3, 0),
                "2026-12-18", "2027-1-1", "2027-1-15");
        eqDates("ndays every 3",
                ReplicaLogic.recurringDates(ts(2026, 12, 18), "ndays", 3,
                        "count", 0, 4, 0),
                "2026-12-18", "2026-12-21", "2026-12-24", "2026-12-27");
        eqDates("ndays interval<=0 as 1",
                ReplicaLogic.recurringDates(ts(2026, 12, 18), "ndays", 0,
                        "count", 0, 2, 0),
                "2026-12-18", "2026-12-19");

        // ---- recurring: monthly across month-end / yearly leap ----
        eqDates("monthly Jan31 clamps then returns",
                ReplicaLogic.recurringDates(ts(2026, 1, 31), "monthly", 1,
                        "count", 0, 4, 0),
                "2026-1-31", "2026-2-28", "2026-3-31", "2026-4-30");
        eqDates("monthly interval 3",
                ReplicaLogic.recurringDates(ts(2026, 1, 15), "monthly", 3,
                        "count", 0, 3, 0),
                "2026-1-15", "2026-4-15", "2026-7-15");
        eqDates("yearly Feb29 leap handling",
                ReplicaLogic.recurringDates(ts(2024, 2, 29), "yearly", 1,
                        "count", 0, 5, 0),
                "2024-2-29", "2025-2-28", "2026-2-28", "2027-2-28", "2028-2-29");

        // ---- recurring: workday skips weekend ----
        // 2026-12-18 is Friday; 19 Sat, 20 Sun, 21 Mon.
        eqDates("workday Fri count5 skips weekend",
                ReplicaLogic.recurringDates(ts(2026, 12, 18), "workday", 1,
                        "count", 0, 5, 0),
                "2026-12-18", "2026-12-21", "2026-12-22",
                "2026-12-23", "2026-12-24");
        eqDates("workday start Saturday -> Monday first",
                ReplicaLogic.recurringDates(ts(2026, 12, 19), "workday", 1,
                        "count", 0, 2, 0),
                "2026-12-21", "2026-12-22");
        eqDates("workday interval 2 every other workday",
                ReplicaLogic.recurringDates(ts(2026, 12, 18), "workday", 2,
                        "count", 0, 3, 0),
                "2026-12-18", "2026-12-22", "2026-12-24");

        // ---- recurring: end types / bounds / cap ----
        eqDates("end date inclusive",
                ReplicaLogic.recurringDates(ts(2026, 12, 18), "daily", 1,
                        "date", ts(2026, 12, 20), 0, 0),
                "2026-12-18", "2026-12-19", "2026-12-20");
        eqDates("end date before start empty",
                ReplicaLogic.recurringDates(ts(2026, 12, 18), "daily", 1,
                        "date", ts(2026, 12, 17), 0, 0));
        eqDates("never bounded by until",
                ReplicaLogic.recurringDates(ts(2026, 12, 18), "weekly", 1,
                        "never", 0, 0, ts(2027, 1, 1)),
                "2026-12-18", "2026-12-25", "2027-1-1");
        eqDates("count also bounded by until",
                ReplicaLogic.recurringDates(ts(2026, 12, 18), "daily", 1,
                        "count", 0, 10, ts(2026, 12, 19)),
                "2026-12-18", "2026-12-19");
        check("count maxCount<=0 empty",
                ReplicaLogic.recurringDates(ts(2026, 12, 18), "daily", 1,
                        "count", 0, 0, 0).isEmpty());
        check("never no until capped 500",
                ReplicaLogic.recurringDates(ts(2026, 12, 18), "daily", 1,
                        "never", 0, 0, 0).size() == 500);
        check("count 1000 capped 500",
                ReplicaLogic.recurringDates(ts(2026, 12, 18), "daily", 1,
                        "count", 0, 1000, 0).size() == 500);
        check("unknown cycle empty",
                ReplicaLogic.recurringDates(ts(2026, 12, 18), "hourly", 1,
                        "count", 0, 3, 0).isEmpty());
        List<Long> a = ReplicaLogic.recurringDates(ts(2026, 12, 18), "monthly", 1,
                "count", 0, 6, 0);
        List<Long> b = ReplicaLogic.recurringDates(ts(2026, 12, 18), "monthly", 1,
                "count", 0, 6, 0);
        check("recurring idempotent", a.equals(b));
        Calendar tod = Calendar.getInstance();
        tod.setTimeInMillis(a.get(1));
        check("recurring keeps time-of-day 09:30",
                tod.get(Calendar.HOUR_OF_DAY) == 9 && tod.get(Calendar.MINUTE) == 30);

        // ---- recurring: nextRecurringAfter ----
        eq("next after start (strict) daily", "2026-12-19",
                ymd(ReplicaLogic.nextRecurringAfter(ts(2026, 12, 18), "daily", 1,
                        ts(2026, 12, 18))));
        eq("next before start is start", "2026-12-18",
                ymd(ReplicaLogic.nextRecurringAfter(ts(2026, 12, 18), "daily", 1,
                        ts(2026, 12, 1))));
        eq("next workday after Friday is Monday", "2026-12-21",
                ymd(ReplicaLogic.nextRecurringAfter(ts(2026, 12, 18), "workday", 1,
                        ts(2026, 12, 18))));
        check("next count exhausted -1",
                ReplicaLogic.nextRecurringAfter(ts(2026, 12, 18), "daily", 1,
                        "count", 0, 2, 0, ts(2026, 12, 19)) == -1L);
        check("next past end date -1",
                ReplicaLogic.nextRecurringAfter(ts(2026, 12, 18), "daily", 1,
                        "date", ts(2026, 12, 20), 0, 0, ts(2026, 12, 20)) == -1L);

        // ---- savings seven methods ----
        check("seven methods listed", ReplicaLogic.SAVINGS_METHODS.length == 7);
        for (String m : ReplicaLogic.SAVINGS_METHODS) {
            check("method has name " + m,
                    !ReplicaLogic.savingsMethodName(m).isEmpty());
            check("method has description " + m,
                    !ReplicaLogic.savingsMethodDescription(m).isEmpty());
        }
        double[] flex = ReplicaLogic.savingsSchedule("flexible", 88);
        check("flexible 1 period", flex.length == 1);
        near("flexible amount=base", 88, flex[0]);
        double[] d365 = ReplicaLogic.savingsSchedule("365", 1);
        check("365 periods", d365.length == 365);
        near("365 day1=base", 1, d365[0]);
        near("365 day365=365base", 365, d365[364]);
        near("365 target base1", 66795, ReplicaLogic.savingsTarget("365", 1));
        near("365 target base0.1 classic ladder", 6679.5,
                ReplicaLogic.savingsTarget("365", 0.1), 1e-6);
        double[] w52 = ReplicaLogic.savingsSchedule("52week", 10);
        check("52week periods", w52.length == 52);
        near("52week first=base", 10, w52[0]);
        near("52week last=52base", 520, w52[51]);
        near("52week target base10", 13780, ReplicaLogic.savingsTarget("52week", 10));
        double[] rev = ReplicaLogic.savingsSchedule("52week_reverse", 10);
        check("52week_reverse periods", rev.length == 52);
        near("52week_reverse first=52base", 520, rev[0]);
        near("52week_reverse last=base", 10, rev[51]);
        near("52week_reverse same target", 13780,
                ReplicaLogic.savingsTarget("52week_reverse", 10));
        check("fixed 12 periods", ReplicaLogic.savingsPeriods("fixed") == 12);
        near("fixed target", 1200, ReplicaLogic.savingsTarget("fixed", 100));
        check("cd12 12 periods", ReplicaLogic.savingsPeriods("cd12") == 12);
        near("cd12 target", 12000, ReplicaLogic.savingsTarget("cd12", 1000));
        check("cd36 36 periods", ReplicaLogic.savingsPeriods("cd36") == 36);
        near("cd36 target", 36000, ReplicaLogic.savingsTarget("cd36", 1000));
        check("unknown method empty schedule",
                ReplicaLogic.savingsSchedule("nope", 100).length == 0);
        near("unknown method target 0", 0, ReplicaLogic.savingsTarget("nope", 100));
        near("negative base clamped", 0, ReplicaLogic.savingsTarget("fixed", -100));
        near("progress half", 50, ReplicaLogic.progressPercent(500, 1000));
        near("progress clamped 100", 100, ReplicaLogic.progressPercent(1500, 1000));
        near("progress negative saved 0", 0, ReplicaLogic.progressPercent(-5, 1000));
        near("progress zero target saved>0", 100, ReplicaLogic.progressPercent(5, 0));
        near("progress zero target zero saved", 0, ReplicaLogic.progressPercent(0, 0));

        // ---- heat level ----
        check("heat 0 amount", ReplicaLogic.heatLevel(0, 100) == 0);
        check("heat negative amount", ReplicaLogic.heatLevel(-5, 100) == 0);
        check("heat max 0", ReplicaLogic.heatLevel(50, 0) == 0);
        check("heat 25% boundary level1", ReplicaLogic.heatLevel(25, 100) == 1);
        check("heat just over 25% level2", ReplicaLogic.heatLevel(25.01, 100) == 2);
        check("heat 50% boundary level2", ReplicaLogic.heatLevel(50, 100) == 2);
        check("heat 75% boundary level3", ReplicaLogic.heatLevel(75, 100) == 3);
        check("heat 100% level4", ReplicaLogic.heatLevel(100, 100) == 4);
        check("heat over max level4", ReplicaLogic.heatLevel(150, 100) == 4);

        // ---- report aggregation ----
        long[] tsArr = {
                ts(2026, 12, 1), ts(2026, 12, 1), ts(2026, 12, 18),
                ts(2026, 12, 18), ts(2026, 11, 30), ts(2027, 1, 1)};
        double[] amtArr = {10, 5, 20, 1000, 99, 99};
        String[] dirArr = {"支出", "支出", "支出", "收入", "支出", "支出"};
        double[] daily = ReplicaLogic.dailyTotals(tsArr, amtArr, dirArr, 2026, 12);
        check("dailyTotals Dec length 31", daily.length == 31);
        near("dailyTotals day1 sums expenses", 15, daily[0]);
        near("dailyTotals day18 expense only", 20, daily[17]);
        near("dailyTotals empty day 0", 0, daily[1]);
        double[] dailyIn = ReplicaLogic.dailyTotals(tsArr, amtArr, dirArr,
                2026, 12, "收入");
        near("dailyTotals income variant day18", 1000, dailyIn[17]);
        check("dailyTotals Feb 2026 length 28",
                ReplicaLogic.dailyTotals(null, null, null, 2026, 2).length == 28);
        check("dailyTotals Feb 2024 leap length 29",
                ReplicaLogic.dailyTotals(null, null, null, 2024, 2).length == 29);

        double[] shares = ReplicaLogic.categoryShares(new double[]{50, 30, 20});
        near("shares 50", 50, shares[0]);
        near("shares 30", 30, shares[1]);
        near("shares sum 100", 100, sum(shares));
        double[] zeroShares = ReplicaLogic.categoryShares(new double[]{0, 0});
        near("shares zero total all zero", 0, sum(zeroShares));
        check("shares null empty",
                ReplicaLogic.categoryShares(null).length == 0);

        near("yoy +50%", 50, ReplicaLogic.yoyChange(150, 100));
        near("yoy -50%", -50, ReplicaLogic.yoyChange(50, 100));
        near("yoy flat", 0, ReplicaLogic.yoyChange(100, 100));
        near("yoy prev0 cur>0 defined 100", 100, ReplicaLogic.yoyChange(50, 0));
        near("yoy prev0 cur0 defined 0", 0, ReplicaLogic.yoyChange(0, 0));
        near("yoy prev0 cur<0 defined -100", -100, ReplicaLogic.yoyChange(-50, 0));

        // ---- search summary ----
        ReplicaLogic.Summary s = ReplicaLogic.summarize(
                new double[]{10, 20, 100, 500, 30},
                new String[]{"支出", "支出", "收入", "内部转账", "充值"});
        check("summarize count excludes transfers", s.count == 3);
        near("summarize totalExpense", 30, s.totalExpense);
        near("summarize totalIncome", 100, s.totalIncome);
        near("summarize balance", 70, s.balance);
        ReplicaLogic.Summary empty = ReplicaLogic.summarize(null, null);
        check("summarize null zero", empty.count == 0 && empty.balance == 0);

        // ---- reimbursement ----
        ReplicaLogic.ReimburseSummary r = ReplicaLogic.reimburseSummary(
                new double[]{100, 50, 200, 999},
                new String[]{"待报销", "已报销", "待报销", "无需报销"});
        check("reimburse pending count", r.pendingCount == 2);
        near("reimburse pending amount", 300, r.pendingAmount);
        check("reimburse done count", r.doneCount == 1);
        near("reimburse done amount", 50, r.doneAmount);
        near("reimburse total", 350, r.totalAmount);
        near("pendingReimbursement helper", 300, ReplicaLogic.pendingReimbursement(
                new double[]{100, 50, 200},
                new String[]{"待报销", "已报销", "待报销"}));
        ReplicaLogic.ReimburseSummary rb = ReplicaLogic.reimburseSummary(
                new double[]{100, 50}, new boolean[]{false, true});
        near("reimburse boolean pending", 100, rb.pendingAmount);
        near("reimburse boolean done", 50, rb.doneAmount);

        // ---- asset balance ----
        near("assetBalance rows transfer excluded", 1070,
                ReplicaLogic.assetBalance(1000,
                        new double[]{10, 20, 100, 500},
                        new String[]{"支出", "支出", "收入", "内部转账"}));
        near("assetBalance totals overload", 1070,
                ReplicaLogic.assetBalance(1000, 100, 30));
        near("assetBalance can go negative", -50,
                ReplicaLogic.assetBalance(0, 0, 50));

        System.out.println("TestV15Logic: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
