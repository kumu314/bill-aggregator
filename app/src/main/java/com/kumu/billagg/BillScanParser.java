package com.kumu.billagg;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure-Java parser for v32 bill scanning: turns the text nodes of a
 * WeChat/Alipay bill-list page (accessibility scan mode) or OCR/pasted
 * screenshot text into preview rows. No Android deps, JVM-testable.
 *
 * 信/达 boundaries, enforced here:
 *  - A row needs a merchant-ish title AND an amount. Amount-only or
 *    title-only fragments are dropped, never completed by guessing.
 *  - Summary/header lines （本月支出/收入合计/余额/筛选…) are excluded,
 *    so a month total can never become a fake transaction (v1 lesson).
 *  - Direction comes from the amount sign when present; unsigned
 *    amounts need an explicit income/expense keyword, otherwise the
 *    row is kept only at low confidence for the user to check.
 *  - Missing time is NOT invented silently: ts falls back to the scan
 *    moment and confidence drops so the preview flags it yellow.
 *  - Date-group headers （2026年12月 / 12月） set year/month context
 *    inherited by following rows that only carry day + time.
 *
 * Row formats handled (node sequence or one OCR line):
 *  商户 | 12月18日 12:30 | -12.00        (WeChat list)
 *  商户 | 12-18 12:30 | -12.00           (Alipay list)
 *  转账-来自张三 | 昨天 09:15 | +50.00
 *  商户 -12.00 12月18日 12:30            (single OCR line)
 *  18日 12:30 under a 2026年12月 header (inherited context)
 */
public class BillScanParser {

    public static final String SRC_WECHAT = "微信";
    public static final String SRC_ALIPAY = "支付宝";
    public static final String DIR_OUT = "支出";
    public static final String DIR_IN = "收入";

    /** confidence: 2 full, 1 one field weak, 0 check-me (yellow). */
    public static class Row {
        public String source;
        public String title;
        public long amountCents; // positive; direction carries sign
        public String direction;
        public long ts;
        public int confidence;
        public String raw = "";

        public Row() { }
        public Row(String source, String title, long amountCents,
                   String direction, long ts, int confidence, String raw) {
            this.source = source; this.title = title;
            this.amountCents = amountCents; this.direction = direction;
            this.ts = ts; this.confidence = confidence;
            this.raw = raw == null ? "" : raw;
        }
        public String dedupKey() {
            return MergeLogic.dedupKey(source, ts, amountCents, title);
        }
        public boolean needsCheck() { return confidence < 2; }
    }

    // Signed amount node: -12.00 / +1,234.50 / -¥12.00 / ￥12.00
    private static final Pattern AMT_NODE = Pattern.compile(
            "^([+-])?\\s*[¥￥]?\\s*(\\d{1,3}(?:,\\d{3})+|\\d+)(?:\\.(\\d{1,2}))?\\s*元?$");
    // Amount embedded in a longer line (OCR single-line rows).
    private static final Pattern AMT_INLINE = Pattern.compile(
            "([+-])\\s*[¥￥]?\\s*(\\d{1,3}(?:,\\d{3})+|\\d+)\\.(\\d{2})(?!\\d)");
    private static final Pattern AMT_INLINE_YEN = Pattern.compile(
            "([+-])?\\s*[¥￥]\\s*(\\d{1,3}(?:,\\d{3})+|\\d+)(?:\\.(\\d{1,2}))?(?!\\d)");

