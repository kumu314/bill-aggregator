package com.kumu.billagg;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure-Java (no Android deps) helpers for the meal-card WebView page (v4):
 * homepage detection, bill-list detection, and diagnostic redaction.
 * Synthetic fixtures only in tests — no real user data here.
 */
public class CardPageLogic {

    // Signed transaction amount as shown in the bill list, e.g. -12.00 / +100.00.
    // The homepage balance ("92.85元") is unsigned, so it does not match.
    private static final Pattern SIGNED_AMOUNT = Pattern.compile("[+-]\\s*\\d+\\.\\d{2}");
    private static final Pattern LONG_DIGITS = Pattern.compile("\\d{8,}");

    public static boolean hasTransactionAmounts(String innerText) {
        if (innerText == null) return false;
        return SIGNED_AMOUNT.matcher(innerText).find();
    }

    /**
     * True when the WebView is still on the meal-card homepage (not the bill list):
     * URL contains shouyeUser, OR the page shows 付款码 + 卡余额 with no
     * transaction amounts.
     */
    public static boolean isHomepage(String url, String innerText) {
        if (url != null && url.contains("shouyeUser")) return true;
        String t = innerText == null ? "" : innerText;
        return t.contains("付款码") && t.contains("卡余额") && !hasTransactionAmounts(t);
    }

    /**
     * True on the statistics page (separate SPA under /campus-card/, bottom
     * tabs 账单 | 统计； chart = 统计）. Its amounts are unsigned ￥X.XX
     * （排行榜 / monthly totals) — importing from here would create
     * wrong/duplicate entries, so grab/export must never run on it.
     */
    public static boolean isStatisticsPage(String url, String innerText) {
        if (url != null && url.contains("/campus-card/chart")) return true;
        String t = innerText == null ? "" : innerText;
        return t.contains("支出排行榜") || t.contains("每日支出");
    }

    /** True when grab/export must first navigate to the bill list page. */
    public static boolean isWrongPage(String url, String innerText) {
        return isHomepage(url, innerText) || isStatisticsPage(url, innerText);
    }

    /**
     * True when the bill list appears rendered: the 本月/支出 summary header,
     * or at least one signed transaction amount.
     */
    public static boolean hasBillList(String innerText) {
        String t = innerText == null ? "" : innerText;
        if (t.contains("本月") && (t.contains("支出") || t.contains("收入"))) return true;
        return hasTransactionAmounts(t);
    }

    /**
     * Mask long digit runs (8+ consecutive digits: student ID / card numbers)
     * as first2 + **** + last2. Amounts (92.85) and dates (2026-12-12) contain
     * decimal points/colons/hyphens, so they are untouched.
     */
    public static String redact(String s) {
        if (s == null) return "";
        Matcher m = LONG_DIGITS.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String d = m.group();
            String masked = d.substring(0, 2) + "****" + d.substring(d.length() - 2);
            m.appendReplacement(sb, Matcher.quoteReplacement(masked));
        }
        m.appendTail(sb);
        return sb.toString();
    }
}
