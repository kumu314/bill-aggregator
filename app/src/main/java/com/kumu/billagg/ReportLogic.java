package com.kumu.billagg;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * v22 report-page pure logic (JVM-testable): vivid category palette,
 * nice Y-axis ceiling, sparse X labels, month-over-month difference
 * badges, stacked-area cumulative points and daily-table ordering.
 * No Android imports so tests can run on the JVM.
 */
public final class ReportLogic {

    private ReportLogic() { }

    /** Chart modes shared with the report page. */
    public static final int MODE_EXPENSE = 0, MODE_INCOME = 1, MODE_ALL = 2;
    /** Chart types. */
    public static final int TYPE_BAR = 0, TYPE_LINE = 1;

    /**
     * High-saturation category palette, assigned by rank. The same
     * colour is used for the donut slice, its outside label, the
     * ranking icon disc and the ranking progress bar.
     */
    public static final int[] PALETTE = {
            0xFFFF9F2E, // orange
            0xFFFF5A3C, // red-orange
            0xFF2ECC71, // green
            0xFF1ABC9C, // teal
            0xFF3B82F6, // blue
            0xFF38BDF8, // sky
            0xFF8B5CF6, // violet
            0xFFEC4899, // pink
            0xFFFACC15, // yellow
            0xFF84CC16, // lime
            0xFFF43F5E, // rose
            0xFF06B6D4, // cyan
    };

    public static int colorForRank(int rank) {
        int n = PALETTE.length;
        return PALETTE[((rank % n) + n) % n];
    }

    /**
     * Nice Y-axis ceiling for 5 intervals: the step is rounded up to
     * 1 / 1.5 / 2 / 2.5 / 3 / 4 / 5 / 6 / 8 / 10 x 10^k so ticks read 0,20,40,60,80,100
     * style. Non-positive input gets a harmless default ceiling.
     */
    public static double niceTop(double maxValue) {
        if (!(maxValue > 0)) return 100.0;
        double rawStep = maxValue / 5.0;
        double mag = Math.pow(10.0, Math.floor(Math.log10(rawStep)));
        double norm = rawStep / mag;
        double stepNorm;
        if (norm <= 1.0) stepNorm = 1.0;
        else if (norm <= 1.5) stepNorm = 1.5;
        else if (norm <= 2.0) stepNorm = 2.0;
        else if (norm <= 2.5) stepNorm = 2.5;
        else if (norm <= 3.0) stepNorm = 3.0;
        else if (norm <= 4.0) stepNorm = 4.0;
        else if (norm <= 5.0) stepNorm = 5.0;
        else if (norm <= 6.0) stepNorm = 6.0;
        else if (norm <= 8.0) stepNorm = 8.0;
        else stepNorm = 10.0;
        double top = stepNorm * mag * 5.0;
        // Floating point guard: ceiling must cover the max.
        if (top < maxValue) top += stepNorm * mag;
        return top;
    }

    /** The 6 tick values 0..top for the Y axis. */
    public static double[] yTicks(double maxValue) {
        double top = niceTop(maxValue);
        double[] ticks = new double[6];
        for (int i = 0; i < 6; i++) ticks[i] = top * i / 5.0;
        return ticks;
    }

    /** Tick label: integers plain, fractions trimmed (2.5 stays 2.5). */
    public static String tickLabel(double v) {
        if (v == Math.floor(v) && Math.abs(v) < 100000) {
            return String.format(Locale.CHINA, "%.0f", v);
        }
        String s = String.format(Locale.CHINA, "%.2f", v);
        s = s.replaceAll("0+$", "").replaceAll("\\.$", "");
        return s;
    }

    /**
     * Sparse X-axis label indices: first, middle, last only, so a
     * 31-day month labels 12-01 / 12-16 / 12-31 and a 12-month year
     * labels 1月 / 6月 / 12月. Small series label everything.
     */
    public static int[] sparseXIndices(int n) {
        if (n <= 0) return new int[0];
        if (n <= 3) {
            int[] all = new int[n];
            for (int i = 0; i < n; i++) all[i] = i;
            return all;
        }
        return new int[]{0, (n - 1) / 2, n - 1};
    }

    public static boolean isSparseX(int index, int n) {
        for (int i : sparseXIndices(n)) if (i == index) return true;
        return false;
    }

