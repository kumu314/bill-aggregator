package com.kumu.billagg;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure-Java two-level category system (v7).
 *
 * Storage: the DB `category` column holds "一级-二级" for expense entries
 * (e.g. "餐饮-外卖"), a plain name for income entries (e.g. "红包收入"),
 * and "充值" / "内部转账" for transfers that must NOT count in 收支 totals.
 * Legacy v1-v6 rows keep their old one-level values ("餐饮", "交通", …)
 * untouched — no migration rewrite — and topLevel() groups them together
 * with the new two-level values in statistics, so old data displays and
 * aggregates exactly as before.
 */
public class CategoryLogic {

    /**
     * Expense taxonomy (v23 expanded, see CATEGORIES-RESEARCH-v23.md):
     * each row is {stored-prefix, stored-二级…}. Display 一级 groups live in
     * EntryPageLogic (27 groups); several display groups share legacy stored
     * prefixes （餐饮/购物/生活/学习/娱乐/金融） so old rows keep their stored
     * values and aggregateKey() merges new+old into one display bucket.
     */
    public static final String[][] EXPENSE_GROUPS = {
            {"餐饮", "午餐", "晚餐", "早餐", "下午茶", "夜宵", "正餐", "外卖", "聚餐请客", "零食水果", "饮品咖啡"},
            {"零食饮品", "水果", "饮料", "烟酒"},
            {"纯净水饮水", "纯净水", "桶装水", "饮水机"},
            {"洗澡洗衣", "洗衣", "烘干"},
            {"生活", "洗澡", "话费流量", "宽带网络", "订阅会员", "理发", "房租水电", "维修家政"},
            {"复印打印", "复印", "装订"},
            {"学习", "文具打印", "书籍资料", "课程培训", "考试报名", "学费", "文具", "培训"},
            {"话费网费", "流量"},
            {"交通", "公交地铁", "打车", "共享单车", "火车", "机票", "加油", "停车", "汽车保养"},
            {"日用品", "纸巾洗护", "家居用品", "清洁", "厨具"},
            {"购物", "网购快递", "日用品", "服饰鞋包", "美妆个护", "数码电器"},
            {"衣服鞋包", "衣服", "鞋子", "包包", "配饰", "内衣"},
            {"美妆个护", "护肤", "彩妆", "美容"},
            {"娱乐", "游戏", "影视音乐", "演出展览", "桌游剧本杀", "KTV", "运动健身", "旅行住宿"},
            {"运动健身", "健身房", "运动装备", "球类", "游泳"},
            {"旅行", "住宿", "门票", "旅行交通", "特产"},
            {"医疗健康", "药品", "就医", "体检", "牙科", "眼镜", "保健品"},
            {"人情社交", "红包礼金", "礼物", "份子钱"},
            {"居住", "房租", "物业", "家具家电", "宿舍费"},
            {"数码电器", "手机", "电脑", "配件", "软件订阅", "AI工具"},
            {"宠物", "宠物粮", "宠物用品", "宠物医疗", "宠物美容"},
            {"家庭孩子", "育儿", "孝敬父母", "家庭用品"},
            {"工作办公", "办公用品", "打印快递", "职业培训"},
            {"金融", "手续费", "利息", "保险", "税费"},
            {"捐赠公益", "捐款", "慈善", "公益活动"},
            {"食品食材", "食材", "买菜", "粮油"},
            {"恋爱约会", "约会", "礼物", "纪念日"},
            {"其他支出"},
    };

    /** Income categories (v23: 14 display groups; 投资理财 has 二级）. */
    public static final String[] INCOME_CATEGORIES = {
            "生活费", "兼职副业", "工资", "奖学金", "补助补贴", "奖金",
            "红包", "转账收款", "退款返现", "报销款",
            "投资理财", "投资理财-利息", "投资理财-基金股票", "投资理财-余额宝收益",
            "租金", "二手出售", "其他收入"
    };

