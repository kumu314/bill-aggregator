package com.kumu.billagg;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * v19 pure logic for the full-screen entry page replicated from the
 * user's detailed screen recording: video category taxonomy mapped onto
 * the stored two-level categories (old data untouched), custom
 * categories persisted as settings text, amount keypad (+/- only),
 * toolbar visibility settings, mark flags, date labels / calendar grid.
 */
public final class EntryPageLogic {
    private EntryPageLogic() {}

    // ---- mark flags (txs.flags bits) ----
    public static final int FLAG_NO_COUNT = 1;   // 不计入收支
    public static final int FLAG_NO_BUDGET = 2;  // 不计入预算
    public static final int FLAG_MARKED = 4;     // 账单标记

    /** Counted in income/expense statistics. */
    public static boolean countedInStats(int flags, String txType, String category) {
        if ((flags & FLAG_NO_COUNT) != 0) return false;
        if ("转账".equals(txType) || "信用卡还款".equals(txType)) return false;
        return !CategoryLogic.isExcludedFromStats(category);
    }

    /** Counted toward the budget spent amount (expense side). */
    public static boolean countedInBudget(int flags, String txType, String category) {
        if ((flags & FLAG_NO_BUDGET) != 0) return false;
        if ("转账".equals(txType) || "信用卡还款".equals(txType)) return false;
        return !CategoryLogic.isExcludedFromStats(category);
    }

    // ---- video category taxonomy ----
    public static final class Sub {
        public final String name;    // display 二级 name
        public final String stored;  // stored category string
        public final String icon;    // icon key
        public final boolean custom;
        Sub(String name, String stored, String icon, boolean custom) {
            this.name = name; this.stored = stored; this.icon = icon; this.custom = custom;
        }
    }

    public static final class Group {
        public final String name;         // display 一级 name
        public final String icon;         // icon key
        public final String storedPrefix; // prefix for custom subs / aggregation
        public final String storedSingle; // stored value when no subs (may be "")
        public final boolean custom;
        public final List<Sub> subs = new ArrayList<>();
        Group(String name, String icon, String storedPrefix, String storedSingle, boolean custom) {
            this.name = name; this.icon = icon; this.storedPrefix = storedPrefix;
            this.storedSingle = storedSingle; this.custom = custom;
        }
        public boolean hasSubs() { return !subs.isEmpty(); }
        /** Stored value picked when the group itself is tapped (no sub chosen yet). */
        public String defaultStored() {
            if (!subs.isEmpty()) return subs.get(0).stored;
            return storedSingle;
        }
    }

    private static Group g(String name, String icon, String prefix, String single,
                           String[][] subs) {
        Group gr = new Group(name, icon, prefix, single, false);
        if (subs != null) for (String[] s : subs)
            gr.subs.add(new Sub(s[0], s[1], s.length > 2 ? s[2] : icon, false));
        return gr;
    }

