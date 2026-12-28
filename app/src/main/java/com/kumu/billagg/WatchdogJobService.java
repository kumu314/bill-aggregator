package com.kumu.billagg;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;

/**
 * v38 watchdog: JobScheduler periodic (15 min, persisted) self-check.
 * Permission on but listener not bound in this process -> requestRebind.
 * Two consecutive failed cycles -> high-priority alert straight to
 * notification-access settings, so a dead listener is noticed in
 * ~30 minutes instead of 6 days. Also re-raises the foreground
 * keep-alive service if it was killed.
 */
public class WatchdogJobService extends JobService {

    public static final int JOB_ID = 3802;
    public static final String ALERT_CHANNEL_ID = "billagg_listener_alert";
    public static final int ALERT_NOTIF_ID = 3803;

    public static void schedule(Context ctx) {
        try {
            JobScheduler js = (JobScheduler)
                    ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null) return;
            JobInfo info = new JobInfo.Builder(JOB_ID,
                    new ComponentName(ctx, WatchdogJobService.class))
                    .setPeriodic(KeepAliveLogic.WATCHDOG_PERIOD_MS,
                            5L * 60L * 1000L)
                    .setPersisted(true)
                    .build();
            js.schedule(info);
        } catch (Exception ignored) { }
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        try { checkOnce(this); } catch (Exception ignored) { }
        jobFinished(params, false);
        return false;
    }

    @Override
    public boolean onStopJob(JobParameters params) { return false; }

    /** One self-check; also callable from MainActivity on resume. */
    public static void checkOnce(Context ctx) {
        long now = System.currentTimeMillis();
        KeepAliveStore.setWatchdogLastTs(ctx, now);

        // Keep the foreground service up (if user left it enabled).
        KeepAliveService.ensureStarted(ctx);

        boolean permissionOn = StatusLogic.isListenerEnabled(
                Settings.Secure.getString(ctx.getContentResolver(),
                        "enabled_notification_listeners"),
                ctx.getPackageName());
        KeepAliveLogic.Decision d = KeepAliveLogic.evaluate(permissionOn,
                PayNotificationListener.isConnected(),
                KeepAliveStore.failCount(ctx));
        KeepAliveStore.setFailCount(ctx, d.failCount);

        switch (d.action) {
            case REBIND:
            case ALERT_AND_REBIND:
                try {
                    NotificationListenerService.requestRebind(
                            new ComponentName(ctx, PayNotificationListener.class));
                } catch (Exception ignored) { }
                if (d.action == KeepAliveLogic.Action.ALERT_AND_REBIND
                        && KeepAliveLogic.shouldAlert(
                                KeepAliveStore.alertedTs(ctx), now)) {
                    alert(ctx);
                    KeepAliveStore.setAlertedTs(ctx, now);
                }
                break;
            default:
                break;
        }
    }

    private static void alert(Context ctx) {
        try {
            NotificationManager nm = (NotificationManager)
                    ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel ch = new NotificationChannel(
                        ALERT_CHANNEL_ID, "监听失效提醒",
                        NotificationManager.IMPORTANCE_HIGH);
                ch.setDescription("自动记账监听断开且自愈失败时提醒");
                nm.createNotificationChannel(ch);
            }
            Intent open = new Intent(
                    "android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS");
            open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            PendingIntent pi = PendingIntent.getActivity(ctx, 3803, open,
                    PendingIntent.FLAG_UPDATE_CURRENT
                            | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(ctx, ALERT_CHANNEL_ID)
                    : new Notification.Builder(ctx);
            b.setSmallIcon(R.drawable.ic_stat_bill)
                    .setContentTitle("聚合账单监听已失效")
                    .setContentText("自动记账可能漏记，点此把「聚合账单」"
                            + "通知使用权关掉再打开")
                    .setStyle(new Notification.BigTextStyle().bigText(
                            "监听连续两次自检都没连上，已尝试重绑。"
                            + "点此到通知使用权设置，把「聚合账单」关掉再打开；"
                            + "漏的账可用账单文件导入补齐。"))
                    .setContentIntent(pi)
                    .setAutoCancel(true);
            nm.notify(ALERT_NOTIF_ID, b.build());
        } catch (Exception ignored) { }
    }
}
