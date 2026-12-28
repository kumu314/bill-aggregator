package com.kumu.billagg;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import java.util.Calendar;

/**
 * v38 foreground keep-alive. Raises process priority so ColorOS
 * freezer/power-guard is less likely to kill the notification
 * listener silently (it died 2026-12-22 and stayed dead 6 days
 * despite notification access + battery whitelist).
 *
 * Type specialUse: no 6h/24h timeout like dataSync (target 35+);
 * personal sideload, no Play review. The persistent low-importance
 * notification doubles as a liveness lamp: gone = killed.
 * It holds no WakeLock; CPU can sleep.
 */
public class KeepAliveService extends Service {

    public static final String CHANNEL_ID = "billagg_keepalive";
    public static final int NOTIF_ID = 3801;
    private static volatile boolean running = false;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            refreshNotification();
            handler.postDelayed(this, 60_000L);
        }
    };

    public static boolean isRunning() { return running; }

    /** Start if enabled; safe from foreground, boot and watchdog. */
    public static boolean ensureStarted(Context ctx) {
        if (!KeepAliveStore.enabled(ctx)) return false;
        if (running) return true;
        try {
            Intent it = new Intent(ctx, KeepAliveService.class);
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(it);
            else ctx.startService(it);
            return true;
        } catch (Exception e) {
            // Background-start restriction or OEM block: watchdog will
            // retry; status card shows 未运行 honestly.
            return false;
        }
    }

    public static void stop(Context ctx) {
        try { ctx.stopService(new Intent(ctx, KeepAliveService.class)); }
        catch (Exception ignored) { }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!KeepAliveStore.enabled(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        Notification n = buildNotification();
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIF_ID, n,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIF_ID, n);
            }
        } catch (Exception e) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!running) {
            running = true;
            KeepAliveStore.setFgsSinceTs(this, System.currentTimeMillis());
            handler.removeCallbacks(ticker);
            handler.postDelayed(ticker, 60_000L);
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        handler.removeCallbacks(ticker);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    private void createChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager)
                getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL_ID,
                "保活监听", NotificationManager.IMPORTANCE_LOW);
        ch.setDescription("常驻保活，防止自动记账监听被系统无声杀掉");
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
    }

    private int todayCount() {
        try {
            Calendar c = Calendar.getInstance();
            c.set(Calendar.HOUR_OF_DAY, 0);
            c.set(Calendar.MINUTE, 0);
            c.set(Calendar.SECOND, 0);
            c.set(Calendar.MILLISECOND, 0);
            long start = c.getTimeInMillis();
            int n = 0;
            for (DbHelper.Tx t : new DbHelper(this).list(null, 500)) {
                if (t.ts >= start) n++;
            }
            return n;
        } catch (Exception e) {
            return 0;
        }
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class);
        open.putExtra("open_tab", 2);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP
                | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 3801, open,
                PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        return b.setSmallIcon(R.drawable.ic_stat_bill)
                .setContentTitle("聚合账单")
                .setContentText(KeepAliveLogic.fgsText(todayCount(),
                        PayNotificationListener.isConnected()))
                .setContentIntent(pi)
                .setOngoing(true)
                .setShowWhen(false)
                .build();
    }

    private void refreshNotification() {
        try {
            NotificationManager nm = (NotificationManager)
                    getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(NOTIF_ID, buildNotification());
        } catch (Exception ignored) { }
    }
}
