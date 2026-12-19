import com.kumu.billagg.*;
import java.util.*;

public class TestV18 {
    static int pass = 0, fail = 0;
    static void ok(boolean c, String name) {
        if (c) pass++; else { fail++; System.out.println("FAIL " + name); }
    }
    public static void main(String[] args) {
        // wallpaper modes
        ok(WallpaperLogic.normalizeMode(null).equals("daily"), "default daily");
        ok(WallpaperLogic.normalizeMode("custom").equals("custom"), "custom mode");
        ok(WallpaperLogic.normalizeMode("builtin").equals("builtin"), "builtin mode");
        ok(WallpaperLogic.normalizeMode("junk").equals("daily"), "junk->daily");
        ok(WallpaperLogic.modeLabel("daily").equals("每日随机"), "label daily");
        ok(WallpaperLogic.modeLabel("custom").equals("自定义图片"), "label custom");
        // date seed / cache naming
        Calendar c = Calendar.getInstance();
        c.set(2026, 11, 18, 12, 0, 0);
        ok(WallpaperLogic.dateKey(c.getTimeInMillis()).equals("20261218"), "dateKey");
        ok(WallpaperLogic.seedForDate("20261218").equals("billagg-20261218"), "seed");
        ok(WallpaperLogic.cacheFileName("20261218", "").equals("wallpaper-20261218.jpg"), "cache name");
        ok(WallpaperLogic.cacheFileName("20261218", "a/b").equals("wallpaper-20261218-ab.jpg"), "cache suffix sanitized");
        ok(WallpaperLogic.isWallpaperFile("wallpaper-20261218.jpg"), "is wallpaper");
        ok(!WallpaperLogic.isWallpaperFile("custom.jpg"), "custom not pruned");
        // fetch decision: same day no repeat, force always, non-daily never
        ok(WallpaperLogic.shouldFetch("daily", "", "20261218", false), "first fetch");
        ok(!WallpaperLogic.shouldFetch("daily", "20261218", "20261218", false), "same day skip");
        ok(WallpaperLogic.shouldFetch("daily", "20261217", "20261218", false), "new day fetch");
        ok(WallpaperLogic.shouldFetch("daily", "20261218", "20261218", true), "force fetch");
        ok(!WallpaperLogic.shouldFetch("custom", "", "20261218", true), "custom no fetch");
        ok(!WallpaperLogic.shouldFetch("builtin", "", "20261218", true), "builtin no fetch");
        // Bing parse + shrink
        String json = "{\"images\":[{\"url\":\"/th?id=OHR.Test_1920x1080.jpg&rf=x\","
                + "\"copyright\":\"雪山 (© Test)\"}]}";
        String url = WallpaperLogic.bingImageUrl(json);
        ok(url != null && url.startsWith("https://www.bing.com/th?id="), "bing url abs");
        ok(url.contains("1080x720") && !url.contains("1920"), "bing shrink 1080");
        ok(WallpaperLogic.bingCopyright(json).contains("雪山"), "bing copyright");
        ok(WallpaperLogic.bingImageUrl("{}") == null, "bing empty null");
        ok(WallpaperLogic.bingImageUrl(null) == null, "bing null");
        ok(WallpaperLogic.bingApiUrl(99).contains("idx=7"), "bing idx clamp");
        ok(WallpaperLogic.picsumUrl("billagg-20261218")
                .equals("https://picsum.photos/seed/billagg-20261218/1080/720"), "picsum seed url");
        // prune keep newest 5
        List<String> names = Arrays.asList("wallpaper-20261210.jpg","wallpaper-20261211.jpg",
                "wallpaper-20261212.jpg","wallpaper-20261213.jpg","wallpaper-20261214.jpg",
                "wallpaper-20261215.jpg","wallpaper-20261216.jpg","other.txt");
        List<String> prune = WallpaperLogic.pruneList(names, 5);
        ok(prune.size() == 2 && prune.contains("wallpaper-20261210.jpg"), "prune oldest");
        ok(WallpaperLogic.scaledHeight(2160, 1440, 1080) == 720, "scaled height");
        ok(WallpaperLogic.scaledHeight(800, 600, 1080) == 600, "no upscale");
        // calculator
        ok(CalcLogic.evaluate("12.5") == 12.5, "plain number");
        ok(CalcLogic.evaluate("10+5") == 15, "add");
        ok(CalcLogic.evaluate("10-3.5") == 6.5, "sub");
        ok(CalcLogic.evaluate("3×4") == 12, "mul");
        ok(CalcLogic.evaluate("10÷4") == 2.5, "div");
        ok(CalcLogic.evaluate("2+3×4") == 14, "precedence");
        ok(CalcLogic.evaluate("20-8÷2") == 16, "precedence2");
        ok(Double.isNaN(CalcLogic.evaluate("5÷0")), "div0 nan");
        ok(Double.isNaN(CalcLogic.evaluate("abc")), "junk nan");
        ok(Double.isNaN(CalcLogic.evaluate("")), "empty nan");
        ok(Double.isNaN(CalcLogic.evaluate("3+")), "trailing op nan");
        ok(CalcLogic.formatResult(2.50).equals("2.5"), "format trim");
        ok(CalcLogic.formatResult(15).equals("15"), "format int");
        ok(CalcLogic.appendKey("12", "+").equals("12+"), "append op");
        ok(CalcLogic.appendKey("12+", "×").equals("12×"), "replace op");
        ok(CalcLogic.appendKey("1.23", "4").equals("1.23"), "2 decimals cap");
        ok(CalcLogic.appendKey("1.2+3.45", "6").equals("1.2+3.45"), "segment decimals cap");
        ok(CalcLogic.appendKey("12", "⌫").equals("1"), "backspace");
        ok(CalcLogic.appendKey("", ".").equals("0."), "dot start");
        ok(CalcLogic.appendKey("0", "5").equals("5"), "leading zero");
        ok(CalcLogic.hasOperator("3+4") && !CalcLogic.hasOperator("34"), "hasOperator");
        // drawer/search summary logic reuse: sums via ReplicaLogic
        ReplicaLogic.Summary sm = ReplicaLogic.summarize(
                new double[]{10, 20, 5}, new String[]{"支出","支出","收入"});
        ok(sm.count == 3 && sm.totalExpense == 30 && sm.totalIncome == 5 && sm.balance == -25,
                "search summary");
        ok(DesignTokens.COVER_HEIGHT_DP == 260, "cover 260 v18");
        System.out.println("TestV18: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
