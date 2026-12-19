package com.kumu.billagg;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/** v34 calendar page pure logic: Monday-first grid, cell amount lines,
 *  solar terms, selected-day entry preset, one-line month summary. */
public final class CalendarLogic {
    private CalendarLogic() {}

    /** Blank cells before day 1 in a Monday-first grid (Mon=0 .. Sun=6). */
    public static int mondayLead(int year, int month1to12) {
        Calendar c = Calendar.getInstance();
        c.set(year, month1to12 - 1, 1, 0, 0, 0);
        c.set(Calendar.MILLISECOND, 0);
        int dow = c.get(Calendar.DAY_OF_WEEK); // 1=Sun .. 7=Sat
        return (dow + 5) % 7;
    }

    /** Compact yuan for a calendar cell: whole yuan as integer, small
     *  amounts keep cents (34.04 / 7.5), >=100 yuan rounds to integer so
     *  the sign + digits always fit; direction is never dropped. */
    public static String compactYuan(long cents) {
        long abs = Math.abs(cents);
        long yuan = abs / 100;
        int rem = (int) (abs % 100);
        if (rem == 0 || yuan >= 100) return String.valueOf(Math.round(abs / 100.0));
        if (rem % 10 == 0) return yuan + "." + (rem / 10);
        return String.format(Locale.CHINA, "%d.%02d", yuan, rem);
    }

    /** Amount lines for one day cell. Mode: 0 收&支 1 结余 2 收入 3 支出.
     *  收&支 with both directions returns two lines ("-144", "+100") so
     *  neither is truncated (v33 screenshot showed "-144 +1…"). */
    public static List<String> cellAmountLines(int mode, long inCents, long outCents) {
        List<String> lines = new ArrayList<>();
        if (mode == 0) {
            if (outCents > 0) lines.add("-" + compactYuan(outCents));
            if (inCents > 0) lines.add("+" + compactYuan(inCents));
        } else if (mode == 1) {
            long bal = inCents - outCents;
            if (bal != 0) lines.add((bal > 0 ? "+" : "-") + compactYuan(bal));
        } else if (mode == 2) {
            if (inCents > 0) lines.add("+" + compactYuan(inCents));
        } else {
            if (outCents > 0) lines.add("-" + compactYuan(outCents));
        }
        return lines;
    }

    /** One-line month summary inside the calendar card (no wrap):
     *  "月收入:66.20  月支出:452.88  月结余:-386.68". */
    public static String monthSummaryLine(long inCents, long outCents) {
        return "月收入:" + yuan2(inCents)
                + "  月支出:" + yuan2(outCents)
                + "  月结余:" + yuan2(inCents - outCents);
    }

    private static String yuan2(long cents) {
        long abs = Math.abs(cents);
        return (cents < 0 ? "-" : "")
                + String.format(Locale.CHINA, "%d.%02d", abs / 100, abs % 100);
    }

    /** Entry timestamp preset for the selected calendar day: today keeps
     *  the current time; any other day (past or future 预记） takes the
     *  current clock time on that date, shown honestly in the capsule. */
    public static long presetEntryTs(long selectedDayStart, long now) {
        Calendar sel = Calendar.getInstance();
        sel.setTimeInMillis(selectedDayStart);
        Calendar cur = Calendar.getInstance();
        cur.setTimeInMillis(now);
        if (sel.get(Calendar.YEAR) == cur.get(Calendar.YEAR)
                && sel.get(Calendar.DAY_OF_YEAR) == cur.get(Calendar.DAY_OF_YEAR)) {
            return now;
        }
        sel.set(Calendar.HOUR_OF_DAY, cur.get(Calendar.HOUR_OF_DAY));
        sel.set(Calendar.MINUTE, cur.get(Calendar.MINUTE));
        sel.set(Calendar.SECOND, 0);
        sel.set(Calendar.MILLISECOND, 0);
        return sel.getTimeInMillis();
    }

    /** Double-tap on the same day cell within 350ms opens entry directly. */
    public static boolean isDoubleTap(long lastTapMs, long lastDayStart,
                                      long nowMs, long dayStart) {
        return lastDayStart == dayStart && nowMs - lastTapMs >= 0
                && nowMs - lastTapMs <= 350;
    }

    /** Same day-of-month in the target month, clamped (Jan 31 -> Feb 28). */
    public static int clampedDay(int dayOfMonth, int daysInTargetMonth) {
        return Math.max(1, Math.min(dayOfMonth, daysInTargetMonth));
    }

    private static final String[] SOLAR_TERMS = {
            "小寒", "大寒", "立春", "雨水", "惊蛰", "春分",
            "清明", "谷雨", "立夏", "小满", "芒种", "夏至",
            "小暑", "大暑", "立秋", "处暑", "白露", "秋分",
            "寒露", "霜降", "立冬", "小雪", "大雪", "冬至"};

    /** Solar term falling on this date (China time), or "". Low-precision
     *  solar ecliptic longitude; a term belongs to the calendar day during
     *  which the sun crosses its 15-degree boundary. Matches published
     *  2026 dates （立春 2/4, 夏至 6/21, 大雪 12/7, 冬至 12/22). */
    public static String solarTerm(int year, int month1to12, int day) {
        // End of this China-time day in UTC millis: 16:00 UTC.
        Calendar end = Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"));
        end.set(year, month1to12 - 1, day, 16, 0, 0);
        end.set(Calendar.MILLISECOND, 0);
        double a = solarLongitude(end.getTimeInMillis() - 86400000L);
        double b = solarLongitude(end.getTimeInMillis());
        double span = mod360(b - a);
        for (int i = 0; i < 24; i++) {
            double boundary = (285 + 15 * i) % 360;
            double dist = mod360(boundary - a);
            if (dist > 0 && dist <= span) return SOLAR_TERMS[i];
        }
        return "";
    }

    private static double solarLongitude(long utcMillis) {
        double n = (utcMillis - 946728000000L) / 86400000.0; // days since J2000.0
        double meanLong = 280.460 + 0.9856474 * n;
        double anomaly = Math.toRadians(357.528 + 0.9856003 * n);
        return mod360(meanLong + 1.915 * Math.sin(anomaly)
                + 0.020 * Math.sin(2 * anomaly));
    }

    private static double mod360(double v) {
        double r = v % 360;
        return r < 0 ? r + 360 : r;
    }
}
