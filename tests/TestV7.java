import com.kumu.billagg.CardParser;
import com.kumu.billagg.CategoryLogic;
import com.kumu.billagg.ImportMergeLogic;
import com.kumu.billagg.MergeLogic;
import com.kumu.billagg.NotifParser;
import com.kumu.billagg.StatsLogic;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * v7 tests (synthetic fixtures; income notification formats are plausible
 * WeChat/Alipay arrival wordings, NOT yet calibrated on real samples):
 * income auto-recording, anti-false-record guards, income placeholder
 * merge/import-backfill, two-level categories, 一级 stats aggregation.
 */
public class TestV7 {
    static int pass = 0, fail = 0;

    static void check(String name, boolean cond) {
        if (cond) { pass++; System.out.println("PASS " + name); }
        else { fail++; System.out.println("FAIL " + name); }
    }
    static void eq(String name, Object exp, Object act) {
        boolean ok = exp == null ? act == null : exp.equals(act);
        if (!ok) System.out.println("  expected=" + exp + " actual=" + act);
        check(name, ok);
    }
    static long ts(int y, int mon, int d, int h, int min) {
        Calendar c = Calendar.getInstance();
        c.set(y, mon - 1, d, h, min, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }
    static NotifParser.Parsed wx(String title, String text, long t) {
        return NotifParser.parseWallet(NotifParser.SRC_WECHAT, title, text, t);
    }
    static NotifParser.Parsed ali(String title, String text, long t) {
        return NotifParser.parseWallet(NotifParser.SRC_ALIPAY, title, text, t);
    }

    public static void main(String[] args) {
        long T = ts(2026, 12, 15, 12, 0);
        long MIN = 60_000L;

        // ---------- WeChat income arrivals ----------
        NotifParser.Parsed p;
        p = wx("微信支付", "收款到账¥100.00，来自张三的转账", T);
        check("wx-in1 parsed", p != null);
        eq("wx-in1 amount", 10000L, p.amountCents);
        eq("wx-in1 direction", "收入", p.direction);
        eq("wx-in1 payer title", "张三", p.title);
        eq("wx-in1 category", "转账收款", p.category);
        eq("wx-in1 payeeMissing", false, p.payeeMissing);

        p = wx("微信支付", "李四向你转账¥50.00，已存入零钱", T);
        check("wx-in2 parsed", p != null);
        eq("wx-in2 amount", 5000L, p.amountCents);
        eq("wx-in2 payer", "李四", p.title);
        eq("wx-in2 category", "转账收款", p.category);

        p = wx("微信支付", "你收到来自王五的转账，¥200.00已存入零钱", T);
        check("wx-in3 parsed", p != null);
        eq("wx-in3 amount", 20000L, p.amountCents);
        eq("wx-in3 payer", "王五", p.title);

        p = wx("微信支付", "红包已存入零钱 ¥5.00", T);
        check("wx-hb1 parsed", p != null);
        eq("wx-hb1 amount (红包 not coupon trap)", 500L, p.amountCents);
        eq("wx-hb1 direction", "收入", p.direction);
        eq("wx-hb1 placeholder", "微信收入（待填付款方）", p.title);
        eq("wx-hb1 category", "红包", p.category);
        eq("wx-hb1 payeeMissing", true, p.payeeMissing);

        p = wx("微信支付", "你已领取赵六的红包，¥8.88已存入零钱", T);
        check("wx-hb2 parsed", p != null);
        eq("wx-hb2 amount", 888L, p.amountCents);
        eq("wx-hb2 payer", "赵六", p.title);
        eq("wx-hb2 category", "红包", p.category);

        p = wx("微信支付", "退款到账¥20.00，已存入零钱", T);
        check("wx-refund parsed", p != null);
        eq("wx-refund amount", 2000L, p.amountCents);
        eq("wx-refund direction", "收入", p.direction);
        eq("wx-refund category", "退款返现", p.category);

        p = wx("微信支付", "[3条]微信支付: 收款到账¥66.00", T);
        check("wx-in placeholder parsed", p != null);
        eq("wx-in placeholder amount", 6600L, p.amountCents);
        eq("wx-in placeholder title", "微信收入（待填付款方）", p.title);

        // ---------- Alipay income arrivals ----------
        p = ali("交易提醒", "你有一笔50.00元的收入，点击领6元话费券。", T);
        check("ali-in1 parsed", p != null);
        eq("ali-in1 amount not coupon", 5000L, p.amountCents);
        eq("ali-in1 direction", "收入", p.direction);
        eq("ali-in1 placeholder", "支付宝收入（待填付款方）", p.title);

        p = ali("支付宝", "收款到账100.00元，付款方：孙七", T);
        check("ali-in2 parsed", p != null);
        eq("ali-in2 amount", 10000L, p.amountCents);
        eq("ali-in2 payer", "孙七", p.title);

        p = ali("支付宝", "你收到一笔转账，¥200.00已到账", T);
        check("ali-in3 parsed", p != null);
        eq("ali-in3 amount", 20000L, p.amountCents);
        eq("ali-in3 category", "转账收款", p.category);

        p = ali("支付宝", "红包到账¥3.50，已存入余额", T);
        check("ali-hb parsed", p != null);
        eq("ali-hb amount", 350L, p.amountCents);
        eq("ali-hb category", "红包", p.category);

        p = ali("支付宝", "退款成功，¥15.00已退回余额", T);
        check("ali-refund parsed", p != null);
        eq("ali-refund amount", 1500L, p.amountCents);
        eq("ali-refund direction", "收入", p.direction);
        eq("ali-refund category", "退款返现", p.category);

        p = ali("支付宝", "余额到账¥88.00", T);
        check("ali-balance parsed", p != null);
        eq("ali-balance direction", "收入", p.direction);
        eq("ali-balance amount", 8800L, p.amountCents);

        // ---------- anti-false-record guards ----------
        check("guard: unclaimed chat red packet not recorded",
                wx("张三", "[微信红包]恭喜发财，大吉大利", T) == null);
        check("guard: unclaimed red packet with amount text not recorded",
                wx("张三", "[微信红包]¥100.00", T) == null);
        check("guard: pending transfer 请收款 not recorded",
                wx("张三", "[转账]请你收款", T) == null);
        check("guard: pending transfer with amount not recorded",
                wx("微信支付", "张三向你转账¥100.00，请收款", T) == null);
        check("guard: marketing 最高可得 not recorded",
                ali("支付宝", "领红包啦，最高可得88元，点击领取", T) == null);
        check("guard: marketing 点击领取话费券 not recorded",
                ali("支付宝", "点击领取6元话费券，过期作废", T) == null);
        check("guard: marketing 红包雨 not recorded",
                ali("支付宝", "红包雨来袭，瓜分100万现金红包", T) == null);
        check("guard: plain chat mentioning money not recorded",
                wx("张三", "明天我给你转账100元", T) == null);
        check("guard: chat amount no signal not recorded",
                wx("张三", "这顿饭花了50元", T) == null);
        check("guard: login reminder not recorded",
                wx("微信支付", "登录提醒：你的账号在新设备登录", T) == null);

        // ---------- expense regression (real samples still parse) ----------
        p = wx("微信支付", "[5条]微信支付: 已支付¥9.90", T);
        check("exp wx parsed", p != null);
        eq("exp wx amount", 990L, p.amountCents);
        eq("exp wx direction", "支出", p.direction);
        eq("exp wx placeholder", "微信支付（待填收款方）", p.title);
        p = ali("交易提醒", "你有一笔6.81元的支出，点击领6元话费券。", T);
        check("exp ali parsed", p != null);
        eq("exp ali amount", 681L, p.amountCents);
        eq("exp ali direction", "支出", p.direction);

        // ---------- payer extraction units ----------
        eq("payer 来自X的转账", "张三", NotifParser.payer("收款到账¥100，来自张三的转账"));
        eq("payer X向你转账", "李四", NotifParser.payer("李四向你转账¥50"));
        eq("payer 收到X的红包", "王五", NotifParser.payer("收到王五的红包，已存入零钱"));
        eq("payer none", "", NotifParser.payer("收款到账¥100.00"));

        // ---------- income placeholder + bank 动账 merge ----------
        {
            List<MergeLogic.Entry> store = new ArrayList<>();
            NotifParser.Parsed aliIn = ali("交易提醒", "你有一笔200.00元的收入", T);
            eq("merge-in insert placeholder", MergeLogic.Result.INSERTED,
                    MergeLogic.apply(store, aliIn.toEntry()));
            NotifParser.Parsed bankIn = NotifParser.parseBank("动账通知",
                    "尾号1234卡12月15日12:03收入(支付宝-孙七)200.00元", T);
            check("merge-in bank parsed", bankIn != null);
            eq("merge-in bank direction", "收入", bankIn.direction);
            eq("merge-in bank payer", "孙七", bankIn.title);
            eq("merge-in merged", MergeLogic.Result.MERGED_UPDATED,
                    MergeLogic.apply(store, bankIn.toEntry()));
            eq("merge-in one entry", 1, store.size());
            eq("merge-in title payer", "孙七", store.get(0).title);
            eq("merge-in direction kept", "收入", store.get(0).direction);
        }
        // reverse order: bank first, platform placeholder second -> skipped
        {
            List<MergeLogic.Entry> store = new ArrayList<>();
            NotifParser.Parsed bankIn = NotifParser.parseBank("动账通知",
                    "尾号1234卡12月15日12:00收入(支付宝-孙七)200.00元", T);
            MergeLogic.apply(store, bankIn.toEntry());
            NotifParser.Parsed aliIn = ali("交易提醒", "你有一笔200.00元的收入", T + 2 * MIN);
            eq("merge-in-rev skipped", MergeLogic.Result.SKIPPED_HAS_MERCHANT,
                    MergeLogic.apply(store, aliIn.toEntry()));
            eq("merge-in-rev one entry", 1, store.size());
        }
        // ICBC salary income category
        p = NotifParser.parseBank("动账通知",
                "尾号1234卡12月15日09:00收入(代发工资-某科技有限公司)5000.00元", T);
        check("bank salary parsed", p != null);
        eq("bank salary category", "工资", p.category);
        eq("bank salary source 银行卡", "银行卡", p.source);

        // ---------- CSV import backfills income placeholder ----------
        {
            List<MergeLogic.Entry> store = new ArrayList<>();
            store.add(new MergeLogic.Entry("微信", 500, "收入",
                    "微信收入（待填付款方）", T, "红包", "通知原文：红包已存入零钱"));
            MergeLogic.Entry csv = new MergeLogic.Entry("微信", 500, "收入",
                    "赵六", T + 3 * MIN, "转账红包", "");
            ImportMergeLogic.Result r = ImportMergeLogic.apply(store, csv);
            eq("import-in merged", ImportMergeLogic.Outcome.MERGED_UPDATED, r.outcome);
            eq("import-in one entry", 1, store.size());
            eq("import-in payer backfilled", "赵六", store.get(0).title);
            eq("import-in category 红包", "红包", store.get(0).category);
            check("import-in note 补全付款方", store.get(0).note.contains("账单导入补全付款方"));
            check("import-in original note kept", store.get(0).note.contains("通知原文"));
        }
        // income CSV row must not consume an expense placeholder
        {
            List<MergeLogic.Entry> store = new ArrayList<>();
            store.add(new MergeLogic.Entry("微信", 500, "支出",
                    "微信支付（待填收款方）", T, "其他支出", ""));
            MergeLogic.Entry csv = new MergeLogic.Entry("微信", 500, "收入",
                    "赵六", T + MIN, "", "");
            eq("import-in cross-direction inserted", ImportMergeLogic.Outcome.INSERTED,
                    ImportMergeLogic.apply(store, csv).outcome);
            eq("import-in cross-direction two entries", 2, store.size());
        }

        // ---------- two-level category inference ----------
        eq("cat 食堂->餐饮-正餐", "餐饮-正餐", CategoryLogic.guess("第二餐厅一楼-扫码支付", false));
        eq("cat 外卖->餐饮-外卖", "餐饮-外卖", CategoryLogic.guess("美团外卖", false));
        eq("cat 奶茶->餐饮-饮品咖啡", "餐饮-饮品咖啡", CategoryLogic.guess("蜜雪冰城奶茶", false));
        eq("cat 咖啡->餐饮-饮品咖啡", "餐饮-饮品咖啡", CategoryLogic.guess("瑞幸咖啡", false));
        eq("cat 打车->交通-打车", "交通-打车", CategoryLogic.guess("滴滴出行打车", false));
        eq("cat 地铁->交通-公交地铁", "交通-公交地铁", CategoryLogic.guess("郑州地铁乘车码", false));
        eq("cat 超市->购物-日用品", "购物-日用品", CategoryLogic.guess("永辉超市", false));
        eq("cat 便利店->购物-日用品", "购物-日用品", CategoryLogic.guess("便利店", false));
        eq("cat 书店->学习-书籍资料", "学习-书籍资料", CategoryLogic.guess("新华书店", false));
        eq("cat 课程->学习-课程培训", "学习-课程培训", CategoryLogic.guess("网课课程", false));
        eq("cat 话费->生活-话费流量 (not 充值)", "生活-话费流量",
                CategoryLogic.guess("中国移动话费充值", false));
        eq("cat 饭卡充值->充值", "充值", CategoryLogic.guess("校园卡充值", false));
        eq("cat 游戏->娱乐-游戏", "娱乐-游戏", CategoryLogic.guess("Steam游戏", false));
        eq("cat 影视->娱乐-影视音乐", "娱乐-影视音乐", CategoryLogic.guess("爱奇艺会员", false));
        eq("cat 药店->医疗健康-药品", "医疗健康-药品", CategoryLogic.guess("大药房", false));
        eq("cat 医院->医疗健康-就医", "医疗健康-就医", CategoryLogic.guess("市医院挂号", false));
        eq("cat 发红包->人情社交-红包礼金", "人情社交-红包礼金", CategoryLogic.guess("微信红包", false));
        eq("cat 退款收入->退款返现", "退款返现", CategoryLogic.guess("退款到账", true));
        eq("cat 转账收款", "转账收款", CategoryLogic.guess("收到转账", true));
        eq("cat unknown expense", "其他支出", CategoryLogic.guess("某公司", false));
        eq("cat unknown income", "其他收入", CategoryLogic.guess("某公司", true));

        // taxonomy completeness (task-required groups/subs exist)
        List<String> exp = CategoryLogic.expenseCategories();
        for (String need : new String[]{"餐饮-正餐", "餐饮-外卖", "餐饮-饮品咖啡", "餐饮-零食水果",
                "餐饮-聚餐请客", "交通-公交地铁", "交通-打车", "交通-共享单车", "交通-火车", "交通-机票", "交通-加油", "交通-停车", "购物-日用品", "购物-服饰鞋包", "购物-数码电器", "购物-网购快递",
                "购物-美妆个护", "学习-书籍资料", "学习-课程培训", "学习-考试报名", "学习-文具打印",
                "生活-房租水电", "生活-话费流量", "生活-宽带网络", "生活-维修家政", "生活-订阅会员",
                "娱乐-游戏", "娱乐-影视音乐", "娱乐-运动健身", "娱乐-旅行住宿", "娱乐-演出展览",
                "医疗健康-药品", "医疗健康-就医", "医疗健康-体检", "人情社交-红包礼金",
                "人情社交-礼物", "金融-手续费", "金融-利息", "金融-保险", "其他支出"}) {
            check("taxonomy has " + need, exp.contains(need));
        }
        List<String> inc = CategoryLogic.incomeCategories();
        for (String need : new String[]{"工资", "兼职副业", "生活费", "奖学金", "补助补贴",
                "转账收款", "红包", "退款返现", "报销款", "投资理财", "其他收入"}) {
            check("taxonomy income has " + need, inc.contains(need));
        }
        eq("topLevel two-level", "餐饮", CategoryLogic.topLevel("餐饮-外卖"));
        eq("topLevel legacy", "餐饮", CategoryLogic.topLevel("餐饮"));
        eq("topLevel empty", "其他", CategoryLogic.topLevel(""));
        check("excluded 充值", CategoryLogic.isExcludedFromStats("充值"));
        check("excluded 内部转账", CategoryLogic.isExcludedFromStats("内部转账"));
        check("not excluded 话费", !CategoryLogic.isExcludedFromStats("生活-话费流量"));

        // meal-card defaults
        long now = ts(2026, 12, 15, 12, 0);
        CardParser.Entry meal = CardParser.normalize("第二餐厅一楼-扫码支付", "-12.00",
                "二维码支付", "今天 12:00", "第二餐厅一楼-扫码支付\n-12.00\n二维码支付\n今天 12:00", now);
        check("card meal parsed", meal != null);
        eq("card meal category 餐饮-午餐 (v14 meal by time)", "餐饮-午餐", meal.category);
        CardParser.Entry top = CardParser.normalize("微信支付转账", "+100.00",
                "充值", "今天 11:58", "微信支付转账\n+100.00\n充值\n今天 11:58", now);
        check("card topup parsed", top != null);
        eq("card topup category 充值", "充值", top.category);

        // ---------- stats: 一级 aggregation + exclusions ----------
        {
            long mStart = ts(2026, 12, 1, 0, 0);
            List<MergeLogic.Entry> es = new ArrayList<>();
            es.add(new MergeLogic.Entry("饭卡", 1200, "支出", "食堂", T, "餐饮-正餐", ""));
            es.add(new MergeLogic.Entry("支付宝", 2000, "支出", "外卖", T, "餐饮-外卖", ""));
            es.add(new MergeLogic.Entry("微信", 800, "支出", "旧记录", T, "餐饮", "")); // legacy
            es.add(new MergeLogic.Entry("微信", 990, "支出", "奶茶", T, "餐饮-饮品咖啡", ""));
            es.add(new MergeLogic.Entry("饭卡", 10000, "收入", "充值", T, "充值", ""));
            es.add(new MergeLogic.Entry("微信", 5000, "支出", "转到银行卡", T, "内部转账", ""));
            es.add(new MergeLogic.Entry("银行卡", 5000, "收入", "微信转入", T, "内部转账", ""));
            es.add(new MergeLogic.Entry("微信", 500, "收入", "红包", T, "红包收入", ""));
            es.add(new MergeLogic.Entry("支付宝", 20000, "收入", "孙七", T, "转账收入", ""));
            StatsLogic.Stats st = StatsLogic.compute(es, mStart);
            eq("stats 三餐一级汇总", 4000L, st.outByCategory.get("三餐"));
            eq("stats 零食饮品汇总", 990L, st.outByCategory.get("零食饮品"));
            eq("stats totalOut excludes 内部转账", 4990L, st.totalOut);
            eq("stats totalIn excludes 充值/内部转账", 20500L, st.totalIn);
            eq("stats recharge separate", 10000L, st.recharge);
            eq("stats internal separate", 5000L, st.internal);
            check("stats no 充值 category bucket", !st.outByCategory.containsKey("充值"));
            eq("stats in 红包", 500L, st.inByCategory.get("红包"));
            eq("stats in 转账收款", 20000L, st.inByCategory.get("转账收款"));
        }

        System.out.println("\nTestV7: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
