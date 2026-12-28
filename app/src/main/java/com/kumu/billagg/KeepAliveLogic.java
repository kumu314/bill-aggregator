package com.kumu.billagg;

/**
 * v38 pure-Java keep-alive decisions (JVM-testable).
 *
 * Background (real device, 2026-12-29): notification access on and
 * battery whitelist granted, yet the listener died on 2026-12-22 and
 * stayed dead 6 days. The whitelist only exempts Android Doze;
 * ColorOS freezer/power-guard is a separate chain. No code can
 * promise ColorOS never kills the process, so the design is:
 * raise priority (foreground service), self-heal (watchdog rebind),
 * and tell the user fast when healing fails.
 */
public class KeepAliveLogic {

    public enum Action { OK, REBIND, ALERT_AND_REBIND, NO_PERMISSION }

    public static class Decision {
        public final Action action;
        public final int failCount;
        public Decision(Action a, int f) { action = a; failCount = f; }
    }

    /** Consecutive failed watchdog cycles before alerting the user. */
    public static final int ALERT_AFTER_FAILS = 2;
    /** Watchdog period; JobScheduler's minimum periodic interval. */
    public static final long WATCHDOG_PERIOD_MS = 15L * 60L * 1000L;
    /** Do not re-alert more often than this while still broken. */
    public static final long ALERT_THROTTLE_MS = 6L * 60L * 60L * 1000L;
    /** Home todo asks for a bill-file import after this silence. */
    public static final long IMPORT_REMIND_AFTER_MS = 2L * 24L * 60L * 60L * 1000L;

    /**
     * One watchdog cycle.
     * permissionOn: notification access granted in system settings.
     * listenerConnected: the listener instance in this process is
     *   currently bound (static flag set in onListenerConnected).
     *   A fresh process after a kill has no instance, so this is
     *   false even though an old connected timestamp exists.
     * prevFail: consecutive failed cycles before this one.
     */
    public static Decision evaluate(boolean permissionOn, boolean listenerConnected,
                                    int prevFail) {
        if (!permissionOn) return new Decision(Action.NO_PERMISSION, 0);
        if (listenerConnected) return new Decision(Action.OK, 0);
        int fail = Math.max(0, prevFail) + 1;
        return new Decision(fail >= ALERT_AFTER_FAILS
                ? Action.ALERT_AND_REBIND : Action.REBIND, fail);
    }

    /** Alert at most once per throttle window while still broken. */
    public static boolean shouldAlert(long lastAlertTs, long nowMs) {
        if (lastAlertTs <= 0) return true;
        return nowMs - lastAlertTs >= ALERT_THROTTLE_MS;
    }

    /** Whole days since latestTs (0 when none / future / < 1 day). */
    public static long daysSince(long latestTs, long nowMs) {
        if (latestTs <= 0 || nowMs <= latestTs) return 0;
        return (nowMs - latestTs) / (24L * 60L * 60L * 1000L);
    }

    /**
     * Home todo: no payment notification for over 2 days means bills
     * may have been missed; ask for a bill-file import to backfill.
     * Never fires when nothing was ever received (fresh install).
     */
    public static boolean shouldRemindImport(long latestNotifTs, long nowMs) {
        if (latestNotifTs <= 0) return false;
        return nowMs - latestNotifTs > IMPORT_REMIND_AFTER_MS;
    }

    /** Persistent foreground-service notification text. */
    public static String fgsText(int todayCount, boolean listenerConnected) {
        return "监听中 · 今日已记 " + Math.max(0, todayCount) + " 笔"
                + (listenerConnected ? "" : " · 监听重连中");
    }

    /** Status-card keep-alive line. */
    public static String keepAliveLineText(boolean enabled, boolean fgsRunning,
                                           String fgsSinceWhen) {
        if (!enabled) {
            return "保活常驻：已关闭 ✗（监听可能被系统无声杀掉、漏记多天才发现；"
                    + "建议在设置→自动记账里打开）";
        }
        if (fgsRunning) {
            return "保活常驻：运行中 ✓"
                    + (fgsSinceWhen == null || fgsSinceWhen.isEmpty()
                            ? "" : "（自 " + fgsSinceWhen + "）")
                    + "（通知栏常驻条消失 = 被系统杀了）";
        }
        return "保活常驻：已开启但未运行 ✗（打开 App 会自动拉起；"
                + "若一直起不来，确认耗电管理三项与任务锁定）";
    }

    /** Status-card watchdog line. */
    public static String watchdogLineText(long lastRunTs, String when, int failCount) {
        if (lastRunTs <= 0) {
            return "自检：尚未运行（每 15 分钟查一次监听，断了自动重绑）";
        }
        String base = "自检：最近运行 " + when + "（每 15 分钟一次）";
        if (failCount > 0) {
            base += "，已连续 " + failCount + " 次没连上监听，正在重绑";
        }
        return base;
    }

    /** Status-card silence line: days since the last notification. */
    public static String silenceLineText(long latestNotifTs, long nowMs) {
        if (latestNotifTs <= 0) return "距上次收到通知：暂无记录";
        long d = daysSince(latestNotifTs, nowMs);
        if (d <= 0) return "距上次收到通知：不到 1 天";
        return "距上次收到通知：" + d + " 天"
                + (shouldRemindImport(latestNotifTs, nowMs)
                        ? "（可能有漏记，导入账单文件补齐）" : "");
    }

    /**
     * ColorOS manual steps. The app cannot read or flip these
     * switches; names vary slightly by ColorOS version.
     */
    public static final String COLOROS_GUIDANCE =
            "ColorOS 保活四步（只能手动，App 代开不了）：\n"
            + "1. 设置 → 应用 → 应用管理 → 聚合账单 → 耗电管理："
            + "「允许自启动」「允许关联启动」「允许后台活动」三项都开；\n"
            + "2. 同页若有「应用速冻/睡眠待机优化」，把聚合账单设为不优化/不冻结；\n"
            + "3. 最近任务里长按聚合账单卡片 → 锁定，别划掉、别强行停止；\n"
            + "4. 通知栏常驻条「监听中」在 = 保活活着，消失了就打开 App 一次。";
}
