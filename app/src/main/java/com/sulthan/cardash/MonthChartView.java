package com.sulthan.cardash;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

/** Two rows of bars over the same months: distance above, fuel spending below, each with its own scale. */
final class MonthChartView extends View {
    private final String[] months;
    private final double[][] values;
    private final String[][] labels;
    private final String[] titles;
    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG), base = new Paint();
    private final Path path = new Path();
    private final RectF rect = new RectF();
    private final int ink, dim;
    private final float d;

    /** [values] and [labels] are [row][month], oldest month first. */
    MonthChartView(Context ctx, String[] titles, String[] months, double[][] values, String[][] labels) {
        super(ctx);
        this.titles = titles;
        this.months = months;
        this.values = values;
        this.labels = labels;
        d = getResources().getDisplayMetrics().density;
        ink = GaugeView.color(ctx, R.color.text);
        dim = GaugeView.color(ctx, R.color.text_dim);
        bar.setColor(GaugeView.color(ctx, R.color.accent));
        base.setColor(GaugeView.color(ctx, R.color.track));
        base.setStrokeWidth(d);
    }

    @Override
    protected void onDraw(Canvas c) {
        float foot = 26 * d, rowH = (getHeight() - foot) / values.length, col = getWidth() / (float) months.length;
        for (int r = 0; r < values.length; r++) {
            float top = r * rowH, bottom = top + rowH - 6 * d;
            text.setTextAlign(Paint.Align.LEFT);
            text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            text.setTextSize(17 * d);
            text.setColor(ink);
            c.drawText(titles[r], 0, top + 18 * d, text);
            c.drawLine(0, bottom, getWidth(), bottom, base);
            double max = 0;
            for (double v : values[r]) max = Math.max(max, v);
            float room = bottom - top - 48 * d; // under the title and the value on the tallest bar
            text.setTextAlign(Paint.Align.CENTER);
            text.setTextSize(16 * d);
            for (int m = 0; m < months.length; m++) {
                float cx = (m + 0.5f) * col, w = Math.min(44 * d, col * 0.5f);
                double v = values[r][m];
                float h = max > 0 && v > 0 ? Math.max(3 * d, (float) (v / max) * room) : 0;
                if (h > 0) {
                    rect.set(cx - w / 2, bottom - h, cx + w / 2, bottom);
                    float k = Math.min(4 * d, h);
                    path.reset();
                    path.addRoundRect(rect, new float[]{k, k, k, k, 0, 0, 0, 0}, Path.Direction.CW);
                    c.drawPath(path, bar);
                }
                text.setColor(v > 0 ? ink : dim);
                c.drawText(labels[r][m], cx, bottom - h - 6 * d, text);
            }
        }
        text.setColor(dim);
        for (int m = 0; m < months.length; m++) c.drawText(months[m], (m + 0.5f) * col, getHeight() - 6 * d, text);
    }
}
