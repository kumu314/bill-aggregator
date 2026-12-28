package com.kumu.billagg;

import android.app.Notification;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class PayNotificationListener extends NotificationListenerService {

    public static final String PKG_WECHAT = "com.tencent.mm";
    public static final String PKG_ALIPAY = "com.eg.android.AlipayGphone";
    public static final String PKG_ICBC = NotifParser.PKG_ICBC; // 中国工商银行 (user-confirmed, v4)
    public static final String PREFS = "notif_log";
    public static final String KEY_LOG = "entries";
    // v8: listener bind/unbind timestamps for the status card. A past
    // connection only proves the service connected then; the process
    // can still be killed afterwards (OPPO background management).
    public static final String KEY_CONNECTED_TS = "listener_connected_ts";
    public static final String KEY_DISCONNECTED_TS = "listener_disconnected_ts";
    private static final int MAX_LOG = 50;
    // v38: live bind state in this process. A fresh process after an
    // OEM kill has no bound instance, so the watchdog sees false even
    // though an old connected timestamp exists on disk.
    private static volatile boolean connected = false;
    public static boolean isConnected() { return connected; }

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        connected = true;
        KeepAliveStore.setFailCount(this, 0);
        saveListenerTs(KEY_CONNECTED_TS);
    }

    @Override
    public void onListenerDisconnected() {
        connected = false;
        saveListenerTs(KEY_DISCONNECTED_TS);
        super.onListenerDisconnected();
    }

    private void saveListenerTs(String key) {
        try {
            getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putLong(key, System.currentTimeMillis()).apply();
        } catch (Exception ignored) { }
    }

    /** Last onListenerConnected time (v8 status card), or 0 if none recorded. */
    public static long connectedTs(Context ctx) {
        return listenerTs(ctx, KEY_CONNECTED_TS);
    }

    /** Last onListenerDisconnected time (v8 status card), or 0 if none recorded. */
    public static long disconnectedTs(Context ctx) {
        return listenerTs(ctx, KEY_DISCONNECTED_TS);
    }

    private static long listenerTs(Context ctx, String key) {
        try {
            return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(key, 0);
        } catch (Exception e) {
            return 0;
        }
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            String pkg = sbn.getPackageName();
            Notification n = sbn.getNotification();
            if (n == null || n.extras == null) return;
            Bundle ex = n.extras;
            String title = str(ex.getCharSequence(Notification.EXTRA_TITLE));
            String text = str(ex.getCharSequence(Notification.EXTRA_TEXT));
            String big = str(ex.getCharSequence(Notification.EXTRA_BIG_TEXT));
            String sub = str(ex.getCharSequence(Notification.EXTRA_SUB_TEXT));
            // prefer the longest body (bigText usually carries the full text)
            String body = text;
            if (big.length() > body.length()) body = big;
            String all = (title + " " + NotifParser.stripGroupPrefix(body) + " " + sub)
                    .replaceAll("\\s+", " ").trim();
            long ts = sbn.getPostTime() > 0 ? sbn.getPostTime() : System.currentTimeMillis();

            String source = null;
            NotifParser.Parsed parsed = null;
            if (PKG_WECHAT.equals(pkg)) {
                source = DbHelper.SRC_WECHAT;
                parsed = NotifParser.parseWallet(source, title, body, ts);
            } else if (PKG_ALIPAY.equals(pkg)) {
                source = DbHelper.SRC_ALIPAY;
                parsed = NotifParser.parseWallet(source, title, body, ts);
            } else if (NotifParser.isIcbcPackage(pkg)) {
                // 中国工商银行 (com.icbc, confirmed by user): explicitly handle
                // 动账/支出/收入 notifications, logged with the 工行 label.
                // Unrelated ICBC pushes (ads etc.) are ignored.
                if (!NotifParser.isIcbcBankCandidate(title, body)) return;
                parsed = NotifParser.parseBank(title, body, ts);
                if (parsed != null) parsed.note = "工行" + parsed.note;
                source = parsed != null ? parsed.source : DbHelper.SRC_BANK;
            } else if (NotifParser.isBankNotice(title, body)) {
                // Other bank apps' 动账通知: any-package pattern fallback.
                // Carries the merchant name the wallet notification lacks;
                // MergeLogic folds it into the wallet entry (or vice versa).
                parsed = NotifParser.parseBank(title, body, ts);
                source = parsed != null ? parsed.source : DbHelper.SRC_BANK;
            } else {
                return; // not a payment notification we handle; don't log random apps
            }

            String status = "未记账";
            Long cents = parsed == null ? null : parsed.amountCents;
            if (parsed != null) {
                MergeLogic.Result r = new DbHelper(getApplicationContext())
                        .insertNotification(parsed.toEntry());
                switch (r) {
                    case INSERTED: status = "已记账"; break;
                    case MERGED_UPDATED: status = "已合并补全对方"; break;
                    case SKIPPED_HAS_MERCHANT: status = "已合并（已有对方）"; break;
                    case DUPLICATE: status = "重复已跳过"; break;
                }
            }

            appendLog(getApplicationContext(), ts, source, pkg, all, status, cents,
                    NotifParser.packageLabel(pkg));
        } catch (Exception ignored) {
            // never crash the system listener
        }
    }

    public static synchronized void appendLog(Context ctx, long ts, String source, String pkg,
                                              String raw, String status, Long cents) {
        appendLog(ctx, ts, source, pkg, raw, status, cents, NotifParser.packageLabel(pkg));
    }

    public static synchronized void appendLog(Context ctx, long ts, String source, String pkg,
                                              String raw, String status, Long cents, String label) {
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
            o.put("source", source);
            o.put("pkg", pkg == null ? "" : pkg);
            o.put("label", label == null ? "" : label);
            o.put("raw", raw);
            o.put("status", status);
            o.put("recorded", status != null && !"未记账".equals(status));
            o.put("cents", cents == null ? 0 : cents);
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
            if (arr.length() == 0) return "（暂无记录。开启通知使用权后，微信/支付宝支付通知和银行卡“动账通知”会记在这里，包括没识别出金额的，方便对照真实格式校准解析规则。）";
            SimpleDateFormat f = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                String status = o.optString("status",
                        o.optBoolean("recorded") ? "已记账" : "未记账");
                String pkg = o.optString("pkg", "");
                String label = o.optString("label", NotifParser.packageLabel(pkg));
                sb.append(f.format(new Date(o.optLong("ts"))))
                        .append(" [").append(o.optString("source"));
                if (!label.isEmpty()) sb.append(" · ").append(label);
                if (!pkg.isEmpty()) sb.append(" · ").append(pkg);
                sb.append("] ").append(status)
                        .append("\n").append(o.optString("raw")).append("\n\n");
            }
            return sb.toString().trim();
        } catch (Exception e) {
            return "（日志读取失败）";
        }
    }

    /** One structured log row for the v35 missed-entry self-check. */
    public static class LogEntry {
        public long ts;
        public String source = "";
        public String pkg = "";
        public String label = "";
        public String raw = "";
        public String status = "";
        public long cents;
    }

    /** Recent log entries, newest first (v35 漏记自查）. */
    public static java.util.List<LogEntry> logEntries(Context ctx) {
        java.util.List<LogEntry> out = new java.util.ArrayList<>();
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            JSONArray arr = new JSONArray(sp.getString(KEY_LOG, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                LogEntry e = new LogEntry();
                e.ts = o.optLong("ts");
                e.source = o.optString("source", "");
                e.pkg = o.optString("pkg", "");
                e.label = o.optString("label", NotifParser.packageLabel(e.pkg));
                e.raw = o.optString("raw", "");
                e.status = o.optString("status",
                        o.optBoolean("recorded") ? "已记账" : "未记账");
                e.cents = o.optLong("cents", 0);
                out.add(e);
            }
        } catch (Exception ignored) { }
        return out;
    }

    /** Timestamp of the newest log entry, or 0 if the log is empty (v6 status card). */
    public static long latestLogTs(Context ctx) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            JSONArray arr = new JSONArray(sp.getString(KEY_LOG, "[]"));
            if (arr.length() == 0) return 0;
            return arr.getJSONObject(0).optLong("ts", 0);
        } catch (Exception e) {
            return 0;
        }
    }

    public static void clearLog(Context ctx) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_LOG).apply();
    }

    private static String str(CharSequence cs) {
        return cs == null ? "" : cs.toString().trim();
    }
}
