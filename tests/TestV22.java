import com.kumu.billagg.ReportLogic;

import java.util.Arrays;

/** v22 report page: Y axis, sparse X, palette, badges, stacking, table. */
public class TestV22 {
    static int passed = 0;
    static void ok(boolean c, String name) {
        if (!c) throw new AssertionError("FAIL: " + name);
        passed++;
    }
    static void eq(double a, double b, String name) {
        ok(Math.abs(a - b) < 1e-9, name + " " + a + "!=" + b);
    }

    public static void main(String[] a) {
        // Y axis nice ceiling (reference: max ~102 -> 0..100 style steps)
        eq(ReportLogic.niceTop(100), 100, "top100");
        eq(ReportLogic.niceTop(99), 100, "top99");
        eq(ReportLogic.niceTop(51.99), 75, "top51");
        eq(ReportLogic.niceTop(50), 50, "top50");
        eq(ReportLogic.niceTop(144.2), 150, "top144");
        eq(ReportLogic.niceTop(20), 20, "top20");
        eq(ReportLogic.niceTop(21), 25, "top21");
        ok(Math.abs(ReportLogic.niceTop(3) - 3) < 0.01, "top3");
        eq(ReportLogic.niceTop(0), 100, "top0 default");
        eq(ReportLogic.niceTop(-5), 100, "topNeg default");
        eq(ReportLogic.niceTop(12345), 12500, "topBig");
        double[] ticks = ReportLogic.yTicks(102);
        ok(ticks.length == 6, "ticks6");
        eq(ticks[0], 0, "tick0");
        eq(ticks[5], ReportLogic.niceTop(102), "tickTop");
        ok(ReportLogic.tickLabel(100).equals("100"), "tickLabel100");
        ok(ReportLogic.tickLabel(2.5).equals("2.5"), "tickLabel2.5");
        ok(ReportLogic.tickLabel(0).equals("0"), "tickLabel0");

        // Sparse X labels
        ok(Arrays.equals(ReportLogic.sparseXIndices(31), new int[]{0, 15, 30}),
                "sparse31");
        ok(Arrays.equals(ReportLogic.sparseXIndices(12), new int[]{0, 5, 11}),
                "sparse12");
        ok(Arrays.equals(ReportLogic.sparseXIndices(30), new int[]{0, 14, 29}),
                "sparse30");
        ok(Arrays.equals(ReportLogic.sparseXIndices(3), new int[]{0, 1, 2}),
                "sparse3");
        ok(ReportLogic.sparseXIndices(0).length == 0, "sparse0");
        ok(ReportLogic.isSparseX(15, 31) && !ReportLogic.isSparseX(16, 31),
                "isSparse");

        // Vivid palette by rank, consistent + cycling
        ok(ReportLogic.colorForRank(0) == 0xFFFF9F2E, "palette0 orange");
        ok(ReportLogic.colorForRank(1) == 0xFFFF5A3C, "palette1");
        ok(ReportLogic.colorForRank(2) == 0xFF2ECC71, "palette2");
        ok(ReportLogic.colorForRank(12) == ReportLogic.colorForRank(0),
                "palette cycles");
        ok(ReportLogic.colorForRank(-1)
                == ReportLogic.PALETTE[ReportLogic.PALETTE.length - 1],
                "palette negative rank");
        // all palette colours are saturated (not grey/brown): channel spread
        for (int c : ReportLogic.PALETTE) {
            int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
            int spread = Math.max(r, Math.max(g, b))
                    - Math.min(r, Math.min(g, b));
            ok(spread >= 90, "saturated " + Integer.toHexString(c));
        }

        // MoM difference badge (amount, not percent)
        ok(ReportLogic.momDiffCents(26260, 48702) == -22442, "diff neg");
        ok(ReportLogic.momBadge(-22442).equals("▼224.42"),
                "badge down " + ReportLogic.momBadge(-22442));
        ok(ReportLogic.momBadge(7072).equals("▲70.72"), "badge up");
        ok(ReportLogic.momBadge(0).equals("— 0.00"), "badge zero");
        ok(ReportLogic.momUp(1) && !ReportLogic.momUp(0)
                && !ReportLogic.momUp(-1), "momUp");
        ok(ReportLogic.plainMoney(-38668).equals("-386.68"), "plain neg");
        ok(ReportLogic.plainMoney(45288).equals("452.88"), "plain");
        ok(ReportLogic.plainMoney(0).equals("0.00"), "plain zero");
        ok(!ReportLogic.plainMoney(100).contains("¥"), "plain no symbol");

        // Stacked series
        double[] exp = {10, 0, 30};
        double[] inc = {5, 8, 0};
        double[][] all = ReportLogic.stackedSeries(exp, inc,
                ReportLogic.MODE_ALL);
        eq(all[0][0], 10, "stack bottom0");
        eq(all[1][0], 15, "stack top0 = out+in");
        eq(all[0][1], 0, "stack bottom1");
        eq(all[1][1], 8, "stack top1");
        eq(all[1][2], 30, "stack top2");
        double[][] expOnly = ReportLogic.stackedSeries(exp, inc,
                ReportLogic.MODE_EXPENSE);
        eq(expOnly[1][0], 10, "expOnly top");
        double[][] incOnly = ReportLogic.stackedSeries(exp, inc,
                ReportLogic.MODE_INCOME);
        eq(incOnly[0][0], 0, "incOnly bottom zero");
        eq(incOnly[1][1], 8, "incOnly top");
        // negatives clamped
        double[][] neg = ReportLogic.stackedSeries(
                new double[]{-3}, new double[]{-1}, ReportLogic.MODE_ALL);
        eq(neg[1][0], 0, "stack clamp");

        // Chart max: line+all stacks, bar+all takes max of the two
        eq(ReportLogic.chartMax(exp, inc, ReportLogic.MODE_ALL,
                ReportLogic.TYPE_LINE), 30, "max line all");
        eq(ReportLogic.chartMax(new double[]{10}, new double[]{9},
                ReportLogic.MODE_ALL, ReportLogic.TYPE_LINE), 19, "max stacked");
        eq(ReportLogic.chartMax(new double[]{10}, new double[]{9},
                ReportLogic.MODE_ALL, ReportLogic.TYPE_BAR), 10, "max bar all");
        eq(ReportLogic.chartMax(exp, inc, ReportLogic.MODE_EXPENSE,
                ReportLogic.TYPE_BAR), 30, "max expense");
        eq(ReportLogic.chartMax(exp, inc, ReportLogic.MODE_INCOME,
                ReportLogic.TYPE_BAR), 8, "max income");

        // Daily table: descending, zero buckets filtered
        int[] order = ReportLogic.dailyTableOrder(
                new long[]{100, 0, 300, 0, 500},
                new long[]{0, 0, 0, 200, 0});
        ok(Arrays.equals(order, new int[]{4, 3, 2, 0}),
                "table order " + Arrays.toString(order));
        ok(ReportLogic.dailyTableOrder(new long[3], new long[3]).length == 0,
                "table empty");

        // Donut label threshold + tooltip clamp
        ok(ReportLogic.donutLabelVisible(0.02), "donut 2% visible");
        ok(!ReportLogic.donutLabelVisible(0.019), "donut <2% hidden");
        ok(ReportLogic.clampTooltipLeft(10, 120, 360, 4) == 4, "tip left clamp");
        ok(ReportLogic.clampTooltipLeft(350, 120, 360, 4) == 236,
                "tip right clamp");
        ok(ReportLogic.clampTooltipLeft(180, 120, 360, 4) == 120,
                "tip centred");

        System.out.println("TestV22: " + passed + " passed");
    }
}
