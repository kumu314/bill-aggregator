import com.kumu.billagg.KeepAliveLogic;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
/** v38 keep-alive. Fixture: 2026-12-29 screenshots — notification
 *  access on, battery whitelist granted, listener dead since
 *  2026-12-22 15:39, last log 12-22 17:46, 6 silent days. */
public class TestV38 {
    static int passed=0, failed=0;
    static void ok(boolean c,String n){ if(c){passed++;System.out.println("PASS "+n);}else{failed++;System.out.println("FAIL "+n);} }
    static String read(String p) throws Exception {
        return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8);
    }
    public static void main(String[] a) throws Exception {
        long now = 1_800_000_000_000L, day = 86400000L;
        // watchdog decision table
        ok(KeepAliveLogic.evaluate(false,false,0).action==KeepAliveLogic.Action.NO_PERMISSION,"no permission");
        ok(KeepAliveLogic.evaluate(false,true,3).failCount==0,"no permission resets fail");
        ok(KeepAliveLogic.evaluate(true,true,0).action==KeepAliveLogic.Action.OK,"connected ok");
        ok(KeepAliveLogic.evaluate(true,true,5).failCount==0,"healed resets fail");
        KeepAliveLogic.Decision d1=KeepAliveLogic.evaluate(true,false,0);
        ok(d1.action==KeepAliveLogic.Action.REBIND && d1.failCount==1,"first fail rebind only");
        KeepAliveLogic.Decision d2=KeepAliveLogic.evaluate(true,false,d1.failCount);
        ok(d2.action==KeepAliveLogic.Action.ALERT_AND_REBIND && d2.failCount==2,"second fail alerts");
        KeepAliveLogic.Decision d3=KeepAliveLogic.evaluate(true,false,d2.failCount);
        ok(d3.action==KeepAliveLogic.Action.ALERT_AND_REBIND && d3.failCount==3,"still broken keeps alerting path");
        ok(KeepAliveLogic.evaluate(true,false,-4).failCount==1,"negative prev clamped");
        // alert throttle
        ok(KeepAliveLogic.shouldAlert(0,now),"first alert allowed");
        ok(!KeepAliveLogic.shouldAlert(now-3600000L,now),"alert throttled 1h");
        ok(KeepAliveLogic.shouldAlert(now-KeepAliveLogic.ALERT_THROTTLE_MS,now),"alert after throttle");
        ok(KeepAliveLogic.WATCHDOG_PERIOD_MS==15L*60*1000,"watchdog 15min");
        // silence / import reminder (6-day fixture)
        ok(KeepAliveLogic.daysSince(now-6*day,now)==6,"6 days since");
        ok(KeepAliveLogic.daysSince(0,now)==0,"none days 0");
        ok(KeepAliveLogic.daysSince(now+day,now)==0,"future days 0");
        ok(KeepAliveLogic.shouldRemindImport(now-6*day,now),"6d silence reminds import");
        ok(!KeepAliveLogic.shouldRemindImport(now-day,now),"1d silence no remind");
        ok(!KeepAliveLogic.shouldRemindImport(now-2*day,now),"exactly 2d no remind");
        ok(KeepAliveLogic.shouldRemindImport(now-2*day-1,now),"over 2d reminds");
        ok(!KeepAliveLogic.shouldRemindImport(0,now),"fresh install no remind");
        // wording honesty
        ok(KeepAliveLogic.fgsText(3,true).contains("监听中")&&KeepAliveLogic.fgsText(3,true).contains("3 笔"),"fgs text count");
        ok(KeepAliveLogic.fgsText(0,false).contains("重连中"),"fgs text reconnecting");
        ok(KeepAliveLogic.fgsText(-2,true).contains("0 笔"),"fgs count clamped");
        ok(KeepAliveLogic.keepAliveLineText(false,false,"").contains("已关闭"),"off line warns");
        ok(KeepAliveLogic.keepAliveLineText(true,true,"12-29 00:50:00").contains("运行中"),"running line");
        ok(KeepAliveLogic.keepAliveLineText(true,false,"").contains("未运行"),"enabled not running honest");
        ok(KeepAliveLogic.watchdogLineText(0,"",0).contains("尚未运行"),"watchdog never ran");
        ok(KeepAliveLogic.watchdogLineText(now,"12-29 01:00:00",2).contains("连续 2 次"),"watchdog fail line");
        ok(KeepAliveLogic.silenceLineText(now-6*day,now).contains("6 天"),"silence 6d line");
        ok(KeepAliveLogic.silenceLineText(0,now).contains("暂无"),"silence none line");
        ok(KeepAliveLogic.COLOROS_GUIDANCE.contains("允许自启动")
            &&KeepAliveLogic.COLOROS_GUIDANCE.contains("允许关联启动")
            &&KeepAliveLogic.COLOROS_GUIDANCE.contains("允许后台活动")
            &&KeepAliveLogic.COLOROS_GUIDANCE.contains("锁定"),"coloros guidance complete");
        // wiring audit
        String manifest=read("app/src/main/AndroidManifest.xml");
        ok(manifest.contains("versionCode=\"38\"")&&manifest.contains("versionName=\"38.0\""),"manifest v38");
        ok(manifest.contains("FOREGROUND_SERVICE_SPECIAL_USE"),"special use permission");
        ok(manifest.contains("foregroundServiceType=\"specialUse\""),"fgs type specialUse");
        ok(manifest.contains("PROPERTY_SPECIAL_USE_FGS_SUBTYPE"),"special use property");
        ok(manifest.contains("RECEIVE_BOOT_COMPLETED"),"boot permission");
        ok(manifest.contains(".KeepAliveService")&&manifest.contains(".WatchdogJobService")
            &&manifest.contains(".BootReceiver"),"components declared");
        ok(manifest.contains("BOOT_COMPLETED")&&manifest.contains("MY_PACKAGE_REPLACED"),"boot+replaced actions");
        String svc=read("app/src/main/java/com/kumu/billagg/KeepAliveService.java");
        ok(svc.contains("START_STICKY"),"sticky");
        ok(svc.contains("FOREGROUND_SERVICE_TYPE_SPECIAL_USE"),"startForeground typed");
        ok(svc.contains("IMPORTANCE_LOW"),"low importance channel");
        ok(svc.contains("open_tab"),"tap opens import page");
        String wd=read("app/src/main/java/com/kumu/billagg/WatchdogJobService.java");
        ok(wd.contains("setPeriodic")&&wd.contains("setPersisted(true)"),"periodic persisted job");
        ok(wd.contains("requestRebind"),"watchdog rebinds");
        ok(wd.contains("ACTION_NOTIFICATION_LISTENER_SETTINGS"),"alert deep links settings");
        ok(wd.contains("ensureStarted"),"watchdog raises fgs");
        String main=read("app/src/main/java/com/kumu/billagg/MainActivity.java");
        ok(main.contains("keepAliveToggleRow"),"settings toggle");
        ok(main.contains("shouldRemindImport"),"home todo import reminder");
        ok(main.contains("聚合账单 v38"),"about v38");
        String listener=read("app/src/main/java/com/kumu/billagg/PayNotificationListener.java");
        ok(listener.contains("isConnected()"),"listener live flag");
        ok(read("build.sh").contains("BillAgg-v38.apk")
            &&read("build.sh").contains("--version-code 38"),"build v38");
        System.out.println("TestV38: "+passed+" passed, "+failed+" failed");
        if(failed>0) System.exit(1);
    }
}
