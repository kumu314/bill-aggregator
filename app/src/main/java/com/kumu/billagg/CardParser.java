package com.kumu.billagg;

import java.util.Calendar;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure-Java (no Android deps) logic for structured campus-card entries
 * extracted from the WebView DOM, so it can be unit-tested on the JVM.
 */
public class CardParser {

    public static class Entry {
        public String title;
        public long amountCents;      // absolute value
        public boolean income;        // true = 收入, false = 支出
        public String method;         // e.g. 二维码支付 / 充值 (may be "")
        public String timeText;       // raw time text from page (may be "")
        public long ts;               // parsed epoch millis, -1 if unparseable
        public boolean timeConfirmed; // false -> caller should mark 时间待确认
        public String category;
        public String note;
        public String rawBlock;
    }

    private static final Pattern SIGNED_AMT = Pattern.compile("^\\s*([+-])\\s*(\\d+(?:\\.\\d{1,2})?)\\s*$");
    private static final Pattern TIME_TODAY = Pattern.compile("今天\\s*(\\d{1,2}):(\\d{2})");
    private static final Pattern TIME_YDAY = Pattern.compile("昨天\\s*(\\d{1,2}):(\\d{2})");
    private static final Pattern TIME_FULL = Pattern.compile("(\\d{4})-(\\d{1,2})-(\\d{1,2})\\s*(\\d{1,2}):(\\d{2})");
    private static final Pattern TIME_MD = Pattern.compile("(\\d{1,2})-(\\d{1,2})\\s*(\\d{1,2}):(\\d{2})");
    private static final Pattern TIME_HM = Pattern.compile("^(\\d{1,2}):(\\d{2})$");

    /** Parse page time text like 今天 12:26 / 昨天 08:00 / 12-03 12:03 / 2026-12-03 12:03. -1 if unknown. */
    public static long parseTimeText(String s, long nowMillis) {
        if (s == null) return -1;
        s = s.trim();
        if (s.isEmpty()) return -1;
        Calendar base = Calendar.getInstance();
        base.setTimeInMillis(nowMillis);
        Matcher m;
        m = TIME_FULL.matcher(s);
        if (m.find()) {
            return make(base, Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)) - 1,
                    Integer.parseInt(m.group(3)), Integer.parseInt(m.group(4)), Integer.parseInt(m.group(5)));
        }
        m = TIME_TODAY.matcher(s);
        if (m.find()) {
            return make(base, base.get(Calendar.YEAR), base.get(Calendar.MONTH), base.get(Calendar.DAY_OF_MONTH),
                    Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)));
        }
        m = TIME_YDAY.matcher(s);
        if (m.find()) {
            Calendar c = (Calendar) base.clone();
            c.add(Calendar.DAY_OF_MONTH, -1);
            return make(c, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH),
                    Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)));
        }
        m = TIME_MD.matcher(s);
        if (m.find()) {
            return make(base, base.get(Calendar.YEAR), Integer.parseInt(m.group(1)) - 1,
                    Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)), Integer.parseInt(m.group(4)));
        }
        m = TIME_HM.matcher(s);
        if (m.matches()) {
            return make(base, base.get(Calendar.YEAR), base.get(Calendar.MONTH), base.get(Calendar.DAY_OF_MONTH),
                    Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)));
        }
        return -1;
    }

    private static long make(Calendar ref, int y, int mon0, int d, int h, int min) {
        Calendar c = (Calendar) ref.clone();
        c.set(Calendar.YEAR, y);
        c.set(Calendar.MONTH, mon0);
        c.set(Calendar.DAY_OF_MONTH, d);
        c.set(Calendar.HOUR_OF_DAY, h);
        c.set(Calendar.MINUTE, min);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    /**
     * Normalize one structured block from the DOM extractor.
     * @return Entry, or null if this block must be excluded (summary header, nav, junk).
     */
    public static Entry normalize(String title, String amountStr, String method, String timeText,
                                  String rawBlock, long nowMillis) {
        String raw = rawBlock == null ? "" : rawBlock;
        String ttl = title == null ? "" : title.trim();
        String mth = method == null ? "" : method.trim();

        // --- exclusions ---
        // Monthly summary header: "本月 支出 ¥122.20 收入 ¥100.00"
        if (raw.contains("本月") || ttl.contains("本月")) return null;
        if (raw.contains("支出 ¥") || raw.contains("支出￥") || raw.contains("收入 ¥") || raw.contains("收入￥")) return null;
        if (raw.contains("支出 ¥") || raw.contains("总支出")) return null;
        // Bottom navigation / page chrome
        if ("账单".equals(ttl) || "统计".equals(ttl) || "账单统计".equals(ttl.replace(" ", ""))) return null;
        if (ttl.isEmpty() && mth.isEmpty()) return null;
        if (ttl.isEmpty()) ttl = mth;
        if (ttl.length() < 2) return null;

        // --- amount (must be signed) ---
        if (amountStr == null) return null;
        Matcher am = SIGNED_AMT.matcher(amountStr.replace("¥", "").replace("￥", "").replace(",", ""));
        if (!am.matches()) return null;
        boolean income = "+".equals(am.group(1));
        double v;
        try { v = Double.parseDouble(am.group(2)); } catch (Exception e) { return null; }
        long cents = Math.round(v * 100);
        if (cents <= 0) return null;

        Entry e = new Entry();
        e.title = ttl.length() > 60 ? ttl.substring(0, 60) : ttl;
        e.amountCents = cents;
        e.income = income;
        e.method = mth;
        e.timeText = timeText == null ? "" : timeText.trim();
        e.rawBlock = raw;

        long ts = parseTimeText(e.timeText, nowMillis);
        if (ts < 0 && !e.timeText.isEmpty()) ts = parseTimeText(raw, nowMillis); // search whole block
        e.timeConfirmed = ts >= 0;
        e.ts = ts >= 0 ? ts : nowMillis;

        // --- category / note ---
        String all = ttl + " " + mth;
        // v14: recharge stays 充值 (excluded from 收支）; keyword
        // categories win （饮品/超市/水果…); canteen consumption becomes
        // 餐饮-早餐/午餐/下午茶/晚餐/夜宵 by payment time.
        e.category = MealInference.cardCategory(all, income, e.ts, e.timeConfirmed);
        StringBuilder note = new StringBuilder();
        if (!mth.isEmpty() && !mth.equals(ttl)) note.append(mth);
        if (!e.timeConfirmed) {
            if (note.length() > 0) note.append(" · ");
            note.append("时间待确认");
        }
        e.note = note.toString();
        return e;
    }
}
