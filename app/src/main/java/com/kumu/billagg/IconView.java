package com.kumu.billagg;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.TypedValue;
import android.view.View;

/** v17: thin line icons drawn on Canvas (no text glyph buttons). */
public class IconView extends View {
    public static final int MENU = 1, CALENDAR = 2, REPORT = 3, BACK = 4,
            TODAY = 5, FILTER = 6, SEARCH = 7, BOOK = 8, SHIELD = 9,
            WALLET = 10, PIGGY = 11, CYCLE = 12, TAG = 13, SETTINGS = 14,
            IMPORT = 15, CARD = 16, FEEDBACK = 17, LIST = 18, PLUS = 19,
            CHEVRON = 20, CHECK = 21, ASSET = 22, REIMBURSE = 23,
            CLOSE = 24, FLAG = 25, IMAGE = 26, HELP = 27, MORE = 28,
            MEAL = 29, SNACK = 30, CLOTHES = 31, CAR = 32, TRAVEL = 33,
            PET = 34, PHONE = 35, DAILY = 36, BEAUTY = 37, MEDICAL = 38,
            REDPACKET = 39, GAME = 40, GIFT = 41, DIGITAL = 42, SPORT = 43,
            OTHER = 44, UTILITY = 45, SHOWER = 46, HAIRCUT = 47, DRINK = 48,
            TAKEOUT = 49, BUS = 50, BIKE = 51, PLANE = 52, FUEL = 53,
            WIFI = 54, PARCEL = 55, TOOL = 56, FILM = 57, FINANCE = 58,
            TRANSFER = 59, SALARY = 60, AWARD = 61, REFUND = 62, MEMBER = 63,
            CHART_BAR = 64, CHART_LINE = 65, EXPAND = 66;

