package com.sulthan.cardash;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

import com.andrerinas.openheadunit.host.NextTurn;

import java.util.Locale;

/** Draws the next turn as one thick arrow, simple enough to read in the windshield or at a glance. */
public final class TurnView extends View {
    private static final int COLOR = 0xFF5CFFE6;

    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private NextTurn.Kind kind = NextTurn.Kind.UNKNOWN;
    private boolean left;
    private int exit;

    TurnView(Context ctx) { this(ctx, null); }

    public TurnView(Context ctx, AttributeSet attrs) {
        super(ctx, attrs);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeJoin(Paint.Join.ROUND);
        line.setColor(COLOR);
        fill.setColor(COLOR);
        fill.setTextAlign(Paint.Align.CENTER);
        fill.setFakeBoldText(true);
    }

    void setColor(int color) {
        if (line.getColor() == color) return;
        line.setColor(color);
        fill.setColor(color);
        invalidate();
    }

    /** Whether the phone has said anything about the next turn worth showing. */
    static boolean known(NextTurn t) {
        return t != null && (t.kind != NextTurn.Kind.UNKNOWN || t.meters >= 0 || !t.road.isEmpty());
    }

    /** Rounded like a road sign: tens of metres (or feet) nearby, one decimal further away. */
    static String distance(int m, boolean mph) {
        if (m < 5) return ""; // unknown, or there already ("0 m" when a route starts)
        if (mph) {
            double miles = m / 1609.344;
            return miles < 0.1 ? Math.round(m * 3.28084 / 10) * 10 + " ft" : String.format(Locale.US, "%.1f mi", miles);
        }
        return m < 995 ? Math.round(m / 10.0) * 10 + " m" : String.format(Locale.US, "%.1f km", m / 1000.0);
    }

    void set(NextTurn t) {
        if (t.kind == kind && t.left == left && t.exit == exit) return;
        kind = t.kind;
        left = t.left;
        exit = t.exit;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        // Everything is laid out on a 100 x 100 square, for a right turn; a left one is its mirror image.
        float s = Math.min(getWidth(), getHeight()) / 100f;
        c.translate((getWidth() - 100 * s) / 2, (getHeight() - 100 * s) / 2);
        c.scale(s, s);
        line.setStrokeWidth(13);
        switch (kind) {
            case ROUNDABOUT:
                c.drawLine(50, 98, 50, 80, line);
                c.drawCircle(50, 46, 34, line);
                if (exit > 0) label(c, String.valueOf(exit), 50, 46, 46);
                return;
            case DESTINATION:
                path.reset();
                path.moveTo(50, 96);
                path.lineTo(24, 50);
                path.lineTo(76, 50);
                path.close();
                c.drawPath(path, fill);
                line.setStrokeWidth(18);
                c.drawCircle(50, 36, 20, line);
                return;
            case FERRY:
                label(c, "FERRY", 50, 50, 30);
                return;
            case UNKNOWN:
                return;
            default:
        }
        if (left) c.scale(-1, 1, 50, 50);
        path.reset();
        switch (kind) {
            case KEEP: arrow(c, 40, 96, 40, 62, 30); break;
            case SLIGHT: arrow(c, 36, 96, 36, 62, 45); break;
            case TURN: arrow(c, 28, 96, 28, 40, 90); break;
            case SHARP: arrow(c, 24, 96, 24, 14, 135); break;
            case U_TURN:
                path.moveTo(26, 96);
                path.lineTo(26, 36);
                path.arcTo(new android.graphics.RectF(26, 12, 70, 56), 180, 180);
                path.lineTo(70, 62);
                c.drawPath(path, line);
                head(c, 70, 62, 180);
                break;
            case MERGE:
                c.drawLine(24, 96, 50, 68, line);
                c.drawLine(76, 96, 50, 68, line);
                arrow(c, 50, 72, 50, 60, 0);
                break;
            default: arrow(c, 50, 96, 50, 60, 0); // straight on
        }
    }

    /** A stem up to the bend, then an arm turned by [deg] clockwise from straight ahead. */
    private void arrow(Canvas c, float x0, float y0, float x1, float y1, float deg) {
        double a = Math.toRadians(deg);
        float arm = deg > 90 ? 58 : 32; // a sharp turn comes back beside its own stem
        float x2 = x1 + (float) Math.sin(a) * arm, y2 = y1 - (float) Math.cos(a) * arm;
        path.moveTo(x0, y0);
        path.lineTo(x1, y1);
        path.lineTo(x2, y2);
        c.drawPath(path, line);
        head(c, x2, y2, deg);
    }

    private void head(Canvas c, float x, float y, float deg) {
        c.save();
        c.translate(x, y);
        c.rotate(deg);
        path.reset();
        path.moveTo(0, -26);
        path.lineTo(23, 4);
        path.lineTo(-23, 4);
        path.close();
        c.drawPath(path, fill);
        c.restore();
    }

    private void label(Canvas c, String text, float x, float y, float size) {
        fill.setTextSize(size);
        c.drawText(text, x, y - (fill.ascent() + fill.descent()) / 2, fill);
    }
}
