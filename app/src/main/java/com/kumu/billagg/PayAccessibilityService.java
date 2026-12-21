package com.kumu.billagg;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * v9 accessibility prototype: read the merchant name off the
 * WeChat/Alipay payment-success page, which the payment notification
 * never carries, and merge it into the 待填收款方 placeholder the
 * notification created (or insert a complete entry if the success page
 * is seen first; MergeLogic then blocks the later placeholder).
 *
 * Privacy boundaries (enforced here + AccessibilityPayParser, and by
 * the service config):
 *  - config packageNames limits events to WeChat + Alipay only;
 *  - read-only: never clicks, never types, never scrolls;
 *  - password pages are never parsed and their text is never stored;
 *  - pages without a strong payment signal (chat etc.) store NO text
 *    at all — only a throttled metadata diagnostic line (time, package,
 *    window class, text-node count, signal yes/no) so a shielded
 *    payment page (0/few nodes) is distinguishable from a parser miss;
 *  - payment-page diagnostics store the extraction result plus
 *    redacted page text (8+ digit runs masked), last 50, clearable
 *    from the import page. Everything stays on-device.
 */
public class PayAccessibilityService extends AccessibilityService {

    public static final String PREFS = "a11y_diag";
    public static final String KEY_LOG = "entries";
    private static final int MAX_LOG = 50;
    private static final int MAX_NODES_VISITED = 900;
    private static final int MAX_TEXTS = 400;
    private static final long META_THROTTLE_MS = 15L * 1000L;