    /** Month-over-month difference in cents (current - previous). */
    public static long momDiffCents(long currentCents, long previousCents) {
        return currentCents - previousCents;
    }

    /**
     * Badge text for the ranking row: triangle + absolute difference
     * amount with two decimals, no currency symbol (reference style).
     * Zero difference shows a dash.
     */
    public static String momBadge(long diffCents) {
        if (diffCents == 0) return "— 0.00";
        String arrow = diffCents > 0 ? "▲" : "▼";
        return arrow + String.format(Locale.CHINA, "%,.2f",
                Math.abs(diffCents) / 100.0);
    }

    /** True when the badge should use the "up" (red) styling. */
    public static boolean momUp(long diffCents) {
        return diffCents > 0;
    }

    /** Plain amount without currency symbol, e.g. -386.68 / 1,234.50. */
    public static String plainMoney(long cents) {
        return (cents < 0 ? "-" : "")
                + String.format(Locale.CHINA, "%,.2f", Math.abs(cents) / 100.0);
    }

    /**
     * Stacked-area cumulative tops for the line chart.
     * Expense mode: expense series only. Income mode: income only.
     * All mode: expense at the bottom, income stacked on top, so the
     * returned top line is expense+income and the expense line is the
     * boundary between the two filled bands.
     *
     * @return {bottomSeries, topSeries}; bottomSeries is expense in
     *         expense/all modes and zeros in income mode.
     */
    public static double[][] stackedSeries(double[] expense, double[] income,
                                           int mode) {
        int n = Math.max(expense == null ? 0 : expense.length,
                income == null ? 0 : income.length);
        double[] bottom = new double[n];
        double[] top = new double[n];
        for (int i = 0; i < n; i++) {
            double out = expense != null && i < expense.length
                    ? Math.max(0, expense[i]) : 0;
            double in = income != null && i < income.length
                    ? Math.max(0, income[i]) : 0;
            if (mode == MODE_INCOME) {
                bottom[i] = 0;
                top[i] = in;
            } else if (mode == MODE_ALL) {
                bottom[i] = out;
                top[i] = out + in;
            } else {
                bottom[i] = out;
                top[i] = out;
            }
        }
        return new double[][]{bottom, top};
    }

    /** Largest value the Y axis must cover for the given mode/type. */
    public static double chartMax(double[] expense, double[] income,
                                  int mode, int type) {
        double max = 0;
        int n = Math.max(expense == null ? 0 : expense.length,
                income == null ? 0 : income.length);
        for (int i = 0; i < n; i++) {
            double out = expense != null && i < expense.length
                    ? Math.max(0, expense[i]) : 0;
            double in = income != null && i < income.length
                    ? Math.max(0, income[i]) : 0;
            double v;
            if (mode == MODE_EXPENSE) v = out;
            else if (mode == MODE_INCOME) v = in;
            else v = type == TYPE_LINE ? out + in : Math.max(out, in);
            if (v > max) max = v;
        }
        return max;
    }

    /**
     * Daily-table row indices: only buckets with data, newest first.
     */
    public static int[] dailyTableOrder(long[] expenseCents, long[] incomeCents) {
        List<Integer> idx = new ArrayList<>();
        int n = Math.max(expenseCents == null ? 0 : expenseCents.length,
                incomeCents == null ? 0 : incomeCents.length);
        for (int i = n - 1; i >= 0; i--) {
            long out = expenseCents != null && i < expenseCents.length
                    ? expenseCents[i] : 0;
            long in = incomeCents != null && i < incomeCents.length
                    ? incomeCents[i] : 0;
            if (out != 0 || in != 0) idx.add(i);
        }
        int[] out = new int[idx.size()];
        for (int i = 0; i < idx.size(); i++) out[i] = idx.get(i);
        return out;
    }

    /** Donut outside labels hide below 2% (reference behaviour). */
    public static boolean donutLabelVisible(double fraction) {
        return fraction >= 0.02;
    }

    /** Clamp a tooltip's left edge inside the chart width. */
    public static float clampTooltipLeft(float centerX, float tooltipW,
                                         float chartW, float margin) {
        float left = centerX - tooltipW / 2f;
        float maxLeft = chartW - tooltipW - margin;
        if (maxLeft < margin) return margin;
        return Math.max(margin, Math.min(left, maxLeft));
    }
}
