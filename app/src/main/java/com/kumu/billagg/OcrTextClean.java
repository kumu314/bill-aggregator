package com.kumu.billagg;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure-Java post-processing for on-device OCR output (v33).
 *
 * OCR of bill screenshots makes predictable mistakes: full-width
 * digits, a long dash read as the minus sign, "O" for "0" inside an
 * amount, spaces inside "12 . 00", a full-width colon in the time.
 * This class fixes only those mechanical issues, and only inside
 * digit-ish contexts, so merchant names are never rewritten by
 * guessing. Anything it cannot fix stays as-is for the preview page
 * to flag yellow (信：不编造字段）.
 */
public class OcrTextClean {

    private static final Pattern AMOUNT_LIKE = Pattern.compile(
            "([+\\-−–—]?\\s*[¥￥Y]?\\s*[0-9OoIl|][0-9OoIl|,.\\s]*[0-9OoIl|])");
    private static final Pattern SPACED_DECIMAL = Pattern.compile(
            "(\\d)\\s*\\.\\s*(\\d)");
    private static final Pattern COMMA_DECIMAL = Pattern.compile(
            "(\\d),(\\d{2})(?!\\d)");
    private static final Pattern SPACED_TIME = Pattern.compile(
            "(\\d{1,2})\\s*[:：]\\s*(\\d{2})");
    private static final Pattern SPACED_DATE = Pattern.compile(
            "(\\d{1,2})\\s*月\\s*(\\d{1,2})\\s*日");
    private static final Pattern SPACED_YM = Pattern.compile(
            "(\\d{4})\\s*年\\s*(\\d{1,2})\\s*月");

    /** Clean one OCR line. */
    public static String cleanLine(String s) {
        if (s == null) return "";
        String t = toHalfWidth(s);
        t = t.replace('−', '-').replace('–', '-').replace('—', '-')
             .replace('￥', '¥').replace('﹩', '¥')
             .replace('：', ':').replace('，', ',').replace('．', '.')
             .replace('＋', '+').replace('－', '-');
        // Drop icon-font / private-use / replacement glyphs OCR invents
        // for the little category icons in bill lists.
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c >= 0xE000 && c <= 0xF8FF) continue;
            if (c == 0xFFFD) continue;
            sb.append(c);
        }
        t = sb.toString();
        t = fixAmountTokens(t);
        t = SPACED_DECIMAL.matcher(t).replaceAll("$1.$2");
        t = COMMA_DECIMAL.matcher(t).replaceAll("$1.$2");
        t = SPACED_TIME.matcher(t).replaceAll("$1:$2");
        t = SPACED_DATE.matcher(t).replaceAll("$1月$2日");
        t = SPACED_YM.matcher(t).replaceAll("$1年$2月");
        t = t.replaceAll("\\s+", " ").trim();
        return t;
    }

    /**
     * Inside amount-looking tokens only: O/o -> 0, l/I/| -> 1, and a
     * leading Y before digits is the yen sign OCR misread. Merchant
     * text outside such tokens is untouched.
     */
    static String fixAmountTokens(String t) {
        Matcher m = AMOUNT_LIKE.matcher(t);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            String tok = m.group(1);
            // Only treat as amount if it contains a decimal point or a
            // sign/yen marker; bare digit strings may be dates/counts.
            boolean amountish = tok.contains(".") || tok.contains("¥")
                    || tok.trim().startsWith("-") || tok.trim().startsWith("+");
            String fixed = tok;
            if (amountish) {
                fixed = fixed.replace('O', '0').replace('o', '0')
                        .replace('l', '1').replace('I', '1').replace('|', '1');
                fixed = fixed.replaceFirst("Y(?=\\s*\\d)", "¥");
                fixed = fixed.replaceAll("\\s+", "");
            }
            m.appendReplacement(out, Matcher.quoteReplacement(fixed));
        }
        m.appendTail(out);
        return out.toString();
    }

    static String toHalfWidth(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '０' && c <= '９') sb.append((char) ('0' + (c - '０')));
            else if (c == '　') sb.append(' ');
            else sb.append(c);
        }
        return sb.toString();
    }

    /** A line worth keeping: has CJK or a digit, not mostly symbols. */
    public static boolean keepLine(String s) {
        if (s == null) return false;
        String t = s.trim();
        if (t.isEmpty()) return false;
        int meaningful = 0;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if ((c >= 0x4E00 && c <= 0x9FFF) || Character.isDigit(c)
                    || Character.isLetter(c)) meaningful++;
        }
        return meaningful >= 2 && meaningful * 2 >= t.length();
    }

    /** Clean + filter OCR lines, preserving order. */
    public static List<String> cleanLines(List<String> raw) {
        List<String> out = new ArrayList<>();
        if (raw == null) return out;
        for (String s : raw) {
            String t = cleanLine(s);
            if (keepLine(t)) out.add(t);
        }
        return out;
    }

    /** Joined text ready for BillScanParser.parseOcrText. */
    public static String joinLines(List<String> raw) {
        StringBuilder sb = new StringBuilder();
        for (String t : cleanLines(raw)) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(t);
        }
        return sb.toString();
    }
}
