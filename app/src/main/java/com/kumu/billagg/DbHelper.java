package com.kumu.billagg;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class DbHelper extends SQLiteOpenHelper {

    public static final String SRC_WECHAT = "微信";
    public static final String SRC_ALIPAY = "支付宝";
    public static final String SRC_CARD = "饭卡";
    public static final String SRC_BANK = "银行卡";
    public static final String SRC_MANUAL = "手动";
    public static final String DIR_OUT = "支出";
    public static final String DIR_IN = "收入";

    /** Legacy one-level list (v1-v6). v7 uses CategoryLogic two-level categories. */
    public static final String[] CATEGORIES = {
            "餐饮", "交通", "购物", "学习", "生活", "娱乐", "充值", "转账", "收入", "其他"
    };

    public static class Tx {
        public long id;
        public String source;
        public long amountCents; // always positive; direction carries sign
        public String direction;
        public String title;
        public long ts;
        public String category;
        public String note;
        // v15 replica fields
        public long bookId = 1;
        public long accountId = 0;
        public String tags = "";
        public int flags = 0; // bit0 不计入收支 bit1 不计入预算
        public int reimburseStatus = 0; // 0 none 1 待报销 2 已报销
        public String imagePath = "";
        public String txType = "支出"; // 支出/收入/报销/转账/信用卡还款
    }

    public DbHelper(Context ctx) {
        super(ctx, "billagg.db", null, 36); // v36 custom-category fix, no schema change
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE txs(" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "source TEXT NOT NULL," +
                "amount_cents INTEGER NOT NULL," +
                "direction TEXT NOT NULL," +
                "title TEXT," +
                "ts INTEGER NOT NULL," +
                "category TEXT," +
                "note TEXT," +
                "dedup TEXT UNIQUE)");
        createV15Tables(db);
        addV15Columns(db);
        createV24Tables(db);
    }

    // ---- v15 replica schema ----
    public void createV15Tables(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS books(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT NOT NULL,color INTEGER DEFAULT 0,cover_seed INTEGER DEFAULT 0,created_ts INTEGER DEFAULT 0)");
        db.execSQL("CREATE TABLE IF NOT EXISTS accounts(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT NOT NULL,kind TEXT DEFAULT '',initial_cents INTEGER DEFAULT 0,color INTEGER DEFAULT 0,created_ts INTEGER DEFAULT 0)");
        db.execSQL("CREATE TABLE IF NOT EXISTS budgets(id INTEGER PRIMARY KEY AUTOINCREMENT,book_id INTEGER DEFAULT 0,period TEXT DEFAULT 'month',year INTEGER DEFAULT 0,month INTEGER DEFAULT 0,amount_cents INTEGER DEFAULT 0,category TEXT DEFAULT '')");
        db.execSQL("CREATE TABLE IF NOT EXISTS recurring(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT DEFAULT '',cycle TEXT DEFAULT 'monthly',interval_n INTEGER DEFAULT 1,start_ts INTEGER DEFAULT 0,end_type TEXT DEFAULT 'never',end_ts INTEGER DEFAULT 0,max_count INTEGER DEFAULT 0,book_id INTEGER DEFAULT 1,account_id INTEGER DEFAULT 0,tx_type TEXT DEFAULT '支出',direction TEXT DEFAULT '支出',category TEXT DEFAULT '',amount_cents INTEGER DEFAULT 0,flags INTEGER DEFAULT 0,note TEXT DEFAULT '',image_path TEXT DEFAULT '',last_generated_ts INTEGER DEFAULT 0,generated_count INTEGER DEFAULT 0,enabled INTEGER DEFAULT 1)");
        db.execSQL("CREATE TABLE IF NOT EXISTS installments(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT DEFAULT '',account_id INTEGER DEFAULT 0,book_id INTEGER DEFAULT 1,tx_type TEXT DEFAULT '支出',category TEXT DEFAULT '',total_cents INTEGER DEFAULT 0,periods INTEGER DEFAULT 12,rate REAL DEFAULT 0,per_cents INTEGER DEFAULT 0,first_ts INTEGER DEFAULT 0,created_ts INTEGER DEFAULT 0)");
        db.execSQL("CREATE TABLE IF NOT EXISTS savings(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT DEFAULT '',icon TEXT DEFAULT '存',method TEXT DEFAULT 'flexible',base_cents INTEGER DEFAULT 0,target_cents INTEGER DEFAULT 0,start_ts INTEGER DEFAULT 0,created_ts INTEGER DEFAULT 0)");
        db.execSQL("CREATE TABLE IF NOT EXISTS savings_records(id INTEGER PRIMARY KEY AUTOINCREMENT,plan_id INTEGER DEFAULT 0,ts INTEGER DEFAULT 0,amount_cents INTEGER DEFAULT 0,note TEXT DEFAULT '',book_id INTEGER DEFAULT 0,from_account INTEGER DEFAULT 0,to_account INTEGER DEFAULT 0,image_path TEXT DEFAULT '')");
        db.execSQL("CREATE TABLE IF NOT EXISTS settings(key TEXT PRIMARY KEY,value TEXT DEFAULT '')");
        db.execSQL("CREATE TABLE IF NOT EXISTS tags(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT UNIQUE NOT NULL)");
        // default book + accounts (idempotent)
        Cursor c = db.rawQuery("SELECT COUNT(*) FROM books", null);
        if (c.moveToFirst() && c.getInt(0) == 0) {
            ContentValues b = new ContentValues();
            b.put("name", "日常账本"); b.put("created_ts", System.currentTimeMillis());
            db.insert("books", null, b);
        }
        c.close();
        Cursor c2 = db.rawQuery("SELECT COUNT(*) FROM accounts", null);
        if (c2.moveToFirst() && c2.getInt(0) == 0) {
            String[][] defs = {{"现金","现金"},{"微信零钱","微信"},{"支付宝余额","支付宝"},{"学校饭卡","饭卡"},{"银行卡","银行卡"}};
            for (String[] d : defs) {
                ContentValues a = new ContentValues();
                a.put("name", d[0]); a.put("kind", d[1]); a.put("created_ts", System.currentTimeMillis());
                db.insert("accounts", null, a);
            }
        }
        c2.close();
    }

    public void addV15Columns(SQLiteDatabase db) {
        String[][] cols = {{"book_id","INTEGER DEFAULT 1"},{"account_id","INTEGER DEFAULT 0"},
            {"tags","TEXT DEFAULT ''"},{"flags","INTEGER DEFAULT 0"},
            {"reimburse_status","INTEGER DEFAULT 0"},{"image_path","TEXT DEFAULT ''"},
            {"tx_type","TEXT DEFAULT ''"}};
        for (String[] col : cols) {
            if (!columnExists(db, "txs", col[0])) {
                db.execSQL("ALTER TABLE txs ADD COLUMN " + col[0] + " " + col[1]);
            }
        }
        db.execSQL("UPDATE txs SET book_id=1 WHERE book_id IS NULL OR book_id=0");
        db.execSQL("UPDATE txs SET tx_type=direction WHERE tx_type IS NULL OR tx_type=''");
    }

    // ---- v24 feature tables (subscriptions / AA splits / credit cards) ----
    public void createV24Tables(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS subscriptions(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT DEFAULT '',amount_cents INTEGER DEFAULT 0,cycle TEXT DEFAULT 'monthly',next_ts INTEGER DEFAULT 0,category TEXT DEFAULT '',account_id INTEGER DEFAULT 0,active INTEGER DEFAULT 1,cancelled_ts INTEGER DEFAULT 0,created_ts INTEGER DEFAULT 0)");
        db.execSQL("CREATE TABLE IF NOT EXISTS splits(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT DEFAULT '',total_cents INTEGER DEFAULT 0,payer TEXT DEFAULT '',category TEXT DEFAULT '',ts INTEGER DEFAULT 0,note TEXT DEFAULT '',created_ts INTEGER DEFAULT 0)");
        db.execSQL("CREATE TABLE IF NOT EXISTS split_shares(id INTEGER PRIMARY KEY AUTOINCREMENT,split_id INTEGER DEFAULT 0,person TEXT DEFAULT '',share_cents INTEGER DEFAULT 0,settled INTEGER DEFAULT 0)");
        db.execSQL("CREATE TABLE IF NOT EXISTS credit_cards(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT DEFAULT '',limit_cents INTEGER DEFAULT 0,used_cents INTEGER DEFAULT 0,bill_day INTEGER DEFAULT 1,repay_day INTEGER DEFAULT 10,account_id INTEGER DEFAULT 0,created_ts INTEGER DEFAULT 0)");
    }

    // generic row helpers for v15 tables
    public long insertRow(String table, ContentValues v) {
        return getWritableDatabase().insert(table, null, v);
    }
    public int updateRow(String table, ContentValues v, long id) {
        return getWritableDatabase().update(table, v, "id=?", new String[]{String.valueOf(id)});
    }
    public int deleteRow(String table, long id) {
        return getWritableDatabase().delete(table, "id=?", new String[]{String.valueOf(id)});
    }
    public List<java.util.Map<String,String>> queryRows(String table, String where, String[] args, String order) {
        List<java.util.Map<String,String>> out = new ArrayList<>();
        Cursor c = getReadableDatabase().query(table, null, where, args, null, null, order);
        while (c.moveToNext()) {
            java.util.Map<String,String> m = new java.util.HashMap<>();
            for (int i = 0; i < c.getColumnCount(); i++) {
                m.put(c.getColumnName(i), c.isNull(i) ? "" : c.getString(i));
            }
            out.add(m);
        }
        c.close();
        return out;
    }
    public String getSetting(String key, String def) {
        Cursor c = getReadableDatabase().query("settings", new String[]{"value"}, "key=?", new String[]{key}, null, null, null);
        String v = def;
        if (c.moveToFirst() && !c.isNull(0)) v = c.getString(0);
        c.close();
        return v;
    }
    public void setSetting(String key, String value) {
        ContentValues v = new ContentValues();
        v.put("key", key); v.put("value", value == null ? "" : value);
        getWritableDatabase().insertWithOnConflict("settings", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }
    public SQLiteDatabase rawDb() { return getWritableDatabase(); }


    @Override
    public void onUpgrade(SQLiteDatabase db, int oldV, int newV) {
        if (oldV < 24) {
            createV24Tables(db);
            android.util.Log.i("BillAgg", "v24 feature tables ready");
        }
        if (oldV < 15) {
            createV15Tables(db);
            addV15Columns(db);
            android.util.Log.i("BillAgg", "v15 replica schema ready");
        }
        if (oldV < 14) {
            // v13 -> v14: no schema change; stock meal reclassification.
            // Campus-card expenses still on the old canteen default
            // （餐饮-正餐 / legacy 餐饮） become 餐饮-早餐/午餐/下午茶/
            // 晚餐/夜宵 by payment time. User-edited and more specific
            // categories are untouched; migrated rows no longer match
            // the predicate, so re-running is a no-op (idempotent).
            int migrated = migrateMealCategories(db);
            android.util.Log.i("BillAgg", "v14 meal migration: " + migrated
                    + " campus-card rows reclassified by meal time");
        }
        if (oldV < 13) {
            // v12 -> v13: no schema change (screenshot fixes: NoActionBar
            // theme, auto re-login calibration/status, WebView light).
            // v11 -> v12: no schema change (UI/UX pass only).
            // v10 -> v11: no schema change (meal-card page layout fix only).
            // v9 -> v10: no schema change (meal-card auto re-login
            // credentials live encrypted in SharedPreferences +
            // AndroidKeyStore, never in the database).
            // v8 -> v9: no schema change (accessibility prototype is
            // code-only; its diagnostic log lives in SharedPreferences).
            // v7 -> v8: no schema change (keep-alive/status-card fixes
            // are code-only; listener connect timestamps live in
            // SharedPreferences, not the database).
            // v6 -> v7: no schema change and NO category rewrite. Two-level
            // categories ("餐饮-外卖") live in the same TEXT column; legacy
            // one-level values ("餐饮") stay as-is and CategoryLogic.topLevel
            // groups both together in stats. Income placeholders
            // （待填付款方） are just title text, like expense ones.
            // v5 -> v6: no schema change (status card is code-only).
            // v4 -> v5: no schema change (bill-import payee backfill is code-only).
            // v3 -> v4: no schema change (homepage auto-click / redaction / ICBC label are code-only).
            // v2 -> v3: no schema change (银行卡 is just a new source value,
            // merge/stats logic lives in code); column checks below also
            // cover a direct v1 -> v3 upgrade.
            // v1 -> v2: add note column (category already existed in v1 schema;
            // add defensively in case of any variant).
            if (!columnExists(db, "txs", "note")) {
                db.execSQL("ALTER TABLE txs ADD COLUMN note TEXT DEFAULT ''");
            }
            if (!columnExists(db, "txs", "category")) {
                db.execSQL("ALTER TABLE txs ADD COLUMN category TEXT DEFAULT ''");
            }
        }
    }

    /**
     * v14: reclassify stock campus-card canteen defaults by meal time.
     * Only rows matching MealInference.shouldMigrate are touched.
     * @return number of rows updated (logged by onUpgrade).
     */
    private int migrateMealCategories(SQLiteDatabase db) {
        if (!columnExists(db, "txs", "category")) return 0;
        List<long[]> rows = new ArrayList<>(); // {id, ts}
        Cursor c = db.query("txs", new String[]{"id", "ts"},
                "source=? AND direction=? AND category IN (?,?)",
                new String[]{SRC_CARD, DIR_OUT, "餐饮-正餐", "餐饮"},
                null, null, null);
        while (c.moveToNext()) rows.add(new long[]{c.getLong(0), c.getLong(1)});
        c.close();
        int n = 0;
        for (long[] r : rows) {
            ContentValues v = new ContentValues();
            v.put("category", MealInference.categoryForTs(r[1]));
            n += db.update("txs", v, "id=?", new String[]{String.valueOf(r[0])});
        }
        return n;
    }

    private boolean columnExists(SQLiteDatabase db, String table, String col) {
        Cursor c = db.rawQuery("PRAGMA table_info(" + table + ")", null);
        try {
            while (c.moveToNext()) {
                if (col.equals(c.getString(1))) return true;
            }
            return false;
        } finally {
            c.close();
        }
    }

    public static String dedupKey(String source, long ts, long amountCents, String title) {
        return MergeLogic.dedupKey(source, ts, amountCents, title);
    }

    /** @return true if inserted, false if duplicate (ignored). */
    public boolean insert(String source, long amountCents, String direction, String title, long ts, String category) {
        return insert(source, amountCents, direction, title, ts, category, "");
    }

    public boolean insert(String source, long amountCents, String direction, String title, long ts, String category, String note) {
        ContentValues v = new ContentValues();
        v.put("source", source);
        v.put("amount_cents", amountCents);
        v.put("direction", direction);
        v.put("title", title == null ? "" : title);
        v.put("ts", ts);
        v.put("category", category == null ? "" : category);
        v.put("note", note == null ? "" : note);
        v.put("dedup", dedupKey(source, ts, amountCents, title));
        long id = getWritableDatabase().insertWithOnConflict("txs", null, v, SQLiteDatabase.CONFLICT_IGNORE);
        return id != -1;
    }

    /** Update every editable field of an existing row. Dedup key is recomputed;
     *  on a clash with another row it is made unique with an id suffix so the edit never fails. */
    public void update(Tx t) {
        ContentValues v = new ContentValues();
        v.put("source", t.source);
        v.put("amount_cents", t.amountCents);
        v.put("direction", t.direction);
        v.put("title", t.title == null ? "" : t.title);
        v.put("ts", t.ts);
        v.put("category", t.category == null ? "" : t.category);
        v.put("note", t.note == null ? "" : t.note);
        v.put("book_id", t.bookId <= 0 ? 1 : t.bookId);
        v.put("account_id", t.accountId);
        v.put("tags", t.tags == null ? "" : t.tags);
        v.put("flags", t.flags);
        v.put("reimburse_status", t.reimburseStatus);
        v.put("image_path", t.imagePath == null ? "" : t.imagePath);
        v.put("tx_type", t.txType == null || t.txType.isEmpty() ? t.direction : t.txType);
        v.put("dedup", dedupKey(t.source, t.ts, t.amountCents, t.title));
        SQLiteDatabase db = getWritableDatabase();
        int n = db.updateWithOnConflict("txs", v, "id=?",
                new String[]{String.valueOf(t.id)}, SQLiteDatabase.CONFLICT_IGNORE);
        if (n == 0) {
            v.put("dedup", dedupKey(t.source, t.ts, t.amountCents, t.title) + "#" + t.id);
            db.update("txs", v, "id=?", new String[]{String.valueOf(t.id)});
        }
    }

    public Tx getById(long id) {
        Cursor c = getReadableDatabase().query("txs",
                TX_COLS,
                "id=?", new String[]{String.valueOf(id)}, null, null, null);
        Tx t = null;
        if (c.moveToFirst()) t = read(c);
        c.close();
        return t;
    }

    public static final String[] TX_COLS = {"id", "source", "amount_cents", "direction", "title", "ts", "category", "note",
            "book_id", "account_id", "tags", "flags", "reimburse_status", "image_path", "tx_type"};

    private Tx read(Cursor c) {
        Tx t = new Tx();
        t.id = c.getLong(0);
        t.source = c.getString(1);
        t.amountCents = c.getLong(2);
        t.direction = c.getString(3);
        t.title = c.getString(4);
        t.ts = c.getLong(5);
        t.category = c.isNull(6) ? "" : c.getString(6);
        t.note = c.isNull(7) ? "" : c.getString(7);
        if (c.getColumnCount() > 8) {
            t.bookId = c.isNull(8) ? 1 : c.getLong(8);
            t.accountId = c.isNull(9) ? 0 : c.getLong(9);
            t.tags = c.isNull(10) ? "" : c.getString(10);
            t.flags = c.isNull(11) ? 0 : c.getInt(11);
            t.reimburseStatus = c.isNull(12) ? 0 : c.getInt(12);
            t.imagePath = c.isNull(13) ? "" : c.getString(13);
            t.txType = c.isNull(14) || c.getString(14).isEmpty() ? t.direction : c.getString(14);
        }
        return t;
    }

    public List<Tx> list(String sourceFilter, int limit) {
        return list(sourceFilter, null, limit);
    }

    /** sourceFilter/directionFilter null or 全部 = no filter on that axis. */
    public List<Tx> list(String sourceFilter, String directionFilter, int limit) {
        List<Tx> out = new ArrayList<>();
        StringBuilder selB = new StringBuilder();
        List<String> argList = new ArrayList<>();
        if (sourceFilter != null && !"全部".equals(sourceFilter)) {
            selB.append("source=?");
            argList.add(sourceFilter);
        }
        if (directionFilter != null && !"全部".equals(directionFilter)) {
            if (selB.length() > 0) selB.append(" AND ");
            selB.append("direction=?");
            argList.add(directionFilter);
        }
        String sel = selB.length() == 0 ? null : selB.toString();
        String[] args = argList.isEmpty() ? null : argList.toArray(new String[0]);
        Cursor c = getReadableDatabase().query("txs",
                TX_COLS,
                sel, args, null, null, "ts DESC", limit > 0 ? String.valueOf(limit) : null);
        while (c.moveToNext()) out.add(read(c));
        c.close();
        return out;
    }

    public void delete(long id) {
        getWritableDatabase().delete("txs", "id=?", new String[]{String.valueOf(id)});
    }

    private static long monthStart() {
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.DAY_OF_MONTH, 1);
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        return cal.getTimeInMillis();
    }

    /** Sum (cents) for current calendar month, EXCLUDING 充值/内部转账
     *  (transfers, not 收支）. source==null means all sources. */
    public long sumThisMonth(String source, String direction) {
        String sql = "SELECT COALESCE(SUM(amount_cents),0) FROM txs WHERE ts>=? AND direction=?"
                + " AND COALESCE(category,'')<>'充值' AND COALESCE(category,'') NOT LIKE '充值-%'"
                + " AND COALESCE(category,'')<>'内部转账' AND COALESCE(category,'') NOT LIKE '内部转账-%'";
        String[] args;
        if (source != null) {
            sql += " AND source=?";
            args = new String[]{String.valueOf(monthStart()), direction, source};
        } else {
            args = new String[]{String.valueOf(monthStart()), direction};
        }
        Cursor c = getReadableDatabase().rawQuery(sql, args);
        long v = 0;
        if (c.moveToFirst()) v = c.getLong(0);
        c.close();
        return v;
    }

    /** This month's totals grouped by category for one direction, largest first. */
    public Map<String, Long> sumThisMonthByCategory(String direction) {
        Map<String, Long> out = new LinkedHashMap<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT COALESCE(NULLIF(category,''),'其他'), COALESCE(SUM(amount_cents),0) FROM txs " +
                        "WHERE ts>=? AND direction=? AND COALESCE(category,'')<>'充值' AND COALESCE(category,'') NOT LIKE '充值-%'"
                + " AND COALESCE(category,'')<>'内部转账' AND COALESCE(category,'') NOT LIKE '内部转账-%' GROUP BY 1 ORDER BY 2 DESC",
                new String[]{String.valueOf(monthStart()), direction});
        while (c.moveToNext()) out.put(c.getString(0), c.getLong(1));
        c.close();
        return out;
    }

    /** This month's 充值 total (money into the card), shown separately, not in 收支. */
    public long sumThisMonthRecharge() {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT COALESCE(SUM(amount_cents),0) FROM txs WHERE ts>=? AND category='充值' AND direction=?",
                new String[]{String.valueOf(monthStart()), DIR_IN});
        long v = 0;
        if (c.moveToFirst()) v = c.getLong(0);
        c.close();
        return v;
    }

    public static long monthStartTs() {
        return monthStart();
    }

    /** All of this month's entries as pure-logic entries (for StatsLogic). */
    public List<MergeLogic.Entry> listThisMonthEntries() {
        List<MergeLogic.Entry> out = new ArrayList<>();
        Cursor c = getReadableDatabase().query("txs",
                TX_COLS,
                "ts>=?", new String[]{String.valueOf(monthStart())}, null, null, "ts DESC");
        while (c.moveToNext()) {
            Tx t = read(c);
            MergeLogic.Entry e = new MergeLogic.Entry(t.source, t.amountCents, t.direction,
                    t.title, t.ts, t.category, t.note);
            e.id = t.id;
            out.add(e);
        }
        c.close();
        return out;
    }

    /**
     * Insert a notification-sourced entry applying the v3 merge rule
     * (see MergeLogic): an Alipay/WeChat 待填收款方 placeholder and a bank
     * 动账通知 with the merchant (or vice versa) become ONE entry.
     * Meal-card entries are never merge candidates.
     */
    public MergeLogic.Result insertNotification(MergeLogic.Entry incoming) {
        // candidates: same amount+direction within the merge window, not 饭卡;
        // plus any exact-dedup row (same source/minute/amount/title)
        List<MergeLogic.Entry> store = new ArrayList<>();
        Cursor c = getReadableDatabase().query("txs",
                TX_COLS,
                "amount_cents=? AND direction=? AND ts>=? AND ts<=? AND source<>?",
                new String[]{String.valueOf(incoming.amountCents), incoming.direction,
                        String.valueOf(incoming.ts - MergeLogic.MERGE_WINDOW_MS),
                        String.valueOf(incoming.ts + MergeLogic.MERGE_WINDOW_MS), SRC_CARD},
                null, null, "ts DESC");
        while (c.moveToNext()) {
            Tx t = read(c);
            MergeLogic.Entry e = new MergeLogic.Entry(t.source, t.amountCents, t.direction,
                    t.title, t.ts, t.category, t.note);
            e.id = t.id;
            store.add(e);
        }
        c.close();

        MergeLogic.Result r = MergeLogic.apply(store, incoming);
        switch (r) {
            case INSERTED: {
                boolean ok = insert(incoming.source, incoming.amountCents, incoming.direction,
                        incoming.title, incoming.ts, incoming.category, incoming.note);
                return ok ? MergeLogic.Result.INSERTED : MergeLogic.Result.DUPLICATE;
            }
            case MERGED_UPDATED:
            case SKIPPED_HAS_MERCHANT: {
                // persist the (possibly note/title-updated) candidate entry
                for (MergeLogic.Entry e : store) {
                    if (e.id > 0) {
                        Tx t = new Tx();
                        t.id = e.id;
                        t.source = e.source;
                        t.amountCents = e.amountCents;
                        t.direction = e.direction;
                        t.title = e.title;
                        t.ts = e.ts;
                        t.category = e.category;
                        t.note = e.note;
                        Tx old = getById(t.id);
                        if (old != null) { t.bookId = old.bookId; t.accountId = old.accountId;
                            t.tags = old.tags; t.flags = old.flags;
                            t.reimburseStatus = old.reimburseStatus;
                            t.imagePath = old.imagePath; t.txType = old.txType; }
                        update(t);
                    }
                }
                return r;
            }
            default:
                return r; // DUPLICATE
        }
    }

    /**
     * Import one WeChat/Alipay bill-file row applying the v5 payee-backfill
     * rule (see ImportMergeLogic): a CSV row with a real merchant fills in a
     * nearby 待填收款方 placeholder (same source/amount/direction, ≤15 min,
     * closest in time) instead of inserting a duplicate. Meal-card rows and
     * rows without a merchant fall back to plain dedup/insert.
     */
    public ImportMergeLogic.Outcome importBillRow(String source, long amountCents, String direction,
                                                  String title, long ts, String category) {
        MergeLogic.Entry csv = new MergeLogic.Entry(source, amountCents, direction,
                title, ts, category, "");
        // Candidates: same source+amount+direction within the backfill window.
        // (Any exact-dedup row shares source/amount/direction/minute, so it
        // is necessarily inside this window too.)
        List<MergeLogic.Entry> store = new ArrayList<>();
        Cursor c = getReadableDatabase().query("txs",
                TX_COLS,
                "source=? AND amount_cents=? AND direction=? AND ts>=? AND ts<=?",
                new String[]{source, String.valueOf(amountCents), direction,
                        String.valueOf(ts - ImportMergeLogic.WINDOW_MS),
                        String.valueOf(ts + ImportMergeLogic.WINDOW_MS)},
                null, null, "ts ASC");
        while (c.moveToNext()) {
            Tx t = read(c);
            MergeLogic.Entry e = new MergeLogic.Entry(t.source, t.amountCents, t.direction,
                    t.title, t.ts, t.category, t.note);
            e.id = t.id;
            store.add(e);
        }
        c.close();

        ImportMergeLogic.Result r = ImportMergeLogic.apply(store, csv);
        switch (r.outcome) {
            case MERGED_UPDATED: {
                MergeLogic.Entry e = r.mergedEntry;
                Tx t = new Tx();
                t.id = e.id;
                t.source = e.source;
                t.amountCents = e.amountCents;
                t.direction = e.direction;
                t.title = e.title;
                t.ts = e.ts;
                t.category = e.category;
                t.note = e.note;
                Tx old2 = getById(t.id);
                if (old2 != null) { t.bookId = old2.bookId; t.accountId = old2.accountId;
                    t.tags = old2.tags; t.flags = old2.flags;
                    t.reimburseStatus = old2.reimburseStatus;
                    t.imagePath = old2.imagePath; t.txType = old2.txType; }
                update(t);
                return ImportMergeLogic.Outcome.MERGED_UPDATED;
            }
            case INSERTED: {
                String cat = ImportMergeLogic.guessCategory(title, category, direction, ts);
                boolean ok = insert(source, amountCents, direction, title, ts, cat);
                return ok ? ImportMergeLogic.Outcome.INSERTED
                        : ImportMergeLogic.Outcome.DUPLICATE;
            }
            default:
                return ImportMergeLogic.Outcome.DUPLICATE;
        }
    }

    /**
     * Most recent non-empty category used for this exact merchant/payer
     * title and direction (v9 accessibility recognition: the user's own
     * past classification, including manual corrections, beats keyword
     * inference). Returns null when the merchant was never recorded.
     */
    public String latestCategoryForTitle(String title, String direction) {
        if (title == null || title.trim().isEmpty()) return null;
        Cursor c = getReadableDatabase().query("txs",
                new String[]{"category"},
                "title=? AND direction=? AND category IS NOT NULL AND category<>''",
                new String[]{title.trim(), direction},
                null, null, "ts DESC", "1");
        String cat = null;
        if (c.moveToFirst()) cat = c.getString(0);
        c.close();
        return cat;
    }

    public static String fmt(long cents) {
        return "¥" + String.format(java.util.Locale.CHINA, "%,.2f", cents / 100.0);
    }
}
