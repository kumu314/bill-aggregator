import com.kumu.billagg.DesignTokens;
import com.kumu.billagg.FeatureLogic;
import java.nio.file.Files;
import java.nio.file.Paths;

/** v25 organic integration: tokens, drawer IA, names, health parts,
 *  layout budgets at 360dp / fontScale 1.3, source audit. */
public class TestV25 {
    static int passed = 0;
    static void ok(boolean c, String name) {
        if (!c) throw new AssertionError("FAIL: " + name);
        passed++;
    }
    public static void main(String[] a) throws Exception {
        // v25 tokens sit on the v21 grid / type scale
        ok(DesignTokens.SUMMARY_AMOUNT_SP == 28, "summary amount 28");
        ok(DesignTokens.SUMMARY_AMOUNT_SP < DesignTokens.COVER_AMOUNT_SP, "summary < cover");
        ok(DesignTokens.GROUP_LABEL_SP == DesignTokens.SECTION_EYEBROW_SP, "group label = eyebrow 12 (v37)");
        ok(DesignTokens.ICON_CIRCLE_DP == 32, "icon slot 32 (v37 no disc)");
        ok(DesignTokens.TODO_ROW_DP == DesignTokens.DRAWER_ROW_DP, "todo row = drawer row 52");
        ok(DesignTokens.TODO_ROW_DP >= DesignTokens.TOUCH_MIN_DP, "todo row touch");
        ok(DesignTokens.GAUGE_DP == 84, "gauge 84");
        ok(DesignTokens.BADGE_RADIUS_DP == DesignTokens.RADIUS_PILL_DP, "badge pill (v37)");
        int[] grid = {DesignTokens.ICON_CIRCLE_DP, DesignTokens.TODO_ROW_DP,
            DesignTokens.GAUGE_DP, DesignTokens.CARD_RADIUS_DP,
            DesignTokens.CARD_PADDING_DP, DesignTokens.CARD_GAP_DP};
        for (int v : grid) ok(v % 4 == 0, "grid4 " + v);

        // drawer IA: five groups in order
        ok(DesignTokens.DRAWER_GROUPS.length == 5, "five drawer groups");
        String[] want = {"账本", "计划", "往来", "资产", "系统"};
        for (int i = 0; i < want.length; i++)
            ok(want[i].equals(DesignTokens.DRAWER_GROUPS[i]), "group " + i);

        // plain feature names, no marketing words
        ok(DesignTokens.FEATURE_NAMES.length == 3, "three feature names");
        ok("订阅".equals(DesignTokens.FEATURE_NAMES[0]), "name sub");
        ok("AA分账".equals(DesignTokens.FEATURE_NAMES[1]), "name aa");
        ok("信用卡".equals(DesignTokens.FEATURE_NAMES[2]), "name card");
        for (String n : DesignTokens.FEATURE_NAMES) {
            ok(!n.contains("管家"), "no guanjia " + n);
            ok(n.length() <= 4, "short name " + n);
        }

        // chart / entry semantics are named tokens, night-consistent
        ok(DesignTokens.ENTRY_BG == DesignTokens.NIGHT.bg, "entry bg = night bg");
        ok(DesignTokens.ENTRY_CARD == DesignTokens.NIGHT.card, "entry card = night card");
        ok(DesignTokens.ENTRY_GRAY == DesignTokens.NIGHT.muted, "entry gray = night muted");
        ok(DesignTokens.ENTRY_BLUE == DesignTokens.NIGHT.primaryText, "entry blue = primaryText");
        ok(DesignTokens.SERIES_COLORS.length == 8, "series colours 8");
        ok(DesignTokens.SERIES_COLORS[0] == DesignTokens.LIGHT.primary, "series teal first");

        // menu colours: distinct accents, unknown falls back to muted
        int muted = 0xFF98989F, primary = 0xFF409CFF;
        ok(DesignTokens.menuColor("订阅", true, primary, muted)
                != DesignTokens.menuColor("信用卡", true, primary, muted), "menu sub!=card");
        ok(DesignTokens.menuColor("AA分账", true, primary, muted)
                != DesignTokens.menuColor("订阅", true, primary, muted), "menu aa!=sub");
        ok(DesignTokens.menuColor("我的账本", true, primary, muted) == primary, "menu book primary");
        ok(DesignTokens.menuColor("不存在的入口", true, primary, muted) == muted, "menu fallback");
        ok(DesignTokens.menuColor(null, true, primary, muted) == muted, "menu null");

        // category colours come from tokens and differ by family
        int warn = 0xFFF5B04C;
        ok(DesignTokens.categoryColor("餐饮-午餐", "三餐", true, warn)
                != DesignTokens.categoryColor("交通", "交通", true, warn), "cat meal!=traffic");
        ok(DesignTokens.categoryColor(null, null, true, warn)
                == DesignTokens.categoryColor("", "", true, warn), "cat null safe");
        ok(DesignTokens.categoryColor("人情社交", "人情社交", false, warn) == warn, "cat warn passthrough");

        // health parts sum to the score, each within its weight
        double[][] cases = {
            {0.5, 0.6, 0.0, 20}, {0.0, 0.0, 0.5, 0}, {0.3, 1.0, 0.0, 14},
            {0.1, 1.5, 0.9, 3}, {1.0, 0.2, 0.0, 30}, {0.0, 2.0, 1.0, 0}};
        int[] max = {40, 30, 15, 15};
        for (double[] c : cases) {
            double[] p = FeatureLogic.healthParts(c[0], c[1], c[2], (int) c[3]);
            ok(p.length == 4, "parts 4");
            double sum = 0;
            for (int i = 0; i < 4; i++) {
                ok(p[i] >= 0 && p[i] <= max[i], "part range " + i);
                sum += p[i];
            }
            int score = FeatureLogic.healthScore(c[0], c[1], c[2], (int) c[3]);
            ok(Math.abs(score - Math.round(Math.max(0, Math.min(100, sum)))) <= 1,
                    "parts sum = score " + score + " vs " + sum);
        }

        // layout budgets: 360dp wide, fontScale 1.3
        int content = DesignTokens.SCREEN_WIDTH_DP - 2 * DesignTokens.PAGE_MARGIN_DP;
        ok(content == 328, "content 328");
        int rowText = content - 2 * DesignTokens.CARD_PADDING_DP
                - DesignTokens.ICON_CIRCLE_DP - 12 - 8;
        ok(rowText >= 180, "list row text width " + rowText);
        ok(DesignTokens.GAUGE_DP + 12 + 160 <= content - 2 * DesignTokens.CARD_PADDING_DP,
                "gauge + bars fit card");
        ok(DesignTokens.SUMMARY_AMOUNT_SP * 1.3 <= 40, "summary amount at 1.3 font");
        ok(DesignTokens.DRAWER_ROW_DP * 15 + 5 * 36 <= 800 + 200, "drawer scrolls, not clipped");

        // source audit: no hard-coded colours / marketing names in UI code
        String main = new String(Files.readAllBytes(Paths.get(
                "app/src/main/java/com/kumu/billagg/MainActivity.java")), "UTF-8");
        ok(!main.contains("Color.parseColor"), "no parseColor in MainActivity");
        ok(!main.contains("0xFF"), "no hex colours in MainActivity");
        ok(!main.contains("管家"), "no guanjia in MainActivity");
        String charts = new String(Files.readAllBytes(Paths.get(
                "app/src/main/java/com/kumu/billagg/Charts.java")), "UTF-8");
        ok(!charts.contains("0xFF"), "no hex colours in Charts");
        ok(main.contains("DRAWER_GROUPS"), "drawer uses group tokens");
        ok(main.contains("buildTodoCard"), "home todo card");
        ok(main.contains("buildBudgetCard"), "home merged budget card");
        ok(!main.contains("addHomeFeatureCards"), "v24 stacked cards gone");

        System.out.println("TestV25 passed " + passed);
    }
}
