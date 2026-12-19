import com.kumu.billagg.AccessibilityPayParser;
import com.kumu.billagg.MergeLogic;
import com.kumu.billagg.StatusLogic;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * v9 tests: accessibility payment-success-page recognition prototype.
 * Synthetic page fixtures only — no real success page has been sampled
 * yet, and WeChat may shield its payment pages from accessibility
 * (the on-device diagnostic log is what will tell).
 */
public class TestV9 {
    static int pass = 0, fail = 0;

    static void check(String name, boolean cond) {
        if (cond) { pass++; System.out.println("PASS " + name); }
        else { fail++; System.out.println("FAIL " + name); }
    }

    static List<String> page(String... texts) {
        return new ArrayList<>(Arrays.asList(texts));
    }

    public static void main(String[] args) {
        String WX = AccessibilityPayParser.PKG_WECHAT;
        String ALI = AccessibilityPayParser.PKG_ALIPAY;

        // ---- WeChat success page: merchant above amount, 完成 button ----
        AccessibilityPayParser.Result r = AccessibilityPayParser.parse(page(
                "支付成功", "第二餐厅一楼", "¥12.00", "支付方式", "零钱", "完成"), WX);
        check("wechat success: outcome OK", r.outcome == AccessibilityPayParser.Outcome.OK);
        check("wechat success: source 微信", "微信".equals(r.source));
        check("wechat success: expense", "支出".equals(r.direction));
        check("wechat success: amount 1200", r.amountCents == 1200);
        check("wechat success: merchant", "第二餐厅一楼".equals(r.merchant));

        // ---- Alipay success page with 收款方 label pair ----
        r = AccessibilityPayParser.parse(page(
                "支付成功", "¥6.81", "收款方", "上海拉扎斯信息科技有限公司",
                "付款方式", "余额", "查看账单", "完成"), ALI);
        check("alipay success: outcome OK", r.outcome == AccessibilityPayParser.Outcome.OK);
        check("alipay success: source 支付宝", "支付宝".equals(r.source));
        check("alipay success: amount 681", r.amountCents == 681);
        check("alipay success: merchant from label pair",
                "上海拉扎斯信息科技有限公司".equals(r.merchant));

        // ---- explicit 收款方：X sentence ----
        r = AccessibilityPayParser.parse(page(
                "付款成功", "收款方：蜜雪冰城", "¥9.90", "完成"), WX);
        check("pattern 收款方：X merchant", "蜜雪冰城".equals(r.merchant));
        check("pattern 收款方：X amount", r.amountCents == 990);

        // ---- 向X付款 sentence ----
        r = AccessibilityPayParser.parse(page(
                "已支付", "向茶瀑布付款¥6.90", "完成"), WX);
        check("pattern 向X付款 merchant", "茶瀑布".equals(r.merchant));
        check("pattern 向X付款 amount", r.amountCents == 690);

        // ---- income: red packet stored to 零钱 ----
        r = AccessibilityPayParser.parse(page(
                "红包已存入零钱", "¥8.88", "来自妈妈的红包", "完成"), WX);
        check("income red packet: OK", r.outcome == AccessibilityPayParser.Outcome.OK);
        check("income red packet: direction 收入", "收入".equals(r.direction));
        check("income red packet: payer", "妈妈".equals(r.merchant));

        // ---- income: refund ----
        r = AccessibilityPayParser.parse(page(
                "退款成功", "¥25.50", "商户：京东商城", "完成"), ALI);
        check("income refund: direction 收入", "收入".equals(r.direction));
        check("income refund: merchant", "京东商城".equals(r.merchant));

        // ---- password page never parses, even with success wording ----
        r = AccessibilityPayParser.parse(page(
                "请输入支付密码", "第二餐厅一楼", "¥12.00", "支付成功"), WX);
        check("password page: PASSWORD_PAGE",
                r.outcome == AccessibilityPayParser.Outcome.PASSWORD_PAGE);
        check("password page: no merchant", r.merchant == null);
        r = AccessibilityPayParser.parse(page("指纹验证", "¥12.00"), ALI);
        check("fingerprint page: PASSWORD_PAGE",
                r.outcome == AccessibilityPayParser.Outcome.PASSWORD_PAGE);

        // ---- chat page with money but no success signal: not payment ----
        r = AccessibilityPayParser.parse(page(
                "妈妈", "给你转了¥100.00，记得吃饭", "好的", "¥100.00"), WX);
        check("chat with amount: NOT_PAYMENT",
                r.outcome == AccessibilityPayParser.Outcome.NOT_PAYMENT);
        check("chat with amount: no merchant stored", r.merchant == null);
        r = AccessibilityPayParser.parse(page(
                "[微信红包]恭喜发财，大吉大利", "领取红包"), WX);
        check("unclaimed red packet page: NOT_PAYMENT",
                r.outcome == AccessibilityPayParser.Outcome.NOT_PAYMENT);

        // ---- signal + amount, no merchant: record nothing ----
        r = AccessibilityPayParser.parse(page(
                "支付成功", "¥12.00", "支付方式", "零钱", "完成", "查看详情"), WX);
        check("no merchant: NO_MERCHANT",
                r.outcome == AccessibilityPayParser.Outcome.NO_MERCHANT);
        check("no merchant: amount still read", r.amountCents == 1200);
        check("no merchant: merchant null", r.merchant == null);

        // ---- signal but no amount ----
        r = AccessibilityPayParser.parse(page("支付成功", "第二餐厅一楼", "完成"), WX);
        check("no amount: NO_AMOUNT", r.outcome == AccessibilityPayParser.Outcome.NO_AMOUNT);

        // ---- discount amount on success page is not the tx amount ----
        r = AccessibilityPayParser.parse(page(
                "支付成功", "蜜雪冰城", "¥9.90", "优惠立减¥1.00", "完成"), ALI);
        check("discount trap: amount 990", r.amountCents == 990);
        check("discount trap: merchant", "蜜雪冰城".equals(r.merchant));

        // ---- other packages / empty input ----
        r = AccessibilityPayParser.parse(page("支付成功", "¥1.00", "完成"), "com.example.other");
        check("other package: NOT_PAYMENT",
                r.outcome == AccessibilityPayParser.Outcome.NOT_PAYMENT);
        r = AccessibilityPayParser.parse(page(), WX);
        check("empty page: NOT_PAYMENT",
                r.outcome == AccessibilityPayParser.Outcome.NOT_PAYMENT);
        check("shielded page (0 nodes): no signal",
                !AccessibilityPayParser.hasPaySignal(page()));

        // ---- debounce: same page re-firing within 60s ----
        String key = AccessibilityPayParser.debounceKey(WX, 1200, "第二餐厅一楼");
        long now = 1_700_000_000_000L;
        check("debounce: same key 1s later",
                AccessibilityPayParser.isDebounced(key, now, key, now + 1000));
        check("debounce: same key 59s later",
                AccessibilityPayParser.isDebounced(key, now, key, now + 59_000));
        check("debounce: same key 60s later free",
                !AccessibilityPayParser.isDebounced(key, now, key, now + 60_000));
        check("debounce: different merchant free",
                !AccessibilityPayParser.isDebounced(key, now,
                        AccessibilityPayParser.debounceKey(WX, 1200, "第一餐厅"), now + 1000));
        check("debounce: different amount free",
                !AccessibilityPayParser.isDebounced(key, now,
                        AccessibilityPayParser.debounceKey(WX, 1300, "第二餐厅一楼"), now + 1000));
        check("debounce: no last key free",
                !AccessibilityPayParser.isDebounced(null, 0, key, now));

        // ---- category: user history beats keyword inference ----
        check("category: history wins over keyword guess",
                "餐饮-聚餐请客".equals(AccessibilityPayParser.chooseCategory(
                        "第二餐厅一楼", false, "餐饮-聚餐请客")));
        check("category: no history -> keyword guess",
                "餐饮-正餐".equals(AccessibilityPayParser.chooseCategory(
                        "第二餐厅一楼", false, null)));
        check("category: generic history does not block guess",
                "餐饮-饮品咖啡".equals(AccessibilityPayParser.chooseCategory(
                        "蜜雪冰城", false, "其他支出")));
        check("category: income guess",
                "红包".equals(AccessibilityPayParser.chooseCategory(
                        "妈妈的红包", true, null)));

        // ---- merge order 1: notification placeholder first, a11y fills it ----
        List<MergeLogic.Entry> store = new ArrayList<>();
        store.add(new MergeLogic.Entry("微信", 1200, "支出",
                "微信支付（待填收款方）", now, "其他支出", "通知原文：已支付¥12.00"));
        MergeLogic.Entry a11y = new MergeLogic.Entry("微信", 1200, "支出",
                "第二餐厅一楼", now + 30_000, "餐饮-正餐", "无障碍识别（支付成功页）");
        MergeLogic.Result mr = MergeLogic.apply(store, a11y);
        check("merge placeholder-first: MERGED_UPDATED",
                mr == MergeLogic.Result.MERGED_UPDATED);
        check("merge placeholder-first: one entry", store.size() == 1);
        check("merge placeholder-first: merchant filled",
                "第二餐厅一楼".equals(store.get(0).title));
        check("merge placeholder-first: category filled",
                "餐饮-正餐".equals(store.get(0).category));

        // ---- merge order 2: a11y first, notification placeholder blocked ----
        store = new ArrayList<>();
        store.add(new MergeLogic.Entry("支付宝", 681, "支出",
                "上海拉扎斯信息科技有限公司", now, "餐饮-外卖", "无障碍识别（支付成功页）"));
        MergeLogic.Entry notif = new MergeLogic.Entry("支付宝", 681, "支出",
                "支付宝支出（待填收款方）", now + 60_000, "其他支出", "通知原文：一笔6.81元的支出");
        mr = MergeLogic.apply(store, notif);
        check("merge a11y-first: SKIPPED_HAS_MERCHANT",
                mr == MergeLogic.Result.SKIPPED_HAS_MERCHANT);
        check("merge a11y-first: still one entry", store.size() == 1);
        check("merge a11y-first: merchant kept",
                "上海拉扎斯信息科技有限公司".equals(store.get(0).title));

        // ---- accessibility enabled-state exact component match ----
        String cls = "com.kumu.billagg.PayAccessibilityService";
        check("a11y enabled: full class form",
                StatusLogic.isComponentEnabled(
                        "com.kumu.billagg/com.kumu.billagg.PayAccessibilityService",
                        "com.kumu.billagg", cls));
        check("a11y enabled: shortened class form",
                StatusLogic.isComponentEnabled(
                        "com.other/.Foo:com.kumu.billagg/.PayAccessibilityService",
                        "com.kumu.billagg", cls));
        check("a11y enabled: lookalike package rejected",
                !StatusLogic.isComponentEnabled(
                        "com.kumu.billagg2/com.kumu.billagg.PayAccessibilityService",
                        "com.kumu.billagg", cls));
        check("a11y enabled: other service same app rejected",
                !StatusLogic.isComponentEnabled(
                        "com.kumu.billagg/.PayNotificationListener",
                        "com.kumu.billagg", cls));
        check("a11y enabled: null/empty rejected",
                !StatusLogic.isComponentEnabled(null, "com.kumu.billagg", cls)
                        && !StatusLogic.isComponentEnabled("", "com.kumu.billagg", cls));
        check("a11y line: on says 已开启",
                StatusLogic.accessibilityLineText(true).contains("已开启"));
        check("a11y line: off says 未开启 + manual",
                StatusLogic.accessibilityLineText(false).contains("未开启")
                        && StatusLogic.accessibilityLineText(false).contains("本人"));

        System.out.println("TestV9: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
