import com.kumu.billagg.*;
import java.util.*;

/** v23 category expansion: counts, mapping, inference, legacy reachability. */
public class TestV23 {
    static int pass = 0, fail = 0;
    static void ok(boolean c, String name) {
        if (c) pass++; else { fail++; System.out.println("FAIL " + name); }
    }
    static void eq(String name, Object exp, Object act) {
        ok(exp == null ? act == null : exp.equals(act), name + " exp=" + exp + " act=" + act);
    }
    public static void main(String[] args) {
        List<EntryPageLogic.Group> out = EntryPageLogic.displayGroups(false, "", "");
        List<EntryPageLogic.Group> in = EntryPageLogic.displayGroups(true, "", "");
        ok(out.size() >= 24 && out.size() <= 28, "expense groups 24-28: " + out.size());
        ok(in.size() >= 12 && in.size() <= 14, "income groups 12-14: " + in.size());
        // student high-frequency first screen (first 10 groups)
        String[] first = {"三餐", "零食饮品", "纯净水饮水", "洗澡洗衣", "复印打印",
                "话费网费", "交通", "学习教育", "日用品", "衣服鞋包"};
        for (int i = 0; i < first.length; i++)
            eq("order " + i, first[i], out.get(i).name);
        int subTotal = 0;
        Set<String> reachable = new HashSet<>();
        for (EntryPageLogic.Group g : out) {
            ok(g.subs.size() <= 8, "subs <=8 " + g.name + "=" + g.subs.size());
            if (!g.name.equals("其它") && !g.name.equals("转账"))
                ok(g.subs.size() >= 3, "subs >=3 " + g.name + "=" + g.subs.size());
            ok(g.icon != null && !g.icon.isEmpty(), "icon " + g.name);
            reachable.add(g.storedSingle);
            for (EntryPageLogic.Sub s : g.subs) { reachable.add(s.stored); subTotal++; }
        }
        ok(subTotal >= 110, "expense subs total " + subTotal);
        for (String c : CategoryLogic.expenseCategories())
            ok(reachable.contains(c), "selectable reachable " + c);
        Set<String> inReach = new HashSet<>();
        for (EntryPageLogic.Group g : in) {
            inReach.add(g.storedSingle);
            for (EntryPageLogic.Sub s : g.subs) inReach.add(s.stored);
        }
        for (String c : CategoryLogic.incomeCategories())
            ok(inReach.contains(c), "income reachable " + c);

        // legacy stored -> display, old data not lost
        eq("餐饮-午餐", "三餐-午餐", EntryPageLogic.displayCategory(false, "餐饮-午餐", "", ""));
        eq("购物-服饰鞋包", "衣服鞋包-服饰鞋包", EntryPageLogic.displayCategory(false, "购物-服饰鞋包", "", ""));
        eq("餐饮-零食水果", "零食饮品-零食", EntryPageLogic.displayCategory(false, "餐饮-零食水果", "", ""));
        eq("生活-话费流量", "话费网费-话费流量", EntryPageLogic.displayCategory(false, "生活-话费流量", "", ""));
        eq("交通-火车机票 legacy", "交通-火车机票", EntryPageLogic.displayCategory(false, "交通-火车机票", "", ""));
        eq("工资兼职 legacy", "工资", EntryPageLogic.displayCategory(true, "工资兼职", "", ""));
        eq("红包收入 legacy", "红包", EntryPageLogic.displayCategory(true, "红包收入", "", ""));
        eq("其他收入", "其它收入", EntryPageLogic.displayCategory(true, "其他收入", "", ""));
        ok(EntryPageLogic.groupForStored(out, "餐饮").name.equals("三餐"), "legacy 餐饮 group");
        ok(EntryPageLogic.groupForStored(out, "购物-数码电器").name.equals("数码电器"), "legacy 数码 group");
        ok(EntryPageLogic.groupForStored(out, "生活-洗澡").name.equals("洗澡洗衣"), "legacy 洗澡 group");

        // aggregate buckets merge old + new
        eq("agg old clothes", "衣服鞋包", CategoryLogic.aggregateKey("购物-服饰鞋包"));
        eq("agg new clothes", "衣服鞋包", CategoryLogic.aggregateKey("衣服鞋包-鞋子"));
        eq("agg meal", "三餐", CategoryLogic.aggregateKey("餐饮-外卖"));
        eq("agg snack", "零食饮品", CategoryLogic.aggregateKey("餐饮-饮品咖啡"));
        eq("agg print", "复印打印", CategoryLogic.aggregateKey("学习-文具打印"));
        eq("agg income old", "红包", CategoryLogic.aggregateKey("红包收入"));
        eq("agg invest sub", "投资理财", CategoryLogic.aggregateKey("投资理财-利息"));
        {
            List<MergeLogic.Entry> es = new ArrayList<>();
            long T = 1767225600000L; // 2026-01-01-ish, after month start below
            es.add(new MergeLogic.Entry("微信", 1000, "支出", "旧衣", T, "购物-服饰鞋包", ""));
            es.add(new MergeLogic.Entry("微信", 2000, "支出", "新鞋", T, "衣服鞋包-鞋子", ""));
            StatsLogic.Stats st = StatsLogic.compute(es, 0);
            ok(st.outByCategory.size() == 1
                    && st.outByCategory.get("衣服鞋包") == 3000L, "stats merge old+new");
        }

        // inference: new keywords
        eq("纯净水", "纯净水饮水-纯净水", CategoryLogic.guess("纯净水", false));
        eq("桶装水", "纯净水饮水-纯净水", CategoryLogic.guess("桶装水订水", false));
        eq("复印", "复印打印-复印", CategoryLogic.guess("校门口复印店", false));
        eq("打印", "学习-文具打印", CategoryLogic.guess("打印论文", false));
        eq("洗衣", "洗澡洗衣-洗衣", CategoryLogic.guess("自助洗衣", false));
        eq("洗澡", "生活-洗澡", CategoryLogic.guess("洗澡刷卡", false));
        eq("ChatGPT", "数码电器-AI工具", CategoryLogic.guess("ChatGPT订阅", false));
        eq("AI工具", "数码电器-AI工具", CategoryLogic.guess("AI工具会员", false));
        eq("份子钱", "人情社交-份子钱", CategoryLogic.guess("份子钱", false));
        eq("奶茶 stays", "餐饮-饮品咖啡", CategoryLogic.guess("蜜雪冰城奶茶", false));
        eq("话费 not 充值", "生活-话费流量", CategoryLogic.guess("中国移动话费充值", false));
        eq("火车 split", "交通-火车", CategoryLogic.guess("12306火车票", false));
        eq("机票 split", "交通-机票", CategoryLogic.guess("机票订单", false));
        eq("水果", "零食饮品-水果", CategoryLogic.guess("水果店", false));
        eq("学费", "学习-学费", CategoryLogic.guess("缴纳学费", false));
        eq("兼职 income", "兼职副业", CategoryLogic.guess("兼职工资到账", true));
        eq("工资 income", "工资", CategoryLogic.guess("工资代发", true));
        eq("奖学金 income", "奖学金", CategoryLogic.guess("奖学金到账", true));
        eq("报销 income", "报销款", CategoryLogic.guess("报销款到账", true));
        eq("余额宝 income", "投资理财-余额宝收益", CategoryLogic.guess("余额宝收益", true));
        eq("二手 income", "二手出售", CategoryLogic.guess("二手出售收款", true));
        eq("红包 income", "红包", CategoryLogic.guess("红包已存入零钱", true));

        // custom categories preserved on top of new taxonomy
        String text = EntryPageLogic.addCustom("", "三餐", "夜市", "meal");
        text = EntryPageLogic.addCustom(text, "咖啡馆", "", "drink");
        List<EntryPageLogic.Group> withCustom = EntryPageLogic.displayGroups(false, text, "");
        ok(withCustom.size() == out.size() + 1, "custom group added");
        eq("custom sub display", "三餐-夜市",
                EntryPageLogic.displayCategory(false, "餐饮-夜市", text, ""));

        // icons for new groups
        ok(!CategoryLogic.iconChar("纯净水饮水-纯净水").equals("账"), "icon water");
        ok(!CategoryLogic.iconChar("数码电器-AI工具").equals("账"), "icon AI");
        ok(EntryPageLogic.searchIcons("纯净水").contains("water"), "icon search water");
        ok(EntryPageLogic.searchIcons("打印").contains("print"), "icon search print");

        System.out.println("TestV23: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
