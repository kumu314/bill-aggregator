package com.kumu.billagg;

/**
 * Pure-Java helpers for the auto-recording status card (JVM-testable).
 * v6: enabled_notification_listeners parsing. v8: notification-log
 * freshness + status wording, after a real-device report showed the card
 * calling a two-day-old log "监听是活的" and OPPO's "允许后台使用"
 * switch not matching the Android battery-optimization whitelist.
 *
 * Android stores granted notification listeners in
 * Settings.Secure "enabled_notification_listeners" as a colon-separated
 * list of flattened component names, e.g.
 * "com.kumu.billagg/com.kumu.billagg.PayNotificationListener:com.tencent.mm/.push.X"
 * (the class part may be shortened to ".ClassName").
 */
public class StatusLogic {

    /**
     * True iff {@code pkg} appears as the package part of some entry in the
     * enabled_notification_listeners string. Exact package match only:
     * "com.kumu.billagg2/..." or "com.kumu.billagg.evil/..." must NOT count
     * as "com.kumu.billagg" being enabled.
     */
    public static boolean isListenerEnabled(String enabledListeners, String pkg) {
        if (enabledListeners == null || pkg == null) return false;
        String want = pkg.trim();
        if (want.isEmpty()) return false;
        for (String entry : enabledListeners.split(":")) {
            String e = entry.trim();
            if (e.isEmpty()) continue;
            int slash = e.indexOf('/');
            String entryPkg = (slash >= 0 ? e.substring(0, slash) : e).trim();
            if (want.equals(entryPkg)) return true;
        }
        return false;
    }

    /**
     * v9: true iff the exact component appears in a colon-separated
     * flattened-component list such as Settings.Secure
     * "enabled_accessibility_services". The class part may be written
     * shortened (".PayAccessibilityService") or fully qualified; both
     * the package and the class must match exactly, so a lookalike
     * package or a different service of the same app does not count.
     */
    public static boolean isComponentEnabled(String enabledServices, String pkg,
                                             String className) {
        if (enabledServices == null || pkg == null || className == null) return false;
        String wantPkg = pkg.trim();
        String wantCls = className.trim();
        if (wantPkg.isEmpty() || wantCls.isEmpty()) return false;
        for (String entry : enabledServices.split(":")) {
            String e = entry.trim();
            int slash = e.indexOf('/');
            if (slash <= 0) continue;
            String entryPkg = e.substring(0, slash).trim();
            String entryCls = e.substring(slash + 1).trim();
            if (entryCls.startsWith(".")) entryCls = entryPkg + entryCls;
            if (wantPkg.equals(entryPkg) && wantCls.equals(entryCls)) return true;
        }
        return false;
    }

    /** v9 accessibility-prototype status line. */
    public static String accessibilityLineText(boolean enabled) {
        return enabled
                ? "无障碍识别：已开启 ✓（付款后在支付成功页停留两秒，会自动补商户和分类）"
                : "无障碍识别：未开启 ✗（只能你本人在系统无障碍设置里开启，点下面按钮去开）";
    }

    // ---------------- v8: log freshness + status wording ----------------

    /** A log entry counts as "recent" only within this window. */
    public static final long FRESH_WINDOW_MS = 24L * 60L * 60L * 1000L;

    public enum LogFreshness { NONE, FRESH, STALE }

    /**
     * Freshness of the newest notification-log entry.
     * latestTs <= 0 -> NONE (never received). Age <= 24h -> FRESH.
     * Older -> STALE. A timestamp in the future (clock skew / just
     * recorded) counts as FRESH, never as stale.
     */
    public static LogFreshness logFreshness(long latestTs, long nowMs) {
        if (latestTs <= 0) return LogFreshness.NONE;
        if (latestTs >= nowMs) return LogFreshness.FRESH;
        return (nowMs - latestTs <= FRESH_WINDOW_MS)
                ? LogFreshness.FRESH : LogFreshness.STALE;
    }

