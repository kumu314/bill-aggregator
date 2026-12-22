import com.kumu.billagg.AccessibilityPayParser;
import com.kumu.billagg.BillScanParser;
import com.kumu.billagg.DupGuardLogic;
import com.kumu.billagg.MergeLogic;
import com.kumu.billagg.NotifParser;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.List;

/**
 * v35 tests: accessibility false-record guard.
 * Fixtures are the 2026-12-21 real-device screenshot: one ¥60.30
 * payment recorded 4x （服务通知/瑞幸@瑞幸咖啡/正在加载.../
 * 郑善朴粉丝三群之211), ¥7.39 x3 and ¥3.00 x2 under group titles,
 * plus a ¥62.xx payment that never landed.
 */
public class TestV35 {
    static int passed = 0, failed = 0;

    static void ok(boolean cond, String name) {
        if (cond) { passed++; System.out.println("PASS " + name); }
        else { failed++; System.out.println("FAIL " + name); }
    }

    static List<String> page(String... texts) {
        return new ArrayList<>(Arrays.asList(texts));
    }

    static long ts(int day, int h, int m) {
        Calendar c = Calendar.getInstance();
        c.set(2026, Calendar.DECEMBER, day, h, m, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    static MergeLogic.Entry entry(String title, long cents, long ts,
                                  String category, String origin) {
        MergeLogic.Entry e = new MergeLogic.Entry("微信", cents, "支出",
                title, ts, category, "");
        e.origin = origin;
        return e;
    }

    static String read(String p) throws Exception {
        return new String(Files.readAllBytes(Paths.get(p)),
                StandardCharsets.UTF_8);
    }

    public static void main(String[] args) throws Exception {
        String WX = AccessibilityPayParser.PKG_WECHAT;

        // ---- bad titles: screenshot five ----
        ok(DupGuardLogic.badMerchantTitle("服务通知"), "bad 服务通知");
        ok(DupGuardLogic.badMerchantTitle("正在加载..."), "bad 正在加载");
        ok(DupGuardLogic.badMerchantTitle("MBA黑客松交流群"), "bad 交流群");
        ok(DupGuardLogic.badMerchantTitle("12.19郑州AI 代理实操活动") == false,
                "activity title not blacklisted by name alone");
        ok(DupGuardLogic.badMerchantTitle("2025级郑工文学会") == false,
                "society title not blacklisted by name alone");
        ok(DupGuardLogic.badMerchantTitle("郑善朴粉丝三群之211"), "bad 群之211");
        ok(!DupGuardLogic.badMerchantTitle("瑞幸首席幸运官lucky @瑞幸咖啡"),
                "real merchant kept");
        ok(!DupGuardLogic.badMerchantTitle("第二餐厅一楼"), "canteen kept");

        // ---- chat page quoting a payment: never records ----
        AccessibilityPayParser.Result r = AccessibilityPayParser.parse(page(
                "郑善朴粉丝三群之211", "已支付¥60.30", "按住说话", "表情", "发送"), WX);
        ok(r.outcome != AccessibilityPayParser.Outcome.OK,
                "chat page with 已支付 not OK");
        ok(r.merchant == null, "chat page no merchant invented");
        r = AccessibilityPayParser.parse(page(
                "服务通知", "支付成功", "¥60.30", "发送", "按住说话"), WX);
        ok(r.outcome != AccessibilityPayParser.Outcome.OK,
                "服务通知 chat window not OK");

        // ---- signal embedded in a sentence, no success shape ----
        r = AccessibilityPayParser.parse(page(
                "MBA黑客松交流群", "我刚才已支付¥3.00了你们呢", "¥3.00"), WX);
        ok(r.outcome != AccessibilityPayParser.Outcome.OK,
                "embedded signal sentence not OK");

        // ---- true success page still records ----
        r = AccessibilityPayParser.parse(page(
                "支付成功", "瑞幸咖啡", "¥60.30", "支付方式", "零钱", "完成"), WX);
        ok(r.outcome == AccessibilityPayParser.Outcome.OK
                && "瑞幸咖啡".equals(r.merchant) && r.amountCents == 6030,
                "true success page records");
        r = AccessibilityPayParser.parse(page(
                "付款成功", "收款方：蜜雪冰城", "¥9.90", "完成"), WX);
        ok(r.outcome == AccessibilityPayParser.Outcome.OK
                && "蜜雪冰城".equals(r.merchant), "label structure records");
        // merchant guessed near amount on a non-success-shaped page
        r = AccessibilityPayParser.parse(page(
                "某个页面标题", "已支付", "¥7.39", "一堆别的内容", "更多内容",
                "再来一些", "继续填充", "第八个节点", "第九个节点"), WX);
        ok(r.outcome != AccessibilityPayParser.Outcome.OK,
                "near-amount guess without success shape rejected");

        // ---- cross-title debounce key ignores merchant ----
        ok(AccessibilityPayParser.amountDebounceKey(WX, 6030, "支出")
                .equals(AccessibilityPayParser.amountDebounceKey(WX, 6030, "支出")),
                "amount debounce key stable across titles");

        // ---- MergeLogic: same amount four titles -> one entry ----
        List<MergeLogic.Entry> store = new ArrayList<>();
        long t0 = ts(19, 12, 0);
        ok(MergeLogic.apply(store, entry("瑞幸首席幸运官lucky @瑞幸咖啡",
                6030, t0, "零食饮品-奶茶咖啡", "a11y"))
                == MergeLogic.Result.INSERTED, "first 60.30 inserted");
        ok(MergeLogic.apply(store, entry("服务通知", 6030, t0 + 60000,
                "其他支出", "a11y")) == MergeLogic.Result.SUSPECT_DUPLICATE,
                "second title suspect");
        ok(MergeLogic.apply(store, entry("正在加载...", 6030, t0 + 120000,
                "其他支出", "a11y")) == MergeLogic.Result.SUSPECT_DUPLICATE,
                "third title suspect");
        ok(MergeLogic.apply(store, entry("郑善朴粉丝三群之211", 6030,
                t0 + 180000, "其他支出", "a11y"))
                == MergeLogic.Result.SUSPECT_DUPLICATE, "fourth title suspect");
        ok(store.size() == 1, "60.30 four hits -> one entry");

        // placeholder first: a11y merges into it (priority kept)
        store = new ArrayList<>();
        store.add(entry("微信支付（待填收款方）", 6030, t0, "其他支出", ""));
        ok(MergeLogic.apply(store, entry("瑞幸咖啡", 6030, t0 + 60000,
                "零食饮品-奶茶咖啡", "a11y"))
                == MergeLogic.Result.MERGED_UPDATED
                && "瑞幸咖啡".equals(store.get(0).title),
                "placeholder merge priority");
        // bad-title existing upgraded by real merchant
        store = new ArrayList<>();
        store.add(entry("服务通知", 739, t0, "其他支出", "a11y"));
        ok(MergeLogic.apply(store, entry("茶瀑布", 739, t0 + 60000,
                "零食饮品-奶茶咖啡", "a11y"))
                == MergeLogic.Result.MERGED_UPDATED
                && "茶瀑布".equals(store.get(0).title),
                "bad title upgraded in place");
        // true second payment after window inserts normally
        store = new ArrayList<>();
        MergeLogic.apply(store, entry("瑞幸咖啡", 6030, t0,
                "零食饮品-奶茶咖啡", "a11y"));
        ok(MergeLogic.apply(store, entry("瑞幸咖啡", 6030,
                t0 + 11 * 60000, "零食饮品-奶茶咖啡", "a11y"))
                == MergeLogic.Result.INSERTED,
                "same amount after 10min inserts");
        // non-a11y both-real still inserts (bank/notification path)
        store = new ArrayList<>();
        MergeLogic.apply(store, entry("商户甲", 300, t0, "其他支出", ""));
        ok(MergeLogic.apply(store, entry("商户乙", 300, t0 + 60000,
                "其他支出", "")) == MergeLogic.Result.INSERTED,
                "non-a11y both-real unchanged");

        // ---- scan parser rejects chrome titles ----
        List<BillScanParser.Row> rows = BillScanParser.parseNodes(page(
                "服务通知", "12月19日 12:00", "-60.30",
                "郑善朴粉丝三群之211", "12月19日 12:01", "-60.30",
                "瑞幸咖啡", "12月19日 12:02", "-60.30"),
                "微信", ts(19, 13, 0));
        ok(rows.size() == 1 && "瑞幸咖啡".equals(rows.get(0).title),
                "scan rows drop chrome/group titles");
        ok(DupGuardLogic.isChatLikePage(page("按住说话", "发送")),
                "chat shape detected");
        ok(DupGuardLogic.isBillListPage(page("全部账单", "本月支出")),
                "bill list shape detected");
        ok(!DupGuardLogic.isSuccessPageShape(
                page("群聊", "已支付¥60.30", "发送"), "已支付"),
                "chat not success shape");

        // ---- suspect grouping on the screenshot ledger ----
        List<MergeLogic.Entry> ledger = new ArrayList<>();
        long id = 1;
        String[][] fake = {
                {"MBA黑客松交流群", "300", "20"}, {"12.19郑州AI 代理实操活动", "300", "20"},
                {"服务通知", "739", "20"}, {"2025级郑工文学会", "739", "20"},
                {"服务通知", "739", "20"},
                {"服务通知", "6030", "19"},
                {"瑞幸首席幸运官lucky @瑞幸咖啡", "6030", "19"},
                {"正在加载...", "6030", "19"},
                {"郑善朴粉丝三群之211", "6030", "19"}};
        for (String[] f : fake) {
            MergeLogic.Entry e = entry(f[0], Long.parseLong(f[1]),
                    ts(Integer.parseInt(f[2]), 12, 0) + id * 60000,
                    f[0].contains("瑞幸") ? "零食饮品-奶茶咖啡" : "其他支出",
                    "a11y");
            e.id = id++;
            ledger.add(e);
        }
        // a legit same-amount pair, distinct merchants: not flagged
        MergeLogic.Entry l1 = entry("第二餐厅", 1200, ts(19, 12, 30),
                "三餐-午餐", ""); l1.id = 100; ledger.add(l1);
        MergeLogic.Entry l2 = entry("第一餐厅", 1200, ts(19, 18, 30),
                "三餐-晚餐", ""); l2.id = 101; ledger.add(l2);
        List<DupGuardLogic.Group> groups = DupGuardLogic.suspectGroups(ledger);
        ok(groups.size() == 3, "screenshot ledger -> 3 suspect groups, got "
                + groups.size());
        DupGuardLogic.Group g6030 = null;
        for (DupGuardLogic.Group g : groups) {
            if (g.amountCents == 6030) g6030 = g;
        }
        ok(g6030 != null && g6030.entries.size() == 4
                && g6030.keeper.title.contains("瑞幸"),
                "60.30 group keeper is Ruixing");

        // ---- pending encode/decode + dedup ----
        List<MergeLogic.Entry> pending = new ArrayList<>();
        MergeLogic.Entry p = entry("服务通知", 6030, t0, "其他支出", "a11y");
        ok(DupGuardLogic.addPending(pending, p), "pending add");
        ok(!DupGuardLogic.addPending(pending,
                entry("服务通知", 6030, t0 + 60000, "其他支出", "a11y")),
                "pending identical dedup");
        List<MergeLogic.Entry> back = DupGuardLogic.decodePending(
                DupGuardLogic.encodePending(pending));
        ok(back.size() == 1 && back.get(0).amountCents == 6030
                && "a11y".equals(back.get(0).origin), "pending roundtrip");

        // ---- 62.xx missed payment: parser itself handles it ----
        NotifParser.Parsed parsed = NotifParser.parseWallet("微信",
                "微信支付", "[2条]微信支付: 已支付¥62.50", ts(19, 13, 0));
        ok(parsed != null && parsed.amountCents == 6250
                && "支出".equals(parsed.direction),
                "62.50 wallet notification parses");
        parsed = NotifParser.parseWallet("支付宝", "交易提醒",
                "你有一笔62.50元的支出，点击领6元话费券。", ts(19, 13, 0));
        ok(parsed != null && parsed.amountCents == 6250,
                "62.50 alipay notification parses, coupon ignored");
        ok(DupGuardLogic.missReason("未记账", 6250, false)
                .contains("没识别"), "miss reason unparsed");
        ok(DupGuardLogic.missReason("已记账", 6250, true)
                .contains("已入账"), "miss reason matched");
        ok(DupGuardLogic.missReason("重复已跳过", 6250, false)
                .contains("重复"), "miss reason duplicate");

        // ---- wiring audit ----
        String svc = read("app/src/main/java/com/kumu/billagg/"
                + "PayAccessibilityService.java");
        ok(svc.contains("amountDebounceKey"), "service cross-title debounce");
        ok(svc.contains("PendingDupStore.add"), "service parks suspect");
        ok(svc.contains("isChatLikePage"), "service chat gate");
        ok(svc.contains("chatLike ? \"\" : redactedJoin"),
                "chat text never stored");
        String main = read("app/src/main/java/com/kumu/billagg/MainActivity.java");
        ok(main.contains("showDupCleanup"), "cleanup UI wired");
        ok(main.contains("showMissCheck"), "miss check UI wired");
        ok(main.contains("疑似重复清理"), "cleanup entry on import page");
        ok(main.contains("聚合账单 v37"), "about v35");
        String scan = read("app/src/main/java/com/kumu/billagg/ScanStore.java");
        ok(scan.contains("SCAN_TTL_MS"), "scan mode expires");
        String manifest = read("app/src/main/AndroidManifest.xml");
        ok(manifest.contains("versionCode=\"37\""), "version 35");
        ok(manifest.contains("versionName=\"37.0\""), "versionName 35.0");
        String build = read("build.sh");
        ok(build.contains("BillAgg-v37.apk")
                && build.contains("--version-code 37"), "build v35");
        ok(read("app/src/main/java/com/kumu/billagg/DbHelper.java")
                .contains("null, 37)"), "db v35 no schema change");

        System.out.println("TestV35 passed " + passed + " failed " + failed);
        if (failed > 0) System.exit(1);
    }
}
