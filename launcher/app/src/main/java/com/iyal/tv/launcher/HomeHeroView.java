package com.iyal.tv.launcher;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

/**
 * Full-screen seamless cinema hero backdrop, directional title slide, clock/date,
 * and smooth sliding 5-dot morphing carousel indicator.
 */
final class HomeHeroView {
    private final HomeTheme theme;
    private final FrameLayout root;
    private final TextClock clock;
    private final TextClock date;
    private final HomeTheme.SeamlessHeroDrawable backdrop;
    private ValueAnimator tint;
    private int pendingColor;
    private final Runnable startTint = this::animateTint;
    private int currentColor = 0xFF343B47;
    private final TextView title;
    private final CarouselIndicatorView indicator;
    private final int fadeEndY;

    private int lastAppIndex = -1;
    private int pendingAppIndex = -1;
    private int lastDotIndex = 1;
    private String lastSection = null;

    HomeHeroView(Activity activity, HomeTheme theme) {
        this.theme = theme;
        // End hero backdrop EXACTLY at navBar's top seam (DOCK_REST_Y_DP - 11 + 3 = 258dp)
        this.fadeEndY = theme.dp(HomeTheme.DOCK_REST_Y_DP - 8);
        int sidePad = theme.dp(HomeTheme.SIDE_PAD_DP);

        root = new FrameLayout(activity);
        root.setClipChildren(false);

        backdrop = new HomeTheme.SeamlessHeroDrawable(currentColor, HomeTheme.BG_BASE, fadeEndY, theme.noiseShader);
        root.setBackground(backdrop);


        LinearLayout clockBox = new LinearLayout(activity);
        clockBox.setOrientation(LinearLayout.HORIZONTAL);
        clockBox.setGravity(Gravity.BOTTOM);
        clockBox.setBaselineAligned(true);
        clock = new TextClock(activity);
        clock.setTextColor(0xEBFFFFFF);
        clock.setTextSize(21f);
        clock.setTypeface(theme.fontMedium);
        clock.setIncludeFontPadding(false);
        TextView sep = new TextView(activity);
        sep.setText("  ·  ");
        sep.setTextColor(0x66FFFFFF);
        sep.setTextSize(15f);
        sep.setTypeface(theme.fontRegular);
        sep.setIncludeFontPadding(false);
        date = new TextClock(activity) {
            @Override
            public void setText(CharSequence text, BufferType type) {
                super.setText(DateClock.formatTaLatnDate(
                        getContext(), java.util.Locale.getDefault(), text), type);
            }
        };
        date.setTextColor(0xA6FFFFFF);
        date.setTextSize(14.5f);
        date.setTypeface(theme.fontRegular);
        date.setIncludeFontPadding(false);
        applyClockFormats();
        clockBox.addView(clock);
        clockBox.addView(sep);
        clockBox.addView(date);
        FrameLayout.LayoutParams cLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.END);
        cLp.topMargin = theme.dp(32);
        cLp.setMarginEnd(sidePad);
        root.addView(clockBox, cLp);

        title = new TextView(activity);
        title.setTextColor(0xFFF5F5F7);
        title.setTextSize(34f);
        title.setTypeface(theme.fontBold);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        if (!HomeTheme.isBroadcomNexus()) {
            title.setShadowLayer(theme.dp(10), 0, theme.dp(2), 0x55000000);
        }
        FrameLayout.LayoutParams htLp = new FrameLayout.LayoutParams(
                theme.dp(580), ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START);
        htLp.setMarginStart(sidePad);
        htLp.topMargin = theme.dp(162);
        root.addView(title, htLp);

