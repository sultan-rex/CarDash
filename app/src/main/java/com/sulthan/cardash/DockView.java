package com.sulthan.cardash;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.widget.LinearLayout;

/** The bar along the bottom of every page. */
public class DockView extends LinearLayout {
    interface OnPick { void onPick(int item); }

    static final int HOME = 0, GAUGES = 1, FUEL = 2, DRIVES = 3, HUD = 4, CONTROLS = 5;

    public DockView(Context ctx, AttributeSet attrs) {
        super(ctx, attrs);
        setOrientation(HORIZONTAL);
        setBackgroundResource(R.drawable.dock_bg);
        int pad = Math.round(8 * getResources().getDisplayMetrics().density);
        setPadding(pad, pad, pad, pad);
        inflate(ctx, R.layout.dock, this);
    }

    void setOnPick(OnPick l) {
        for (int i = 0; i < getChildCount(); i++) {
            final int item = i;
            getChildAt(i).setOnClickListener(v -> l.onPick(item));
        }
    }

    /** Highlights the page on screen. */
    void select(int item) {
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            if (v.isSelected() != (i == item)) v.setSelected(i == item);
        }
    }
}
