package com.kumu.billagg;

/**
 * Pure-Java design tokens (v12 UI/UX pass). No Android imports so the
 * palette, contrast ratios, touch sizes and motion durations can be
 * unit-tested on the JVM (tests/TestV12.java).
 *
 * Basis (see README v12 for sources): Material Design 3 / Android
 * guidance — 48dp minimum touch targets, 8dp spacing grid, body text
 * contrast at least 4.5:1, short 150-300ms transitions, dark theme as a
 * first-class palette rather than inverted light colors. The brand stays
 * warm off-white + deep teal; the dark palette is a warm green-gray
 * derived from the same hues, not a purple-blue gradient.
 */
public final class DesignTokens {

    private DesignTokens() { }

    // ---- sizes (dp) ----
    public static final int TOUCH_MIN_DP = 48;      // M3 minimum touch target
    public static final int BUTTON_MIN_DP = 48;
    public static final int CHIP_MIN_DP = 48;
    public static final int NAV_MIN_DP = 56;
    public static final int ROW_MIN_DP = 64;
    public static final int INPUT_MIN_DP = 48;
    public static final int SPACING_UNIT_DP = 8;    // 8dp grid
    public static final int PAGE_PADDING_DP = 16;
    public static final int CARD_RADIUS_DP = 16;   // dialog/sheet only (v37)
    public static final int BUTTON_RADIUS_DP = 10;
    public static final int CHIP_RADIUS_DP = 10;
    // v16 layout rescue: fixed chrome sizes. The v15 screenshot blow-up
    // came from wrap-content buttons (default 88dp min width + padding +
    // large font) squeezing weighted titles into vertical text and
    // inflating whole rows. Chrome is now fixed-size; touch stays >=48.
    public static final int TOP_BAR_DP = 52;
    public static final int ICON_BUTTON_DP = 48;   // touch box
    public static final int ICON_VISUAL_DP = 22;   // glyph size inside
    public static final int COVER_HEIGHT_DP = 220; // v37: one-screen one-focus
    public static final int MONTH_ARROW_DP = 40;   // visual; row pads to 48
    public static final int CHIP_VISUAL_DP = 32;   // visual; row pads to 48
    public static final int SEARCH_HEIGHT_DP = 48;
    public static final int FAB_DP = 56;
    public static final int FAB_CLEARANCE_DP = 96; // list bottom padding
    public static final int SCREEN_WIDTH_DP = 360; // audit width
    // v17 video-faithful visual tokens.
    public static final int PAGE_MARGIN_DP = 16;
    public static final int CARD_GAP_DP = 28;    // v37 section gap (paper whitespace)
    public static final int CARD_PADDING_DP = 16;
    public static final int LIST_ROW_DP = 56;
    public static final int FAB_EDGE_DP = 16;
    public static final int FAB_BOTTOM_DP = 24;
    public static final int DRAWER_WIDTH_PERCENT = 78;
    public static final int CARD_TITLE_SP = 15;
    public static final int ROW_TEXT_SP = 15;
    public static final int SUB_TEXT_SP = 13;    // v37 type scale 11/13/15/17/20/28/32
    public static final int DATE_HEAD_SP = 13;
    public static final int COVER_AMOUNT_SP = 32;
    // v21 comfort tokens (DESIGN-RESEARCH-v21.md): one type scale,
    // 4/8dp spacing grid, semibold only for titles and amounts.
    public static final int PAGE_TITLE_SP = 17;
    public static final int BODY_SP = 15;
    public static final int AMOUNT_SP = 15;
    public static final int AUX_SP = 11;
    public static final int CHART_LABEL_SP = 11;
    public static final int SMALL_RADIUS_DP = 10; // v37 control radius
    public static final int BUTTON_HEIGHT_DP = 48;
    public static final int BUTTON_TEXT_SP = 15;
    public static final int CHIP_HEIGHT_DP = 32;
    public static final int ROW_ICON_DP = 22;
    public static final int ENTRY_ICON_DP = 24;
    public static final int KEY_HEIGHT_DP = 48;
    public static final int KEY_RADIUS_DP = 10;
    public static final int DRAWER_ROW_DP = 52;
    public static final float LINE_HEIGHT = 1.4f;
    // v37 「账本纸面」: de-carded paper paradigm. Fill whitelist only:
    // primary button / selected chip / input / dialog / danger banner /
    // keypad / FAB. Everything else is transparent on the page, split
    // by 28dp whitespace + hairlines. Radii collapse to 4 tiers.
    public static final int RADIUS_NONE_DP = 0;
    public static final int RADIUS_CONTROL_DP = 10;
    public static final int RADIUS_DIALOG_DP = 16;
    public static final int RADIUS_PILL_DP = 999;
    public static final int SECTION_GAP_DP = 28;
    public static final int SECTION_EYEBROW_SP = 12; // eyebrow exception to type scale
    public static final float SECTION_LETTER_SPACING = 0.08f;
    /** v37 type scale (sp): 7 tiers, weights 400/500 only. */
    public static final int[] TYPE_SCALE_SP = {11, 13, 15, 17, 20, 28, 32};
    public static final int SWITCH_W_DP = 52;
    public static final int SWITCH_H_DP = 32;
    public static final int CATEGORY_CELL_DP = 64;
    public static final int CATEGORY_ICON_DP = 40;
    public static final int ENTRY_ENTER_MS = 240;
    public static final int ENTRY_EXIT_MS = 160;
    /** Snap any legacy sp size onto the v37 7-tier scale. */
    public static int snapTypeSp(int sp) {
        if (sp <= 11) return 11;
        if (sp <= 13) return 13;
        if (sp <= 15) return 15;
        if (sp <= 17) return 17;
        if (sp <= 24) return 20;
        if (sp <= 30) return 28;
        return 32;
    }
    // v25 organic-integration tokens: v24 features speak the same
    // visual language as the rest of the product (no new radii,
    // no new type sizes, no marketing names).
    public static final int SUMMARY_AMOUNT_SP = 28;   // summary-card big number
    public static final int GROUP_LABEL_SP = 12;      // drawer group label
    public static final int ICON_CIRCLE_DP = 32; // v37: no filled circle, smaller slot      // coloured circle icon
    public static final int TODO_ROW_DP = 52;         // home todo rows
    public static final int GAUGE_DP = 84;            // health-score ring
    public static final int BADGE_RADIUS_DP = 999; // pill      // status badge
    /** Drawer information architecture (v25): five groups, in order. */
    public static final String[] DRAWER_GROUPS = {
            "账本", "计划", "往来", "资产", "系统",
    };
    /** Short, plain feature names (no 管家-style marketing words). */
    // Chart semantics (v22 reference palette, named in v25).
    public static final int CHART_EXPENSE = 0xFFE79A8F; // = NIGHT expense
    public static final int CHART_INCOME = 0xFF4CC38A;  // = NIGHT income
    public static final int PILL_SELECTED_DARK = 0xFF21314E;
    public static final int HERO_NEGATIVE = 0xFFE79A8F;
    public static final String[] FEATURE_NAMES = {
            "订阅", "AA分账", "信用卡",
    };
    // Entry-page (v19 reference) palette, named here in v25 so
    // MainActivity holds no hard-coded colours.
    public static final int ENTRY_BG = 0xFF101216;
    public static final int ENTRY_CARD = 0xFF1E222B;
    public static final int ENTRY_KEY = 0xFF272D38;
    public static final int ENTRY_BLUE = 0xFF8FB3E8;
    public static final int ENTRY_PINK = 0xFFE79A8F;
    public static final int ENTRY_GRAY = 0xFFA9B0BC;
    public static final int ENTRY_ICON_GRAY = 0xFF828B99;
    public static final int ENTRY_SEL_BG = 0xFF21314E;
    public static final int ENTRY_DISABLED = 0xFF646D7C;
    /** Fallback chart series colours (brand teal first). */
    public static final int[] SERIES_COLORS = {
            0xFF0F766E, 0xFFE8833A, 0xFF1466D6, 0xFF6D5BD0,
            0xFF128A12, 0xFFD64545, 0xFFB45309, 0xFF5F6B66,
    };

