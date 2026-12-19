package com.kumu.billagg;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;

import java.util.Random;

/**
 * Procedurally drawn landscape cover (v15 home header background).
 * Pure framework API, no AndroidX, no external images: gradient sky,
 * layered mountains with snow caps, sun or moon, clouds, a hot-air
 * balloon, birds, pine silhouettes and (at night) stars — all derived
 * deterministically from a seed, so the same seed always paints the
 * same scene and a different seed gives a fresh-but-stable variant.
 *
 * <p>Intended use: place it as the background of the home header card
 * and overlay title/balance text on top of it in the parent layout.
 * The view itself draws no text and is not clickable, so touches fall
 * through to whatever the parent puts above/below it. A soft bottom
 * scrim (on by default, see {@link #setScrimEnabled(boolean)}) keeps
 * white overlay text readable along the bottom edge; for text at the
 * top of the light palette, dark ink reads better against the pale sky.
 *
 * <p>Palettes: {@link #setDarkMode(boolean)} applies a ready-made
 * light/dark preset; {@link #setPalette(int, int, int, int)} accepts
 * custom colours and auto-detects night mode from the sky-top
 * luminance (dark sky → moon + stars, light sky → sun). Mountain
 * layers, cloud tint and tree silhouettes are derived by blending, so
 * any reasonable palette stays harmonious.
 *
 * <p>Accessibility: the cover is decorative, so it is marked
 * {@code IMPORTANT_FOR_ACCESSIBILITY_NO} with a descriptive
 * contentDescription in case the caller re-enables it. Overlay text
 * carries the actual information.
 */
public class CoverView extends View {

    // Light preset: teal sky into a warm horizon, brand hero mountains.
    private static final int LIGHT_SKY_TOP = 0xFF7FC8BC;
    private static final int LIGHT_SKY_BOTTOM = 0xFFF6E7C6;
    private static final int LIGHT_MOUNTAIN = DesignTokens.LIGHT.hero; // 0xFF115E59
    private static final int LIGHT_ACCENT = 0xFFE8833A;

    // Dark preset: deep teal night, muted horizon glow, amber accent.
    private static final int DARK_SKY_TOP = 0xFF0B2226;
    private static final int DARK_SKY_BOTTOM = 0xFF37594F;
    private static final int DARK_MOUNTAIN = 0xFF0C3B36;
    private static final int DARK_ACCENT = 0xFFF5B04C;

    private int skyTop = LIGHT_SKY_TOP;
    private int skyBottom = LIGHT_SKY_BOTTOM;
    private int mountain = LIGHT_MOUNTAIN;
    private int accent = LIGHT_ACCENT;
    private boolean night;
    private boolean scrimEnabled = true;
    private float cornerRadiusDp;

    private int seed = 42;
    private Bitmap photo; // v18 wallpaper (daily/custom), null = drawn scene

    // Seeded scene layout, all in normalised 0..1 coordinates so the
    // scene scales to any size without re-rolling the dice.
    private final float[][] peaks = new float[3][9];   // 3 layers x 9 points
    private final float[] starX = new float[80];
    private final float[] starY = new float[80];
    private final float[] starR = new float[80];
    private final int[] starA = new int[80];
    private final float[] cloudX = new float[5];
    private final float[] cloudY = new float[5];
    private final float[] cloudS = new float[5];
    private final float[] treeX = new float[16];
    private final float[] treeY = new float[16];
    private final float[] treeS = new float[16];
    private final float[] birdX = new float[4];
    private final float[] birdY = new float[4];
    private float sunXNorm = 0.74f;
    private float balloonXNorm = 0.22f;
    private float balloonYNorm = 0.30f;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();

    public CoverView(Context context) {
        super(context);
        init();
    }

