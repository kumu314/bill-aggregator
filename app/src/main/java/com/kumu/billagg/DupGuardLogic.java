package com.kumu.billagg;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure-Java v35 guard against accessibility false records.
 *
 * Real-device evidence (2026-12-21 screenshot): one real ¥60.30
 * payment landed four times titled 服务通知 / 瑞幸…@瑞幸咖啡 /
 * 正在加载... / 郑善朴粉丝三群之211, and ¥7.39 / ¥3.00 payments
 * repeated under group-chat and 服务通知 titles. Root causes in code:
 * the payment-page parser accepted a merchant guessed from the text
 * node nearest the amount on ANY page carrying a success signal
 * (chat / official-account / loading pages included), the debounce
 * key and the DB dedup key both contain the title, and MergeLogic
 * inserted both-real-merchant candidates instead of merging — so
 * every new window title became a new entry for the same payment.
 *
 * This class holds the shared, JVM-testable pieces of the fix:
 * bad-title blacklist, chat-page / bill-list / success-page shape
 * gates, suspect-duplicate grouping for the cleanup tool, pending
 * suspect encode/decode, and the missed-entry self-check wording.
 */
public class DupGuardLogic {

    /** Titles that are window/chat chrome, never a merchant. */
    private static final String[] BAD_EXACT = {
            "服务通知", "微信支付", "支付宝", "微信", "正在加载", "正在加载...",
            "正在加载…", "加载中", "加载中...", "请稍候", "请稍等", "网络异常",
            "支付成功", "付款成功", "账单", "交易记录", "全部账单", "消息",
            "通讯录", "发现", "我", "朋友圈", "订阅号消息", "服务号消息",
            "公众号", "小程序", "文件传输助手", "微信团队", "支付凭证"
    };
    private static final String[] BAD_CONTAINS = {
            "服务通知", "正在加载", "加载中", "请稍候", "网络不给力",
            "群聊", "交流群", "粉丝群", "粉丝三群"
    };

    /**
     * True when a title can never be a merchant/payer: service-notice
     * and loading chrome, and group-chat names (…群 / …群之211).
     * A real merchant containing 群 is rare enough that manual entry
     * is the honest fallback; auto-recording must not guess it.
     */
    public static boolean badMerchantTitle(String title) {
        if (title == null) return true;
        String s = title.trim();
        if (s.isEmpty()) return true;
        for (String b : BAD_EXACT) if (b.equals(s)) return true;
        for (String b : BAD_CONTAINS) if (s.contains(b)) return true;
        if (s.endsWith("群")) return true;
        // 群之211 / 群（123） style group titles with a suffix
        if (s.matches(".*群之\\d+.*") || s.matches(".*群\\s*[（(]\\d+[）)]\\s*$")) return true;
        return false;
    }

    // Chat-window chrome: input bar, voice button, emoji/more panels.
    private static final String[] CHAT_MARKERS = {
            "按住说话", "发送", "表情", "语音输入", "切换到键盘",
            "发送消息", "输入消息", "发消息", "更多功能"
    };
    // Bill-list chrome: only a real bill list carries these together.
    private static final String[] BILL_LIST_MARKERS = {
            "全部账单", "账单列表", "交易记录", "本月支出", "本月收入",
            "收支统计", "账单分类", "下载账单", "月账单"
    };
    // Payment-success page chrome.
    private static final String[] SUCCESS_MARKERS = {
            "完成", "查看账单", "账单详情", "支付方式", "付款方式",
            "交易详情", "添加备注", "查看详情", "再来一笔"
    };

    private static boolean anyContains(List<String> texts, String[] needles) {
        if (texts == null) return false;
        for (String t : texts) {
            if (t == null) continue;
            for (String n : needles) if (t.contains(n)) return true;
        }
        return false;
    }

    /** Chat / group-chat window shape (input bar present). */
    public static boolean isChatLikePage(List<String> texts) {
        return anyContains(texts, CHAT_MARKERS);
    }

    /** Bill-list page shape (scan mode may parse rows here). */
    public static boolean isBillListPage(List<String> texts) {
        return anyContains(texts, BILL_LIST_MARKERS);
    }

    /**
     * Payment-success page shape: the success signal stands alone as
     * its own short node (a page title, not a chat bubble sentence)
     * AND the page carries success-page chrome or is very small.
     * A chat page quoting 已支付¥60.30 fails this gate.
     */
    public static boolean isSuccessPageShape(List<String> texts, String signal) {
        if (texts == null || signal == null) return false;
        if (isChatLikePage(texts)) return false;
        boolean standalone = false;
        for (String t : texts) {
            if (t == null) continue;
            String s = t.trim();
            if (s.equals(signal) || (s.startsWith(signal)
                    && s.length() <= signal.length() + 4)) {
                standalone = true;
                break;
            }
        }
        if (!standalone) return false;
        return anyContains(texts, SUCCESS_MARKERS) || texts.size() <= 8;
    }

    // ---------------- suspect-duplicate grouping ----------------

    public static class Group {
        public String source;
        public String direction;
        public long amountCents;
        public long dayStart;
        public final List<MergeLogic.Entry> entries = new ArrayList<>();
        public MergeLogic.Entry keeper;
    }