    private static final Pattern TIME_FULL = Pattern.compile(
            "(\\d{4})[-年/](\\d{1,2})[-月/](\\d{1,2})日?\\s*(\\d{1,2}):(\\d{2})");
    private static final Pattern TIME_MD = Pattern.compile(
            "(\\d{1,2})[-月/](\\d{1,2})日?\\s*(\\d{1,2}):(\\d{2})");
    private static final Pattern TIME_DAY = Pattern.compile(
            "^(\\d{1,2})日\\s*(\\d{1,2}):(\\d{2})$");
    private static final Pattern TIME_REL = Pattern.compile(
            "(今天|昨天|前天)\\s*(\\d{1,2}):(\\d{2})");
    private static final Pattern TIME_ONLY = Pattern.compile(
            "^(\\d{1,2}):(\\d{2})$");
    private static final Pattern DATE_ONLY = Pattern.compile(
            "^(\\d{4})[-年/](\\d{1,2})[-月/](\\d{1,2})日?$|^(\\d{1,2})[-月/](\\d{1,2})日?$");
    private static final Pattern HEADER_YM = Pattern.compile(
            "^(\\d{4})年(\\d{1,2})月$|^(\\d{4})-(\\d{1,2})$");
    private static final Pattern HEADER_M = Pattern.compile("^(\\d{1,2})月$");

    private static final String[] EXCLUDE = {
            "本月支出", "本月收入", "支出合计", "收入合计", "总支出", "总收入",
            "累计支出", "累计收入", "账单汇总", "收支汇总", "余额", "可用余额",
            "筛选", "搜索", "全部账单", "账单分类", "交易分类", "月账单",
            "年账单", "下载账单", "常见问题", "查看全部", "没有更多",
            "已显示全部", "加载中", "优惠券", "立减", "话费券", "红包雨",
            "最高可得", "点击领取", "去使用", "待领取", "未领取",
            "请输入", "支付密码", "指纹验证", "面容验证",
            "微信支付账单", "支付宝账单", "账单列表", "交易记录"
    };
    private static final String[] UI_WORDS = {
            "账单", "明细", "首页", "我的", "服务", "钱包", "返回", "完成",
            "确定", "取消", "全部", "支出", "收入", "转账", "红包", "退款",
            "消费", "付款", "收款", "充值", "提现", "其他", "分类"
    };
    private static final String[] INCOME_HINT = {
            "转账-来自", "来自", "收到", "收款", "红包", "退款", "到账",
            "存入", "转入", "收入", "工资", "报销"
    };
    private static final String[] EXPENSE_HINT = {
            "转账给", "转给", "付款", "支付", "消费", "支出", "扣款",
            "充值", "提现", "购买", "缴费"
    };

    static boolean isExcluded(String t) {
        if (t == null) return true;
        String s = t.trim();
        if (s.isEmpty()) return true;
        for (String x : EXCLUDE) if (s.contains(x)) return true;
        return false;
    }

    static boolean isUiWord(String t) {
        String s = t == null ? "" : t.trim();
        for (String x : UI_WORDS) if (x.equals(s)) return true;
        return false;
    }

    /** Amount node -> {sign(-1/0/+1), cents} or null. */
    static long[] amountNode(String t) {
        if (t == null) return null;
        Matcher m = AMT_NODE.matcher(t.trim());
        if (!m.matches()) return null;
        // A bare integer with no sign/¥/decimal is a count or a year,
        // not money (e.g. node "2026" or "3").
        boolean hasDecimal = m.group(3) != null;
        boolean hasSign = m.group(1) != null;
        boolean hasYen = t.contains("¥") || t.contains("￥") || t.contains("元");
        if (!hasDecimal && !hasSign && !hasYen) return null;
        long cents = toCents(m.group(2), m.group(3));
        if (cents <= 0) return null;
        long sign = "-".equals(m.group(1)) ? -1 : ("+".equals(m.group(1)) ? 1 : 0);
        return new long[]{sign, cents};
    }

    static long toCents(String whole, String frac) {
        try {
            long w = Long.parseLong(whole.replace(",", ""));
            long f = 0;
            if (frac != null && !frac.isEmpty()) {
                f = Long.parseLong(frac) * (frac.length() == 1 ? 10 : 1);
            }
            return w * 100 + f;
        } catch (Exception e) { return 0; }
    }

    /** Context carried across a scan: header year/month + last date. */
    static class Ctx {
        int year = -1, month = -1; // from date-group header
        long lastDayStart = -1;    // last explicit date seen
    }

