import java.nio.file.Files;
import java.nio.file.Paths;

/** v29 artistic logo: D/E/F concepts, chosen E 枯木新芽账, assets + wiring. */
public class TestV29 {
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
        for (String n : new String[]{"concept-d", "concept-e", "concept-f", "logo-final-1024"}) {
            int[] s = pngSize("icon/" + n + ".png");
            ok(s[0] == 1024 && s[1] == 1024, n + " 1024");
        }
        ok(Files.exists(Paths.get("icon/icon-concepts-v29.png")), "v29 sheet exists");
        String script = read("icon/make_icons_v29.py");
        ok(script.contains("SS = 4"), "4x supersample");
        ok(script.contains("concept_d") && script.contains("concept_e")
                && script.contains("concept_f"), "three concepts in script");
        ok(script.contains("chosen: E"), "chosen E recorded");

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
        ok(fg.contains("三弧抱账"), "fg named v30");
        ok(fg.contains("#34E082") && fg.contains("#FFA638") && fg.contains("#40A5FF"),
                "three accent colours");
        ok(fg.contains("#6FD3C5"), "jade fold");
        String mono = read(base + "drawable/ic_launcher_mono.xml");
        ok(mono.contains("#FFFFFF") && !mono.contains("#34E082"), "mono single colour");
        ok(read(base + "drawable/ic_stat_bill.xml").contains("viewportWidth=\"24\""),
                "stat 24 viewport");
        String manifest = read("app/src/main/AndroidManifest.xml");
        ok(manifest.contains("versionCode=\"37\""), "versionCode 30");
        ok(manifest.contains("versionName=\"37.0\""), "versionName 30.0");
        ok(read("build.sh").contains("BillAgg-v37.apk"), "build outputs v30");
        ok(read("app/src/main/java/com/kumu/billagg/DbHelper.java")
                .contains("null, 37)"), "db v30 no schema change");
        String main = read("app/src/main/java/com/kumu/billagg/MainActivity.java");
        ok(main.contains("三弧抱账"), "about logo story v30");
        ok(main.contains("聚合账单 v37"), "about version v30");
        ok(main.contains("R.mipmap.ic_launcher"), "in-app logo");
        System.out.println("TestV29 passed " + passed);
    }
}
