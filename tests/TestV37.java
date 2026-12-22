import com.kumu.billagg.DesignTokens;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** v37 「账本纸面」: de-carded paper paradigm design tokens + wiring.
 *  Fill whitelist only (primary/selected chip/input/dialog/danger/
 *  keypad/FAB); sections transparent + 28dp whitespace + hairlines. */
public class TestV37 {
    static int passed = 0, failed = 0;
    static void ok(boolean c, String n) {
        if (c) { passed++; System.out.println("PASS " + n); }
        else { failed++; System.out.println("FAIL " + n); }
    }
    static String read(String p) throws Exception {
        return new String(Files.readAllBytes(Paths.get(p)), StandardCharsets.UTF_8);
    }
    public static void main(String[] a) throws Exception {
        DesignTokens.Palette n = DesignTokens.NIGHT;
        // C: night palette exact (M3 tone6-ish, not pure black)
        ok(n.bg == 0xFF101216 && n.card == 0xFF1E222B, "night bg/card");
        ok(n.ink == 0xFFE4E7ED && n.muted == 0xFFA9B0BC, "night ink/muted");
        ok(n.primary == 0xFF3568C4 && n.primaryText == 0xFF8FB3E8, "night primary");
        ok(n.primarySoft == 0xFF21314E && n.border == 0xFF343B47, "night soft/border");
        ok(n.income == 0xFF4CC38A && n.expense == 0xFFE79A8F, "night income/expense desat");
        ok(n.warn == 0xFFDFB06A && n.track == 0xFF2C333F, "night warn/track");
        ok(n.inputBg == 0xFF242A34 && n.dangerBg == 0xFF35211F
                && n.dangerBorder == 0xFF8A4A42, "night input/danger");
        ok(n.hero == 0xFF1D2F47 && n.heroLabel == 0xFFA9C4E8
                && n.heroSub == 0xFFD3E0F2, "night hero");
        ok(n.bg != 0xFF000000 && n.ink != 0xFFFFFFFF, "not pure black/white");
        // contrast on paper bg (sections sit directly on bg now)
        ok(DesignTokens.contrastRatio(n.ink, n.bg) >= 7, "ink/bg AAA-ish");
        ok(DesignTokens.contrastRatio(n.muted, n.bg) >= 4.5, "muted/bg AA");
        ok(DesignTokens.contrastRatio(n.primaryText, n.bg) >= 4.5, "primaryText/bg AA");
        ok(DesignTokens.contrastRatio(n.income, n.bg) >= 4.5, "income/bg AA");
        ok(DesignTokens.contrastRatio(n.expense, n.bg) >= 4.5, "expense/bg AA");
        ok(DesignTokens.contrastRatio(n.warn, n.bg) >= 4.5, "warn/bg AA");
        ok(DesignTokens.contrastRatio(n.onPrimary, n.primary) >= 4.5, "onPrimary AA");
        ok(DesignTokens.contrastRatio(n.heroSub, n.hero) >= 4.5, "heroSub AA");
        ok(DesignTokens.contrastRatio(n.heroLabel, n.hero) >= 4.5, "heroLabel AA");
        // ENTRY_* mirror night; chart semantics sync
        ok(DesignTokens.ENTRY_BG == 0xFF101216 && DesignTokens.ENTRY_CARD == 0xFF1E222B, "entry bg/card");
        ok(DesignTokens.ENTRY_KEY == 0xFF272D38 && DesignTokens.ENTRY_BLUE == 0xFF8FB3E8, "entry key/blue");
        ok(DesignTokens.ENTRY_PINK == 0xFFE79A8F && DesignTokens.ENTRY_GRAY == 0xFFA9B0BC, "entry pink/gray");
        ok(DesignTokens.ENTRY_ICON_GRAY == 0xFF828B99 && DesignTokens.ENTRY_SEL_BG == 0xFF21314E, "entry icon/sel");
        ok(DesignTokens.ENTRY_DISABLED == 0xFF646D7C, "entry disabled");
        ok(DesignTokens.CHART_EXPENSE == n.expense && DesignTokens.CHART_INCOME == n.income, "chart = income/expense");
        // A/D: radii 4 tiers, section gap, cover, chip, switch, keypad, category
        ok(DesignTokens.RADIUS_NONE_DP == 0 && DesignTokens.RADIUS_CONTROL_DP == 10
                && DesignTokens.RADIUS_DIALOG_DP == 16 && DesignTokens.RADIUS_PILL_DP == 999, "radius 4 tiers");
        ok(DesignTokens.SECTION_GAP_DP == 28 && DesignTokens.CARD_GAP_DP == 28, "section gap 28");
        ok(DesignTokens.COVER_HEIGHT_DP == 220, "cover 220");
        ok(DesignTokens.CHIP_VISUAL_DP == 32 && DesignTokens.CHIP_VISUAL_DP + 16 == 48, "chip 32 in 48 strip");
        ok(DesignTokens.SWITCH_W_DP == 52 && DesignTokens.SWITCH_H_DP == 32, "switch 52x32");
        ok(DesignTokens.KEY_HEIGHT_DP == 48 && DesignTokens.KEY_RADIUS_DP == 10, "key 48 r10");
        ok(4 * (DesignTokens.KEY_HEIGHT_DP + 8) + 12 <= 240, "keypad total <=240");
        ok(DesignTokens.CATEGORY_CELL_DP == 64 && DesignTokens.CATEGORY_ICON_DP == 40, "category 64/40");
        ok(DesignTokens.FAB_EDGE_DP == 16 && DesignTokens.FAB_BOTTOM_DP == 24, "fab margins 16/24");
        ok(DesignTokens.PAGE_MARGIN_DP == 16, "page margin 16");
        ok(DesignTokens.ICON_CIRCLE_DP == 32, "icon slot 32 no disc");
        // B: type scale 7 tiers + snap + eyebrow
        ok(DesignTokens.TYPE_SCALE_SP.length == 7, "type scale 7 tiers");
        int[] want = {11, 13, 15, 17, 20, 28, 32};
        boolean scaleOk = true;
        for (int i = 0; i < want.length; i++) if (DesignTokens.TYPE_SCALE_SP[i] != want[i]) scaleOk = false;
        ok(scaleOk, "type scale 11/13/15/17/20/28/32");
        ok(DesignTokens.snapTypeSp(10) == 11 && DesignTokens.snapTypeSp(12) == 13
                && DesignTokens.snapTypeSp(14) == 15 && DesignTokens.snapTypeSp(16) == 17
                && DesignTokens.snapTypeSp(18) == 20 && DesignTokens.snapTypeSp(21) == 20
                && DesignTokens.snapTypeSp(24) == 20 && DesignTokens.snapTypeSp(30) == 28
                && DesignTokens.snapTypeSp(34) == 32, "snap legacy sizes");
        ok(DesignTokens.SUB_TEXT_SP == 13 && DesignTokens.SECTION_EYEBROW_SP == 12, "sub 13 eyebrow 12");
        ok(Math.abs(DesignTokens.SECTION_LETTER_SPACING - 0.08f) < 0.001f, "eyebrow tracking .08");
        // F/H: motion tiers
        ok(DesignTokens.ENTRY_ENTER_MS == 240 && DesignTokens.ENTRY_EXIT_MS == 160, "entry 240/160");
        ok(DesignTokens.PAGE_TRANSITION_MS == 150 && DesignTokens.DIALOG_TRANSITION_MS == 300, "motion 150/300");
        // layout budgets 360dp, fontScale 1.3, long amount
        int content = 360 - 2 * DesignTokens.PAGE_MARGIN_DP;
        ok(content == 328, "content 328 (text x=16, no triple inset)");
        ok(10 * 0.55 * DesignTokens.COVER_AMOUNT_SP * 1.3 < content, "cover amount fits 1.3");
        ok(DesignTokens.COVER_HEIGHT_DP + 12 + 52 < 400, "budget/todo start above half screen");
        ok(content - DesignTokens.ICON_CIRCLE_DP - 12 >= 240, "menu row text width");
        // source wiring audit
        String main = read("app/src/main/java/com/kumu/billagg/MainActivity.java");
        ok(main.contains("private LinearLayout section()"), "section() exists");
        ok(main.contains("c.setBackgroundColor(Color.TRANSPARENT)"), "section transparent");
        ok(main.contains("SECTION_GAP_DP"), "section gap wired");
        ok(main.contains("setLetterSpacing(DesignTokens.SECTION_LETTER_SPACING)"), "eyebrow wired");
        ok(!main.contains("DEFAULT_BOLD"), "no bold weight, medium only");
        ok(main.contains("snapTypeSp"), "type snap wired in text()");
        ok(main.contains("rippleBg(C_PRIMARY, 0, DesignTokens.RADIUS_PILL_DP)"), "FAB primary fill");
        ok(!main.contains("rippleBg(C_PRIMARY_TEXT, 0, 28)"), "FAB not primaryText fill");
        ok(main.contains("pal.dark ? 0"), "status icons follow palette");
        ok(main.contains("settingBool(\"key_haptic\", true)"), "haptic reads key_haptic");
        ok(!main.contains("postDelayed(() -> showTxDialog(null), 350)"), "no 350ms delay");
        ok(!main.contains("postDelayed(() -> showTxDialog(np), 400)"), "no 400ms delay");
        ok(main.contains("HapticFeedbackConstants.REJECT"), "save failure REJECT");
        ok(main.contains("ENTRY_ENTER_MS") && main.contains("ENTRY_EXIT_MS"), "entry anim wired");
        ok(main.contains("drawerPanel") && main.contains("slide out"), "drawer close anim");
        ok(!main.contains("quickNames"), "drawer quick chips removed");
        ok(main.indexOf("View todo = buildTodoCard") < main.indexOf("content.addView(buildRecentChart"),
                "todo above chart");
        ok(main.contains("dp(120)"), "home chart demoted 120");
        ok(!main.contains("View dot = new View(this);\n                    dot.setBackground(oval(sel ? EP_BLUE : EP_GRAY))"),
                "category 6dp dot removed");
        ok(main.contains("CATEGORY_CELL_DP") && main.contains("CATEGORY_ICON_DP"), "category cell wired");
        ok(main.contains("donut.setData(vals, cols, labs, C_INK)"), "donut labels ink");
        ok(main.contains("聚合账单 v37"), "about v37");
        String icon = read("app/src/main/java/com/kumu/billagg/IconView.java");
        ok(icon.contains("0.40f"), "icon s=0.40");
        ok(icon.contains("minDp * 0.075f"), "icon proportional stroke");
        ok(icon.contains("s * 0.24f") && icon.contains("s * 0.17f") && icon.contains("s * 0.27f"),
                "icon dot proportions");
        String charts = read("app/src/main/java/com/kumu/billagg/Charts.java");
        ok(charts.contains("dp(this, 80)"), "donut sideReserve 80");
        ok(charts.contains("dp(this, 30)"), "donut ring cap 30");
        ok(charts.contains("setFontFeatureSettings(\"tnum\")"), "charts tnum");
        ok(!charts.contains("DEFAULT_BOLD"), "charts medium only");
        String manifest = read("app/src/main/AndroidManifest.xml");
        ok(manifest.contains("versionCode=\"37\""), "version 37");
        ok(manifest.contains("versionName=\"37.0\""), "versionName 37.0");
        String build = read("build.sh");
        ok(build.contains("BillAgg-v37.apk") && build.contains("--version-code 37"), "build v37");
        String db = read("app/src/main/java/com/kumu/billagg/DbHelper.java");
        ok(db.contains("null, 37)"), "db v37 no schema change");
        System.out.println("TestV37: " + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