    // Same success page fires many window events; process it once.
    private static String lastPayKey = null;
    private static long lastPayTs = 0;
    private static String lastMetaKey = null;
    private static long lastMetaTs = 0;

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        try {
            if (event == null) return;
            CharSequence pkgCs = event.getPackageName();
            String pkg = pkgCs == null ? "" : pkgCs.toString();
            if (AccessibilityPayParser.sourceForPackage(pkg) == null) return;
            CharSequence clsCs = event.getClassName();
            String windowClass = clsCs == null ? "" : clsCs.toString();
            long now = System.currentTimeMillis();

            AccessibilityNodeInfo root = getRootInActiveWindow();
            List<String> texts = new ArrayList<>();
            if (root != null) {
                collectTexts(root, texts);
                root.recycle();
            }
            texts = AccessibilityPayParser.cleanTexts(texts);
            boolean hasSignal = AccessibilityPayParser.hasPaySignal(texts);
            Context ctx = getApplicationContext();

            // v32 bill-page scan mode (default OFF, toggled on the
            // import page). Only while enabled, only WeChat/Alipay
            // (config already restricts packages), password pages
            // skipped, never clicks/scrolls — the user scrolls the
            // bill list by hand and rows accumulate deduped into the
            // scan session for preview/confirm in the app. Diagnostic
            // log records node/row counts only, never page text.
            if (ScanStore.isEnabled(ctx)) {
                if (AccessibilityPayParser.isPasswordPage(texts)) {
                    appendMetaThrottled(ctx, now, pkg, windowClass, texts.size(),
                            hasSignal, "扫描模式：密码页已跳过（不解析、不存原文）");
                    return;
                }
                // v35: scan mode left on must not accumulate rows
                // from chat/group windows — only bill-list-shaped
                // pages (or pages with no chat chrome) are parsed.
                if (DupGuardLogic.isChatLikePage(texts)
                        && !DupGuardLogic.isBillListPage(texts)) {
                    appendMetaThrottled(ctx, now, pkg, windowClass, texts.size(),
                            hasSignal, "扫描模式：聊天页已跳过（只扫账单列表，"
                                    + "未存页面文本）");
                    if (!hasSignal) return;
                }
                String source = AccessibilityPayParser.sourceForPackage(pkg);
                List<BillScanParser.Row> found =
                        DupGuardLogic.isChatLikePage(texts)
                                && !DupGuardLogic.isBillListPage(texts)
                                ? new ArrayList<>()
                                : BillScanParser.parseNodes(texts, source, now);
                int added = ScanStore.merge(ctx, found);
                ScanStore.recordDiag(ctx, pkg, texts.size(), found.size(), now);
                if (added > 0 || texts.size() == 0) {
                    appendMetaThrottled(ctx, now, pkg, windowClass, texts.size(),
                            hasSignal, texts.size() == 0
                                    ? "扫描模式：页面节点 0，可能被屏蔽无障碍，"
                                            + "请改用截图/文件导入"
                                    : "扫描模式：" + source + "账单页解析 "
                                            + found.size() + " 笔，新增待确认 "
                                            + added + " 笔（只记行数，未存页面文本）");
                }
                // A payment-success page still gets the v9 treatment
                // below; a bill-list page has no pay signal and ends here.
                if (!hasSignal) return;
            }

            AccessibilityPayParser.Result r = AccessibilityPayParser.parse(texts, pkg);
            switch (r.outcome) {
                case OK: {
                    // v35 cross-title debounce: same payment from
                    // another window carries another guessed title.
                    String key = AccessibilityPayParser.amountDebounceKey(
                            pkg, r.amountCents, r.direction);
                    if (AccessibilityPayParser.isDebounced(lastPayKey, lastPayTs, key, now)) return;
                    lastPayKey = key;
                    lastPayTs = now;
                    boolean income = AccessibilityPayParser.DIR_IN.equals(r.direction);
                    DbHelper db = new DbHelper(ctx);
                    String history = db.latestCategoryForTitle(r.merchant, r.direction);
                    String category = AccessibilityPayParser.chooseCategory(
                            r.merchant, income, history, now);
                    MergeLogic.Entry e = new MergeLogic.Entry(
                            r.source, r.amountCents, r.direction, r.merchant, now,
                            category, "无障碍识别（支付成功页）");
                    e.origin = "a11y";
                    MergeLogic.Result mr = db.insertNotification(e);
                    String status;
                    switch (mr) {
                        case MERGED_UPDATED: status = "已合并补全对方"; break;
                        case INSERTED: status = "已记账"; break;
                        case SKIPPED_HAS_MERCHANT: status = "已合并（已有对方）"; break;
                        case SUSPECT_DUPLICATE:
                            // Same amount already recorded minutes ago
                            // under another title: park for the user
                            // instead of inserting a second copy.
                            PendingDupStore.add(ctx, e);
                            status = "疑似重复待确认（同额已有一笔，未重复入账，"
                                    + "在导入页清理工具里可保留）";
                            break;
                        default: status = "重复已跳过"; break;
                    }
                    appendLog(ctx, now, pkg, windowClass, texts.size(), true,
                            "支付页 " + status + "：" + r.source + " " + r.direction
                                    + " " + DbHelper.fmt(r.amountCents) + " " + r.merchant
                                    + "（" + category + "）",
                            redactedJoin(texts));
                    break;
                }
                case NO_MERCHANT:
                case NO_AMOUNT: {
                    String key = pkg + "|diag|" + r.outcome + "|" + r.amountCents;
                    if (AccessibilityPayParser.isDebounced(lastPayKey, lastPayTs, key, now)) return;
                    lastPayKey = key;
                    lastPayTs = now;
                    boolean chatLike = DupGuardLogic.isChatLikePage(texts);
                    String what = chatLike
                            ? "聊天页含支付字样，已按非支付页跳过，未记账"
                            : r.outcome == AccessibilityPayParser.Outcome.NO_MERCHANT
                            ? "读到金额 " + DbHelper.fmt(r.amountCents) + " 没读到商户，未记账"
                            : "读到支付信号（" + r.signal + "）没读到金额，未记账";
                    // Chat text is never stored, even redacted.
                    appendLog(ctx, now, pkg, windowClass, texts.size(), true,
                            "支付页 " + what, chatLike ? "" : redactedJoin(texts));
                    break;
                }
                case PASSWORD_PAGE:
                    // Metadata only; password-page text is never stored.
                    appendMetaThrottled(ctx, now, pkg, windowClass, texts.size(), hasSignal,
                            "密码页已跳过（不解析、不存原文）");
                    break;
                default: // NOT_PAYMENT: metadata only, no page text stored.
                    appendMetaThrottled(ctx, now, pkg, windowClass, texts.size(), false,
                            "非支付页（只记元信息，未存页面文本）");
                    break;
            }
        } catch (Exception ignored) {
            // never crash the accessibility service
        }
    }

    @Override
    public void onInterrupt() {
        // read-only prototype; nothing to interrupt
    }

    /** Iterative DFS collecting text + contentDescription, recycling children. */
    private static void collectTexts(AccessibilityNodeInfo root, List<String> out) {
        ArrayDeque<AccessibilityNodeInfo> stack = new ArrayDeque<>();
        stack.push(root);
        int visited = 0;
        boolean first = true;
        while (!stack.isEmpty() && visited < MAX_NODES_VISITED && out.size() < MAX_TEXTS) {
            AccessibilityNodeInfo node = stack.pop();
            visited++;
            try {
                CharSequence t = node.getText();
                if (t != null && t.length() > 0) out.add(t.toString());
                CharSequence d = node.getContentDescription();
                if (d != null && d.length() > 0) out.add(d.toString());
                for (int i = node.getChildCount() - 1; i >= 0; i--) {
                    AccessibilityNodeInfo child = node.getChild(i);
                    if (child != null) stack.push(child);
                }
            } catch (Exception ignored) {
            } finally {
                // The root is recycled by the caller; children are ours.
                if (!first) {
                    try { node.recycle(); } catch (Exception ignored) { }
                }
                first = false;
            }
        }
        // Recycle anything left unvisited due to caps.
        while (!stack.isEmpty()) {
            AccessibilityNodeInfo n = stack.pop();
            if (n != root) {
                try { n.recycle(); } catch (Exception ignored) { }
            }
        }
    }

    private static String redactedJoin(List<String> texts) {
        StringBuilder sb = new StringBuilder();
        for (String t : texts) {
            if (sb.length() > 0) sb.append(" | ");
            sb.append(t);
            if (sb.length() > 600) break;
        }
        return CardPageLogic.redact(sb.toString());
    }

    private static synchronized void appendMetaThrottled(Context ctx, long now, String pkg,
                                                         String windowClass, int nodeCount,
                                                         boolean hasSignal, String summary) {
        String key = pkg + "|" + windowClass + "|" + hasSignal + "|" + (nodeCount == 0);
        if (key.equals(lastMetaKey) && now - lastMetaTs < META_THROTTLE_MS) return;
        lastMetaKey = key;
        lastMetaTs = now;
        appendLog(ctx, now, pkg, windowClass, nodeCount, hasSignal, summary, "");
    }

    public static synchronized void appendLog(Context ctx, long ts, String pkg,
                                              String windowClass, int nodeCount,
                                              boolean hasSignal, String summary,
                                              String redactedText) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            JSONArray arr;
            try {
                arr = new JSONArray(sp.getString(KEY_LOG, "[]"));
            } catch (Exception e) {
                arr = new JSONArray();
            }
            JSONObject o = new JSONObject();
            o.put("ts", ts);
            o.put("pkg", pkg == null ? "" : pkg);
            o.put("cls", windowClass == null ? "" : windowClass);
            o.put("nodes", nodeCount);
            o.put("signal", hasSignal);
            o.put("summary", summary == null ? "" : summary);
            o.put("text", redactedText == null ? "" : redactedText);
            JSONArray next = new JSONArray();
            next.put(o);
            for (int i = 0; i < arr.length() && next.length() < MAX_LOG; i++) next.put(arr.get(i));
            sp.edit().putString(KEY_LOG, next.toString()).apply();
        } catch (Exception ignored) { }
    }

    public static String logAsText(Context ctx) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            JSONArray arr = new JSONArray(sp.getString(KEY_LOG, "[]"));
            if (arr.length() == 0) {
                return "（暂无诊断记录。开启无障碍后，打开微信/支付宝、付一笔并在支付成功页停留两秒，"
                        + "这里会记下读到了什么：节点数为 0/极少说明支付页可能被屏蔽；"
                        + "读到金额没读到商户就把这里截图发我校准。）";
            }
            SimpleDateFormat f = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                String pkg = o.optString("pkg", "");
                String label = NotifParser.packageLabel(pkg);
                sb.append(f.format(new Date(o.optLong("ts"))))
                        .append(" [").append(label.isEmpty() ? pkg : label)
                        .append(" · 节点").append(o.optInt("nodes"))
                        .append(o.optBoolean("signal") ? " · 有支付信号" : " · 无支付信号")
                        .append("] ").append(o.optString("summary"));
                String cls = o.optString("cls", "");
                if (!cls.isEmpty()) sb.append("\n窗口：").append(cls);
                String text = o.optString("text", "");
                if (!text.isEmpty()) sb.append("\n").append(text);
                sb.append("\n\n");
            }
            return sb.toString().trim();
        } catch (Exception e) {
            return "（诊断日志读取失败）";
        }
    }

    public static void clearLog(Context ctx) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_LOG).apply();
    }
}
