import com.kumu.billagg.CardLoginLogic;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * v10 tests: meal-card encrypted credentials + auto re-login logic.
 * Synthetic fixtures only — no real account/password anywhere. The
 * AndroidKeyStore cipher itself is device-only; here a fake CipherBox
 * (reversible XOR) verifies the payload codec round-trip.
 */
public class TestV10 {
    static int pass = 0, fail = 0;

    static void check(String name, boolean cond) {
        if (cond) { pass++; System.out.println("PASS " + name); }
        else { fail++; System.out.println("FAIL " + name); }
    }

    static final String LOGIN_TEXT =
            "移动服务平台\n学号/工号\n请输入学号/工号\n密码\n请输入密码\n登录\n身份证登录";
    static final String HOME_TEXT =
            "移动服务平台\n付款码\n卡余额\n92.85元\n卡片充值\n账单\n修改密码\n挂失·解挂";
    static final String BILL_TEXT =
            "搜索\n本月\n支出 ¥175.70 收入 ¥200.00\n第二餐厅一楼-扫码支付\n二维码支付\n今天 19:19\n-12.00\n账单\n统计";
    static final String CHART_TEXT =
            "统计\n2026年12月\n支出\n￥175.70\n每日支出\n支出排行榜\n第一餐厅二楼-扫码支付\n￥13.00";

