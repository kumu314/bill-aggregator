import com.kumu.billagg.StatusLogic;

/**
 * v8 tests: keep-alive / status-card honesty fixes.
 *
 * Real-device facts (2026-12-18): notification access on, OPPO
 * "允许后台使用" switch on, yet the card still showed
 * "电池优化：仍受限制 ✗" and called a log entry from 12-15 12:30
 * "监听是活的" while payments after that were not recorded.
 * These tests pin the freshness boundaries and the wording choices so
 * an old log can never be described as alive again.
 */
public class TestV8 {
    static int pass = 0, fail = 0;

    static void check(String name, boolean cond) {
        if (cond) { pass++; System.out.println("PASS " + name); }
        else { fail++; System.out.println("FAIL " + name); }
    }

    static final long H = 60L * 60L * 1000L;
    static final long NOW = 1_700_000_000_000L; // fixed "now" for determinism

    public static void main(String[] args) {
        // ---- log freshness boundaries ----
        check("fresh: just received",
                StatusLogic.logFreshness(NOW, NOW) == StatusLogic.LogFreshness.FRESH);
        check("fresh: 1h ago",
                StatusLogic.logFreshness(NOW - H, NOW) == StatusLogic.LogFreshness.FRESH);
        check("fresh: 23h ago",
                StatusLogic.logFreshness(NOW - 23 * H, NOW) == StatusLogic.LogFreshness.FRESH);
        check("fresh: exactly 24h ago (boundary inclusive)",
                StatusLogic.logFreshness(NOW - 24 * H, NOW) == StatusLogic.LogFreshness.FRESH);
        check("stale: 24h + 1ms ago",
                StatusLogic.logFreshness(NOW - 24 * H - 1, NOW) == StatusLogic.LogFreshness.STALE);
        check("stale: 25h ago",
                StatusLogic.logFreshness(NOW - 25 * H, NOW) == StatusLogic.LogFreshness.STALE);
        check("stale: 3 days ago (the 12-15 -> 12-18 case)",
                StatusLogic.logFreshness(NOW - 72 * H, NOW) == StatusLogic.LogFreshness.STALE);
        check("none: zero timestamp",
                StatusLogic.logFreshness(0, NOW) == StatusLogic.LogFreshness.NONE);
        check("none: negative timestamp",
                StatusLogic.logFreshness(-5, NOW) == StatusLogic.LogFreshness.NONE);
        check("future: 1h ahead counts fresh (clock skew)",
                StatusLogic.logFreshness(NOW + H, NOW) == StatusLogic.LogFreshness.FRESH);
        check("future: far ahead still not stale",
                StatusLogic.logFreshness(NOW + 72 * H, NOW) == StatusLogic.LogFreshness.FRESH);

        // ---- stale day count ----
        check("staleDays: 25h -> 1", StatusLogic.staleDays(NOW - 25 * H, NOW) == 1);
        check("staleDays: 47h -> 1", StatusLogic.staleDays(NOW - 47 * H, NOW) == 1);
        check("staleDays: 48h -> 2", StatusLogic.staleDays(NOW - 48 * H, NOW) == 2);
        check("staleDays: 60h -> 2 (12-15 12:30 to 12-18 00:16 shape)",
                StatusLogic.staleDays(NOW - 60 * H, NOW) == 2);
        check("staleDays: no log -> 0", StatusLogic.staleDays(0, NOW) == 0);
        check("staleDays: future -> 0", StatusLogic.staleDays(NOW + H, NOW) == 0);

        // ---- log line wording ----
        String fresh = StatusLogic.logLineText(NOW - H, NOW, "12-18 00:10:00");
        check("log text fresh: shows time", fresh.contains("12-18 00:10:00"));
        check("log text fresh: says received within 24h", fresh.contains("24 小时内收到过通知"));
        check("log text fresh: no killed warning", !fresh.contains("已被系统杀掉"));

        String stale = StatusLogic.logLineText(NOW - 60 * H, NOW, "12-15 12:30:23");
        check("log text stale: shows time", stale.contains("12-15 12:30:23"));
        check("log text stale: says days without notifications",
                stale.contains("已 2 天没收到通知"));
        check("log text stale: warns listener may be killed",
                stale.contains("监听可能已被系统杀掉"));
        check("log text stale: never claims alive", !stale.contains("监听是活的"));
        check("log text stale: mentions rebind on open", stale.contains("重绑"));

        String none = StatusLogic.logLineText(0, NOW, "");
        check("log text none: says 暂无", none.contains("暂无"));
        check("log text none: never claims alive", !none.contains("监听是活的"));
        check("log text none: points at the three switches",
                none.contains("通知使用权") && none.contains("自启动") && none.contains("电池白名单"));

        String future = StatusLogic.logLineText(NOW + H, NOW, "12-18 01:00:00");
        check("log text future: treated as recent", future.contains("24 小时内收到过通知"));

        // ---- battery whitelist wording / button visibility ----
        String battOk = StatusLogic.batteryLineText(true);
        check("battery ok: green wording", battOk.contains("已进安卓电池优化白名单 ✓"));
        check("battery ok: button hidden", !StatusLogic.shouldShowBatteryButton(true));

        String battNo = StatusLogic.batteryLineText(false);
        check("battery not ok: says not whitelisted", battNo.contains("未进安卓电池优化白名单 ✗"));
        check("battery not ok: explains OPPO switch != whitelist",
                battNo.contains("允许后台使用") && battNo.contains("不等于进白名单")
                        && battNo.contains("两者都要开"));
        check("battery not ok: tells user to tap allow in dialog",
                battNo.contains("系统弹窗") && battNo.contains("允许"));
        check("battery not ok: button shown", StatusLogic.shouldShowBatteryButton(false));

        // ---- listener connection line ----
        String noConn = StatusLogic.listenerLineText(0, 0, "", "");
        check("listener none: says no record", noConn.contains("暂无记录"));
        check("listener none: mentions rebind", noConn.contains("重绑"));

        String connected = StatusLogic.listenerLineText(NOW - H, 0, "12-18 00:05:00", "");
        check("listener connected: shows time", connected.contains("12-18 00:05:00"));
        check("listener connected: no survival promise",
                connected.contains("不保证进程不被系统杀掉"));

        String reconnected = StatusLogic.listenerLineText(NOW - H, NOW - 2 * H,
                "12-18 00:05:00", "12-17 23:05:00");
        check("listener reconnected: latest connect wins",
                reconnected.contains("最近连接：12-18 00:05:00")
                        && !reconnected.contains("最近断开"));

        String dropped = StatusLogic.listenerLineText(NOW - 72 * H, NOW - 60 * H,
                "12-15 12:24:00", "12-15 12:30:23");
        check("listener dropped: shows both times",
                dropped.contains("12-15 12:24:00") && dropped.contains("12-15 12:30:23"));
        check("listener dropped: warns may be killed",
                dropped.contains("可能已被系统杀掉"));

        String onlyDropped = StatusLogic.listenerLineText(0, NOW - H, "", "12-18 00:01:00");
        check("listener only-dropped: shows disconnect",
                onlyDropped.contains("最近断开：12-18 00:01:00"));

        // ---- autostart guidance ----
        String guide = StatusLogic.AUTOSTART_GUIDANCE;
        check("autostart: full OPPO path",
                guide.contains("设置 → 应用 → 应用管理 → 聚合账单 → 耗电管理"));
        check("autostart: all three switches named",
                guide.contains("允许自启动") && guide.contains("允许关联启动")
                        && guide.contains("允许后台活动"));
        check("autostart: honest that app cannot read it",
                guide.contains("App 内查不到") && guide.contains("只能手动开"));
        check("autostart: notes name variation", guide.contains("名称可能略有不同"));

        System.out.println("TestV8: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