    // ---- motion (ms): short, purposeful; 0 when system animations off ----
    public static final int PAGE_TRANSITION_MS = 150; // v37 motion tier short
    public static final int DIALOG_TRANSITION_MS = 300; // v37 motion tier long

    /** One complete palette. All colors are opaque ARGB ints. */
    public static final class Palette {
        public final boolean dark;
        public final int bg;
        public final int card;
        public final int ink;
        public final int muted;
        public final int primary;       // filled-button background
        public final int onPrimary;     // text on primary fill
        public final int primaryText;   // primary used as text/icon on card/bg
        public final int primarySoft;   // selected chip/nav tint background
        public final int border;
        public final int income;
        public final int expense;
        public final int warn;
        public final int track;         // progress-bar track / segmented bg
        public final int inputBg;
        public final int dangerBg;
        public final int dangerBorder;
        public final int hero;          // balance hero card background
        public final int heroLabel;
        public final int heroSub;

        Palette(boolean dark, int bg, int card, int ink, int muted,
                int primary, int onPrimary, int primaryText, int primarySoft,
                int border, int income, int expense, int warn, int track,
                int inputBg, int dangerBg, int dangerBorder,
                int hero, int heroLabel, int heroSub) {
            this.dark = dark;
            this.bg = bg; this.card = card; this.ink = ink; this.muted = muted;
            this.primary = primary; this.onPrimary = onPrimary;
            this.primaryText = primaryText; this.primarySoft = primarySoft;
            this.border = border; this.income = income; this.expense = expense;
            this.warn = warn; this.track = track; this.inputBg = inputBg;
            this.dangerBg = dangerBg; this.dangerBorder = dangerBorder;
            this.hero = hero; this.heroLabel = heroLabel; this.heroSub = heroSub;
        }
    }