    /** Transfers between own accounts: visible in 明细， excluded from 收支. */
    public static final String[] SPECIAL_CATEGORIES = {"充值", "内部转账"};

    public static final String CAT_RECHARGE = "充值";
    public static final String CAT_INTERNAL = "内部转账";
    public static final String DEFAULT_EXPENSE = "其他支出";
    public static final String DEFAULT_INCOME = "其他收入";

    /** 一级 part of a stored category; ""/null -> 其他. Legacy one-level values return themselves. */
    public static String topLevel(String category) {
        if (category == null) return "其他";
        String c = category.trim();
        if (c.isEmpty()) return "其他";
        int dash = c.indexOf('-');
        return dash > 0 ? c.substring(0, dash) : c;
    }

    /** 充值 / 内部转账 (incl. any "充值-…" form) never count in income/expense totals. */
    public static boolean isExcludedFromStats(String category) {
        String top = topLevel(category);
        return CAT_RECHARGE.equals(top) || CAT_INTERNAL.equals(top);
    }

    /** Generic placeholder categories that carry no real information. */
    public static boolean isGeneric(String category) {
        if (category == null) return true;
        String c = category.trim();
        return c.isEmpty() || "其他".equals(c) || DEFAULT_EXPENSE.equals(c)
                || DEFAULT_INCOME.equals(c) || "收入".equals(c) || "转账".equals(c);
    }

    /**
     * v23 aggregation bucket = display 一级 name. New stored prefixes and
     * legacy stored values for the same display group merge into one bucket
     * (e.g. 购物-服饰鞋包 and 衣服鞋包-衣服 both -> 衣服鞋包； 餐饮-午餐 -> 三餐）,
     * so expanding the taxonomy never splits old and new rows in reports.
     */
    public static String aggregateKey(String category) {
        if (category == null) return "其它";
        String c = category.trim();
        if (c.isEmpty()) return "其它";
        switch (c) {
            case "餐饮-零食水果": case "餐饮-饮品咖啡": return "零食饮品";
            case "购物-服饰鞋包": return "衣服鞋包";
            case "购物-日用品": case "购物-网购快递": return "日用品";
            case "购物-美妆个护": return "美妆个护";
            case "购物-数码电器": return "数码电器";
            case "生活-洗澡": return "洗澡洗衣";
            case "生活-理发": return "美妆个护";
            case "生活-话费流量": case "生活-宽带网络": case "生活-订阅会员": return "话费网费";
            case "生活-房租水电": case "生活-维修家政": return "居住";
            case "学习-文具打印": return "复印打印";
            case "娱乐-运动健身": return "运动健身";
            case "娱乐-旅行住宿": return "旅行";
            case "交通-火车机票": case "交通-加油停车": return "交通";
            case "工资兼职": return "工资";
            case "奖学金补助": return "奖学金";
            case "红包收入": return "红包";
            case "转账收入": return "转账收款";
            case "理财收益": return "投资理财";
            case "其他收入": return "其它收入";
            case "其他支出": case "其他": return "其它";
            default: break;
        }
        String top = topLevel(c);
        switch (top) {
            case "餐饮": return "三餐";
            case "购物": return "日用品";
            case "生活": return "居住";
            case "学习": return "学习教育";
            case "娱乐": return "娱乐休闲";
            case "金融": return "金融保险";
            case "其他支出": case "其他": return "其它";
            case "其他收入": return "其它收入";
            default: return top;
        }
    }

    /**
     * Display label for legacy stored values that are no longer selectable
     * subs, or null when the display-group lookup should handle it.
     */
    public static String legacyDisplay(String category) {
        if (category == null) return null;
        switch (category.trim()) {
            case "交通-火车机票": return "交通-火车机票";
            case "交通-加油停车": return "交通-加油停车";
            case "工资兼职": return "工资";
            case "奖学金补助": return "奖学金";
            case "红包收入": return "红包";
            case "转账收入": return "转账收款";
            case "理财收益": return "投资理财";
            case "餐饮": return "三餐";
            case "购物": return "日用品";
            case "学习": return "学习教育";
            case "生活": return "居住";
            case "娱乐": return "娱乐休闲";
            case "金融": return "金融保险";
            case "医疗": return "医疗健康";
            case "人情": return "人情社交";
            case "收入": return "其它收入";
            case "转账": return "转账";
            default: return null;
        }
    }

