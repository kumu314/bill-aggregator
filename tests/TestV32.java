import com.kumu.billagg.BillScanParser;
import com.kumu.billagg.ImportMergeLogic;
import com.kumu.billagg.MergeLogic;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.List;

/** v32 bill scanning: parser formats, privacy gates, wiring. */
public class TestV32 {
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
        long now = ts(2026, 12, 19, 12, 0);

        // WeChat list node sequence
        List<BillScanParser.Row> rows = BillScanParser.parseNodes(Arrays.asList(
                "账单", "2026年12月", "本月支出", "¥416.12", "本月收入", "¥100.00",
                "第二餐厅一楼", "12月18日 19:19", "-12.00",
                "美团外卖", "12月18日 12:30", "-25.50",
                "转账-来自张三", "昨天 09:15", "+50.00"),
                BillScanParser.SRC_WECHAT, now);
        ok(rows.size() == 3, "wechat rows 3, summary excluded: " + rows.size());
        ok(rows.get(0).title.equals("第二餐厅一楼") && rows.get(0).amountCents == 1200
                && rows.get(0).direction.equals("支出"), "wechat row0");
        ok(rows.get(0).ts == ts(2026, 12, 18, 19, 19), "wechat row0 ts");
        ok(rows.get(0).confidence == 2, "wechat row0 conf");
        ok(rows.get(2).direction.equals("收入") && rows.get(2).amountCents == 5000,
                "transfer in");
        ok(rows.get(2).ts == ts(2026, 12, 18, 9, 15), "yesterday ts");

        // Alipay list, amount before time order variant
        rows = BillScanParser.parseNodes(Arrays.asList(
                "支付宝账单", "12月", "支出合计", "¥300.00",
                "盒马鲜生", "-68.20", "12-17 20:05",
                "退款-淘宝", "+19.90", "12-17 09:00"),
                BillScanParser.SRC_ALIPAY, now);
        ok(rows.size() == 2, "alipay rows 2: " + rows.size());
        ok(rows.get(0).amountCents == 6820 && rows.get(0).ts == ts(2026, 12, 17, 20, 5),
                "alipay row0");
        ok(rows.get(1).direction.equals("收入"), "refund in");

        // Header context inheritance: 18日 under 2026年12月
        rows = BillScanParser.parseNodes(Arrays.asList(
                "2026年12月", "校园超市", "18日 08:10", "-6.00"),
                BillScanParser.SRC_WECHAT, now);
        ok(rows.size() == 1 && rows.get(0).ts == ts(2026, 12, 18, 8, 10),
                "header inherit day");

        // Time-only inherits last explicit date
        rows = BillScanParser.parseNodes(Arrays.asList(
                "食堂", "12月18日 12:00", "-10.00",
                "便利店", "12:40", "-3.50"),
                BillScanParser.SRC_WECHAT, now);
        ok(rows.size() == 2 && rows.get(1).ts == ts(2026, 12, 18, 12, 40),
                "time-only inherit date");

        // Missing time: kept but flagged check, ts=now not invented silently
        rows = BillScanParser.parseNodes(Arrays.asList("某商户", "-9.90"),
                BillScanParser.SRC_WECHAT, now);
        ok(rows.size() == 1 && rows.get(0).confidence == 0
                && rows.get(0).needsCheck() && rows.get(0).ts == now,
                "missing time flagged");

        // Unsigned amount with income keyword / unknown keyword
        rows = BillScanParser.parseNodes(Arrays.asList(
                "收到红包", "12月18日 10:00", "¥8.88",
                "某商户", "12月18日 11:00", "¥5.00"),
                BillScanParser.SRC_WECHAT, now);
        ok(rows.size() == 2 && rows.get(0).direction.equals("收入")
                && rows.get(0).confidence == 1, "unsigned income hint");
        ok(rows.get(1).confidence == 0, "unsigned unknown flagged");

        // Amount-only / title-only / summary never become rows
        ok(BillScanParser.parseNodes(Arrays.asList("-12.00"),
                BillScanParser.SRC_WECHAT, now).isEmpty(), "amount only dropped");
        ok(BillScanParser.parseNodes(Arrays.asList("第二餐厅", "12月18日 12:00"),
                BillScanParser.SRC_WECHAT, now).isEmpty(), "title only dropped");
        ok(BillScanParser.parseNodes(Arrays.asList("本月支出", "¥416.12"),
                BillScanParser.SRC_WECHAT, now).isEmpty(), "summary dropped");
        ok(BillScanParser.parseNodes(Arrays.asList("余额", "¥100.00"),
                BillScanParser.SRC_ALIPAY, now).isEmpty(), "balance dropped");
        ok(BillScanParser.parseNodes(Arrays.asList("2026", "3"),
                BillScanParser.SRC_WECHAT, now).isEmpty(), "bare ints not money");

        // Dedup within sequence + session merge (scroll overlap)
        List<BillScanParser.Row> session = new ArrayList<>();
        List<BillScanParser.Row> page1 = BillScanParser.parseNodes(Arrays.asList(
                "食堂", "12月18日 12:00", "-10.00",
                "食堂", "12月18日 12:00", "-10.00"),
                BillScanParser.SRC_WECHAT, now);
        ok(page1.size() == 1, "dup in page collapsed");
        ok(BillScanParser.mergeInto(session, page1) == 1, "merge adds 1");
        ok(BillScanParser.mergeInto(session, page1) == 0, "merge overlap adds 0");

