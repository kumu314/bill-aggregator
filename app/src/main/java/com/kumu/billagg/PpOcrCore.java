package com.kumu.billagg;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;

import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * On-device Chinese OCR pipeline (v33): PP-OCRv4 mobile detection +
 * recognition models (PaddleOCR, Apache-2.0; ONNX conversions by
 * RapidOCR, Apache-2.0) running on ONNX Runtime (Microsoft, MIT).
 * Pipeline logic (preprocess / DBNet box extraction / CTC decode)
 * written here from the published PP-OCR method; no GPL code copied.
 *
 * Everything runs locally: this class opens no sockets and the
 * caller feeds it pixels already on the phone. Input is plain ARGB
 * pixels so the same code is exercised on the JVM with the desktop
 * ONNX Runtime jar against synthetic bill screenshots.
 *
 * Screenshots are upright, so the angle-classification stage of
 * PP-OCR is intentionally skipped.
 */
public class PpOcrCore implements AutoCloseable {

    public static class Line {
        public String text;
        public float score;
        public int x, y, w, h;
        Line(String text, float score, int x, int y, int w, int h) {
            this.text = text; this.score = score;
            this.x = x; this.y = y; this.w = w; this.h = h;
        }
    }

    private static final int DET_LIMIT = 960;      // limit_side_len
    private static final float DET_THRESH = 0.3f;  // DB binarize
    private static final float BOX_THRESH = 0.5f;  // mean prob in box
    private static final float UNCLIP = 1.6f;
    private static final int REC_H = 48;
    private static final int REC_MAX_W = 640;

    private final OrtEnvironment env;
    private final OrtSession detSession;
    private final OrtSession recSession;
    private final List<String> dict; // index 0 = CTC blank handled by caller offset

