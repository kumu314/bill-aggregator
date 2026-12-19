package com.kumu.billagg;

/** v18 pure logic: amount keypad expression evaluation (+ - × ÷). */
public final class CalcLogic {
    private CalcLogic() {}

    public static boolean hasOperator(String expr) {
        if (expr == null) return false;
        for (int i = 1; i < expr.length(); i++) {
            char c = expr.charAt(i);
            if (c == '+' || c == '-' || c == '×' || c == '÷' || c == '*' || c == '/')
                return true;
        }
        return false;
    }

    /** Evaluate with × ÷ before + -. Returns NaN on invalid / div0. */
    public static double evaluate(String expr) {
        if (expr == null) return Double.NaN;
        String s = expr.trim().replace(" ", "").replace(",", "");
        if (s.isEmpty()) return Double.NaN;
        try {
            Parser p = new Parser(s);
            double v = p.parseExpr();
            if (p.pos != s.length() || Double.isNaN(v) || Double.isInfinite(v))
                return Double.NaN;
            return v;
        } catch (Exception e) {
            return Double.NaN;
        }
    }

    public static String formatResult(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return "";
        double r = Math.round(v * 100.0) / 100.0;
        if (r == Math.floor(r) && Math.abs(r) < 1e15)
            return String.valueOf((long) r);
        String s = String.format(java.util.Locale.CHINA, "%.2f", r);
        while (s.endsWith("0")) s = s.substring(0, s.length() - 1);
        if (s.endsWith(".")) s = s.substring(0, s.length() - 1);
        return s;
    }

    /** Append a keypad key, keeping the expression well-formed. */
    public static String appendKey(String cur, String key) {
        if (cur == null) cur = "";
        if (key == null || key.isEmpty()) return cur;
        if ("⌫".equals(key))
            return cur.isEmpty() ? cur : cur.substring(0, cur.length() - 1);
        boolean op = "+-×÷".contains(key);
        if (op) {
            if (cur.isEmpty()) return "-".equals(key) ? "-" : cur;
            char last = cur.charAt(cur.length() - 1);
            if ("+-×÷.".contains(String.valueOf(last)))
                return cur.substring(0, cur.length() - 1) + key;
            return cur + key;
        }
        if (".".equals(key)) {
            int start = Math.max(Math.max(cur.lastIndexOf('+'), cur.lastIndexOf('-')),
                    Math.max(cur.lastIndexOf('×'), cur.lastIndexOf('÷'))) + 1;
            if (cur.substring(start).contains(".")) return cur;
            return cur.isEmpty() || start == cur.length() ? cur + "0." : cur + ".";
        }
        // digit: limit 2 decimals in current number segment
        int start = Math.max(Math.max(cur.lastIndexOf('+'), cur.lastIndexOf('-')),
                Math.max(cur.lastIndexOf('×'), cur.lastIndexOf('÷'))) + 1;
        String seg = cur.substring(start);
        int dot = seg.indexOf('.');
        if (dot >= 0 && seg.length() - dot > 2) return cur;
        if ("0".equals(seg)) return cur.substring(0, start) + key;
        return cur + key;
    }

    private static final class Parser {
        final String s; int pos;
        Parser(String s) { this.s = s; }
        double parseExpr() {
            double v = parseTerm();
            while (pos < s.length() && (s.charAt(pos) == '+' || s.charAt(pos) == '-')) {
                char op = s.charAt(pos++);
                double r = parseTerm();
                v = op == '+' ? v + r : v - r;
            }
            return v;
        }
        double parseTerm() {
            double v = parseFactor();
            while (pos < s.length() && "×÷*/".indexOf(s.charAt(pos)) >= 0) {
                char op = s.charAt(pos++);
                double r = parseFactor();
                if (op == '×' || op == '*') v = v * r;
                else {
                    if (r == 0) throw new ArithmeticException("div0");
                    v = v / r;
                }
            }
            return v;
        }
        double parseFactor() {
            if (pos < s.length() && s.charAt(pos) == '-') { pos++; return -parseFactor(); }
            if (pos < s.length() && s.charAt(pos) == '+') { pos++; return parseFactor(); }
            int start = pos;
            boolean dot = false;
            while (pos < s.length()) {
                char c = s.charAt(pos);
                if (Character.isDigit(c)) pos++;
                else if (c == '.' && !dot) { dot = true; pos++; }
                else break;
            }
            if (start == pos) throw new IllegalArgumentException("number");
            return Double.parseDouble(s.substring(start, pos));
        }
    }
}
