package com.iyal.tv.launcher;

import android.app.Activity;
import android.graphics.Rect;
import android.view.KeyEvent;
import android.view.View;
import android.widget.ScrollView;

/** Keep the focused card and its bevel in the viewport without Android's extra focus jump. */
final class HomePaneScroll extends ScrollView implements HomeScrollEngine.Sink {
    private final HomeScrollEngine motion;
    private final int inset;
    private final Rect bounds = new Rect();

    HomePaneScroll(Activity activity, HomeTheme theme) {
        super(activity);
        motion = new HomeScrollEngine(theme, true, this);
        inset = theme.dp(14);
        setSmoothScrollingEnabled(false);
    }

    @Override public int getOffset() { return getScrollY(); }
    @Override public void setOffset(int offset) { scrollTo(0, offset); }
    @Override protected int computeScrollDeltaToGetChildRectOnScreen(Rect rect) { return 0; }

    boolean throttle(KeyEvent event) { return motion.shouldConsumeKey(event); }

    void resetScroll() { motion.snapTo(0); }

    @Override public void requestChildFocus(View child, View focused) {
        super.requestChildFocus(child, focused);
        if (focused == null) return;
        if (!focused.isLaidOut() || isLayoutRequested()) post(() -> reveal(focused));
        else reveal(focused);
    }

    private void reveal(View focused) {
        if (!focused.hasFocus() || !focused.isAttachedToWindow() || getChildCount() == 0) return;
        focused.getDrawingRect(bounds);
        offsetDescendantRectToMyCoords(focused, bounds);
        int max = Math.max(0, getChildAt(0).getHeight() + getPaddingTop() + getPaddingBottom() - getHeight());
        int target = Math.max(bounds.bottom + inset - getHeight(), Math.min(motion.target(), bounds.top - inset));
        target = Math.max(0, Math.min(max, target));
        if (motion.target() != target) motion.scrollTo(target, true);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (motion.shouldConsumeKey(event)) return true;
        if (event.getAction() == KeyEvent.ACTION_UP) motion.setContinuous(false);
        return super.dispatchKeyEvent(event);
    }

    @Override public boolean executeKeyEvent(KeyEvent event) {
        // Directional focus navigation belongs to the launcher, including at list boundaries.
        return false;
    }

    @Override protected void onDetachedFromWindow() {
        motion.cancel();
        super.onDetachedFromWindow();
    }
}