    /** Parse a time node; returns ts or -1. Updates ctx on date headers. */
    static long parseTime(String t, Ctx ctx, long now) {
        if (t == null) return -1;
        String s = t.trim();
        Matcher m = TIME_FULL.matcher(s);
        if (m.find()) {
            long ts = makeTs(i(m, 1), i(m, 2), i(m, 3), i(m, 4), i(m, 5));
            if (ts > 0) ctx.lastDayStart = startOfDay(ts);
            return ts;
        }
        m = TIME_REL.matcher(s);
        if (m.find()) {
            int back = "今天".equals(m.group(1)) ? 0 : ("昨天".equals(m.group(1)) ? 1 : 2);
            Calendar c = Calendar.getInstance();
            c.setTimeInMillis(now);
            c.add(Calendar.DAY_OF_MONTH, -back);
            long ts = makeTs(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1,
                    c.get(Calendar.DAY_OF_MONTH), i(m, 2), i(m, 3));
            if (ts > 0) ctx.lastDayStart = startOfDay(ts);
            return ts;
        }
        m = TIME_MD.matcher(s);
        if (m.find() && !s.contains(":")) return -1;
        if (m.reset().find()) {
            int year = ctx.year > 0 ? ctx.year : yearOf(now);
            long ts = makeTs(year, i(m, 1), i(m, 2), i(m, 3), i(m, 4));
            // A December row scanned in January belongs to last year.
            if (ts > now + 86400000L && ctx.year <= 0) {
                ts = makeTs(year - 1, i(m, 1), i(m, 2), i(m, 3), i(m, 4));
            }
            if (ts > 0) ctx.lastDayStart = startOfDay(ts);
            return ts;
        }
        m = TIME_DAY.matcher(s);
        if (m.matches()) {
            int year = ctx.year > 0 ? ctx.year : yearOf(now);
            int month = ctx.month > 0 ? ctx.month : monthOf(now);
            long ts = makeTs(year, month, i(m, 1), i(m, 2), i(m, 3));
            if (ts > 0) ctx.lastDayStart = startOfDay(ts);
            return ts;
        }
        m = TIME_ONLY.matcher(s);
        if (m.matches() && ctx.lastDayStart > 0) {
            return ctx.lastDayStart + i(m, 1) * 3600000L + i(m, 2) * 60000L;
        }
        return -1;
    }

    /** Date-group header? Updates ctx, returns true if consumed. */
    static boolean consumeHeader(String t, Ctx ctx, long now) {
        if (t == null) return false;
        String s = t.trim();
        Matcher m = HEADER_YM.matcher(s);
        if (m.matches()) {
            ctx.year = m.group(1) != null ? i(m, 1) : i(m, 3);
            ctx.month = m.group(2) != null ? i(m, 2) : i(m, 4);
            ctx.lastDayStart = -1;
            return true;
        }
        m = HEADER_M.matcher(s);
        if (m.matches()) {
            ctx.month = i(m, 1);
            if (ctx.year <= 0) ctx.year = yearOf(now);
            ctx.lastDayStart = -1;
            return true;
        }
        return false;
    }

    static boolean isDateOnly(String t) {
        return t != null && DATE_ONLY.matcher(t.trim()).matches();
    }

    static boolean isTimeNode(String t, Ctx ctx, long now) {
        return parseTime(t, new Ctx(), now) > 0 || TIME_ONLY.matcher(
                t == null ? "" : t.trim()).matches();
    }

    static String directionFor(long sign, String title, String around) {
        if (sign < 0) return DIR_OUT;
        if (sign > 0) return DIR_IN;
        String s = (title == null ? "" : title) + " " + (around == null ? "" : around);
        // 转账-来自X / 收到红包 etc. beat generic 转账.
        for (String h : INCOME_HINT) if (s.contains(h)) {
            if ("红包".equals(h) && (s.contains("发红包") || s.contains("发出"))) continue;
            return DIR_IN;
        }
        for (String h : EXPENSE_HINT) if (s.contains(h)) return DIR_OUT;
        return null; // unknown: caller flags low confidence
    }

