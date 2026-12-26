package com.iyal.tv.launcher;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * Unified 60fps Choreographer layout-expansion controller for horizontal Fire TV card rows
 * (reused identically by both the "Your apps & channels" strip and the "My Apps / Get More Apps" row).
 *
 * Measured verbatim from live Fire TV Stick 4K Max (AFTKA, 1920x1080 @ 320dpi, ftv_motion_ref.mp4)
 * and matching Amazon's jarvisRowStyle$1/$2/$3 layout contract:
 *  - Unfocused card:   168.0 x 94.5 dp (exact 16:9), gap = 4.0 dp (pitch = 172.0 dp)
 *  - Focused bevel:    5.0 dp constant stroke width on all 4 sides (zero stretching)
 *  - Focused inner:    224.0 x 126.0 dp (exact 16:9, scale = 1.3333x)
 *  - Focused outer:    234.0 x 136.0 dp (outer bevel left anchors at 50.0 dp, inner at 55.0 dp)
 *  - Expand & shrink:  symmetric 250ms ANDROID_DECELERATE (0, 0, 0.4, 1) so outgoing + incoming
 *                      fractions always sum to 1.0 -> rigid neighbor glide with exact 4.0 dp gap
 *                      on every single frame, zero overlap, zero requestLayout() thrash.
 *  - Static bevel:     zero endless 60fps idle shimmer loop (0 idle CPU/GPU frames on low-RAM sticks).
 */
final class HomeExpandingStrip {
    static final float BEVEL_DP = 5.0f;
    static final float FOCUS_INNER_RATIO = 224f / 168f;
    static final float ANCHOR_SHIFT_DP = 2.0f; // 52dp rest start -> 50dp focused outer bevel left
    private static final long ANIM_MS = 250L;

    static final class Item {
        final View outer;
        final View surface;
        final View bevelView;
        final LiveBevelDrawable bevel;

        float startP;
        float currentP;
        float targetP;
        long animStartMs;

        Item(View outer, View surface, View bevelView, LiveBevelDrawable bevel) {
            this.outer = outer;
            this.surface = surface;
            this.bevelView = bevelView;
            this.bevel = bevel;
        }
    }

    private final HomeTheme theme;
    private final List<Item> items = new ArrayList<>();
    private final Choreographer choreographer = Choreographer.getInstance();
    private final SharedBevelCache sharedBevel = new SharedBevelCache();