    /** Whole days since latestTs, at least 1 for a stale entry. */
    public static long staleDays(long latestTs, long nowMs) {
        if (latestTs <= 0 || nowMs <= latestTs) return 0;
        long days = (nowMs - latestTs) / (24L * 60L * 60L * 1000L);
        return Math.max(1, days);
    }

    /**
     * Status-card line for the newest log entry. {@code when} is the
     * pre-formatted timestamp (ignored when there is no entry).
     * An old entry must never be described as the listener being alive.
     */
    public static String logLineText(long latestTs, long nowMs, String when) {
        switch (logFreshness(latestTs, nowMs)) {
            case FRESH:
                return "通知监听日志最近一条：" + when
                        + "（24 小时内收到过通知，监听近期工作过）";
            case STALE:
                return "通知监听日志最近一条：" + when
                        + "（已 " + staleDays(latestTs, nowMs)
                        + " 天没收到通知，监听可能已被系统杀掉；"
                        + "打开 App 会尝试重绑，再确认自启动和电池白名单）";
            default:
                return "通知监听日志最近一条：暂无（还没收到过支付通知；"
                        + "若已付款却没记录，监听可能没在运行，"
                        + "先确认通知使用权、自启动和电池白名单）";
        }
    }

    /**
     * Battery line. Real-device fact (OPPO/ColorOS): the system
     * "应用的电池使用情况" page only offers an "允许后台使用" switch,
     * and that switch being on does NOT put the app on the Android
     * battery-optimization whitelist that
     * PowerManager.isIgnoringBatteryOptimizations reports. Both are
     * needed; the v8 button requests the whitelist via the system
     * dialog instead of sending the user to that list page.
     */
    public static String batteryLineText(boolean whitelisted) {
        return whitelisted
                ? "电池白名单：已进安卓电池优化白名单 ✓（不限制）"
                : "电池白名单：未进安卓电池优化白名单 ✗"
                        + "（OPPO「允许后台使用」开关开着不等于进白名单，两者都要开；"
                        + "点下面按钮，在系统弹窗点「允许」）";
    }

    /** The whitelist-request button shows only while not whitelisted. */
    public static boolean shouldShowBatteryButton(boolean whitelisted) {
        return !whitelisted;
    }

    /**
     * Listener-connection line (v8). Timestamps are recorded by
     * PayNotificationListener.onListenerConnected/Disconnected;
     * {@code connectedWhen}/{@code disconnectedWhen} are pre-formatted
     * (ignored when the matching timestamp is 0). A past connection is
     * not a promise the process is still alive now.
     */
    public static String listenerLineText(long connectedTs, long disconnectedTs,
                                          String connectedWhen, String disconnectedWhen) {
        if (connectedTs <= 0 && disconnectedTs <= 0) {
            return "监听服务最近连接：暂无记录（刚更新到 v8 或还没连上；"
                    + "确认通知使用权开着，打开 App 会尝试重绑）";
        }
        if (disconnectedTs > connectedTs) {
            String base = connectedTs > 0
                    ? "监听服务最近连接：" + connectedWhen + "，最近断开：" + disconnectedWhen
                    : "监听服务最近断开：" + disconnectedWhen;
            return base + "（可能已被系统杀掉；打开 App 会尝试重绑，"
                    + "再确认自启动和电池白名单）";
        }
        return "监听服务最近连接：" + connectedWhen
                + "（打开 App 时会自动尝试重绑；这不保证进程不被系统杀掉）";
    }

    /**
     * OPPO/ColorOS autostart guidance. The app cannot read these
     * switches; names vary slightly by ColorOS version.
     */
    public static final String AUTOSTART_GUIDANCE =
            "自启动：App 内查不到，只能手动开：设置 → 应用 → 应用管理 → 聚合账单 → 耗电管理，"
            + "把「允许自启动」「允许关联启动」「允许后台活动」三项都打开"
            + "（不同 ColorOS 版本名称可能略有不同）。没开的话，App 被系统杀掉后付款就记不上了。";
}
