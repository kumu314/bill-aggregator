package com.kumu.billagg;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Self-drawn charts for the bill aggregator (v15). Pure framework API,
 * no AndroidX, no external chart library.
 *
 * <p>Both views live in this single file as static nested classes:
 * <ul>
 *   <li>{@link BarChartView} — rounded bars, value labels that shrink
 *       (then ellipsize) instead of truncating, bottom category labels,
 *       a zero line, optional negative values, tap-to-select.</li>
 *   <li>{@link DonutView} — ring sectors with leader-line labels
 *       (slices under 2% keep their sector but get no label), centre
 *       text, drag-to-rotate, tap-a-slice callback.</li>
 * </ul>
 *
 * <p>Colours are passed in by the caller (normally from
 * {@link DesignTokens}) so light/dark palettes stay the caller's
 * decision; the built-in fallbacks only cover null/short colour arrays.
 * Text sizes are in sp and therefore follow the system font scale; the
 * label areas grow with the font and the plot area shrinks, so large
 * fonts squeeze the chart instead of clipping the text.
 *
 * <p>Accessibility: every {@code setData} refreshes the
 * contentDescription with a spoken summary of the data, both views are
 * focusable/clickable, and activating one (TalkBack double-tap, Enter)
 * cycles the selection and fires the same callback a tap would.
 */
public final class Charts {

    private Charts() { }

    // ------------------------------------------------------------------
    // Shared helpers
    // ------------------------------------------------------------------

    /** Fallback series colours live in DesignTokens (v25). */
    static final int[] DEFAULT_COLORS = DesignTokens.SERIES_COLORS;

    static int colorAt(int[] colors, int index) {
        if (colors != null && colors.length > 0) {
            return colors[Math.abs(index) % colors.length];
        }
        return DEFAULT_COLORS[Math.abs(index) % DEFAULT_COLORS.length];
    }

    static int withAlpha(int color, int alpha) {
        return (Math.max(0, Math.min(255, alpha)) << 24) | (color & 0x00FFFFFF);
    }