        // OCR single lines, several orders
        rows = BillScanParser.parseOcrText(
                "第二餐厅 -12.00 12月18日 12:30\n"
                + "12月18日 09:15 转账-来自李四 +50.00\n"
                + "盒马鲜生 ¥68.20 12-17 20:05\n"
                + "本月支出 ¥416.12\n",
                BillScanParser.SRC_WECHAT, now);
        ok(rows.size() == 3, "ocr lines 3: " + rows.size());
        ok(rows.get(0).title.equals("第二餐厅") && rows.get(0).confidence == 2, "ocr row0");
        ok(rows.get(1).direction.equals("收入"), "ocr transfer in");
        ok(rows.get(2).confidence <= 1, "ocr unsigned yen weaker");

        // OCR split across lines
        rows = BillScanParser.parseOcrText(
                "美团外卖\n12月18日 12:30\n-25.50\n",
                BillScanParser.SRC_ALIPAY, now);
        ok(rows.size() == 1 && rows.get(0).amountCents == 2550
                && rows.get(0).confidence <= 1, "ocr split lines");

        // Totals + check count
        long[] tot = BillScanParser.totals(BillScanParser.parseNodes(Arrays.asList(
                "食堂", "12月18日 12:00", "-10.00",
                // v35: bare 红包 is a UI word, not a title; the old
                // fixture only passed by borrowing 某商户 from the
                // next row (the cross-row borrow v35 removes).
                "微信红包", "12月18日 13:00", "+5.00",
                "某商户", "-1.00"),
                BillScanParser.SRC_WECHAT, now));
        ok(tot[0] == 1100 && tot[1] == 500 && tot[2] == 1, "totals");

        // Encode/decode roundtrip incl. tabs in title sanitised
        List<BillScanParser.Row> orig = BillScanParser.parseNodes(Arrays.asList(
                "食堂", "12月18日 12:00", "-10.00"),
                BillScanParser.SRC_WECHAT, now);
        List<BillScanParser.Row> back = BillScanParser.decode(BillScanParser.encode(orig));
        ok(back.size() == 1 && back.get(0).dedupKey().equals(orig.get(0).dedupKey()),
                "encode roundtrip");
        ok(BillScanParser.decode("").isEmpty(), "decode empty");
        ok(BillScanParser.decode("garbage").isEmpty(), "decode garbage");

        // Scan row merges into notification placeholder via import rule
        List<MergeLogic.Entry> store = new ArrayList<>();
        MergeLogic.Entry ph = new MergeLogic.Entry("微信", 1200, "支出",
                "微信支付（待填收款方）", ts(2026, 12, 18, 19, 20), "其他", "通知原文：已支付");
        store.add(ph);
        MergeLogic.Entry scanned = new MergeLogic.Entry("微信", 1200, "支出",
                "第二餐厅一楼", ts(2026, 12, 18, 19, 19), "", "");
        ImportMergeLogic.Result r = ImportMergeLogic.apply(store, scanned);
        ok(r.outcome == ImportMergeLogic.Outcome.MERGED_UPDATED
                && store.size() == 1
                && store.get(0).title.equals("第二餐厅一楼"),
                "scan backfills placeholder");

        ok("微信".equals(BillScanParser.guessSource("微信支付账单")), "guess wechat");
        ok("支付宝".equals(BillScanParser.guessSource("支付宝账单")), "guess alipay");
        ok(BillScanParser.guessSource("食堂 -10") == null, "guess unknown null");
        ok(BillScanParser.ROUTES_TEXT.contains("离线 OCR"), "routes honest ocr");

        // ---- wiring / privacy gates (source audit) ----
        String svc = read("app/src/main/java/com/kumu/billagg/PayAccessibilityService.java");
        ok(svc.contains("ScanStore.isEnabled"), "scan gated by switch");
        ok(svc.contains("isPasswordPage"), "password page skipped in scan");
        ok(svc.contains("BillScanParser.parseNodes"), "scan parses nodes");
        ok(svc.contains("只记行数，未存页面文本"), "diag counts only");
        ok(!svc.contains("performAction") && !svc.contains("ACTION_SCROLL"),
                "never clicks/scrolls");
        String store2 = read("app/src/main/java/com/kumu/billagg/ScanStore.java");
        ok(store2.contains("getBoolean(KEY_ENABLED, false)"), "scan default off");
        ok(store2.contains("节点为 0"), "shielded hint honest");
        String main = read("app/src/main/java/com/kumu/billagg/MainActivity.java");
        ok(main.contains("账单页扫描（推荐）"), "scan card present");
        ok(main.contains("离线 OCR"), "ocr bundled labelled");
        ok(main.contains("EXTRA_ALLOW_MULTIPLE"), "screenshot multi-pick");
        ok(main.contains("handleShareIntent"), "share handling");
        ok(main.contains("confirmScanImport"), "confirm import");
        ok(main.contains("importBillRow"), "confirm merges placeholder");
        ok(main.contains("下载账单") && main.contains("开具交易流水证明"),
                "file export guide steps");
        ok(main.contains("解压密码"), "zip password hint");
        String manifest = read("app/src/main/AndroidManifest.xml");
        ok(manifest.contains("android.intent.action.SEND"), "share send filter");
        ok(manifest.contains("SEND_MULTIPLE"), "share multiple filter");
        ok(manifest.contains("image/*") && manifest.contains("application/zip"),
                "share mime types");
        ok(manifest.contains("versionCode=\"37\""), "version 32");
        String build = read("build.sh");
        ok(build.contains("BillAgg-v37.apk") && build.contains("--version-code 37"),
                "build v32");

        System.out.println("TestV32 passed " + passed);
    }
}
