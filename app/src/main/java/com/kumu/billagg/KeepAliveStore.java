package com.kumu.billagg;

import android.content.Context;
import android.content.SharedPreferences;

/** v38 keep-alive state (SharedPreferences, readable from any process entry). */
public class KeepAliveStore {
    public static final String PREFS = "keepalive";
    private static final String K_ENABLED = "enabled";
    private static final String K_FGS_SINCE = "fgs_since_ts";
    private static final String K_WATCHDOG_LAST = "watchdog_last_ts";
    private static final String K_FAIL = "fail_count";
    private static final String K_ALERTED = "alerted_ts";

    private static SharedPreferences sp(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Default on: the user approved the combo; can switch off in settings. */
    public static boolean enabled(Context ctx) {
        try { return sp(ctx).getBoolean(K_ENABLED, true); }
        catch (Exception e) { return true; }
    }

    public static void setEnabled(Context ctx, boolean on) {
        try { sp(ctx).edit().putBoolean(K_ENABLED, on).apply(); }
        catch (Exception ignored) { }
    }

    public static long fgsSinceTs(Context ctx) {
        try { return sp(ctx).getLong(K_FGS_SINCE, 0); }
        catch (Exception e) { return 0; }
    }

    public static void setFgsSinceTs(Context ctx, long ts) {
        try { sp(ctx).edit().putLong(K_FGS_SINCE, ts).apply(); }
        catch (Exception ignored) { }
    }

    public static long watchdogLastTs(Context ctx) {
        try { return sp(ctx).getLong(K_WATCHDOG_LAST, 0); }
        catch (Exception e) { return 0; }
    }

    public static void setWatchdogLastTs(Context ctx, long ts) {
        try { sp(ctx).edit().putLong(K_WATCHDOG_LAST, ts).apply(); }
        catch (Exception ignored) { }
    }

    public static int failCount(Context ctx) {
        try { return sp(ctx).getInt(K_FAIL, 0); }
        catch (Exception e) { return 0; }
    }

    public static void setFailCount(Context ctx, int n) {
        try { sp(ctx).edit().putInt(K_FAIL, n).apply(); }
        catch (Exception ignored) { }
    }

    public static long alertedTs(Context ctx) {
        try { return sp(ctx).getLong(K_ALERTED, 0); }
        catch (Exception e) { return 0; }
    }

    public static void setAlertedTs(Context ctx, long ts) {
        try { sp(ctx).edit().putLong(K_ALERTED, ts).apply(); }
        catch (Exception ignored) { }
    }
}
