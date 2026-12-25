package com.sulthan.cardash;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.TypedArray;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** One button on the Controls panel: an icon, its name, and what it is set to now. */
public class ControlTile extends LinearLayout {
    static final int OFF = 0, ON = 1, ACTIVE = 2;

    private final ImageView icon;
    private final TextView status;
    private final int[] tints;

    public ControlTile(Context ctx, AttributeSet attrs) {
        super(ctx, attrs);
        TypedArray a = ctx.obtainStyledAttributes(attrs, R.styleable.ControlTile);
        String title = a.getString(R.styleable.ControlTile_title);
        int iconId = a.getResourceId(R.styleable.ControlTile_tileIcon, 0);
        a.recycle();
        tints = new int[]{GaugeView.color(ctx, R.color.text_dim), GaugeView.color(ctx, R.color.text),
                GaugeView.color(ctx, R.color.accent)};
        float d = getResources().getDisplayMetrics().density;
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER);
        int pad = Math.round(10 * d);
        setPadding(pad, pad, pad, pad);

        icon = new ImageView(ctx);
        icon.setImageResource(iconId);
        addView(icon, new LayoutParams(Math.round(36 * d), Math.round(36 * d)));

        TextView name = text(ctx, 17, tints[ON]);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        name.setText(title);
        LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        lp.topMargin = Math.round(14 * d);
        addView(name, lp);

        status = text(ctx, 14, tints[OFF]);
        addView(status, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        set(ON, "");
    }

    private static TextView text(Context ctx, int sp, int color) {
        TextView t = new TextView(ctx);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setMaxLines(1);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    void set(int level, String text) {
        icon.setImageTintList(ColorStateList.valueOf(tints[level]));
        if (!text.contentEquals(status.getText())) status.setText(text);
        status.setVisibility(text.isEmpty() ? GONE : VISIBLE);
    }

    void setIcon(int res) { icon.setImageResource(res); }
}