    private int type;
    private int color = 0xFFFFFFFF;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    public IconView(Context c, int type, int color) {
        super(c);
        this.type = type;
        this.color = color;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    public void setIcon(int type, int color) {
        this.type = type; this.color = color; invalidate();
    }

    private float dp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics());
    }

    @Override protected void onDraw(Canvas cv) {
        super.onDraw(cv);
        float w = getWidth(), h = getHeight();
        float cx = w / 2f, cy = h / 2f;
        float s = Math.min(w, h) * 0.40f; // v37 glyph half-size
        p.setColor(color);
        float minDp = Math.min(w, h) / getResources().getDisplayMetrics().density;
        p.setStrokeWidth(dp(Math.max(1.4f, Math.min(1.95f, minDp * 0.075f)))); // v37 proportional stroke
        Path path = new Path();
        switch (type) {
            case MENU:
                for (int i = -1; i <= 1; i++)
                    cv.drawLine(cx - s, cy + i * s * 0.62f, cx + s, cy + i * s * 0.62f, p);
                break;
            case CALENDAR:
            case TODAY:
                cv.drawRoundRect(new RectF(cx - s, cy - s * 0.82f, cx + s, cy + s * 0.92f),
                        dp(3), dp(3), p);
                cv.drawLine(cx - s, cy - s * 0.34f, cx + s, cy - s * 0.34f, p);
                cv.drawLine(cx - s * 0.52f, cy - s * 1.05f, cx - s * 0.52f, cy - s * 0.58f, p);
                cv.drawLine(cx + s * 0.52f, cy - s * 1.05f, cx + s * 0.52f, cy - s * 0.58f, p);
                if (type == TODAY) {
                    p.setStyle(Paint.Style.FILL);
                    cv.drawCircle(cx, cy + s * 0.30f, s * 0.24f, p);
                    p.setStyle(Paint.Style.STROKE);
                } else {
                    for (int r = 0; r < 2; r++) for (int c = -1; c <= 1; c++) {
                        p.setStyle(Paint.Style.FILL);
                        cv.drawCircle(cx + c * s * 0.48f, cy + s * (0.08f + r * 0.44f), s * 0.17f, p);
                        p.setStyle(Paint.Style.STROKE);
                    }
                }
                break;
            case REPORT:
                cv.drawLine(cx - s, cy + s, cx + s, cy + s, p);
                float[] hs = {0.45f, 0.85f, 0.62f, 1.15f};
                for (int i = 0; i < 4; i++) {
                    float x = cx - s * 0.72f + i * s * 0.48f;
                    cv.drawLine(x, cy + s, x, cy + s - hs[i] * s * 1.25f, p);
                }
                break;
            case BACK:
                path.moveTo(cx + s * 0.45f, cy - s);
                path.lineTo(cx - s * 0.45f, cy);
                path.lineTo(cx + s * 0.45f, cy + s);
                cv.drawPath(path, p);
                break;
            case CHEVRON:
                path.moveTo(cx - s * 0.35f, cy - s * 0.8f);
                path.lineTo(cx + s * 0.4f, cy);
                path.lineTo(cx - s * 0.35f, cy + s * 0.8f);
                cv.drawPath(path, p);
                break;
            case FILTER:
                path.moveTo(cx - s, cy - s * 0.8f);
                path.lineTo(cx + s, cy - s * 0.8f);
                path.lineTo(cx + s * 0.22f, cy + s * 0.05f);
                path.lineTo(cx + s * 0.22f, cy + s);
                path.lineTo(cx - s * 0.22f, cy + s * 0.72f);
                path.lineTo(cx - s * 0.22f, cy + s * 0.05f);
                path.close();
                cv.drawPath(path, p);
                break;
            case SEARCH:
                cv.drawCircle(cx - s * 0.18f, cy - s * 0.18f, s * 0.72f, p);
                cv.drawLine(cx + s * 0.36f, cy + s * 0.36f, cx + s, cy + s, p);
                break;
            case BOOK:
                cv.drawRoundRect(new RectF(cx - s * 0.78f, cy - s, cx + s * 0.78f, cy + s),
                        dp(3), dp(3), p);
                cv.drawLine(cx - s * 0.38f, cy - s, cx - s * 0.38f, cy + s, p);
                break;
            case SHIELD:
                path.moveTo(cx, cy - s);
                path.lineTo(cx + s * 0.82f, cy - s * 0.62f);
                path.lineTo(cx + s * 0.82f, cy + s * 0.18f);
                path.quadTo(cx + s * 0.82f, cy + s * 0.78f, cx, cy + s);
                path.quadTo(cx - s * 0.82f, cy + s * 0.78f, cx - s * 0.82f, cy + s * 0.18f);
                path.lineTo(cx - s * 0.82f, cy - s * 0.62f);
                path.close();
                cv.drawPath(path, p);
                break;
            case WALLET:
            case ASSET:
                cv.drawRoundRect(new RectF(cx - s, cy - s * 0.72f, cx + s, cy + s * 0.78f),
                        dp(4), dp(4), p);
                cv.drawLine(cx + s * 0.28f, cy + s * 0.05f, cx + s, cy + s * 0.05f, p);
                p.setStyle(Paint.Style.FILL);
                cv.drawCircle(cx + s * 0.62f, cy + s * 0.05f, s * 0.17f, p);
                p.setStyle(Paint.Style.STROKE);
                break;
            case PIGGY:
                cv.drawOval(new RectF(cx - s, cy - s * 0.62f, cx + s * 0.78f, cy + s * 0.72f), p);
                cv.drawCircle(cx + s * 0.78f, cy, s * 0.24f, p);
                cv.drawLine(cx - s * 0.45f, cy + s * 0.68f, cx - s * 0.45f, cy + s, p);
                cv.drawLine(cx + s * 0.35f, cy + s * 0.68f, cx + s * 0.35f, cy + s, p);
                cv.drawLine(cx - s * 0.15f, cy - s * 0.88f, cx + s * 0.35f, cy - s * 0.88f, p);
                break;
            case CYCLE:
                cv.drawArc(new RectF(cx - s * 0.85f, cy - s * 0.85f, cx + s * 0.85f, cy + s * 0.85f),
                        -50, 285, false, p);
                path.moveTo(cx + s * 0.72f, cy - s * 0.95f);
                path.lineTo(cx + s * 0.92f, cy - s * 0.42f);
                path.lineTo(cx + s * 0.38f, cy - s * 0.48f);
                cv.drawPath(path, p);
                break;
            case TAG:
                path.moveTo(cx - s, cy - s * 0.55f);
                path.lineTo(cx - s * 0.15f, cy - s);
                path.lineTo(cx + s, cy + s * 0.15f);
                path.lineTo(cx + s * 0.15f, cy + s);
                path.lineTo(cx - s, cy + s * 0.55f);
                path.close();
                cv.drawPath(path, p);
                p.setStyle(Paint.Style.FILL);
                cv.drawCircle(cx - s * 0.45f, cy - s * 0.35f, s * 0.18f, p);
                p.setStyle(Paint.Style.STROKE);
                break;
            case SETTINGS:
                cv.drawCircle(cx, cy, s * 0.34f, p);
                for (int i = 0; i < 8; i++) {
                    double a = i * Math.PI / 4;
                    cv.drawLine(cx + (float) Math.cos(a) * s * 0.62f,
                            cy + (float) Math.sin(a) * s * 0.62f,
                            cx + (float) Math.cos(a) * s * 0.95f,
                            cy + (float) Math.sin(a) * s * 0.95f, p);
                }
                break;
            case IMPORT:
                cv.drawLine(cx, cy - s, cx, cy + s * 0.45f, p);
                path.moveTo(cx - s * 0.5f, cy);
                path.lineTo(cx, cy + s * 0.5f);
                path.lineTo(cx + s * 0.5f, cy);
                cv.drawPath(path, p);
                cv.drawLine(cx - s, cy + s, cx + s, cy + s, p);
                break;
            case CARD:
                cv.drawRoundRect(new RectF(cx - s, cy - s * 0.68f, cx + s, cy + s * 0.68f),
                        dp(4), dp(4), p);
                cv.drawLine(cx - s, cy - s * 0.25f, cx + s, cy - s * 0.25f, p);
                break;
            case FEEDBACK:
                cv.drawRoundRect(new RectF(cx - s, cy - s * 0.78f, cx + s, cy + s * 0.55f),
                        dp(5), dp(5), p);
                path.moveTo(cx - s * 0.35f, cy + s * 0.55f);
                path.lineTo(cx - s * 0.35f, cy + s);
                path.lineTo(cx + s * 0.25f, cy + s * 0.55f);
                cv.drawPath(path, p);
                break;
            case LIST:
                for (int i = -1; i <= 1; i++) {
                    p.setStyle(Paint.Style.FILL);
                    cv.drawCircle(cx - s * 0.78f, cy + i * s * 0.62f, s * 0.17f, p);
                    p.setStyle(Paint.Style.STROKE);
                    cv.drawLine(cx - s * 0.38f, cy + i * s * 0.62f, cx + s, cy + i * s * 0.62f, p);
                }
                break;
            case PLUS:
                cv.drawLine(cx - s, cy, cx + s, cy, p);
                cv.drawLine(cx, cy - s, cx, cy + s, p);
                break;
            case CHECK:
                path.moveTo(cx - s, cy);
                path.lineTo(cx - s * 0.25f, cy + s * 0.72f);
                path.lineTo(cx + s, cy - s * 0.72f);
                cv.drawPath(path, p);
                break;
            case REIMBURSE:
                cv.drawRoundRect(new RectF(cx - s * 0.72f, cy - s, cx + s * 0.72f, cy + s),
                        dp(3), dp(3), p);
                cv.drawLine(cx - s * 0.35f, cy - s * 0.35f, cx + s * 0.35f, cy - s * 0.35f, p);
                cv.drawLine(cx - s * 0.35f, cy + s * 0.05f, cx + s * 0.35f, cy + s * 0.05f, p);
                cv.drawLine(cx - s * 0.35f, cy + s * 0.45f, cx + s * 0.1f, cy + s * 0.45f, p);
                break;

            case CLOSE:
                cv.drawLine(cx - s * 0.7f, cy - s * 0.7f, cx + s * 0.7f, cy + s * 0.7f, p);
                cv.drawLine(cx + s * 0.7f, cy - s * 0.7f, cx - s * 0.7f, cy + s * 0.7f, p);
                break;
            case FLAG:
                cv.drawLine(cx - s * 0.6f, cy - s, cx - s * 0.6f, cy + s, p);
                path.moveTo(cx - s * 0.6f, cy - s);
                path.lineTo(cx + s * 0.85f, cy - s * 0.55f);
                path.lineTo(cx - s * 0.6f, cy - s * 0.08f);
                path.close();
                p.setStyle(Paint.Style.FILL); cv.drawPath(path, p);
                p.setStyle(Paint.Style.STROKE);
                break;
            case IMAGE:
                cv.drawRoundRect(new RectF(cx - s, cy - s * 0.8f, cx + s, cy + s * 0.8f), dp(3), dp(3), p);
                p.setStyle(Paint.Style.FILL);
                cv.drawCircle(cx - s * 0.42f, cy - s * 0.32f, s * 0.22f, p);
                p.setStyle(Paint.Style.STROKE);
                path.moveTo(cx - s, cy + s * 0.55f);
                path.lineTo(cx - s * 0.25f, cy - s * 0.1f);
                path.lineTo(cx + s * 0.3f, cy + s * 0.42f);
                path.lineTo(cx + s * 0.62f, cy + s * 0.1f);
                path.lineTo(cx + s, cy + s * 0.55f);
                cv.drawPath(path, p);
                break;
            case HELP:
                cv.drawCircle(cx, cy, s * 0.95f, p);
                path.moveTo(cx - s * 0.32f, cy - s * 0.38f);
                path.quadTo(cx - s * 0.3f, cy - s * 0.78f, cx + s * 0.05f, cy - s * 0.78f);
                path.quadTo(cx + s * 0.45f, cy - s * 0.78f, cx + s * 0.42f, cy - s * 0.38f);
                path.quadTo(cx + s * 0.4f, cy - s * 0.05f, cx, cy + s * 0.12f);
                path.lineTo(cx, cy + s * 0.38f);
                cv.drawPath(path, p);
                p.setStyle(Paint.Style.FILL);
                cv.drawCircle(cx, cy + s * 0.68f, s * 0.20f, p);
                p.setStyle(Paint.Style.STROKE);
                break;
            case MORE:
                p.setStyle(Paint.Style.FILL);
                for (int i = -1; i <= 1; i++)
                    cv.drawCircle(cx + i * s * 0.48f, cy, s * 0.24f, p);
                p.setStyle(Paint.Style.STROKE);
                break;
            case MEAL: // bowl + chopsticks silhouette-ish line
                path.moveTo(cx - s, cy - s * 0.05f);
                path.lineTo(cx + s, cy - s * 0.05f);
                path.quadTo(cx + s * 0.82f, cy + s * 0.85f, cx, cy + s * 0.88f);
                path.quadTo(cx - s * 0.82f, cy + s * 0.85f, cx - s, cy - s * 0.05f);
                cv.drawPath(path, p);
                cv.drawLine(cx - s * 0.15f, cy - s * 0.35f, cx + s * 0.75f, cy - s * 1.05f, p);
                cv.drawLine(cx + s * 0.28f, cy - s * 0.3f, cx + s * 1.0f, cy - s * 0.85f, p);
                break;
            case SNACK: // candy
                cv.drawCircle(cx, cy, s * 0.52f, p);
                path.moveTo(cx - s * 0.5f, cy); path.lineTo(cx - s, cy - s * 0.5f);
                path.lineTo(cx - s * 0.85f, cy); path.lineTo(cx - s, cy + s * 0.5f);
                path.close(); cv.drawPath(path, p);
                path.reset();
                path.moveTo(cx + s * 0.5f, cy); path.lineTo(cx + s, cy - s * 0.5f);
                path.lineTo(cx + s * 0.85f, cy); path.lineTo(cx + s, cy + s * 0.5f);
                path.close(); cv.drawPath(path, p);
                break;
            case CLOTHES: // t-shirt
                path.moveTo(cx - s * 0.35f, cy - s * 0.85f);
                path.lineTo(cx - s, cy - s * 0.35f);
                path.lineTo(cx - s * 0.62f, cy + s * 0.05f);
                path.lineTo(cx - s * 0.62f, cy + s * 0.9f);
                path.lineTo(cx + s * 0.62f, cy + s * 0.9f);
                path.lineTo(cx + s * 0.62f, cy + s * 0.05f);
                path.lineTo(cx + s, cy - s * 0.35f);
                path.lineTo(cx + s * 0.35f, cy - s * 0.85f);
                path.quadTo(cx, cy - s * 0.45f, cx - s * 0.35f, cy - s * 0.85f);
                path.close(); cv.drawPath(path, p);
                break;
            case CAR:
            case BUS:
                cv.drawRoundRect(new RectF(cx - s, cy - s * 0.35f, cx + s, cy + s * 0.55f), dp(4), dp(4), p);
                path.moveTo(cx - s * 0.68f, cy - s * 0.35f);
                path.lineTo(cx - s * 0.42f, cy - s * 0.88f);
                path.lineTo(cx + s * 0.42f, cy - s * 0.88f);
                path.lineTo(cx + s * 0.68f, cy - s * 0.35f);
                cv.drawPath(path, p);
                p.setStyle(Paint.Style.FILL);
                cv.drawCircle(cx - s * 0.55f, cy + s * 0.68f, s * 0.27f, p);
                cv.drawCircle(cx + s * 0.55f, cy + s * 0.68f, s * 0.27f, p);
                p.setStyle(Paint.Style.STROKE);
                break;
            case TRAVEL:
            case PLANE:
                path.moveTo(cx - s, cy + s * 0.55f);
                path.lineTo(cx + s * 0.25f, cy - s * 0.15f);
                path.lineTo(cx - s * 0.15f, cy - s);
                path.lineTo(cx + s * 0.35f, cy - s * 0.95f);
                path.lineTo(cx + s * 0.55f, cy - s * 0.25f);
                path.lineTo(cx + s, cy - s * 0.45f);
                path.lineTo(cx + s * 0.95f, cy + s * 0.05f);
                path.lineTo(cx + s * 0.45f, cy + s * 0.35f);
                path.lineTo(cx + s * 0.72f, cy + s * 0.9f);
                path.lineTo(cx + s * 0.25f, cy + s * 0.85f);
                path.lineTo(cx, cy + s * 0.5f);
                path.lineTo(cx - s * 0.72f, cy + s * 0.85f);
                path.close(); cv.drawPath(path, p);
                break;
            case PET: // paw
                p.setStyle(Paint.Style.FILL);
                cv.drawOval(new RectF(cx - s * 0.55f, cy - s * 0.05f, cx + s * 0.55f, cy + s * 0.85f), p);
                cv.drawCircle(cx - s * 0.85f, cy - s * 0.28f, s * 0.24f, p);
                cv.drawCircle(cx - s * 0.3f, cy - s * 0.68f, s * 0.26f, p);
                cv.drawCircle(cx + s * 0.3f, cy - s * 0.68f, s * 0.26f, p);
                cv.drawCircle(cx + s * 0.85f, cy - s * 0.28f, s * 0.24f, p);
                p.setStyle(Paint.Style.STROKE);
                break;
            case PHONE:
                cv.drawRoundRect(new RectF(cx - s * 0.52f, cy - s, cx + s * 0.52f, cy + s), dp(4), dp(4), p);
                cv.drawLine(cx - s * 0.2f, cy + s * 0.72f, cx + s * 0.2f, cy + s * 0.72f, p);
                break;
            case DAILY: // basket
                path.moveTo(cx - s, cy - s * 0.25f);
                path.lineTo(cx + s, cy - s * 0.25f);
                path.lineTo(cx + s * 0.78f, cy + s * 0.85f);
                path.lineTo(cx - s * 0.78f, cy + s * 0.85f);
                path.close(); cv.drawPath(path, p);
                path.reset();
                path.moveTo(cx - s * 0.55f, cy - s * 0.25f);
                path.quadTo(cx, cy - s * 1.25f, cx + s * 0.55f, cy - s * 0.25f);
                cv.drawPath(path, p);
                break;
            case BEAUTY: // lipstick
                cv.drawRect(new RectF(cx - s * 0.32f, cy - s * 0.05f, cx + s * 0.32f, cy + s), p);
                path.moveTo(cx - s * 0.32f, cy - s * 0.05f);
                path.lineTo(cx - s * 0.32f, cy - s * 0.72f);
                path.quadTo(cx + s * 0.32f, cy - s * 1.0f, cx + s * 0.32f, cy - s * 0.45f);
                path.lineTo(cx + s * 0.32f, cy - s * 0.05f);
                cv.drawPath(path, p);
                break;
            case MEDICAL:
                p.setStyle(Paint.Style.FILL);
                cv.drawRect(new RectF(cx - s * 0.28f, cy - s * 0.9f, cx + s * 0.28f, cy + s * 0.9f), p);
                cv.drawRect(new RectF(cx - s * 0.9f, cy - s * 0.28f, cx + s * 0.9f, cy + s * 0.28f), p);
                p.setStyle(Paint.Style.STROKE);
                break;
            case REDPACKET:
                cv.drawRoundRect(new RectF(cx - s * 0.68f, cy - s, cx + s * 0.68f, cy + s), dp(4), dp(4), p);
                cv.drawCircle(cx, cy - s * 0.18f, s * 0.34f, p);
                cv.drawLine(cx - s * 0.68f, cy - s * 0.55f, cx + s * 0.68f, cy - s * 0.55f, p);
                break;
            case GAME:
                cv.drawRoundRect(new RectF(cx - s, cy - s * 0.55f, cx + s, cy + s * 0.65f), dp(9), dp(9), p);
                cv.drawLine(cx - s * 0.62f, cy, cx - s * 0.22f, cy, p);
                cv.drawLine(cx - s * 0.42f, cy - s * 0.2f, cx - s * 0.42f, cy + s * 0.2f, p);
                p.setStyle(Paint.Style.FILL);
                cv.drawCircle(cx + s * 0.38f, cy - s * 0.16f, s * 0.22f, p);
                cv.drawCircle(cx + s * 0.66f, cy + s * 0.14f, s * 0.22f, p);
                p.setStyle(Paint.Style.STROKE);
                break;
            case GIFT:
                cv.drawRect(new RectF(cx - s * 0.82f, cy - s * 0.25f, cx + s * 0.82f, cy + s * 0.9f), p);
                cv.drawRect(new RectF(cx - s, cy - s * 0.62f, cx + s, cy - s * 0.25f), p);
                cv.drawLine(cx, cy - s * 0.62f, cx, cy + s * 0.9f, p);
                cv.drawCircle(cx - s * 0.34f, cy - s * 0.82f, s * 0.24f, p);
                cv.drawCircle(cx + s * 0.34f, cy - s * 0.82f, s * 0.24f, p);
                break;
            case DIGITAL: // chip
                cv.drawRoundRect(new RectF(cx - s * 0.62f, cy - s * 0.62f, cx + s * 0.62f, cy + s * 0.62f), dp(3), dp(3), p);
                cv.drawRect(new RectF(cx - s * 0.28f, cy - s * 0.28f, cx + s * 0.28f, cy + s * 0.28f), p);
                for (int i = -1; i <= 1; i++) {
                    cv.drawLine(cx + i * s * 0.42f, cy - s, cx + i * s * 0.42f, cy - s * 0.62f, p);
                    cv.drawLine(cx + i * s * 0.42f, cy + s * 0.62f, cx + i * s * 0.42f, cy + s, p);
                    cv.drawLine(cx - s, cy + i * s * 0.42f, cx - s * 0.62f, cy + i * s * 0.42f, p);
                    cv.drawLine(cx + s * 0.62f, cy + i * s * 0.42f, cx + s, cy + i * s * 0.42f, p);
                }
                break;
            case SPORT: // ball
                cv.drawCircle(cx, cy, s * 0.92f, p);
                path.moveTo(cx - s * 0.92f, cy);
                path.quadTo(cx, cy - s * 0.55f, cx + s * 0.92f, cy);
                cv.drawPath(path, p);
                path.reset();
                path.moveTo(cx - s * 0.92f, cy);
                path.quadTo(cx, cy + s * 0.55f, cx + s * 0.92f, cy);
                cv.drawPath(path, p);
                break;
            case OTHER:
                cv.drawCircle(cx, cy, s * 0.85f, p);
                p.setStyle(Paint.Style.FILL);
                for (int i = -1; i <= 1; i++)
                    cv.drawCircle(cx + i * s * 0.48f, cy, s * 0.17f, p);
                p.setStyle(Paint.Style.STROKE);
                break;
            case UTILITY: // bolt
                path.moveTo(cx + s * 0.28f, cy - s);
                path.lineTo(cx - s * 0.55f, cy + s * 0.18f);
                path.lineTo(cx - s * 0.02f, cy + s * 0.18f);
                path.lineTo(cx - s * 0.28f, cy + s);
                path.lineTo(cx + s * 0.55f, cy - s * 0.18f);
                path.lineTo(cx + s * 0.02f, cy - s * 0.18f);
                path.close();
                p.setStyle(Paint.Style.FILL); cv.drawPath(path, p);
                p.setStyle(Paint.Style.STROKE);
                break;
            case SHOWER:
                path.moveTo(cx - s * 0.72f, cy - s * 0.35f);
                path.quadTo(cx, cy - s * 1.05f, cx + s * 0.72f, cy - s * 0.35f);
                path.close(); cv.drawPath(path, p);
                cv.drawLine(cx, cy - s * 0.72f, cx, cy - s, p);
                p.setStyle(Paint.Style.FILL);
                for (int i = -1; i <= 1; i++) {
                    cv.drawCircle(cx + i * s * 0.55f, cy + s * 0.22f, s * 0.20f, p);
                    cv.drawCircle(cx + i * s * 0.55f, cy + s * 0.68f, s * 0.20f, p);
                }
                p.setStyle(Paint.Style.STROKE);
                break;
            case HAIRCUT: // scissors
                cv.drawCircle(cx - s * 0.55f, cy + s * 0.62f, s * 0.3f, p);
                cv.drawCircle(cx + s * 0.55f, cy + s * 0.62f, s * 0.3f, p);
                cv.drawLine(cx - s * 0.38f, cy + s * 0.4f, cx + s * 0.72f, cy - s * 0.92f, p);
                cv.drawLine(cx + s * 0.38f, cy + s * 0.4f, cx - s * 0.72f, cy - s * 0.92f, p);
                break;
            case DRINK: // cup + straw
                path.moveTo(cx - s * 0.62f, cy - s * 0.45f);
                path.lineTo(cx + s * 0.62f, cy - s * 0.45f);
                path.lineTo(cx + s * 0.45f, cy + s * 0.92f);
                path.lineTo(cx - s * 0.45f, cy + s * 0.92f);
                path.close(); cv.drawPath(path, p);
                cv.drawLine(cx + s * 0.12f, cy - s * 0.45f, cx + s * 0.52f, cy - s, p);
                break;
            case TAKEOUT: // bag
                path.moveTo(cx - s * 0.72f, cy - s * 0.35f);
                path.lineTo(cx + s * 0.72f, cy - s * 0.35f);
                path.lineTo(cx + s * 0.6f, cy + s * 0.92f);
                path.lineTo(cx - s * 0.6f, cy + s * 0.92f);
                path.close(); cv.drawPath(path, p);
                path.reset();
                path.moveTo(cx - s * 0.38f, cy - s * 0.35f);
                path.quadTo(cx, cy - s * 1.05f, cx + s * 0.38f, cy - s * 0.35f);
                cv.drawPath(path, p);
                break;
            case BIKE:
                cv.drawCircle(cx - s * 0.62f, cy + s * 0.48f, s * 0.38f, p);
                cv.drawCircle(cx + s * 0.62f, cy + s * 0.48f, s * 0.38f, p);
                path.moveTo(cx - s * 0.62f, cy + s * 0.48f);
                path.lineTo(cx - s * 0.1f, cy - s * 0.35f);
                path.lineTo(cx + s * 0.62f, cy + s * 0.48f);
                path.lineTo(cx + s * 0.35f, cy - s * 0.55f);
                path.moveTo(cx - s * 0.1f, cy - s * 0.35f);
                path.lineTo(cx + s * 0.35f, cy - s * 0.55f);
                cv.drawPath(path, p);
                break;
            case FUEL:
                cv.drawRoundRect(new RectF(cx - s * 0.78f, cy - s * 0.9f, cx + s * 0.35f, cy + s * 0.92f), dp(3), dp(3), p);
                cv.drawRect(new RectF(cx - s * 0.5f, cy - s * 0.62f, cx + s * 0.08f, cy - s * 0.1f), p);
                path.moveTo(cx + s * 0.35f, cy - s * 0.45f);
                path.lineTo(cx + s * 0.82f, cy - s * 0.1f);
                path.lineTo(cx + s * 0.82f, cy + s * 0.55f);
                cv.drawPath(path, p);
                break;
            case WIFI:
                for (int i = 0; i < 3; i++) {
                    float r = s * (0.42f + i * 0.34f);
                    cv.drawArc(new RectF(cx - r, cy + s * 0.55f - r, cx + r, cy + s * 0.55f + r),
                            215, 110, false, p);
                }
                p.setStyle(Paint.Style.FILL);
                cv.drawCircle(cx, cy + s * 0.62f, s * 0.24f, p);
                p.setStyle(Paint.Style.STROKE);
                break;
            case PARCEL:
                cv.drawRect(new RectF(cx - s * 0.85f, cy - s * 0.62f, cx + s * 0.85f, cy + s * 0.82f), p);
                cv.drawLine(cx - s * 0.85f, cy - s * 0.18f, cx + s * 0.85f, cy - s * 0.18f, p);
                cv.drawLine(cx, cy - s * 0.62f, cx, cy - s * 0.18f, p);
                break;
            case TOOL: // wrench
                cv.drawArc(new RectF(cx - s * 0.55f, cy - s * 0.95f, cx + s * 0.55f, cy + s * 0.15f),
                        -35, 290, false, p);
                cv.drawLine(cx - s * 0.18f, cy - s * 0.05f, cx - s * 0.62f, cy + s * 0.92f, p);
                cv.drawLine(cx + s * 0.32f, cy - s * 0.28f, cx - s * 0.12f, cy + s * 0.92f, p);
                break;
            case FILM:
                cv.drawRoundRect(new RectF(cx - s, cy - s * 0.72f, cx + s, cy + s * 0.72f), dp(4), dp(4), p);
                path.moveTo(cx - s * 0.22f, cy - s * 0.38f);
                path.lineTo(cx + s * 0.45f, cy);
                path.lineTo(cx - s * 0.22f, cy + s * 0.38f);
                path.close();
                p.setStyle(Paint.Style.FILL); cv.drawPath(path, p);
                p.setStyle(Paint.Style.STROKE);
                break;
            case FINANCE:
                cv.drawCircle(cx, cy, s * 0.92f, p);
                cv.drawLine(cx, cy - s * 0.55f, cx, cy + s * 0.55f, p);
                path.moveTo(cx + s * 0.38f, cy - s * 0.32f);
                path.quadTo(cx, cy - s * 0.62f, cx - s * 0.38f, cy - s * 0.3f);
                path.quadTo(cx - s * 0.42f, cy + s * 0.02f, cx, cy + s * 0.08f);
                path.quadTo(cx + s * 0.42f, cy + s * 0.16f, cx + s * 0.38f, cy + s * 0.4f);
                path.quadTo(cx, cy + s * 0.66f, cx - s * 0.38f, cy + s * 0.42f);
                cv.drawPath(path, p);
                break;
            case TRANSFER:
                cv.drawLine(cx - s * 0.85f, cy - s * 0.42f, cx + s * 0.62f, cy - s * 0.42f, p);
                path.moveTo(cx + s * 0.28f, cy - s * 0.78f);
                path.lineTo(cx + s * 0.85f, cy - s * 0.42f);
                path.lineTo(cx + s * 0.28f, cy - s * 0.06f);
                cv.drawPath(path, p);
                path.reset();
                cv.drawLine(cx + s * 0.85f, cy + s * 0.42f, cx - s * 0.62f, cy + s * 0.42f, p);
                path.moveTo(cx - s * 0.28f, cy + s * 0.06f);
                path.lineTo(cx - s * 0.85f, cy + s * 0.42f);
                path.lineTo(cx - s * 0.28f, cy + s * 0.78f);
                cv.drawPath(path, p);
                break;
            case SALARY:
                cv.drawRoundRect(new RectF(cx - s * 0.72f, cy - s * 0.92f, cx + s * 0.72f, cy + s * 0.92f), dp(3), dp(3), p);
                cv.drawLine(cx, cy - s * 0.5f, cx, cy + s * 0.5f, p);
                path.moveTo(cx + s * 0.34f, cy - s * 0.28f);
                path.quadTo(cx, cy - s * 0.55f, cx - s * 0.34f, cy - s * 0.26f);
                path.quadTo(cx, cy + s * 0.05f, cx + s * 0.34f, cy + s * 0.2f);
                path.quadTo(cx, cy + s * 0.52f, cx - s * 0.34f, cy + s * 0.32f);
                cv.drawPath(path, p);
                break;
            case AWARD:
                cv.drawCircle(cx, cy - s * 0.32f, s * 0.58f, p);
                path.moveTo(cx - s * 0.38f, cy + s * 0.12f);
                path.lineTo(cx - s * 0.55f, cy + s);
                path.lineTo(cx - s * 0.08f, cy + s * 0.72f);
                path.lineTo(cx + s * 0.28f, cy + s);
                path.lineTo(cx + s * 0.38f, cy + s * 0.12f);
                cv.drawPath(path, p);
                break;
            case REFUND:
                cv.drawArc(new RectF(cx - s * 0.82f, cy - s * 0.82f, cx + s * 0.82f, cy + s * 0.82f),
                        40, 290, false, p);
                path.moveTo(cx + s * 0.85f, cy - s * 0.72f);
                path.lineTo(cx + s * 0.88f, cy - s * 0.08f);
                path.lineTo(cx + s * 0.3f, cy - s * 0.35f);
                cv.drawPath(path, p);
                break;
            case MEMBER: // crown
                path.moveTo(cx - s, cy + s * 0.62f);
                path.lineTo(cx - s * 0.82f, cy - s * 0.55f);
                path.lineTo(cx - s * 0.28f, cy - s * 0.05f);
                path.lineTo(cx, cy - s * 0.85f);
                path.lineTo(cx + s * 0.28f, cy - s * 0.05f);
                path.lineTo(cx + s * 0.82f, cy - s * 0.55f);
                path.lineTo(cx + s, cy + s * 0.62f);
                path.close(); cv.drawPath(path, p);
                break;
            case CHART_BAR:
                cv.drawRoundRect(new RectF(cx - s, cy - s * 0.9f, cx + s, cy + s * 0.9f), dp(4), dp(4), p);
                cv.drawLine(cx - s * 0.5f, cy + s * 0.5f, cx - s * 0.5f, cy - s * 0.05f, p);
                cv.drawLine(cx, cy + s * 0.5f, cx, cy - s * 0.45f, p);
                cv.drawLine(cx + s * 0.5f, cy + s * 0.5f, cx + s * 0.5f, cy - s * 0.25f, p);
                break;
            case CHART_LINE:
                cv.drawRoundRect(new RectF(cx - s, cy - s * 0.9f, cx + s, cy + s * 0.9f), dp(4), dp(4), p);
                path.moveTo(cx - s * 0.65f, cy + s * 0.45f);
                path.lineTo(cx - s * 0.2f, cy - s * 0.1f);
                path.lineTo(cx + s * 0.18f, cy + s * 0.18f);
                path.lineTo(cx + s * 0.65f, cy - s * 0.5f);
                cv.drawPath(path, p);
                break;
            case EXPAND:
                path.moveTo(cx - s * 0.25f, cy - s * 0.85f);
                path.lineTo(cx - s * 0.85f, cy - s * 0.85f);
                path.lineTo(cx - s * 0.85f, cy - s * 0.25f);
                cv.drawPath(path, p);
                path.reset();
                path.moveTo(cx + s * 0.25f, cy - s * 0.85f);
                path.lineTo(cx + s * 0.85f, cy - s * 0.85f);
                path.lineTo(cx + s * 0.85f, cy - s * 0.25f);
                cv.drawPath(path, p);
                path.reset();
                path.moveTo(cx - s * 0.25f, cy + s * 0.85f);
                path.lineTo(cx - s * 0.85f, cy + s * 0.85f);
                path.lineTo(cx - s * 0.85f, cy + s * 0.25f);
                cv.drawPath(path, p);
                path.reset();
                path.moveTo(cx + s * 0.25f, cy + s * 0.85f);
                path.lineTo(cx + s * 0.85f, cy + s * 0.85f);
                path.lineTo(cx + s * 0.85f, cy + s * 0.25f);
                cv.drawPath(path, p);
                break;
            default:
                cv.drawCircle(cx, cy, s * 0.8f, p);
        }
    }
}