    public CoverView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        setClickable(false);
        setFocusable(false);
        setContentDescription("风景封面插图");
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        regenerate();
    }

    // ------------------------------------------------------------------
    // Public API
    // ------------------------------------------------------------------

    /** Same seed → same scene; change it for a different landscape. */
    public void setSeed(int seed) {
        this.seed = seed;
        regenerate();
        invalidate();
    }

    public int getSeed() {
        return seed;
    }

    /** v18: photo wallpaper; null falls back to the drawn scene. */
    public void setBitmap(Bitmap bmp) {
        this.photo = bmp;
        invalidate();
    }

    public boolean hasBitmap() { return photo != null && !photo.isRecycled(); }

    /**
     * Custom palette. Mountain layers/clouds/trees are derived by
     * blending these four colours. Night mode (moon + stars instead of
     * sun) is auto-detected from {@code skyTop} luminance.
     *
     * @param skyTop    colour at the top of the sky gradient
     * @param skyBottom colour at the horizon
     * @param mountain  near-mountain colour (far layers lighten it)
     * @param accent    sun halo / balloon colour
     */
    public void setPalette(int skyTop, int skyBottom, int mountain, int accent) {
        this.skyTop = skyTop;
        this.skyBottom = skyBottom;
        this.mountain = mountain;
        this.accent = accent;
        this.night = DesignTokens.relativeLuminance(skyTop) < 0.08;
        invalidate();
    }

    /**
     * Applies the built-in light or dark preset palette (overwrites any
     * custom palette set earlier). Dark mode paints a moon and stars.
     */
    public void setDarkMode(boolean dark) {
        if (dark) {
            setPalette(DARK_SKY_TOP, DARK_SKY_BOTTOM, DARK_MOUNTAIN, DARK_ACCENT);
        } else {
            setPalette(LIGHT_SKY_TOP, LIGHT_SKY_BOTTOM, LIGHT_MOUNTAIN, LIGHT_ACCENT);
        }
        this.night = dark;
        invalidate();
    }

    public boolean isNight() {
        return night;
    }

    /**
     * Soft dark gradient along the bottom edge so white overlay text
     * stays readable. Default on; turn off if the overlay text sits at
     * the top or the parent already provides a scrim.
     */
    public void setScrimEnabled(boolean enabled) {
        this.scrimEnabled = enabled;
        invalidate();
    }

    /**
     * Rounds the painted corners (e.g. to match a 16dp card) without
     * needing the parent to clip. Default 0 (square).
     */
    public void setCornerRadiusDp(float radiusDp) {
        this.cornerRadiusDp = Math.max(0, radiusDp);
        invalidate();
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int desiredW = (int) dp(360);
        int desiredH = (int) dp(180);
        setMeasuredDimension(resolveSize(desiredW, widthSpec),
                resolveSize(desiredH, heightSpec));
    }

    // ------------------------------------------------------------------
    // Scene generation
    // ------------------------------------------------------------------

    private void regenerate() {
        Random rnd = new Random(seed * 2654435761L + 97);
        for (int layer = 0; layer < 3; layer++) {
            for (int i = 0; i < peaks[layer].length; i++) {
                // Edges lower than the middle so ridges feel composed.
                float edgeFade = 0.45f + 0.55f
                        * (float) Math.sin(Math.PI * i / (peaks[layer].length - 1));
                peaks[layer][i] = (0.25f + rnd.nextFloat() * 0.75f) * edgeFade;
            }
        }
        for (int i = 0; i < starX.length; i++) {
            starX[i] = rnd.nextFloat();
            starY[i] = rnd.nextFloat() * 0.55f;
            starR[i] = 0.6f + rnd.nextFloat() * 1.4f;
            starA[i] = 70 + rnd.nextInt(170);
        }
        for (int i = 0; i < cloudX.length; i++) {
            cloudX[i] = 0.06f + rnd.nextFloat() * 0.88f;
            cloudY[i] = 0.10f + rnd.nextFloat() * 0.26f;
            cloudS[i] = 0.7f + rnd.nextFloat() * 0.8f;
        }
        for (int i = 0; i < treeX.length; i++) {
            treeX[i] = 0.02f + rnd.nextFloat() * 0.96f;
            treeY[i] = 0.90f + rnd.nextFloat() * 0.09f;
            treeS[i] = 0.6f + rnd.nextFloat() * 0.9f;
        }
        for (int i = 0; i < birdX.length; i++) {
            birdX[i] = 0.12f + rnd.nextFloat() * 0.55f;
            birdY[i] = 0.14f + rnd.nextFloat() * 0.20f;
        }
        sunXNorm = 0.66f + rnd.nextFloat() * 0.18f;
        // Balloon sits opposite the sun/moon so they never overlap.
        balloonXNorm = sunXNorm > 0.6f
                ? 0.14f + rnd.nextFloat() * 0.16f
                : 0.70f + rnd.nextFloat() * 0.16f;
        balloonYNorm = 0.24f + rnd.nextFloat() * 0.14f;
    }

    // ------------------------------------------------------------------
    // Drawing
    // ------------------------------------------------------------------

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;

        int save = canvas.save();
        if (cornerRadiusDp > 0) {
            float r = dp(cornerRadiusDp);
            path.reset();
            rect.set(0, 0, w, h);
            path.addRoundRect(rect, r, r, Path.Direction.CW);
            canvas.clipPath(path);
        }

        if (hasBitmap()) {
            drawPhoto(canvas, w, h);
            if (scrimEnabled) drawScrim(canvas, w, h);
            canvas.restoreToCount(save);
            return;
        }
        drawSky(canvas, w, h);
        if (night) drawStars(canvas, w, h);
        drawSunOrMoon(canvas, w, h);
        drawClouds(canvas, w, h);
        if (h >= dp(90)) drawBalloon(canvas, w, h);
        drawBirds(canvas, w, h);
        drawMountains(canvas, w, h);
        drawForeground(canvas, w, h);
        if (scrimEnabled) drawScrim(canvas, w, h);

        canvas.restoreToCount(save);
    }

    private void drawPhoto(Canvas canvas, float w, float h) {
        // centerCrop: scale to fill, crop overflow symmetrically.
        float scale = Math.max(w / photo.getWidth(), h / photo.getHeight());
        float dw = photo.getWidth() * scale, dh = photo.getHeight() * scale;
        RectF dst = new RectF((w - dw) / 2f, (h - dh) / 2f, (w + dw) / 2f, (h + dh) / 2f);
        paint.setShader(null);
        paint.setAlpha(255);
        canvas.drawBitmap(photo, null, dst, paint);
        // top + bottom gradient masks so white icons/text stay readable
        LinearGradient top = new LinearGradient(0, 0, 0, h * 0.34f,
                Color.argb(120, 0, 0, 0), Color.TRANSPARENT, Shader.TileMode.CLAMP);
        paint.setShader(top);
        canvas.drawRect(0, 0, w, h * 0.34f, paint);
        LinearGradient bottom = new LinearGradient(0, h * 0.42f, 0, h,
                Color.TRANSPARENT, Color.argb(185, 0, 0, 0), Shader.TileMode.CLAMP);
        paint.setShader(bottom);
        canvas.drawRect(0, h * 0.42f, w, h, paint);
        paint.setShader(null);
    }

    private void drawSky(Canvas canvas, float w, float h) {
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(new LinearGradient(0, 0, 0, h,
                skyTop, skyBottom, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, w, h, paint);
        paint.setShader(null);
    }

    private void drawStars(Canvas canvas, float w, float h) {
        paint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < starX.length; i++) {
            paint.setColor(withAlpha(0xFFFFFFFF, starA[i]));
            canvas.drawCircle(starX[i] * w, starY[i] * h,
                    dp(starR[i] * 0.8f), paint);
        }
    }

    private void drawSunOrMoon(Canvas canvas, float w, float h) {
        float cx = sunXNorm * w;
        float cy = h * 0.27f;
        float r = Math.max(dp(14), Math.min(w, h) * 0.11f);
        paint.setStyle(Paint.Style.FILL);
        if (night) {
            // Halo, pale disc, sky-coloured bite for the crescent.
            paint.setColor(withAlpha(0xFFF3EFD8, 36));
            canvas.drawCircle(cx, cy, r * 1.9f, paint);
            paint.setColor(withAlpha(0xFFF3EFD8, 70));
            canvas.drawCircle(cx, cy, r * 1.35f, paint);
            paint.setColor(0xFFF6F1DC);
            canvas.drawCircle(cx, cy, r, paint);
            paint.setColor(blend(skyTop, skyBottom, 0.25f));
            canvas.drawCircle(cx + r * 0.45f, cy - r * 0.28f, r * 0.86f, paint);
        } else {
            paint.setColor(withAlpha(accent, 42));
            canvas.drawCircle(cx, cy, r * 2.1f, paint);
            paint.setColor(withAlpha(accent, 80));
            canvas.drawCircle(cx, cy, r * 1.45f, paint);
            paint.setColor(blend(accent, 0xFFFFFFFF, 0.35f));
            canvas.drawCircle(cx, cy, r, paint);
            paint.setColor(withAlpha(0xFFFFFFFF, 90));
            canvas.drawCircle(cx - r * 0.3f, cy - r * 0.3f, r * 0.45f, paint);
        }
    }

    private void drawClouds(Canvas canvas, float w, float h) {
        int cloudColor = night
                ? withAlpha(blend(skyBottom, 0xFFFFFFFF, 0.35f), 70)
                : withAlpha(0xFFFFFFFF, 205);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(cloudColor);
        for (int i = 0; i < cloudX.length; i++) {
            float cx = cloudX[i] * w;
            float cy = cloudY[i] * h;
            float s = cloudS[i] * Math.min(w, h * 2.2f) * 0.055f;
            if (s < dp(6)) s = dp(6);
            canvas.drawOval(cx - s * 2.2f, cy - s * 0.55f,
                    cx + s * 2.2f, cy + s * 0.55f, paint);
            canvas.drawCircle(cx - s * 1.1f, cy - s * 0.35f, s * 0.85f, paint);
            canvas.drawCircle(cx + s * 0.15f, cy - s * 0.7f, s * 1.1f, paint);
            canvas.drawCircle(cx + s * 1.25f, cy - s * 0.3f, s * 0.75f, paint);
        }
    }

    private void drawBalloon(Canvas canvas, float w, float h) {
        float cx = balloonXNorm * w;
        float top = balloonYNorm * h;
        float bh = h * 0.30f;                    // envelope height
        float bw = bh * 0.82f;                   // envelope width
        float neckY = top + bh;
        float basketTop = neckY + bh * 0.16f;
        float basketH = bh * 0.20f;
        float basketW = bw * 0.34f;

        // Envelope outline.
        Path envelope = new Path();
        envelope.moveTo(cx, top);
        envelope.cubicTo(cx + bw * 0.52f, top, cx + bw * 0.55f, top + bh * 0.55f,
                cx + bw * 0.20f, neckY);
        envelope.lineTo(cx - bw * 0.20f, neckY);
        envelope.cubicTo(cx - bw * 0.55f, top + bh * 0.55f, cx - bw * 0.52f, top,
                cx, top);
        envelope.close();

        int save = canvas.save();
        canvas.clipPath(envelope);
        int[] stripes = {
                accent,
                blend(accent, 0xFFFFFFFF, 0.72f),
                blend(mountain, 0xFFFFFFFF, night ? 0.10f : 0.25f),
                blend(accent, 0xFFFFFFFF, 0.72f),
                accent,
        };
        paint.setStyle(Paint.Style.FILL);
        float stripeW = bw / stripes.length;
        for (int i = 0; i < stripes.length; i++) {
            paint.setColor(stripes[i]);
            canvas.drawRect(cx - bw / 2f + i * stripeW, top - 1,
                    cx - bw / 2f + (i + 1) * stripeW + 1, neckY + 1, paint);
        }
        // Bottom band + soft highlight.
        paint.setColor(withAlpha(blend(accent, 0xFF000000, 0.25f), 220));
        canvas.drawRect(cx - bw / 2f, neckY - bh * 0.10f,
                cx + bw / 2f, neckY + 1, paint);
        paint.setColor(withAlpha(0xFFFFFFFF, night ? 40 : 80));
        canvas.drawOval(cx - bw * 0.38f, top + bh * 0.10f,
                cx - bw * 0.05f, top + bh * 0.48f, paint);
        canvas.restoreToCount(save);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, dp(1)));
        paint.setColor(withAlpha(blend(mountain, 0xFF000000, 0.3f), 120));
        canvas.drawPath(envelope, paint);

        // Ropes + basket.
        paint.setStrokeWidth(Math.max(1f, dp(1.1f)));
        paint.setColor(withAlpha(blend(mountain, 0xFF000000, 0.45f), 200));
        canvas.drawLine(cx - bw * 0.16f, neckY, cx - basketW / 2f, basketTop, paint);
        canvas.drawLine(cx + bw * 0.16f, neckY, cx + basketW / 2f, basketTop, paint);
        canvas.drawLine(cx, neckY, cx, basketTop, paint);

        Path basket = new Path();
        basket.moveTo(cx - basketW / 2f, basketTop);
        basket.lineTo(cx + basketW / 2f, basketTop);
        basket.lineTo(cx + basketW * 0.38f, basketTop + basketH);
        basket.lineTo(cx - basketW * 0.38f, basketTop + basketH);
        basket.close();
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(blend(accent, 0xFF5B3A1E, 0.55f));
        canvas.drawPath(basket, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(withAlpha(0xFF000000, 70));
        canvas.drawLine(cx - basketW / 2f, basketTop + basketH * 0.45f,
                cx + basketW / 2f, basketTop + basketH * 0.45f, paint);
    }

    private void drawBirds(Canvas canvas, float w, float h) {
        if (night) return;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(Math.max(1f, dp(1.6f)));
        paint.setColor(withAlpha(blend(mountain, 0xFF000000, 0.35f), 170));
        for (int i = 0; i < birdX.length; i++) {
            float cx = birdX[i] * w;
            float cy = birdY[i] * h;
            float s = dp(5) + (i % 3) * dp(1.6f);
            path.reset();
            path.moveTo(cx - s, cy);
            path.quadTo(cx - s * 0.45f, cy - s * 0.75f, cx, cy);
            path.quadTo(cx + s * 0.45f, cy - s * 0.75f, cx + s, cy);
            canvas.drawPath(path, paint);
        }
        paint.setStrokeCap(Paint.Cap.BUTT);
    }

    private void drawMountains(Canvas canvas, float w, float h) {
        float[] baseY = {0.60f, 0.73f, 0.86f};
        float[] amplitude = {0.24f, 0.20f, 0.15f};
        int[] layerColors = {
                blend(mountain, skyBottom, night ? 0.38f : 0.58f),
                blend(mountain, skyBottom, night ? 0.16f : 0.30f),
                blend(mountain, 0xFF000000, night ? 0.05f : 0.12f),
        };
        paint.setStyle(Paint.Style.FILL);
        for (int layer = 0; layer < 3; layer++) {
            float[] ptsX = new float[peaks[layer].length];
            float[] ptsY = new float[peaks[layer].length];
            for (int i = 0; i < ptsX.length; i++) {
                ptsX[i] = -0.06f * w + (1.12f * w) * i / (ptsX.length - 1);
                ptsY[i] = (baseY[layer] - amplitude[layer] * peaks[layer][i]) * h;
            }
            path.reset();
            path.moveTo(ptsX[0], ptsY[0]);
            for (int i = 1; i < ptsX.length - 1; i++) {
                float midX = (ptsX[i] + ptsX[i + 1]) / 2f;
                float midY = (ptsY[i] + ptsY[i + 1]) / 2f;
                path.quadTo(ptsX[i], ptsY[i], midX, midY);
            }
            path.lineTo(ptsX[ptsX.length - 1], ptsY[ptsY.length - 1]);
            path.lineTo(w + dp(4), h + dp(4));
            path.lineTo(-dp(4), h + dp(4));
            path.close();
            paint.setColor(layerColors[layer]);
            canvas.drawPath(path, paint);

            if (layer == 0) drawSnowCaps(canvas, ptsX, ptsY, w, h);
        }
    }

    private void drawSnowCaps(Canvas canvas, float[] ptsX, float[] ptsY,
                              float w, float h) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(withAlpha(0xFFFFFFFF, night ? 130 : 215));
        for (int i = 1; i < ptsX.length - 1; i++) {
            boolean isPeak = ptsY[i] < ptsY[i - 1] && ptsY[i] < ptsY[i + 1]
                    && ptsY[i] < h * 0.50f;
            if (!isPeak) continue;
            float capW = w * 0.038f;
            float capH = h * 0.045f;
            path.reset();
            path.moveTo(ptsX[i], ptsY[i]);
            path.lineTo(ptsX[i] + capW, ptsY[i] + capH);
            path.lineTo(ptsX[i] + capW * 0.35f, ptsY[i] + capH * 0.72f);
            path.lineTo(ptsX[i], ptsY[i] + capH * 0.95f);
            path.lineTo(ptsX[i] - capW * 0.35f, ptsY[i] + capH * 0.72f);
            path.lineTo(ptsX[i] - capW, ptsY[i] + capH);
            path.close();
            canvas.drawPath(path, paint);
        }
    }

    private void drawForeground(Canvas canvas, float w, float h) {
        // Rolling near hill.
        path.reset();
        path.moveTo(-dp(4), h * 0.90f);
        path.quadTo(w * 0.32f, h * 0.80f, w * 0.62f, h * 0.885f);
        path.quadTo(w * 0.85f, h * 0.94f, w + dp(4), h * 0.90f);
        path.lineTo(w + dp(4), h + dp(4));
        path.lineTo(-dp(4), h + dp(4));
        path.close();
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(blend(mountain, 0xFF000000, night ? 0.28f : 0.34f));
        canvas.drawPath(path, paint);

        // Pine silhouettes along the hill.
        int treeColor = withAlpha(blend(mountain, 0xFF000000, 0.55f), 235);
        paint.setColor(treeColor);
        float scale = Math.max(0.6f, Math.min(1.4f, h / dp(180)));
        for (int i = 0; i < treeX.length; i++) {
            float baseX = treeX[i] * w;
            float baseY = treeY[i] * h;
            float treeH = dp(20) * treeS[i] * scale;
            float treeW = treeH * 0.42f;
            for (int tier = 0; tier < 3; tier++) {
                float tierBase = baseY - treeH * (0.18f + tier * 0.26f);
                float tierTop = tierBase - treeH * 0.42f;
                float halfW = treeW * (0.5f - tier * 0.11f);
                path.reset();
                path.moveTo(baseX, tierTop);
                path.lineTo(baseX + halfW, tierBase);
                path.lineTo(baseX - halfW, tierBase);
                path.close();
                canvas.drawPath(path, paint);
            }
            canvas.drawRect(baseX - dp(1.2f), baseY - treeH * 0.20f,
                    baseX + dp(1.2f), baseY, paint);
        }
    }

    private void drawScrim(Canvas canvas, float w, float h) {
        paint.setStyle(Paint.Style.FILL);
        // Top scrim so white overlay icons stay readable on pale sky.
        paint.setShader(new LinearGradient(0, 0, 0, h * 0.30f,
                0x59000000, 0x00000000, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, w, h * 0.30f, paint);
        paint.setShader(null);
        paint.setShader(new LinearGradient(0, h * 0.52f, 0, h,
                0x00000000, 0x66000000, Shader.TileMode.CLAMP));
        canvas.drawRect(0, h * 0.52f, w, h, paint);
        paint.setShader(null);
    }

    // ------------------------------------------------------------------
    // Colour helpers
    // ------------------------------------------------------------------

    private float dp(float value) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                getResources().getDisplayMetrics());
    }

    static int withAlpha(int color, int alpha) {
        return (Math.max(0, Math.min(255, alpha)) << 24) | (color & 0x00FFFFFF);
    }

    /** Blends {@code from} towards {@code to} by {@code fraction} 0..1. */
    static int blend(int from, int to, float fraction) {
        float f = Math.max(0f, Math.min(1f, fraction));
        int a = (int) (((from >>> 24) & 0xFF)
                + (((to >>> 24) & 0xFF) - ((from >>> 24) & 0xFF)) * f);
        int r = (int) (((from >> 16) & 0xFF)
                + (((to >> 16) & 0xFF) - ((from >> 16) & 0xFF)) * f);
        int g = (int) (((from >> 8) & 0xFF)
                + (((to >> 8) & 0xFF) - ((from >> 8) & 0xFF)) * f);
        int b = (int) ((from & 0xFF) + ((to & 0xFF) - (from & 0xFF)) * f);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }
}