    public static final Palette LIGHT = new Palette(
            false,
            0xFFF7F5F0, // bg warm off-white
            0xFFFFFFFF, // card
            0xFF1C2420, // ink
            0xFF5C665F, // muted (darkened from v11 #7A837E to pass 4.5:1)
            0xFF0F766E, // primary deep teal
            0xFFFFFFFF, // onPrimary
            0xFF0F766E, // primaryText
            0xFFE3F0EC, // primarySoft
            0xFFE4DED1, // border
            0xFF14713A, // income
            0xFFB42318, // expense
            0xFFA34A08, // warn
            0xFFECE8DD, // track
            0xFFFAF8F3, // inputBg
            0xFFFDF1F0, // dangerBg
            0xFFE8B8B2, // dangerBorder
            0xFF115E59, // hero
            0xFFC4E6E0, // heroLabel
            0xFFDFF2EE); // heroSub

    public static final Palette DARK = new Palette(
            true,
            0xFF151816, // bg warm green-gray, not pure black
            0xFF20251F, // card (slightly lighter than bg: elevation by tone)
            0xFFF3F0E8, // ink
            0xFFB9C0B6, // muted
            0xFF0F766E, // primary fill (white text still passes)
            0xFFFFFFFF, // onPrimary
            0xFF6FD3C5, // primaryText (lighter teal for dark surfaces)
            0xFF173B36, // primarySoft
            0xFF39413C, // border
            0xFF5FD68B, // income
            0xFFFF8A7A, // expense
            0xFFF5B04C, // warn
            0xFF2B322D, // track
            0xFF191E1B, // inputBg
            0xFF3B2422, // dangerBg
            0xFF7A443E, // dangerBorder
            0xFF0C4A44, // hero
            0xFFA7D8D0, // heroLabel
            0xFFD7EDE9); // heroSub

