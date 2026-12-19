package com.kumu.billagg;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.widget.RemoteViews;

/**
 * v15 desktop (home-screen) widget: this month's income / expense /
 * balance plus a "+ 记一笔" shortcut.
 *
 * Data contract with the main program: the widget never touches the
 * database. MainActivity (or whoever owns the numbers) writes four
 * already-formatted strings into SharedPreferences "billagg_widget"
 * and then calls {@link #refresh(Context)}:
 *
 *   month_label    e.g. "2026年12月"   (missing -> "打开聚合账单查看")
 *   month_income   e.g. "¥3,200.00"   (missing -> "—")
 *   month_expense  e.g. "¥1,845.50"   (missing -> "—")
 *   month_balance  e.g. "¥1,354.50"   (missing -> "—")
 *
 * Tapping the widget body opens MainActivity; tapping "+ 记一笔"
 * opens MainActivity with the boolean extra "quick_add" = true, which
 * the main program can check in onCreate/onNewIntent to jump straight
 * into the manual-entry form. The widget also self-refreshes every
 * 30 minutes (updatePeriodMillis in res/xml/widget_bill_info.xml),
 * which only re-reads the same preferences.
 */
public class BillWidgetProvider extends AppWidgetProvider {

    public static final String PREFS_NAME = "billagg_widget";
    public static final String KEY_MONTH_LABEL = "month_label";
    public static final String KEY_MONTH_INCOME = "month_income";
    public static final String KEY_MONTH_EXPENSE = "month_expense";
    public static final String KEY_MONTH_BALANCE = "month_balance";

    /** Boolean intent extra set when the "+ 记一笔" button is tapped. */
    public static final String EXTRA_QUICK_ADD = "quick_add";

    private static final String DEFAULT_LABEL = "打开聚合账单查看";
    private static final String DEFAULT_VALUE = "—";

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] appWidgetIds) {
        RemoteViews views = buildViews(context);
        for (int id : appWidgetIds) {
            manager.updateAppWidget(id, views);
        }
    }

    /**
     * Push the current preference values to every placed widget
     * instance. Safe to call when no widget is placed (no-op) and
     * with a null context (no-op). Call after writing the
     * "billagg_widget" preferences.
     */
    public static void refresh(Context context) {
        if (context == null) return;
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        if (manager == null) return;
        int[] ids = manager.getAppWidgetIds(
                new ComponentName(context, BillWidgetProvider.class));
        if (ids == null || ids.length == 0) return;
        RemoteViews views = buildViews(context);
        for (int id : ids) {
            manager.updateAppWidget(id, views);
        }
    }

    private static RemoteViews buildViews(Context context) {
        SharedPreferences prefs =
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);

        RemoteViews views = new RemoteViews(
                context.getPackageName(), R.layout.widget_bill);
        views.setTextViewText(R.id.widget_month,
                value(prefs, KEY_MONTH_LABEL, DEFAULT_LABEL));
        views.setTextViewText(R.id.widget_income,
                value(prefs, KEY_MONTH_INCOME, DEFAULT_VALUE));
        views.setTextViewText(R.id.widget_expense,
                value(prefs, KEY_MONTH_EXPENSE, DEFAULT_VALUE));
        views.setTextViewText(R.id.widget_balance,
                value(prefs, KEY_MONTH_BALANCE, DEFAULT_VALUE));

        // Body tap: plain open. Button tap: open + quick_add. Extras
        // are not part of PendingIntent identity, so the two intents
        // also carry distinct actions (and request codes) to keep
        // them from collapsing into one PendingIntent.
        views.setOnClickPendingIntent(R.id.widget_root,
                pendingOpen(context, false));
        views.setOnClickPendingIntent(R.id.widget_quick_add,
                pendingOpen(context, true));
        return views;
    }

    private static String value(SharedPreferences prefs, String key, String fallback) {
        String v = prefs.getString(key, null);
        return (v == null || v.trim().isEmpty()) ? fallback : v;
    }

    private static PendingIntent pendingOpen(Context context, boolean quickAdd) {
        Intent intent = new Intent(context, MainActivity.class);
        intent.setAction(context.getPackageName()
                + (quickAdd ? ".WIDGET_QUICK_ADD" : ".WIDGET_OPEN"));
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        if (quickAdd) {
            intent.putExtra(EXTRA_QUICK_ADD, true);
        }
        return PendingIntent.getActivity(
                context,
                quickAdd ? 1 : 0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