    /** All selectable expense categories as stored strings. */
    public static List<String> expenseCategories() {
        List<String> out = new ArrayList<>();
        for (String[] g : EXPENSE_GROUPS) {
            if (g.length == 1) out.add(g[0]);
            else for (int i = 1; i < g.length; i++) out.add(g[0] + "-" + g[i]);
        }
        return out;
    }

    public static List<String> incomeCategories() {
        List<String> out = new ArrayList<>();
        for (String c : INCOME_CATEGORIES) out.add(c);
        return out;
    }

    /** Is this stored category a valid pick for the given direction (incl. specials)? */
    public static boolean isValidForDirection(String category, boolean income) {
        if (category == null) return false;
        String c = category.trim();
        for (String s : SPECIAL_CATEGORIES) if (s.equals(c)) return true;
        return income ? incomeCategories().contains(c) : expenseCategories().contains(c);
    }

    /** One-character icon glyph for a category (meal 二级 get their own, else by 一级）. */
    public static String iconChar(String category) {
        String c = category == null ? "" : category.trim();
        switch (c) {
            case "餐饮-早餐": return "早";
            case "餐饮-午餐": return "午";
            case "餐饮-下午茶": return "茶";
            case "餐饮-晚餐": return "晚";
            case "餐饮-夜宵": return "夜";
            case "餐饮-外卖": return "送";
            case "餐饮-饮品咖啡": return "饮";
            case "餐饮-零食水果": return "果";
            case "餐饮-聚餐请客": return "聚";
            default: break;
        }
        switch (aggregateKey(category)) {
            case "三餐": return "餐";
            case "零食饮品": return "零";
            case "纯净水饮水": return "水";
            case "洗澡洗衣": return "洗";
            case "复印打印": return "印";
            case "话费网费": return "话";
            case "交通": return "行";
            case "学习教育": return "学";
            case "日用品": return "日";
            case "衣服鞋包": return "衣";
            case "美妆个护": return "美";
            case "娱乐休闲": return "乐";
            case "运动健身": return "动";
            case "旅行": return "旅";
            case "医疗健康": return "医";
            case "人情社交": return "礼";
            case "居住": return "家";
            case "数码电器": return "数";
            case "宠物": return "宠";
            case "家庭孩子": return "亲";
            case "工作办公": return "工";
            case "金融保险": return "金";
            case "捐赠公益": return "捐";
            case "食品食材": return "菜";
            case "恋爱约会": return "恋";
            case "充值": return "充";
            case "内部转账": case "转账": return "转";
            case "工资": return "薪";
            case "兼职副业": return "兼";
            case "生活费": return "费";
            case "奖学金": case "奖金": return "奖";
            case "补助补贴": return "补";
            case "转账收款": return "转";
            case "红包": return "红";
            case "退款返现": return "退";
            case "报销款": return "报";
            case "投资理财": return "理";
            case "租金": return "租";
            case "二手出售": return "售";
            case "其它收入": return "收";
            case "其它": return "账";
            default: return "账";
        }
    }

    private static boolean has(String hay, String... needles) {
        for (String n : needles) if (hay.contains(n)) return true;
        return false;
    }