    static long dayStart(long ts) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ts);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    /** Higher = more likely the real entry worth keeping. */
    static int keeperScore(MergeLogic.Entry e) {
        int s = 0;
        if (badMerchantTitle(e.title)) s -= 100;
        if (e.payeeMissing()) s -= 50;
        if (CategoryLogic.isGeneric(e.category)) s -= 10; else s += 20;
        if (e.title != null && e.title.contains("@")) s += 5;
        if (e.note != null && e.note.contains("通知原文")) s += 5;
        return s;
    }

    /**
     * Suspect groups: same day + source + amount + direction, at
     * least two entries, AND (a bad chrome/group title among them,
     * or all titles identical, or three-plus same-amount entries).
     * Two legit same-amount payments with distinct real merchants
     * and specific categories are NOT flagged. Nothing is deleted
     * here — the UI asks the user, with undo.
     */
    public static List<Group> suspectGroups(List<MergeLogic.Entry> all) {
        Map<String, Group> map = new LinkedHashMap<>();
        if (all != null) {
            for (MergeLogic.Entry e : all) {
                if (e == null || MergeLogic.SRC_CARD.equals(e.source)) continue;
                String key = dayStart(e.ts) + "|" + e.source + "|"
                        + e.amountCents + "|" + e.direction;
                Group g = map.get(key);
                if (g == null) {
                    g = new Group();
                    g.source = e.source;
                    g.direction = e.direction;
                    g.amountCents = e.amountCents;
                    g.dayStart = dayStart(e.ts);
                    map.put(key, g);
                }
                g.entries.add(e);
            }
        }
        List<Group> out = new ArrayList<>();
        for (Group g : map.values()) {
            if (g.entries.size() < 2) continue;
            boolean anyBad = false;
            boolean allSameTitle = true;
            String first = g.entries.get(0).title;
            for (MergeLogic.Entry e : g.entries) {
                if (badMerchantTitle(e.title)) anyBad = true;
                if (first == null ? e.title != null : !first.equals(e.title)) {
                    allSameTitle = false;
                }
            }
            if (!anyBad && !allSameTitle && g.entries.size() < 3) continue;
            MergeLogic.Entry best = null;
            for (MergeLogic.Entry e : g.entries) {
                if (best == null || keeperScore(e) > keeperScore(best)
                        || (keeperScore(e) == keeperScore(best) && e.ts < best.ts)) {
                    best = e;
                }
            }
            g.keeper = best;
            out.add(g);
        }
        out.sort((a, b) -> a.dayStart != b.dayStart
                ? Long.compare(b.dayStart, a.dayStart)
                : Long.compare(b.amountCents, a.amountCents));
        return out;
    }

    // ---------------- pending suspect entries ----------------
    // A second same-amount accessibility hit inside the dup window
    // is not inserted and not silently dropped: it waits here for
    // the user to keep (true second payment) or ignore (same
    // payment seen on another page). TSV-escaped, on-device only.

    public static String encodePending(List<MergeLogic.Entry> rows) {
        StringBuilder sb = new StringBuilder();
        for (MergeLogic.Entry e : rows) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(esc(e.source)).append('\t')
              .append(esc(e.title)).append('\t')
              .append(e.amountCents).append('\t')
              .append(esc(e.direction)).append('\t')
              .append(e.ts).append('\t')
              .append(esc(e.category)).append('\t')
              .append(esc(e.note));
        }
        return sb.toString();
    }

    public static List<MergeLogic.Entry> decodePending(String s) {
        List<MergeLogic.Entry> out = new ArrayList<>();
        if (s == null || s.trim().isEmpty()) return out;
        for (String line : s.split("\n")) {
            String[] f = line.split("\t", -1);
            if (f.length < 6) continue;
            try {
                MergeLogic.Entry e = new MergeLogic.Entry(unesc(f[0]),
                        Long.parseLong(f[2]), unesc(f[3]), unesc(f[1]),
                        Long.parseLong(f[4]), unesc(f[5]),
                        f.length > 6 ? unesc(f[6]) : "");
                e.origin = "a11y";
                out.add(e);
            } catch (Exception ignored) { }
        }
        return out;
    }

    /** Add unless an identical pending suspect already waits. */
    public static boolean addPending(List<MergeLogic.Entry> rows,
                                     MergeLogic.Entry e) {
        for (MergeLogic.Entry x : rows) {
            if (x.amountCents == e.amountCents
                    && eq(x.source, e.source) && eq(x.direction, e.direction)
                    && eq(x.title, e.title)
                    && dayStart(x.ts) == dayStart(e.ts)) return false;
        }
        rows.add(e);
        return true;
    }

    private static boolean eq(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }
    private static String esc(String s) {
        return s == null ? "" : s.replace("\\", "\\\\")
                .replace("\t", " ").replace("\n", " ").replace("\r", " ");
    }
    private static String unesc(String s) {
        return s == null ? "" : s.replace("\\\\", "\\");
    }

    // ---------------- missed-entry self-check ----------------

    /**
     * Honest per-notification verdict for the self-check page.
     * matched = a ledger entry with same amount exists within
     * 20 minutes of the notification.
     */
    public static String missReason(String status, long cents, boolean matched) {
        if (status == null) status = "";
        if ("未记账".equals(status)) {
            return "通知到了但没识别成交易（格式没对上或被当成聊天/营销拦下），"
                    + "原文在下面日志里，可发我校准";
        }
        if ("重复已跳过".equals(status)) {
            return "被判重复跳过：同来源同分钟同金额同标题已有一笔；"
                    + "若真是第二笔同额付款，在明细里手动补一笔";
        }
        if ("疑似重复待确认".equals(status)) {
            return "同额短时间已有一笔，先进了疑似重复待确认，"
                    + "在清理工具里点保留即可入账";
        }
        if (matched) return "已入账（账单里能对上同额记录）";
        if (cents > 0) {
            return "日志说已处理，但账单里没对上同额记录：可能已合并进"
                    + "另一笔、被删过，或时间对不上；用账单文件导入可补全";
        }
        return "无金额信息，未入账";
    }
}