    public static Palette palette(boolean dark) {
        return dark ? DARK : LIGHT;
    }

    // ---- v15 themes ----
    //
    // Seven selectable themes. Index 0 is the original deep-teal /
    // warm-off-white palette (LIGHT), so a stored preference that was
    // never set (default 0) keeps the pre-v15 look. Every palette
    // below keeps the same body-text contrast pairs as LIGHT/DARK at
    // >= 4.5:1 (ink/muted/primaryText/income/expense/warn on card and
    // bg, onPrimary on primary, hero text on hero); the lowest pair
    // across the new palettes is 5.38:1.
    //
    // Night handling: {@link #paletteFor(int, boolean)} returns the
    // NIGHT palette whenever the caller passes systemNight = true,
    // whatever theme is selected. Whether to follow the system night
    // mode at all is the caller's decision: a caller that does not
    // want auto-night simply always passes false (the selected theme,
    // including an explicitly chosen 夜间, is then used as-is).

    public static final int THEME_TEAL = 0;        // 深青暖白 (original)
    public static final int THEME_BLUE = 1;        // 官方蓝
    public static final int THEME_WHITE = 2;       // 简约白
    public static final int THEME_MIZU_ASAGI = 3;  // 水浅葱
    public static final int THEME_DUSK_PURPLE = 4; // 黛雾紫
    public static final int THEME_ROMANTIC_PINK = 5; // 浪漫粉
    public static final int THEME_NIGHT = 6;       // 夜间
    public static final int THEME_COUNT = 7;
    public static final int THEME_DEFAULT = THEME_TEAL;

    /** Display names, indexed by the THEME_* constants above. */
    public static final String[] THEME_NAMES = {
            "深青暖白", "官方蓝", "简约白", "水浅葱", "黛雾紫", "浪漫粉", "夜间",
    };

    /** 夜间 v37: M3 tone-6-ish blue-gray paper, not pure black; ink
     *  tone-90-ish, red/green semantics kept but desaturated. */
    public static final Palette NIGHT = new Palette(
            true,
            0xFF101216, // bg
            0xFF1E222B, // card (dialog/input surface only in v37)
            0xFFE4E7ED, // ink
            0xFFA9B0BC, // muted
            0xFF3568C4, // primary fill
            0xFFFFFFFF, // onPrimary
            0xFF8FB3E8, // primaryText
            0xFF21314E, // primarySoft
            0xFF343B47, // border / hairline
            0xFF4CC38A, // income
            0xFFE79A8F, // expense
            0xFFDFB06A, // warn
            0xFF2C333F, // track
            0xFF242A34, // inputBg
            0xFF35211F, // dangerBg
            0xFF8A4A42, // dangerBorder
            0xFF1D2F47, // hero
            0xFFA9C4E8, // heroLabel
            0xFFD3E0F2); // heroSub

    /** 官方蓝: clean official/payment blue on pale blue-gray. */
    public static final Palette BLUE = new Palette(
            false,
            0xFFF2F6FC, // bg
            0xFFFFFFFF, // card
            0xFF16233A, // ink
            0xFF4E6178, // muted
            0xFF1466D6, // primary official blue
            0xFFFFFFFF, // onPrimary
            0xFF0F56B8, // primaryText (deepened for primarySoft)
            0xFFE1EDFC, // primarySoft
            0xFFD3DEEE, // border
            0xFF14713A, // income
            0xFFB42318, // expense
            0xFFA34A08, // warn
            0xFFE3EBF6, // track
            0xFFF7FAFE, // inputBg
            0xFFFDF1F0, // dangerBg
            0xFFE8B8B2, // dangerBorder
            0xFF0F4C9C, // hero
            0xFFBFD9F8, // heroLabel
            0xFFE1EEFC); // heroSub

