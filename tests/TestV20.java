import com.kumu.billagg.CardLoginLogic;

/**
 * v20 tests: meal-card auto re-login anti-lockout hardening.
 * Fixture is the real 2026-12-18 lockout banner wording (no account
 * number, no password anywhere). Persistence itself lives in
 * CardCredentialStore (Android SharedPreferences, device-only); here
 * the pure gates it feeds are verified.
 */
public class TestV20 {
    static int pass = 0, fail = 0;

    static void check(String name, boolean cond) {
        if (cond) { pass++; System.out.println("PASS " + name); }
        else { fail++; System.out.println("FAIL " + name); }
    }

    static final String LOGIN_TEXT = "欢迎登录移动服务平台\n登录\n身份证登录";
    static final String LOCK_BANNER = "由于账号密码错误次数过多，禁止登录10分钟";

    public static void main(String[] args) {
        // ---- error wording full coverage (the v19 miss) ----
        check("real lockout banner -> LOCKED",
                CardLoginLogic.stopReason(LOCK_BANNER + "\n" + LOGIN_TEXT)
                        == CardLoginLogic.StopReason.LOCKED);
        check("禁止登录 -> LOCKED",
                CardLoginLogic.stopReason("禁止登录")
                        == CardLoginLogic.StopReason.LOCKED);
        check("错误次数过多 -> LOCKED",
                CardLoginLogic.stopReason("错误次数过多")
                        == CardLoginLogic.StopReason.LOCKED);
        check("已被锁定 -> LOCKED",
                CardLoginLogic.stopReason("账号已被锁定")
                        == CardLoginLogic.StopReason.LOCKED);
        check("请10分钟后再试 -> LOCKED",
                CardLoginLogic.stopReason("请10分钟后再试")
                        == CardLoginLogic.StopReason.LOCKED);
        check("lockout beats wrong-password wording",
                CardLoginLogic.stopReason("账号密码错误，禁止登录10分钟")
                        == CardLoginLogic.StopReason.LOCKED);
        check("账号密码错误 -> WRONG_PASSWORD",
                CardLoginLogic.stopReason("账号密码错误")
                        == CardLoginLogic.StopReason.WRONG_PASSWORD);
        check("账号或密码不正确 -> WRONG_PASSWORD",
                CardLoginLogic.stopReason("账号或密码不正确")
                        == CardLoginLogic.StopReason.WRONG_PASSWORD);
        check("密码错误 -> WRONG_PASSWORD",
                CardLoginLogic.stopReason("密码错误，请重新输入")
                        == CardLoginLogic.StopReason.WRONG_PASSWORD);
        check("账号不存在 -> UNKNOWN_ACCOUNT",
                CardLoginLogic.stopReason("账号不存在")
                        == CardLoginLogic.StopReason.UNKNOWN_ACCOUNT);
        check("登录失败 -> LOGIN_FAILED",
                CardLoginLogic.stopReason("登录失败，请重试")
                        == CardLoginLogic.StopReason.LOGIN_FAILED);
        check("error beats captcha (no fill into a failed page)",
                CardLoginLogic.stopReason("密码错误\n请输入验证码")
                        == CardLoginLogic.StopReason.WRONG_PASSWORD);
        check("plain login page still NONE",
                CardLoginLogic.stopReason(LOGIN_TEXT)
                        == CardLoginLogic.StopReason.NONE);
        check("captcha alone still CAPTCHA",
                CardLoginLogic.stopReason(LOGIN_TEXT + "\n请输入验证码")
                        == CardLoginLogic.StopReason.CAPTCHA);
        check("null text NONE",
                CardLoginLogic.stopReason(null) == CardLoginLogic.StopReason.NONE);

        // ---- hard-stop classification + messages ----
        check("LOCKED is hard stop",
                CardLoginLogic.isHardStop(CardLoginLogic.StopReason.LOCKED));
        check("WRONG_PASSWORD is hard stop",
                CardLoginLogic.isHardStop(CardLoginLogic.StopReason.WRONG_PASSWORD));
        check("UNKNOWN_ACCOUNT is hard stop",
                CardLoginLogic.isHardStop(CardLoginLogic.StopReason.UNKNOWN_ACCOUNT));
        check("LOGIN_FAILED is hard stop",
                CardLoginLogic.isHardStop(CardLoginLogic.StopReason.LOGIN_FAILED));
        check("CAPTCHA is not hard stop (fill-only)",
                !CardLoginLogic.isHardStop(CardLoginLogic.StopReason.CAPTCHA));
        check("NONE is not hard stop",
                !CardLoginLogic.isHardStop(CardLoginLogic.StopReason.NONE));
        check("lock wait minutes parsed = 10",
                CardLoginLogic.lockWaitMinutes(LOCK_BANNER) == 10);
        check("lock wait minutes absent = 0",
                CardLoginLogic.lockWaitMinutes(LOGIN_TEXT) == 0);
        check("lock wait minutes null-safe",
                CardLoginLogic.lockWaitMinutes(null) == 0);
        String lockMsg = CardLoginLogic.stopMessage(
                CardLoginLogic.StopReason.LOCKED, 10);
        check("locked message: wait + stopped + recheck + manual first",
                lockMsg.contains("10分钟") && lockMsg.contains("已停止自动重登")
                        && lockMsg.contains("请核对密码后重新设置")
                        && lockMsg.contains("先手动登录确认密码"));
        check("wrong message: stopped + recheck",
                CardLoginLogic.stopMessage(CardLoginLogic.StopReason.WRONG_PASSWORD)
                        .contains("已停止自动重登，请核对密码后重新设置"));
        check("failed message: stopped + recheck",
                CardLoginLogic.stopMessage(CardLoginLogic.StopReason.LOGIN_FAILED)
                        .contains("已停止自动重登，请核对密码后重新设置"));
        check("stateForStop LOCKED",
                CardLoginLogic.stateForStop(CardLoginLogic.StopReason.LOCKED)
                        == CardLoginLogic.AutoState.LOCKED);
        check("stateForStop WRONG",
                CardLoginLogic.stateForStop(CardLoginLogic.StopReason.WRONG_PASSWORD)
                        == CardLoginLogic.AutoState.WRONG_PASSWORD);
        check("locked status never says 提交中",
                !CardLoginLogic.statusText(CardLoginLogic.AutoState.LOCKED)
                        .contains("提交中")
                        && CardLoginLogic.statusText(CardLoginLogic.AutoState.LOCKED)
                        .contains("已停止自动重登"));
        check("unverified status says fill-only",
                CardLoginLogic.statusText(CardLoginLogic.AutoState.UNVERIFIED)
                        .contains("只填充不自动提交"));
        check("fill-failed status exact",
                CardLoginLogic.statusText(CardLoginLogic.AutoState.FILL_FAILED)
                        .contains("密码未填入，已停止提交"));

        // ---- one-submit budget + verified gate ----
        check("MAX_ATTEMPTS = 1", CardLoginLogic.MAX_ATTEMPTS == 1);
        check("verified+unstopped+0 attempts may submit",
                CardLoginLogic.canAutoSubmit(true, false, 0));
        check("unverified never auto-submits",
                !CardLoginLogic.canAutoSubmit(false, false, 0));
        check("stopped never auto-submits",
                !CardLoginLogic.canAutoSubmit(true, true, 0));
        check("second submit for same credential blocked",
                !CardLoginLogic.canAutoSubmit(true, false, 1));
        check("unverified unstopped -> fill only",
                CardLoginLogic.shouldFillOnly(false, false));
        check("verified -> not fill only",
                !CardLoginLogic.shouldFillOnly(true, false));
        check("stopped unverified -> not even fill",
                !CardLoginLogic.shouldFillOnly(false, true));
        long t0 = 3_000_000L;
        check("canAttempt default: first ok",
                CardLoginLogic.canAttempt(0, 0, t0));
        check("canAttempt default: second capped even after interval",
                !CardLoginLogic.canAttempt(1, t0, t0 + 60000));
        check("waitMs default cap = -1 after 1",
                CardLoginLogic.waitMs(1, t0, t0 + 60000) == -1L);

        // ---- 6s observation window ----
        check("observe window = 6000", CardLoginLogic.SUBMIT_OBSERVE_MS == 6000L);
        check("still login at 5.9s not yet failure",
                !CardLoginLogic.submitFailedStillOnLogin(t0, t0 + 5900, true));
        check("still login at 6s = failure",
                CardLoginLogic.submitFailedStillOnLogin(t0, t0 + 6000, true));
        check("still login at 60s = failure",
                CardLoginLogic.submitFailedStillOnLogin(t0, t0 + 60000, true));
        check("left login page = not failure",
                !CardLoginLogic.submitFailedStillOnLogin(t0, t0 + 60000, false));
        check("no submit ts = not failure",
                !CardLoginLogic.submitFailedStillOnLogin(0, t0 + 60000, true));

        // ---- length readback gate ----
        check("lengths exact ok", CardLoginLogic.lengthsOk(11, 8, 11, 8));
        check("empty password blocked", !CardLoginLogic.lengthsOk(11, 0, 11, 8));
        check("short password blocked", !CardLoginLogic.lengthsOk(11, 7, 11, 8));
        check("long password blocked", !CardLoginLogic.lengthsOk(11, 9, 11, 8));
        check("empty account blocked", !CardLoginLogic.lengthsOk(0, 8, 11, 8));
        check("missing readback blocked", !CardLoginLogic.lengthsOk(-1, -1, 11, 8));
        check("zero expected blocked", !CardLoginLogic.lengthsOk(0, 0, 0, 0));

        // ---- fill JS: length readback + per-char typing, no values out ----
        String js = CardLoginLogic.buildFillJs("2023123489", "secret#1", true);
        check("js returns accLen/pwdLen",
                js.contains("accLen:accLen") && js.contains("pwdLen:pwdLen"));
        check("js returns expected lengths",
                js.contains("expAccLen:acc.length")
                        && js.contains("expPwdLen:pwd.length"));
        check("js length gate before click",
                js.indexOf("pwdLen===pwd.length") >= 0
                        && js.indexOf("pwdLen===pwd.length")
                                < js.indexOf("tryClick(document"));
        check("js per-char insertText fallback",
                js.contains("v.charAt(ci)") && js.contains("insertText"));
        check("js never returns credential values",
                !js.contains("acc:acc") && !js.contains("pwd:pwd")
                        && !js.contains("value:accEl.value"));
        String jsFillOnly = CardLoginLogic.buildFillJs("a", "b", false);
        check("fill-only js submit=false + filled-manual reason",
                jsFillOnly.contains("var submit=false;")
                        && jsFillOnly.contains("filled-manual"));

        System.out.println("TestV20: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
