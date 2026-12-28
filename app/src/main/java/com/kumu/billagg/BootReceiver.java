package com.kumu.billagg;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * v38: after reboot or app update, re-raise keep-alive + watchdog
 * without waiting for the user to open the app. specialUse FGS is
 * not in the Android 15 BOOT_COMPLETED banned-type list, and the
 * battery whitelist also exempts background FGS start.
 */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent intent) {
        if (intent == null) return;
        String a = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(a)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)) {
            WatchdogJobService.schedule(ctx);
            KeepAliveService.ensureStarted(ctx);
            try { WatchdogJobService.checkOnce(ctx); }
            catch (Exception ignored) { }
        }
    }
}
