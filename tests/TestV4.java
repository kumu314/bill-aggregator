import com.kumu.billagg.CardPageLogic;
import com.kumu.billagg.NotifParser;

/**
 * v4 tests (synthetic fixtures only, no real user data):
 * homepage/statistics-page detection, diagnostic redaction, ICBC package classification.
 */
public class TestV4 {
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

    public static void main(String[] args) {
        // ---------- homepage detection ----------
        String homeText = "测试学生\n123456789012\n某专业\n某书院\n付款码\n92.85元\n卡余额\n"
                + "卡片充值\n代充值\n挂失·解挂\n账单\n修改密码\n全部应用\n首页\n大厅\n动态\n我的\n登录成功";
        String homeUrl = "https://yktwx2.huel.edu.cn/plat/shouyeUser";
        check("home: URL shouyeUser => homepage", CardPageLogic.isHomepage(homeUrl, homeText));
        check("home: text-only (付款码+卡余额, no tx amounts) => homepage",
                CardPageLogic.isHomepage("https://yktwx2.huel.edu.cn/plat", homeText));
        check("home: null url + home text => homepage", CardPageLogic.isHomepage(null, homeText));
        check("home: balance 92.85元 is not a transaction amount",
                !CardPageLogic.hasTransactionAmounts(homeText));
        check("home: no bill list on homepage", !CardPageLogic.hasBillList(homeText));

        String billText = "账单\n本月\n支出 ¥175.70\n收入 ¥200.00\n"
                + "第二餐厅一楼-扫码支付\n-12.00\n二维码支付\n今天 19:19\n"
                + "微信支付转账\n+100.00\n充值\n今天 19:18\n账单\n统计";
        check("bill: list text => not homepage",
                !CardPageLogic.isHomepage("https://yktwx2.huel.edu.cn/plat/bill", billText));
        check("bill: hasBillList via 本月/支出 header", CardPageLogic.hasBillList(billText));
        check("bill: has signed amounts", CardPageLogic.hasTransactionAmounts(billText));
        check("bill: signed amount alone => hasBillList",
                CardPageLogic.hasBillList("第一餐厅一楼-扫码支付 -4.00"));
        check("bill: empty-month header still counts as bill list",
                CardPageLogic.hasBillList("本月\n支出 ¥0.00\n收入 ¥0.00"));
        check("neither: login page is not homepage-with-grid nor bill list",
                !CardPageLogic.hasBillList("欢迎登录移动服务平台\n请输入工号/学号登录"));

        // ---------- statistics (chart) page detection ----------
        // Synthetic fixture mirroring the chart page structure: unsigned
        // ￥ amounts, 排行榜 entries, bottom tabs 账单 | 统计.
        String chartText = "统计\n2026年12月\n支出 ￥180.50\n收入 ￥200.00\n每日支出\n"
                + "支出排行榜\n某餐厅二楼-扫码支付\n12-03 12:04\n￥20.00\n"
                + "某餐厅一楼-扫码支付\n12-02 12:10\n￥15.00\n查看全部\n账单\n统计";
        String chartUrl = "https://yktwx2.huel.edu.cn/campus-card/chart";
        check("chart: URL /campus-card/chart => statistics page",
                CardPageLogic.isStatisticsPage(chartUrl, chartText));
        check("chart: text-only （支出排行榜/每日支出） => statistics page",
                CardPageLogic.isStatisticsPage("https://yktwx2.huel.edu.cn/plat", chartText));
        check("chart: wrongPage=true", CardPageLogic.isWrongPage(chartUrl, chartText));
        check("chart: unsigned ￥ amounts are not transaction amounts",
                !CardPageLogic.hasTransactionAmounts(chartText));
        check("chart: not mistaken for bill list", !CardPageLogic.hasBillList(chartText));
        check("home: wrongPage=true", CardPageLogic.isWrongPage(homeUrl, homeText));
        check("bill: wrongPage=false",
                !CardPageLogic.isWrongPage("https://yktwx2.huel.edu.cn/campus-card/bill", billText));
        check("bill: not statistics page despite bottom 统计 tab",
                !CardPageLogic.isStatisticsPage("https://yktwx2.huel.edu.cn/campus-card/bill", billText));

        // ---------- redaction ----------
        eq("redact: 12-digit ID masked first2+****+last2",
                "12****12", CardPageLogic.redact("123456789012"));
        eq("redact: 8-digit run masked", "12****78", CardPageLogic.redact("12345678"));
        eq("redact: 7-digit run untouched", "1234567", CardPageLogic.redact("1234567"));
        eq("redact: amount 92.85 untouched", "92.85元", CardPageLogic.redact("92.85元"));
        eq("redact: date/time untouched",
                "2026-12-12 20:51", CardPageLogic.redact("2026-12-12 20:51"));
        eq("redact: ID inside text masked, amount kept",
                "学号 12****12 余额 92.85元",
                CardPageLogic.redact("学号 123456789012 余额 92.85元"));
        eq("redact: multiple runs masked independently",
                "12****12 / 98****10",
                CardPageLogic.redact("123456789012 / 9876543210"));
        eq("redact: signed amount untouched", "-12.00", CardPageLogic.redact("-12.00"));
        eq("redact: null => empty", "", CardPageLogic.redact(null));
        check("redact: homepage fixture ID no longer present in full",
                !CardPageLogic.redact(homeText).contains("123456789012")
                        && CardPageLogic.redact(homeText).contains("92.85元"));

        // ---------- ICBC classification ----------
        check("icbc: com.icbc is ICBC", NotifParser.isIcbcPackage("com.icbc"));
        check("icbc: wechat is not ICBC", !NotifParser.isIcbcPackage("com.tencent.mm"));
        check("icbc: null is not ICBC", !NotifParser.isIcbcPackage(null));
        eq("label: com.icbc => 工行", "工行", NotifParser.packageLabel("com.icbc"));
        eq("label: wechat => 微信", "微信", NotifParser.packageLabel("com.tencent.mm"));
        eq("label: alipay => 支付宝", "支付宝", NotifParser.packageLabel("com.eg.android.AlipayGphone"));
        eq("label: unknown => empty", "", NotifParser.packageLabel("com.example.bank"));

        String bankText = "尾号1234卡12月11日10:28支出(消费支付宝-某商户有限公司)6.81元。请点击查看";
        check("icbc candidate: 动账通知 pattern", NotifParser.isIcbcBankCandidate("动账通知", bankText));
        check("icbc candidate: 动账 keyword", NotifParser.isIcbcBankCandidate("工行提醒", "您的账户动账信息"));
        check("icbc candidate: 支出+amount", NotifParser.isIcbcBankCandidate("交易提醒", "支出6.81元"));
        check("icbc candidate: 收入+amount", NotifParser.isIcbcBankCandidate("交易提醒", "收入100.00元"));
        check("icbc candidate: ad without amount rejected",
                !NotifParser.isIcbcBankCandidate("工行活动", "办卡享好礼，点击查看详情"));
        check("icbc candidate: 支出 without amount rejected",
                !NotifParser.isIcbcBankCandidate("理财资讯", "如何控制支出，专家这样说"));

        // ICBC 动账 text still parses through the bank parser (merchant kept)
        long ts = System.currentTimeMillis();
        NotifParser.Parsed p = NotifParser.parseBank("动账通知", bankText, ts);
        check("icbc parse: bank text parsed", p != null);
        if (p != null) {
            eq("icbc parse: amount", 681L, p.amountCents);
            eq("icbc parse: merchant title", "某商户有限公司", p.title);
            eq("icbc parse: channel source", "支付宝", p.source);
        }

        System.out.println("\nTestV4: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
