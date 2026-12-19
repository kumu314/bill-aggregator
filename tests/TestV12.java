import com.kumu.billagg.DesignTokens;
import com.kumu.billagg.UiLogic;

import java.util.Arrays;
import java.util.List;

/**
 * v12 tests: UI/UX design tokens (contrast, touch sizes, motion,
 * dark/light palette completeness) and pure UI logic (recent-category
 * ordering, detail search, pending detection).
 */
public class TestV12 {
    static int pass = 0, fail = 0;

    static void check(String name, boolean cond) {
        if (cond) { pass++; System.out.println("PASS " + name); }
        else { fail++; System.out.println("FAIL " + name); }
    }

    static void contrast(String name, int fg, int bg, double min) {
        double r = DesignTokens.contrastRatio(fg, bg);
        check(name + " contrast " + String.format("%.2f", r) + " >= " + min, r >= min);
    }

    public static void main(String[] args) {
        // ---- contrast math sanity ----
        check("black on white is 21:1",
                Math.abs(DesignTokens.contrastRatio(0xFF000000, 0xFFFFFFFF) - 21.0) < 0.01);
        check("same color is 1:1",
                Math.abs(DesignTokens.contrastRatio(0xFF0F766E, 0xFF0F766E) - 1.0) < 0.001);
        check("contrast is symmetric",
                DesignTokens.contrastRatio(0xFF123456, 0xFFFEDCBA)
                        == DesignTokens.contrastRatio(0xFFFEDCBA, 0xFF123456));

        // ---- both palettes: body text >= 4.5:1 (WCAG AA / M3) ----
        for (DesignTokens.Palette p : new DesignTokens.Palette[]{
                DesignTokens.LIGHT, DesignTokens.DARK}) {
            String m = p.dark ? "dark" : "light";
            contrast(m + " ink on card", p.ink, p.card, 4.5);
            contrast(m + " ink on bg", p.ink, p.bg, 4.5);
            contrast(m + " muted on card", p.muted, p.card, 4.5);
            contrast(m + " muted on bg", p.muted, p.bg, 4.5);
            contrast(m + " primaryText on card", p.primaryText, p.card, 4.5);
            contrast(m + " primaryText on primarySoft", p.primaryText, p.primarySoft, 4.5);
            contrast(m + " onPrimary on primary fill", p.onPrimary, p.primary, 4.5);
            contrast(m + " income on card", p.income, p.card, 4.5);
            contrast(m + " expense on card", p.expense, p.card, 4.5);
            contrast(m + " warn on card", p.warn, p.card, 4.5);
            contrast(m + " expense on dangerBg", p.expense, p.dangerBg, 4.5);
            contrast(m + " ink on inputBg", p.ink, p.inputBg, 4.5);
            contrast(m + " heroSub on hero", p.heroSub, p.hero, 4.5);
            contrast(m + " heroLabel on hero", p.heroLabel, p.hero, 4.5);
            // palette completeness: every token opaque and card != bg
            int[] all = {p.bg, p.card, p.ink, p.muted, p.primary, p.onPrimary,
                    p.primaryText, p.primarySoft, p.border, p.income, p.expense,
                    p.warn, p.track, p.inputBg, p.dangerBg, p.dangerBorder,
                    p.hero, p.heroLabel, p.heroSub};
            boolean opaque = true;
            for (int c : all) if ((c >>> 24) != 0xFF) opaque = false;
            check(m + " palette tokens all opaque", opaque);
            check(m + " card differs from bg", p.card != p.bg);
            check(m + " border differs from card", p.border != p.card);
        }
        check("dark bg is darker than light bg",
                DesignTokens.relativeLuminance(DesignTokens.DARK.bg)
                        < DesignTokens.relativeLuminance(DesignTokens.LIGHT.bg));
        check("palette(dark) selects dark", DesignTokens.palette(true) == DesignTokens.DARK);
        check("palette(light) selects light", DesignTokens.palette(false) == DesignTokens.LIGHT);

        // ---- source accents: graphic-level contrast >= 3:1 on card ----
        for (String s : new String[]{"微信", "支付宝", "饭卡", "银行卡", "手动", "未知"}) {
            contrast("light source " + s, DesignTokens.sourceColor(s, false),
                    DesignTokens.LIGHT.card, 3.0);
            contrast("dark source " + s, DesignTokens.sourceColor(s, true),
                    DesignTokens.DARK.card, 3.0);
        }

        // ---- touch sizes & spacing grid ----
        check("touch min >= 48dp", DesignTokens.TOUCH_MIN_DP >= 48);
        check("button min >= 48dp", DesignTokens.BUTTON_MIN_DP >= 48);
        check("chip min >= 48dp", DesignTokens.CHIP_MIN_DP >= 48);
        check("nav min >= 48dp", DesignTokens.NAV_MIN_DP >= 48);
        check("row min >= 48dp", DesignTokens.ROW_MIN_DP >= 48);
        check("input min >= 48dp", DesignTokens.INPUT_MIN_DP >= 48);
        check("spacing unit is 8dp grid", DesignTokens.SPACING_UNIT_DP == 8);
        check("page padding on grid",
                DesignTokens.PAGE_PADDING_DP % DesignTokens.SPACING_UNIT_DP == 0);

        // ---- motion durations in the 150-300ms comfort band ----
        check("page transition 150-300ms",
                DesignTokens.PAGE_TRANSITION_MS >= 150 && DesignTokens.PAGE_TRANSITION_MS <= 300);
        check("dialog transition 150-300ms",
                DesignTokens.DIALOG_TRANSITION_MS >= 150 && DesignTokens.DIALOG_TRANSITION_MS <= 300);

        // ---- lighten ----
        check("lighten 0 keeps color", DesignTokens.lighten(0xFF0F766E, 0) == 0xFF0F766E);
        check("lighten 1 is white", DesignTokens.lighten(0xFF0F766E, 1) == 0xFFFFFFFF);
        check("lighten raises luminance",
                DesignTokens.relativeLuminance(DesignTokens.lighten(0xFF0F766E, 0.4))
                        > DesignTokens.relativeLuminance(0xFF0F766E));

        // ---- recent categories ----
        List<String> valid = Arrays.asList("餐饮-正餐", "餐饮-外卖", "交通-打车", "其他支出");
        List<String> hist = Arrays.asList("餐饮-外卖", "交通-打车", "餐饮-外卖",
                "已删除分类", "餐饮-正餐", "", null);
        check("recent dedupes, drops invalid, keeps order",
                UiLogic.recentCategories(hist, valid, 6)
                        .equals(Arrays.asList("餐饮-外卖", "交通-打车", "餐饮-正餐")));
        check("recent respects limit",
                UiLogic.recentCategories(hist, valid, 2)
                        .equals(Arrays.asList("餐饮-外卖", "交通-打车")));
        check("recent null history empty",
                UiLogic.recentCategories(null, valid, 6).isEmpty());
        check("pushRecent moves to front",
                UiLogic.pushRecent(Arrays.asList("交通-打车", "餐饮-正餐"), "餐饮-正餐", 6)
                        .equals(Arrays.asList("餐饮-正餐", "交通-打车")));
        check("pushRecent caps length",
                UiLogic.pushRecent(Arrays.asList("a", "b", "c"), "d", 3)
                        .equals(Arrays.asList("d", "a", "b")));
        check("recent join/split round-trip",
                UiLogic.splitRecent(UiLogic.joinRecent(Arrays.asList("餐饮-正餐", "交通-打车")))
                        .equals(Arrays.asList("餐饮-正餐", "交通-打车")));
        check("splitRecent empty", UiLogic.splitRecent("").isEmpty()
                && UiLogic.splitRecent(null).isEmpty());

        // ---- pending + search ----
        check("pending expense detected", UiLogic.isPending("微信支付（待填收款方）"));
        check("pending income detected", UiLogic.isPending("支付宝收入（待填付款方）"));
        check("normal title not pending", !UiLogic.isPending("第二餐厅一楼"));
        check("null title not pending", !UiLogic.isPending(null));
        check("search empty matches all",
                UiLogic.matchesSearch("食堂", "餐饮-正餐", "饭卡", "", ""));
        check("search title substring",
                UiLogic.matchesSearch("第二餐厅一楼", "餐饮-正餐", "饭卡", "", "餐厅"));
        check("search category substring",
                UiLogic.matchesSearch("x", "餐饮-外卖", "微信", "", "外卖"));
        check("search source substring",
                UiLogic.matchesSearch("x", "其他支出", "支付宝", "", "支付"));
        check("search note substring",
                UiLogic.matchesSearch("x", "其他支出", "手动", "和张三聚餐", "张三"));
        check("search no match",
                !UiLogic.matchesSearch("食堂", "餐饮-正餐", "饭卡", "", "地铁"));
        check("search case-insensitive",
                UiLogic.matchesSearch("KFC", "餐饮-正餐", "微信", "", "kfc"));
        check("search null fields safe",
                !UiLogic.matchesSearch(null, null, null, null, "x"));

        System.out.println("TestV12: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
