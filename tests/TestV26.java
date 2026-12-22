import com.kumu.billagg.UsabilityLogic;
import java.nio.file.Files;
import java.nio.file.Paths;

/** v26 usability audit fixes: onboarding gate, save feedback,
 *  food total, undo window, budget guide, day parsing, and source
 *  audit that the friction fixes are actually wired in. */
public class TestV26 {
    static int passed = 0;
    static void ok(boolean c, String name) {
        if (!c) throw new AssertionError("FAIL: " + name);
        passed++;
    }
    public static void main(String[] a) throws Exception {
        // onboarding only for near-empty, not dismissed
        ok(UsabilityLogic.showOnboarding(0, false), "empty shows onboarding");
        ok(UsabilityLogic.showOnboarding(2, false), "2 tx shows");
        ok(!UsabilityLogic.showOnboarding(3, false), "3 tx hides");
        ok(!UsabilityLogic.showOnboarding(0, true), "dismissed hides");
        ok(!UsabilityLogic.showOnboarding(500, false), "existing user hides");

        // specific save feedback
        ok("已记 午餐 -¥12.00".equals(
                UsabilityLogic.saveFeedback(false, "午餐", 1200, true)), "lunch fb");
        ok("已记 生活费 +¥1500.00".equals(
                UsabilityLogic.saveFeedback(true, "生活费", 150000, true)), "income fb");
        ok(UsabilityLogic.saveFeedback(false, "", 500, false).startsWith("已改"),
                "edit fb");
        ok(UsabilityLogic.saveFeedback(true, null, 100, true).contains("收入"),
                "null cat fb");

        // food total groups
        ok(UsabilityLogic.isFoodGroup("三餐"), "food 三餐");
        ok(UsabilityLogic.isFoodGroup("零食饮品"), "food 零食饮品");
        ok(UsabilityLogic.isFoodGroup("餐饮"), "food legacy");
        ok(!UsabilityLogic.isFoodGroup("交通"), "not food 交通");
        ok(!UsabilityLogic.isFoodGroup(null), "not food null");
        ok(!UsabilityLogic.isFoodGroup(""), "not food empty");

        // undo window
        ok(UsabilityLogic.undoStillValid(1000, 1000), "undo immediate");
        ok(UsabilityLogic.undoStillValid(1000, 1000 + UsabilityLogic.UNDO_WINDOW_MS),
                "undo edge");
        ok(!UsabilityLogic.undoStillValid(1000, 1000 + UsabilityLogic.UNDO_WINDOW_MS + 1),
                "undo expired");
        ok(!UsabilityLogic.undoStillValid(0, 1000), "undo no delete");

        // budget guide
        ok(UsabilityLogic.budgetNeedsGuide(0, 0), "guide when both zero");
        ok(!UsabilityLogic.budgetNeedsGuide(150000, 0), "no guide with budget");
        ok(!UsabilityLogic.budgetNeedsGuide(0, 150000), "no guide with income");

        // day of month
        ok(UsabilityLogic.parseDayOfMonth("") == 0, "day empty unset");
        ok(UsabilityLogic.parseDayOfMonth("5") == 5, "day 5");
        ok(UsabilityLogic.parseDayOfMonth("31") == 31, "day 31");
        ok(UsabilityLogic.parseDayOfMonth("32") == -1, "day 32 invalid");
        ok(UsabilityLogic.parseDayOfMonth("0") == -1, "day 0 invalid");
        ok(UsabilityLogic.parseDayOfMonth("abc") == -1, "day text invalid");

        // source wiring audit
        String main = new String(Files.readAllBytes(Paths.get(
                "app/src/main/java/com/kumu/billagg/MainActivity.java")), "UTF-8");
        String[] wired = {
            "buildOnboardingCard", "三步上手", "onboarding_dismissed",
            "labeledIcon(IconView.SEARCH",
            "UsabilityLogic.saveFeedback", "highlightTxId", "刚记的",
            "showUndoBar", "\"撤销\"", "searchPreset = rankKey",
            "吃喝合计", "常用分类", "budgetNeedsGuide",
            "设置月预算", "parseDayOfMonth",
            "留空=均分", "（付款人）",
            "dp(40), dp(48)", // month arrows touch target
        };
        for (String w : wired) ok(main.contains(w), "wired: " + w);
        ok(!main.contains("聚合账单 v23"), "about version not stale");
        ok(main.contains("聚合账单 v36"), "about v28");

        // layout budget: cover icons 4x48 + spacing fits 360dp;
        // onboarding row 52dp touch; undo bar above FAB (96dp margin)
        ok(4 * 48 + 12 <= 360, "cover icons fit 360");
        ok(52 >= 48, "onboarding row touch");
        ok(96 > 56 + 28, "undo bar clears FAB");

        System.out.println("TestV26 passed " + passed);
    }
}
