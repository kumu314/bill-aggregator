package com.kumu.billagg;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Android wrapper around PpOcrCore (v33 offline OCR).
 *
 * Models ship in assets/ocr (PP-OCRv4 mobile det/rec, Apache-2.0,
 * ONNX conversions by RapidOCR) and run on ONNX Runtime (MIT,
 * arm64-v8a native libs only — see third_party/onnxruntime/NOTICE.md).
 * Recognition is fully on-device: no network request is made on
 * this path, screenshots never leave the phone.
 *
 * The engine is created lazily on first use (model load ~1s) and
 * reused. On a non-arm64 device the native library will not load;
 * callers get an exception and must say so honestly instead of
 * pretending recognition happened.
 */
public class OcrEngine {

    private static PpOcrCore core;

    public static synchronized PpOcrCore get(Context ctx) throws Exception {
        if (core == null) {
            byte[] det = readAsset(ctx, "ocr/ch_PP-OCRv4_det_infer.onnx");
            byte[] rec = readAsset(ctx, "ocr/ch_PP-OCRv4_rec_infer.onnx");
            List<String> dict = new ArrayList<>();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(
                    ctx.getAssets().open("ocr/ppocr_keys_v1.txt"),
                    StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) dict.add(line);
            }
            core = new PpOcrCore(det, rec, dict);
        }
        return core;
    }

    /** OCR one image; returns cleaned text lines in reading order. */
    public static List<String> recognizeUri(Context ctx, Uri uri) throws Exception {
        Bitmap bmp;
        try (InputStream in = ctx.getContentResolver().openInputStream(uri)) {
            bmp = BitmapFactory.decodeStream(in);
        }
        if (bmp == null) throw new IllegalStateException("图片读不出来");
        // Cap width: bill screenshots are tall; 1440px wide keeps
        // small text legible while bounding memory.
        if (bmp.getWidth() > 1440) {
            int nh = Math.round(bmp.getHeight() * 1440f / bmp.getWidth());
            Bitmap scaled = Bitmap.createScaledBitmap(bmp, 1440, nh, true);
            if (scaled != bmp) { bmp.recycle(); bmp = scaled; }
        }
        int w = bmp.getWidth(), h = bmp.getHeight();
        int[] px = new int[w * h];
        bmp.getPixels(px, 0, w, 0, 0, w, h);
        bmp.recycle();
        List<PpOcrCore.Line> lines = get(ctx).recognize(px, w, h);
        List<String> texts = new ArrayList<>();
        for (PpOcrCore.Line l : lines) {
            // Very low-confidence fragments are icon noise more often
            // than text; the parser would only turn them into junk.
            if (l.score >= 0.5f) texts.add(l.text);
        }
        return OcrTextClean.cleanLines(texts);
    }

    private static byte[] readAsset(Context ctx, String path) throws Exception {
        try (InputStream in = ctx.getAssets().open(path);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }
}
