package com.iyal.tv.launcher;

import android.os.SystemClock;
import android.view.Choreographer;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/** Layout-driven 250 ms card expansion shared by every app strip and its actions. */
final class HomeExpandingStrip {
    private static final float VERTICAL_PAD_DP = 5f;
    static final float FOCUS_INNER_RATIO = 224f / 168f;
    static final float ANCHOR_SHIFT_DP = 2.0f;
    static final float FOCUS_GAP_DP = 6.0f; // Tighten gaps touching the focused/transitioning card
    private static final long ANIM_MS = 250L;

    static final class Item {
        final View outer;
        final View surface;
        float startP;
        float currentP;
        float targetP;
        long animStartMs;

        Item(View outer, View surface) {
            this.outer = outer;
            this.surface = surface;
        }
    }

    private final HomeTheme theme;
    private final List<Item> items = new ArrayList<>();
    private final Choreographer choreographer = Choreographer.getInstance();

    private int tileW;
    private int tileH;
    private int gapPx;
    private float innerW;
    private float innerH;
    private float outerW;
    private float outerH;
    private float expandW;
    private int activeIndex = -1;
    private boolean running = false;

    private final Choreographer.FrameCallback frameTick = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameTimeNanos) {
            if (!running) return;
            long now = SystemClock.uptimeMillis();
            boolean anyAnimating = false;

            for (int i = 0; i < items.size(); i++) {
                Item it = items.get(i);
                if (it.currentP != it.targetP) {
                    float raw = (now - it.animStartMs) / (float) ANIM_MS;
                    if (raw >= 1f) {
                        it.currentP = it.targetP;
                    } else {
                        float t = Math.max(0f, raw);
                        float eased = HomeTheme.ANDROID_DECELERATE.getInterpolation(t);
                        it.currentP = it.startP + (it.targetP - it.startP) * eased;
                        anyAnimating = true;
                    }
                }
            }

            applyGeometry();
            // Stop Choreographer immediately once settled (0% idle CPU/GPU for low-RAM TV sticks).
            if (anyAnimating) {
                choreographer.postFrameCallback(this);
            } else {
                running = false;
            }
        }
    };

    HomeExpandingStrip(HomeTheme theme) {
        this.theme = theme;
        this.gapPx = theme.dp(HomeTheme.GRID_GAP_DP);
    }

    void configure(int tileW, int tileH, int gapPx) {
        this.tileW = Math.max(1, tileW);
        this.tileH = Math.max(1, tileH);
        this.gapPx = gapPx;
        this.innerW = Math.round(this.tileW * FOCUS_INNER_RATIO);
        this.innerH = Math.round(this.tileH * FOCUS_INNER_RATIO);
        this.outerW = this.innerW;
        this.outerH = this.innerH + theme.dp(VERTICAL_PAD_DP * 2);
        this.expandW = this.outerW - this.tileW;
    }

    int tileW() { return tileW; }
    int tileH() { return tileH; }
    int gapPx() { return gapPx; }
    int outerW() { return Math.round(outerW); }
    int outerH() { return Math.round(outerH); }
    float expandW() { return expandW; }

    int baseLeft(int index) {
        return Math.max(0, index) * (tileW + gapPx);
    }

    int targetScrollForIndex(int index) {
        if (index < 0) return 0;
        float pull = (index > 0) ? Math.max(0f, gapPx - theme.dp(FOCUS_GAP_DP)) : 0f;
        return Math.max(0, Math.round(baseLeft(index) - pull + theme.dp(ANCHOR_SHIFT_DP)));
    }

    int indexOf(View outer) {
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).outer == outer) return i;
        }
        return -1;
    }

    void clear() {
        stop();
        items.clear();
        activeIndex = -1;
    }

    void add(View outer, View surface) {
        items.add(new Item(outer, surface));
    }

    void setFocusedIndex(int index, boolean animate) {
        if (items.isEmpty()) return;
        int clamped = (index >= 0 && index < items.size()) ? index : -1;
        activeIndex = clamped;
        long now = SystemClock.uptimeMillis();

        for (int i = 0; i < items.size(); i++) {
            Item it = items.get(i);
            float next = (i == clamped) ? 1f : 0f;
            if (!animate) {
                it.startP = next;
                it.currentP = next;
                it.targetP = next;
                it.animStartMs = now;
            } else if (it.targetP != next) {
                it.startP = it.currentP;
                it.targetP = next;
                it.animStartMs = now;
            }
        }

        applyGeometry();
        if (animate) {
            ensureRunning();
        } else {
            stop();
        }
    }

    void clearFocus(boolean animate) {
        setFocusedIndex(-1, animate);
    }

    void stop() {
        if (running) {
            running = false;
            choreographer.removeFrameCallback(frameTick);
        }
    }

    int activeIndex() {
        return activeIndex;
    }

    private void ensureRunning() {
        if (!running) {
            running = true;
            choreographer.postFrameCallback(frameTick);
        }
    }

    private void applyGeometry() {
        float cumulative = 0f;
        float prevP = 0f;
        float pull = Math.max(0f, gapPx - theme.dp(FOCUS_GAP_DP));
        float baseInnerScaleX = innerW / (float) tileW;
        float baseInnerScaleY = innerH / (float) tileH;
        float zMax = 22f * theme.d;
        float eMax = 14f * theme.d;

        for (int i = 0; i < items.size(); i++) {
            Item it = items.get(i);
            float p = it.currentP;
            float dw = expandW * p;

            // Keep 20dp rest spacing between unfocused cards; tighten gaps touching the focused
            // card to 6dp (using clamp01(prevP + p) so the right half stays 100% rigid mid-glide).
            if (i > 0) {
                cumulative -= pull * HomeTheme.clamp01(prevP + p);
            }
            it.outer.setTranslationX(cumulative);
            it.outer.setTranslationZ(p > 0.005f ? zMax * p : 0f);
            it.outer.setElevation(p > 0.005f ? eMax * p : 0f);

            // 16:9 artwork scales smoothly with zero distortion.
            float sx = 1f + (baseInnerScaleX - 1f) * p;
            float sy = 1f + (baseInnerScaleY - 1f) * p;
            it.surface.setPivotX(0f);
            it.surface.setPivotY(tileH * 0.5f);
            it.surface.setScaleX(sx);
            it.surface.setScaleY(sy);

            cumulative += dw;
            prevP = p;
        }
    }
}