    static boolean plausibleTitle(String t) {
        if (t == null) return false;
        String s = t.trim();
        if (s.length() < 2 || s.length() > 40) return false;
        if (isExcluded(s) || isUiWord(s)) return false;
        // v35: 服务通知/正在加载/群名 are window chrome, never a
        // bill row title (2026-12-21 false records).
        if (DupGuardLogic.badMerchantTitle(s)) return false;
        if (amountNode(s) != null) return false;
        if (isDateOnly(s)) return false;
        if (TIME_ONLY.matcher(s).matches()) return false;
        // Long digit runs are order numbers / card tails, not merchants.
        if (s.matches(".*\\d{8,}.*")) return false;
        if (s.matches("^[\\d\\s:：\\-/.]+$")) return false;
        return true;
    }

    /**
     * Parse a node-text sequence (accessibility window, top to bottom).
     * Rows are anchored on amount nodes; title/time are searched in a
     * small window around each amount (list rows are title/time/amount
     * in some order). Duplicate rows within the sequence collapse.
     */
    public static List<Row> parseNodes(List<String> rawTexts, String source, long now) {
        List<Row> out = new ArrayList<>();
        if (rawTexts == null) return out;
        List<String> texts = new ArrayList<>();
        for (String t : rawTexts) {
            if (t == null) continue;
            String s = t.trim();
            if (!s.isEmpty()) texts.add(s);
        }
        Ctx ctx = new Ctx();
        // First pass in order so headers set context before their rows.
        // We still anchor on amounts, scanning forward.
        for (int idx = 0; idx < texts.size(); idx++) {
            String t = texts.get(idx);
            if (consumeHeader(t, ctx, now)) continue;
            long[] amt = amountNode(t);
            if (amt == null) continue;
            // Summary amounts sit next to 支出/收入 labels with no
            // merchant/time row shape; excluded neighbours kill the row.
            String title = null;
            long ts = -1;
            int timeIdx = -1;
            String around = "";
            boolean excludedNeighbour = false;
            // Title: nearest preceding plausible node wins (list rows
            // put merchant above amount); time: nearest either side.
            // Two passes so a following row's merchant never beats
            // this row's own merchant two nodes up (title/time/amount
            // and title/amount/time shapes both occur).
            int[] timeOrder = {idx + 1, idx - 1, idx + 2, idx - 2, idx - 3};
            int[] titleOrder = {idx - 1, idx - 2, idx - 3, idx + 1, idx + 2};
            for (int pass = 0; pass < 2; pass++) {
            for (int j : (pass == 0 ? timeOrder : titleOrder)) {
                if (j < 0 || j >= texts.size()) continue;
                String n = texts.get(j);
                // Never borrow title/time across another amount node:
                // that is how a summary total steals the next row's
                // merchant and becomes a fake transaction.
                boolean crossed = false;
                for (int k = Math.min(idx, j) + 1; k < Math.max(idx, j); k++) {
                    if (amountNode(texts.get(k)) != null) { crossed = true; break; }
                }
                if (crossed) continue;
                if (consumeHeader(n, new Ctx(), now)) continue;
                if (isExcluded(n) && (n.contains("支出") || n.contains("收入")
                        || n.contains("合计") || n.contains("余额"))) {
                    excludedNeighbour = true;
                }
                if (pass == 0) {
                    if (ts < 0) {
                        long pt = parseTime(n, ctx, now);
                        if (pt > 0) { ts = pt; timeIdx = j; }
                    }
                    around += n + " ";
                } else if (title == null && plausibleTitle(n)
                        // v35: row time already sits above the amount,
                        // so a title below belongs to the next row;
                        // borrowing it turned chrome rows into copies
                        // of the next merchant.
                        && !(j > idx && timeIdx >= 0 && timeIdx < idx)
                        && parseTime(n, new Ctx(), now) < 0) {
                    title = n;
                }
            }
            }
            if (excludedNeighbour) continue;
            if (title == null) continue;
            String dir = directionFor(amt[0], title, around);
            int conf = 2;
            if (dir == null) { dir = DIR_OUT; conf = 0; }
            if (ts < 0) { ts = now; conf = Math.min(conf, 0); }
            if (amt[0] == 0 && conf == 2) conf = 1;
            addDedup(out, new Row(source, title, amt[1], dir, ts, conf,
                    title + " " + t));
        }
        return out;
    }

