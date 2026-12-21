package com.kumu.billagg;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.List;

/**
 * v32 scan-session storage (SharedPreferences, on-device only).
 * Holds the scan-mode switch (default OFF), the accumulated preview
 * rows from accessibility bill-page scanning / screenshot text, and
 * honest diagnostic counters (last node count, rows found) so a
 * shielded page (0 nodes) is distinguishable from a parser miss.
 * No chat text and no password-page text ever lands here: the
 * accessibility service only writes parsed bill rows + counts.
 */
public class ScanStore {

    public static final String PREFS = "bill_scan";
    private static final String KEY_ENABLED = "scan_enabled";
    private static final String KEY_ENABLED_TS = "scan_enabled_ts";
    /** v35: a forgotten scan mode must not keep reading chat pages
     *  for days; it expires 30 minutes after being switched on. */
    public static final long SCAN_TTL_MS = 30L * 60 * 1000;
    private static final String KEY_ROWS = "scan_rows";
    private static final String KEY_LAST_NODES = "last_nodes";
    private static final String KEY_LAST_PKG = "last_pkg";
    private static final String KEY_LAST_TS = "last_ts";
    private static final String KEY_LAST_FOUND = "last_found";

    private static SharedPreferences sp(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean isEnabled(Context ctx) {
        SharedPreferences p = sp(ctx);
        if (!p.getBoolean(KEY_ENABLED, false)) return false;
        long since = p.getLong(KEY_ENABLED_TS, 0);
        if (since > 0 && System.currentTimeMillis() - since > SCAN_TTL_MS) {
            p.edit().putBoolean(KEY_ENABLED, false).apply();
            return false;
        }
        return true;
    }

    public static void setEnabled(Context ctx, boolean on) {
        sp(ctx).edit().putBoolean(KEY_ENABLED, on)
                .putLong(KEY_ENABLED_TS, on ? System.currentTimeMillis() : 0)
                .apply();
    }

    public static synchronized List<BillScanParser.Row> rows(Context ctx) {
        return BillScanParser.decode(sp(ctx).getString(KEY_ROWS, ""));
    }

    public static synchronized void saveRows(Context ctx, List<BillScanParser.Row> rows) {
        sp(ctx).edit().putString(KEY_ROWS, BillScanParser.encode(rows)).apply();
    }

    /** Merge fresh rows into the session; returns how many were new. */
    public static synchronized int merge(Context ctx, List<BillScanParser.Row> fresh) {
        List<BillScanParser.Row> cur = rows(ctx);
        int added = BillScanParser.mergeInto(cur, fresh);
        if (added > 0) saveRows(ctx, cur);
        return added;
    }

    public static synchronized void clear(Context ctx) {
        sp(ctx).edit().remove(KEY_ROWS).apply();
    }

    public static void recordDiag(Context ctx, String pkg, int nodeCount,
                                  int found, long ts) {
        sp(ctx).edit()
                .putString(KEY_LAST_PKG, pkg == null ? "" : pkg)
                .putInt(KEY_LAST_NODES, nodeCount)
                .putInt(KEY_LAST_FOUND, found)
                .putLong(KEY_LAST_TS, ts)
                .apply();
    }

    public static int lastNodes(Context ctx) { return sp(ctx).getInt(KEY_LAST_NODES, -1); }
    public static int lastFound(Context ctx) { return sp(ctx).getInt(KEY_LAST_FOUND, 0); }
    public static long lastTs(Context ctx) { return sp(ctx).getLong(KEY_LAST_TS, 0); }
    public static String lastPkg(Context ctx) { return sp(ctx).getString(KEY_LAST_PKG, ""); }

    /** Honest one-line status for the import page. */
    public static String statusText(Context ctx, boolean a11yOn) {
        boolean on = isEnabled(ctx);
        int n = rows(ctx).size();
        StringBuilder sb = new StringBuilder();
        sb.append(on ? "账单扫描模式：已开启" : "账单扫描模式：未开启（默认关）");
        sb.append(a11yOn ? " · 无障碍已开启 ✓" : " · 无障碍未开启 ✗（需你手动开）");
        sb.append("\n已扫到待确认 ").append(n).append(" 笔");
        int nodes = lastNodes(ctx);
        if (nodes >= 0) {
            sb.append("；最近一次页面节点 ").append(nodes)
              .append(" 个，解析出 ").append(lastFound(ctx)).append(" 笔");
            if (nodes == 0) {
                sb.append("。节点为 0：该页面可能屏蔽无障碍读取，"
                        + "请改用截图录入或账单文件导入");
            }
        }
        return sb.toString();
    }
}
