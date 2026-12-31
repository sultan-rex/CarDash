package com.sulthan.cardash;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;

/** The speedometer in the Horizon style: a thick 270° arc that fills teal to red, and a large number. */
public class SpeedoView extends View {
    private static final float START = 135f;
    private static final float SWEEP = 270f;

    private float max = 240, step = 20;
    private String unit = "km/h";
    private float target = Float.NaN;
    private float shown = Float.NaN;

    private final Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint num = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint value = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private final ArcStyle style;
    private final Readout readout = new Readout();
    /** Tick lines and number positions, worked out once per size or range change. */
    private float[] tickLines = new float[0], numAt = new float[0];
    private String[] numText = new String[0];
    private float size, cx, cy, stroke, r;
    private final int textColor, dimColor;

    public SpeedoView(Context ctx, AttributeSet attrs) {
        super(ctx, attrs);
        textColor = GaugeView.color(ctx, R.color.text);
        dimColor = GaugeView.color(ctx, R.color.text_dim);
        style = new ArcStyle(ctx);

        tick.setStyle(Paint.Style.STROKE);
        num.setColor(dimColor);
        num.setTextAlign(Paint.Align.CENTER);
        num.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        value.setColor(textColor);
        value.setTextAlign(Paint.Align.CENTER);
        value.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        label.setColor(dimColor);
        label.setTextAlign(Paint.Align.CENTER);
    }

    /** max and step are in the displayed unit, e.g. 240/20 for km/h or 160/20 for mph. */
    public void setRange(float max, float step, String unit) {
        this.max = max;
        this.step = step;
        this.unit = unit;
        placeTicks();
        invalidate();
    }

    /** The unit line under the number, e.g. "km/h · OBD". */
    public void setUnit(String unit) {
        if (unit.equals(this.unit)) return;
        this.unit = unit;
        invalidate();
    }

    /** NaN shows "--" and rests the needle at zero. */
    public void setValue(double v) {
        if (Float.compare((float) v, target) == 0) return;
        target = (float) v;
        if (Float.isNaN(shown) || Float.isNaN(target)) shown = target;
        invalidate();
    }

    private static double rad(float deg) { return Math.toRadians(deg); }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) { placeTicks(); }

    private void placeTicks() {
        if (getWidth() == 0) return;
        size = Math.min(getWidth(), getHeight()) - 16;
        cx = getWidth() / 2f;
        cy = getHeight() / 2f + size * 0.04f;
        stroke = size * 0.045f;
        r = size / 2f - stroke;
        oval.set(cx - r, cy - r, cx + r, cy + r);

        // Major ticks and numbers just inside the arc (light, like the home screen's horizon).
        int majors = Math.round(max / step);
        tick.setColor(dimColor);
        tick.setStrokeWidth(Math.max(2f, size * 0.006f));
        num.setTextSize(size * 0.055f);
        tickLines = new float[(majors + 1) * 4];
        numAt = new float[(majors + 1) * 2];
        numText = new String[majors + 1];
        for (int i = 0; i <= majors; i++) {
            double a = rad(START + SWEEP * i / (float) majors);
            float cos = (float) Math.cos(a), sin = (float) Math.sin(a);
            float r1 = r - stroke * 0.9f, r2 = r1 - size * 0.025f, rn = r2 - size * 0.055f;
            tickLines[i * 4] = cx + cos * r1;
            tickLines[i * 4 + 1] = cy + sin * r1;
            tickLines[i * 4 + 2] = cx + cos * r2;
            tickLines[i * 4 + 3] = cy + sin * r2;
            numAt[i * 2] = cx + cos * rn;
            numAt[i * 2 + 1] = cy + sin * rn + num.getTextSize() * 0.35f;
            numText[i] = String.valueOf(Math.round(i * step));
        }
        value.setTextSize(size * 0.28f);
        label.setTextSize(size * 0.065f);
    }

    @Override
    protected void onDraw(Canvas c) {
        c.drawLines(tickLines, tick);
        for (int i = 0; i < numText.length; i++) c.drawText(numText[i], numAt[i * 2], numAt[i * 2 + 1], num);

        // Ease toward the target value for smooth motion between samples.
        if (!Float.isNaN(target) && !Float.isNaN(shown) && Math.abs(target - shown) > max * 0.002f) {
            shown += (target - shown) * 0.2f;
            postInvalidateOnAnimation();
        } else {
            shown = target;
        }

        float frac = Float.isNaN(shown) ? Float.NaN : Math.max(0f, Math.min(1f, shown / max));
        style.setStroke(stroke);
        style.colours(cx, cy, START, SWEEP, 0.5f, 0.75f);
        style.draw(c, oval, START, SWEEP, frac, 0.5f, 0.75f);

        // The number, large, in the middle; the unit line under it.
        c.drawText(readout.of(shown, 0), cx, cy + size * 0.08f, value);
        c.drawText(unit, cx, cy + size * 0.17f, label);
    }
}
