package com.sulthan.cardash;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;

/**
 * The "horizon": a wide, shallow arc across the top of the home screen that fills with the speed.
 * Its colour runs from teal through amber to red as the speed rises, with a bright dot at the tip.
 * The speed number itself is a normal TextView laid over the middle of the arc.
 *
 * Kept cheap for a slow tablet: one gradient built per size change, and the fill eases toward
 * the new speed over a few frames only when the speed changes.
 */
public class HorizonView extends View {
    /** The arc spans this many degrees, centred on straight up (140 = the home screen's horizon). */
    private float SWEEP = 140f;
    private float START = 270f - SWEEP / 2f;

    private float max = 160, step = 40;
    private float target = Float.NaN, shown = 0;

    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tip = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tipGlow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint num = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private final int accent, amber, red;
    private float cx, cy, r, stroke;
    private boolean ticks = true, plain;
    /** Tick lines and number positions, worked out once per size or range change. */
    private float[] tickLines = new float[0], numAt = new float[0];
    private String[] numText = new String[0];

    public HorizonView(Context ctx, AttributeSet attrs) {
        super(ctx, attrs);
        accent = GaugeView.color(ctx, R.color.accent);
        amber = 0xFFFFB547;
        red = GaugeView.color(ctx, R.color.warn);
        track.setStyle(Paint.Style.STROKE);
        track.setStrokeCap(Paint.Cap.ROUND);
        track.setColor(GaugeView.color(ctx, R.color.track));
        fill.setStyle(Paint.Style.STROKE);
        fill.setStrokeCap(Paint.Cap.ROUND);
        tip.setColor(Color.WHITE);
        tipGlow.setStyle(Paint.Style.FILL);
        tick.setColor(GaugeView.color(ctx, R.color.text_dim));
        tick.setStrokeCap(Paint.Cap.ROUND);
        num.setColor(GaugeView.color(ctx, R.color.text_dim));
        num.setTextAlign(Paint.Align.CENTER);
        num.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
    }

    /** Full scale and label step in the displayed unit (160/40 for km/h, 100/20 for mph). */
    public void setRange(float max, float step) {
        if (max == this.max && step == this.step) return;
        this.max = max;
        this.step = step;
        placeTicks();
        invalidate();
    }

    /** Without ticks only the plain arc is drawn. */
    void setTicks(boolean on) {
        ticks = on;
        invalidate();
    }

    /** One colour all the way, for a value where more is better. */
    void setPlain() { plain = true; }

    private void placeTicks() {
        if (getWidth() == 0) return;
        float d = getResources().getDisplayMetrics().density;
        int n = Math.round(max / step) + 1;
        tickLines = new float[n * 4];
        numAt = new float[n * 2];
        numText = new String[n];
        for (int i = 0; i < n; i++) {
            double a = Math.toRadians(START + SWEEP * i * step / max);
            float cos = (float) Math.cos(a), sin = (float) Math.sin(a);
            float r1 = r - stroke / 2f - 6 * d, r2 = r1 - 8 * d, rl = r2 - 14 * d;
            tickLines[i * 4] = cx + r1 * cos;
            tickLines[i * 4 + 1] = cy + r1 * sin;
            tickLines[i * 4 + 2] = cx + r2 * cos;
            tickLines[i * 4 + 3] = cy + r2 * sin;
            numAt[i * 2] = cx + rl * cos;
            numAt[i * 2 + 1] = cy + rl * sin + 4 * d;
            numText[i] = Integer.toString(Math.round(i * step));
        }
    }

    /** A wider arc (up to about 270 degrees) makes a round gauge for narrow places. */
    public void setSweep(float degrees) {
        SWEEP = degrees;
        START = 270f - degrees / 2f;
        if (getWidth() > 0) onSizeChanged(getWidth(), getHeight(), getWidth(), getHeight());
        invalidate();
    }

    /** Speed in the displayed unit; NaN empties the arc. */
    public void setValue(double v) {
        float t = Double.isNaN(v) ? Float.NaN : (float) Math.max(0, Math.min(v, max));
        if (t == target || (Float.isNaN(t) && Float.isNaN(target))) return;
        target = t;
        postInvalidateOnAnimation();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        float d = getResources().getDisplayMetrics().density;
        stroke = 14 * d;
        // A circle much wider than the view, so only its gentle top shows: the horizon.
        float half = SWEEP / 2f * (float) Math.PI / 180f;
        // Over 180 degrees the widest point is the full circle, not the arc's ends.
        r = (w / 2f - stroke - 8 * d) / (half > Math.PI / 2 ? 1f : (float) Math.sin(half));
        cx = w / 2f;
        cy = stroke + 10 * d + r;
        // The arc's lowest ends sit at cy - r*cos(half); keep them inside the view.
        float endsY = cy - r * (float) Math.cos(half);
        if (endsY > h - 18 * d) {
            r = (h - stroke - 28 * d) / (1 - (float) Math.cos(half));
            cy = stroke + 10 * d + r;
        }
        oval.set(cx - r, cy - r, cx + r, cy + r);
        track.setStrokeWidth(stroke);
        fill.setStrokeWidth(stroke);
        tick.setStrokeWidth(2 * d);
        num.setTextSize(16 * d);

        // Colour along the arc: teal for the first half, amber by ~80 %, red at the end.
        // Built from 0 and rotated to the arc's start (a little early, so the round start cap is teal),
        // which also works for wide arcs that cross 3 o'clock.
        float lead = 12f, k = SWEEP / 360f, o = lead / 360f;
        SweepGradient g = new SweepGradient(cx, cy,
                plain ? new int[]{accent, accent, accent, accent, accent} : new int[]{accent, accent, amber, red, red},
                new float[]{0f, o + k * 0.55f, o + k * 0.8f, o + k, 1f});
        android.graphics.Matrix m = new android.graphics.Matrix();
        m.setRotate(START - lead, cx, cy);
        g.setLocalMatrix(m);
        fill.setShader(g);
        placeTicks();
    }

    @Override
    protected void onDraw(Canvas c) {
        c.drawArc(oval, START, SWEEP, false, track);

        if (ticks) {
            c.drawLines(tickLines, tick);
            for (int i = 0; i < numText.length; i++) c.drawText(numText[i], numAt[i * 2], numAt[i * 2 + 1], num);
        }

        // Ease the fill toward the target.
        float goal = Float.isNaN(target) ? 0 : target;
        float diff = goal - shown;
        if (Math.abs(diff) > max * 0.002f) {
            shown += diff * 0.25f;
            postInvalidateOnAnimation();
        } else {
            shown = goal;
        }
        if (shown <= 0.0001f || Float.isNaN(target)) return;
        float sweep = SWEEP * shown / max;
        c.drawArc(oval, START, sweep, false, fill);

        double a = Math.toRadians(START + sweep);
        float tx = cx + r * (float) Math.cos(a), ty = cy + r * (float) Math.sin(a);
        float frac = shown / max;
        int col = plain || frac < 0.55f ? accent : frac < 0.8f ? amber : red;
        tipGlow.setColor((col & 0x00FFFFFF) | 0x55000000);
        c.drawCircle(tx, ty, stroke * 0.95f, tipGlow);
        c.drawCircle(tx, ty, stroke * 0.38f, tip);
    }
}