    static float dp(View v, float value) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                v.getResources().getDisplayMetrics());
    }

    static float sp(View v, float value) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value,
                v.getResources().getDisplayMetrics());
    }

    /**
     * Shrinks {@code paint}'s text size from {@code basePx} towards
     * {@code minPx} until {@code text} fits {@code maxWidthPx}; if it
     * still does not fit at the minimum size, ellipsizes. Returns the
     * string to draw and leaves the paint at the chosen size.
     */
    static String fitText(TextPaint paint, String text, float maxWidthPx,
                          float basePx, float minPx) {
        if (text == null) return "";
        float size = basePx;
        paint.setTextSize(size);
        while (size > minPx && paint.measureText(text) > maxWidthPx) {
            size = Math.max(minPx, size * 0.92f);
            paint.setTextSize(size);
        }
        if (paint.measureText(text) > maxWidthPx && maxWidthPx > 0) {
            return TextUtils.ellipsize(text, paint, maxWidthPx,
                    TextUtils.TruncateAt.END).toString();
        }
        return text;
    }

    /**
     * Default money-ish formatting: small amounts keep decimals, medium
     * amounts get thousands separators, very large ones switch to 万 so
     * a label never needs many characters.
     */
    static String formatCompact(double value) {
        double abs = Math.abs(value);
        if (abs >= 100000) {
            return trimZero(String.format(Locale.CHINA, "%.1f", value / 10000.0)) + "万";
        }
        if (abs >= 1000) {
            return String.format(Locale.CHINA, "%,.0f", value);
        }
        if (abs >= 100) {
            return trimZero(String.format(Locale.CHINA, "%.1f", value));
        }
        if (abs == Math.floor(abs)) {
            return String.format(Locale.CHINA, "%.0f", value);
        }
        return trimZero(String.format(Locale.CHINA, "%.2f", value));
    }

    static String formatPercent(double fraction) {
        double pct = fraction * 100.0;
        if (pct >= 10 || pct == Math.floor(pct)) {
            return String.format(Locale.CHINA, "%.0f%%", pct);
        }
        return trimZero(String.format(Locale.CHINA, "%.1f", pct)) + "%";
    }

    private static String trimZero(String s) {
        if (s.contains(".")) {
            s = s.replaceAll("0+$", "").replaceAll("\\.$", "");
        }
        return s.equals("-0") ? "0" : s;
    }

    static String labelAt(String[] labels, int index) {
        if (labels != null && index >= 0 && index < labels.length
                && labels[index] != null && labels[index].length() > 0) {
            return labels[index];
        }
        return "第" + (index + 1) + "项";
    }

    // ==================================================================
    // Bar chart
    // ==================================================================

    /**
     * Rounded bar chart. Default height 180dp when height is
     * wrap_content. Supports negative values (bars grow below the zero
     * line). Tapping a bar's column selects it and fires
     * {@link OnBarClick}; the touch target is the full column width and
     * the full chart height, so it stays easy to hit even for thin bars.
     */
    public static class BarChartView extends View {

        /** Formats a value for its label; return e.g. "¥1,234". */
        public interface ValueFormatter {
            String format(double value);
        }

        public interface OnBarClick {
            void onBarClick(int index, String label, double value);
        }

        private String[] labels = new String[0];
        private double[] values = new double[0];
        private int[] colors;
        private int textColor = DesignTokens.LIGHT.ink;
        private int gridColor = DesignTokens.LIGHT.border;
        private ValueFormatter formatter;
        private OnBarClick onBarClick;
        private String chartTitle;
        private int selectedIndex = -1;
        private boolean animationEnabled;
        private float animationFraction = 1f;
        private ValueAnimator animator;

        private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        { textPaint.setFontFeatureSettings("tnum"); } // v37 tabular figures
        private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path barPath = new Path();

        private float downX, downY;
        private boolean touchSelecting;

        public BarChartView(Context context) {
            super(context);
            init();
        }

        public BarChartView(Context context, AttributeSet attrs) {
            super(context, attrs);
            init();
        }

        private void init() {
            setClickable(true);
            setFocusable(true);
            textPaint.setTypeface(Typeface.DEFAULT);
            setContentDescription("柱状图，暂无数据");
        }

        /**
         * @param labels    category labels (may be null/short; missing
         *                  entries fall back to 第N项)
         * @param values    bar values; null/empty shows 暂无数据.
         *                  Negative values draw below the zero line.
         * @param colors    per-bar colours, cycled if shorter than the
         *                  data; null uses the built-in palette
         * @param textColor value/category label colour
         * @param gridColor grid + zero-line colour (alpha is applied
         *                  internally, pass an opaque colour)
         */
        public void setData(String[] labels, double[] values, int[] colors,
                            int textColor, int gridColor) {
            this.labels = labels == null ? new String[0] : labels.clone();
            this.values = values == null ? new double[0] : values.clone();
            this.colors = colors == null ? null : colors.clone();
            this.textColor = textColor;
            this.gridColor = gridColor;
            if (selectedIndex >= this.values.length) selectedIndex = -1;
            updateContentDescription();
            if (animationEnabled) {
                animateIn();
            } else {
                animationFraction = 1f;
                invalidate();
            }
        }

        /** Convenience overload using the light palette defaults. */
        public void setData(String[] labels, double[] values) {
            setData(labels, values, null,
                    DesignTokens.LIGHT.ink, DesignTokens.LIGHT.border);
        }

        public void setValueFormatter(ValueFormatter formatter) {
            this.formatter = formatter;
            updateContentDescription();
            invalidate();
        }

        public void setOnBarClick(OnBarClick listener) {
            this.onBarClick = listener;
        }

        /** Optional name prepended to the accessibility summary. */
        public void setChartTitle(String title) {
            this.chartTitle = title;
            updateContentDescription();
        }

        public void setSelectedIndex(int index) {
            selectedIndex = (index >= 0 && index < values.length) ? index : -1;
            invalidate();
        }

        public int getSelectedIndex() {
            return selectedIndex;
        }

        /**
         * When true, {@link #setData} plays a 450ms grow animation.
         * Default false so screenshots/first frames show final values;
         * call {@link #animateIn()} for a one-off animation instead.
         */
        public void setAnimationEnabled(boolean enabled) {
            this.animationEnabled = enabled;
        }

        public void animateIn() {
            if (animator != null) animator.cancel();
            animator = ValueAnimator.ofFloat(0f, 1f);
            animator.setDuration(450);
            animator.setInterpolator(new DecelerateInterpolator());
            animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override public void onAnimationUpdate(ValueAnimator a) {
                    animationFraction = (Float) a.getAnimatedValue();
                    invalidate();
                }
            });
            animator.start();
        }

        @Override protected void onDetachedFromWindow() {
            if (animator != null) animator.cancel();
            super.onDetachedFromWindow();
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int desiredW = (int) dp(this, 320);
            int desiredH = (int) dp(this, 180);
            setMeasuredDimension(resolveSize(desiredW, widthSpec),
                    resolveSize(desiredH, heightSpec));
        }

        private boolean isEmpty() {
            if (values.length == 0) return true;
            for (double v : values) if (v != 0) return false;
            return true;
        }

        private String formatValue(double v) {
            return formatter != null ? formatter.format(v) : formatCompact(v);
        }

        private void updateContentDescription() {
            StringBuilder sb = new StringBuilder();
            sb.append(chartTitle != null ? chartTitle : "柱状图");
            if (isEmpty()) {
                sb.append("，暂无数据");
                setContentDescription(sb.toString());
                return;
            }
            sb.append("，共").append(values.length).append("项：");
            int shown = Math.min(values.length, 12);
            int maxIdx = 0;
            for (int i = 0; i < values.length; i++) {
                if (values[i] > values[maxIdx]) maxIdx = i;
                if (i < shown) {
                    if (i > 0) sb.append("；");
                    sb.append(labelAt(labels, i)).append(' ')
                            .append(formatValue(values[i]));
                }
            }
            if (values.length > shown) {
                sb.append("；等").append(values.length).append("项");
            }
            sb.append("。最高为").append(labelAt(labels, maxIdx))
                    .append(' ').append(formatValue(values[maxIdx]));
            setContentDescription(sb.toString());
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float padL = getPaddingLeft(), padR = getPaddingRight();
            float padT = getPaddingTop(), padB = getPaddingBottom();
            float contentW = getWidth() - padL - padR;
            float contentH = getHeight() - padT - padB;
            if (contentW <= 0 || contentH <= 0) return;

            if (isEmpty()) {
                drawEmpty(canvas, padL, padT, contentW, contentH);
                return;
            }

            int n = values.length;
            float cellW = contentW / n;
            float valueBasePx = sp(this, 11);
            float labelBasePx = sp(this, 11);
            // Stagger bottom labels onto two rows when columns get narrow.
            boolean stagger = n > 4 && cellW < dp(this, 44);

            float topReserve = Math.min(valueBasePx * 1.5f + dp(this, 6),
                    contentH * 0.24f);
            float bottomReserve = Math.min(
                    labelBasePx * 1.35f * (stagger ? 2f : 1f) + dp(this, 10),
                    contentH * 0.34f);
            float plotTop = padT + topReserve;
            float plotBottom = padT + contentH - bottomReserve;
            if (plotBottom - plotTop < dp(this, 32)) {
                plotTop = padT + contentH * 0.18f;
                plotBottom = padT + contentH * 0.78f;
            }
            float plotH = plotBottom - plotTop;

            double maxPos = 0, minNeg = 0;
            for (double v : values) {
                if (v > maxPos) maxPos = v;
                if (v < minNeg) minNeg = v;
            }
            double range = maxPos - minNeg;
            if (range <= 0) range = 1;
            float zeroY = (float) (plotTop + (maxPos / range) * plotH);

            // Grid lines (faint) + zero line (stronger).
            gridPaint.setStyle(Paint.Style.STROKE);
            gridPaint.setStrokeWidth(Math.max(1f, dp(this, 0.75f)));
            gridPaint.setColor(withAlpha(gridColor, 55));
            for (int i = 0; i <= 4; i++) {
                float y = plotTop + plotH * i / 4f;
                if (Math.abs(y - zeroY) < dp(this, 2)) continue;
                canvas.drawLine(padL, y, padL + contentW, y, gridPaint);
            }
            gridPaint.setStrokeWidth(Math.max(1f, dp(this, 1.25f)));
            gridPaint.setColor(withAlpha(gridColor, 200));
            canvas.drawLine(padL, zeroY, padL + contentW, zeroY, gridPaint);

            float barW = Math.max(dp(this, 5),
                    Math.min(cellW * 0.42f, dp(this, 16)));
            float corner = Math.min(dp(this, 6), barW / 2f);

            for (int i = 0; i < n; i++) {
                double v = values[i] * animationFraction;
                float cx = padL + cellW * (i + 0.5f);
                float left = cx - barW / 2f;
                float right = cx + barW / 2f;
                float barTop, barBottom;
                if (v >= 0) {
                    barBottom = zeroY;
                    barTop = (float) (zeroY - (v / range) * plotH);
                    if (values[i] != 0 && zeroY - barTop < dp(this, 3)) {
                        barTop = zeroY - dp(this, 3);
                    }
                } else {
                    barTop = zeroY;
                    barBottom = (float) (zeroY - (v / range) * plotH);
                    if (barBottom - zeroY < dp(this, 3)) {
                        barBottom = zeroY + dp(this, 3);
                    }
                }

                int color = colorAt(colors, i);
                if (selectedIndex >= 0 && selectedIndex != i) {
                    color = withAlpha(color, 140);
                }
                barPaint.setStyle(Paint.Style.FILL);
                barPaint.setColor(color);
                buildBarPath(left, barTop, right, barBottom, corner, v >= 0);
                canvas.drawPath(barPath, barPaint);
                if (selectedIndex == i) {
                    barPaint.setStyle(Paint.Style.STROKE);
                    barPaint.setStrokeWidth(dp(this, 2));
                    barPaint.setColor(withAlpha(textColor, 220));
                    canvas.drawPath(barPath, barPaint);
                }

                // Value label: shrink, then ellipsize — never hard-clip.
                textPaint.setColor(textColor);
                textPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                textPaint.setTextAlign(Paint.Align.CENTER);
                String valueText = fitText(textPaint, formatValue(values[i]),
                        Math.max(cellW - dp(this, 2), dp(this, 28)),
                        valueBasePx, sp(this, 11));
                float valueY;
                if (values[i] >= 0) {
                    valueY = Math.max(barTop - dp(this, 4),
                            padT + textPaint.getTextSize());
                } else {
                    valueY = Math.min(barBottom + textPaint.getTextSize() + dp(this, 2),
                            plotBottom + textPaint.getTextSize());
                }
                canvas.drawText(valueText, cx, valueY, textPaint);

                // Bottom category label.
                textPaint.setTypeface(Typeface.DEFAULT);
                textPaint.setColor(withAlpha(textColor, 200));
                String labelText = fitText(textPaint, labelAt(labels, i),
                        Math.max(cellW - dp(this, 2), dp(this, 28)),
                        labelBasePx, sp(this, 11));
                float labelY = plotBottom + dp(this, 6) + textPaint.getTextSize()
                        + (stagger && i % 2 == 1 ? labelBasePx * 1.35f : 0);
                canvas.drawText(labelText, cx, labelY, textPaint);
            }
        }

        /** Rounded outer end, square end at the zero line. */
        private void buildBarPath(float left, float top, float right,
                                  float bottom, float corner, boolean positive) {
            float r = Math.min(corner, Math.max(0, (bottom - top) / 2f));
            barPath.reset();
            if (positive) {
                barPath.moveTo(left, bottom);
                barPath.lineTo(left, top + r);
                barPath.quadTo(left, top, left + r, top);
                barPath.lineTo(right - r, top);
                barPath.quadTo(right, top, right, top + r);
                barPath.lineTo(right, bottom);
            } else {
                barPath.moveTo(left, top);
                barPath.lineTo(right, top);
                barPath.lineTo(right, bottom - r);
                barPath.quadTo(right, bottom, right - r, bottom);
                barPath.lineTo(left + r, bottom);
                barPath.quadTo(left, bottom, left, bottom - r);
            }
            barPath.close();
        }

        private void drawEmpty(Canvas canvas, float padL, float padT,
                               float contentW, float contentH) {
            float baselineY = padT + contentH * 0.72f;
            gridPaint.setStyle(Paint.Style.STROKE);
            gridPaint.setStrokeWidth(Math.max(1f, dp(this, 1.25f)));
            gridPaint.setColor(withAlpha(gridColor, 200));
            canvas.drawLine(padL, baselineY, padL + contentW, baselineY, gridPaint);
            textPaint.setColor(withAlpha(textColor, 160));
            textPaint.setTypeface(Typeface.DEFAULT);
            textPaint.setTextAlign(Paint.Align.CENTER);
            String text = fitText(textPaint, "暂无数据", contentW,
                    sp(this, 14), sp(this, 11));
            canvas.drawText(text, padL + contentW / 2f,
                    padT + contentH * 0.45f, textPaint);
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            if (values.length == 0) return super.onTouchEvent(event);
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = event.getX();
                    downY = event.getY();
                    return true;
                case MotionEvent.ACTION_UP: {
                    float slop = ViewConfiguration.get(getContext())
                            .getScaledTouchSlop();
                    if (Math.abs(event.getX() - downX) <= slop
                            && Math.abs(event.getY() - downY) <= slop) {
                        int index = indexAt(event.getX());
                        if (index >= 0) select(index, true);
                    }
                    return true;
                }
                case MotionEvent.ACTION_CANCEL:
                    return true;
                default:
                    return super.onTouchEvent(event);
            }
        }

        private int indexAt(float x) {
            float padL = getPaddingLeft();
            float contentW = getWidth() - padL - getPaddingRight();
            if (contentW <= 0 || x < padL || x > padL + contentW) return -1;
            int index = (int) ((x - padL) / (contentW / values.length));
            return Math.max(0, Math.min(values.length - 1, index));
        }

        private void select(int index, boolean fromTouch) {
            selectedIndex = index;
            invalidate();
            if (onBarClick != null) {
                onBarClick.onBarClick(index, labelAt(labels, index), values[index]);
            }
            announceForAccessibility(labelAt(labels, index) + " "
                    + formatValue(values[index]));
            if (fromTouch) {
                touchSelecting = true;
                performClick();
                touchSelecting = false;
            }
        }

        /** TalkBack / keyboard activation cycles through the bars. */
        @Override public boolean performClick() {
            boolean handled = super.performClick();
            if (!touchSelecting && values.length > 0) {
                select((selectedIndex + 1) % values.length, false);
                return true;
            }
            return handled;
        }
    }

    // ==================================================================
    // Daily chart (v22 report page)
    // ==================================================================

    /**
     * Reference-style daily/monthly chart: left Y axis with nice
     * ticks, faint gridlines, sparse X labels (first/middle/last),
     * thin red expense / green income bars or stacked-area lines,
     * and a tap/drag tooltip (date, income, expense, balance).
     * Zero buckets draw nothing and get no labels.
     */
    public static class DailyChartView extends View {

        private String[] labels = new String[0];
        private double[] expense = new double[0];
        private double[] income = new double[0];
        private int mode = ReportLogic.MODE_EXPENSE;
        private int type = ReportLogic.TYPE_BAR;
        private int expenseColor = DesignTokens.CHART_EXPENSE;
        private int incomeColor = DesignTokens.CHART_INCOME;
        private int textColor = DesignTokens.ENTRY_GRAY;
        private int gridColor = DesignTokens.ENTRY_KEY;
        private int selectedIndex = -1;

        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        { textPaint.setFontFeatureSettings("tnum"); } // v37 tabular figures
        private final Path path = new Path();
        private float downX, downY;
        private boolean touchSelecting;

        public DailyChartView(Context context) {
            super(context);
            setClickable(true);
            setFocusable(true);
            setContentDescription("每日统计图，暂无数据");
        }

        public void setData(String[] labels, double[] expense, double[] income,
                            int mode, int type, int expenseColor, int incomeColor,
                            int textColor, int gridColor) {
            this.labels = labels == null ? new String[0] : labels.clone();
            this.expense = expense == null ? new double[0] : expense.clone();
            this.income = income == null ? new double[0] : income.clone();
            this.mode = mode;
            this.type = type;
            this.expenseColor = expenseColor;
            this.incomeColor = incomeColor;
            this.textColor = textColor;
            this.gridColor = gridColor;
            int n = bucketCount();
            if (selectedIndex >= n) selectedIndex = -1;
            StringBuilder sb = new StringBuilder("每日统计图");
            if (n == 0) sb.append("，暂无数据");
            else {
                int best = 0;
                for (int i = 0; i < n; i++)
                    if (valueAt(expense, i) > valueAt(expense, best)) best = i;
                sb.append("，共").append(n).append("天，支出最高")
                        .append(labelAt(labels, best)).append(' ')
                        .append(formatCompact(valueAt(expense, best)));
            }
            setContentDescription(sb.toString());
            invalidate();
        }

        public void setSelectedIndex(int index) {
            selectedIndex = index >= 0 && index < bucketCount() ? index : -1;
            invalidate();
        }

        private int bucketCount() {
            return Math.max(labels.length,
                    Math.max(expense.length, income.length));
        }

        private static double valueAt(double[] a, int i) {
            return a != null && i < a.length ? Math.max(0, a[i]) : 0;
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            setMeasuredDimension(resolveSize((int) dp(this, 320), widthSpec),
                    resolveSize((int) dp(this, 210), heightSpec));
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int n = bucketCount();
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float axisW = dp(this, 38);
            float plotL = axisW;
            float plotR = w - dp(this, 6);
            float plotT = dp(this, 14);
            float plotB = h - dp(this, 26);
            if (plotR - plotL < dp(this, 40) || plotB - plotT < dp(this, 40)) return;
            double max = ReportLogic.chartMax(expense, income, mode, type);
            double top = ReportLogic.niceTop(max);
            double[] ticks = ReportLogic.yTicks(max);

            // Gridlines + Y tick labels.
            paint.setStyle(Paint.Style.STROKE);
            for (int i = 0; i < ticks.length; i++) {
                float y = (float) (plotB - (ticks[i] / top) * (plotB - plotT));
                paint.setStrokeWidth(Math.max(1f, dp(this, 0.75f)));
                paint.setColor(withAlpha(gridColor, i == 0 ? 220 : 90));
                canvas.drawLine(plotL, y, plotR, y, paint);
                textPaint.setColor(textColor);
                textPaint.setTypeface(Typeface.DEFAULT);
                textPaint.setTextAlign(Paint.Align.RIGHT);
                String t = fitText(textPaint, ReportLogic.tickLabel(ticks[i]),
                        axisW - dp(this, 8), sp(this, 11), sp(this, 11));
                canvas.drawText(t, plotL - dp(this, 7),
                        y + textPaint.getTextSize() * 0.35f, textPaint);
            }
            // Y axis line.
            paint.setColor(withAlpha(gridColor, 200));
            paint.setStrokeWidth(Math.max(1f, dp(this, 1)));
            canvas.drawLine(plotL, plotT - dp(this, 4), plotL, plotB, paint);

            if (n == 0 || max <= 0) {
                textPaint.setColor(withAlpha(textColor, 170));
                textPaint.setTextAlign(Paint.Align.CENTER);
                String t = fitText(textPaint, "暂无数据", plotR - plotL,
                        sp(this, 14), sp(this, 11));
                canvas.drawText(t, (plotL + plotR) / 2f,
                        (plotT + plotB) / 2f, textPaint);
                drawXLabels(canvas, n, plotL, plotR, plotB);
                return;
            }

            float cellW = (plotR - plotL) / n;
            if (type == ReportLogic.TYPE_LINE) {
                drawLines(canvas, n, plotL, plotT, plotB, cellW, top);
            } else {
                drawBars(canvas, n, plotL, plotB, plotT, cellW, top);
            }
            drawXLabels(canvas, n, plotL, plotR, plotB);
            if (selectedIndex >= 0 && selectedIndex < n) {
                drawTooltip(canvas, plotL, plotR, plotT, plotB, cellW);
            }
        }

        private float yFor(double v, double top, float plotT, float plotB) {
            return (float) (plotB - (v / top) * (plotB - plotT));
        }

        private void drawBars(Canvas canvas, int n, float plotL, float plotB,
                              float plotT, float cellW, double top) {
            boolean both = mode == ReportLogic.MODE_ALL;
            float barW = Math.max(dp(this, 2.5f),
                    Math.min(cellW * (both ? 0.30f : 0.45f), dp(this, 7)));
            paint.setStyle(Paint.Style.FILL);
            for (int i = 0; i < n; i++) {
                float cx = plotL + cellW * (i + 0.5f);
                if (mode != ReportLogic.MODE_INCOME) {
                    double v = valueAt(expense, i);
                    if (v > 0) {
                        float x = both ? cx - barW - dp(this, 1) : cx - barW / 2f;
                        paint.setColor(selectedIndex >= 0 && selectedIndex != i
                                ? withAlpha(expenseColor, 150) : expenseColor);
                        canvas.drawRect(x, yFor(v, top, plotT, plotB),
                                x + barW, plotB, paint);
                    }
                }
                if (mode != ReportLogic.MODE_EXPENSE) {
                    double v = valueAt(income, i);
                    if (v > 0) {
                        float x = both ? cx + dp(this, 1) : cx - barW / 2f;
                        paint.setColor(selectedIndex >= 0 && selectedIndex != i
                                ? withAlpha(incomeColor, 150) : incomeColor);
                        canvas.drawRect(x, yFor(v, top, plotT, plotB),
                                x + barW, plotB, paint);
                    }
                }
            }
        }

        private void drawLines(Canvas canvas, int n, float plotL, float plotT,
                               float plotB, float cellW, double top) {
            double[][] series = ReportLogic.stackedSeries(expense, income, mode);
            double[] bottom = series[0];
            double[] topSeries = series[1];
            // Income band (between bottom and stacked top) in all mode,
            // or the single income area in income mode.
            if (mode != ReportLogic.MODE_EXPENSE) {
                path.reset();
                for (int i = 0; i < n; i++) {
                    float x = plotL + cellW * (i + 0.5f);
                    float y = yFor(topSeries[i], top, plotT, plotB);
                    if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
                }
                for (int i = n - 1; i >= 0; i--) {
                    float x = plotL + cellW * (i + 0.5f);
                    float y = mode == ReportLogic.MODE_ALL
                            ? yFor(bottom[i], top, plotT, plotB) : plotB;
                    path.lineTo(x, y);
                }
                path.close();
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(withAlpha(incomeColor, 70));
                canvas.drawPath(path, paint);
                drawLinePath(canvas, topSeries, n, plotL, plotT, plotB, cellW,
                        top, incomeColor);
            }
            if (mode != ReportLogic.MODE_INCOME) {
                // Expense area down to the axis.
                path.reset();
                for (int i = 0; i < n; i++) {
                    float x = plotL + cellW * (i + 0.5f);
                    float y = yFor(bottom[i], top, plotT, plotB);
                    if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
                }
                path.lineTo(plotL + cellW * (n - 0.5f), plotB);
                path.lineTo(plotL + cellW * 0.5f, plotB);
                path.close();
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(withAlpha(expenseColor, 70));
                canvas.drawPath(path, paint);
                drawLinePath(canvas, bottom, n, plotL, plotT, plotB, cellW,
                        top, expenseColor);
            }
            if (selectedIndex >= 0 && selectedIndex < n) {
                float x = plotL + cellW * (selectedIndex + 0.5f);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1f, dp(this, 1)));
                paint.setColor(withAlpha(textColor, 160));
                canvas.drawLine(x, plotT, x, plotB, paint);
                paint.setStyle(Paint.Style.FILL);
                if (mode != ReportLogic.MODE_INCOME) {
                    paint.setColor(expenseColor);
                    canvas.drawCircle(x, yFor(bottom[selectedIndex], top, plotT, plotB),
                            dp(this, 3.5f), paint);
                }
                if (mode != ReportLogic.MODE_EXPENSE) {
                    paint.setColor(incomeColor);
                    canvas.drawCircle(x, yFor(topSeries[selectedIndex], top, plotT, plotB),
                            dp(this, 3.5f), paint);
                }
            }
        }

        private void drawLinePath(Canvas canvas, double[] series, int n,
                                  float plotL, float plotT, float plotB,
                                  float cellW, double top, int color) {
            path.reset();
            for (int i = 0; i < n; i++) {
                float x = plotL + cellW * (i + 0.5f);
                float y = yFor(series[i], top, plotT, plotB);
                if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
            }
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(this, 2));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(color);
            canvas.drawPath(path, paint);
        }

        private void drawXLabels(Canvas canvas, int n, float plotL, float plotR,
                                 float plotB) {
            if (n == 0) return;
            float cellW = (plotR - plotL) / n;
            textPaint.setColor(textColor);
            textPaint.setTypeface(Typeface.DEFAULT);
            for (int i : ReportLogic.sparseXIndices(n)) {
                float cx = plotL + cellW * (i + 0.5f);
                String t = fitText(textPaint, labelAt(labels, i), dp(this, 64),
                        sp(this, 11), sp(this, 11));
                float tw = textPaint.measureText(t);
                float x = Math.max(plotL + tw / 2f,
                        Math.min(cx, plotR - tw / 2f));
                textPaint.setTextAlign(Paint.Align.CENTER);
                canvas.drawText(t, x, plotB + dp(this, 18), textPaint);
            }
        }

        private void drawTooltip(Canvas canvas, float plotL, float plotR,
                                 float plotT, float plotB, float cellW) {
            int i = selectedIndex;
            double out = valueAt(expense, i);
            double in = valueAt(income, i);
            String[] lines = {
                    labelAt(labels, i),
                    "收入: " + String.format(Locale.CHINA, "%.2f", in),
                    "支出: " + String.format(Locale.CHINA, "%.2f", out),
                    "结余: " + String.format(Locale.CHINA, "%.2f", in - out),
            };
            textPaint.setTypeface(Typeface.DEFAULT);
            textPaint.setTextSize(sp(this, 13));
            float textW = 0;
            for (String s : lines) textW = Math.max(textW, textPaint.measureText(s));
            float pad = dp(this, 10);
            float boxW = textW + pad * 2;
            float lineH = sp(this, 13) * 1.45f;
            float boxH = lineH * lines.length + pad * 1.4f;
            float cx = plotL + cellW * (i + 0.5f);
            float left = ReportLogic.clampTooltipLeft(cx, boxW, getWidth(), dp(this, 4));
            float topY = Math.max(dp(this, 4), plotT + dp(this, 6));
            if (topY + boxH > plotB) topY = Math.max(dp(this, 4), plotB - boxH);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xF2000000);
            RectF rect = new RectF(left, topY, left + boxW, topY + boxH);
            canvas.drawRoundRect(rect, dp(this, 8), dp(this, 8), paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, dp(this, 0.75f)));
            paint.setColor(withAlpha(gridColor, 220));
            canvas.drawRoundRect(rect, dp(this, 8), dp(this, 8), paint);
            textPaint.setColor(android.graphics.Color.WHITE);
            textPaint.setTextAlign(Paint.Align.LEFT);
            for (int k = 0; k < lines.length; k++) {
                canvas.drawText(lines[k], left + pad,
                        topY + pad * 0.7f + lineH * (k + 0.78f), textPaint);
            }
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            int n = bucketCount();
            if (n == 0) return super.onTouchEvent(event);
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = event.getX();
                    downY = event.getY();
                    selectAt(event.getX());
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float slop = ViewConfiguration.get(getContext())
                            .getScaledTouchSlop();
                    if (Math.abs(event.getX() - downX) > slop
                            && Math.abs(event.getX() - downX)
                                    > Math.abs(event.getY() - downY)) {
                        if (getParent() != null) {
                            getParent().requestDisallowInterceptTouchEvent(true);
                        }
                        selectAt(event.getX());
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (getParent() != null) {
                        getParent().requestDisallowInterceptTouchEvent(false);
                    }
                    if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                        touchSelecting = true;
                        performClick();
                        touchSelecting = false;
                    }
                    return true;
                default:
                    return super.onTouchEvent(event);
            }
        }

        private void selectAt(float x) {
            int n = bucketCount();
            float plotL = dp(this, 38);
            float plotR = getWidth() - dp(this, 6);
            if (n == 0 || plotR <= plotL) return;
            int index = (int) ((x - plotL) / ((plotR - plotL) / n));
            index = Math.max(0, Math.min(n - 1, index));
            if (index != selectedIndex) {
                selectedIndex = index;
                invalidate();
                announceForAccessibility(labelAt(labels, index)
                        + " 支出" + formatCompact(valueAt(expense, index))
                        + " 收入" + formatCompact(valueAt(income, index)));
            }
        }

        @Override public boolean performClick() {
            boolean handled = super.performClick();
            if (!touchSelecting && bucketCount() > 0) {
                selectedIndex = (selectedIndex + 1) % bucketCount();
                invalidate();
                return true;
            }
            return handled;
        }
    }

    // ==================================================================
    // Donut chart
    // ==================================================================

    /**
     * Ring/donut chart with outside leader-line labels, centre text,
     * drag-to-rotate and tap-a-slice selection.
     *
     * <p>Labels need horizontal room: they are shown only when the view
     * is at least ~220dp wide (give it match_parent in a card, or hide
     * them with {@link #setShowLabels(boolean)} and put a legend beside
     * a smaller donut). Slices under 2% keep their sector and remain
     * tappable but get no leader line/label, so tiny categories do not
     * collide with their neighbours.
     */
    public static class DonutView extends View {

        public interface OnSliceClick {
            void onSliceClick(int index, String label, double value,
                              double fraction);
        }

        /** Slices below this fraction get no outside label. */
        public static final double MIN_LABEL_FRACTION = 0.02;

        private double[] values = new double[0];
        private int[] colors;
        private String[] labels = new String[0];
        private int textColor = DesignTokens.LIGHT.ink;
        private String centerMain;
        private String centerSub;
        private boolean centerTextSet;
        private boolean showLabels = true;
        private boolean rotationEnabled = true;
        private OnSliceClick onSliceClick;
        private String chartTitle;
        private int selectedIndex = -1;

        /** Degrees added to the -90° (top) start angle by dragging. */
        private float rotationDeg;
        private float lastTouchAngle;
        private float downX, downY;
        private boolean dragging;
        private boolean touchSelecting;

        // Geometry cached from the last draw, for hit testing.
        private float cx, cy, outerR, innerR;

        private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        { textPaint.setFontFeatureSettings("tnum"); } // v37 tabular figures
        private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF arcRect = new RectF();

        public DonutView(Context context) {
            super(context);
            init();
        }

        public DonutView(Context context, AttributeSet attrs) {
            super(context, attrs);
            init();
        }

        private void init() {
            setClickable(true);
            setFocusable(true);
            ringPaint.setStyle(Paint.Style.STROKE);
            ringPaint.setStrokeCap(Paint.Cap.BUTT);
            linePaint.setStyle(Paint.Style.STROKE);
            setContentDescription("环形图，暂无数据");
        }

        /**
         * @param values    slice values; negatives count as 0.
         *                  Null/empty/all-zero shows a grey ring.
         * @param colors    per-slice colours, cycled if short;
         *                  null uses the built-in palette
         * @param labels    slice names for labels/callbacks/summary
         * @param textColor label + centre text colour
         */
        public void setData(double[] values, int[] colors, String[] labels,
                            int textColor) {
            this.values = values == null ? new double[0] : values.clone();
            this.colors = colors == null ? null : colors.clone();
            this.labels = labels == null ? new String[0] : labels.clone();
            this.textColor = textColor;
            if (selectedIndex >= this.values.length) selectedIndex = -1;
            updateContentDescription();
            invalidate();
        }

        /**
         * Centre text: {@code main} is the large line (e.g. a total),
         * {@code sub} the small line above/below it (e.g. 本月支出).
         * Pass nulls to clear; when never set, the centre shows the
         * formatted total automatically.
         */
        public void setCenterText(String main, String sub) {
            this.centerMain = main;
            this.centerSub = sub;
            this.centerTextSet = true;
            invalidate();
        }

        public void setOnSliceClick(OnSliceClick listener) {
            this.onSliceClick = listener;
        }

        /** Alias with the more conventional Android name. */
        public void setOnSliceClickListener(OnSliceClick listener) {
            setOnSliceClick(listener);
        }

        public void setShowLabels(boolean show) {
            this.showLabels = show;
            invalidate();
        }

        public void setRotationEnabled(boolean enabled) {
            this.rotationEnabled = enabled;
        }

        public void setChartTitle(String title) {
            this.chartTitle = title;
            updateContentDescription();
        }

        public void setSelectedIndex(int index) {
            selectedIndex = (index >= 0 && index < values.length) ? index : -1;
            invalidate();
        }

        public int getSelectedIndex() {
            return selectedIndex;
        }

        public float getRotationDeg() {
            return rotationDeg;
        }

        public void setRotationDeg(float degrees) {
            rotationDeg = degrees;
            invalidate();
        }

        public void resetRotation() {
            setRotationDeg(0f);
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int desired = (int) dp(this, 240);
            setMeasuredDimension(resolveSize(desired, widthSpec),
                    resolveSize(desired, heightSpec));
        }

        private double total() {
            double t = 0;
            for (double v : values) if (v > 0) t += v;
            return t;
        }

        private void updateContentDescription() {
            StringBuilder sb = new StringBuilder();
            sb.append(chartTitle != null ? chartTitle : "环形图");
            double total = total();
            if (total <= 0) {
                sb.append("，暂无数据");
                setContentDescription(sb.toString());
                return;
            }
            sb.append("，共").append(values.length).append("项，总计")
                    .append(formatCompact(total)).append("：");
            int shown = Math.min(values.length, 12);
            for (int i = 0; i < shown; i++) {
                if (i > 0) sb.append("；");
                double v = Math.max(0, values[i]);
                sb.append(labelAt(labels, i)).append(' ')
                        .append(formatCompact(v)).append("，占")
                        .append(formatPercent(v / total));
            }
            if (values.length > shown) {
                sb.append("；等").append(values.length).append("项");
            }
            setContentDescription(sb.toString());
        }

        private static class LabelItem {
            int index;
            int side;           // -1 left, +1 right
            float anchorX;      // point on the ring
            float anchorY;
            float elbowX;       // end of the radial segment
            float y;            // label baseline (collision-adjusted)
            String text;
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float padL = getPaddingLeft(), padR = getPaddingRight();
            float padT = getPaddingTop(), padB = getPaddingBottom();
            float contentW = getWidth() - padL - padR;
            float contentH = getHeight() - padT - padB;
            if (contentW <= 0 || contentH <= 0) return;

            double total = total();
            boolean labelsVisible = showLabels && total > 0
                    && contentW >= dp(this, 220);
            float sideReserve = labelsVisible
                    ? Math.min(dp(this, 80), contentW * 0.24f) : dp(this, 8); // v37 label reserve
            float topBottomReserve = labelsVisible ? dp(this, 18) : dp(this, 8);

            cx = padL + contentW / 2f;
            cy = padT + contentH / 2f;
            outerR = Math.min((contentW - sideReserve * 2) / 2f,
                    (contentH - topBottomReserve * 2) / 2f);
            if (outerR < dp(this, 24)) {          // too small for labels
                labelsVisible = false;
                outerR = Math.min(contentW, contentH) / 2f - dp(this, 4);
            }
            if (outerR <= 0) return;
            float ringW = Math.max(dp(this, 14),
                    Math.min(outerR * 0.38f, dp(this, 30))); // v37 thinner ring
            innerR = outerR - ringW;
            float midR = outerR - ringW / 2f;

            if (total <= 0) {
                ringPaint.setStrokeWidth(ringW);
                ringPaint.setColor(withAlpha(textColor, 45));
                arcRect.set(cx - midR, cy - midR, cx + midR, cy + midR);
                canvas.drawArc(arcRect, 0, 360, false, ringPaint);
                drawCenterText(canvas, "暂无数据", null);
                return;
            }

            float startAngle = -90f + rotationDeg;
            int drawableSlices = 0;
            for (double v : values) if (v > 0) drawableSlices++;
            float gapDeg = drawableSlices > 1 ? 0.8f : 0f;

            List<LabelItem> labelItems = new ArrayList<>();
            float angle = startAngle;
            for (int i = 0; i < values.length; i++) {
                double v = Math.max(0, values[i]);
                double fraction = v / total;
                float sweep = (float) (fraction * 360.0);
                if (sweep > 0) {
                    float drawSweep = Math.max(0.6f, sweep - gapDeg);
                    float drawStart = angle + (sweep - drawSweep) / 2f;
                    boolean selected = selectedIndex == i;
                    ringPaint.setStrokeWidth(ringW + (selected ? dp(this, 7) : 0));
                    int color = colorAt(colors, i);
                    if (selectedIndex >= 0 && !selected) {
                        color = withAlpha(color, 150);
                    }
                    ringPaint.setColor(color);
                    arcRect.set(cx - midR, cy - midR, cx + midR, cy + midR);
                    canvas.drawArc(arcRect, drawStart, drawSweep, false, ringPaint);

                    if (labelsVisible && fraction >= MIN_LABEL_FRACTION) {
                        double midRad = Math.toRadians(angle + sweep / 2f);
                        LabelItem item = new LabelItem();
                        item.index = i;
                        item.side = Math.cos(midRad) >= 0 ? 1 : -1;
                        item.anchorX = cx + (float) (Math.cos(midRad) * outerR);
                        item.anchorY = cy + (float) (Math.sin(midRad) * outerR);
                        item.elbowX = cx + (float) (Math.cos(midRad)
                                * (outerR + dp(this, 10)));
                        item.y = cy + (float) (Math.sin(midRad)
                                * (outerR + dp(this, 10)));
                        item.text = labelAt(labels, i) + " "
                                + formatPercent(fraction);
                        labelItems.add(item);
                    }
                }
                angle += sweep;
            }

            if (labelsVisible) drawLabels(canvas, labelItems, padL, padR, padT, padB);

            String main = centerTextSet ? centerMain : formatCompact(total);
            drawCenterText(canvas, main, centerTextSet ? centerSub : null);
        }

        /** Leader lines + labels, with per-side vertical de-collision. */
        private void drawLabels(Canvas canvas, List<LabelItem> items,
                                float padL, float padR, float padT, float padB) {
            float minGap = sp(this, 13) * 1.35f;
            float topLimit = padT + sp(this, 13);
            float bottomLimit = getHeight() - padB - dp(this, 4);
            for (int side = -1; side <= 1; side += 2) {
                List<LabelItem> sideItems = new ArrayList<>();
                for (LabelItem it : items) if (it.side == side) sideItems.add(it);
                Collections.sort(sideItems, new Comparator<LabelItem>() {
                    @Override public int compare(LabelItem a, LabelItem b) {
                        return Float.compare(a.y, b.y);
                    }
                });
                float prev = -Float.MAX_VALUE;
                for (LabelItem it : sideItems) {
                    it.y = Math.max(it.y, prev + minGap);
                    prev = it.y;
                }
                float next = Float.MAX_VALUE;
                for (int i = sideItems.size() - 1; i >= 0; i--) {
                    LabelItem it = sideItems.get(i);
                    it.y = Math.min(it.y, Math.min(next - minGap, bottomLimit));
                    it.y = Math.max(it.y, topLimit);
                    next = it.y;
                }
            }

            linePaint.setStrokeWidth(Math.max(1f, dp(this, 1)));
            for (LabelItem it : items) {
                int color = colorAt(colors, it.index);
                linePaint.setColor(withAlpha(color, 200));
                float textX = it.elbowX + it.side * dp(this, 5);
                canvas.drawLine(it.anchorX, it.anchorY, it.elbowX, it.y, linePaint);
                canvas.drawLine(it.elbowX, it.y,
                        textX + it.side * dp(this, 3), it.y, linePaint);

                textPaint.setColor(textColor); // v37 labels in ink, leader keeps slice colour
                textPaint.setTypeface(Typeface.DEFAULT);
                textPaint.setTextAlign(it.side > 0
                        ? Paint.Align.LEFT : Paint.Align.RIGHT);
                float avail = it.side > 0
                        ? getWidth() - padR - textX
                        : textX - padL;
                String text = fitText(textPaint, it.text,
                        Math.max(avail, dp(this, 24)), sp(this, 13), sp(this, 11));
                canvas.drawText(text, textX,
                        it.y + textPaint.getTextSize() * 0.35f, textPaint);
            }
        }

        private void drawCenterText(Canvas canvas, String main, String sub) {
            float maxWidth = Math.max(dp(this, 40), innerR * 2 - dp(this, 14));
            textPaint.setTextAlign(Paint.Align.CENTER);
            boolean hasMain = main != null && main.length() > 0;
            boolean hasSub = sub != null && sub.length() > 0;
            if (!hasMain && !hasSub) return;
            if (hasMain && hasSub) {
                textPaint.setColor(withAlpha(textColor, 175));
                textPaint.setTypeface(Typeface.DEFAULT);
                String subText = fitText(textPaint, sub, maxWidth,
                        sp(this, 13), sp(this, 11));
                canvas.drawText(subText, cx, cy - sp(this, 14), textPaint);
                textPaint.setColor(textColor);
                textPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                String mainText = fitText(textPaint, main, maxWidth,
                        sp(this, 20), sp(this, 11));
                canvas.drawText(mainText, cx,
                        cy + textPaint.getTextSize() * 0.75f, textPaint);
            } else {
                String only = hasMain ? main : sub;
                textPaint.setColor(textColor);
                textPaint.setTypeface(hasMain
                        ? Typeface.create("sans-serif-medium", Typeface.NORMAL) : Typeface.DEFAULT);
                String text = fitText(textPaint, only, maxWidth,
                        sp(this, hasMain ? 20 : 13), sp(this, 11));
                canvas.drawText(text, cx,
                        cy + textPaint.getTextSize() * 0.35f, textPaint);
            }
        }

        // ---- touch: drag rotates, tap selects ----

        private float angleOf(float x, float y) {
            return (float) Math.toDegrees(Math.atan2(y - cy, x - cx));
        }

        private float distanceFromCenter(float x, float y) {
            float dx = x - cx, dy = y - cy;
            return (float) Math.sqrt(dx * dx + dy * dy);
        }

        /** Generous ring hit area: ±14dp beyond the painted ring. */
        private boolean inRing(float x, float y) {
            if (outerR <= 0) return false;
            float d = distanceFromCenter(x, y);
            return d >= Math.max(0, innerR - dp(this, 14))
                    && d <= outerR + dp(this, 14);
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            if (total() <= 0) return super.onTouchEvent(event);
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = event.getX();
                    downY = event.getY();
                    lastTouchAngle = angleOf(downX, downY);
                    dragging = false;
                    return inRing(downX, downY) || super.onTouchEvent(event);
                case MotionEvent.ACTION_MOVE: {
                    if (!rotationEnabled) return true;
                    float x = event.getX(), y = event.getY();
                    float slop = ViewConfiguration.get(getContext())
                            .getScaledTouchSlop();
                    if (!dragging
                            && Math.hypot(x - downX, y - downY) > slop
                            && distanceFromCenter(x, y) > innerR * 0.5f) {
                        dragging = true;
                        // Claim the gesture only once it is really a
                        // rotation, so vertical scrolling that starts on
                        // the donut still works until then.
                        if (getParent() != null) {
                            getParent().requestDisallowInterceptTouchEvent(true);
                        }
                        lastTouchAngle = angleOf(x, y);
                        return true;
                    }
                    if (dragging) {
                        float now = angleOf(x, y);
                        float delta = now - lastTouchAngle;
                        while (delta > 180f) delta -= 360f;
                        while (delta < -180f) delta += 360f;
                        rotationDeg += delta;
                        lastTouchAngle = now;
                        invalidate();
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP: {
                    if (getParent() != null) {
                        getParent().requestDisallowInterceptTouchEvent(false);
                    }
                    float slop = ViewConfiguration.get(getContext())
                            .getScaledTouchSlop();
                    boolean tap = !dragging
                            && Math.hypot(event.getX() - downX,
                                    event.getY() - downY) <= slop;
                    dragging = false;
                    if (tap && inRing(event.getX(), event.getY())) {
                        int index = sliceAt(event.getX(), event.getY());
                        if (index >= 0) select(index, true);
                    }
                    return true;
                }
                case MotionEvent.ACTION_CANCEL:
                    dragging = false;
                    if (getParent() != null) {
                        getParent().requestDisallowInterceptTouchEvent(false);
                    }
                    return true;
                default:
                    return super.onTouchEvent(event);
            }
        }

        private int sliceAt(float x, float y) {
            double total = total();
            if (total <= 0) return -1;
            float relative = angleOf(x, y) - (-90f + rotationDeg);
            relative = ((relative % 360f) + 360f) % 360f;
            float acc = 0;
            for (int i = 0; i < values.length; i++) {
                float sweep = (float) (Math.max(0, values[i]) / total * 360.0);
                if (sweep > 0 && relative >= acc && relative < acc + sweep) {
                    return i;
                }
                acc += sweep;
            }
            return values.length - 1;
        }

        private void select(int index, boolean fromTouch) {
            selectedIndex = index;
            invalidate();
            double total = total();
            double v = Math.max(0, values[index]);
            double fraction = total > 0 ? v / total : 0;
            if (onSliceClick != null) {
                onSliceClick.onSliceClick(index, labelAt(labels, index),
                        values[index], fraction);
            }
            announceForAccessibility(labelAt(labels, index) + " "
                    + formatCompact(v) + "，占" + formatPercent(fraction));
            if (fromTouch) {
                touchSelecting = true;
                performClick();
                touchSelecting = false;
            }
        }

        /** TalkBack / keyboard activation cycles through the slices. */
        @Override public boolean performClick() {
            boolean handled = super.performClick();
            if (!touchSelecting && values.length > 0 && total() > 0) {
                int next = selectedIndex;
                for (int step = 0; step < values.length; step++) {
                    next = (next + 1) % values.length;
                    if (values[next] > 0) break;
                }
                select(next, false);
                return true;
            }
            return handled;
        }
    }

    /** v24 simple line chart for net-worth trend / cash-flow forecast. */
    public static class LineChartView extends View {
        private String[] labels = new String[0];
        private double[] values = new double[0];
        private int lineColor = DesignTokens.NIGHT.primary;
        private int textColor = DesignTokens.ENTRY_GRAY;
        private int gridColor = DesignTokens.ENTRY_KEY;
        private int minMarkerColor = 0; // v25: 0 = no lowest-point dot
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        { textPaint.setFontFeatureSettings("tnum"); } // v37 tabular figures
        private final Path path = new Path();

        public LineChartView(Context context) {
            super(context);
            setContentDescription("折线图");
        }

        /** v25 forecast: mark the lowest point with a red dot. */
        public void setHighlightMin(int color) {
            this.minMarkerColor = color;
            invalidate();
        }

        public void setData(String[] labels, double[] values, int lineColor,
                            int textColor, int gridColor) {
            this.labels = labels == null ? new String[0] : labels.clone();
            this.values = values == null ? new double[0] : values.clone();
            this.lineColor = lineColor;
            this.textColor = textColor;
            this.gridColor = gridColor;
            if (this.values.length > 0) {
                setContentDescription("折线图，起点 " + formatCompact(this.values[0])
                        + "，终点 " + formatCompact(this.values[this.values.length - 1]));
            }
            invalidate();
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            setMeasuredDimension(resolveSize((int) dp(this, 320), widthSpec),
                    resolveSize((int) dp(this, 170), heightSpec));
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float plotL = dp(this, 44), plotR = w - dp(this, 10);
            float plotT = dp(this, 14), plotB = h - dp(this, 26);
            if (values.length == 0) {
                textPaint.setColor(withAlpha(textColor, 170));
                textPaint.setTextAlign(Paint.Align.CENTER);
                textPaint.setTextSize(sp(this, 13));
                canvas.drawText("暂无数据", w / 2f, h / 2f, textPaint);
                return;
            }
            double min = values[0], max = values[0];
            for (double v : values) { min = Math.min(min, v); max = Math.max(max, v); }
            if (max - min < 1) { max += 0.5; min -= 0.5; }
            double pad = (max - min) * 0.12;
            max += pad; min -= pad;
            // gridlines + y labels (max / mid / min)
            paint.setStyle(Paint.Style.STROKE);
            for (int i = 0; i <= 2; i++) {
                double val = min + (max - min) * i / 2.0;
                float y = (float) (plotB - (val - min) / (max - min) * (plotB - plotT));
                paint.setColor(withAlpha(gridColor, i == 0 ? 200 : 90));
                paint.setStrokeWidth(Math.max(1f, dp(this, 0.75f)));
                canvas.drawLine(plotL, y, plotR, y, paint);
                textPaint.setColor(textColor);
                textPaint.setTextAlign(Paint.Align.RIGHT);
                String t = fitText(textPaint, formatCompact(val),
                        plotL - dp(this, 10), sp(this, 11), sp(this, 11));
                canvas.drawText(t, plotL - dp(this, 6),
                        y + textPaint.getTextSize() * 0.35f, textPaint);
            }
            // zero line when range crosses zero
            if (min < 0 && max > 0) {
                float y = (float) (plotB - (0 - min) / (max - min) * (plotB - plotT));
                paint.setColor(withAlpha(DesignTokens.CHART_EXPENSE, 160));
                canvas.drawLine(plotL, y, plotR, y, paint);
            }
            // area fill + line
            int n = values.length;
            path.reset();
            for (int i = 0; i < n; i++) {
                float x = n == 1 ? (plotL + plotR) / 2f
                        : plotL + (plotR - plotL) * i / (n - 1f);
                float y = (float) (plotB - (values[i] - min) / (max - min) * (plotB - plotT));
                if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
            }
            Path fill = new Path(path);
            fill.lineTo(plotR, plotB);
            fill.lineTo(plotL, plotB);
            fill.close();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(withAlpha(lineColor, 42));
            canvas.drawPath(fill, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(lineColor);
            paint.setStrokeWidth(dp(this, 2));
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeCap(Paint.Cap.ROUND);
            canvas.drawPath(path, paint);
            // end dot
            float ex = plotR;
            float ey = (float) (plotB - (values[n - 1] - min) / (max - min) * (plotB - plotT));
            paint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(ex, ey, dp(this, 3.5f), paint);
            if (minMarkerColor != 0 && n > 0) {
                int mi = 0;
                for (int i = 1; i < n; i++) if (values[i] < values[mi]) mi = i;
                float mx = n == 1 ? (plotL + plotR) / 2f
                        : plotL + (plotR - plotL) * mi / (n - 1f);
                float my = (float) (plotB - (values[mi] - min) / (max - min) * (plotB - plotT));
                paint.setColor(minMarkerColor);
                canvas.drawCircle(mx, my, dp(this, 4f), paint);
            }
            // sparse x labels: first / middle / last
            textPaint.setColor(textColor);
            textPaint.setTextSize(sp(this, 11));
            int[] idx = n == 1 ? new int[]{0} : new int[]{0, n / 2, n - 1};
            for (int k = 0; k < idx.length; k++) {
                int i = idx[k];
                if (i >= labels.length || labels[i] == null) continue;
                float x = n == 1 ? (plotL + plotR) / 2f
                        : plotL + (plotR - plotL) * i / (n - 1f);
                textPaint.setTextAlign(k == 0 ? Paint.Align.LEFT
                        : k == idx.length - 1 ? Paint.Align.RIGHT : Paint.Align.CENTER);
                canvas.drawText(labels[i], x, h - dp(this, 8), textPaint);
            }
        }
    }

    /** v25: health-score ring gauge (score in the middle, arc = score/100). */
    public static class GaugeView extends View {
        private int score = 0;
        private int arcColor = DesignTokens.NIGHT.income;
        private int trackColor = DesignTokens.ENTRY_KEY;
        private int textColor = android.graphics.Color.WHITE;
        private int subColor = DesignTokens.ENTRY_GRAY;
        private String label = "";
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        { textPaint.setFontFeatureSettings("tnum"); } // v37 tabular figures

        public GaugeView(Context context) {
            super(context);
            setContentDescription("健康分");
        }

        public void setScore(int score, String label, int arcColor,
                             int trackColor, int textColor, int subColor) {
            this.score = Math.max(0, Math.min(100, score));
            this.label = label == null ? "" : label;
            this.arcColor = arcColor;
            this.trackColor = trackColor;
            this.textColor = textColor;
            this.subColor = subColor;
            setContentDescription("健康分 " + this.score + " " + this.label);
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float stroke = dp(this, 8);
            float r = Math.min(w, h) / 2f - stroke;
            RectF oval = new RectF(w / 2f - r, h / 2f - r, w / 2f + r, h / 2f + r);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(stroke);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(trackColor);
            canvas.drawArc(oval, -90, 360, false, paint);
            paint.setColor(arcColor);
            canvas.drawArc(oval, -90, 360f * score / 100f, false, paint);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setColor(textColor);
            textPaint.setTextSize(sp(this, 26));
            textPaint.setFakeBoldText(true);
            canvas.drawText(String.valueOf(score), w / 2f,
                    h / 2f + sp(this, 4), textPaint);
            textPaint.setFakeBoldText(false);
            textPaint.setColor(subColor);
            textPaint.setTextSize(sp(this, 11));
            canvas.drawText(label, w / 2f, h / 2f + sp(this, 20), textPaint);
        }
    }
}