    public static void main(String[] args) throws Exception {
        // ---- login-page detection ----
        check("login page detected", CardLoginLogic.isLoginPage(LOGIN_TEXT));
        check("login page: 身份证 variant",
                CardLoginLogic.isLoginPage("身份证号\n密码\n登录"));
        check("login page: 账号 variant",
                CardLoginLogic.isLoginPage("账号\n请输入账号\n密码\n请输入密码\n登 录 登录"));
        check("homepage not login (修改密码 stripped)",
                !CardLoginLogic.isLoginPage(HOME_TEXT));
        check("bill list not login", !CardLoginLogic.isLoginPage(BILL_TEXT));
        check("statistics not login", !CardLoginLogic.isLoginPage(CHART_TEXT));
        check("null/empty not login",
                !CardLoginLogic.isLoginPage(null) && !CardLoginLogic.isLoginPage(""));
        check("account only, no password -> not login",
                !CardLoginLogic.isLoginPage("学号\n登录"));
        check("password+login but no account signal -> not login",
                !CardLoginLogic.isLoginPage("请输入密码\n登录"));

        // ---- logged-in detection ----
        check("bill list is logged-in",
                CardLoginLogic.isLoggedInPage(
                        "https://yktwx2.huel.edu.cn/campus-card/billing/list", BILL_TEXT));
        check("homepage is logged-in",
                CardLoginLogic.isLoggedInPage(
                        "https://yktwx2.huel.edu.cn/plat/shouyeUser", HOME_TEXT));
        check("login page is not logged-in",
                !CardLoginLogic.isLoggedInPage(
                        "https://yktwx2.huel.edu.cn/plat/login", LOGIN_TEXT));

        // ---- host gate ----
        check("official bill list url ok",
                CardLoginLogic.isOfficialUrl(CardLoginLogic.BILL_LIST_URL));
        check("official host with path/query ok",
                CardLoginLogic.isOfficialUrl(
                        "https://yktwx2.huel.edu.cn/plat/login?next=/campus-card/billing/list"));
        check("http rejected",
                !CardLoginLogic.isOfficialUrl("http://yktwx2.huel.edu.cn/plat"));
        check("lookalike subdomain rejected",
                !CardLoginLogic.isOfficialUrl("https://yktwx2.huel.edu.cn.evil.com/plat"));
        check("lookalike prefix rejected",
                !CardLoginLogic.isOfficialUrl("https://evil-yktwx2.huel.edu.cn/plat"));
        check("userinfo trick rejected",
                !CardLoginLogic.isOfficialUrl("https://yktwx2.huel.edu.cn@evil.com/plat"));
        check("other school host rejected",
                !CardLoginLogic.isOfficialUrl("https://ykt.huel.edu.cn/plat"));
        check("null/empty rejected",
                !CardLoginLogic.isOfficialUrl(null) && !CardLoginLogic.isOfficialUrl(""));
        check("hostOf strips port",
                "yktwx2.huel.edu.cn".equals(
                        CardLoginLogic.hostOf("https://yktwx2.huel.edu.cn:8443/plat")));

        // ---- stop signals ----
        check("wrong password stops",
                CardLoginLogic.stopReason(LOGIN_TEXT + "\n密码错误，请重新输入")
                        == CardLoginLogic.StopReason.WRONG_PASSWORD);
        check("unknown account stops",
                CardLoginLogic.stopReason("账号不存在\n学号\n密码\n登录")
                        == CardLoginLogic.StopReason.UNKNOWN_ACCOUNT);
        check("locked stops",
                CardLoginLogic.stopReason("尝试次数过多，账号已锁定")
                        == CardLoginLogic.StopReason.LOCKED);
        check("captcha detected",
                CardLoginLogic.stopReason(LOGIN_TEXT + "\n验证码\n请输入验证码")
                        == CardLoginLogic.StopReason.CAPTCHA);
        check("plain login page no stop",
                CardLoginLogic.stopReason(LOGIN_TEXT) == CardLoginLogic.StopReason.NONE);
        check("wrong-password message mentions stop + recheck",
                CardLoginLogic.stopMessage(CardLoginLogic.StopReason.WRONG_PASSWORD)
                        .contains("已停止自动重登"));
        check("captcha message says fill only, manual submit",
                CardLoginLogic.stopMessage(CardLoginLogic.StopReason.CAPTCHA)
                        .contains("没有提交"));

        // ---- attempt limiting ----
        long t0 = 1_000_000L;
        check("first attempt allowed", CardLoginLogic.canAttempt(0, 0, t0));
        // v20: budget tightened to 1 submit per credential.
        check("second attempt blocked (budget 1)",
                !CardLoginLogic.canAttempt(1, t0, t0 + 4999));
        check("second attempt still capped after interval",
                !CardLoginLogic.canAttempt(1, t0, t0 + 60000));
        check("third attempt capped",
                !CardLoginLogic.canAttempt(2, t0, t0 + 60000));
        check("waitMs first = 0", CardLoginLogic.waitMs(0, 0, t0) == 0);
        check("waitMs cap = -1 after the single attempt",
                CardLoginLogic.waitMs(1, t0, t0 + 2000) == -1);
        check("waitMs cap = -1", CardLoginLogic.waitMs(2, t0, t0 + 60000) == -1);

        // ---- account masking ----
        check("mask keeps last 2",
                "********89".equals(CardLoginLogic.maskAccount("2023123489")));
        check("mask short account",
                "****".equals(CardLoginLogic.maskAccount("12")));
        check("mask empty", "".equals(CardLoginLogic.maskAccount("")));
        check("mask trims", "*****67".equals(CardLoginLogic.maskAccount(" 1234567 ")));

        // ---- JS escaping ----
        check("jsonString plain", "\"abc\"".equals(CardLoginLogic.jsonString("abc")));
        check("jsonString quote/backslash",
                "\"a\\\"b\\\\c\"".equals(CardLoginLogic.jsonString("a\"b\\c")));
        check("jsonString newline", "\"a\\nb\"".equals(CardLoginLogic.jsonString("a\nb")));
        check("jsonString script breakout escaped",
                !CardLoginLogic.jsonString("</script>").contains("</script>"));
        check("jsonString null", "\"\"".equals(CardLoginLogic.jsonString(null)));
        String js = CardLoginLogic.buildFillJs("2023123489", "p\"a\\s\ns", true);
        check("fill js contains escaped password, not raw",
                js.contains("p\\\"a\\\\s\\ns") && !js.contains("p\"a\\s\ns"));
        check("fill js submit=true", js.contains("var submit=true;"));
        check("fill js submit=false (captcha)",
                CardLoginLogic.buildFillJs("a", "b", false).contains("var submit=false;"));
        check("fill js uses native setter + input event",
                js.contains("HTMLInputElement.prototype") && js.contains("'input'"));
        check("fill js clicks exact 登录",
                js.contains("tx==='登录'"));

        // ---- credential codec with fake cipher ----
        CardLoginLogic.CipherBox fake = new CardLoginLogic.CipherBox() {
            public byte[] encrypt(byte[] plain) {
                byte[] out = new byte[plain.length];
                for (int i = 0; i < plain.length; i++) out[i] = (byte) (plain[i] ^ 0x5A);
                return out;
            }
            public byte[] decrypt(byte[] cipher) { return encrypt(cipher); }
        };
        String blob = CardLoginLogic.encodeCredentials(fake, "2023123489", "secret#1");
        check("blob is base64-ish, no plaintext account", !blob.contains("2023123489"));
        check("blob has no plaintext password", !blob.contains("secret"));
        String[] back = CardLoginLogic.decodeCredentials(fake, blob);
        check("codec round-trip account", "2023123489".equals(back[0]));
        check("codec round-trip password", "secret#1".equals(back[1]));
        String blob2 = CardLoginLogic.encodeCredentials(fake, "acc\nount", "pa\"ss\\word\nline2");
        String[] back2 = CardLoginLogic.decodeCredentials(fake, blob2);
        check("codec round-trip special chars",
                "acc\nount".equals(back2[0]) && "pa\"ss\\word\nline2".equals(back2[1]));
        String blob3 = CardLoginLogic.encodeCredentials(fake, "学号123", "密码中文");
        String[] back3 = CardLoginLogic.decodeCredentials(fake, blob3);
        check("codec round-trip chinese",
                "学号123".equals(back3[0]) && "密码中文".equals(back3[1]));
        boolean threw = false;
        try {
            CardLoginLogic.decodeCredentials(fake,
                    java.util.Base64.getEncoder().encodeToString(
                            "garbage".getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) { threw = true; }
        check("codec rejects garbage payload", threw);
        check("fake cipher actually transforms",
                !Arrays.equals(fake.encrypt(new byte[]{1, 2, 3}), new byte[]{1, 2, 3}));

        System.out.println("TestV10: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