    /**
     * Guess a two-level category from merchant/title/notification text.
     * Returns DEFAULT_EXPENSE / DEFAULT_INCOME when nothing matches.
     *
     * Guard: 话费充值 is real spending （生活-话费流量）, never "充值" — the
     * 充值 category is excluded from totals, so only explicit campus-card
     * top-ups （饭卡/校园卡/一卡通充值） map to it.
     */
    public static String guess(String text, boolean income) {
        String t = text == null ? "" : text;
        if (income) {
            if (has(t, "红包")) return "红包";
            if (has(t, "退款", "退回", "返现", "退费")) return "退款返现";
            if (has(t, "报销")) return "报销款";
            if (has(t, "兼职", "副业", "稿费", "家教")) return "兼职副业";
            if (has(t, "工资", "薪资", "薪酬", "代发")) return "工资";
            if (has(t, "生活费")) return "生活费";
            if (has(t, "奖学金", "助学金")) return "奖学金";
            if (has(t, "补助", "补贴")) return "补助补贴";
            if (has(t, "奖金", "年终奖")) return "奖金";
            if (has(t, "余额宝", "零钱通")) return "投资理财-余额宝收益";
            if (has(t, "基金", "股票", "证券")) return "投资理财-基金股票";
            if (has(t, "理财", "收益", "利息", "分红")) return "投资理财";
            if (has(t, "租金", "房租收入")) return "租金";
            if (has(t, "二手", "闲鱼卖", "转卖")) return "二手出售";
            if (has(t, "转账", "收款", "到账", "汇款")) return "转账收款";
            return DEFAULT_INCOME;
        }
        // --- expense, specific before generic (v23 keywords expanded) ---
        if (has(t, "饭卡充值", "校园卡充值", "一卡通充值", "校园卡", "一卡通") && has(t, "充值")) return CAT_RECHARGE;
        if (has(t, "纯净水", "桶装水", "饮水机", "矿泉水")) return "纯净水饮水-纯净水";
        if (has(t, "复印")) return "复印打印-复印";
        if (has(t, "装订")) return "复印打印-装订";
        if (has(t, "打印")) return "学习-文具打印";
        if (has(t, "洗衣", "烘干", "干洗")) return "洗澡洗衣-洗衣";
        if (has(t, "洗澡", "淋浴", "澡堂")) return "生活-洗澡";
        if (has(t, "ChatGPT", "chatgpt", "OpenAI", "openai", "Claude", "claude",
                "AI工具", "AI会员", "大模型", "DeepSeek", "deepseek", "Kimi", "豆包会员")) return "数码电器-AI工具";
        if (has(t, "份子钱", "份子", "随礼")) return "人情社交-份子钱";
        if (has(t, "话费", "流量包", "充值缴费", "中国移动", "中国联通", "中国电信")) return "生活-话费流量";
        if (has(t, "宽带")) return "生活-宽带网络";
        if (has(t, "共享单车", "哈啰", "青桔", "美团单车", "单车")) return "交通-共享单车";
        if (has(t, "外卖", "饿了么", "拉扎斯", "美团")) return "餐饮-外卖";
        if (has(t, "奶茶", "咖啡", "星巴克", "瑞幸", "蜜雪", "茶饮", "果茶", "喜茶", "奈雪", "茶瀑布", "霸王茶姬")) return "餐饮-饮品咖啡";
        if (has(t, "水果", "果切")) return "零食饮品-水果";
        if (has(t, "零食", "蛋糕", "面包", "甜点", "烘焙")) return "餐饮-零食水果";
        if (has(t, "饮料", "可乐", "汽水", "果汁")) return "零食饮品-饮料";
        if (has(t, "香烟", "烟酒", "啤酒", "白酒", "红酒")) return "零食饮品-烟酒";
        if (has(t, "聚餐", "请客", "宴请", "团建餐")) return "餐饮-聚餐请客";
        if (has(t, "食堂", "餐厅", "饭店", "小吃", "餐饮", "美食", "面馆", "火锅", "烧烤", "快餐", "饭馆", "饺子", "拉面", "麻辣烫", "黄焖鸡")) return "餐饮-正餐";
        if (has(t, "买菜", "食材", "粮油", "菜市场", "生鲜")) return "食品食材-买菜";
        if (has(t, "打车", "滴滴", "出租车", "网约车", "曹操出行", "高德打车")) return "交通-打车";
        if (has(t, "地铁", "公交", "乘车码", "交通卡")) return "交通-公交地铁";
        if (has(t, "机票", "航班", "航空")) return "交通-机票";
        if (has(t, "火车", "高铁", "动车", "铁路", "12306")) return "交通-火车";
        if (has(t, "汽车保养", "保养", "修车", "洗车")) return "交通-汽车保养";
        if (has(t, "加油")) return "交通-加油";
        if (has(t, "停车", "高速费", "ETC")) return "交通-停车";
        if (has(t, "牙科", "牙医", "口腔")) return "医疗健康-牙科";
        if (has(t, "眼镜", "配镜")) return "医疗健康-眼镜";
        if (has(t, "保健品", "维生素")) return "医疗健康-保健品";
        if (has(t, "药店", "药房", "药品", "大药房")) return "医疗健康-药品";
        if (has(t, "体检")) return "医疗健康-体检";
        if (has(t, "医院", "就医", "挂号", "诊所", "卫生院")) return "医疗健康-就医";
        if (has(t, "书店", "书籍", "图书", "教材", "新华书店", "当当")) return "学习-书籍资料";
        if (has(t, "宿舍费")) return "居住-宿舍费";
        if (has(t, "学费", "住宿费")) return "学习-学费";
        if (has(t, "考试", "报名费", "四六级", "考研报名", "考证")) return "学习-考试报名";
        if (has(t, "课程", "网课", "辅导班", "教育")) return "学习-课程培训";
        if (has(t, "职业培训")) return "工作办公-职业培训";
        if (has(t, "培训")) return "学习-培训";
        if (has(t, "文具")) return "学习-文具";
        if (has(t, "办公用品")) return "工作办公-办公用品";
        if (has(t, "房租", "租金支出")) return "居住-房租";
        if (has(t, "物业费", "物业")) return "居住-物业";
        if (has(t, "水电", "电费", "水费", "燃气费")) return "生活-房租水电";
        if (has(t, "家具", "家电")) return "居住-家具家电";
        if (has(t, "维修", "家政", "保洁", "开锁", "疏通")) return "生活-维修家政";
        if (has(t, "爱奇艺", "腾讯视频", "优酷", "哔哩哔哩", "B站", "网易云音乐", "QQ音乐", "影视", "电影", "影院")) return "娱乐-影视音乐";
        if (has(t, "游戏", "Steam", "steam", "王者荣耀", "原神", "充值游戏")) return "娱乐-游戏";
        if (has(t, "桌游", "剧本杀", "密室")) return "娱乐-桌游剧本杀";
        if (has(t, "KTV", "ktv", "唱歌")) return "娱乐-KTV";
        if (has(t, "健身房", "健身卡")) return "运动健身-健身房";
        if (has(t, "游泳")) return "运动健身-游泳";
        if (has(t, "球馆", "羽毛球", "篮球", "足球", "乒乓球")) return "运动健身-球类";
        if (has(t, "运动装备", "瑜伽", "健身", "运动")) return "娱乐-运动健身";
        if (has(t, "演唱会", "演出", "展览", "话剧", "音乐会", "剧场")) return "娱乐-演出展览";
        if (has(t, "酒店", "民宿", "住宿")) return "旅行-住宿";
        if (has(t, "门票", "景点")) return "旅行-门票";
        if (has(t, "旅行", "旅游", "特产")) return "娱乐-旅行住宿";
        if (has(t, "软件订阅", "App订阅", "app订阅")) return "数码电器-软件订阅";
        if (has(t, "会员", "订阅", "月卡", "年卡", "续费")) return "生活-订阅会员";
        if (has(t, "红包", "礼金")) return "人情社交-红包礼金";
        if (has(t, "约会", "纪念日")) return "恋爱约会-约会";
        if (has(t, "礼物", "鲜花", "花店")) return "人情社交-礼物";
        if (has(t, "孝敬", "给爸妈", "给父母")) return "家庭孩子-孝敬父母";
        if (has(t, "育儿", "奶粉", "尿布")) return "家庭孩子-育儿";
        if (has(t, "捐款", "捐赠", "公益", "慈善")) return "捐赠公益-捐款";
        if (has(t, "宠物粮", "猫粮", "狗粮")) return "宠物-宠物粮";
        if (has(t, "宠物医院", "兽医")) return "宠物-宠物医疗";
        if (has(t, "宠物")) return "宠物-宠物用品";
        if (has(t, "手续费")) return "金融-手续费";
        if (has(t, "保险")) return "金融-保险";
        if (has(t, "税费", "个税")) return "金融-税费";
        if (has(t, "利息", "分期服务费")) return "金融-利息";
        if (has(t, "理发", "剪发", "发型")) return "生活-理发";
        if (has(t, "护肤", "面膜", "防晒")) return "美妆个护-护肤";
        if (has(t, "彩妆", "口红", "粉底")) return "美妆个护-彩妆";
        if (has(t, "美妆", "个护", "化妆品", "洗发")) return "购物-美妆个护";
        if (has(t, "纸巾", "洗护", "牙膏", "沐浴露")) return "日用品-纸巾洗护";
        if (has(t, "清洁", "洗衣液", "垃圾袋")) return "日用品-清洁";
        if (has(t, "厨具", "锅具")) return "日用品-厨具";
        if (has(t, "超市", "便利店", "日用品", "永辉", "大润发", "百货", "商场", "购物")) return "购物-日用品";
        if (has(t, "鞋子", "球鞋", "运动鞋")) return "衣服鞋包-鞋子";
        if (has(t, "包包", "背包", "书包")) return "衣服鞋包-包包";
        if (has(t, "内衣", "袜子")) return "衣服鞋包-内衣";
        if (has(t, "服装", "服饰", "鞋服", "箱包", "优衣库", "衣物", "衣服")) return "购物-服饰鞋包";
        if (has(t, "手机配件", "耳机", "充电器", "数据线")) return "数码电器-配件";
        if (has(t, "电脑", "笔记本")) return "数码电器-电脑";
        if (has(t, "数码", "电器", "手机")) return "购物-数码电器";
        if (has(t, "快递", "网购", "淘宝", "京东", "拼多多", "天猫", "闲鱼")) return "购物-网购快递";
        if (has(t, "交通", "出行")) return "交通-公交地铁";
        if (has(t, "学习")) return "学习-书籍资料";
        if (has(t, "娱乐")) return "娱乐-影视音乐";
        return DEFAULT_EXPENSE;
    }

