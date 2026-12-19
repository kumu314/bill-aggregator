import com.kumu.billagg.*;
import java.util.*;

public class TestV19 {
    static int pass = 0, fail = 0;
    static void ok(boolean c, String name) {
        if (c) pass++; else { fail++; System.out.println("FAIL " + name); }
    }
    static EntryPageLogic.Group find(List<EntryPageLogic.Group> gs, String name) {
        for (EntryPageLogic.Group g : gs) if (g.name.equals(name)) return g;
        return null;
    }
    public static void main(String[] args) {
        // ---- video taxonomy order & mapping ----
        List<EntryPageLogic.Group> out = EntryPageLogic.displayGroups(false, "", "");
        String[] expect = {"三餐","零食饮品","纯净水饮水","洗澡洗衣","复印打印","话费网费",
                "交通","学习教育","日用品","衣服鞋包","美妆个护","娱乐休闲","运动健身","旅行",
                "医疗健康","人情社交","居住","数码电器","宠物","家庭孩子","工作办公","金融保险",
                "捐赠公益","食品食材","恋爱约会","转账","其它"};
        ok(out.size() == expect.length, "expense group count");
        for (int i = 0; i < expect.length; i++)
            ok(out.get(i).name.equals(expect[i]), "group order " + expect[i]);
        EntryPageLogic.Group meals = find(out, "三餐");
        ok(meals != null && meals.hasSubs(), "三餐 has subs");
        ok(meals.subs.get(0).name.equals("午餐") && meals.subs.get(0).stored.equals("餐饮-午餐"), "午餐 stored");
        ok(meals.subs.get(1).name.equals("晚餐") && meals.subs.get(1).stored.equals("餐饮-晚餐"), "晚餐 stored");
        ok(meals.subs.get(2).name.equals("早餐") && meals.subs.get(2).stored.equals("餐饮-早餐"), "早餐 stored");
        ok(find(out, "零食饮品").storedSingle.equals("餐饮-零食水果"), "零食 stored");
        ok(find(out, "衣服鞋包").storedSingle.equals("购物-服饰鞋包"), "衣服 stored");
        ok(find(out, "话费网费").subs.get(0).stored.equals("生活-话费流量"), "话费 stored not 充值");
        ok(find(out, "居住").defaultStored().equals("居住-房租"), "居住 stored");
        ok(find(out, "洗澡洗衣").storedSingle.equals("生活-洗澡"), "洗澡 stored");
        ok(find(out, "纯净水饮水").storedSingle.equals("纯净水饮水-纯净水"), "纯净水 stored");
        ok(find(out, "其它").storedSingle.equals("其他支出"), "其它 stored");
        ok(find(out, "人情社交").storedSingle.equals("人情社交-红包礼金"), "人情 stored");
        ok(find(out, "数码电器").storedSingle.equals("购物-数码电器"), "数码 stored");
        // every legacy expense category reachable from the grid
        Set<String> reachable = new HashSet<>();
        for (EntryPageLogic.Group g : out) {
            reachable.add(g.storedSingle);
            for (EntryPageLogic.Sub s : g.subs) reachable.add(s.stored);
        }
        for (String c : CategoryLogic.expenseCategories())
            ok(reachable.contains(c), "legacy reachable " + c);
        ok(reachable.contains("充值") && reachable.contains("内部转账"), "specials reachable");
        // income groups
        List<EntryPageLogic.Group> in = EntryPageLogic.displayGroups(true, "", "");
        ok(in.size() == 14, "income group count");
        ok(find(in, "其它收入").storedSingle.equals("其他收入"), "其它收入 stored");
        for (String c : CategoryLogic.incomeCategories()) {
            boolean found = false;
            for (EntryPageLogic.Group g : in) {
                if (c.equals(g.storedSingle)) found = true;
                for (EntryPageLogic.Sub sub : g.subs) if (c.equals(sub.stored)) found = true;
            }
            ok(found, "income reachable " + c);
        }
        // stored -> display
        ok(EntryPageLogic.displayCategory(false, "餐饮-午餐", "", "").equals("三餐-午餐"), "display 三餐-午餐");
        ok(EntryPageLogic.displayCategory(false, "购物-服饰鞋包", "", "").equals("衣服鞋包-服饰鞋包"), "display 衣服鞋包");
        ok(EntryPageLogic.displayCategory(false, "餐饮-零食水果", "", "").equals("零食饮品-零食"), "display 零食");
        ok(EntryPageLogic.displayCategory(false, "生活-话费流量", "", "").equals("话费网费-话费流量"), "display 话费");
        ok(EntryPageLogic.displayCategory(true, "其他收入", "", "").equals("其它收入"), "display 其它收入");
        ok(EntryPageLogic.displayCategory(false, "未知分类", "", "").equals("未知分类"), "display unknown kept");
        ok(EntryPageLogic.shortCategory(false, "餐饮-晚餐", "", "").equals("晚餐"), "short 晚餐");
        // groupForStored legacy fallback
        ok(EntryPageLogic.groupForStored(out, "餐饮").name.equals("三餐"), "legacy 餐饮 -> 三餐");
        ok(EntryPageLogic.groupForStored(out, "餐饮-外卖").name.equals("三餐"), "外卖 -> 三餐");
        ok(EntryPageLogic.groupForStored(out, "购物-日用品").name.equals("日用品"), "日用品 group");
        ok(EntryPageLogic.groupForStored(out, "不存在") == null, "unknown group null");

        // ---- custom categories ----
        String text = EntryPageLogic.addCustom("", "咖啡馆", "", "drink");
        ok(text != null && text.contains("咖啡馆||drink"), "add custom group");
        ok(EntryPageLogic.addCustom(text, "咖啡馆", "", "drink") == null, "dup group rejected");
        text = EntryPageLogic.addCustom(text, "咖啡馆", "手冲", "drink");
        ok(text != null, "add custom sub");
        ok(EntryPageLogic.addCustom(text, "咖啡馆", "手冲", "drink") == null, "dup sub rejected");
        text = EntryPageLogic.addCustom(text, "三餐", "夜市", "meal");
        List<EntryPageLogic.Group> withCustom = EntryPageLogic.displayGroups(false, text, "");
        EntryPageLogic.Group cafe = find(withCustom, "咖啡馆");
        ok(cafe != null && cafe.custom && cafe.subs.size() == 1, "custom group in grid");
        ok(cafe.subs.get(0).stored.equals("咖啡馆-手冲"), "custom sub stored");
        EntryPageLogic.Group meals2 = find(withCustom, "三餐");
        boolean nightMarket = false;
        for (EntryPageLogic.Sub s : meals2.subs)
            if (s.name.equals("夜市") && s.stored.equals("餐饮-夜市") && s.custom) nightMarket = true;
        ok(nightMarket, "custom sub under builtin stored prefix");
        ok(EntryPageLogic.displayCategory(false, "餐饮-夜市", text, "").equals("三餐-夜市"), "custom display");
        // rename / remove
        String renamed = EntryPageLogic.renameCustom(text, "咖啡馆", "手冲", "拿铁");
        ok(renamed != null && renamed.contains("咖啡馆|拿铁|drink"), "rename custom sub");
        ok(EntryPageLogic.renameCustom(text, "咖啡馆", "", "茶馆") != null, "rename group ok text-level");
        ok(EntryPageLogic.renameCustom(text, "咖啡馆", "", "三餐") == null, "rename to existing custom group rejected");
        String removed = EntryPageLogic.removeCustom(text, "咖啡馆", "手冲");
        ok(!removed.contains("手冲") && removed.contains("咖啡馆"), "remove sub keeps group");
        ok(EntryPageLogic.cleanName("a|b\nc-d").equals("abc·d"), "clean name");
        ok(EntryPageLogic.addCustom("", "  ", "", "other") == null, "blank group rejected");
        // batch names
        List<String> batch = EntryPageLogic.parseBatchNames("奶茶，咖啡、蛋糕  奶茶,,果汁");
        ok(batch.size() == 4 && batch.get(0).equals("奶茶") && batch.get(3).equals("果汁"), "batch parse dedup");
        ok(EntryPageLogic.parseBatchNames("").isEmpty(), "batch empty");
        // order / move
        String order = EntryPageLogic.moveGroup(out, "三餐", 1);
        List<EntryPageLogic.Group> reordered = EntryPageLogic.displayGroups(false, "", order);
        ok(reordered.get(0).name.equals("零食饮品") && reordered.get(1).name.equals("三餐"), "move down");
        ok(EntryPageLogic.moveGroup(out, "三餐", -1) == null, "move at edge null");
        ok(EntryPageLogic.moveGroup(out, "不存在", 1) == null, "move unknown null");
        // aliases
        String alias = EntryPageLogic.setAlias("", "三餐", "吃饭");
        ok(EntryPageLogic.aliasOf(EntryPageLogic.parseAliases(alias), "三餐").equals("吃饭"), "alias set");
        ok(EntryPageLogic.setAlias(alias, "三餐", "三餐").isEmpty(), "alias reset to builtin");
        ok(EntryPageLogic.aliasOf(null, "三餐").equals("三餐"), "alias null map");

        // ---- amount keypad: +/- only ----
        String expr = "";
        for (String k : new String[]{"1","2","+","8","-","3",".","5"})
            expr = EntryPageLogic.appendAmountKey(expr, k);
        ok(expr.equals("12+8-3.5"), "expr build " + expr);
        ok(Math.abs(EntryPageLogic.evaluateAmount(expr) - 16.5) < 0.001, "expr eval");
        ok(EntryPageLogic.appendAmountKey("12", "×").equals("12"), "multiply key rejected");
        ok(EntryPageLogic.appendAmountKey("12", "÷").equals("12"), "divide key rejected");
        ok(Double.isNaN(EntryPageLogic.evaluateAmount("12×2")), "multiply expr invalid");
        ok(Double.isNaN(EntryPageLogic.evaluateAmount("")), "empty amount NaN");
        ok(EntryPageLogic.displayAmount("").equals("0.0"), "initial display 0.0");
        ok(EntryPageLogic.displayAmount("12+").equals("12+"), "expr display as typed");
        ok(EntryPageLogic.exprForCents(1250).equals("12.5"), "cents to expr");
        ok(EntryPageLogic.exprForCents(0).equals(""), "zero cents empty expr");
        String del = EntryPageLogic.appendAmountKey("12.50", "⌫");
        ok(del.equals("12.5"), "backspace");
        ok(EntryPageLogic.applyDiscount(1000, 300) == 700, "discount subtract");
        ok(EntryPageLogic.applyDiscount(200, 500) == 0, "discount floor 0");

        // ---- mark flags exclude from stats / budget ----
        ok(EntryPageLogic.countedInStats(0, "支出", "餐饮-午餐"), "plain counted");
        ok(!EntryPageLogic.countedInStats(EntryPageLogic.FLAG_NO_COUNT, "支出", "餐饮-午餐"), "no-count excluded stats");
        ok(EntryPageLogic.countedInStats(EntryPageLogic.FLAG_NO_BUDGET, "支出", "餐饮-午餐"), "no-budget still in stats");
        ok(!EntryPageLogic.countedInBudget(EntryPageLogic.FLAG_NO_BUDGET, "支出", "餐饮-午餐"), "no-budget excluded budget");
        ok(EntryPageLogic.countedInBudget(EntryPageLogic.FLAG_NO_COUNT, "支出", "餐饮-午餐"), "no-count still in budget");
        ok(EntryPageLogic.countedInStats(EntryPageLogic.FLAG_MARKED, "支出", "餐饮-午餐"), "marked only still counted");
        ok(!EntryPageLogic.countedInStats(0, "转账", "内部转账"), "transfer excluded");
        ok(!EntryPageLogic.countedInBudget(0, "支出", "充值"), "recharge excluded budget");
        ok(!EntryPageLogic.countedInStats(0, "收入", "充值"), "recharge excluded stats");

        // ---- toolbar visibility ----
        List<String> tools = EntryPageLogic.visibleTools(null);
        ok(tools.equals(Arrays.asList("kb_book","kb_date","kb_reimburse","kb_image","kb_flag")),
                "default toolbar " + tools);
        Map<String, Boolean> m = new HashMap<>();
        m.put("kb_date", false); m.put("kb_asset", true); m.put("kb_discount", true);
        m.put("kb_time", true); m.put("kb_book", false);
        List<String> tools2 = EntryPageLogic.visibleTools(m);
        ok(!tools2.contains("kb_date") && !tools2.contains("kb_book"), "hidden tools absent");
        ok(tools2.contains("kb_asset") && tools2.contains("kb_discount") && tools2.contains("kb_time"),
                "extra tools shown");
        ok(tools2.indexOf("kb_time") < tools2.indexOf("kb_reimburse"), "toolbar order");
        ok(EntryPageLogic.KB_KEYS.length == EntryPageLogic.KB_LABELS.length, "kb keys/labels aligned");
        ok(EntryPageLogic.kbDefault("kb_wrap") && !EntryPageLogic.kbDefault("kb_asset"), "kb defaults");

        // ---- date labels & calendar ----
        Calendar now = Calendar.getInstance();
        now.set(2026, 11, 18, 15, 0, 0);
        ok(EntryPageLogic.dateCapsuleLabel(now.getTimeInMillis(), now.getTimeInMillis()).equals("今天"), "label today");
        Calendar y = (Calendar) now.clone(); y.add(Calendar.DAY_OF_MONTH, -1);
        ok(EntryPageLogic.dateCapsuleLabel(y.getTimeInMillis(), now.getTimeInMillis()).equals("昨天"), "label yesterday");
        Calendar b = (Calendar) now.clone(); b.add(Calendar.DAY_OF_MONTH, -2);
        ok(EntryPageLogic.dateCapsuleLabel(b.getTimeInMillis(), now.getTimeInMillis()).equals("前天"), "label day before");
        Calendar old = (Calendar) now.clone(); old.add(Calendar.DAY_OF_MONTH, -10);
        ok(EntryPageLogic.dateCapsuleLabel(old.getTimeInMillis(), now.getTimeInMillis()).equals("12月8日"), "label md");
        int[] cells = EntryPageLogic.monthCells(2026, 12);
        ok(cells.length == 42, "cells 42");
        int count = 0; for (int c : cells) if (c > 0) count++;
        ok(count == 31, "dec 31 days");
        // 2026-12-01 is Tuesday -> Monday-first lead 1
        ok(cells[0] == -1 && cells[1] == 1, "dec lead blank");
        int[] feb = EntryPageLogic.monthCells(2026, 2);
        int febCount = 0; for (int c : feb) if (c > 0) febCount++;
        ok(febCount == 28, "feb 28 days 2026");
        long moved = EntryPageLogic.withDate(now.getTimeInMillis(), 2026, 12, 1);
        Calendar mc = Calendar.getInstance(); mc.setTimeInMillis(moved);
        ok(mc.get(Calendar.DAY_OF_MONTH) == 1 && mc.get(Calendar.HOUR_OF_DAY) == 15, "withDate keeps time");

        // ---- detail card actions ----
        ok(EntryPageLogic.refundDirection("支出").equals("收入"), "refund out->in");
        ok(EntryPageLogic.refundDirection("收入").equals("支出"), "refund in->out");
        ok(EntryPageLogic.refundCategory("支出").equals("退款返现"), "refund category");
        ok(EntryPageLogic.refundTitle("食堂午餐").equals("食堂午餐退款"), "refund title");
        ok(EntryPageLogic.refundTitle("食堂午餐退款").equals("食堂午餐退款"), "refund title no dup");
        ok(EntryPageLogic.refundTitle("").equals("退款"), "refund title empty");

        // ---- icon library ----
        ok(EntryPageLogic.ICON_GROUPS.length == 24, "icon groups 24");
        ok(EntryPageLogic.ICON_GROUPS[0].equals("收入")
                && EntryPageLogic.ICON_GROUPS[23].equals("其它"), "icon group order");
        ok(EntryPageLogic.iconsForGroup("餐饮").contains("meal"), "餐饮 icons");
        ok(EntryPageLogic.iconsForGroup("宠物").contains("pet"), "宠物 icons");
        ok(EntryPageLogic.searchIcons("宠物").contains("pet"), "icon search chinese");
        ok(EntryPageLogic.searchIcons("不存在的图标xyz").isEmpty(), "icon search empty");
        ok(EntryPageLogic.iconLabel("meal").equals("餐饮"), "icon label");

        System.out.println("TestV19: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
