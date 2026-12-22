import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;

/** v31 logo: Kumu 选定 H 三弧抱账, assets + wiring. */
public class TestV31 {
    static int passed = 0;
    static void ok(boolean c, String name) {
        if (!c) throw new AssertionError("FAIL: " + name);
        passed++;
    }
    static String read(String p) throws Exception {
        return new String(Files.readAllBytes(Paths.get(p)), "UTF-8");
    }
    static int[] pngSize(String p) throws Exception {
        byte[] b = Files.readAllBytes(Paths.get(p));
        ok(b.length > 24 && (b[0] & 0xFF) == 0x89 && b[1] == 'P', p + " is png");
        int w = ((b[16] & 0xFF) << 24) | ((b[17] & 0xFF) << 16)
                | ((b[18] & 0xFF) << 8) | (b[19] & 0xFF);
        int h = ((b[20] & 0xFF) << 24) | ((b[21] & 0xFF) << 16)
                | ((b[22] & 0xFF) << 8) | (b[23] & 0xFF);
        return new int[]{w, h};
    }

    public static void main(String[] a) throws Exception {
        for (String n : new String[]{"concept-g", "concept-h", "concept-i", "logo-final-1024"}) {
            int[] s = pngSize("icon/" + n + ".png");
            ok(s[0] == 1024 && s[1] == 1024, n + " 1024");
        }
        ok(Arrays.equals(Files.readAllBytes(Paths.get("icon/logo-final-1024.png")),
                Files.readAllBytes(Paths.get("icon/concept-h.png"))),
                "final logo is H concept");
        String script = read("icon/make_icons_v30.py");
        ok(script.contains("chosen: H"), "chosen H recorded");
        ok(script.contains("export_assets(icons[1])"), "exports H assets");
        ok(script.contains("Kumu 选定"), "Kumu choice recorded in script");

        String base = "app/src/main/res/";
        String[][] dens = {{"mdpi", "48"}, {"hdpi", "72"}, {"xhdpi", "96"},
                {"xxhdpi", "144"}, {"xxxhdpi", "192"}};
        for (String[] d : dens) {
            int px = Integer.parseInt(d[1]);
            int[] s = pngSize(base + "mipmap-" + d[0] + "/ic_launcher.png");
            ok(s[0] == px && s[1] == px, d[0] + " launcher " + px);
            int[] r = pngSize(base + "mipmap-" + d[0] + "/ic_launcher_round.png");
            ok(r[0] == px && r[1] == px, d[0] + " round " + px);
        }
        String fg = read(base + "drawable/ic_launcher_fg.xml");
        ok(fg.contains("三弧抱账"), "fg named H");
        ok(fg.contains("#34E082") && fg.contains("#40A5FF") && fg.contains("#FFA638"),
                "three source colours");
        ok(fg.contains("#6FD3C5"), "jade spine accent");
        ok(!fg.contains("三流汇账"), "no old G motif in fg");
        String mono = read(base + "drawable/ic_launcher_mono.xml");
        ok(mono.contains("三弧抱账") && mono.contains("#FFFFFF")
                && !mono.contains("#34E082"), "mono H single colour");
        String stat = read(base + "drawable/ic_stat_bill.xml");
        ok(stat.contains("三弧抱账") && stat.contains("viewportWidth=\"24\""),
                "stat H 24 viewport");
        String manifest = read("app/src/main/AndroidManifest.xml");
        ok(manifest.contains("versionCode=\"36\""), "versionCode 31");
        ok(manifest.contains("versionName=\"36.0\""), "versionName 31.0");
        ok(read("build.sh").contains("BillAgg-v36.apk"), "build outputs v31");
        ok(read("app/src/main/java/com/kumu/billagg/DbHelper.java")
                .contains("null, 36)"), "db v31 no schema change");
        String main = read("app/src/main/java/com/kumu/billagg/MainActivity.java");
        ok(main.contains("三弧抱账"), "about/drawer logo story H");
        ok(main.contains("Kumu 选定"), "Kumu choice in about");
        ok(main.contains("聚合账单 v36"), "about version v31");
        ok(main.contains("R.mipmap.ic_launcher"), "in-app logo");
        System.out.println("TestV31 passed " + passed);
    }
}
