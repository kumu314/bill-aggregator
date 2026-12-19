import com.kumu.billagg.*;
import java.util.*;

/** v24: subscriptions, AA splits, credit, forecast, spendable, health, anomaly. */
public class TestV24 {
    static int pass = 0, fail = 0;
    static void ok(boolean c, String name) {
        if (c) pass++; else { fail++; System.out.println("FAIL " + name); }
    }
    static void eq(String name, long exp, long act) {
        ok(exp == act, name + " exp=" + exp + " act=" + act);
    }
    public static void main(String[] args) {
        long now = System.currentTimeMillis();
        long day = 86400000L;
        // subscription cost normalisation
        eq("monthly cost", 1500, FeatureLogic.subMonthlyCost(1500, "monthly"));
        eq("yearly->monthly", 1000, FeatureLogic.subMonthlyCost(12000, "yearly"));
        eq("quarterly->monthly", 1000, FeatureLogic.subMonthlyCost(3000, "quarterly"));
        eq("weekly->monthly", 4333, FeatureLogic.subMonthlyCost(1000, "weekly"));
        eq("yearly cost", 18000, FeatureLogic.subYearlyCost(1500, "monthly"));
        eq("zero cost", 0, FeatureLogic.subMonthlyCost(0, "monthly"));
        // next renewal advances past dates
        long past = now - 65 * day;
        long next = FeatureLogic.nextRenewal(past, "monthly", now);
        ok(next >= FeatureLogic.startOfDay(now), "nextRenewal future");
        ok(FeatureLogic.daysUntil(next, now) <= 31, "nextRenewal within a month");
        eq("nextRenewal zero", 0, FeatureLogic.nextRenewal(0, "monthly", now));
        ok(FeatureLogic.dueSoon(now + 2 * day, now, 3), "dueSoon 2d");
        ok(!FeatureLogic.dueSoon(now + 5 * day, now, 3), "not dueSoon 5d");
        ok(FeatureLogic.dueSoon(now, now, 3), "dueSoon today");
        // detection: monthly repeat
        List<FeatureLogic.Hist> hist = new ArrayList<>();
        hist.add(new FeatureLogic.Hist("网易云音乐会员", 1500, now - 60 * day));
        hist.add(new FeatureLogic.Hist("网易云音乐会员", 1500, now - 30 * day));
        hist.add(new FeatureLogic.Hist("网易云音乐会员", 1500, now - 1 * day));
        hist.add(new FeatureLogic.Hist("食堂午餐", 1200, now - 2 * day));
        hist.add(new FeatureLogic.Hist("食堂午餐", 1300, now - 1 * day));
        hist.add(new FeatureLogic.Hist("爱奇艺会员", 2500, now - 3 * day));
        List<FeatureLogic.Suggestion> sug = FeatureLogic.detectSubscriptions(
                hist, new ArrayList<>(), now);
        ok(sug.size() == 2, "suggestions=2 got " + sug.size());
        boolean foundMusic = false, foundIqiyi = false;
        for (FeatureLogic.Suggestion s : sug) {
            if (s.name.contains("网易云")) { foundMusic = true; eq("music count", 3, s.count); }
            if (s.name.contains("爱奇艺")) foundIqiyi = true;
        }
        ok(foundMusic, "detect monthly repeat");
        ok(foundIqiyi, "detect keyword single");
        List<FeatureLogic.Suggestion> sug2 = FeatureLogic.detectSubscriptions(
                hist, Arrays.asList("网易云音乐会员"), now);
        ok(sug2.size() == 1, "tracked excluded got " + sug2.size());
        ok(FeatureLogic.looksLikeSubscription("ChatGPT Plus 订阅"), "keyword chatgpt");
        ok(!FeatureLogic.looksLikeSubscription("食堂午餐"), "keyword canteen no");
        // AA splits
        long[] eq3 = FeatureLogic.equalShares(10000, 3);
        eq("equal share sum", 10000, eq3[0] + eq3[1] + eq3[2]);
        eq("equal share remainder first", 3334, eq3[0]);
        eq("equal share last", 3333, eq3[2]);
        ok(FeatureLogic.equalShares(100, 0).length == 0, "equal zero people");
        ok(FeatureLogic.customSharesValid(10000, new long[]{5000, 3000, 2000}), "custom valid");
        ok(!FeatureLogic.customSharesValid(10000, new long[]{5000, 3000}), "custom invalid sum");
        ok(!FeatureLogic.customSharesValid(10000, new long[]{11000, -1000}), "custom negative");
        long[] nets = FeatureLogic.splitNets(9000, 0, new long[]{3000, 3000, 3000});
        eq("payer net", 6000, nets[0]);
        eq("other net", -3000, nets[1]);
        eq("receivable", 6000, FeatureLogic.receivable(9000, 0, new long[]{3000, 3000, 3000}));
        // credit cards
        eq("credit available", 70000, FeatureLogic.creditAvailable(100000, 30000));
        eq("credit available floor", 0, FeatureLogic.creditAvailable(100000, 150000));
        ok(Math.abs(FeatureLogic.creditUtilization(100000, 30000) - 30) < 0.01, "utilization 30");
        ok(FeatureLogic.creditUtilization(0, 100) == 0, "utilization no limit");
        long repay = FeatureLogic.nextDayOfMonth(10, now);
        ok(repay >= FeatureLogic.startOfDay(now), "repay future/today");
        Calendar rc = Calendar.getInstance(); rc.setTimeInMillis(repay);
        eq("repay day", 10, rc.get(Calendar.DAY_OF_MONTH));
        long feb = FeatureLogic.nextDayOfMonth(31,
                new GregorianCalendar(2027, 1, 1).getTimeInMillis());
        Calendar fc = Calendar.getInstance(); fc.setTimeInMillis(feb);
        eq("repay day clamp feb", 28, fc.get(Calendar.DAY_OF_MONTH));
        // forecast
        List<FeatureLogic.FlowEvent> events = new ArrayList<>();
        events.add(new FeatureLogic.FlowEvent(now + 2 * day, -5000, "订阅"));
        events.add(new FeatureLogic.FlowEvent(now + 5 * day, 20000, "生活费"));
        long[] daily = FeatureLogic.forecastDaily(10000, events, now, 30);
        eq("forecast len", 30, daily.length);
        eq("forecast day0", 10000, daily[0]);
        eq("forecast day2", 5000, daily[2]);
        eq("forecast day5", 25000, daily[5]);
        eq("forecast min", 5000, FeatureLogic.forecastMin(daily));
        eq("forecast min day", 2, FeatureLogic.forecastMinDay(daily));
        long[] daily90 = FeatureLogic.forecastDaily(10000, events, now, 90);
        eq("forecast 90 len", 90, daily90.length);
        // spendable
        eq("spendable", 30000, FeatureLogic.spendable(100000, 40000, 20000, 10000));
        eq("spendable negative", -10000, FeatureLogic.spendable(50000, 40000, 20000, 0));
        eq("spendable per day", 1000, FeatureLogic.spendablePerDay(30000, 30));
        eq("spendable per day zero days", 30000, FeatureLogic.spendablePerDay(30000, 0));
        // health score
        int good = FeatureLogic.healthScore(0.3, 0.8, 0, 14);
        ok(good >= 85, "health good " + good);
        int bad = FeatureLogic.healthScore(-0.2, 1.5, 0.9, 0);
        ok(bad < 50, "health bad " + bad);
        int mid = FeatureLogic.healthScore(0.1, 0, 0.2, 7);
        ok(mid > bad && mid < good, "health mid " + mid);
        ok("优秀".equals(FeatureLogic.healthLabel(90)), "label excellent");
        ok("需注意".equals(FeatureLogic.healthLabel(30)), "label warn");
        // anomaly
        ok(FeatureLogic.isAnomaly(60000, 1000), "anomaly abs 600");
        ok(FeatureLogic.isAnomaly(4000, 1000), "anomaly 4x avg");
        ok(!FeatureLogic.isAnomaly(2500, 1000), "not anomaly 2.5x");
        ok(!FeatureLogic.isAnomaly(4000, 0), "no history no anomaly under 500");
        eq("avg single", 1500, FeatureLogic.averageSingle(Arrays.asList(1000L, 2000L)));
        eq("avg empty", 0, FeatureLogic.averageSingle(new ArrayList<>()));
        ok(FeatureLogic.isDuplicateSuspect("奶茶", 1500, now, "奶茶", 1500, now + 5 * 60000),
                "duplicate suspect 5min");
        ok(!FeatureLogic.isDuplicateSuspect("奶茶", 1500, now, "奶茶", 1500, now + 60 * 60000),
                "not duplicate 60min");
        ok(!FeatureLogic.isDuplicateSuspect("奶茶", 1500, now, "咖啡", 1500, now + 60000),
                "not duplicate diff title");
        ok(!FeatureLogic.isDuplicateSuspect("奶茶", 1500, now, "奶茶", 1600, now + 60000),
                "not duplicate diff amount");
        System.out.println("TestV24: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