    /** 简约白: near-monochrome white/gray, ink-black primary. */
    public static final Palette MINIMAL_WHITE = new Palette(
            false,
            0xFFFAFAFA, // bg
            0xFFFFFFFF, // card
            0xFF171717, // ink
            0xFF595959, // muted
            0xFF171717, // primary
            0xFFFFFFFF, // onPrimary
            0xFF171717, // primaryText
            0xFFEEEEEE, // primarySoft
            0xFFE2E2E2, // border
            0xFF146C2E, // income
            0xFFB42318, // expense
            0xFF9A4A08, // warn
            0xFFECECEC, // track
            0xFFF7F7F7, // inputBg
            0xFFFDF1F0, // dangerBg
            0xFFE8B8B2, // dangerBorder
            0xFF262626, // hero
            0xFFD4D4D4, // heroLabel
            0xFFF5F5F5); // heroSub

    /** 水浅葱: pale water-green (mizu-asagi) tint, deep asagi primary. */
    public static final Palette MIZU_ASAGI = new Palette(
            false,
            0xFFEFF6F3, // bg
            0xFFFFFFFF, // card
            0xFF18302B, // ink
            0xFF4A625C, // muted
            0xFF1F6F63, // primary
            0xFFFFFFFF, // onPrimary
            0xFF1B6659, // primaryText
            0xFFDCEEE8, // primarySoft
            0xFFCFE0D9, // border
            0xFF14713A, // income
            0xFFB42318, // expense
            0xFF9A4A08, // warn
            0xFFE0ECE7, // track
            0xFFF4F9F7, // inputBg
            0xFFFDF1F0, // dangerBg
            0xFFE8B8B2, // dangerBorder
            0xFF17594E, // hero
            0xFFBFE3D9, // heroLabel
            0xFFE2F2EC); // heroSub

    /** 黛雾紫: dusky mist purple on pale lavender-gray. */
    public static final Palette DUSK_PURPLE = new Palette(
            false,
            0xFFF4F1F8, // bg
            0xFFFFFFFF, // card
            0xFF2A2438, // ink
            0xFF5D5470, // muted
            0xFF5B4B8A, // primary
            0xFFFFFFFF, // onPrimary
            0xFF55458A, // primaryText
            0xFFE7E1F2, // primarySoft
            0xFFDDD5EA, // border
            0xFF14713A, // income
            0xFFB42318, // expense
            0xFF9A4A08, // warn
            0xFFE8E2F1, // track
            0xFFF8F6FB, // inputBg
            0xFFFDF1F0, // dangerBg
            0xFFE8B8B2, // dangerBorder
            0xFF463A6E, // hero
            0xFFD3C8EE, // heroLabel
            0xFFECE7F7); // heroSub

    /** 浪漫粉: soft pink tint, deep-rose primary (expense stays a
     *  distinct signal red, income green). */
    public static final Palette ROMANTIC_PINK = new Palette(
            false,
            0xFFFDF2F5, // bg
            0xFFFFFFFF, // card
            0xFF38222A, // ink
            0xFF6E4A56, // muted
            0xFFB03060, // primary
            0xFFFFFFFF, // onPrimary
            0xFFA82C5A, // primaryText
            0xFFFBE3EB, // primarySoft
            0xFFF2D3DD, // border
            0xFF14713A, // income
            0xFFB42318, // expense
            0xFF9A4A08, // warn
            0xFFF7E0E8, // track
            0xFFFEF7F9, // inputBg
            0xFFFDF1F0, // dangerBg
            0xFFE8B8B2, // dangerBorder
            0xFF8E2A4F, // hero
            0xFFF6C9D8, // heroLabel
            0xFFFCE7EE); // heroSub

    /** All theme palettes, indexed by the THEME_* constants. */
    private static final Palette[] THEME_PALETTES = {
            LIGHT, BLUE, MINIMAL_WHITE, MIZU_ASAGI, DUSK_PURPLE,
            ROMANTIC_PINK, NIGHT,
    };