    /**
     * Built-in expense groups (v23: 27 groups, student high-frequency first;
     * see CATEGORIES-RESEARCH-v23.md). Stored values keep legacy prefixes
     * where they exist so old rows display/aggregate with new ones.
     */
    public static List<Group> builtinExpenseGroups() {
        List<Group> out = new ArrayList<>();
        out.add(g("三餐", "meal", "餐饮", "餐饮-正餐", new String[][]{
                {"午餐", "餐饮-午餐", "meal"}, {"晚餐", "餐饮-晚餐", "meal"},
                {"早餐", "餐饮-早餐", "meal"}, {"下午茶", "餐饮-下午茶", "drink"},
                {"夜宵", "餐饮-夜宵", "meal"}, {"正餐", "餐饮-正餐", "meal"},
                {"外卖", "餐饮-外卖", "takeout"}, {"聚餐", "餐饮-聚餐请客", "meal"}}));
        out.add(g("零食饮品", "snack", "零食饮品", "餐饮-零食水果", new String[][]{
                {"零食", "餐饮-零食水果", "snack"}, {"水果", "零食饮品-水果", "snack"},
                {"奶茶咖啡", "餐饮-饮品咖啡", "drink"}, {"饮料", "零食饮品-饮料", "drink"},
                {"烟酒", "零食饮品-烟酒", "drink"}}));
        out.add(g("纯净水饮水", "water", "纯净水饮水", "纯净水饮水-纯净水", new String[][]{
                {"纯净水", "纯净水饮水-纯净水", "water"}, {"桶装水", "纯净水饮水-桶装水", "water"},
                {"饮水机", "纯净水饮水-饮水机", "water"}}));
        out.add(g("洗澡洗衣", "shower", "洗澡洗衣", "生活-洗澡", new String[][]{
                {"洗澡", "生活-洗澡", "shower"}, {"洗衣", "洗澡洗衣-洗衣", "laundry"},
                {"烘干", "洗澡洗衣-烘干", "laundry"}}));
        out.add(g("复印打印", "print", "复印打印", "学习-文具打印", new String[][]{
                {"复印", "复印打印-复印", "print"}, {"打印", "学习-文具打印", "print"},
                {"装订", "复印打印-装订", "print"}}));
        out.add(g("话费网费", "phone", "话费网费", "生活-话费流量", new String[][]{
                {"话费流量", "生活-话费流量", "phone"}, {"流量", "话费网费-流量", "phone"},
                {"宽带网络", "生活-宽带网络", "wifi"}, {"会员订阅", "生活-订阅会员", "member"}}));
        out.add(g("交通", "car", "交通", "交通-公交地铁", new String[][]{
                {"公交地铁", "交通-公交地铁", "bus"}, {"打车", "交通-打车", "car"},
                {"共享单车", "交通-共享单车", "bike"}, {"火车", "交通-火车", "plane"},
                {"机票", "交通-机票", "plane"}, {"加油", "交通-加油", "fuel"},
                {"停车", "交通-停车", "car"}, {"汽车保养", "交通-汽车保养", "tool"}}));
        out.add(g("学习教育", "study", "学习", "学习-书籍资料", new String[][]{
                {"书籍资料", "学习-书籍资料", "study"}, {"课程培训", "学习-课程培训", "study"},
                {"考试报名", "学习-考试报名", "study"}, {"学费", "学习-学费", "study"},
                {"文具", "学习-文具", "study"}, {"培训", "学习-培训", "study"}}));
        out.add(g("日用品", "daily", "日用品", "购物-日用品", new String[][]{
                {"日用品", "购物-日用品", "daily"}, {"纸巾洗护", "日用品-纸巾洗护", "daily"},
                {"家居用品", "日用品-家居用品", "home"}, {"清洁", "日用品-清洁", "daily"},
                {"厨具", "日用品-厨具", "home"}, {"网购快递", "购物-网购快递", "parcel"}}));
        out.add(g("衣服鞋包", "clothes", "衣服鞋包", "购物-服饰鞋包", new String[][]{
                {"衣服", "衣服鞋包-衣服", "clothes"}, {"鞋子", "衣服鞋包-鞋子", "clothes"},
                {"包包", "衣服鞋包-包包", "clothes"}, {"配饰", "衣服鞋包-配饰", "clothes"},
                {"内衣", "衣服鞋包-内衣", "clothes"}, {"服饰鞋包", "购物-服饰鞋包", "clothes"}}));
        out.add(g("美妆个护", "beauty", "美妆个护", "购物-美妆个护", new String[][]{
                {"护肤", "美妆个护-护肤", "beauty"}, {"彩妆", "美妆个护-彩妆", "beauty"},
                {"理发", "生活-理发", "haircut"}, {"美容", "美妆个护-美容", "beauty"},
                {"美妆个护", "购物-美妆个护", "beauty"}}));
        out.add(g("娱乐休闲", "game", "娱乐", "娱乐-游戏", new String[][]{
                {"游戏", "娱乐-游戏", "game"}, {"影视音乐", "娱乐-影视音乐", "film"},
                {"演出展览", "娱乐-演出展览", "film"}, {"桌游剧本杀", "娱乐-桌游剧本杀", "game"},
                {"KTV", "娱乐-KTV", "film"}}));
        out.add(g("运动健身", "sport", "运动健身", "娱乐-运动健身", new String[][]{
                {"健身房", "运动健身-健身房", "sport"}, {"运动装备", "运动健身-运动装备", "sport"},
                {"球类", "运动健身-球类", "sport"}, {"游泳", "运动健身-游泳", "sport"},
                {"运动健身", "娱乐-运动健身", "sport"}}));
        out.add(g("旅行", "travel", "旅行", "娱乐-旅行住宿", new String[][]{
                {"住宿", "旅行-住宿", "home"}, {"门票", "旅行-门票", "tag"},
                {"旅行交通", "旅行-旅行交通", "plane"}, {"特产", "旅行-特产", "gift"},
                {"旅行住宿", "娱乐-旅行住宿", "travel"}}));
        out.add(g("医疗健康", "medical", "医疗健康", "医疗健康-就医", new String[][]{
                {"药品", "医疗健康-药品", "medical"}, {"就医", "医疗健康-就医", "medical"},
                {"体检", "医疗健康-体检", "medical"}, {"牙科", "医疗健康-牙科", "medical"},
                {"眼镜", "医疗健康-眼镜", "medical"}, {"保健品", "医疗健康-保健品", "medical"}}));
        out.add(g("人情社交", "gift", "人情社交", "人情社交-红包礼金", new String[][]{
                {"红包礼金", "人情社交-红包礼金", "redpacket"},
                {"请客送礼", "人情社交-礼物", "gift"},
                {"份子钱", "人情社交-份子钱", "redpacket"}}));
        out.add(g("居住", "home", "居住", "生活-房租水电", new String[][]{
                {"房租", "居住-房租", "home"}, {"水电煤", "生活-房租水电", "utility"},
                {"物业", "居住-物业", "home"}, {"维修家政", "生活-维修家政", "tool"},
                {"家具家电", "居住-家具家电", "home"}, {"宿舍费", "居住-宿舍费", "home"}}));
        out.add(g("数码电器", "digital", "数码电器", "购物-数码电器", new String[][]{
                {"手机", "数码电器-手机", "phone"}, {"电脑", "数码电器-电脑", "digital"},
                {"配件", "数码电器-配件", "digital"}, {"软件订阅", "数码电器-软件订阅", "member"},
                {"AI工具", "数码电器-AI工具", "digital"}, {"数码电器", "购物-数码电器", "digital"}}));
        out.add(g("宠物", "pet", "宠物", "宠物-宠物用品", new String[][]{
                {"宠物粮", "宠物-宠物粮", "pet"}, {"宠物用品", "宠物-宠物用品", "pet"},
                {"宠物医疗", "宠物-宠物医疗", "medical"}, {"宠物美容", "宠物-宠物美容", "beauty"}}));
        out.add(g("家庭孩子", "family", "家庭孩子", "家庭孩子-家庭用品", new String[][]{
                {"育儿", "家庭孩子-育儿", "family"}, {"孝敬父母", "家庭孩子-孝敬父母", "gift"},
                {"家庭用品", "家庭孩子-家庭用品", "home"}}));
        out.add(g("工作办公", "work", "工作办公", "工作办公-办公用品", new String[][]{
                {"办公用品", "工作办公-办公用品", "work"},
                {"打印快递", "工作办公-打印快递", "parcel"},
                {"职业培训", "工作办公-职业培训", "study"}}));
        out.add(g("金融保险", "finance", "金融", "金融-手续费", new String[][]{
                {"手续费", "金融-手续费", "finance"}, {"利息", "金融-利息", "finance"},
                {"保险", "金融-保险", "shield"}, {"税费", "金融-税费", "finance"}}));
        out.add(g("捐赠公益", "donate", "捐赠公益", "捐赠公益-捐款", new String[][]{
                {"捐款", "捐赠公益-捐款", "donate"}, {"慈善", "捐赠公益-慈善", "donate"},
                {"公益活动", "捐赠公益-公益活动", "donate"}}));
        out.add(g("食品食材", "grocery", "食品食材", "食品食材-买菜", new String[][]{
                {"食材", "食品食材-食材", "grocery"}, {"买菜", "食品食材-买菜", "grocery"},
                {"粮油", "食品食材-粮油", "grocery"}}));
        out.add(g("恋爱约会", "date", "恋爱约会", "恋爱约会-约会", new String[][]{
                {"约会", "恋爱约会-约会", "date"}, {"礼物", "恋爱约会-礼物", "gift"},
                {"纪念日", "恋爱约会-纪念日", "date"}}));
        out.add(g("转账", "transfer", "内部转账", "内部转账", new String[][]{
                {"内部转账", "内部转账", "transfer"}, {"饭卡充值", "充值", "card"}}));
        out.add(g("其它", "other", "其他", "其他支出", null));
        return out;
    }

