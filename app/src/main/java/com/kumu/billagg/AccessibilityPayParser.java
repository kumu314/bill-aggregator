package com.kumu.billagg;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure-Java (no Android deps) parser for the v9 accessibility prototype:
 * read the WeChat/Alipay payment-success page text nodes and extract
 * amount + merchant/payer, which the payment notification never carries
 * (it only says 已支付¥X), so notification-only recording can only leave
 * a 待填收款方 placeholder.
 *
 * Privacy gates live here so they are JVM-testable:
 *  - a page is only a payment page with a STRONG success signal
 *    （支付成功/付款成功/已支付/收款成功/转账成功/红包已存入/退款成功…)
 *    AND an amount; chat pages mentioning money are NOT_PAYMENT and the
 *    caller must not store their text;
 *  - a password page （请输入支付密码/输入密码/指纹验证…) is never parsed,
 *    even if it also contains success wording;
 *  - signal + amount but no merchant -> NO_MERCHANT: the caller logs a
 *    diagnostic and records NOTHING (never invent a payee).
 *
 * Merchant heuristics, in order: explicit label patterns
 * （收款方：X / 商户：X / 付款给X / 向X付款 / 对方：X / 来自X的转账…),
 * a label node followed by its value node （收款方 | 第二餐厅）, then the
 * nearest plausible text node to the amount node. Buttons, boilerplate
 * （完成/返回/查看详情/支付方式/零钱/余额/银行名/交易单号/时间…), pure
 * amounts/dates and long sentences are rejected as merchant candidates.
 *
 * Not yet calibrated on a real success page: WeChat may shield its
 * payment pages from accessibility (few/zero text nodes), which the
 * diagnostic log is designed to reveal. Rules here are synthetic.
 */
public class AccessibilityPayParser {

    public static final String PKG_WECHAT = "com.tencent.mm";
    public static final String PKG_ALIPAY = "com.eg.android.AlipayGphone";
    public static final String SRC_WECHAT = "微信";
    public static final String SRC_ALIPAY = "支付宝";
    public static final String DIR_OUT = "支出";
    public static final String DIR_IN = "收入";

    /** Same page re-firing window events must only be processed once. */
    public static final long DEBOUNCE_MS = 60L * 1000L;

    public enum Outcome { NOT_PAYMENT, PASSWORD_PAGE, NO_AMOUNT, NO_MERCHANT, OK }

    public static class Result {
        public Outcome outcome = Outcome.NOT_PAYMENT;
        public String source;      // 微信 / 支付宝 (null for other packages)
        public String direction;   // 支出 / 收入
        public long amountCents;   // 0 when no amount found
        public String merchant;    // null unless outcome == OK
        public String signal;      // the strong signal that matched, if any
    }

    // Password-entry pages: never parse, never store raw text.
    private static final String[] PASSWORD_SIGNALS = {
            "请输入支付密码", "输入支付密码", "请输入密码", "输入密码",
            "指纹验证", "验证指纹", "面容验证", "面部识别验证", "支付密码"
    };

    // Strong completed-transaction signals. Order matters only for which
    // signal is reported; direction is decided separately below.
    private static final String[] PAY_SIGNALS = {
            "支付成功", "付款成功", "成功支付", "成功付款", "已支付", "已付款",
            "收款成功", "已收款", "收款到账", "转账成功", "红包已存入",
            "已存入零钱", "退款成功", "退款到账", "到账成功"
    };

    private static final String[] INCOME_SIGNALS = {
            "收款成功", "已收款", "收款到账", "红包已存入", "已存入零钱",
            "退款成功", "退款到账", "收到转账", "收到红包", "向你转账", "向你付款"
    };

    public static String sourceForPackage(String pkg) {
        if (PKG_WECHAT.equals(pkg)) return SRC_WECHAT;
        if (PKG_ALIPAY.equals(pkg)) return SRC_ALIPAY;
        return null;
    }

    public static boolean isPasswordPage(List<String> texts) {
        if (texts == null) return false;
        for (String t : texts) {
            if (t == null) continue;
            for (String s : PASSWORD_SIGNALS) if (t.contains(s)) return true;
        }
        return false;
    }

    /** The first strong pay signal found, or null. */
    public static String paySignal(List<String> texts) {
        if (texts == null) return null;
        for (String t : texts) {
            if (t == null) continue;
            for (String s : PAY_SIGNALS) if (t.contains(s)) return s;
        }
        return null;
    }

