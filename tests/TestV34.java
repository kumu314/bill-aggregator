import com.kumu.billagg.CalendarLogic;
import com.kumu.billagg.EntryPageLogic;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Calendar;
import java.util.List;

/** v34 calendar day entry: Monday-first grid, two-line cell amounts,
 *  solar terms, selected-day preset, one-line summary, wiring. */
public class TestV34 {
    static int passed = 0;
    static void ok(boolean c, String name) {
        if (!c) throw new AssertionError("FAIL: " + name);
        passed++;
    }
    static String read(String p) throws Exception {
        return new String(Files.readAllBytes(Paths.get(p)), "UTF-8");
    }
    static long ts(int y, int mo, int d, int h, int mi) {
        Calendar c = Calendar.getInstance();
        c.set(y, mo - 1, d, h, mi, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    public static void main(String[] a) throws Exception {
        // ---- Monday-first lead offset ----
        // 2026-12-01 is a Tuesday -> one blank (Monday) before it.
        ok(CalendarLogic.mondayLead(2026, 12) == 1, "Dec 2026 lead 1");
        // 2026-06-01 is a Monday -> no blank.
        ok(CalendarLogic.mondayLead(2026, 6) == 0, "Jun 2026 lead 0");
        // 2026-02-01 is a Sunday -> six blanks.
        ok(CalendarLogic.mondayLead(2026, 2) == 6, "Feb 2026 lead 6");
        // Cross-check against EntryPageLogic.monthCells (entry date picker).
        int[] cells = EntryPageLogic.monthCells(2026, 12);
        ok(cells[0] == -1 && cells[1] == 1, "monthCells agrees Dec 2026");

        // ---- cell amount lines: both directions, never truncated ----
        List<String> both = CalendarLogic.cellAmountLines(0, 10000, 14432);
        ok(both.size() == 2 && both.get(0).equals("-144")
                && both.get(1).equals("+100"), "both lines: " + both);
        List<String> outOnly = CalendarLogic.cellAmountLines(0, 0, 1200);
        ok(outOnly.size() == 1 && outOnly.get(0).equals("-12"), "out only");
        List<String> inOnly = CalendarLogic.cellAmountLines(0, 5000, 0);
        ok(inOnly.size() == 1 && inOnly.get(0).equals("+50"), "in only");
        ok(CalendarLogic.cellAmountLines(0, 0, 0).isEmpty(), "empty day");
        ok(CalendarLogic.cellAmountLines(1, 10000, 41732).get(0).equals("-317"),
                "balance signed");
        ok(CalendarLogic.cellAmountLines(1, 50000, 10000).get(0).equals("+400"),
                "balance positive signed");
        ok(CalendarLogic.cellAmountLines(1, 10000, 10000).isEmpty(),
                "balance zero empty");
        ok(CalendarLogic.cellAmountLines(2, 6620, 45288).get(0).equals("+66.2"),
                "income mode cents kept");
        ok(CalendarLogic.cellAmountLines(3, 6620, 3404).get(0).equals("-34.04"),
                "expense mode cents kept");
        ok(CalendarLogic.compactYuan(750).equals("7.5"), "compact 7.5");
        ok(CalendarLogic.compactYuan(10184).equals("102"), "compact >=100 rounds");
        ok(CalendarLogic.compactYuan(0).equals("0"), "compact zero");

        // ---- one-line month summary ----
        ok(CalendarLogic.monthSummaryLine(6620, 45288)
                .equals("月收入:66.20  月支出:452.88  月结余:-386.68"),
                "summary line");
        ok(CalendarLogic.monthSummaryLine(10000, 41732)
                .equals("月收入:100.00  月支出:417.32  月结余:-317.32"),
                "summary line screenshot data");
        ok(!CalendarLogic.monthSummaryLine(0, 0).contains("\n"), "summary one line");

        // ---- selected-day entry preset ----
        long now = ts(2026, 12, 19, 13, 41);
        long dec8 = ts(2026, 12, 8, 0, 0);
        long preset = CalendarLogic.presetEntryTs(dec8, now);
        Calendar pc = Calendar.getInstance(); pc.setTimeInMillis(preset);
        ok(pc.get(Calendar.YEAR) == 2026 && pc.get(Calendar.MONTH) == 11
                && pc.get(Calendar.DAY_OF_MONTH) == 8, "preset date Dec 8");
        ok(pc.get(Calendar.HOUR_OF_DAY) == 13 && pc.get(Calendar.MINUTE) == 41,
                "preset keeps clock time");
        ok(EntryPageLogic.dateCapsuleLabel(preset, now).equals("12月8日"),
                "capsule shows 12月8日");
        long today = ts(2026, 12, 19, 0, 0);
        ok(CalendarLogic.presetEntryTs(today, now) == now, "today preset is now");
        ok(EntryPageLogic.dateCapsuleLabel(now, now).equals("今天"), "capsule today");
        long dec30 = ts(2026, 12, 30, 0, 0);
        long future = CalendarLogic.presetEntryTs(dec30, now);
        ok(EntryPageLogic.dateCapsuleLabel(future, now).equals("12月30日"),
                "future day allowed, shown honestly");
        long dec18 = ts(2026, 12, 18, 0, 0);
        ok(EntryPageLogic.dateCapsuleLabel(
                CalendarLogic.presetEntryTs(dec18, now), now).equals("昨天"),
                "capsule yesterday");

        // ---- double tap + month clamp ----
        ok(CalendarLogic.isDoubleTap(1000, dec8, 1300, dec8), "double tap same day");
        ok(!CalendarLogic.isDoubleTap(1000, dec8, 1400, dec8), "too slow");
        ok(!CalendarLogic.isDoubleTap(1000, dec8, 1200, dec18), "different day");
        ok(CalendarLogic.clampedDay(31, 28) == 28, "clamp Feb");
        ok(CalendarLogic.clampedDay(15, 31) == 15, "clamp normal");

        // ---- solar terms (published 2026 dates) ----
        ok(CalendarLogic.solarTerm(2026, 12, 7).equals("大雪"), "大雪 12/7");
        ok(CalendarLogic.solarTerm(2026, 12, 22).equals("冬至"), "冬至 12/22");
        ok(CalendarLogic.solarTerm(2026, 12, 21).equals(""), "冬至 not 12/21");
        ok(CalendarLogic.solarTerm(2026, 2, 4).equals("立春"), "立春 2/4");
        ok(CalendarLogic.solarTerm(2026, 6, 21).equals("夏至"), "夏至 6/21");
        ok(CalendarLogic.solarTerm(2026, 1, 5).equals("小寒"), "小寒 1/5");
        ok(CalendarLogic.solarTerm(2026, 12, 19).equals(""), "plain day no term");
        int terms2026 = 0;
        for (int m = 1; m <= 12; m++) {
            Calendar c = Calendar.getInstance();
            c.set(2026, m - 1, 1);
            int dim = c.getActualMaximum(Calendar.DAY_OF_MONTH);
            for (int d = 1; d <= dim; d++)
                if (!CalendarLogic.solarTerm(2026, m, d).isEmpty()) terms2026++;
        }
        ok(terms2026 == 24, "24 terms in 2026: " + terms2026);

        // ---- wiring audit ----
        String main = read("app/src/main/java/com/kumu/billagg/MainActivity.java");
        ok(main.contains("showEntryForCalendarDay"), "calendar + opens entry");
        ok(main.contains("记选中日一笔"), "plus content description");
        ok(main.contains("calRoundButton(\"今\""), "today button");
        ok(main.contains("returnToCalendar"), "save returns to calendar");
        ok(main.contains("CalendarLogic.mondayLead"), "monday-first wired");
        ok(main.contains("CalendarLogic.cellAmountLines"), "two-line amounts wired");
        ok(main.contains("CalendarLogic.monthSummaryLine"), "summary line wired");
        ok(main.contains("CalendarLogic.solarTerm"), "solar term wired");
        ok(main.contains("calModeCapsule()"), "mode capsule in card");
        ok(main.contains("calSelectedDay = todayStart"), "default today");
        ok(main.contains("聚合账单 v35"), "about v34");
        String manifest = read("app/src/main/AndroidManifest.xml");
        ok(manifest.contains("versionCode=\"35\""), "version 34");
        ok(manifest.contains("versionName=\"35.0\""), "versionName 34.0");
        String build = read("build.sh");
        ok(build.contains("BillAgg-v35.apk") && build.contains("--version-code 35"),
                "build v34");
        ok(read("app/src/main/java/com/kumu/billagg/DbHelper.java")
                .contains("null, 35)"), "db v34 no schema change");

        System.out.println("TestV34 passed " + passed);
    }
}
