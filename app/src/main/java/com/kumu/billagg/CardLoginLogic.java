package com.kumu.billagg;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Pure-Java (no Android deps) logic for meal-card auto re-login (v10):
 * official-host gate, login-page detection, stop signals (wrong password /
 * captcha), attempt limiting, account masking, JS string escaping, and the
 * credential payload codec (cipher injected so JVM tests can use a fake;
 * production injects AndroidKeyStore AES/GCM via CardCredentialStore).
 *
 * Security invariants enforced here (v20 anti-lockout hardening):
 *  - credentials are only ever injected when the host is exactly the
 *    school's official host AND the page looks like its login page;
 *  - any error / lockout wording stops auto-submit immediately and the
 *    caller persists that stop across page entries and app restarts;
 *  - unverified credentials are filled only, never auto-submitted;
 *  - at most 1 auto submit per saved credential; if the login page is
 *    still showing 6s after that submit it is a failure and stops.
 */
public class CardLoginLogic {

    public static final String OFFICIAL_HOST = "yktwx2.huel.edu.cn";
    public static final String BILL_LIST_URL =
            "https://yktwx2.huel.edu.cn/campus-card/billing/list";

    public static final int MAX_ATTEMPTS = 1;
    public static final long SUBMIT_OBSERVE_MS = 6000L;
    public static final long MIN_INTERVAL_MS = 5000L;

    // v13: calibrated against the real login page (2026-12-18 screenshot).
    // The account/password signals live in input placeholders, which are
    // NOT part of innerText — v10-v12 only looked at innerText, so the
    // login page was never recognised and auto-fill silently never ran.
    public static final String ACCOUNT_PLACEHOLDER = "请输入工号/学号登录";
    public static final String PASSWORD_PLACEHOLDER = "请输入密码";

    /** Login-button label variants, exact 登录 first (preferred). */
    public static final String[] LOGIN_BUTTON_TEXTS = {
            "登录", "立即登录", "登入", "账号登录", "学号登录", "工号登录"
    };

    /** Strip all whitespace so 登 录 / 登　录 match 登录. */
    public static String normalizeButtonText(String s) {
        if (s == null) return "";
        return s.replaceAll("\\s+", "").replace("　", "").trim();
    }

    public static boolean isLoginButtonText(String s) {
        String t = normalizeButtonText(s);
        for (String v : LOGIN_BUTTON_TEXTS) {
            if (v.equals(t)) return true;
        }
        return false;
    }

    // ---------------- host gate ----------------

    /** Extract the host from a URL without java.net (keeps logic trivially testable). */
    public static String hostOf(String url) {
        if (url == null) return "";
        String u = url.trim();
        int scheme = u.indexOf("://");
        if (scheme < 0) return "";
        String rest = u.substring(scheme + 3);
        int end = rest.length();
        for (char c : new char[]{'/', '?', '#'}) {
            int i = rest.indexOf(c);
            if (i >= 0 && i < end) end = i;
        }
        String authority = rest.substring(0, end);
        int at = authority.lastIndexOf('@');
        if (at >= 0) authority = authority.substring(at + 1);
        int colon = authority.indexOf(':');
        if (colon >= 0) authority = authority.substring(0, colon);
        return authority.toLowerCase(java.util.Locale.US);
    }

    /** True only for https on exactly the official school host. */
    public static boolean isOfficialUrl(String url) {
        if (url == null) return false;
        String u = url.trim().toLowerCase(java.util.Locale.US);
        return u.startsWith("https://") && OFFICIAL_HOST.equals(hostOf(url));
    }

    // ---------------- login-page detection ----------------

    /**
     * True when visible text looks like the school login page: an account
     * signal （学号/工号/身份证/账号）, a password signal, and a 登录 action.
     * Homepage （付款码/卡余额）, bill list （本月/支出/收入 + signed amounts)
     * and statistics page （支出排行榜） must not match: they lack the
     * account+password pair. Note the homepage may contain 修改密码 — that
     * alone is not a password-field signal, so bare 密码 is only accepted
     * together with an account signal AND 登录， and 修改密码 is stripped
     * first so it cannot supply the password signal.
     */
    public static boolean isLoginPage(String innerText) {
        return isLoginPage(innerText, "", false);
    }

