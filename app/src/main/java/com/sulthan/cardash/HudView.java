package com.sulthan.cardash;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.view.View;

import java.util.Date;
import java.util.Locale;

/**
 * Everything on the windshield screen except the turn arrow: speed dial, clock, compass and up to four small readings.
 * Laid out on a 600 unit high canvas. While a route runs the top left belongs to the turn, otherwise to the clock,
 * and the dial grows.
 */
final class HudView extends View {
    static final int GREEN = 0xFF4DFF6E;
    private static final int WHITE = 0xFFFFFFFF, SOFT = 0xFFD0D0D0, TRACK = 0xFF2E3A31;
    static final int CLOCK_ICON = 0;
    /** The arrow's square on the 600 unit canvas. */
    static final int ARROW_X = 32, ARROW_Y = 28, ARROW_SIZE = 190;

    /** One small reading: an icon (a drawable, or CLOCK_ICON) and its text. */
    static final class Reading {
        final int icon;
        final String text;

        Reading(int icon, String text) { this.icon = icon; this.text = text; }
    }

    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arc = new RectF();

    /** In the driver's unit; NaN = unknown. */
    double speed = Double.NaN, scale = 160;
    String unit = "";
    boolean route;
    String distance = "", road = "";
    float heading = Float.NaN;
    Reading[] readings = {};

    HudView(Context ctx) {
        super(ctx);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        line.setStyle(Paint.Style.STROKE);
    }

    @Override
    protected void onDraw(Canvas c) {
        float s = getHeight() / 600f, w = getWidth() / s;
        c.scale(s, s);
        Date now = new Date();
        String time = DateFormat.format(DateFormat.is24HourFormat(getContext()) ? "HH:mm" : "h:mm", now).toString();
        String date = DateFormat.format(DateFormat.is24HourFormat(getContext()) ? "EEE d MMM" : "a  EEE d MMM", now).toString();
        if (route) {
            write(c, distance, ARROW_X + ARROW_SIZE + 24, 158, 104, GREEN, Paint.Align.LEFT);
            text.setTextSize(50);
            write(c, TextUtils.ellipsize(road, text, w - 470, TextUtils.TruncateAt.END).toString(), 40, 288, 50, WHITE, Paint.Align.LEFT);
            write(c, time, w - 40, 82, 68, WHITE, Paint.Align.RIGHT);
            write(c, date, w - 40, 132, 40, SOFT, Paint.Align.RIGHT);
            dial(c, w - 225, 385, 190);
        } else {
            write(c, time, 40, 150, 136, WHITE, Paint.Align.LEFT);
            write(c, date, 44, 220, 56, SOFT, Paint.Align.LEFT);
            dial(c, w - 285, 310, 258);
        }
        for (int i = 0; i < readings.length && i < 4; i++) reading(c, readings[i], 40 + i % 2 * 226, i < 2 ? 420 : 520);
        // Beside the dial with a route, above the readings without.
        if (!Float.isNaN(heading)) compass(c, route ? 534 : 88, route ? 395 : 310);
    }

    private void dial(Canvas c, float x, float y, float r) {
        float thick = r * 0.13f;
        arc.set(x - r + thick / 2, y - r + thick / 2, x + r - thick / 2, y + r - thick / 2);
        line.setStrokeWidth(thick);
        line.setStrokeCap(Paint.Cap.BUTT);
        // Separate blocks, so how full it is reads at a glance.
        final int blocks = 27;
        double full = Double.isNaN(speed) ? 0 : speed / scale * blocks;
        for (int i = 0; i < blocks; i++) {
            line.setColor(i + 0.5 < full ? GREEN : TRACK);
            c.drawArc(arc, 135 + i * 10 + 1, 8, false, line);
        }
        String v = Double.isNaN(speed) ? "--" : String.format(Locale.US, "%.0f", speed);
        write(c, v, x, y + r * 0.33f, r * 0.94f, WHITE, Paint.Align.CENTER);
        write(c, unit, x, y + r * 0.8f, r * 0.26f, GREEN, Paint.Align.CENTER);
    }

    private void reading(Canvas c, Reading r, float x, float y) {
        if (r.icon == CLOCK_ICON) {
            line.setStrokeWidth(5);
            line.setStrokeCap(Paint.Cap.ROUND);
            line.setColor(GREEN);
            c.drawCircle(x + 24, y, 19, line);
            c.drawLine(x + 24, y, x + 24, y - 11, line);
            c.drawLine(x + 24, y, x + 32, y + 5, line);
        } else {
            Drawable d = getContext().getDrawable(r.icon).mutate();
            d.setTint(GREEN);
            d.setBounds((int) x, (int) y - 24, (int) x + 48, (int) y + 24);
            d.draw(c);
        }
        write(c, r.text, x + 58, y + 16, 44, WHITE, Paint.Align.LEFT);
    }

    /** The direction of travel in letters, with a mark on the ring where north is. */
    private void compass(Canvas c, float x, float y) {
        final String[] names = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
        line.setStrokeWidth(5);
        line.setColor(SOFT);
        c.drawCircle(x, y, 44, line);
        write(c, names[Math.round(((heading % 360) + 360) % 360 / 45) % 8], x, y + 14, 40, WHITE, Paint.Align.CENTER);
        c.save();
        c.rotate(-heading, x, y);
        line.setStrokeWidth(12);
        line.setStrokeCap(Paint.Cap.BUTT);
        line.setColor(GREEN);
        c.drawLine(x, y - 54, x, y - 36, line);
        c.restore();
    }

    private void write(Canvas c, String s, float x, float y, float size, int color, Paint.Align align) {
        text.setTextSize(size);
        text.setColor(color);
        text.setTextAlign(align);
        c.drawText(s, x, y, text);
    }
}