    /**
     * Palette for a selected theme.
     *
     * @param themeIndex one of the THEME_* constants; out-of-range
     *                   values fall back to THEME_DEFAULT （深青暖白）.
     * @param systemNight when true, the NIGHT palette wins over the
     *                   selected theme. Pass
     *                   {@code autoFollowSystem && systemIsNight}:
     *                   whether to follow the system at all is the
     *                   caller's decision, this method only applies it.
     */
    public static Palette paletteFor(int themeIndex, boolean systemNight) {
        if (systemNight) return NIGHT;
        if (themeIndex < 0 || themeIndex >= THEME_PALETTES.length) {
            return THEME_PALETTES[THEME_DEFAULT];
        }
        return THEME_PALETTES[themeIndex];
    }

    /** True when a theme index is a valid THEME_* constant. */
    public static boolean isValidTheme(int themeIndex) {
        return themeIndex >= 0 && themeIndex < THEME_COUNT;
    }

    /**
     * v13: system bar colors follow the palette. The status bar takes the
     * page background (warm off-white in light, deep green-gray in dark)
     * so it blends with the app instead of forming its own band; the
     * navigation bar takes the card color of the bottom nav. The theme
     * XML (values/values-night styles.xml) must carry the same hex
     * values; tests/TestV13.java pins the token side.
     */
    public static int statusBarColor(Palette p) {
        return p.bg;
    }

    public static int navigationBarColor(Palette p) {
        return p.card;
    }

    /** "#RRGGBB" for an opaque ARGB color, as used in theme XML. */
    public static String hex(int color) {
        return String.format("#%06X", color & 0xFFFFFF);
    }

    /** Source accent colors; dark variants are lightened for dark cards. */
    public static int sourceColor(String source, boolean dark) {
        if ("微信".equals(source)) return dark ? 0xFF3ED97E : 0xFF128A12;
        if ("支付宝".equals(source)) return dark ? 0xFF5EA2FF : 0xFF1466D6;
        if ("饭卡".equals(source)) return dark ? 0xFFF5A83D : 0xFFB45309;
        if ("银行卡".equals(source)) return dark ? 0xFFA79BFA : 0xFF6D5BD0;
        return dark ? 0xFF9AA3AD : 0xFF5F6B66; // 手动 / unknown
    }

    /** Drawer/menu accent colours (v25: moved out of MainActivity so
     *  every entry point shares one palette; dark variants are the
     *  iOS-style system colours already used by category icons). */
    public static int menuColor(String title, boolean dark, int primaryText, int muted) {
        if (title == null) return muted;
        if (title.contains("账本")) return primaryText;
        if (title.contains("报销")) return 0xFFFF9F0A;
        if (title.contains("搜索")) return 0xFF64D2FF;
        if (title.contains("分期") || title.contains("周期")) return 0xFFBF5AF2;
        if (title.contains("存钱") || title.contains("预算")) return 0xFF30D158;
        if (title.contains("订阅")) return 0xFFFF6482;
        if (title.contains("AA") || title.contains("分账")) return 0xFF64D2FF;
        if (title.contains("信用卡")) return 0xFFFF9F0A;
        if (title.contains("资产") || title.contains("账户")) return 0xFFFFD60A;
        if (title.contains("日历")) return 0xFFFF453A;
        if (title.contains("报表")) return 0xFF5E5CE6;
        if (title.contains("导入")) return 0xFF32ADE6;
        if (title.contains("饭卡")) return 0xFFFF9500;
        if (title.contains("反馈")) return 0xFFFF6482;
        if (title.contains("设置")) return 0xFF8E8E93;
        if (title.contains("明细")) return 0xFF30B0C7;
        return muted;
    }