    public PpOcrCore(byte[] detModel, byte[] recModel, List<String> dictLines)
            throws OrtException {
        env = OrtEnvironment.getEnvironment();
        OrtSession.SessionOptions opts = new OrtSession.SessionOptions();
        opts.setIntraOpNumThreads(4);
        opts.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);
        detSession = env.createSession(detModel, opts);
        recSession = env.createSession(recModel, opts);
        dict = new ArrayList<>();
        dict.add(""); // CTC blank at 0
        for (String s : dictLines) dict.add(s);
        dict.add(" "); // PP-OCR appends space as last class
    }

    /** Recognize all text lines in an ARGB image, row-major order. */
    public List<Line> recognize(int[] argb, int width, int height) throws OrtException {
        List<int[]> boxes = detect(argb, width, height);
        List<Line> lines = new ArrayList<>();
        for (int[] b : boxes) {
            Line ln = recognizeBox(argb, width, height, b);
            if (ln != null && !ln.text.trim().isEmpty()) lines.add(ln);
        }
        sortRowMajor(lines);
        return lines;
    }

    // ---------------- detection (DBNet) ----------------

    /** Returns boxes {x,y,w,h} in original image coordinates. */
    List<int[]> detect(int[] argb, int width, int height) throws OrtException {
        float ratio = Math.min(1f, (float) DET_LIMIT / Math.max(width, height));
        int dw = Math.max(32, round32(Math.round(width * ratio)));
        int dh = Math.max(32, round32(Math.round(height * ratio)));
        int[] small = resize(argb, width, height, dw, dh);
        float[] input = new float[3 * dw * dh];
        float[] mean = {0.485f, 0.456f, 0.406f};
        float[] std = {0.229f, 0.224f, 0.225f};
        for (int i = 0; i < dw * dh; i++) {
            int p = small[i];
            input[i] = (((p >> 16) & 0xFF) / 255f - mean[0]) / std[0];
            input[dw * dh + i] = (((p >> 8) & 0xFF) / 255f - mean[1]) / std[1];
            input[2 * dw * dh + i] = ((p & 0xFF) / 255f - mean[2]) / std[2];
        }
        float[] prob;
        try (OnnxTensor t = OnnxTensor.createTensor(env,
                FloatBuffer.wrap(input), new long[]{1, 3, dh, dw});
             OrtSession.Result r = detSession.run(singleInput(detSession, t))) {
            prob = tensorFloats(r);
        }
        // prob map is dh x dw (model preserves input size)
        List<int[]> boxes = extractBoxes(prob, dw, dh);
        List<int[]> out = new ArrayList<>();
        float sx = (float) width / dw, sy = (float) height / dh;
        for (int[] b : boxes) {
            int x = clamp(Math.round(b[0] * sx), 0, width - 1);
            int y = clamp(Math.round(b[1] * sy), 0, height - 1);
            int w = clamp(Math.round(b[2] * sx), 1, width - x);
            int h = clamp(Math.round(b[3] * sy), 1, height - y);
            if (w >= 8 && h >= 8) out.add(new int[]{x, y, w, h});
        }
        return out;
    }

    /**
     * Connected components over the binarized probability map;
     * each component becomes an axis-aligned box, expanded by the
     * DB unclip distance (area * ratio / perimeter). Bill-list text
     * is horizontal, so axis-aligned boxes are sufficient and far
     * more predictable than polygon clipping.
     */
    public static List<int[]> extractBoxes(float[] prob, int w, int h) {
        boolean[] bin = new boolean[w * h];
        for (int i = 0; i < w * h; i++) bin[i] = prob[i] > DET_THRESH;
        boolean[] seen = new boolean[w * h];
        List<int[]> boxes = new ArrayList<>();
        int[] stack = new int[w * h];
        for (int start = 0; start < w * h; start++) {
            if (!bin[start] || seen[start]) continue;
            int sp = 0;
            stack[sp++] = start;
            seen[start] = true;
            int minX = w, maxX = 0, minY = h, maxY = 0, area = 0;
            double probSum = 0;
            while (sp > 0) {
                int cur = stack[--sp];
                int cx = cur % w, cy = cur / w;
                area++;
                probSum += prob[cur];
                if (cx < minX) minX = cx;
                if (cx > maxX) maxX = cx;
                if (cy < minY) minY = cy;
                if (cy > maxY) maxY = cy;
                // 4-neighbours
                if (cx > 0 && bin[cur - 1] && !seen[cur - 1]) { seen[cur - 1] = true; stack[sp++] = cur - 1; }
                if (cx < w - 1 && bin[cur + 1] && !seen[cur + 1]) { seen[cur + 1] = true; stack[sp++] = cur + 1; }
                if (cy > 0 && bin[cur - w] && !seen[cur - w]) { seen[cur - w] = true; stack[sp++] = cur - w; }
                if (cy < h - 1 && bin[cur + w] && !seen[cur + w]) { seen[cur + w] = true; stack[sp++] = cur + w; }
            }
            int bw = maxX - minX + 1, bh = maxY - minY + 1;
            if (bw < 6 || bh < 6) continue;
            if (area < 30) continue;
            if (probSum / area < BOX_THRESH) continue;
            // A component spanning nearly the whole width and tall is
            // usually a background blob, not a text line.
            if (bw > w * 0.98 && bh > h * 0.5) continue;
            int dist = Math.max(2, Math.round(area * UNCLIP / (2f * (bw + bh))));
            int x = Math.max(0, minX - dist);
            int y = Math.max(0, minY - dist);
            int x2 = Math.min(w - 1, maxX + dist);
            int y2 = Math.min(h - 1, maxY + dist);
            boxes.add(new int[]{x, y, x2 - x + 1, y2 - y + 1});
        }
        return mergeOverlapping(boxes);
    }

    /** Merge boxes that overlap heavily (same line split by DB). */
    static List<int[]> mergeOverlapping(List<int[]> boxes) {
        List<int[]> out = new ArrayList<>();
        for (int[] b : boxes) {
            int[] hit = null;
            for (int[] o : out) {
                int ix = Math.min(o[0] + o[2], b[0] + b[2]) - Math.max(o[0], b[0]);
                int iy = Math.min(o[1] + o[3], b[1] + b[3]) - Math.max(o[1], b[1]);
                if (ix > 0 && iy > Math.min(o[3], b[3]) * 0.6) { hit = o; break; }
            }
            if (hit == null) {
                out.add(new int[]{b[0], b[1], b[2], b[3]});
            } else {
                int x = Math.min(hit[0], b[0]);
                int y = Math.min(hit[1], b[1]);
                int x2 = Math.max(hit[0] + hit[2], b[0] + b[2]);
                int y2 = Math.max(hit[1] + hit[3], b[1] + b[3]);
                hit[0] = x; hit[1] = y; hit[2] = x2 - x; hit[3] = y2 - y;
            }
        }
        return out;
    }

    // ---------------- recognition (CRNN/SVTR + CTC) ----------------

    Line recognizeBox(int[] argb, int width, int height, int[] box) throws OrtException {
        int x = box[0], y = box[1], w = box[2], h = box[3];
        int[] crop = new int[w * h];
        for (int row = 0; row < h; row++) {
            System.arraycopy(argb, (y + row) * width + x, crop, row * w, w);
        }
        int rw = clamp(Math.round((float) REC_H * w / h), 16, REC_MAX_W);
        int[] resized = resize(crop, w, h, rw, REC_H);
        float[] input = new float[3 * REC_H * rw];
        for (int i = 0; i < REC_H * rw; i++) {
            int p = resized[i];
            input[i] = (((p >> 16) & 0xFF) / 255f - 0.5f) / 0.5f;
            input[REC_H * rw + i] = (((p >> 8) & 0xFF) / 255f - 0.5f) / 0.5f;
            input[2 * REC_H * rw + i] = ((p & 0xFF) / 255f - 0.5f) / 0.5f;
        }
        float[] logits;
        long[] shape;
        try (OnnxTensor t = OnnxTensor.createTensor(env,
                FloatBuffer.wrap(input), new long[]{1, 3, REC_H, rw});
             OrtSession.Result r = recSession.run(singleInput(recSession, t))) {
            OnnxTensor out = (OnnxTensor) r.get(0);
            shape = out.getInfo().getShape();
            logits = tensorFloats(r);
        }
        // shape [1, T, C]
        int steps = (int) shape[1];
        int classes = (int) shape[2];
        return new Line(ctcDecode(logits, steps, classes, dict),
                ctcScore(logits, steps, classes), x, y, w, h);
    }

    /** Greedy CTC decode: argmax per step, collapse repeats, drop blank. */
    public static String ctcDecode(float[] logits, int steps, int classes, List<String> dict) {
        StringBuilder sb = new StringBuilder();
        int prev = -1;
        for (int t = 0; t < steps; t++) {
            int best = argmax(logits, t * classes, classes);
            if (best != 0 && best != prev && best < dict.size()) {
                sb.append(dict.get(best));
            }
            prev = best;
        }
        return sb.toString();
    }

    public static float ctcScore(float[] logits, int steps, int classes) {
        double sum = 0;
        int n = 0, prev = -1;
        for (int t = 0; t < steps; t++) {
            int best = argmax(logits, t * classes, classes);
            if (best != 0 && best != prev) {
                // PP-OCR rec head already emits probabilities; only
                // softmax when values look like raw logits.
                float v = logits[t * classes + best];
                sum += (v >= 0f && v <= 1f) ? v
                        : softmaxProb(logits, t * classes, classes, best);
                n++;
            }
            prev = best;
        }
        return n == 0 ? 0f : (float) (sum / n);
    }

    private static int argmax(float[] a, int off, int len) {
        int best = 0;
        for (int i = 1; i < len; i++) if (a[off + i] > a[off + best]) best = i;
        return best;
    }

    private static float softmaxProb(float[] a, int off, int len, int idx) {
        float max = a[off + argmax(a, off, len)];
        double sum = 0;
        for (int i = 0; i < len; i++) sum += Math.exp(a[off + i] - max);
        return (float) (Math.exp(a[off + idx] - max) / sum);
    }

    // ---------------- helpers ----------------

    private Map<String, OnnxTensor> singleInput(OrtSession s, OnnxTensor t) {
        Map<String, OnnxTensor> m = new HashMap<>();
        m.put(s.getInputNames().iterator().next(), t);
        return m;
    }

    private float[] tensorFloats(OrtSession.Result r) throws OrtException {
        OnnxTensor out = (OnnxTensor) r.get(0);
        FloatBuffer fb = out.getFloatBuffer();
        float[] arr = new float[fb.remaining()];
        fb.get(arr);
        return arr;
    }

    /** Bilinear resize of ARGB pixels. */
    public static int[] resize(int[] src, int sw, int sh, int dw, int dh) {
        int[] dst = new int[dw * dh];
        float xRatio = (float) sw / dw, yRatio = (float) sh / dh;
        for (int y = 0; y < dh; y++) {
            float sy = (y + 0.5f) * yRatio - 0.5f;
            int y0 = clamp((int) Math.floor(sy), 0, sh - 1);
            int y1 = Math.min(y0 + 1, sh - 1);
            float fy = clampF(sy - y0, 0f, 1f);
            for (int x = 0; x < dw; x++) {
                float sx = (x + 0.5f) * xRatio - 0.5f;
                int x0 = clamp((int) Math.floor(sx), 0, sw - 1);
                int x1 = Math.min(x0 + 1, sw - 1);
                float fx = clampF(sx - x0, 0f, 1f);
                int p00 = src[y0 * sw + x0], p10 = src[y0 * sw + x1];
                int p01 = src[y1 * sw + x0], p11 = src[y1 * sw + x1];
                int r = bilerp((p00 >> 16) & 0xFF, (p10 >> 16) & 0xFF,
                        (p01 >> 16) & 0xFF, (p11 >> 16) & 0xFF, fx, fy);
                int g = bilerp((p00 >> 8) & 0xFF, (p10 >> 8) & 0xFF,
                        (p01 >> 8) & 0xFF, (p11 >> 8) & 0xFF, fx, fy);
                int b = bilerp(p00 & 0xFF, p10 & 0xFF, p01 & 0xFF, p11 & 0xFF, fx, fy);
                dst[y * dw + x] = 0xFF000000 | (r << 16) | (g << 8) | b;
            }
        }
        return dst;
    }

    private static int bilerp(int a, int b, int c, int d, float fx, float fy) {
        float top = a + (b - a) * fx;
        float bot = c + (d - c) * fx;
        return Math.round(top + (bot - top) * fy);
    }

    /** Top-to-bottom, left-to-right within overlapping rows. */
    static void sortRowMajor(List<Line> lines) {
        Collections.sort(lines, new Comparator<Line>() {
            @Override public int compare(Line a, Line b) {
                int aMid = a.y + a.h / 2, bMid = b.y + b.h / 2;
                int tol = Math.max(a.h, b.h) / 2;
                if (Math.abs(aMid - bMid) > tol) return aMid - bMid;
                return a.x - b.x;
            }
        });
    }

    private static int round32(int v) {
        return Math.max(32, Math.round(v / 32f) * 32);
    }
    private static int clamp(int v, int lo, int hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
    private static float clampF(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    @Override public void close() {
        try { detSession.close(); } catch (Exception ignored) { }
        try { recSession.close(); } catch (Exception ignored) { }
    }
}
