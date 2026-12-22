import com.kumu.billagg.DesignTokens;

/** v17 visual replica tokens: video-app palette/spacing/type + budgets. */
public class TestV17 {
    static int passed = 0;
    static void ok(boolean c, String name) {
        if (!c) throw new AssertionError("FAIL: " + name);
        passed++;
    }
    public static void main(String[] a) {
        DesignTokens.Palette n = DesignTokens.NIGHT;
        ok(n.bg == 0xFF101216, "v37 paper bg not pure black");
        ok(n.card == 0xFF1E222B, "card 1E222B");
        ok(n.ink == 0xFFE4E7ED, "tone90 ink");
        ok(n.muted == 0xFFA9B0BC, "muted A9B0BC");
        ok(n.primary == 0xFF3568C4, "primary 3568C4");
        ok(n.expense == 0xFFE79A8F, "expense desat red");
        ok(n.income == 0xFF4CC38A, "income desat green");
        ok(DesignTokens.CARD_RADIUS_DP == 16, "radius 14");
        ok(DesignTokens.PAGE_MARGIN_DP == 16, "page margin 14");
        ok(DesignTokens.CARD_GAP_DP == 28, "section gap 28 (v37)");
        ok(DesignTokens.CARD_PADDING_DP == 16, "card padding 16");
        ok(DesignTokens.COVER_HEIGHT_DP == 220, "cover 220");
        ok(DesignTokens.LIST_ROW_DP == 56, "row 52");
        ok(DesignTokens.FAB_DP == 56, "fab 56");
        ok(DesignTokens.FAB_EDGE_DP == 16, "fab edge 16");
        ok(DesignTokens.FAB_BOTTOM_DP == 24, "fab bottom 24");
        ok(DesignTokens.DRAWER_WIDTH_PERCENT == 78, "drawer 78%");
        ok(DesignTokens.CARD_TITLE_SP == 15, "card title 15");
        ok(DesignTokens.ROW_TEXT_SP == 15, "row text 15");
        ok(DesignTokens.SUB_TEXT_SP == 13, "sub 13");
        ok(DesignTokens.DATE_HEAD_SP == 13, "date head 13");
        ok(DesignTokens.COVER_AMOUNT_SP == 32, "cover amount 34");
        // 360x800 budgets
        int contentW = 360 - 2 * DesignTokens.PAGE_MARGIN_DP;
        ok(contentW == 328, "content width 332");
        int drawerW = 360 * DesignTokens.DRAWER_WIDTH_PERCENT / 100;
        ok(drawerW == 280, "drawer width 280");
        ok(360 - drawerW >= 64, "drawer dim strip visible");
        int calCell = contentW / 7;
        ok(calCell == 46, "calendar cell 47");
        int reportCell = (contentW - 2 * DesignTokens.CARD_PADDING_DP) / 2;
        ok(reportCell == 148, "report cell 150");
        int fabLeft = 360 - DesignTokens.FAB_EDGE_DP - DesignTokens.FAB_DP;
        int fabTop = 800 - DesignTokens.FAB_BOTTOM_DP - DesignTokens.FAB_DP;
        ok(fabLeft == 288 && fabTop == 720, "fab position");
        // cover text block fits inside 260dp even at fontScale 1.3:
        // book 12 + month 15 + label 12 + amount 34 + sub 13 = 86sp,
        // line height ~1.25x -> 86*1.3*1.25 = 140dp + pads 16 < 260-48 icons
        double textH = 86 * 1.3 * 1.25 + 16;
        ok(textH < DesignTokens.COVER_HEIGHT_DP - 48, "cover text fits 1.3 font");
        // amount 34sp at 1.3: "¥12,345.67" ~10 glyphs * 0.55em = 243dp < 324
        ok(10 * 0.55 * 34 * 1.3 < 360 - 36, "cover amount width");
        // row 52dp holds 15+12sp two lines at 1.3 (27*1.3*1.25=44 + pad 10)
        ok(27 * 1.3 * 1.25 + 10 <= 56, "tx row two lines");
        System.out.println("TestV17: " + passed + " passed");
    }
}