    /**
     * v13: login-page detection with the signals the real page actually
     * exposes. {@code placeholders} is every input's placeholder joined by
     * newlines (the real page: 请输入工号/学号登录 / 请输入密码） and
     * {@code hasPasswordInput} says a visible type=password input exists.
     * Account signal may come from text or placeholders; password signal
     * from text, placeholders, or the password input itself; the 登录
     * action from text or a button label variant. Bill list / statistics
     * pages still never match.
     */
    public static boolean isLoginPage(String innerText, String placeholders,
                                      boolean hasPasswordInput) {
        String t = (innerText == null ? "" : innerText).replace("修改密码", "");
        String ph = placeholders == null ? "" : placeholders;
        boolean account = t.contains("学号") || t.contains("工号")
                || t.contains("身份证") || t.contains("账号") || t.contains("帐号")
                || ph.contains("学号") || ph.contains("工号")
                || ph.contains("身份证") || ph.contains("账号") || ph.contains("帐号");
        boolean password = hasPasswordInput || t.contains("密码") || ph.contains("密码");
        boolean login = t.contains("登录") || normalizeButtonText(t).contains("登录");
        if (!(account && password && login)) return false;
        // A rendered bill list / statistics page is never a login page,
        // even if some stray text matched above.
        if (CardPageLogic.hasBillList(innerText)) return false;
        if (CardPageLogic.isStatisticsPage(null, innerText)) return false;
        return true;
    }

    /** True when the page shows we are already logged in (home or bill list). */
    public static boolean isLoggedInPage(String url, String innerText) {
        return isLoggedInPage(url, innerText, "", false);
    }

    public static boolean isLoggedInPage(String url, String innerText,
                                         String placeholders, boolean hasPasswordInput) {
        if (isLoginPage(innerText, placeholders, hasPasswordInput)) return false;
        return CardPageLogic.hasBillList(innerText)
                || CardPageLogic.isHomepage(url, innerText);
    }

    // ---------------- stop signals ----------------

    public enum StopReason { NONE, WRONG_PASSWORD, UNKNOWN_ACCOUNT, CAPTCHA, LOCKED, LOGIN_FAILED }

    private static boolean containsAny(String t, String... needles) {
        for (String n : needles) if (t.contains(n)) return true;
        return false;
    }

    /**
     * Signals that must stop auto-submit at once (v20: full coverage of
     * the wording seen on the real page, incl. the red banner
     * 「由于账号密码错误次数过多，禁止登录10分钟」 which v19 missed
     * entirely — it matched none of the old needles, so the app kept
     * resubmitting into a lockout). Lockout wording wins over generic
     * wrong-password wording; captcha is last (fill-only). Captcha is
     * special: the caller may fill account+password but must not submit.
     * Every non-captcha reason is a hard stop the caller must persist.
     */
    public static StopReason stopReason(String innerText) {
        if (innerText == null) return StopReason.NONE;
        String t = innerText;
        if (containsAny(t, "禁止登录", "错误次数过多", "尝试次数过多",
                "已被锁定", "账号锁定", "已锁定", "被锁定", "锁定账号",
                "分钟后再试", "分钟后重试", "请稍后再试", "操作过于频繁",
                "登录失败次数")) {
            return StopReason.LOCKED;
        }
        if (containsAny(t, "账号密码错误", "账号或密码不正确", "账号或密码错误",
                "用户名或密码错误", "用户名或密码不正确", "密码错误",
                "密码不正确", "密码有误", "密码不对", "密码输入错误")) {
            return StopReason.WRONG_PASSWORD;
        }
        if (containsAny(t, "账号不存在", "用户不存在", "学号不存在",
                "工号不存在", "账号错误", "学号错误", "工号错误")) {
            return StopReason.UNKNOWN_ACCOUNT;
        }
        if (containsAny(t, "登录失败", "登陆失败", "认证失败", "身份验证失败")) {
            return StopReason.LOGIN_FAILED;
        }
        if (hasCaptchaSignal(t)) return StopReason.CAPTCHA;
        return StopReason.NONE;
    }

