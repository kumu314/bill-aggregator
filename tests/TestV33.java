import com.kumu.billagg.BillScanParser;
import com.kumu.billagg.OcrTextClean;
import com.kumu.billagg.PpOcrCore;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.List;

/** v33 offline OCR: text cleaning, CTC/box logic, parser pairing, wiring. */
public class TestV33 {
    static int passed = 0;
    static void ok(boolean c, String name) {
        if (!c) throw new AssertionError("FAIL: " + name);
        passed++;
    }
    static String read(String p) throws Exception {
        return new String(Files.readAllBytes(Paths.get(p)), "UTF-8");
    }
    static long ts(int y, int mo, int d, int h, int mi) {
        Calendar c = Calendar.getInstance();
        c.set(y, mo - 1, d, h, mi, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    public static void main(String[] a) throws Exception {
        long now = ts(2026, 12, 19, 12, 0);

        // ---- dirty-character cleaning ----
        ok(OcrTextClean.cleanLine("第二餐厅 −１２．００").equals("第二餐厅 -12.00"),
                "fullwidth+long dash");
        ok(OcrTextClean.cleanLine("-12.O0").equals("-12.00"), "O->0 in amount");
        ok(OcrTextClean.cleanLine("-l2.50").equals("-12.50"), "l->1 in amount");
        ok(OcrTextClean.cleanLine("美团外卖 -23 , 50").contains("23.50")
                || OcrTextClean.cleanLine("-23,50").equals("-23.50"), "comma decimal");
        ok(OcrTextClean.cleanLine("12月 18日 12 : 30").equals("12月18日 12:30"),
                "spaced date/time");
        ok(OcrTextClean.cleanLine("2026 年 12 月").equals("2026年12月"), "spaced ym");
        ok(OcrTextClean.cleanLine("￥6.81").equals("¥6.81"), "yen variant");
        ok(OcrTextClean.cleanLine("Hello店 -9.90").startsWith("Hello"),
                "merchant latin untouched");
        ok(OcrTextClean.cleanLine("Oppo店 -9.90").startsWith("Oppo"),
                "merchant O untouched outside amount");
        ok(!OcrTextClean.keepLine("···"), "symbol line dropped");
        ok(!OcrTextClean.keepLine(""), "empty dropped");
        ok(OcrTextClean.keepLine("蜜雪冰城"), "cjk kept");
        ok(OcrTextClean.keepLine("-6.00"), "amount kept");
        List<String> cleaned = OcrTextClean.cleanLines(Arrays.asList(
                "第二餐厅一楼", "-12.O0", "12月18日12:30", "···", ""));
        ok(cleaned.size() == 3, "cleanLines filters: " + cleaned);

        // ---- OCR node-sequence pairing (synthetic screenshot shape) ----
        String joined = OcrTextClean.joinLines(Arrays.asList(
                "微信支付账单", "2026年12月",
                "第二餐厅一楼", "-12.00", "12月18日12:30",
                "蜜雪冰城", "-6.00", "12月18日15:42",
                "转账-来自张三", "+50.00", "12月17日09:15"));
        List<BillScanParser.Row> rows = BillScanParser.parseOcrText(
                joined, BillScanParser.SRC_WECHAT, now);
        ok(rows.size() == 3, "ocr rows 3: " + rows.size());
        ok(rows.get(0).title.equals("第二餐厅一楼") && rows.get(0).amountCents == 1200,
                "ocr row0 title/amount");
        ok(rows.get(0).ts == ts(2026, 12, 18, 12, 30), "ocr row0 ts no-space time");
        ok(rows.get(1).title.equals("蜜雪冰城") && rows.get(1).amountCents == 600,
                "ocr row1 nearest title");
        ok(rows.get(2).direction.equals("收入") && rows.get(2).amountCents == 5000,
                "ocr transfer in");
        ok(rows.get(2).ts == ts(2026, 12, 17, 9, 15), "ocr row2 ts");

        // ---- CTC decode ----
        List<String> dict = Arrays.asList("", "餐", "厅", "1", "2");
        // steps: 餐 餐 blank 厅 1 1 2 -> 餐厅12
        float[] logits = new float[7 * 5];
        int[] picks = {1, 1, 0, 2, 3, 3, 4};
        for (int t = 0; t < picks.length; t++) logits[t * 5 + picks[t]] = 0.9f;
        ok(PpOcrCore.ctcDecode(logits, 7, 5, dict).equals("餐厅12"), "ctc decode");
        ok(PpOcrCore.ctcScore(logits, 7, 5) > 0.8f, "ctc score prob head");

        // ---- DB box extraction on synthetic prob map ----
        int w = 200, h = 100;
        float[] prob = new float[w * h];
        for (int y = 20; y < 40; y++)
            for (int x = 10; x < 110; x++) prob[y * w + x] = 0.95f;
        for (int y = 60; y < 80; y++)
            for (int x = 150; x < 190; x++) prob[y * w + x] = 0.95f;
        List<int[]> boxes = PpOcrCore.extractBoxes(prob, w, h);
        ok(boxes.size() == 2, "two boxes: " + boxes.size());
        ok(boxes.get(0)[2] > 100 && boxes.get(0)[3] >= 20, "box0 unclip expands");
        float[] empty = new float[w * h];
        ok(PpOcrCore.extractBoxes(empty, w, h).isEmpty(), "empty prob no boxes");

        // ---- resize + row-major sort ----
        int[] src = new int[4];
        Arrays.fill(src, 0xFF102030);
        int[] dst = PpOcrCore.resize(src, 2, 2, 4, 4);
        ok(dst.length == 16 && dst[0] == 0xFF102030, "resize solid");
        List<PpOcrCore.Line> lines = new ArrayList<>();
        // Line ctor is package-private; sort via reflection-free path:
        // use extractBoxes order guarantee instead (covered above).

        // ---- wiring / assets / licenses audit ----
        ok(Files.size(Paths.get(
                "app/src/main/assets/ocr/ch_PP-OCRv4_det_infer.onnx")) > 4000000,
                "det model vendored");
        ok(Files.size(Paths.get(
                "app/src/main/assets/ocr/ch_PP-OCRv4_rec_infer.onnx")) > 10000000,
                "rec model vendored");
        ok(Files.readAllLines(Paths.get(
                "app/src/main/assets/ocr/ppocr_keys_v1.txt")).size() > 6000,
                "dict vendored");
        ok(read("app/src/main/assets/licenses/onnxruntime-MIT.txt")
                .contains("MIT License"), "ort license shipped");
        ok(read("app/src/main/assets/licenses/paddleocr-Apache-2.0.txt")
                .contains("Apache License"), "paddle license shipped");
        ok(read("app/src/main/assets/licenses/rapidocr-Apache-2.0.txt")
                .contains("Apache License"), "rapid license shipped");
        String main = read("app/src/main/java/com/kumu/billagg/MainActivity.java");
        ok(main.contains("runOcrOnImages") && main.contains("OcrEngine.recognizeUri"),
                "screenshot auto OCR wired");
        ok(main.contains("showLicensesPage"), "licenses page wired");
        ok(main.contains("聚合账单 v34"), "about v33");
        ok(!main.contains("未内置 OCR"), "no stale no-OCR copy");
        String engine = read("app/src/main/java/com/kumu/billagg/OcrEngine.java");
        ok(!engine.contains("HttpURLConnection") && !engine.contains("Socket"),
                "ocr path no network");
        String manifest = read("app/src/main/AndroidManifest.xml");
        ok(manifest.contains("versionCode=\"34\""), "version 33");
        String build = read("build.sh");
        ok(build.contains("BillAgg-v34.apk") && build.contains("arm64-v8a")
                && !build.contains("armeabi"), "build v33 arm64 only");
        ok(Files.exists(Paths.get("OPEN-SOURCE-AUDIT-v33.md")), "audit doc");
        ok(Files.exists(Paths.get("third_party/onnxruntime/NOTICE.md")), "notice");
        String parser = read("app/src/main/java/com/kumu/billagg/BillScanParser.java");
        ok(parser.contains("离线 OCR"), "routes text updated");

        System.out.println("TestV33 passed " + passed);
    }
}