    /** Built-in income groups (v23: 14 groups; 投资理财 has 二级）. */
    public static List<Group> builtinIncomeGroups() {
        List<Group> out = new ArrayList<>();
        out.add(g("生活费", "wallet", "生活费", "生活费", null));
        out.add(g("兼职副业", "salary", "兼职副业", "兼职副业", null));
        out.add(g("工资", "salary", "工资", "工资", null));
        out.add(g("奖学金", "award", "奖学金", "奖学金", null));
        out.add(g("补助补贴", "award", "补助补贴", "补助补贴", null));
        out.add(g("奖金", "award", "奖金", "奖金", null));
        out.add(g("红包", "redpacket", "红包", "红包", null));
        out.add(g("转账收款", "transfer", "转账收款", "转账收款", null));
        out.add(g("退款返现", "refund", "退款返现", "退款返现", null));
        out.add(g("报销款", "refund", "报销款", "报销款", null));
        out.add(g("投资理财", "finance", "投资理财", "投资理财", new String[][]{
                {"利息", "投资理财-利息", "finance"},
                {"基金股票", "投资理财-基金股票", "finance"},
                {"余额宝收益", "投资理财-余额宝收益", "wallet"}}));
        out.add(g("租金", "home", "租金", "租金", null));
        out.add(g("二手出售", "parcel", "二手出售", "二手出售", null));
        out.add(g("其它收入", "other", "其他收入", "其他收入", null));
        return out;
    }

