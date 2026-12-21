package com.kumu.billagg;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.List;

/**
 * v35 疑似重复待确认 storage (SharedPreferences, on-device only).
 * Holds accessibility hits suppressed by the cross-title dup guard
 * (MergeLogic.SUSPECT_DUPLICATE): same source+amount+direction as a
 * recorded entry within 10 minutes under a different title. Most
 * are the same payment seen on another window; a true second
 * same-amount payment waits here for the user to keep it from the
 * cleanup tool instead of being silently dropped.
 */
public class PendingDupStore {

    public static final String PREFS = "pending_dup";
    private static final String KEY_ROWS = "rows";

    private static SharedPreferences sp(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static synchronized List<MergeLogic.Entry> rows(Context ctx) {
        return DupGuardLogic.decodePending(sp(ctx).getString(KEY_ROWS, ""));
    }

    public static synchronized void save(Context ctx,
                                         List<MergeLogic.Entry> rows) {
        sp(ctx).edit()
                .putString(KEY_ROWS, DupGuardLogic.encodePending(rows))
                .apply();
    }

    /** Park a suppressed hit; false when an identical one waits. */
    public static synchronized boolean add(Context ctx, MergeLogic.Entry e) {
        List<MergeLogic.Entry> cur = rows(ctx);
        boolean added = DupGuardLogic.addPending(cur, e);
        if (added) save(ctx, cur);
        return added;
    }

    public static synchronized void clear(Context ctx) {
        sp(ctx).edit().remove(KEY_ROWS).apply();
    }
}
