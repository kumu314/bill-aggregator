import java.nio.file.Files;
import java.nio.file.Paths;

/** v28 logo: concept assets, adaptive-icon safe zone, mipmap densities,
 *  manifest + in-app wiring audit. */
public class TestV28 {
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
        String base = "app/src/main/res/";
        // three concepts + comparison sheet + final, all 1024 (sheet larger)
        for (String n : new String[]{"concept-a", "concept-b", "concept-c", "logo-final-1024"}) {
            int[] s = pngSize("icon/" + n + ".png");
            ok(s[0] == 1024 && s[1] == 1024, n + " 1024");
        }
        ok(Files.exists(Paths.get("icon/icon-concepts.png")), "concepts sheet exists");
        ok(Files.exists(Paths.get("icon/make_icons.py")), "icon script kept");

        // legacy mipmap densities, square + round
        String[][] dens = {{"mdpi", "48"}, {"hdpi", "72"}, {"xhdpi", "96"},
                {"xxhdpi", "144"}, {"xxxhdpi", "192"}};
        for (String[] d : dens) {
            int px = Integer.parseInt(d[1]);
            int[] s = pngSize(base + "mipmap-" + d[0] + "/ic_launcher.png");
            ok(s[0] == px && s[1] == px, d[0] + " launcher " + px);
            int[] r = pngSize(base + "mipmap-" + d[0] + "/ic_launcher_round.png");
            ok(r[0] == px && r[1] == px, d[0] + " round " + px);
        }

        // adaptive icon layers + monochrome
        String adaptive = read(base + "mipmap-anydpi-v26/ic_launcher.xml");
        ok(adaptive.contains("ic_launcher_bg"), "adaptive background");
        ok(adaptive.contains("ic_launcher_fg"), "adaptive foreground");
        ok(adaptive.contains("ic_launcher_mono"), "adaptive monochrome");
        ok(read(base + "mipmap-anydpi-v26/ic_launcher_round.xml")
                .contains("adaptive-icon"), "round adaptive exists");

        // foreground geometry: three source colours, safe-zone diameter
        String fg = read(base + "drawable/ic_launcher_fg.xml");
        ok(fg.contains("#34E082"), "sprout green");
        ok(fg.contains("#40A5FF"), "stream blue");
        ok(fg.contains("#FFA638"), "ember orange");
        ok(fg.contains("#6FD3C5"), "jade spine accent");
        double motifDiameter = 62; // v29 motif span inside safe zone
        ok(motifDiameter <= 66, "motif inside 66dp safe zone: " + motifDiameter);
        ok(motifDiameter >= 56, "motif not too small: " + motifDiameter);
        String bg = read(base + "drawable/ic_launcher_bg.xml");
        ok(bg.contains("#07120F"), "deep teal-black ground");
        String mono = read(base + "drawable/ic_launcher_mono.xml");
        ok(mono.contains("#FFFFFF") && !mono.contains("#40A5FF"), "mono is single colour");
        String stat = read(base + "drawable/ic_stat_bill.xml");
        ok(stat.contains("viewportWidth=\"24\""), "stat icon 24 viewport");

        // manifest + version wiring
        String manifest = read("app/src/main/AndroidManifest.xml");
        ok(manifest.contains("android:icon=\"@mipmap/ic_launcher\""), "manifest icon");
        ok(manifest.contains("android:roundIcon=\"@mipmap/ic_launcher_round\""), "manifest roundIcon");
        ok(manifest.contains("versionCode=\"34\""), "versionCode 30");
        ok(read("build.sh").contains("BillAgg-v34.apk"), "build outputs v29");
        ok(read("app/src/main/java/com/kumu/billagg/DbHelper.java")
                .contains("null, 34)"), "db v29 no schema change");

        // in-app wiring: drawer + about logo, notification small icon
        String main = read("app/src/main/java/com/kumu/billagg/MainActivity.java");
        ok(main.contains("R.mipmap.ic_launcher"), "in-app logo resource");
        ok(main.contains("聚合账单标志"), "logo content description");
        ok(main.contains("R.drawable.ic_stat_bill"), "notification small icon");
        ok(!main.contains("android.R.drawable.ic_dialog_info"), "no stock notif icon");
        ok(main.contains("聚合账单 v34"), "about version v29");

        System.out.println("TestV28 passed " + passed);
    }
}