        indicator = new CarouselIndicatorView(activity, theme.d);
        FrameLayout.LayoutParams hdLp = new FrameLayout.LayoutParams(
                theme.dp(96), theme.dp(12), Gravity.TOP | Gravity.START);
        hdLp.setMarginStart(sidePad);
        hdLp.topMargin = theme.dp(HomeTheme.HERO_DOTS_Y_DP);
        root.addView(indicator, hdLp);
    }

    FrameLayout view() { return root; }
    boolean isVisibleEnoughForSwap() { return root.getAlpha() > 0.1f; }
    void deferApp(int index) { pendingAppIndex = index; }

    void flushPending(AppAdapter adapter) {
        if (pendingAppIndex >= 0 && pendingAppIndex != lastAppIndex) {
            int idx = pendingAppIndex;
            pendingAppIndex = -1;
            showApp(adapter, idx, 0, -1, false);
        }
    }

    boolean hasSection() { return lastSection != null; }
    int lastDotIndex() { return lastDotIndex; }
    void setFallbackTitle(int resId) { title.setText(resId); }

    void applyFloat(float clamped) {
        float heroAlpha = 1f - HomeTheme.clamp01(clamped / 0.55f);
        root.setAlpha(heroAlpha);
        root.setTranslationY(-clamped * theme.dp(28));
    }

    void showApp(AppAdapter adapter, int index, int dotCount, int activeDot, boolean animate) {
        if (index < 0 || index >= adapter.appCount()) return;
        if (index == lastAppIndex && lastSection == null && animate) return;
        String label = adapter.labelAt(index);
        int color = HomeTheme.brandColor(adapter.packageAt(index), adapter.ambientColorAt(index));
        float dir = (lastAppIndex < 0 || index >= lastAppIndex) ? 1f : -1f;
        lastAppIndex = index;
        lastSection = null;
        if (dotCount > 0 && activeDot >= 0) {
            lastDotIndex = activeDot;
            indicator.update(dotCount, activeDot, false, animate);
        } else if (dotCount > 0) {
            indicator.setCount(dotCount);
        }
        render(label, color, dir, animate, 16f, 20f, 260);
    }

    void showSection(String text, int color, int dotCount, int dotIndex, boolean animate) {
        if (text.equals(lastSection) && dotIndex == lastDotIndex && animate) return;
        float dir = (lastDotIndex < 0 || dotIndex >= lastDotIndex) ? 1f : -1f;
        lastSection = text;
        lastAppIndex = -1;
        lastDotIndex = dotIndex;
        indicator.update(dotCount, dotIndex, false, animate);
        render(text, color, dir, animate, 12f, 16f, 220);
    }

    private void applyClockFormats() {
        // Omit AM/PM (முற்பகல் / பிற்பகல்) for a calm, uncluttered TV clock; keep digits and date baseline-aligned.
        clock.setFormat12Hour(null);
        clock.setFormat24Hour(null);
        clock.setFormat12Hour("h:mm");
        clock.setFormat24Hour("HH:mm");
        date.setFormat12Hour(null);
        date.setFormat24Hour(null);
        date.setFormat12Hour("EEE, d MMM");
        date.setFormat24Hour("EEE, d MMM");
    }

    void syncLocale() {
        applyClockFormats();
    }

    void rebuildDots(int count, int active) {
        if (active >= 0) lastDotIndex = active;
        indicator.update(count, Math.max(0, lastDotIndex), false, false);
    }

    private void render(String text, int color, float dir, boolean animate,
                        float titleOutDp, float titleInDp, long titleInMs) {
        indicator.animate().cancel();
        indicator.setAlpha(1f);

        title.animate().cancel();
        if (animate) {
            if (HomeTheme.isBroadcomNexus()) {
                title.setText(text);
                title.setAlpha(1f);
                title.setTranslationX(0f);
            } else {
                title.animate().alpha(0f).translationX(-dir * theme.dp(titleOutDp)).setDuration(90).withEndAction(() -> {
                    title.setText(text);
                    title.setTranslationX(dir * theme.dp(titleInDp));
                    title.animate().alpha(1f).translationX(0f).setDuration(titleInMs).setInterpolator(HomeTheme.EASE).start();
                }).start();
            }
        } else {
            title.setText(text);
            title.setAlpha(1f);
            title.setTranslationX(0f);
        }

        // Use real time for focus settling. Animator start delays shrink at 0.5x
        // and can start repainting the backdrop while the user is still scrolling.
        root.removeCallbacks(startTint);
        if (tint != null) tint.cancel();
        pendingColor = color | 0xFF000000;
        if (currentColor == pendingColor) return;
        if (animate && root.isAttachedToWindow()) {
            root.postDelayed(startTint, 135L);
        } else {
            backdrop.setTintColor(currentColor = pendingColor);
        }
    }

    private void animateTint() {
        if (HomeTheme.isBroadcomNexus()) {
            backdrop.setTintColor(currentColor = pendingColor);
            return;
        }
        tint = ValueAnimator.ofArgb(currentColor, pendingColor);
        tint.setDuration(400);
        tint.setInterpolator(HomeTheme.EASE);
        tint.addUpdateListener(a -> {
            int next = (int) a.getAnimatedValue();
            if (next != currentColor) backdrop.setTintColor(currentColor = next);
        });
        tint.start();
    }

    // Fixed slots at the ends. Scroll the window only when focus would leave its centre.
    private static final class CarouselIndicatorView extends View {
        private static final float UNIT_TO_DP = 0.5f;
        private static final float SPACING = 31f;
        private static final float FIRST_CENTER = 7f;
        private static final float ACTIVE_W = 28f;
        private static final float ACTIVE_H = 12f;
        private static final float INACTIVE_SZ = 10f;
        private static final float CORNER = 6f;
        private static final float CANVAS_H_UNITS = 16f;
        private static final int COLOR_SELECTED = 0xFFF0F0F0;
        private static final int COLOR_UNSELECTED = 0xFF5A5A5A;

        private final float unit;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final PathInterpolator manualEasing = new PathInterpolator(0.4f, 0f, 0.2f, 1f);
        private final LinearInterpolator linearEasing = new LinearInterpolator();

        private int count = 0;
        private float currentPos = 0f;
        private int targetIndex = 0;
        private ValueAnimator anim;

        CarouselIndicatorView(Activity activity, float density) {
            super(activity);
            this.unit = UNIT_TO_DP * density;
        }

        void setCount(int n) {
            if (this.count != n) {
                this.count = Math.max(0, n);
                invalidate();
            }
        }

        void update(int n, int index, boolean autoRotate, boolean animate) {
            this.count = Math.max(0, n);
            if (count < 2) {
                invalidate();
                return;
            }
            int clamped = Math.max(0, Math.min(count - 1, index));
            if (anim != null) anim.cancel();
            if (!animate || HomeTheme.isBroadcomNexus() || Math.abs(currentPos - clamped) < 0.001f) {
                targetIndex = clamped;
                currentPos = clamped;
                invalidate();
                return;
            }
            // A wrap is one step, never an animation through every intervening item.
            if (Math.abs(targetIndex - clamped) == count - 1 && count > 2) {
                currentPos = clamped == 0 ? -1f : count;
            }
            targetIndex = clamped;
            anim = ValueAnimator.ofFloat(currentPos, clamped);
            anim.setDuration(autoRotate ? 600L : 450L);
            anim.setInterpolator(autoRotate ? linearEasing : manualEasing);
            anim.addUpdateListener(a -> {
                currentPos = (float) a.getAnimatedValue();
                invalidate();
            });
            anim.start();
        }

        @Override
        protected void onDetachedFromWindow() {
            if (anim != null) anim.cancel();
            super.onDetachedFromWindow();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (count < 2) return;
            float start = Math.max(0f, Math.min(count - 3f, currentPos - 1f));
            for (int i = (int) start; i < count && i < start + 3; i++) {
                float slot = i - start;
                float centerX = FIRST_CENTER + slot * SPACING;
                float ratio = HomeTheme.clamp01(Math.abs(currentPos - i));
                float edgeAlpha = HomeTheme.clamp01(Math.min(slot + 1, 3 - slot));
                float inv = 1f - ratio;
                float w = (INACTIVE_SZ * ratio) + (ACTIVE_W * inv);
                float h = (INACTIVE_SZ * ratio) + (ACTIVE_H * inv);
                float left = centerX - (0.5f * w);
                float top = (CANVAS_H_UNITS - h) * 0.5f;
                float radius = CORNER * unit;

                int c = blendRgb(COLOR_SELECTED, COLOR_UNSELECTED, ratio);
                paint.setColor((Math.round(Color.alpha(c) * edgeAlpha) << 24) | (c & 0x00FFFFFF));
                canvas.drawRoundRect(
                        left * unit, top * unit,
                        (left + w) * unit, (top + h) * unit,
                        radius, radius, paint);
            }
        }

        private static int blendRgb(int from, int to, float t) {
            int a = Math.round(Color.alpha(from) + (Color.alpha(to) - Color.alpha(from)) * t);
            int r = Math.round(Color.red(from) + (Color.red(to) - Color.red(from)) * t);
            int g = Math.round(Color.green(from) + (Color.green(to) - Color.green(from)) * t);
            int b = Math.round(Color.blue(from) + (Color.blue(to) - Color.blue(from)) * t);
            return Color.argb(a, r, g, b);
        }
    }
}