    public static boolean hasPaySignal(List<String> texts) {
        return paySignal(texts) != null;
    }

    // ---------------- amount extraction ----------------

    // ¥12.00 / ￥1,234.5 / -¥12.00
    private static final Pattern AMT_YEN =
            Pattern.compile("[¥￥]\\s*(\\d{1,3}(?:,\\d{3})+|\\d+)(?:\\.(\\d{1,2}))?");
    // 12.00元
    private static final Pattern AMT_YUAN =
            Pattern.compile("(\\d{1,3}(?:,\\d{3})+|\\d+)\\.(\\d{2})\\s*元");
    private static final Pattern AMT_ONLY =
            Pattern.compile("^[+-]?\\s*[¥￥]?\\s*\\d+(?:,\\d{3})*(?:\\.\\d{1,2})?\\s*元?$");

    // Amounts in these contexts are not the transaction amount
    // (discount shown on the success page, remaining balance, …).
    private static final String[] AMOUNT_EXCLUDE_CTX = {
            "优惠", "立减", "抵扣", "红包抵", "余额", "剩余", "可用", "积分", "手续费"
    };

    private static class AmountHit {
        long cents;
        int index;   // text-node index
        int score;
    }

    private static long toCents(String intPart, String fracPart) {
        try {
            long yuan = Long.parseLong(intPart.replace(",", ""));
            long fen = 0;
            if (fracPart != null && !fracPart.isEmpty()) {
                fen = Long.parseLong(fracPart);
                if (fracPart.length() == 1) fen *= 10;
            }
            return yuan * 100 + fen;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static AmountHit findAmount(List<String> texts) {
        AmountHit best = null;
        for (int i = 0; i < texts.size(); i++) {
            String t = texts.get(i);
            boolean excludedCtx = false;
            for (String ctx : AMOUNT_EXCLUDE_CTX) if (t.contains(ctx)) excludedCtx = true;
            if (excludedCtx) continue;
            Matcher m = AMT_YEN.matcher(t);
            boolean yen = m.find();
            if (!yen) {
                m = AMT_YUAN.matcher(t);
                if (!m.find()) continue;
            }
            long cents = toCents(m.group(1), m.group(2));
            if (cents <= 0) continue;
            int score = yen ? 2 : 1;
            if (AMT_ONLY.matcher(t.trim()).matches()) score += 3; // standalone amount node
            if (best == null || score > best.score) {
                best = new AmountHit();
                best.cents = cents;
                best.index = i;
                best.score = score;
            }
        }
        return best;
    }

    // ---------------- merchant extraction ----------------

    private static final Pattern[] MERCHANT_PATTERNS = {
            Pattern.compile("(?:收款方|商户名称|商户|收款人|付款方|对方账户|对方)\\s*[:：]\\s*(.+)"),
            Pattern.compile("(?:付款给|转账给|转给)\\s*(.+)"),
            Pattern.compile("向\\s*(.+?)\\s*(?:付款|支付|转账)"),
            Pattern.compile("(?:来自|收到)\\s*(.+?)\\s*的(?:转账|红包)"),
            Pattern.compile("(.+?)\\s*向你(?:转账|付款)"),
    };

    private static final String[] LABEL_ONLY = {
            "收款方", "商户", "商户名称", "收款人", "付款方", "对方", "对方账户"
    };

    // Exact boilerplate that is never a merchant.
    private static final String[] REJECT_EXACT = {
            "完成", "返回", "查看详情", "查看账单", "账单详情", "支付成功", "付款成功",
            "成功支付", "成功付款", "已支付", "已付款", "收款成功", "转账成功",
            "支付方式", "付款方式", "支付渠道", "零钱", "余额", "余额宝", "零钱通",
            "银行卡", "信用卡", "储蓄卡", "微信支付", "支付宝", "微信", "扫码支付",
            "二维码支付", "付款码", "免密支付", "自动扣款", "交易单号", "订单号",
            "支付时间", "交易时间", "创建时间", "备注", "添加备注", "商品", "商品说明",
            "确定", "取消", "关闭", "继续", "再来一笔", "红包", "转账", "收款", "付款",
            "优惠", "立减", "交易详情", "账单", "详情", "全部账单", "支付", "成功"
    };

    // Substrings that disqualify a candidate.
    private static final String[] REJECT_CONTAINS = {
            "银行", "单号", "支付成功", "付款成功", "支付方式", "付款方式",
            "查看", "详情", "备注", "优惠", "立减", "抵扣", "余额", "零钱",
            "交易时间", "支付时间", "创建时间", "订单", "手续费", "积分",
            "密码", "验证", "指纹", "免密", "自动扣款", "http", "www."
    };

    private static final Pattern DATE_TIME = Pattern.compile(
            "\\d{4}[-/]\\d{1,2}[-/]\\d{1,2}|\\d{1,2}月\\d{1,2}日|\\d{1,2}:\\d{2}");
    private static final Pattern LONG_DIGITS = Pattern.compile("\\d{6,}");

    /** Clean a raw merchant candidate; returns null if implausible. */
    static String cleanMerchant(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        // strip a trailing amount ("第二餐厅 ¥12.00" / "第二餐厅 12.00元")
        s = s.replaceAll("\\s*[+-]?\\s*[¥￥]\\s*[\\d,]+(?:\\.\\d{1,2})?\\s*$", "").trim();
        s = s.replaceAll("\\s*[\\d,]+\\.\\d{2}\\s*元\\s*$", "").trim();
        // strip trailing punctuation / success wording
        s = s.replaceAll("[。！!，,；;：:、\\s]+$", "").trim();
        for (String sig : PAY_SIGNALS) {
            if (s.endsWith(sig)) s = s.substring(0, s.length() - sig.length()).trim();
        }
        if (s.isEmpty() || s.length() > 30) return null;
        // v35: window/chat chrome （服务通知/正在加载/群名） is never a
        // merchant — the 2026-12-21 false records carried exactly
        // those titles.
        if (DupGuardLogic.badMerchantTitle(s)) return null;
        if (AMT_ONLY.matcher(s).matches()) return null;          // pure amount
        if (s.matches("[\\d\\s.,:：/-]+")) return null;          // pure numbers/punct
        if (DATE_TIME.matcher(s).find()) return null;            // date/time line
        if (LONG_DIGITS.matcher(s).find()) return null;          // card/order numbers
        for (String r : REJECT_EXACT) if (r.equals(s)) return null;
        for (String r : REJECT_CONTAINS) if (s.contains(r)) return null;
        for (String sig : PAY_SIGNALS) if (s.contains(sig)) return null;
        // long sentence-like text is page boilerplate, not a merchant
        if (s.length() > 16 && (s.contains("。") || s.contains("，") || s.contains(","))) return null;
        return s;
    }

    private static String merchantFromPatterns(List<String> texts) {
        for (String t : texts) {
            for (Pattern p : MERCHANT_PATTERNS) {
                Matcher m = p.matcher(t);
                if (m.find()) {
                    String c = cleanMerchant(m.group(1));
                    if (c != null) return c;
                }
            }
        }
        // label node followed by value node: 收款方 | 第二餐厅一楼
        for (int i = 0; i + 1 < texts.size(); i++) {
            String t = texts.get(i).trim().replaceAll("[:：]\\s*$", "");
            for (String label : LABEL_ONLY) {
                if (label.equals(t)) {
                    String c = cleanMerchant(texts.get(i + 1));
                    if (c != null) return c;
                }
            }
        }
        return null;
    }

    private static String merchantNearAmount(List<String> texts, int amountIndex) {
        // Merchant usually sits just above the big amount; search outward,
        // preferring the node before the amount at each distance.
        for (int d = 1; d <= 3; d++) {
            int before = amountIndex - d;
            if (before >= 0) {
                String c = cleanMerchant(texts.get(before));
                if (c != null) return c;
            }
            int after = amountIndex + d;
            if (after < texts.size()) {
                String c = cleanMerchant(texts.get(after));
                if (c != null) return c;
            }
        }
        return null;
    }

    // ---------------- main parse ----------------

    /** Trim, drop empties, dedup preserving order, cap count/length. */
    public static List<String> cleanTexts(List<String> raw) {
        List<String> out = new ArrayList<>();
        if (raw == null) return out;
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        for (String t : raw) {
            if (t == null) continue;
            String s = t.trim();
            if (s.isEmpty()) continue;
            if (s.length() > 200) s = s.substring(0, 200);
            if (seen.add(s)) out.add(s);
            if (out.size() >= 200) break;
        }
        return out;
    }

    public static Result parse(List<String> rawTexts, String pkg) {
        Result r = new Result();
        r.source = sourceForPackage(pkg);
        List<String> texts = cleanTexts(rawTexts);
        if (r.source == null || texts.isEmpty()) {
            r.outcome = Outcome.NOT_PAYMENT;
            return r;
        }
        if (isPasswordPage(texts)) {
            r.outcome = Outcome.PASSWORD_PAGE;
            return r;
        }
        r.signal = paySignal(texts);
        if (r.signal == null) {
            r.outcome = Outcome.NOT_PAYMENT;
            return r;
        }
        AmountHit amt = findAmount(texts);
        if (amt == null) {
            r.outcome = Outcome.NO_AMOUNT;
            return r;
        }
        r.amountCents = amt.cents;
        r.direction = directionOf(texts, r.signal);
        // v35 strict page gate: a chat/group/official-account window
        // quoting a payment （已支付¥60.30 in a bubble, input bar on
        // screen) is not a payment-success page. Record nothing;
        // the caller logs a diagnostic only.
        if (DupGuardLogic.isChatLikePage(texts)) {
            r.outcome = Outcome.NO_MERCHANT;
            return r;
        }
        String merchant = merchantFromPatterns(texts);
        if (merchant == null) {
            // A merchant merely guessed from the node nearest the
            // amount is only trusted on a success-page-shaped window
            // (standalone signal title + success chrome). Explicit
            // label structure （收款方：X) above is trusted as-is.
            if (!DupGuardLogic.isSuccessPageShape(texts, r.signal)) {
                r.outcome = Outcome.NO_MERCHANT;
                return r;
            }
            merchant = merchantNearAmount(texts, amt.index);
        }
        if (merchant == null) {
            r.outcome = Outcome.NO_MERCHANT;
            return r;
        }
        r.merchant = merchant;
        r.outcome = Outcome.OK;
        return r;
    }

    private static String directionOf(List<String> texts, String signal) {
        String joined = String.join(" ", texts);
        for (String s : INCOME_SIGNALS) if (joined.contains(s)) return DIR_IN;
        // 转账成功 alone is ambiguous: 向X转账/转账给X is money out.
        return DIR_OUT;
    }

    // ---------------- debounce + category choice ----------------

    public static String debounceKey(String pkg, long amountCents, String merchant) {
        return (pkg == null ? "" : pkg) + "|" + amountCents + "|"
                + (merchant == null ? "" : merchant.trim());
    }

    /** True when this key was already processed within DEBOUNCE_MS. */
    public static boolean isDebounced(String lastKey, long lastTs, String key, long nowMs) {
        if (key == null || !key.equals(lastKey)) return false;
        long age = nowMs - lastTs;
        return age >= 0 && age < DEBOUNCE_MS;
    }

    /**
     * v35 cross-title debounce key: package + amount + direction,
     * deliberately WITHOUT the guessed merchant — the same payment
     * re-firing from another window carries another title and must
     * still debounce. Longer-window dedup lives in MergeLogic.
     */
    public static String amountDebounceKey(String pkg, long amountCents,
                                           String direction) {
        return (pkg == null ? "" : pkg) + "|" + amountCents + "|"
                + (direction == null ? "" : direction);
    }

    /**
     * Category for an accessibility-recognized entry: the user's own
     * history wins (the most recent category they used for this exact
     * merchant, including manual corrections), keyword inference second.
     */
    public static String chooseCategory(String merchant, boolean income, String historyCategory) {
        if (historyCategory != null && !historyCategory.trim().isEmpty()
                && !CategoryLogic.isGeneric(historyCategory)) {
            return historyCategory.trim();
        }
        return CategoryLogic.guess(merchant == null ? "" : merchant, income);
    }

    /** v14: history still wins; otherwise canteen merchants get a meal by time. */
    public static String chooseCategory(String merchant, boolean income,
                                        String historyCategory, long ts) {
        if (historyCategory != null && !historyCategory.trim().isEmpty()
                && !CategoryLogic.isGeneric(historyCategory)) {
            return historyCategory.trim();
        }
        return CategoryLogic.guessAt(merchant == null ? "" : merchant, income, ts);
    }
}