    /** Category accent palette (v25: one home for every colour). */
    public static int categoryColor(String category, String aggregateKey,
                                    boolean dark, int warn) {
        int base;
        // v14 meal shades: dawn amber -> noon orange -> tea rose ->
        // dusk rust -> late-night plum, all in the warm 餐饮 family.
        switch (category == null ? "" : category.trim()) {
            case "餐饮-早餐": base = 0xFFEAB308; break;
            case "餐饮-午餐": base = 0xFFEA580C; break;
            case "餐饮-下午茶": base = 0xFFE11D63; break;
            case "餐饮-晚餐": base = 0xFFC2410C; break;
            case "餐饮-夜宵": base = 0xFF7C3AED; break;
            default: base = -1; break;
        }
        if (base != -1) return dark ? lighten(base, 0.38) : base;
        switch (aggregateKey == null ? "" : aggregateKey) {
            case "三餐": base = 0xFFD97706; break;
            case "零食饮品": base = 0xFFF59E0B; break;
            case "纯净水饮水": base = 0xFF0284C7; break;
            case "洗澡洗衣": base = 0xFF0891B2; break;
            case "复印打印": base = 0xFF4F46E5; break;
            case "话费网费": base = 0xFF2563EB; break;
            case "交通": base = 0xFF2563EB; break;
            case "学习教育": base = 0xFF0F766E; break;
            case "日用品": base = 0xFF65A30D; break;
            case "衣服鞋包": base = 0xFFDB2777; break;
            case "美妆个护": base = 0xFFEC4899; break;
            case "娱乐休闲": base = 0xFF9333EA; break;
            case "运动健身": base = 0xFF16A34A; break;
            case "旅行": base = 0xFF0D9488; break;
            case "医疗健康": base = 0xFFDC2626; break;
            case "人情社交": base = warn; break;
            case "居住": base = 0xFF65A30D; break;
            case "数码电器": base = 0xFF7C3AED; break;
            case "宠物": base = 0xFFB45309; break;
            case "家庭孩子": base = 0xFFE11D63; break;
            case "工作办公": base = 0xFF475569; break;
            case "金融保险": base = 0xFF475569; break;
            case "捐赠公益": base = 0xFF059669; break;
            case "食品食材": base = 0xFF84CC16; break;
            case "恋爱约会": base = 0xFFF43F5E; break;
            case "充值": base = 0xFFB45309; break;
            case "内部转账": base = 0xFF6B7280; break;
            case "红包": base = 0xFFDC2626; break;
            case "转账收款": base = 0xFF15803D; break;
            case "工资": case "兼职副业": base = 0xFF0F766E; break;
            case "退款返现": case "报销款": base = 0xFF0891B2; break;
            case "投资理财": base = 0xFFB45309; break;
            default: base = 0xFF6B7280; break;
        }
        return dark ? lighten(base, 0.38) : base;
    }

    /** Blend a color toward white (fraction 0..1); used for dark-mode glyphs. */
    public static int lighten(int color, double fraction) {
        double f = Math.max(0, Math.min(1, fraction));
        int r = (int) Math.round(((color >> 16) & 0xFF) + (255 - ((color >> 16) & 0xFF)) * f);
        int g = (int) Math.round(((color >> 8) & 0xFF) + (255 - ((color >> 8) & 0xFF)) * f);
        int b = (int) Math.round((color & 0xFF) + (255 - (color & 0xFF)) * f);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    /** WCAG relative luminance of an opaque ARGB color. */
    public static double relativeLuminance(int color) {
        double r = channel(((color >> 16) & 0xFF) / 255.0);
        double g = channel(((color >> 8) & 0xFF) / 255.0);
        double b = channel((color & 0xFF) / 255.0);
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    private static double channel(double c) {
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    /** WCAG contrast ratio between two opaque colors, 1.0 .. 21.0. */
    public static double contrastRatio(int a, int b) {
        double la = relativeLuminance(a);
        double lb = relativeLuminance(b);
        double hi = Math.max(la, lb);
        double lo = Math.min(la, lb);
        return (hi + 0.05) / (lo + 0.05);
    }
}
