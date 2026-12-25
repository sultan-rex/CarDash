package com.sulthan.cardash;

import android.content.Context;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;

/**
 * A minimal horizontal pager: a HorizontalScrollView whose single child row holds full-width
 * pages, and which snaps to a page when the finger lifts. Unlike ViewPager every page exists
 * from inflation, so findViewById works straight away.
 */
public class PagerView extends HorizontalScrollView {
    public interface OnPageChange {
        void onPage(int page);
        /** A drag has begun, so the pages next to this one are about to show. */
        void onDragStart();
    }

    private int page;
    private int flingDir;
    private OnPageChange listener;
    private boolean touching, dragging;

    private final GestureDetector detector = new GestureDetector(getContext(),
            new GestureDetector.SimpleOnGestureListener() {
                @Override
                public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                    if (Math.abs(vx) > 400 && Math.abs(vx) > Math.abs(vy)) flingDir = vx < 0 ? 1 : -1;
                    return false;
                }
            });

    public PagerView(Context ctx, AttributeSet attrs) {
        super(ctx, attrs);
        setHorizontalScrollBarEnabled(false);
        setOverScrollMode(OVER_SCROLL_NEVER);
    }

    public void setOnPageChange(OnPageChange l) { listener = l; }

    public int page() { return page; }

    /** True while a finger is down; background updates should wait. */
    public boolean isScrolling() { return touching; }

    /** Goes straight to a page with no animation (restoring after a theme change). */
    public void setPage(int p) {
        page = p;
        scrollTo(p * getWidth(), 0);
    }

    /**
     * Seen here rather than in onTouchEvent because a touch that starts on a button goes to the button first,
     * and the pager only hears of it once it becomes a drag.
     */
    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        int a = ev.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) {
            touching = true;
            dragging = false;
            flingDir = 0;
        }
        detector.onTouchEvent(ev);
        boolean handled = super.dispatchTouchEvent(ev);
        if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) touching = false;
        return handled;
    }

    @Override
    protected void onScrollChanged(int l, int t, int oldl, int oldt) {
        super.onScrollChanged(l, t, oldl, oldt);
        if (touching && !dragging) {
            dragging = true;
            if (listener != null) listener.onDragStart();
        }
    }

    private int pageCount() {
        return getChildCount() == 0 ? 0 : ((ViewGroup) getChildAt(0)).getChildCount();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int w = MeasureSpec.getSize(widthSpec);
        if (getChildCount() > 0 && w > 0) {
            ViewGroup row = (ViewGroup) getChildAt(0);
            for (int i = 0; i < row.getChildCount(); i++) {
                View p = row.getChildAt(i);
                if (p.getLayoutParams().width != w) p.getLayoutParams().width = w;
            }
        }
        super.onMeasure(widthSpec, heightSpec);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        scrollTo(page * w, 0);
    }

    /** The default fling would coast past a page; snapping decides instead. */
    @Override
    public void fling(int velocityX) { }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        boolean handled = super.onTouchEvent(ev);
        int a = ev.getActionMasked();
        if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            int w = Math.max(1, getWidth());
            int target = flingDir != 0 ? page + flingDir : Math.round(getScrollX() / (float) w);
            flingDir = 0;
            goTo(target);
        }
        return handled;
    }

    public void goTo(int target) {
        int last = Math.max(0, pageCount() - 1);
        target = Math.max(0, Math.min(last, target));
        smoothScrollTo(target * getWidth(), 0);
        if (target != page) {
            page = target;
            if (listener != null) listener.onPage(page);
        }
    }
}
