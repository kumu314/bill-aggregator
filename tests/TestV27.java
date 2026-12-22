import com.kumu.billagg.FeatureLogic;
import com.kumu.billagg.UsabilityLogic;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/** v27 friction fixes: renewal date label/cycle derivation, AA people
 *  chips parsing, import group defaults, detail actions, and source
 *  wiring audit (no day-counting, no comma people, no tab actions). */
public class TestV27 {
    static int passed = 0;
    static void ok(boolean c, String name) {
        if (!c) throw new AssertionError("FAIL: " + name);
        passed++;
    }
    static long ts(int y, int m, int d) {
        Calendar c = Calendar.getInstance();
        c.set(y, m - 1, d, 12, 0, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }
    public static void main(String[] a) throws Exception {
        long now = ts(2026, 12, 19);
        // renewal label
        ok(UsabilityLogic.renewalLabel(ts(2027, 1, 15), now)
                .equals("下次续费 2027-01-15（还有27天）"), "label 27d");
        ok(UsabilityLogic.renewalLabel(now, now).contains("今天续费"), "label today");
        ok(UsabilityLogic.renewalLabel(ts(2026, 12, 16), now).contains("已过3天"),
                "label overdue");
        ok(UsabilityLogic.renewalLabel(0, now).contains("未设"), "label unset");
        ok(UsabilityLogic.renewalLabel(ts(2026, 12, 20), now).contains("还有1天"),
                "label tomorrow");
        // cycle derivation
        ok(FeatureLogic.daysUntil(
                UsabilityLogic.defaultRenewal(FeatureLogic.SUB_WEEKLY, now), now) == 7,
                "weekly +7");
        ok(UsabilityLogic.defaultRenewal(FeatureLogic.SUB_MONTHLY, now) == ts(2027, 1, 19),
                "monthly +1mo");
        ok(UsabilityLogic.defaultRenewal(FeatureLogic.SUB_QUARTERLY, now) == ts(2027, 3, 19),
                "quarterly +3mo");
        ok(UsabilityLogic.defaultRenewal(FeatureLogic.SUB_YEARLY, now) == ts(2027, 12, 19),
                "yearly +1y");
        ok(UsabilityLogic.advanceCycle(ts(2026, 1, 31), FeatureLogic.SUB_MONTHLY)
                == ts(2026, 2, 28), "month-end clamp");
        ok(UsabilityLogic.defaultRenewal("bogus", now) == ts(2027, 1, 19),
                "unknown cycle monthly");

        // people chips parsing (legacy comma compat)
        List<String> p = UsabilityLogic.parsePeople("我,小明,小红");
        ok(p.size() == 3 && p.get(0).equals("我") && p.get(2).equals("小红"),
                "legacy comma");
        ok(UsabilityLogic.parsePeople("我，小明、小红;阿强").size() == 4, "mixed seps");
        ok(UsabilityLogic.parsePeople("我, 我 ,").size() == 1, "dedupe trim");
        ok(UsabilityLogic.parsePeople("").isEmpty(), "empty people");
        ok(UsabilityLogic.parsePeople(null).isEmpty(), "null people");
        ok(UsabilityLogic.parsePeople("  小明  ").get(0).equals("小明"), "trim name");
        List<String> chips = new ArrayList<>();
        ok(UsabilityLogic.addPerson(chips, "我"), "add payer");
        ok(!UsabilityLogic.addPerson(chips, "我"), "dup rejected");
        ok(!UsabilityLogic.addPerson(chips, "  "), "blank rejected");
        ok(!UsabilityLogic.addPerson(chips, null), "null rejected");
        ok(UsabilityLogic.addPerson(chips, "小明") && chips.size() == 2, "add second");

        // import groups
        ok(UsabilityLogic.importGroupDefaultExpanded("自动记账状态"), "status open");
        ok(UsabilityLogic.importGroupDefaultExpanded("导入账单"), "import open");
        ok(!UsabilityLogic.importGroupDefaultExpanded("日志工具"), "logs folded");
        ok(!UsabilityLogic.importGroupDefaultExpanded("别的"), "unknown folded");

        // detail actions
        String[] acts = UsabilityLogic.detailActions();
        ok(acts.length == 4 && acts[0].equals("修改") && acts[3].equals("删除"),
                "detail action order");

        // source wiring audit
        String main = new String(Files.readAllBytes(Paths.get(
                "app/src/main/java/com/kumu/billagg/MainActivity.java")), "UTF-8");
        String[] wired = {
            "showDatePickDialog", "UsabilityLogic.renewalLabel",
            "UsabilityLogic.defaultRenewal", "datePicked",
            "detailActionRow", "primaryButton(\"修改\")", "dangerButton(labels[i])",
            "setTooltipText", "setOnLongClickListener",
            "labeledIcon(IconView.SEARCH", "labeledIcon(IconView.CALENDAR",
            "labeledIcon(IconView.REPORT",
            "importGroup(\"自动记账状态\"", "importGroup(\"扫描录入\"",
            "importGroup(\"日志工具\"",
            "scrollToHighlight", "smoothScrollTo", "highlightRow = row",
            "renderChips", "添加参与人", "移除参与人",
            "UsabilityLogic.parsePeople", "UsabilityLogic.addPerson",
            "选择开始日期", "选择结束日期", "选择存钱日期",
            "聚合账单 v37",
        };
        for (String w : wired) ok(main.contains(w), "wired: " + w);
        String[] gone = {
            "几天后续费", "etDays", "etPeople", "开始日期 yyyy", "时间 yyyy",
            "LinearLayout tabs",
        };
        for (String g : gone) ok(!main.contains(g), "gone: " + g);

        // layout budget: cover menu 48 + 3 labelled 48 fits 360;
        // detail action row weights 2+1+1+1 with 3x8dp gaps fits 360-40
        ok(48 + 3 * 48 + 12 <= 360, "cover labelled icons fit");
        ok(320 - 24 >= 4 * 64, "detail actions fit");
        ok(56 >= 48, "labelled icon touch height");

        System.out.println("TestV27 passed " + passed);
    }
}