    // ---- custom categories persisted in settings ----
    // Line format: 一级名|二级名|icon  (二级名 empty = custom 一级 itself)
    public static final String KEY_CUSTOM_OUT = "custom_cats_out";
    public static final String KEY_CUSTOM_IN = "custom_cats_in";
    public static final String KEY_ORDER_OUT = "cat_order_out";
    public static final String KEY_ORDER_IN = "cat_order_in";
    public static final String KEY_ALIAS_OUT = "cat_alias_out";
    public static final String KEY_ALIAS_IN = "cat_alias_in";

    public static String cleanName(String s) {
        if (s == null) return "";
        return s.trim().replace("|", "").replace("\n", "").replace("-", "·");
    }

    /** Parse custom lines into ordered map group -> subs (sub "" = group row). */
    public static LinkedHashMap<String, List<String[]>> parseCustom(String text) {
        LinkedHashMap<String, List<String[]>> out = new LinkedHashMap<>();
        if (text == null) return out;
        for (String line : text.split("\n")) {
            String[] p = line.split("\\|", -1);
            if (p.length < 2) continue;
            String grp = p[0].trim(), sub = p[1].trim();
            String icon = p.length > 2 && !p[2].trim().isEmpty() ? p[2].trim() : "other";
            if (grp.isEmpty()) continue;
            List<String[]> list = out.get(grp);
            if (list == null) { list = new ArrayList<>(); out.put(grp, list); }
            boolean dup = false;
            for (String[] e : list) if (e[0].equals(sub)) dup = true;
            if (!dup) list.add(new String[]{sub, icon});
        }
        return out;
    }

