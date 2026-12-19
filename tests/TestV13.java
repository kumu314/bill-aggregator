import com.kumu.billagg.CardLoginLogic;
import com.kumu.billagg.DesignTokens;

/**
 * v13 tests: real-device screenshot fixes.
 *  - login page recognised from the real placeholders
 *    （请输入工号/学号登录 / 请输入密码）, which innerText does not contain;
 *  - login-button label variants; poll schedule; status state machine;
 *  - manual-retry budget of 1; theme/status-bar token consistency.
 * Synthetic fixtures only — no real account/password anywhere.
 */
public class TestV13 {
    static int pass = 0, fail = 0;

    static void check(String name, boolean cond) {
        if (cond) { pass++; System.out.println("PASS " + name); }
        else { fail++; System.out.println("FAIL " + name); }
    }

    // Real page (2026-12-18 screenshot): visible text is the welcome
    // line + login button; account/password signals are placeholders.
    static final String REAL_TEXT = "欢迎登录移动服务平台\n登录";
    static final String REAL_PLACEHOLDERS = "请输入工号/学号登录\n请输入密码";
    static final String BILL_TEXT =
            "搜索\n本月\n支出 ¥175.70 收入 ¥200.00\n第二餐厅一楼-扫码支付\n"
                    + "二维码支付\n今天 19:19\n-12.00\n账单\n统计";
    static final String HOME_TEXT =
            "移动服务平台\n付款码\n卡余额\n92.85元\n卡片充值\n账单\n修改密码\n挂失·解挂";