    /**
     * guess() plus v14 meal inference: a canteen/restaurant merchant
     * （餐饮-正餐） becomes 餐饮-早餐/午餐/下午茶/晚餐/夜宵 by payment
     * time; more specific keyword categories （外卖/饮品咖啡/…) win.
     */
    public static String guessAt(String text, boolean income, long ts) {
        String g = guess(text, income);
        return income ? g : MealInference.refineGuessedCategory(g, ts);
    }

    /**
     * Category for an imported bill-file row: keyword inference over the CSV
     * category + title wins; a legacy standard one-level CSV category is kept
     * as-is; otherwise the raw CSV category is kept (never invented), and an
     * empty CSV category stays empty so a placeholder's category survives.
     */
    public static String guessFromBill(String title, String csvCategory, boolean income) {
        String cat = csvCategory == null ? "" : csvCategory.trim();
        String hay = cat + " " + (title == null ? "" : title);
        String g = guess(hay, income);
        if (!isGeneric(g)) return g;
        if (cat.isEmpty()) return "";
        // legacy standard categories and unknown raw values are preserved
        return cat;
    }

    /** guessFromBill() plus v14 meal inference by the row's exact time. */
    public static String guessFromBillAt(String title, String csvCategory,
                                         boolean income, long ts) {
        String g = guessFromBill(title, csvCategory, income);
        return income ? g : MealInference.refineGuessedCategory(g, ts);
    }
}
