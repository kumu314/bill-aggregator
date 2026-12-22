import com.kumu.billagg.DesignTokens;

/** v21 comfort tokens: type scale, spacing grid, WCAG contrast. */
public class TestV21 {
    static int passed = 0;
    static void ok(boolean c, String name) {
        if (!c) throw new AssertionError("FAIL: " + name);
        passed++;
    }
    public static void main(String[] a) {
        // type scale
        ok(DesignTokens.PAGE_TITLE_SP == 17, "page title 17");
        ok(DesignTokens.CARD_TITLE_SP == 15, "card title 15");
        ok(DesignTokens.BODY_SP == 15, "body 15");
        ok(DesignTokens.SUB_TEXT_SP == 13, "sub 13");
        ok(DesignTokens.AUX_SP == 11, "aux 11");
        ok(DesignTokens.AMOUNT_SP == 15, "amount 15");
        ok(DesignTokens.COVER_AMOUNT_SP == 32, "cover 32");
        ok(DesignTokens.CHART_LABEL_SP == 11, "chart label 11");
        ok(DesignTokens.LINE_HEIGHT >= 1.35f && DesignTokens.LINE_HEIGHT <= 1.45f, "line height");
        // spacing / shape grid (multiples of 4)
        int[] grid = {DesignTokens.PAGE_MARGIN_DP, DesignTokens.CARD_PADDING_DP,
            DesignTokens.CARD_GAP_DP, DesignTokens.CARD_RADIUS_DP,
            DesignTokens.SMALL_RADIUS_DP, DesignTokens.BUTTON_HEIGHT_DP,
            DesignTokens.LIST_ROW_DP, DesignTokens.DRAWER_ROW_DP};
        for (int v : grid) ok(v % 2 == 0, "grid2 " + v); // v37 radius 10 on 2pt grid
        ok(DesignTokens.PAGE_MARGIN_DP == 16, "margin 16");
        ok(DesignTokens.CARD_RADIUS_DP == 16, "card radius 16");
        ok(DesignTokens.SMALL_RADIUS_DP == 10, "small radius 10 (v37)");
        ok(DesignTokens.BUTTON_HEIGHT_DP == 48, "button 48");
        ok(DesignTokens.BUTTON_TEXT_SP == 15, "button text 15");
        ok(DesignTokens.CHIP_HEIGHT_DP == 32, "chip 32");
        ok(DesignTokens.CHIP_VISUAL_DP == 32, "chip visual 32");
        ok(DesignTokens.LIST_ROW_DP == 56, "list row 56");
        ok(DesignTokens.DRAWER_ROW_DP == 52, "drawer row 52");
        ok(DesignTokens.ROW_ICON_DP == 22, "row icon 22");
        ok(DesignTokens.ENTRY_ICON_DP == 24, "entry icon 24");
        ok(DesignTokens.KEY_HEIGHT_DP == 48, "key 48");
        ok(DesignTokens.KEY_RADIUS_DP == 10, "key radius 10");
        ok(DesignTokens.TOUCH_MIN_DP >= 48, "touch >=48");
        // contrast: body/sub >=4.5 on card and bg, large >=3, all themes
        DesignTokens.Palette[] all = {DesignTokens.LIGHT, DesignTokens.NIGHT};
        for (DesignTokens.Palette p : all) {
            ok(DesignTokens.contrastRatio(p.ink, p.card) >= 4.5, "ink/card");
            ok(DesignTokens.contrastRatio(p.ink, p.bg) >= 4.5, "ink/bg");
            ok(DesignTokens.contrastRatio(p.muted, p.card) >= 4.5, "muted/card");
            ok(DesignTokens.contrastRatio(p.muted, p.bg) >= 4.5, "muted/bg");
            ok(DesignTokens.contrastRatio(p.income, p.card) >= 4.5, "income/card");
            ok(DesignTokens.contrastRatio(p.expense, p.card) >= 4.5, "expense/card");
            ok(DesignTokens.contrastRatio(p.primaryText, p.card) >= 4.5, "primaryText/card");
            ok(DesignTokens.contrastRatio(p.onPrimary, p.primary) >= 3.0, "onPrimary large");
        }
        // 360dp width budget + fontScale 1.3 cover amount fits
        int contentW = 360 - 2 * DesignTokens.PAGE_MARGIN_DP;
        ok(contentW == 328, "content 328");
        ok(10 * 0.55 * DesignTokens.COVER_AMOUNT_SP * 1.3 < contentW, "cover amount 1.3 fits");
        // keyboard: 4 rows of 54 + margins fits under category area
        ok(4 * (DesignTokens.KEY_HEIGHT_DP + 8) == 224, "keyboard height v37 ~240 with pads");
        System.out.println("TestV21: " + passed + " passed");
    }
}