    public static void main(String[] args) {
        // ---- real placeholder calibration ----
        check("exact account placeholder constant",
                "请输入工号/学号登录".equals(CardLoginLogic.ACCOUNT_PLACEHOLDER));
        check("exact password placeholder constant",
                "请输入密码".equals(CardLoginLogic.PASSWORD_PLACEHOLDER));
        check("real login page detected via placeholders",
                CardLoginLogic.isLoginPage(REAL_TEXT, REAL_PLACEHOLDERS, true));
        check("real login page detected even without password-input flag",
                CardLoginLogic.isLoginPage(REAL_TEXT, REAL_PLACEHOLDERS, false));
        check("old innerText-only check missed the real page (root cause)",
                !CardLoginLogic.isLoginPage(REAL_TEXT));
        check("placeholders alone without 登录 action -> not login",
                !CardLoginLogic.isLoginPage("欢迎使用", REAL_PLACEHOLDERS, true));
        check("password input + placeholders + 登 录 spaced button",
                CardLoginLogic.isLoginPage("欢迎登录移动服务平台\n登 录",
                        REAL_PLACEHOLDERS, true));
        check("bill list with search placeholder not login",
                !CardLoginLogic.isLoginPage(BILL_TEXT, "搜索商户", false));
        check("homepage not login even with stray placeholders",
                !CardLoginLogic.isLoginPage(HOME_TEXT, "", false));
        check("real login page is not logged-in",
                !CardLoginLogic.isLoggedInPage(
                        "https://yktwx2.huel.edu.cn/plat/login",
                        REAL_TEXT, REAL_PLACEHOLDERS, true));
        check("bill list still logged-in with probe args",
                CardLoginLogic.isLoggedInPage(
                        CardLoginLogic.BILL_LIST_URL, BILL_TEXT, "搜索商户", false));

        // ---- login button variants ----
        check("button exact 登录", CardLoginLogic.isLoginButtonText("登录"));
        check("button 登 录 spaced", CardLoginLogic.isLoginButtonText("登 录"));
        check("button 登　录 full-width space",
                CardLoginLogic.isLoginButtonText("登　录"));
        check("button 立即登录", CardLoginLogic.isLoginButtonText("立即登录"));
        check("button padded", CardLoginLogic.isLoginButtonText("  登录  "));
        check("button rejects 注册", !CardLoginLogic.isLoginButtonText("注册"));
        check("button rejects 忘记密码", !CardLoginLogic.isLoginButtonText("忘记密码"));
        check("button rejects empty/null",
                !CardLoginLogic.isLoginButtonText("")
                        && !CardLoginLogic.isLoginButtonText(null));
        check("normalize strips whitespace",
                "登录".equals(CardLoginLogic.normalizeButtonText(" 登 录 ")));

        // ---- poll schedule: checks at ~0.5/1/2/4s ----
        check("poll delay 0 = 500", CardLoginLogic.nextPollDelayMs(0) == 500L);
        check("poll delay 1 = 500", CardLoginLogic.nextPollDelayMs(1) == 500L);
        check("poll delay 2 = 1000", CardLoginLogic.nextPollDelayMs(2) == 1000L);
        check("poll delay 3 = 2000", CardLoginLogic.nextPollDelayMs(3) == 2000L);
        long cum = 0;
        for (int i = 0; i < 4; i++) cum += CardLoginLogic.nextPollDelayMs(i);
        check("poll cumulative = 4000", cum == 4000L);
        check("poll exhausted = -1", CardLoginLogic.nextPollDelayMs(4) == -1L);
        check("poll negative = -1", CardLoginLogic.nextPollDelayMs(-1) == -1L);

        // ---- status state machine wording ----
        check("state WAITING text",
                CardLoginLogic.statusText(CardLoginLogic.AutoState.WAITING)
                        .contains("等待登录页"));
        check("state FILLING text",
                CardLoginLogic.statusText(CardLoginLogic.AutoState.FILLING)
                        .contains("已填充"));
        check("state SUCCESS text",
                CardLoginLogic.statusText(CardLoginLogic.AutoState.SUCCESS)
                        .contains("登录成功"));
        check("state NO_INPUT text",
                CardLoginLogic.statusText(CardLoginLogic.AutoState.NO_INPUT)
                        .contains("找不到输入框"));
        check("state WRONG_PASSWORD text",
                CardLoginLogic.statusText(CardLoginLogic.AutoState.WRONG_PASSWORD)
                        .contains("密码错误已停止"));
        check("state CAPTCHA text",
                CardLoginLogic.statusText(CardLoginLogic.AutoState.CAPTCHA)
                        .contains("验证码"));
        check("every state has non-empty text", allStatesHaveText());
        check("status text null-safe", "".equals(CardLoginLogic.statusText(null)));

        // ---- manual retry budget = 1 ----
        long t0 = 2_000_000L;
        check("manual budget: first attempt allowed",
                CardLoginLogic.canAttempt(0, 0, t0, 1));
        check("manual budget: second attempt capped",
                !CardLoginLogic.canAttempt(1, t0, t0 + 60000, 1));
        check("manual budget waitMs cap = -1",
                CardLoginLogic.waitMs(1, t0, t0 + 60000, 1) == -1L);
        check("default budget is 1 since v20",
                !CardLoginLogic.canAttempt(1, t0, t0 + 60000)
                        && CardLoginLogic.canAttempt(0, 0, t0));

        // ---- fill JS calibration ----
        String js = CardLoginLogic.buildFillJs("2023123489", "secret#1", true);
        check("fill js exact account placeholder first",
                js.contains("请输入工号/学号登录"));
        check("fill js exact password placeholder",
                js.contains("请输入密码"));
        check("fill js verifies value before click",
                js.contains("accOk") && js.contains("pwdOk")
                        && js.contains("value-not-stuck"));
        check("fill js execCommand fallback",
                js.contains("insertText"));
        check("fill js button variants embedded",
                js.contains("立即登录") && js.contains("btnTexts"));
        check("fill js exact 登录 pass kept",
                js.contains("tx==='登录'"));
        check("fill js no offsetParent disqualifier",
                !js.contains("offsetParent"));
        check("fill js returns booleans/lengths not values",
                js.contains("accEl.value===acc&&accLen===acc.length")
                        && js.contains("accOk:accOk")
                        && js.contains("pwdLen:pwdLen"));
        String jsCaptcha = CardLoginLogic.buildFillJs("a", "b", false);
        check("fill js captcha still fill-only",
                jsCaptcha.contains("var submit=false;")
                        && jsCaptcha.contains("filled-manual"));

        // ---- theme / status-bar token consistency ----
        check("light status bar = bg token",
                DesignTokens.statusBarColor(DesignTokens.LIGHT) == DesignTokens.LIGHT.bg);
        check("dark status bar = bg token",
                DesignTokens.statusBarColor(DesignTokens.DARK) == DesignTokens.DARK.bg);
        check("light nav bar = card token",
                DesignTokens.navigationBarColor(DesignTokens.LIGHT)
                        == DesignTokens.LIGHT.card);
        check("dark nav bar = card token",
                DesignTokens.navigationBarColor(DesignTokens.DARK)
                        == DesignTokens.DARK.card);
        check("light status hex matches styles.xml #F7F5F0",
                "#F7F5F0".equals(DesignTokens.hex(
                        DesignTokens.statusBarColor(DesignTokens.LIGHT))));
        check("dark status hex matches values-night #151816",
                "#151816".equals(DesignTokens.hex(
                        DesignTokens.statusBarColor(DesignTokens.DARK))));
        check("dark nav hex matches values-night #20251F",
                "#20251F".equals(DesignTokens.hex(
                        DesignTokens.navigationBarColor(DesignTokens.DARK))));
        check("primary fill is brand deep teal in both modes",
                DesignTokens.LIGHT.primary == 0xFF0F766E
                        && DesignTokens.DARK.primary == 0xFF0F766E);
        check("dark status bar is dark (light icons)",
                DesignTokens.relativeLuminance(
                        DesignTokens.statusBarColor(DesignTokens.DARK)) < 0.05);
        check("light status bar is light (dark icons)",
                DesignTokens.relativeLuminance(
                        DesignTokens.statusBarColor(DesignTokens.LIGHT)) > 0.8);
        check("ink contrasts with status bar both modes",
                DesignTokens.contrastRatio(DesignTokens.LIGHT.ink,
                        DesignTokens.statusBarColor(DesignTokens.LIGHT)) >= 4.5
                        && DesignTokens.contrastRatio(DesignTokens.DARK.ink,
                        DesignTokens.statusBarColor(DesignTokens.DARK)) >= 4.5);

        System.out.println("TestV13: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }

    static boolean allStatesHaveText() {
        for (CardLoginLogic.AutoState s : CardLoginLogic.AutoState.values()) {
            String t = CardLoginLogic.statusText(s);
            if (t == null || t.isEmpty()) return false;
        }
        return true;
    }
}
