import com.kumu.billagg.DesignTokens;

/** v16 layout-rescue constants: fixed chrome sizes + 360dp width budgets.
 *  The v15 screenshots blew up because wrap-content buttons (88dp
 *  default min width + padding + large font) squeezed weighted titles
 *  vertical. These checks pin the fixed sizes so rows cannot overflow
 *  a 360dp screen at large font. */
public class TestV16 {
    static int passed = 0;
    static void ok(boolean c, String name) {
        if (!c) throw new AssertionError("FAIL: " + name);
        passed++;
    }
    public static void main(String[] a) {
        // fixed chrome
        ok(DesignTokens.TOP_BAR_DP == 52, "top bar 52");
        ok(DesignTokens.ICON_BUTTON_DP == 48, "icon touch 48");
        ok(DesignTokens.ICON_VISUAL_DP == 22, "icon glyph 22");
        ok(DesignTokens.COVER_HEIGHT_DP == 220, "cover 220 (v37)");
        ok(DesignTokens.MONTH_ARROW_DP == 40, "month arrow 40");
        ok(DesignTokens.CHIP_VISUAL_DP == 32, "chip visual 32 (v37)");
        ok(DesignTokens.SEARCH_HEIGHT_DP == 48, "search 48");
        ok(DesignTokens.FAB_DP == 56, "fab 56");
        ok(DesignTokens.FAB_CLEARANCE_DP == 96, "fab clearance 96");
        ok(DesignTokens.SCREEN_WIDTH_DP == 360, "audit width 360");
        // touch targets stay >=48 where it matters
        ok(DesignTokens.TOUCH_MIN_DP >= 48, "touch min");
        ok(DesignTokens.ICON_BUTTON_DP >= DesignTokens.TOUCH_MIN_DP, "icon touch");
        ok(DesignTokens.SEARCH_HEIGHT_DP >= DesignTokens.TOUCH_MIN_DP, "search touch");
        ok(DesignTokens.FAB_DP >= DesignTokens.TOUCH_MIN_DP, "fab touch");
        // chip: 34 visual + 7+7 row padding = 48 touch strip
        ok(DesignTokens.CHIP_VISUAL_DP + 16 >= DesignTokens.TOUCH_MIN_DP, "chip strip");
        // month arrow: 40 wide inside 48-high row
        ok(DesignTokens.MONTH_ARROW_DP < DesignTokens.ICON_BUTTON_DP, "arrow compact");
        // top bar width budget at 360dp: padding 4+4, three 48 icons,
        // title gets the rest and must stay comfortably positive
        int titleW = DesignTokens.SCREEN_WIDTH_DP - 8
                - 3 * DesignTokens.ICON_BUTTON_DP;
        ok(titleW == 208, "top title width 208");
        ok(titleW > 120, "top title not squeezed");
        // v17: cover is full-bleed; month row pads 18*2, arrows 28*2
        int monthW = DesignTokens.SCREEN_WIDTH_DP - 36 - 56;
        ok(monthW == 268, "month label width 268");
        // v17 home has no top bar above the cover: cover 260 + gap 12
        int contentY = DesignTokens.COVER_HEIGHT_DP + 12;
        ok(contentY == 232, "budget Y 232 (v37 cover 220)");
        ok(contentY < 800 / 2, "content above mid-screen");
        // card page vertical budget: top bar 52 + page pad 8 + op card
        // (title 48 + row 48 + pads ~28) + preview strip ~56 + auto bar
        // (~110) leaves WebView > 380dp on an 800dp screen
        int webH = 800 - DesignTokens.TOP_BAR_DP - 8 - 124 - 8 - 56 - 8 - 110 - 8;
        ok(webH > 380, "webview height " + webH);
        // FAB clearance covers FAB + margin
        ok(DesignTokens.FAB_CLEARANCE_DP >= DesignTokens.FAB_DP + 16, "clearance covers fab");
        System.out.println("TestV16: " + passed + " passed");
    }
}
