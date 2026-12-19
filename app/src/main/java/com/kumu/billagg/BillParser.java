package com.kumu.billagg;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class BillParser {

    public static class Result {
        public int imported = 0;
        /** v5/v7: CSV rows that backfilled a 待填收款方/待填付款方 placeholder instead of inserting. */
        public int merged = 0;
        public int skipped = 0;
        public String message = "";
    }

    // ---------------- entry points ----------------

    /** Import a bill file (csv or zip containing csv). Returns counts; inserts into db. */
    public static Result importFile(DbHelper db, byte[] data) {
        Result r = new Result();
        List<String> texts = new ArrayList<>();
        try {
            if (data.length > 2 && data[0] == 'P' && data[1] == 'K') {
                // zip
                ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(data));
                ZipEntry e;
                boolean anyCsv = false;
                while ((e = zis.getNextEntry()) != null) {
                    if (e.getName().toLowerCase(Locale.ROOT).endsWith(".csv")) {
                        anyCsv = true;
                        texts.add(decode(readAll(zis)));
                    }
                    zis.closeEntry();
                }
                zis.close();
                if (!anyCsv) {
                    r.message = "压缩包里没有找到 .csv 文件（微信账单 zip 若有解压密码，需先解压再导入里面的 csv）";
                    return r;
                }
            } else {
                texts.add(decode(data));
            }
        } catch (Exception ex) {
            r.message = "读取文件失败：" + ex.getMessage() + "（微信账单 zip 有解压密码时，请先解压再导入 csv）";
            return r;
        }
        for (String t : texts) {
            Result part = importCsvText(db, t);
            r.imported += part.imported;
            r.merged += part.merged;
            r.skipped += part.skipped;
        }
        if (r.imported == 0 && r.merged == 0 && r.skipped == 0 && r.message.isEmpty()) {
            r.message = "没有解析到任何账单行，请确认文件是微信/支付宝导出的账单 csv";
        }
        return r;
    }

    public static Result importCsvText(DbHelper db, String text) {
        Result r = new Result();
        if (text == null) return r;
        String detectedSource = null;
        if (text.contains("微信支付账单") || text.contains("微信支付")) detectedSource = DbHelper.SRC_WECHAT;
        else if (text.contains("支付宝") || text.contains("电子客户回单") || text.contains("支付宝交易记录")) detectedSource = DbHelper.SRC_ALIPAY;

        List<String> lines = splitLogicalLines(text);
        int headerIdx = -1;
        String[] header = null;
        for (int i = 0; i < lines.size(); i++) {
            String[] cols = splitCsv(lines.get(i));
            if (containsCol(cols, "交易时间") || containsCol(cols, "交易创建时间")) {
                headerIdx = i;
                header = cols;
                break;
            }
        }
        if (headerIdx < 0) {
            // generic fallback: a header line having both a time/date column and an amount column
            for (int i = 0; i < lines.size(); i++) {
                String[] cols = splitCsv(lines.get(i));
                boolean hasTime = findCol(cols, "时间", "日期", "date", "time") >= 0;
                boolean hasAmt = findCol(cols, "金额", "amount", "money") >= 0;
                if (hasTime && hasAmt) {
                    headerIdx = i;
                    header = cols;
                    break;
                }
            }
        }
        if (headerIdx < 0 || header == null) return r;

        int iTime = findCol(header, "交易时间", "交易创建时间", "时间", "日期");
        int iParty = findCol(header, "交易对方");
        int iProd = findCol(header, "商品说明", "商品", "标题", "说明", "备注");
        int iDir = findCol(header, "收/支", "收支", "方向");
        int iAmt = findCol(header, "金额(元)", "金额（元）", "金额");
        int iCat = findCol(header, "交易分类", "分类", "交易类型", "类型");
        if (iTime < 0 || iAmt < 0) return r;

        for (int i = headerIdx + 1; i < lines.size(); i++) {
            String line = lines.get(i).trim();
            if (line.isEmpty()) continue;
            String[] c = splitCsv(line);
            if (c.length <= Math.max(iTime, iAmt)) { r.skipped++; continue; }
            long ts = parseTime(c[iTime]);
            Long cents = parseAmountCents(c[iAmt]);
            if (ts <= 0 || cents == null) { r.skipped++; continue; }
            String dirRaw = iDir >= 0 && iDir < c.length ? c[iDir].trim() : "";
            String direction;
            if (dirRaw.contains("不计") || "/".equals(dirRaw)) { r.skipped++; continue; }
            else if (dirRaw.contains("支")) direction = DbHelper.DIR_OUT;
            else if (dirRaw.contains("收") || dirRaw.contains("入")) direction = DbHelper.DIR_IN;
            else direction = cents < 0 ? DbHelper.DIR_OUT : DbHelper.DIR_OUT;
            long abs = Math.abs(cents);
            if (abs == 0) { r.skipped++; continue; }

            String party = iParty >= 0 && iParty < c.length ? c[iParty].trim() : "";
            String prod = iProd >= 0 && iProd < c.length ? c[iProd].trim() : "";
            String title = !prod.isEmpty() && !"/".equals(prod) ? prod
                    : (!party.isEmpty() ? party : "账单导入");
            if (!party.isEmpty() && !title.contains(party) && !party.equals("/")) {
                // keep counterparty visible when product used as title
                if (!prod.isEmpty() && !"/".equals(prod)) title = party + " · " + prod;
            }
            String cat = iCat >= 0 && iCat < c.length ? c[iCat].trim() : "";
            String source = detectedSource != null ? detectedSource : DbHelper.SRC_MANUAL;
            // v5: a row with a real merchant backfills a nearby 待填收款方
            // placeholder (balance-payment notification) instead of duplicating.
            ImportMergeLogic.Outcome o = db.importBillRow(source, abs, direction, title, ts, cat);
            if (o == ImportMergeLogic.Outcome.MERGED_UPDATED) r.merged++;
            else if (o == ImportMergeLogic.Outcome.INSERTED) r.imported++;
            else r.skipped++;
        }
        return r;
    }

    // ---------------- campus card heuristic ----------------

    private static final Pattern DATE_FULL = Pattern.compile("(\\d{4})[-/](\\d{1,2})[-/](\\d{1,2})(?:\\s+(\\d{1,2}):(\\d{2})(?::(\\d{2}))?)?");
    private static final Pattern DATE_MD = Pattern.compile("(\\d{1,2})-(\\d{1,2})\\s+(\\d{1,2}):(\\d{2})");
    private static final Pattern AMT_SYMBOL = Pattern.compile("[¥￥]\\s*(-?\\d+(?:\\.\\d{1,2})?)");
    private static final Pattern AMT_YUAN = Pattern.compile("(-?\\d+\\.\\d{2})\\s*元");
    private static final Pattern AMT_BARE = Pattern.compile("(-\\d+\\.\\d{2}|\\d+\\.\\d{2})");

    /** Heuristic: scan pasted/WebView page text for lines with date+amount, import as 饭卡. */
    public static Result importCampusText(DbHelper db, String text) {
        Result r = new Result();
        if (text == null || text.trim().isEmpty()) {
            r.message = "没有抓取到文本";
            return r;
        }
        String[] lines = text.split("\\n");
        long lastTs = 0;
        for (String raw : lines) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            Long lineTs = extractDate(line);
            if (lineTs != null) lastTs = lineTs;
            // A bare balance display line ("余额 88.00元") is not a transaction.
            if (line.contains("余额") && !line.contains("消费") && !line.contains("充值")
                    && !line.contains("支付") && !line.contains("扣款")) continue;
            Double amt = null;
            Matcher m1 = AMT_SYMBOL.matcher(line);
            if (m1.find()) amt = safeDouble(m1.group(1));
            if (amt == null) {
                Matcher m2 = AMT_YUAN.matcher(line);
                if (m2.find()) amt = safeDouble(m2.group(1));
            }
            if (amt == null && (line.contains("消费") || line.contains("支付") || line.contains("扣款")
                    || line.contains("充值") || line.contains("食堂"))) {
                Matcher m3 = AMT_BARE.matcher(line);
                if (m3.find()) amt = safeDouble(m3.group(1));
            }
            if (amt == null || amt == 0) continue;
            long ts = lineTs != null ? lineTs : (lastTs > 0 ? lastTs : System.currentTimeMillis());
            String direction = (line.contains("充值") || line.contains("收入") || line.contains("退款") || amt > 0 && line.contains("入账"))
                    ? DbHelper.DIR_IN : DbHelper.DIR_OUT;
            String title = line.replaceAll("[¥￥]", "")
                    .replaceAll("-?\\d+\\.\\d{2}\\s*元?", "")
                    .replaceAll("\\d{4}[-/]\\d{1,2}[-/]\\d{1,2}(\\s+\\d{1,2}:\\d{2}(:\\d{2})?)?", "")
                    .trim();
            if (title.length() > 40) title = title.substring(0, 40);
            if (title.isEmpty()) title = "饭卡消费";
            long cents = Math.round(Math.abs(amt) * 100);
            boolean ok = db.insert(DbHelper.SRC_CARD, cents, direction, title, ts,
                    DbHelper.DIR_IN.equals(direction) ? "充值"
                            : MealInference.cardCategory(title, false, ts, true));
            if (ok) r.imported++; else r.skipped++;
        }
        if (r.imported == 0) r.message = "本页没有识别到带金额的账单行（请先在页面里打开“账单”页再抓取）";
        return r;
    }

    private static Long extractDate(String line) {
        Matcher mf = DATE_FULL.matcher(line);
        if (mf.find()) {
            String s = mf.group(1) + "-" + pad(mf.group(2)) + "-" + pad(mf.group(3));
            if (mf.group(4) != null) s += " " + pad(mf.group(4)) + ":" + mf.group(5) + ":" + (mf.group(6) != null ? mf.group(6) : "00");
            long t = parseTime(s);
            if (t > 0) return t;
        }
        Matcher md = DATE_MD.matcher(line);
        if (md.find()) {
            int year = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR);
            String s = year + "-" + pad(md.group(1)) + "-" + pad(md.group(2)) + " " + pad(md.group(3)) + ":" + md.group(4) + ":00";
            long t = parseTime(s);
            if (t > 0) return t;
        }
        return null;
    }

    private static String pad(String s) {
        return s.length() == 1 ? "0" + s : s;
    }

    private static Double safeDouble(String s) {
        try { return Double.parseDouble(s); } catch (Exception e) { return null; }
    }

    // ---------------- notification parsing (shared with listener) ----------------

    private static final Pattern NOTIF_AMT = Pattern.compile("(?:[¥￥]\\s*(\\d+(?:\\.\\d{1,2})?)|(\\d+(?:\\.\\d{1,2})?)\\s*元)");

    /** @return cents or null. */
    public static Long parseNotificationAmountCents(String text) {
        return NotifParser.amountCents(text);
    }

    // ---------------- campus card structured import (v2) ----------------

    public static class CardImportResult extends Result {
        public List<CardParser.Entry> entries = new ArrayList<>();
    }

    /** Import structured entries produced by the WebView DOM extractor (already normalized). */
    public static CardImportResult importCampusStructured(DbHelper db, List<CardParser.Entry> parsed) {
        CardImportResult r = new CardImportResult();
        r.entries = parsed;
        for (CardParser.Entry e : parsed) {
            boolean ok = db.insert(DbHelper.SRC_CARD, e.amountCents,
                    e.income ? DbHelper.DIR_IN : DbHelper.DIR_OUT,
                    e.title, e.ts, e.category, e.note);
            if (ok) r.imported++; else r.skipped++;
        }
        return r;
    }

    // ---------------- helpers ----------------

    static String decode(byte[] data) {
        String utf8 = new String(data, Charset.forName("UTF-8"));
        int bad = 0;
        for (int i = 0; i < utf8.length(); i++) if (utf8.charAt(i) == '�') bad++;
        if (bad > 3) {
            try {
                return new String(data, Charset.forName("GBK"));
            } catch (Exception e) {
                return utf8;
            }
        }
        return utf8;
    }

    static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        return bos.toByteArray();
    }

    /** Split text into logical CSV lines (handles quoted fields containing newlines, approximately). */
    static List<String> splitLogicalLines(String text) {
        List<String> out = new ArrayList<>();
        String[] raw = text.replace("\r\n", "\n").replace("\r", "\n").split("\n", -1);
        StringBuilder cur = null;
        for (String l : raw) {
            if (cur == null) cur = new StringBuilder(l);
            else cur.append("\n").append(l);
            if (countQuotes(cur) % 2 == 0) {
                out.add(cur.toString());
                cur = null;
            }
        }
        if (cur != null) out.add(cur.toString());
        return out;
    }

    private static int countQuotes(CharSequence s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) == '"') n++;
        return n;
    }

    /** Minimal CSV splitter supporting double-quoted fields and commas inside quotes. */
    static String[] splitCsv(String line) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean inQ = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (inQ) {
                if (ch == '"') {
                    if (i + 1 < line.length() && line.charAt(i + 1) == '"') { cur.append('"'); i++; }
                    else inQ = false;
                } else cur.append(ch);
            } else {
                if (ch == '"') inQ = true;
                else if (ch == ',' || ch == '\t') { out.add(cur.toString()); cur.setLength(0); }
                else cur.append(ch);
            }
        }
        out.add(cur.toString());
        return out.toArray(new String[0]);
    }

    static boolean containsCol(String[] cols, String name) {
        for (String c : cols) if (c != null && c.trim().equals(name)) return true;
        return false;
    }

    static int findCol(String[] cols, String... names) {
        for (int i = 0; i < cols.length; i++) {
            String c = cols[i] == null ? "" : cols[i].trim();
            for (String n : names) if (c.equals(n)) return i;
        }
        // loose contains match as fallback
        for (int i = 0; i < cols.length; i++) {
            String c = cols[i] == null ? "" : cols[i].trim().toLowerCase(Locale.ROOT);
            for (String n : names) if (c.contains(n.toLowerCase(Locale.ROOT))) return i;
        }
        return -1;
    }

    static final String[] TIME_PATTERNS = {
            "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm", "yyyy/MM/dd HH:mm:ss", "yyyy/MM/dd HH:mm",
            "yyyy-MM-dd", "yyyy/MM/dd", "yyyy年MM月dd日 HH:mm:ss", "yyyy年MM月dd日"
    };

    public static long parseTime(String s) {
        if (s == null) return -1;
        s = s.trim();
        if (s.isEmpty()) return -1;
        for (String p : TIME_PATTERNS) {
            try {
                SimpleDateFormat f = new SimpleDateFormat(p, Locale.CHINA);
                f.setLenient(false);
                Date d = f.parse(s);
                if (d != null) return d.getTime();
            } catch (Exception ignored) { }
        }
        // try truncating to first 19 chars
        if (s.length() > 19) return parseTime(s.substring(0, 19));
        return -1;
    }

    static Long parseAmountCents(String s) {
        if (s == null) return null;
        s = s.trim().replace("¥", "").replace("￥", "").replace(",", "").replace("元", "").trim();
        if (s.isEmpty() || "/".equals(s)) return null;
        boolean neg = s.startsWith("-") || s.startsWith("(");
        try {
            double d = Double.parseDouble(s.replace("(", "").replace(")", "").replace("+", ""));
            long c = Math.round(Math.abs(d) * 100);
            return neg ? -c : c;
        } catch (Exception e) {
            return null;
        }
    }
}