    /**
     * Parse OCR / pasted screenshot text: one row per line when the
     * line carries title+amount(+time), else fall back to treating
     * lines as a node sequence (screenshot OCR often splits a row
     * into title / time / amount lines).
     */
    public static List<Row> parseOcrText(String text, String source, long now) {
        List<Row> out = new ArrayList<>();
        if (text == null || text.trim().isEmpty()) return out;
        String[] lines = text.split("\\r?\\n");
        Ctx ctx = new Ctx();
        List<String> leftover = new ArrayList<>();
        for (String line : lines) {
            String s = line.trim();
            if (s.isEmpty()) continue;
            if (consumeHeader(s, ctx, now)) continue;
            if (isExcluded(s) && !AMT_INLINE.matcher(s).find()) continue;
            Row r = parseInlineLine(s, source, ctx, now);
            if (r != null) addDedup(out, r);
            else leftover.add(s);
        }
        // Rows OCR split across lines: re-run as node sequence, but
        // only keep rows not already found inline.
        if (!leftover.isEmpty()) {
            for (Row r : parseNodes(leftover, source, now)) {
                r.confidence = Math.min(r.confidence, 1); // OCR split = weaker
                addDedup(out, r);
            }
        }
        return out;
    }

    /** One OCR line: 商户 -12.00 12月18日 12:30 (any order). */
    static Row parseInlineLine(String s, String source, Ctx ctx, long now) {
        Matcher m = AMT_INLINE.matcher(s);
        long sign = 0, cents = 0;
        int amtStart = -1, amtEnd = -1;
        if (m.find()) {
            sign = "-".equals(m.group(1)) ? -1 : 1;
            cents = toCents(m.group(2), m.group(3));
            amtStart = m.start(); amtEnd = m.end();
        } else {
            m = AMT_INLINE_YEN.matcher(s);
            if (!m.find()) return null;
            sign = "-".equals(m.group(1)) ? -1 : ("+".equals(m.group(1)) ? 1 : 0);
            cents = toCents(m.group(2), m.group(3));
            amtStart = m.start(); amtEnd = m.end();
        }
        if (cents <= 0) return null;
        String rest = (s.substring(0, amtStart) + " " + s.substring(amtEnd)).trim();
        long ts = parseTime(rest, ctx, now);
        // Strip the time fragment out of the title.
        String title = rest
                .replaceAll("(\\d{4}[-年/])?\\d{1,2}[-月/]\\d{1,2}日?\\s*\\d{1,2}:\\d{2}", " ")
                .replaceAll("(今天|昨天|前天)\\s*\\d{1,2}:\\d{2}", " ")
                .replaceAll("\\d{1,2}:\\d{2}", " ")
                .replaceAll("[|｜·•]+", " ")
                .replaceAll("\\s+", " ").trim();
        if (!plausibleTitle(title)) return null;
        String dir = directionFor(sign, title, s);
        int conf = 2;
        if (dir == null) { dir = DIR_OUT; conf = 0; }
        if (ts < 0) { ts = now; conf = 0; }
        if (sign == 0 && conf == 2) conf = 1;
        return new Row(source, title, cents, dir, ts, conf, s);
    }

    static void addDedup(List<Row> out, Row r) {
        for (Row e : out) if (e.dedupKey().equals(r.dedupKey())) return;
        out.add(r);
    }

    /** Merge newly scanned rows into a session list (dedup by key). */
    public static int mergeInto(List<Row> session, List<Row> fresh) {
        int added = 0;
        for (Row r : fresh) {
            boolean dup = false;
            for (Row e : session) if (e.dedupKey().equals(r.dedupKey())) { dup = true; break; }
            if (!dup) { session.add(r); added++; }
        }
        return added;
    }

    public static long[] totals(List<Row> rows) { // {outCents, inCents, checkCount}
        long out = 0, in = 0, check = 0;
        for (Row r : rows) {
            if (DIR_IN.equals(r.direction)) in += r.amountCents;
            else out += r.amountCents;
            if (r.needsCheck()) check++;
        }
        return new long[]{out, in, check};
    }