    public static String serializeCustom(LinkedHashMap<String, List<String[]>> map) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, List<String[]>> e : map.entrySet()) {
            for (String[] s : e.getValue()) {
                if (sb.length() > 0) sb.append('\n');
                sb.append(e.getKey()).append('|').append(s[0]).append('|').append(s[1]);
            }
        }
        return sb.toString();
    }

    /** Add custom 一级 (sub="") or 二级； returns new settings text, or null if duplicate/invalid. */
    public static String addCustom(String text, String group, String sub, String icon) {
        String grp = cleanName(group);
        String sb = sub == null ? "" : cleanName(sub);
        if (grp.isEmpty()) return null;
        if (sub != null && !sub.trim().isEmpty() && sb.isEmpty()) return null;
        LinkedHashMap<String, List<String[]>> map = parseCustom(text);
        List<String[]> list = map.get(grp);
        if (list != null) for (String[] e : list) if (e[0].equals(sb)) return null;
        if (list == null) { list = new ArrayList<>(); map.put(grp, list); }
        list.add(new String[]{sb, icon == null || icon.isEmpty() ? "other" : icon});
        return serializeCustom(map);
    }

    public static String removeCustom(String text, String group, String sub) {
        LinkedHashMap<String, List<String[]>> map = parseCustom(text);
        List<String[]> list = map.get(group);
        if (list == null) return text == null ? "" : text;
        String target = sub == null ? "" : sub;
        list.removeIf(e -> e[0].equals(target));
        if (list.isEmpty()) map.remove(group);
        return serializeCustom(map);
    }

    public static String renameCustom(String text, String group, String sub, String newName) {
        String nn = cleanName(newName);
        if (nn.isEmpty()) return null;
        LinkedHashMap<String, List<String[]>> map = parseCustom(text);
        if (sub == null || sub.isEmpty()) {
            if (!map.containsKey(group) || map.containsKey(nn)) return null;
            LinkedHashMap<String, List<String[]>> out = new LinkedHashMap<>();
            for (Map.Entry<String, List<String[]>> e : map.entrySet())
                out.put(e.getKey().equals(group) ? nn : e.getKey(), e.getValue());
            return serializeCustom(out);
        }
        List<String[]> list = map.get(group);
        if (list == null) return null;
        for (String[] e : list) if (e[0].equals(nn)) return null;
        boolean found = false;
        for (String[] e : list) if (e[0].equals(sub)) { e[0] = nn; found = true; }
        return found ? serializeCustom(map) : null;
    }

    /** Batch add: split on comma / Chinese comma / whitespace / newline. */
    public static List<String> parseBatchNames(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        for (String part : text.split("[,，、\\s]+")) {
            String n = cleanName(part);
            if (!n.isEmpty() && !out.contains(n)) out.add(n);
        }
        return out;
    }

    /**
     * Full display groups for a direction: built-ins merged with custom
     * categories, then reordered by the saved order list (unknown names
     * keep their relative place after ordered ones).
     */
    public static List<Group> displayGroups(boolean income, String customText, String orderText) {
        List<Group> groups = income ? builtinIncomeGroups() : builtinExpenseGroups();
        LinkedHashMap<String, List<String[]>> custom = parseCustom(customText);
        for (Map.Entry<String, List<String[]>> e : custom.entrySet()) {
            Group target = null;
            for (Group gr : groups) if (gr.name.equals(e.getKey())) target = gr;
            String groupIcon = "other";
            for (String[] s : e.getValue()) if (s[0].isEmpty()) groupIcon = s[1];
            if (target == null) {
                target = new Group(e.getKey(), groupIcon, e.getKey(), e.getKey(), true);
                groups.add(target);
            }
            for (String[] s : e.getValue()) {
                if (s[0].isEmpty()) continue;
                String stored = target.storedPrefix + "-" + s[0];
                boolean dup = false;
                for (Sub existing : target.subs) if (existing.stored.equals(stored)) dup = true;
                if (!dup) target.subs.add(new Sub(s[0], stored, s[1], true));
            }
        }
        return applyOrder(groups, orderText);
    }

    public static List<Group> applyOrder(List<Group> groups, String orderText) {
        if (orderText == null || orderText.trim().isEmpty()) return groups;
        List<String> order = new ArrayList<>();
        for (String n : orderText.split("\n")) {
            String t = n.trim();
            if (!t.isEmpty() && !order.contains(t)) order.add(t);
        }
        List<Group> out = new ArrayList<>();
        for (String name : order)
            for (Group gr : groups) if (gr.name.equals(name) && !out.contains(gr)) out.add(gr);
        for (Group gr : groups) if (!out.contains(gr)) out.add(gr);
        return out;
    }

    public static String serializeOrder(List<Group> groups) {
        StringBuilder sb = new StringBuilder();
        for (Group gr : groups) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(gr.name);
        }
        return sb.toString();
    }

    /** Move a group one step; returns new order text or null if at edge. */
    public static String moveGroup(List<Group> groups, String name, int delta) {
        int idx = -1;
        for (int i = 0; i < groups.size(); i++) if (groups.get(i).name.equals(name)) idx = i;
        int to = idx + delta;
        if (idx < 0 || to < 0 || to >= groups.size()) return null;
        List<Group> copy = new ArrayList<>(groups);
        Group tmp = copy.get(idx);
        copy.set(idx, copy.get(to));
        copy.set(to, tmp);
        return serializeOrder(copy);
    }

    // ---- aliases for built-in display names: key=alias lines ----
    public static Map<String, String> parseAliases(String text) {
        Map<String, String> out = new LinkedHashMap<>();
        if (text == null) return out;
        for (String line : text.split("\n")) {
            int eq = line.indexOf('=');
            if (eq <= 0) continue;
            String k = line.substring(0, eq).trim();
            String v = cleanName(line.substring(eq + 1));
            if (!k.isEmpty() && !v.isEmpty()) out.put(k, v);
        }
        return out;
    }

    public static String setAlias(String text, String key, String alias) {
        Map<String, String> map = parseAliases(text);
        String v = cleanName(alias);
        if (v.isEmpty() || v.equals(key)) map.remove(key);
        else map.put(key, v);
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : map.entrySet()) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return sb.toString();
    }

    public static String aliasOf(Map<String, String> aliases, String key) {
        if (aliases == null) return key;
        String v = aliases.get(key);
        return v == null || v.isEmpty() ? key : v;
    }

    // ---- stored <-> display mapping ----
    /** Group containing a stored category (exact sub/single), or null. */
    public static Group groupForStored(List<Group> groups, String stored) {
        if (stored == null) return null;
        String s = stored.trim();
        for (Group gr : groups) {
            if (s.equals(gr.storedSingle)) return gr;
            for (Sub sub : gr.subs) if (s.equals(sub.stored)) return gr;
        }
        // legacy stored values map to their v23 display group
        String agg = CategoryLogic.aggregateKey(s);
        for (Group gr : groups) if (agg.equals(gr.name)) return gr;
        String top = CategoryLogic.topLevel(s);
        for (Group gr : groups) if (top.equals(gr.storedPrefix)) return gr;
        for (Group gr : groups) if (top.equals(gr.name)) return gr;
        return null;
    }

    public static Sub subForStored(Group gr, String stored) {
        if (gr == null || stored == null) return null;
        for (Sub sub : gr.subs) if (stored.trim().equals(sub.stored)) return sub;
        return null;
    }

    /** Display label: 餐饮-午餐 -> 三餐-午餐； 购物-服饰鞋包 -> 衣服； unknown kept. */
    public static String displayCategory(boolean income, String stored,
                                         String customText, String orderText) {
        if (stored == null || stored.trim().isEmpty()) return "其它";
        String legacy = CategoryLogic.legacyDisplay(stored);
        if (legacy != null) return legacy;
        List<Group> groups = displayGroups(income, customText, orderText);
        Group gr = groupForStored(groups, stored);
        if (gr == null) return stored.trim();
        Sub sub = subForStored(gr, stored);
        if (sub != null) return gr.name + "-" + sub.name;
        if (stored.trim().equals(gr.storedSingle) && !gr.hasSubs()) return gr.name;
        if (stored.trim().equals(gr.storedSingle)) return gr.name;
        return stored.trim();
    }

    /** Short label for rows: sub name if any, else group name. */
    public static String shortCategory(boolean income, String stored,
                                       String customText, String orderText) {
        String d = displayCategory(income, stored, customText, orderText);
        int dash = d.indexOf('-');
        return dash > 0 ? d.substring(dash + 1) : d;
    }

    // ---- amount keypad (+/- only, video has no ×÷) ----
    public static String appendAmountKey(String cur, String key) {
        if ("×".equals(key) || "÷".equals(key) || "*".equals(key) || "/".equals(key))
            return cur == null ? "" : cur;
        return CalcLogic.appendKey(cur, key);
    }

    public static double evaluateAmount(String expr) {
        if (expr == null || expr.trim().isEmpty()) return Double.NaN;
        if (expr.contains("×") || expr.contains("÷")) return Double.NaN;
        return CalcLogic.evaluate(expr);
    }

    /** Amount line display: initial 0.0, expression as typed, result trimmed. */
    public static String displayAmount(String expr) {
        if (expr == null || expr.trim().isEmpty()) return "0.0";
        return expr.trim();
    }

    public static String exprForCents(long cents) {
        if (cents <= 0) return "";
        return CalcLogic.formatResult(cents / 100.0);
    }

    /** Discount: final cents after subtracting discount cents, floor 0. */
    public static long applyDiscount(long cents, long discountCents) {
        return Math.max(0, cents - Math.max(0, discountCents));
    }

    // ---- toolbar / keyboard settings ----
    public static final String[] KB_KEYS = {
            "kb_book", "kb_date", "kb_reimburse", "kb_image", "kb_flag",
            "kb_asset", "kb_time", "kb_discount", "kb_wrap",
            "kb_source", "kb_tags", "kb_title"};
    public static final String[] KB_LABELS = {
            "账本", "今天", "报销", "账单图片", "账单标记",
            "资产管理", "账单时间", "优惠", "自动换行",
            "来源", "标签", "收款方/标题"};

    public static boolean kbDefault(String key) {
        // Video toolbar defaults: 今天/报销/图片/标记 on; extras off.
        return "kb_date".equals(key) || "kb_reimburse".equals(key)
                || "kb_image".equals(key) || "kb_flag".equals(key)
                || "kb_book".equals(key) || "kb_wrap".equals(key);
    }

    /** Visible toolbar capsule ids in display order. */
    public static List<String> visibleTools(Map<String, Boolean> settings) {
        String[] order = {"kb_book", "kb_date", "kb_time", "kb_reimburse",
                "kb_image", "kb_flag", "kb_asset", "kb_discount",
                "kb_source", "kb_tags", "kb_title"};
        List<String> out = new ArrayList<>();
        for (String k : order) {
            Boolean v = settings == null ? null : settings.get(k);
            boolean on = v != null ? v : kbDefault(k);
            if (on) out.add(k);
        }
        return out;
    }

    // ---- date labels & calendar grid ----
    public static String dateCapsuleLabel(long ts, long now) {
        Calendar c = Calendar.getInstance(); c.setTimeInMillis(ts);
        Calendar t = Calendar.getInstance(); t.setTimeInMillis(now);
        long diff = (startOfDay(t) - startOfDay(c)) / 86400000L;
        if (diff == 0) return "今天";
        if (diff == 1) return "昨天";
        if (diff == 2) return "前天";
        if (c.get(Calendar.YEAR) == t.get(Calendar.YEAR))
            return (c.get(Calendar.MONTH) + 1) + "月" + c.get(Calendar.DAY_OF_MONTH) + "日";
        return c.get(Calendar.YEAR) + "年" + (c.get(Calendar.MONTH) + 1) + "月"
                + c.get(Calendar.DAY_OF_MONTH) + "日";
    }

    private static long startOfDay(Calendar c) {
        Calendar x = (Calendar) c.clone();
        x.set(Calendar.HOUR_OF_DAY, 0); x.set(Calendar.MINUTE, 0);
        x.set(Calendar.SECOND, 0); x.set(Calendar.MILLISECOND, 0);
        return x.getTimeInMillis();
    }

    /** 42 cells, Monday-first; -1 = blank. */
    public static int[] monthCells(int year, int month1to12) {
        Calendar c = Calendar.getInstance();
        c.set(year, month1to12 - 1, 1, 0, 0, 0);
        int dow = c.get(Calendar.DAY_OF_WEEK); // 1=Sun
        int lead = (dow + 5) % 7; // Monday-first offset
        int days = c.getActualMaximum(Calendar.DAY_OF_MONTH);
        int[] cells = new int[42];
        for (int i = 0; i < 42; i++) {
            int d = i - lead + 1;
            cells[i] = (d >= 1 && d <= days) ? d : -1;
        }
        return cells;
    }

    public static long withDate(long ts, int year, int month1to12, int day) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ts);
        c.set(Calendar.YEAR, year);
        c.set(Calendar.MONTH, month1to12 - 1);
        c.set(Calendar.DAY_OF_MONTH, day);
        return c.getTimeInMillis();
    }

    // ---- detail card actions ----
    public static String refundDirection(String direction) {
        return "收入".equals(direction) ? "支出" : "收入";
    }

    public static String refundCategory(String direction) {
        return "收入".equals(direction) ? "其他支出" : "退款返现";
    }

    public static String refundTitle(String title) {
        String t = title == null ? "" : title.trim();
        if (t.isEmpty()) return "退款";
        return t.endsWith("退款") ? t : t + "退款";
    }


    // ---- v36 custom-category fixes ----
    /** Short 二级 label: user alias if set, else the short sub name —
     *  never the stored full path （人情社交-红包礼金 truncated in strip). */
    public static String subDisplayName(Map<String,String> aliases, String stored, String shortName) {
        if (aliases != null) { String v = aliases.get(stored);
            if (v != null && !v.trim().isEmpty()) return v.trim(); }
        if (shortName != null && !shortName.trim().isEmpty()) return shortName.trim();
        String st = stored == null ? "" : stored.trim();
        int i = st.lastIndexOf('-');
        return i >= 0 && i + 1 < st.length() ? st.substring(i + 1) : st;
    }
    /** Save enabled only with a non-empty (batch: at least one) name. */
    public static boolean addSaveEnabled(String name, boolean batch) {
        if (batch) return !parseBatchNames(name == null ? "" : name).isEmpty();
        return !cleanName(name == null ? "" : name).isEmpty();
    }
    public static final int ADD_SAVE_BAR_DP = 76;   // bottom fixed save bar
    public static final int ADD_SAVE_BTN_DP = 52;   // its button height
    public static final int ADD_TOP_SAVE_W_DP = 64; // top-right save slot
    /** Icon-library group relevant to a parent category (v36). */
    public static String iconGroupForCategory(String parent, boolean income) {
        if (parent == null) return income ? "收入" : "日常";
        String n = parent;
        if (n.contains("人情") || n.contains("社交") || n.contains("礼")) return "人情";
        if (n.contains("三餐") || n.contains("零食") || n.contains("食品") || n.contains("饮水")) return "餐饮";
        if (n.contains("交通") || n.contains("旅行")) return "交通";
        if (n.contains("学习") || n.contains("复印") || n.contains("教育")) return "校园";
        if (n.contains("衣服") || n.contains("美妆")) return "购物";
        if (n.contains("数码") || n.contains("话费")) return "数码";
        if (n.contains("娱乐") || n.contains("运动")) return "娱乐";
        if (n.contains("医疗")) return "医疗";
        if (n.contains("宠物")) return "宠物";
        if (n.contains("家庭") || n.contains("孩子") || n.contains("居住")) return "家庭";
        if (n.contains("工作")) return "公司";
        if (n.contains("金融")) return "理财";
        if (income) return "收入";
        return "日常";
    }
    /** Default icon for a new sub: first relevant icon, never 餐饮碗 by accident. */
    public static String defaultIconForCategory(String parent, boolean income) {
        List<String> icons = iconsForGroup(iconGroupForCategory(parent, income));
        return icons.isEmpty() ? "other" : icons.get(0);
    }
    /** Sub-strip cell width so short names are not truncated (dp). */
    public static int subStripCellDp(String label) {
        int len = label == null ? 0 : label.length();
        return Math.max(64, Math.min(120, 24 + len * 14));
    }

    // ---- add-category icon library ----
    public static final String[] ICON_GROUPS = {
            "收入", "理财", "餐饮", "日常", "购物", "护肤", "数码", "AI", "品牌",
            "娱乐", "家庭", "育儿", "宠物", "汽车", "人情", "交通", "住房",
            "医疗", "校园", "出差", "公司", "装修", "物业", "其它"};

    /** Icon keys offered under a library group (label = key's Chinese name). */
    public static List<String> iconsForGroup(String group) {
        List<String> out = new ArrayList<>();
        String[] keys;
        switch (group == null ? "" : group) {
            case "收入": keys = new String[]{"salary", "wallet", "award", "redpacket", "refund", "finance"}; break;
            case "理财": keys = new String[]{"finance", "wallet", "shield", "card"}; break;
            case "餐饮": keys = new String[]{"meal", "drink", "snack", "takeout", "gift", "water", "grocery"}; break;
            case "日常": keys = new String[]{"daily", "utility", "shower", "laundry", "haircut", "tool", "member", "home"}; break;
            case "购物": keys = new String[]{"clothes", "daily", "parcel", "digital", "beauty"}; break;
            case "护肤": keys = new String[]{"beauty", "daily", "gift"}; break;
            case "数码": keys = new String[]{"digital", "phone", "wifi", "game"}; break;
            case "AI": keys = new String[]{"digital", "study", "member", "other"}; break;
            case "品牌": keys = new String[]{"parcel", "clothes", "beauty", "digital", "meal"}; break;
            case "娱乐": keys = new String[]{"game", "film", "sport", "travel", "member"}; break;
            case "家庭": keys = new String[]{"family", "daily", "utility", "tool", "gift", "pet", "donate", "date"}; break;
            case "育儿": keys = new String[]{"gift", "study", "medical", "daily"}; break;
            case "宠物": keys = new String[]{"pet", "medical", "daily"}; break;
            case "汽车": keys = new String[]{"car", "fuel", "tool", "shield"}; break;
            case "人情": keys = new String[]{"redpacket", "gift", "meal", "transfer"}; break;
            case "交通": keys = new String[]{"bus", "car", "bike", "plane", "fuel"}; break;
            case "住房": keys = new String[]{"utility", "daily", "tool", "finance"}; break;
            case "医疗": keys = new String[]{"medical", "shield", "daily"}; break;
            case "校园": keys = new String[]{"study", "print", "meal", "water", "card", "daily", "sport"}; break;
            case "出差": keys = new String[]{"plane", "travel", "car", "parcel"}; break;
            case "公司": keys = new String[]{"salary", "work", "study", "digital", "finance"}; break;
            case "装修": keys = new String[]{"tool", "daily", "utility", "digital"}; break;
            case "物业": keys = new String[]{"utility", "tool", "daily", "shield"}; break;
            default: keys = new String[]{"other", "wallet", "tag", "flag", "member"}; break;
        }
        for (String k : keys) if (!out.contains(k)) out.add(k);
        return out;
    }

    public static String iconLabel(String key) {
        if (key == null) return "其它";
        switch (key) {
            case "meal": return "餐饮"; case "drink": return "饮品";
            case "snack": return "零食"; case "takeout": return "外卖";
            case "clothes": return "衣服"; case "car": return "汽车";
            case "bus": return "公交"; case "bike": return "单车";
            case "plane": return "飞机"; case "fuel": return "加油";
            case "travel": return "旅行"; case "pet": return "宠物";
            case "phone": return "话费"; case "wifi": return "宽带";
            case "study": return "学习"; case "daily": return "日用品";
            case "parcel": return "快递"; case "tool": return "维修";
            case "beauty": return "美妆"; case "medical": return "医疗";
            case "redpacket": return "红包"; case "game": return "游戏";
            case "film": return "影视"; case "gift": return "礼物";
            case "digital": return "数码"; case "sport": return "运动";
            case "utility": return "水电"; case "shower": return "洗澡";
            case "haircut": return "理发"; case "finance": return "金融";
            case "shield": return "保险"; case "transfer": return "转账";
            case "card": return "饭卡"; case "salary": return "工资";
            case "wallet": return "钱包"; case "award": return "奖学金";
            case "refund": return "退款"; case "member": return "会员";
            case "tag": return "标签"; case "flag": return "标记";
            case "water": return "纯净水"; case "laundry": return "洗衣";
            case "print": return "打印"; case "home": return "居住";
            case "family": return "家庭"; case "work": return "办公";
            case "donate": return "捐赠"; case "grocery": return "食材";
            case "date": return "约会";
            default: return "其它";
        }
    }

    /** Icon search across the whole library by Chinese label / key. */
    public static List<String> searchIcons(String query) {
        List<String> all = new ArrayList<>();
        for (String grp : ICON_GROUPS)
            for (String k : iconsForGroup(grp)) if (!all.contains(k)) all.add(k);
        if (query == null || query.trim().isEmpty()) return all;
        String q = query.trim();
        List<String> out = new ArrayList<>();
        for (String k : all)
            if (iconLabel(k).contains(q) || k.contains(q.toLowerCase())) out.add(k);
        return out;
    }
}
