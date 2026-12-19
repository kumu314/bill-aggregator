import com.kumu.billagg.CardParser;
import com.kumu.billagg.NotifParser;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;

public class TestV2 {
    static int pass = 0, fail = 0;
    static SimpleDateFormat F = new SimpleDateFormat("yyyy-MM-dd HH:mm");

    static void check(String name, boolean cond) {
        if (cond) { pass++; System.out.println("PASS " + name); }
        else { fail++; System.out.println("FAIL " + name); }
    }
    static void eq(String name, Object exp, Object act) {
        boolean ok = exp == null ? act == null : exp.equals(act);
        if (!ok) System.out.println("  expected=" + exp + " actual=" + act);
        check(name, ok);
    }

    public static void main(String[] args) {
        Calendar c = Calendar.getInstance();
        c.set(2026, Calendar.DECEMBER, 8, 15, 50, 0);
        c.set(Calendar.MILLISECOND, 0);
        long now = c.getTimeInMillis();

        // --- time parser ---
        eq("今天 12:26", "2026-12-08 12:26", F.format(new Date(CardParser.parseTimeText("今天 12:26", now))));
        eq("昨天 08:05", "2026-12-07 08:05", F.format(new Date(CardParser.parseTimeText("昨天 08:05", now))));
        eq("12-03 12:03", "2026-12-03 12:03", F.format(new Date(CardParser.parseTimeText("12-03 12:03", now))));
        eq("full", "2025-01-02 03:04", F.format(new Date(CardParser.parseTimeText("2025-01-02 03:04", now))));
        eq("garbage -> -1", -1L, CardParser.parseTimeText("账单", now));

        // --- summary header must be excluded ---
        CardParser.Entry sum = CardParser.normalize("收入", "+100.00", "",
                "", "本月\n支出 ¥122.20\n收入 ¥100.00", now);
        check("summary header excluded", sum == null);
        CardParser.Entry sum2 = CardParser.normalize("支出 ¥122.20", "-122.20", "",
                "", "本月 支出 ¥122.20 收入 ¥100.00", now);
        check("summary amount excluded", sum2 == null);
        CardParser.Entry nav = CardParser.normalize("账单", "+1.00", "统计", "", "账单\n统计", now);
        check("bottom nav excluded", nav == null);

        // --- screenshot entry 1: -12.00 今天 12:26 第二餐厅一楼-扫码支付 ---
        CardParser.Entry e1 = CardParser.normalize("第二餐厅一楼-扫码支付", "-12.00", "二维码支付",
                "今天 12:26", "第二餐厅一楼-扫码支付\n-12.00\n二维码支付\n今天 12:26", now);
        check("e1 not null", e1 != null);
        eq("e1 cents", 1200L, e1.amountCents);
        eq("e1 income", false, e1.income);
        eq("e1 time", "2026-12-08 12:26", F.format(new Date(e1.ts)));
        eq("e1 timeConfirmed", true, e1.timeConfirmed);
        eq("e1 category", "餐饮-午餐", e1.category); // v7 two-level (was 餐饮)
        eq("e1 title", "第二餐厅一楼-扫码支付", e1.title);

        // --- screenshot entry 2: -8.50 same merchant ---
        CardParser.Entry e2 = CardParser.normalize("第二餐厅一楼-扫码支付", "-8.50", "二维码支付",
                "今天 12:26", "第二餐厅一楼-扫码支付\n-8.50\n二维码支付\n今天 12:26", now);
        check("e2 not null", e2 != null);
        eq("e2 cents", 850L, e2.amountCents);

        // --- screenshot entry 3: -20.00 12-03 12:03 微信支付转账/充值 ---
        CardParser.Entry e3 = CardParser.normalize("微信支付转账", "-20.00", "充值",
                "12-03 12:03", "-20.00\n微信支付转账\n充值\n12-03 12:03", now);
        check("e3 not null", e3 != null);
        eq("e3 cents", 2000L, e3.amountCents);
        eq("e3 time", "2026-12-03 12:03", F.format(new Date(e3.ts)));
        eq("e3 category", "充值", e3.category);
        eq("e3 income", false, e3.income);

        // --- screenshot entry 4: +100.00 recharge as income ---
        CardParser.Entry e4 = CardParser.normalize("校园卡充值", "+100.00", "充值",
                "12-03 12:05", "+100.00\n校园卡充值\n充值\n12-03 12:05", now);
        check("e4 not null", e4 != null);
        eq("e4 cents", 10000L, e4.amountCents);
        eq("e4 income", true, e4.income);
        eq("e4 category", "充值", e4.category);

        // --- no time -> grab time + 时间待确认 note ---
        CardParser.Entry e5 = CardParser.normalize("第二餐厅一楼-扫码支付", "-9.00", "二维码支付",
                "", "第二餐厅一楼-扫码支付\n-9.00\n二维码支付", now);
        check("e5 not null", e5 != null);
        eq("e5 timeConfirmed", false, e5.timeConfirmed);
        eq("e5 ts=now", now, e5.ts);
        check("e5 note marks unconfirmed", e5.note.contains("时间待确认"));

        // --- notification parsing ---
        String n1 = "微信支付 支付成功 你已向第二餐厅一楼付款¥12.00";
        eq("n1 amount", 1200L, NotifParser.amountCents(n1));
        eq("n1 payee", "第二餐厅一楼", NotifParser.payee(n1));
        eq("n1 income", false, NotifParser.isIncome(n1));

        String n2 = "支付宝 支付成功 你在永辉超市消费66.00元";
        eq("n2 amount", 6600L, NotifParser.amountCents(n2));
        eq("n2 payee", "永辉超市", NotifParser.payee(n2));

        String n3 = "微信支付 你收到来自李四的转账收款100.00元 已到账";
        eq("n3 amount", 10000L, NotifParser.amountCents(n3));
        eq("n3 income", true, NotifParser.isIncome(n3));
        eq("n3 payee", "李四", NotifParser.payee(n3));

        String n4 = "支付宝 收款方：校园卡充值中心 金额：50.00元 收款成功";
        eq("n4 payee", "校园卡充值中心", NotifParser.payee(n4));
        eq("n4 amount", 5000L, NotifParser.amountCents(n4));

        eq("no amount -> null", null, NotifParser.amountCents("微信支付 登录提醒"));
        eq("no payee -> empty", "", NotifParser.payee("支付成功 ¥9.90"));

        System.out.println("\nRESULT: pass=" + pass + " fail=" + fail);
        if (fail > 0) System.exit(1);
    }
}