    // ---- session persistence (pure encode/decode, TSV escaped) ----

    public static String encode(List<Row> rows) {
        StringBuilder sb = new StringBuilder();
        for (Row r : rows) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(esc(r.source)).append('\t')
              .append(esc(r.title)).append('\t')
              .append(r.amountCents).append('\t')
              .append(esc(r.direction)).append('\t')
              .append(r.ts).append('\t')
              .append(r.confidence).append('\t')
              .append(esc(r.raw));
        }
        return sb.toString();
    }

    public static List<Row> decode(String s) {
        List<Row> out = new ArrayList<>();
        if (s == null || s.trim().isEmpty()) return out;
        for (String line : s.split("\n")) {
            String[] f = line.split("\t", -1);
            if (f.length < 6) continue;
            try {
                out.add(new Row(unesc(f[0]), unesc(f[1]),
                        Long.parseLong(f[2]), unesc(f[3]),
                        Long.parseLong(f[4]), Integer.parseInt(f[5]),
                        f.length > 6 ? unesc(f[6]) : ""));
            } catch (Exception ignored) { }
        }
        return out;
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("\\", "\\\\")
                .replace("\t", " ").replace("\n", " ").replace("\r", " ");
    }
    private static String unesc(String s) {
        return s == null ? "" : s.replace("\\\\", "\\");
    }

    // ---- time helpers ----

    private static int i(Matcher m, int g) {
        try { return Integer.parseInt(m.group(g)); } catch (Exception e) { return -1; }
    }
    private static int yearOf(long ts) {
        Calendar c = Calendar.getInstance(); c.setTimeInMillis(ts);
        return c.get(Calendar.YEAR);
    }
    private static int monthOf(long ts) {
        Calendar c = Calendar.getInstance(); c.setTimeInMillis(ts);
        return c.get(Calendar.MONTH) + 1;
    }
    private static long startOfDay(long ts) {
        Calendar c = Calendar.getInstance(); c.setTimeInMillis(ts);
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }
    static long makeTs(int y, int mo, int d, int h, int mi) {
        if (y < 2000 || y > 2100 || mo < 1 || mo > 12 || d < 1 || d > 31
                || h < 0 || h > 23 || mi < 0 || mi > 59) return -1;
        Calendar c = Calendar.getInstance();
        c.set(Calendar.YEAR, y); c.set(Calendar.MONTH, mo - 1);
        c.set(Calendar.DAY_OF_MONTH, d); c.set(Calendar.HOUR_OF_DAY, h);
        c.set(Calendar.MINUTE, mi); c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        // Reject overflow dates like 2月31日 rolling into March.
        if (c.get(Calendar.MONTH) != mo - 1
                || c.get(Calendar.DAY_OF_MONTH) != d) return -1;
        return c.getTimeInMillis();
    }

    /** Guess source from shared/OCR text hints; null when unknown. */
    public static String guessSource(String text) {
        if (text == null) return null;
        if (text.contains("微信支付") || text.contains("零钱")) return SRC_WECHAT;
        if (text.contains("支付宝") || text.contains("余额宝")) return SRC_ALIPAY;
        return null;
    }

    /** Three-route comparison copy (信达： fields / manual steps / reliability). */
    public static final String ROUTES_TEXT =
            "三条路，拿到什么、你要做什么，先说清：\n"
            + "① 账单页扫描（推荐）：开扫描模式后去微信/支付宝账单列表手动下滑，"
            + "能拿到商户、金额、时间、收支；页面若屏蔽无障碍就扫不到，会如实提示。\n"
            + "② 截图录入（离线 OCR）：选截图或分享截图进来，本机离线识别文字"
            + "解析成账单行，识别不联网、截图不出手机；识别可能出错，标黄行入库前核对。\n"
            + "③ 账单文件：按下面路径导出 csv/zip 导入，字段最全最准，"
            + "适合月底一次性补全；微信 zip 有密码先解压。";
}
