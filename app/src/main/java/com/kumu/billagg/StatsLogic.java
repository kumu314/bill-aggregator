package com.kumu.billagg;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure-Java monthly statistics (v3, extended v7).
 *
 * 充值 and 内部转账 entries are EXCLUDED from 总支出/总收入 and per-source
 * totals: recharging the campus card (or moving money between own accounts)
 * is a transfer, so counting it AND the later meal consumption would
 * double-count. Recharge/internal amounts are reported separately
 * （不计入收支）. Such entries stay visible in 明细 with their category.
 *
 * v23: category totals group by display 一级 (CategoryLogic.aggregateKey),
 * so new two-level categories （餐饮-外卖） and legacy rows （餐饮）
 * aggregate into the same 三餐 bucket. Category maps are sorted largest
 * first for the overview ranking.
 */
public class StatsLogic {

    public static final String CAT_RECHARGE = "充值";

    public static class Stats {
        public long totalOut;
        public long totalIn;
        public long recharge; // 充值 income side (money into the card), not in totals
        public long internal; // 内部转账 income side, not in totals
        public Map<String, long[]> bySource = new LinkedHashMap<>(); // source -> {out, in}
        public Map<String, Long> outByCategory = new LinkedHashMap<>(); // 一级 -> cents, desc
        public Map<String, Long> inByCategory = new LinkedHashMap<>();  // 一级 -> cents, desc
    }

    public static Stats compute(List<MergeLogic.Entry> entries, long monthStartTs) {
        Stats s = new Stats();
        Map<String, Long> outCat = new LinkedHashMap<>();
        Map<String, Long> inCat = new LinkedHashMap<>();
        for (MergeLogic.Entry e : entries) {
            if (e == null || e.ts < monthStartTs) continue;
            boolean income = "收入".equals(e.direction);
            if (CategoryLogic.isExcludedFromStats(e.category)) {
                if (income) {
                    if (CAT_RECHARGE.equals(CategoryLogic.topLevel(e.category))) s.recharge += e.amountCents;
                    else s.internal += e.amountCents;
                }
                continue; // never counted in 收支 totals, either direction
            }
            long[] pair = s.bySource.get(e.source);
            if (pair == null) {
                pair = new long[2];
                s.bySource.put(e.source, pair);
            }
            String top = CategoryLogic.aggregateKey(e.category);
            if (income) {
                s.totalIn += e.amountCents;
                pair[1] += e.amountCents;
                add(inCat, top, e.amountCents);
            } else {
                s.totalOut += e.amountCents;
                pair[0] += e.amountCents;
                add(outCat, top, e.amountCents);
            }
        }
        s.outByCategory = sortedDesc(outCat);
        s.inByCategory = sortedDesc(inCat);
        return s;
    }

    private static void add(Map<String, Long> m, String k, long v) {
        Long cur = m.get(k);
        m.put(k, (cur == null ? 0 : cur) + v);
    }

    private static Map<String, Long> sortedDesc(Map<String, Long> m) {
        List<Map.Entry<String, Long>> list = new ArrayList<>(m.entrySet());
        Collections.sort(list, (a, b) -> Long.compare(b.getValue(), a.getValue()));
        Map<String, Long> out = new LinkedHashMap<>();
        for (Map.Entry<String, Long> e : list) out.put(e.getKey(), e.getValue());
        return out;
    }
}