    private int tileW;
    private int tileH;
    private int gapPx;
    private float bevelPx;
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
        this.bevelPx = theme.dp(BEVEL_DP);
    }

    void configure(int tileW, int tileH, int gapPx) {
        this.tileW = Math.max(1, tileW);
        this.tileH = Math.max(1, tileH);
        this.gapPx = gapPx;
        this.bevelPx = theme.dp(BEVEL_DP);
        this.innerW = Math.round(this.tileW * FOCUS_INNER_RATIO);
        this.innerH = Math.round(this.tileH * FOCUS_INNER_RATIO);
        this.outerW = this.innerW + this.bevelPx * 2f;
        this.outerH = this.innerH + this.bevelPx * 2f;
        this.expandW = this.outerW - this.tileW;
    }

    int tileW() { return tileW; }
    int tileH() { return tileH; }
    int gapPx() { return gapPx; }
    int outerW() { return Math.round(outerW); }
    int outerH() { return Math.round(outerH); }
    float expandW() { return expandW; }
    float bevelPx() { return bevelPx; }

    int baseLeft(int index) {
        return Math.max(0, index) * (tileW + gapPx);
    }

    int targetScrollForIndex(int index) {
        if (index < 0) return 0;
        return Math.max(0, baseLeft(index) + theme.dp(ANCHOR_SHIFT_DP));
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

    void add(View outer, View surface, View bevelView, LiveBevelDrawable bevel) {
        items.add(new Item(outer, surface, bevelView, bevel));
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
        float cumulativeExpand = 0f;
        float baseInnerScaleX = innerW / (float) tileW;
        float baseInnerScaleY = innerH / (float) tileH;
        float expandH = outerH - tileH;
        float zMax = 22f * theme.d;
        float eMax = 14f * theme.d;

        for (int i = 0; i < items.size(); i++) {
            Item it = items.get(i);
            float p = it.currentP;
            float dw = expandW * p;
            float liveW = tileW + dw;
            float liveH = tileH + expandH * p;
            float bInset = bevelPx * p;

            // Rigid gap-preserving layout shift: adjacent cards always stay EXACTLY 4.0dp apart!
            it.outer.setTranslationX(cumulativeExpand);
            it.outer.setTranslationZ(p > 0.005f ? zMax * p : 0f);
            it.outer.setElevation(p > 0.005f ? eMax * p : 0f);

            // Inner 16:9 artwork scales smoothly inside the live bevel box with zero distortion.
            float sx = 1f + (baseInnerScaleX - 1f) * p;
            float sy = 1f + (baseInnerScaleY - 1f) * p;
            it.surface.setPivotX(0f);
            it.surface.setPivotY(tileH * 0.5f);
            it.surface.setTranslationX(bInset);
            it.surface.setScaleX(sx);
            it.surface.setScaleY(sy);

            // Crisp asymmetric bevel crossfade matching live Fire TV (ftv_motion_ref.mp4 f020):
            // incoming card lights up quickly; outgoing card releases its bevel cleanly mid-shrink
            // so two adjacent tiles never appear double-framed during a glide.
            float bevelAlpha = it.targetP > 0.5f
                    ? HomeTheme.clamp01(p * 2.4f)
                    : HomeTheme.clamp01((p - 0.35f) / 0.65f);
            it.bevel.setLiveSize(liveW, liveH, bevelAlpha);
            it.bevelView.setAlpha(bevelAlpha > 0.005f ? 1f : 0f);

            cumulativeExpand += dw;
        }
    }

    private static final class SharedBevelCache {
        Bitmap bmp;
        int w;
        int h;
        int cornerPx;
        float sidePad;
        float radius;
        float stroke;
    }

    LiveBevelDrawable createBevelDrawable(float radius, float stroke, float sidePad) {
        return new LiveBevelDrawable(sharedBevel, radius, stroke, sidePad);
    }

    /**
     * Ultra-fast 8-slice cached metallic bevel + outer shadow frame.
     * Pre-renders the clipOutPath + 3 shadow rings + SweepGradient ONCE into a single shared Bitmap
     * per row, then blits 1 quad (settled) or 8 non-overlapping border quads (mid-expand) with
     * ZERO clipOutPath, ZERO Path, ZERO Shader churn, and constant 5.0dp stroke thickness.
     */
    static final class LiveBevelDrawable extends Drawable {
        private final SharedBevelCache cache;
        private final float radius;
        private final float stroke;
        private final float drawStroke;
        private final float sidePad;
        private final Paint bmpPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final Rect srcR = new Rect();
        private final RectF dstR = new RectF();
        private float liveW = 0f;
        private float liveH = 0f;
        private float liveAlpha = 0f;
        private int baseAlpha = 255;

        LiveBevelDrawable(float radius, float stroke, float sidePad) {
            this(new SharedBevelCache(), radius, stroke, sidePad);
        }

        LiveBevelDrawable(SharedBevelCache cache, float radius, float stroke, float sidePad) {
            this.cache = cache;
            this.radius = radius;
            this.stroke = stroke;
            this.sidePad = sidePad;
            float overlap = Math.max(1.5f, stroke * 0.22f);
            this.drawStroke = stroke + overlap;
        }

        void setLiveSize(float w, float h, float alpha01) {
            boolean changed = Math.abs(w - liveW) > 0.2f
                    || Math.abs(h - liveH) > 0.2f
                    || Math.abs(alpha01 - liveAlpha) > 0.004f;
            this.liveW = w;
            this.liveH = h;
            this.liveAlpha = alpha01;
            if (changed) invalidateSelf();
        }

        private void ensureCache(int bw, int bh) {
            if (cache.bmp != null && !cache.bmp.isRecycled()
                    && cache.w == bw && cache.h == bh
                    && cache.stroke == stroke && cache.sidePad == sidePad) {
                return;
            }
            if (cache.bmp != null && !cache.bmp.isRecycled()) cache.bmp.recycle();
            Bitmap bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bmp);

            float left = sidePad;
            float top = sidePad;
            float right = bw - sidePad;
            float bottom = bh - sidePad;
            float half = stroke * 0.5f;
            float drawHalf = drawStroke * 0.5f;
            float dy = stroke * 0.35f;

            Paint sh1 = new Paint(Paint.ANTI_ALIAS_FLAG);
            sh1.setStyle(Paint.Style.STROKE);
            sh1.setStrokeWidth(stroke * 1.45f);
            sh1.setColor(0x2A000000);
            Paint sh2 = new Paint(Paint.ANTI_ALIAS_FLAG);
            sh2.setStyle(Paint.Style.STROKE);
            sh2.setStrokeWidth(stroke * 2.1f);
            sh2.setColor(0x18000000);
            Paint sh3 = new Paint(Paint.ANTI_ALIAS_FLAG);
            sh3.setStyle(Paint.Style.STROKE);
            sh3.setStrokeWidth(stroke * 2.8f);
            sh3.setColor(0x0B000000);

            Path innerCut = new Path();
            float innerR = Math.max(1f, radius - stroke * 0.7f);
            innerCut.addRoundRect(
                    left + stroke * 0.9f, top + stroke * 0.9f,
                    right - stroke * 0.9f, bottom - stroke * 0.9f,
                    innerR, innerR, Path.Direction.CW);
            int sc = c.save();
            c.clipOutPath(innerCut);
            c.drawRoundRect(new RectF(left + half, top + half + dy * 2.2f, right - half, bottom - half + dy * 2.2f),
                    radius + stroke * 0.5f, radius + stroke * 0.5f, sh3);
            c.drawRoundRect(new RectF(left + half, top + half + dy * 1.6f, right - half, bottom - half + dy * 1.6f),
                    radius + stroke * 0.35f, radius + stroke * 0.35f, sh2);
            c.drawRoundRect(new RectF(left + half, top + half + dy, right - half, bottom - half + dy),
                    radius + stroke * 0.2f, radius + stroke * 0.2f, sh1);
            c.restoreToCount(sc);

            Paint bevel = new Paint(Paint.ANTI_ALIAS_FLAG);
            bevel.setStyle(Paint.Style.STROKE);
            bevel.setStrokeWidth(drawStroke);
            bevel.setShader(new SweepGradient(
                    bw * 0.5f, bh * 0.5f,
                    new int[]{
                            HomeTheme.BORDER_END, HomeTheme.BORDER_START, 0xFFE3D5BE, HomeTheme.BORDER_START,
                            HomeTheme.BORDER_END, HomeTheme.BORDER_START, 0xFFEBDDC7, 0xFF8A8378, HomeTheme.BORDER_END
                    },
                    new float[]{0f, 0.12f, 0.26f, 0.40f, 0.50f, 0.62f, 0.78f, 0.89f, 1f}));
            c.drawRoundRect(new RectF(left + drawHalf, top + drawHalf, right - drawHalf, bottom - drawHalf),
                    radius, radius, bevel);

            cache.bmp = bmp;
            cache.w = bw;
            cache.h = bh;
            cache.cornerPx = (int) Math.ceil(sidePad + drawStroke + radius + 1f);
            cache.sidePad = sidePad;
            cache.radius = radius;
            cache.stroke = stroke;
        }

        private void blit(Canvas canvas, int sl, int st, int sr, int sb, float dl, float dt, float dr, float db) {
            if (sr <= sl || sb <= st || dr <= dl || db <= dt) return;
            srcR.set(sl, st, sr, sb);
            dstR.set(dl, dt, dr, db);
            canvas.drawBitmap(cache.bmp, srcR, dstR, bmpPaint);
        }

        @Override
        public void draw(Canvas canvas) {
            float a = liveAlpha * (baseAlpha / 255f);
            if (a <= 0.01f || liveW <= stroke * 2f || liveH <= stroke * 2f) return;
            Rect b = getBounds();
            int bw = b.width();
            int bh = b.height();
            if (bw <= 0 || bh <= 0) return;

            ensureCache(bw, bh);
            bmpPaint.setAlpha(Math.min(255, Math.round(a * 255f)));

            float dl = b.left;
            float cy = b.exactCenterY();
            float dt = cy - (liveH + sidePad * 2f) * 0.5f;
            float dr = dl + liveW + sidePad * 2f;
            float db = dt + liveH + sidePad * 2f;

            // Settled focused card: 1 single textured GPU quad!
            if (Math.abs((dr - dl) - bw) < 1f && Math.abs((db - dt) - bh) < 1f) {
                dstR.set(dl, dt, dr, db);
                canvas.drawBitmap(cache.bmp, null, dstR, bmpPaint);
                return;
            }

            // Mid-expand: 8 border slices (skip empty interior), exact constant 5.0dp bevel thickness!
            int cp = Math.min(cache.cornerPx, Math.min(bw / 2, bh / 2));
            float dcp = Math.min(cp, Math.min((dr - dl) * 0.5f, (db - dt) * 0.5f));
            // Corners
            blit(canvas, 0, 0, cp, cp, dl, dt, dl + dcp, dt + dcp);
            blit(canvas, bw - cp, 0, bw, cp, dr - dcp, dt, dr, dt + dcp);
            blit(canvas, 0, bh - cp, cp, bh, dl, db - dcp, dl + dcp, db);
            blit(canvas, bw - cp, bh - cp, bw, bh, dr - dcp, db - dcp, dr, db);
            // Edges
            blit(canvas, cp, 0, bw - cp, cp, dl + dcp, dt, dr - dcp, dt + dcp);
            blit(canvas, cp, bh - cp, bw - cp, bh, dl + dcp, db - dcp, dr - dcp, db);
            blit(canvas, 0, cp, cp, bh - cp, dl, dt + dcp, dl + dcp, db - dcp);
            blit(canvas, bw - cp, cp, bw, bh - cp, dr - dcp, dt + dcp, dr, db - dcp);
        }

        @Override public void setAlpha(int alpha) {
            baseAlpha = alpha;
            invalidateSelf();
        }
        @Override public void setColorFilter(ColorFilter cf) {
            bmpPaint.setColorFilter(cf);
        }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