    /** True for reasons that must persistently stop all auto-submit. */
    public static boolean isHardStop(StopReason r) {
        return r == StopReason.LOCKED || r == StopReason.WRONG_PASSWORD
                || r == StopReason.UNKNOWN_ACCOUNT || r == StopReason.LOGIN_FAILED;
    }

    /** Minutes named in a lockout banner （禁止登录10分钟）, or 0. */
    public static int lockWaitMinutes(String innerText) {
        if (innerText == null) return 0;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(\\d+)\\s*分钟").matcher(innerText);
        if (!m.find()) return 0;
        try {
            int v = Integer.parseInt(m.group(1));
            return (v > 0 && v <= 24 * 60) ? v : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public static boolean hasCaptchaSignal(String innerText) {
        if (innerText == null) return false;
        return innerText.contains("验证码") || innerText.contains("校验码")
                || innerText.contains("滑块") || innerText.contains("图形验证");
    }

    public static String stopMessage(StopReason r) {
        return stopMessage(r, 0);
    }

    public static String stopMessage(StopReason r, int waitMinutes) {
        switch (r) {
            case LOCKED:
                return "页面提示禁止登录/错误次数过多"
                        + (waitMinutes > 0 ? "，请先等约" + waitMinutes + "分钟解锁" : "")
                        + "。已停止自动重登，请核对密码后重新设置；解锁后先手动登录确认密码，再重新设置保存验证。";
            case WRONG_PASSWORD:
                return "页面提示账号或密码错误。已停止自动重登，请核对密码后重新设置。";
            case UNKNOWN_ACCOUNT:
                return "页面提示账号不存在/错误。已停止自动重登，请核对学号/工号后重新设置。";
            case LOGIN_FAILED:
                return "页面提示登录失败。已停止自动重登，请核对密码后重新设置。";
            case CAPTCHA:
                return "页面需要验证码：已只填充账号密码、没有提交，请手输验证码后点「登录」。";
            default:
                return "";
        }
    }

    // ---------------- v20 submit gating (pure, testable) ----------------

    /**
     * The one gate every auto submit must pass: credential verified by a
     * previous successful manual login, no persisted stop, and the single
     * attempt for this credential not yet spent.
     */
    public static boolean canAutoSubmit(boolean verified, boolean stopped,
                                        int attemptsSoFar) {
        return verified && !stopped && attemptsSoFar < MAX_ATTEMPTS;
    }

    /** Unverified credentials may be filled, never auto-submitted. */
    public static boolean shouldFillOnly(boolean verified, boolean stopped) {
        return !verified && !stopped;
    }

    /**
     * Pre-submit length readback: both boxes must hold exactly the saved
     * lengths (and be non-empty). Lengths only — values never leave JS.
     */
    public static boolean lengthsOk(int accLen, int pwdLen,
                                    int expectedAccLen, int expectedPwdLen) {
        return expectedAccLen > 0 && expectedPwdLen > 0
                && accLen == expectedAccLen && pwdLen == expectedPwdLen;
    }

    /**
     * After the single submit, still sitting on the login page once the
     * observation window has passed = failure, whatever the page says
     * (or does not say). Caller persists the stop; no second submit.
     */
    public static boolean submitFailedStillOnLogin(long submittedTs, long nowTs,
                                                   boolean stillLoginPage) {
        return stillLoginPage && submittedTs > 0
                && nowTs - submittedTs >= SUBMIT_OBSERVE_MS;
    }

    /** Map a hard stop reason to the bottom-bar state. */
    public static AutoState stateForStop(StopReason r) {
        if (r == StopReason.LOCKED) return AutoState.LOCKED;
        if (r == StopReason.CAPTCHA) return AutoState.CAPTCHA;
        return AutoState.WRONG_PASSWORD;
    }

    // ---------------- attempt limiting ----------------

    /**
     * Whether another auto attempt may run now: under the per-entry cap and
     * at least MIN_INTERVAL_MS since the previous attempt.
     */
    public static boolean canAttempt(int attemptsSoFar, long lastAttemptTs, long nowTs) {
        return canAttempt(attemptsSoFar, lastAttemptTs, nowTs, MAX_ATTEMPTS);
    }

    /**
     * Same, with an explicit per-entry budget. The manual 立即重登 button
     * uses a budget of 1: one deliberate retry, still interval-limited,
     * so tapping it after a wrong-password stop cannot burn several
     * attempts toward a lockout.
     */
    public static boolean canAttempt(int attemptsSoFar, long lastAttemptTs, long nowTs,
                                     int maxAttempts) {
        if (attemptsSoFar >= maxAttempts) return false;
        if (attemptsSoFar <= 0 || lastAttemptTs <= 0) return true;
        return nowTs - lastAttemptTs >= MIN_INTERVAL_MS;
    }

    /** Milliseconds to wait before the next attempt is allowed (0 = now, -1 = cap hit). */
    public static long waitMs(int attemptsSoFar, long lastAttemptTs, long nowTs) {
        return waitMs(attemptsSoFar, lastAttemptTs, nowTs, MAX_ATTEMPTS);
    }

    public static long waitMs(int attemptsSoFar, long lastAttemptTs, long nowTs,
                              int maxAttempts) {
        if (attemptsSoFar >= maxAttempts) return -1;
        if (attemptsSoFar <= 0 || lastAttemptTs <= 0) return 0;
        long w = MIN_INTERVAL_MS - (nowTs - lastAttemptTs);
        return Math.max(0, w);
    }

    // ---------------- v13 poll schedule + status state machine ----------------

    /**
     * Chained poll delays after a trigger (page finished / entering the
     * card page / saving credentials / 立即重登）: checks land at about
     * 0.5s, 1s, 2s and 4s, covering SPA login forms that render after
     * onPageFinished. nextPollDelayMs(i) is the delay before poll i
     * (0-based), or -1 when the schedule is exhausted.
     */
    public static final long[] POLL_DELAYS_MS = {500L, 500L, 1000L, 2000L};

    public static long nextPollDelayMs(int pollIndex) {
        if (pollIndex < 0 || pollIndex >= POLL_DELAYS_MS.length) return -1;
        return POLL_DELAYS_MS[pollIndex];
    }

    /** Diagnosable auto re-login state shown in the bottom bar. */
    public enum AutoState {
        NOT_SET,        // no credentials saved
        WAITING,        // waiting for the login page / form to render
        FILLING,        // filled and submitted, waiting for the result
        SUCCESS,        // logged in (session valid)
        NO_INPUT,       // login form inputs not found / value did not stick
        NO_BUTTON,      // filled but no login button found
        WRONG_PASSWORD, // stopped: wrong password / unknown account / locked
        CAPTCHA,        // filled only, user must type the captcha
        CAP_REACHED,    // stopped: attempt budget exhausted
        DECRYPT_FAILED, // stored credentials could not be decrypted
        UNVERIFIED,     // v20: saved but not yet manually verified, fill-only
        LOCKED,         // v20: page says 禁止登录/错误次数过多, persisted stop
        FILL_FAILED     // v20: password/account did not land in the form
    }

    /** Short status line for the bottom bar; never contains credentials. */
    public static String statusText(AutoState s) {
        if (s == null) return "";
        switch (s) {
            case NOT_SET: return "未设置 · 设置后过期自动重登";
            case WAITING: return "等待登录页…";
            case FILLING: return "已填充，提交中…";
            case SUCCESS: return "登录成功，会话有效";
            case NO_INPUT: return "找不到输入框，已停止自动登录";
            case NO_BUTTON: return "已填充，没找到登录按钮，请手动点登录";
            case WRONG_PASSWORD: return "密码错误已停止，避免锁号";
            case CAPTCHA: return "有验证码请手输，已只填充未提交";
            case CAP_REACHED: return "已停止自动尝试，避免锁号";
            case DECRYPT_FAILED: return "已存凭据无法解密，请重新设置";
            case UNVERIFIED: return "未验证：只填充不自动提交";
            case LOCKED: return "已被禁止登录，已停止自动重登";
            case FILL_FAILED: return "密码未填入，已停止提交";
            default: return "";
        }
    }

    // ---------------- account masking ----------------

    /** Mask an account for display: only the last 2 characters show. */
    public static String maskAccount(String account) {
        if (account == null) return "";
        String a = account.trim();
        if (a.isEmpty()) return "";
        if (a.length() <= 2) return "****";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < a.length() - 2; i++) sb.append('*');
        sb.append(a.substring(a.length() - 2));
        return sb.toString();
    }

    // ---------------- JS escaping / fill script ----------------

    /**
     * JSON-escape a string for safe embedding in injected JS. Escapes quote,
     * backslash, control chars (incl. newline), and </script>-style breakouts
     * via < and > unicode escapes. Returns the full quoted literal.
     */
    public static String jsonString(String s) {
        if (s == null) s = "";
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                case '\b': sb.append("\\b"); break;
                case '\f': sb.append("\\f"); break;
                case '<': sb.append("\\u003c"); break;
                case '>': sb.append("\\u003e"); break;
                case '&': sb.append("\\u0026"); break;
                case '\'': sb.append("\\u0027"); break;
                default:
                    if (c < 0x20 || c == 0x2028 || c == 0x2029) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        sb.append('"');
        return sb.toString();
    }

    /**
     * Build the fill (and optionally submit) script (v13, calibrated to
     * the real login page). Input selection, in priority order:
     *   1. exact placeholder match （请输入工号/学号登录 / 请输入密码）;
     *   2. type=password for the password box, placeholder/name/id hints
     *      （学号/工号/账号/身份证/user/account) for the account box;
     *   3. first remaining visible text-like input for the account box.
     * The captcha box is never chosen. Values are set via the native
     * setter + input/change events (Vue/React compatible), then VERIFIED
     * non-empty/equal before any click; if a framework swallowed the
     * value, a focus + execCommand('insertText') fallback runs and the
     * value is verified again. Only then is the login button clicked:
     * exact 登录 first, then LOGIN_BUTTON_TEXTS variants (whitespace
     * normalised, so 登 录 matches), preferring real button-like
     * elements over div/span. Visibility uses rect + computed style
     * (offsetParent is null for fixed-position forms and must not
     * disqualify them).
     * Returns JSON {filled, submitted, reason, accOk, pwdOk, accLen,
     * pwdLen, expAccLen, expPwdLen} — booleans and lengths only, never
     * the credential values. v20: the length readback is a hard gate;
     * a box whose length differs from the saved length is never clicked. Credentials enter only as
     * jsonString-escaped literals; the script itself must never be logged.
     */
    public static String buildFillJs(String account, String password, boolean submit) {
        StringBuilder btns = new StringBuilder("[");
        for (int i = 0; i < LOGIN_BUTTON_TEXTS.length; i++) {
            if (i > 0) btns.append(',');
            btns.append(jsonString(LOGIN_BUTTON_TEXTS[i]));
        }
        btns.append(']');
        return "(function(){"
                + "var acc=" + jsonString(account) + ";"
                + "var pwd=" + jsonString(password) + ";"
                + "var submit=" + (submit ? "true" : "false") + ";"
                + "var btnTexts=" + btns + ";"
                + "function vis(e){if(!e)return false;var r=e.getBoundingClientRect();"
                + "if(r.width<=0||r.height<=0)return false;"
                + "try{var cs=window.getComputedStyle(e);"
                + "if(cs.display==='none'||cs.visibility==='hidden')return false;}catch(err){}"
                + "return true;}"
                + "function hint(e){return ((e.placeholder||'')+' '+(e.name||'')+' '+(e.id||'')+' '+(e.getAttribute('aria-label')||'')).toLowerCase();}"
                + "function isCap(e){var h=hint(e);return h.indexOf('验证码')>=0||h.indexOf('校验码')>=0||h.indexOf('captcha')>=0;}"
                + "function textLike(e){var t=(e.type||'text').toLowerCase();"
                + "return t==='text'||t==='tel'||t==='number'||t==='email'||t==='';}"
                + "var inputs=[].slice.call(document.querySelectorAll('input'));"
                + "var pwdEl=null,accEl=null,capEl=null;"
                // 1) exact placeholder match (real page) wins over everything
                + "for(var i=0;i<inputs.length;i++){var e=inputs[i];if(!vis(e))continue;"
                + "var ph=(e.placeholder||'').trim();"
                + "if(ph===" + jsonString(ACCOUNT_PLACEHOLDER) + "&&!accEl)accEl=e;"
                + "else if(ph===" + jsonString(PASSWORD_PLACEHOLDER) + "&&!pwdEl)pwdEl=e;"
                + "else if(isCap(e)&&!capEl)capEl=e;}"
                // 2) type / hint fallbacks
                + "if(!pwdEl){for(var i2=0;i2<inputs.length;i2++){var e2=inputs[i2];"
                + "if(vis(e2)&&e2!==accEl&&e2.type==='password'){pwdEl=e2;break;}}}"
                + "if(!capEl){for(var i3=0;i3<inputs.length;i3++){var e3=inputs[i3];"
                + "if(vis(e3)&&e3!==accEl&&e3!==pwdEl&&isCap(e3)){capEl=e3;break;}}}"
                + "var accHints=['学号','工号','身份证','账号','帐号','user','account','username','login'];"
                + "if(!accEl){for(var j=0;j<inputs.length;j++){var a=inputs[j];"
                + "if(!vis(a)||a===pwdEl||a===capEl||!textLike(a))continue;"
                + "var ah=hint(a);var hit=false;"
                + "for(var k=0;k<accHints.length;k++){if(ah.indexOf(accHints[k])>=0){hit=true;break;}}"
                + "if(hit){accEl=a;break;}}}"
                + "if(!accEl){for(var m=0;m<inputs.length;m++){var b=inputs[m];"
                + "if(vis(b)&&b!==pwdEl&&b!==capEl&&textLike(b)){accEl=b;break;}}}"
                + "if(!pwdEl||!accEl)return JSON.stringify({filled:false,submitted:false,accOk:false,pwdOk:false,"
                + "accLen:accEl?(accEl.value||'').length:0,pwdLen:pwdEl?(pwdEl.value||'').length:0,"
                + "expAccLen:acc.length,expPwdLen:pwd.length,"
                + "reason:!pwdEl?'no-password-input':'no-account-input'});"
                + "function setVal(e,v){try{var d=Object.getOwnPropertyDescriptor("
                + "window.HTMLInputElement.prototype,'value');"
                + "if(d&&d.set)d.set.call(e,v);else e.value=v;}catch(err){e.value=v;}"
                + "e.dispatchEvent(new Event('input',{bubbles:true}));"
                + "e.dispatchEvent(new Event('change',{bubbles:true}));"
                + "try{e.dispatchEvent(new KeyboardEvent('keyup',{bubbles:true}));}catch(err2){}}"
                + "function typeVal(e,v){try{e.focus();"
                + "try{document.execCommand('selectAll',false,null);}catch(err){}"
                + "try{document.execCommand('delete',false,null);}catch(err1){}"
                + "var ok=true;"
                + "for(var ci=0;ci<v.length;ci++){"
                + "if(!document.execCommand('insertText',false,v.charAt(ci))){ok=false;break;}"
                + "e.dispatchEvent(new Event('input',{bubbles:true}));}"
                + "e.dispatchEvent(new Event('change',{bubbles:true}));"
                + "if(ok&&e.value===v)return;}catch(err2){}"
                + "setVal(e,v);}"
                + "setVal(accEl,acc);setVal(pwdEl,pwd);"
                + "if(accEl.value!==acc)typeVal(accEl,acc);"
                + "if(pwdEl.value!==pwd)typeVal(pwdEl,pwd);"
                + "var accLen=(accEl.value||'').length;"
                + "var pwdLen=(pwdEl.value||'').length;"
                + "var accOk=accEl.value===acc&&accLen===acc.length&&acc.length>0;"
                + "var pwdOk=pwdEl.value===pwd&&pwdLen===pwd.length&&pwd.length>0;"
                + "if(!accOk||!pwdOk)return JSON.stringify({filled:false,submitted:false,"
                + "accOk:accOk,pwdOk:pwdOk,accLen:accLen,pwdLen:pwdLen,"
                + "expAccLen:acc.length,expPwdLen:pwd.length,reason:'value-not-stuck'});"
                + "if(!submit)return JSON.stringify({filled:true,submitted:false,"
                + "accOk:true,pwdOk:true,accLen:accLen,pwdLen:pwdLen,"
                + "expAccLen:acc.length,expPwdLen:pwd.length,reason:'filled-manual'});"
                + "function norm(s){return (s||'').replace(/\\s+/g,'').replace(/　/g,'');}"
                + "function btnText(el){return norm(((el.innerText||el.value||'')+'').trim());}"
                + "function tryClick(els){"
                // exact 登录 first, then variants
                + "for(var pass=0;pass<2;pass++){"
                + "for(var n=0;n<els.length;n++){var el=els[n];"
                + "if(!vis(el)||el.disabled)continue;"
                + "var tx=btnText(el);"
                + "var hit=pass===0?(tx==='登录'):(btnTexts.indexOf(tx)>=0);"
                + "if(hit){try{el.click();}catch(err3){}"
                + "return true;}}}"
                + "return false;}"
                + "var clicked=tryClick(document.querySelectorAll('button,a,[role=button],input[type=submit]'))"
                + "||tryClick(document.querySelectorAll('div,span'));"
                + "if(clicked)return JSON.stringify({filled:true,submitted:true,"
                + "accOk:true,pwdOk:true,accLen:accLen,pwdLen:pwdLen,"
                + "expAccLen:acc.length,expPwdLen:pwd.length,reason:'clicked'});"
                + "return JSON.stringify({filled:true,submitted:false,"
                + "accOk:true,pwdOk:true,accLen:accLen,pwdLen:pwdLen,"
                + "expAccLen:acc.length,expPwdLen:pwd.length,reason:'no-login-button'});"
                + "})()";
    }

    // ---------------- credential payload codec ----------------

    /** Cipher abstraction: production = AndroidKeyStore AES/GCM, tests = fake. */
    public interface CipherBox {
        byte[] encrypt(byte[] plain) throws Exception;
        byte[] decrypt(byte[] cipher) throws Exception;
    }

    /**
     * Encode account+password into a Base64 ciphertext string.
     * Payload = 4-byte big-endian account length + account UTF-8 + password
     * UTF-8, so either field may contain any characters incl. newlines.
     */
    public static String encodeCredentials(CipherBox box, String account, String password)
            throws Exception {
        byte[] a = (account == null ? "" : account).getBytes(StandardCharsets.UTF_8);
        byte[] p = (password == null ? "" : password).getBytes(StandardCharsets.UTF_8);
        byte[] plain = new byte[4 + a.length + p.length];
        plain[0] = (byte) (a.length >>> 24);
        plain[1] = (byte) (a.length >>> 16);
        plain[2] = (byte) (a.length >>> 8);
        plain[3] = (byte) a.length;
        System.arraycopy(a, 0, plain, 4, a.length);
        System.arraycopy(p, 0, plain, 4 + a.length, p.length);
        byte[] cipher = box.encrypt(plain);
        java.util.Arrays.fill(plain, (byte) 0);
        return Base64.getEncoder().encodeToString(cipher);
    }

    /** Decode back to {account, password}; throws on any corruption. */
    public static String[] decodeCredentials(CipherBox box, String encoded) throws Exception {
        byte[] cipher = Base64.getDecoder().decode(encoded);
        byte[] plain = box.decrypt(cipher);
        if (plain == null || plain.length < 4) throw new IllegalStateException("bad payload");
        int aLen = ((plain[0] & 0xFF) << 24) | ((plain[1] & 0xFF) << 16)
                | ((plain[2] & 0xFF) << 8) | (plain[3] & 0xFF);
        if (aLen < 0 || 4 + aLen > plain.length) throw new IllegalStateException("bad payload");
        String account = new String(plain, 4, aLen, StandardCharsets.UTF_8);
        String password = new String(plain, 4 + aLen, plain.length - 4 - aLen,
                StandardCharsets.UTF_8);
        java.util.Arrays.fill(plain, (byte) 0);
        return new String[]{account, password};
    }
}
