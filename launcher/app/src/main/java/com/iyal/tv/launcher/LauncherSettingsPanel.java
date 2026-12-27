package com.iyal.tv.launcher;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SoundEffectConstants;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Full-screen 3-pane TV settings matching stock Fire TV SettingsLayoutFragment:
 * radial #49494B -> #1F1F1F backdrop, translucent horizontal middle pane,
 * translucent right pane, horizontal focus selector at 184dp, sticky header pinned
 * at 58..122dp, per-frame row color blend, 350ms debounced 150ms detail fade, and
 * 100ms press blink feedback.
 */
final class LauncherSettingsPanel extends LinearLayout {
    private static final int LIST_TOP_DP = 58;
    private static final int ROW_HEIGHT_DP = 64;
    private static final int SELECTOR_TOP_DP = 184;
    private static final int ROWS_CLIP_TOP_DP = LIST_TOP_DP + ROW_HEIGHT_DP; // 122dp
    private static final int REST_HOST_Y_DP = SELECTOR_TOP_DP - ROWS_CLIP_TOP_DP; // 62dp
    private static final long SCROLL_MS = 200L;
    private static final long DETAIL_DEBOUNCE_MS = 350L;
    private static final long DETAIL_FADE_MS = 150L;
    private static final long PRESS_BLINK_MS = 100L;
    private static final int TEXT_UNFOCUSED = 0xFFC2C2C2;
    private static final int STATUS_UNFOCUSED = 0xFFAAAAAA;
    private static final int STATUS_FOCUSED = 0xFF424242;
    private static final int ICON_UNFOCUSED = 0xFFF0F0F0;

    private final float density;
    private final boolean motion;
    private final TextView category, stickyHeader, detail;
    private final ImageView symbol;
    private final LinearLayout identity;
    private final FrameLayout host, viewport, rowsClip;
    private final LinearLayout rows;
    private final View selector;
    private final ScrollView detailScroll;
    private boolean externalDrawerOpen;
    private final DecelerateInterpolator scrollEase = new DecelerateInterpolator(1.5f);
    private View selected;
    private ValueAnimator scrollAnim;
    private CharSequence pageHint = "";
    private int fallbackIconRes = R.drawable.ic_tile_system;
    private CharSequence fallbackHint = "";
    private CharSequence pendingDetail;
    private CharSequence shownDetail;
    private final Runnable detailSwap = new Runnable() {
        @Override public void run() {
            if (pendingDetail != null) showDetail(pendingDetail, true);
        }
    };

    LauncherSettingsPanel(Activity activity, CharSequence title, boolean animate) {
        super(activity);
        density = getResources().getDisplayMetrics().density;
        motion = animate;
        setOrientation(HORIZONTAL);
        setBackground(new SettingsBgDrawable(density));

        identity = new LinearLayout(activity);
        identity.setOrientation(VERTICAL);
        identity.setGravity(Gravity.CENTER_HORIZONTAL);
        identity.setPadding(0, dp(186), 0, 0);
        addView(identity, column(360));
        symbol = new ImageView(activity);
        symbol.setColorFilter(ICON_UNFOCUSED);
        identity.addView(symbol, dp(136), dp(136));
        category = new TextView(activity);
        category.setId(R.id.panelTitle);
        category.setGravity(Gravity.CENTER_HORIZONTAL);
        category.setTextSize(26);
        category.setTextColor(ICON_UNFOCUSED);
        category.setTypeface(UiFont.get(activity, R.string.font_regular));
        category.setPadding(0, dp(8), 0, 0);
        identity.addView(category, dp(256), LayoutParams.WRAP_CONTENT);

        viewport = new FrameLayout(activity);
        // Sampled from stock middle_pane_background.png (600x1080, alpha 0x66).
        viewport.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0x661C1C1C, 0x662B2B2B}));
        addView(viewport, column(300));

        // Stock list_focused.xml uses angle=180: #F0F0F0 (right) -> #DADADA (left).
        selector = new View(activity);
        selector.setId(R.id.highlight);
        selector.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.RIGHT_LEFT,
                new int[]{0xFFF0F0F0, 0xFFDADADA}));
        selector.setAlpha(0);
        FrameLayout.LayoutParams bar = new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, dp(ROW_HEIGHT_DP));
        bar.topMargin = dp(SELECTOR_TOP_DP);
        viewport.addView(selector, bar);

        stickyHeader = new TextView(activity);
        stickyHeader.setTextSize(12);
        stickyHeader.setTextColor(ICON_UNFOCUSED);
        stickyHeader.setTypeface(UiFont.get(activity, R.string.font_medium));
        stickyHeader.setGravity(Gravity.BOTTOM | Gravity.START);
        stickyHeader.setPaddingRelative(dp(24), 0, dp(25), dp(33));
        stickyHeader.setSingleLine(true);
        stickyHeader.setEllipsize(TextUtils.TruncateAt.END);
        FrameLayout.LayoutParams headerLp = new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, dp(ROW_HEIGHT_DP));
        headerLp.topMargin = dp(LIST_TOP_DP);
        viewport.addView(stickyHeader, headerLp);

        rowsClip = new FrameLayout(activity);
        rowsClip.setClipChildren(true);
        rowsClip.setClipToPadding(true);
        FrameLayout.LayoutParams clipLp = new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT);
        clipLp.topMargin = dp(ROWS_CLIP_TOP_DP);
        viewport.addView(rowsClip, clipLp);

        host = new FrameLayout(activity) {
            @Override protected void onMeasure(int width, int height) {
                super.onMeasure(width, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            }
        };
        host.setId(R.id.rowsHost);
        rowsClip.addView(host, LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        rows = new LinearLayout(activity);
        rows.setOrientation(VERTICAL);
        rows.setId(R.id.rows);
        rows.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> applyRowColors());
        host.addView(rows, LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);

        detailScroll = new ScrollView(activity);
        detailScroll.setVerticalScrollBarEnabled(false);
        detailScroll.setOverScrollMode(OVER_SCROLL_NEVER);
        detailScroll.setFocusable(false);
        detailScroll.setFillViewport(true);
        // Stock right_pane_background.xml: 40% #1A1A1A over the radial backdrop.
        detailScroll.setBackgroundColor(0x661A1A1A);
        addView(detailScroll, column(300));
        detail = new TextView(activity);
        detail.setTextSize(14);
        detail.setTextColor(TEXT_UNFOCUSED);
        detail.setTypeface(UiFont.get(activity, R.string.font_regular));
        detail.setLineSpacing(dp(2), 1.07f);
        // Stock sl_right_pane_text_right_margin = 60dp.
        detail.setPadding(dp(40), dp(202), dp(60), dp(40));
        detailScroll.addView(detail, LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);

        setPage(title);
    }

    private int dp(int value) { return Math.round(density * value); }
    private LayoutParams column(int weight) { return new LayoutParams(0, LayoutParams.MATCH_PARENT, weight); }

    void setFallbackPage(int iconRes, CharSequence hint) {
        fallbackIconRes = iconRes != 0 ? iconRes : R.drawable.ic_tile_system;
        fallbackHint = hint != null ? hint : "";
    }

    void setPage(CharSequence title) {
        category.setText(title);
        stickyHeader.setText(title.toString().toUpperCase(
                getResources().getConfiguration().getLocales().get(0)));
        int categoryIcon = fallbackIconRes;
        pageHint = fallbackHint;
        int[][] pages = {
            {R.string.about_update_title, R.drawable.ic_tile_update, R.string.update_hint},
            {R.string.about_app_title, R.drawable.ic_tile_about, R.string.about_hint},
            {R.string.about_from, R.drawable.ic_tile_account, R.string.about_hint},
            {R.string.legal_privacy_title, R.drawable.ic_tile_about, R.string.about_hint},
            {R.string.legal_terms_title, R.drawable.ic_tile_about, R.string.about_hint},
            {R.string.legal_oss_title, R.drawable.ic_tile_about, R.string.about_hint},
            {R.string.about_title, R.drawable.ic_tile_about, R.string.about_hint},
            {R.string.language_label, R.drawable.ic_tile_globe, R.string.language_hint},
            {R.string.profile_manage_title, R.drawable.ic_tile_account, R.string.profiles_hint},
            {R.string.manage_accounts, R.drawable.ic_tile_account, R.string.profiles_hint},
            {R.string.audio_output, R.drawable.ic_tile_audio, R.string.audio_hint},
            {R.string.remap_title, R.drawable.ic_tile_remote_control, R.string.remap_add_hint},
        };
        for (int[] page : pages) {
            if (getResources().getString(page[0]).contentEquals(title)) {
                categoryIcon = page[1];
                pageHint = getResources().getString(page[2]);
                break;
            }
        }
        symbol.setImageResource(categoryIcon);
        cancelScroll();
        removeCallbacks(detailSwap);
        pendingDetail = null;
        shownDetail = null;
        selected = null;
        selector.setAlpha(0f);
        setHostY(dp(REST_HOST_Y_DP));
        showDetail(pageHint, isLaidOut());
        if (motion && isLaidOut()) {
            // Fade foreground elements only so the radial backdrop never dips.
            fadeInContent(symbol);
            fadeInContent(category);
            fadeInContent(stickyHeader);
            fadeInContent(rows);
        }
    }

    private void fadeInContent(View v) {
        v.animate().cancel();
        v.setAlpha(0f);
        v.animate().alpha(1f).setDuration(DETAIL_FADE_MS).start();
    }

    void styleRow(View row) {
        row.setPaddingRelative(dp(24), 0, dp(25), 0);
        TextView title = row.findViewById(R.id.title);
        title.setTextSize(16);
        title.setTypeface(UiFont.get(getContext(), R.string.font_medium));
        title.setTextColor(TEXT_UNFOCUSED);
        TextView status = row.findViewById(R.id.status);
        status.setTextSize(12);
        status.setTypeface(UiFont.get(getContext(), R.string.font_regular));
        ImageView icon = row.findViewById(R.id.icon);
        icon.setVisibility(GONE);
        ((MarginLayoutParams) ((View) title.getParent()).getLayoutParams()).setMarginStart(0);
        row.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (v.hasFocus() && (v != selected || t != ot)) focusRow(v);
        });
    }

    void focusRow(View row) {
        if (!row.hasFocus() || row.getHeight() == 0) return;
        boolean first = selected == null || selected.getParent() != rows;
        if (selected != null && selected != row) {
            selected.animate().cancel();
            selected.setAlpha(1f);
        }
        selected = row;
        selector.setAlpha(1f);
        cancelScroll();
        float targetY = dp(REST_HOST_Y_DP) - row.getTop();
        if (!motion || first) {
            setHostY(targetY);
            applyRowColors();
        } else {
            float startY = host.getTranslationY();
            if (Math.abs(targetY - startY) < 0.5f) {
                setHostY(targetY);
                applyRowColors();
            } else {
                scrollAnim = ValueAnimator.ofFloat(startY, targetY);
                scrollAnim.setDuration(SCROLL_MS);
                scrollAnim.setInterpolator(scrollEase);
                scrollAnim.addUpdateListener(anim -> {
                    setHostY((Float) anim.getAnimatedValue());
                    applyRowColors();
                });
                scrollAnim.start();
            }
        }
        queueDetail(resolveDetail(row), first);
    }

    private void setHostY(float y) {
        host.setTranslationY(y);
        // Header rides with row 0 down to rest (120..184dp) and pins at 58..122dp.
        stickyHeader.setTranslationY(Math.max(0f, y));
    }

    private void cancelScroll() {
        if (scrollAnim != null) {
            scrollAnim.cancel();
            scrollAnim = null;
        }
    }

    private void applyRowColors() {
        float selectorCenter = dp(REST_HOST_Y_DP) + dp(ROW_HEIGHT_DP) * 0.5f;
        float hostY = host.getTranslationY();
        int count = rows.getChildCount();
        for (int i = 0; i < count; i++) {
            View child = rows.getChildAt(i);
            int h = child.getHeight();
            if (h <= 0) continue;
            float center = hostY + child.getTop() + h * 0.5f;
            float frac = Math.min(1f, Math.abs(center - selectorCenter) / h);
            ((TextView) child.findViewById(R.id.title)).setTextColor(
                    blendColor(HomeTheme.BG_BASE, TEXT_UNFOCUSED, frac));
            ((TextView) child.findViewById(R.id.status)).setTextColor(
                    blendColor(STATUS_FOCUSED, STATUS_UNFOCUSED, frac));
            ((ImageView) child.findViewById(R.id.check)).setColorFilter(
                    blendColor(HomeTheme.BG_BASE, ICON_UNFOCUSED, frac),
                    PorterDuff.Mode.SRC_IN);
        }
    }

    private static int blendColor(int start, int end, float frac) {
        float inv = 1f - frac;
        return Color.argb(
                Math.round(Color.alpha(start) * inv + Color.alpha(end) * frac),
                Math.round(Color.red(start) * inv + Color.red(end) * frac),
                Math.round(Color.green(start) * inv + Color.green(end) * frac),
                Math.round(Color.blue(start) * inv + Color.blue(end) * frac));
    }

    private CharSequence resolveDetail(View row) {
        TextView status = row.findViewById(R.id.status);
        CharSequence body = row.getContentDescription();
        if (body == null && pageHint.length() == 0
                && status.getVisibility() == VISIBLE) body = status.getText();
        if (body == null || body.length() == 0) body = pageHint;
        if (body.length() == 0) body = ((TextView) row.findViewById(R.id.title)).getText();
        return body;
    }

    private void queueDetail(CharSequence body, boolean immediate) {
        removeCallbacks(detailSwap);
        pendingDetail = body;
        if (immediate || !motion) {
            showDetail(body, motion && isLaidOut());
        } else {
            postDelayed(detailSwap, DETAIL_DEBOUNCE_MS);
        }
    }

    private void showDetail(CharSequence body, boolean fade) {
        if (shownDetail != null && TextUtils.equals(shownDetail, body)) return;
        shownDetail = body;
        detail.animate().cancel();
        detail.setText(body);
        detailScroll.scrollTo(0, 0);
        if (fade) {
            detail.setAlpha(0f);
            detail.animate().alpha(1f).setDuration(DETAIL_FADE_MS).start();
        } else {
            detail.setAlpha(1f);
        }
    }

    void refreshLocale(CharSequence title, CharSequence hint) {
        category.setText(title);
        stickyHeader.setText(title.toString().toUpperCase(
                getResources().getConfiguration().getLocales().get(0)));
        pageHint = hint != null ? hint : "";
        removeCallbacks(detailSwap);
        pendingDetail = pageHint;
        showDetail(pageHint, false);
    }

    void updateDetail(View row) {
        if (row != selected) return;
        CharSequence body = resolveDetail(row);
        removeCallbacks(detailSwap);
        pendingDetail = body;
        showDetail(body, motion && isLaidOut());
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        int key = event.getKeyCode();
        if ((key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER)
                && event.getAction() == KeyEvent.ACTION_DOWN
                && event.getRepeatCount() == 0
                && motion && selected != null && selected.hasFocus()) {
            final View target = selected;
            target.animate().cancel();
            target.animate().alpha(0.2f).setDuration(PRESS_BLINK_MS)
                    .withEndAction(() -> target.animate().alpha(1f).setDuration(PRESS_BLINK_MS).start())
                    .start();
        }
        if (key == KeyEvent.KEYCODE_DPAD_RIGHT || key == KeyEvent.KEYCODE_DPAD_LEFT) {
            int direction = key == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1;
            if (detailScroll.canScrollVertically(direction)) {
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    detailScroll.scrollBy(0, direction * dp(240));
                }
                return true;
            }
        }
        if (key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN) {
            int direction = key == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : -1;
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                for (int i = rows.indexOfChild(rows.findFocus()) + direction;
                     i >= 0 && i < rows.getChildCount(); i += direction) {
                    if (rows.getChildAt(i).requestFocus()) {
                        playSoundEffect(direction > 0 ? SoundEffectConstants.NAVIGATION_DOWN
                                : SoundEffectConstants.NAVIGATION_UP);
                        break;
                    }
                }
            }
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    /** Slides the list flush left of an Android TV right drawer and centers the left pane in 0..296dp. */
    void setExternalDrawerOpen(boolean open) {
        if (externalDrawerOpen == open) return;
        externalDrawerOpen = open;
        float listShiftX = open ? -dp(64) : 0f;
        float idShiftX = open ? -dp(32) : 0f;
        float idScale = open ? 0.90f : 1f;
        float detailAlpha = open ? 0f : 1f;
        identity.animate().cancel();
        viewport.animate().cancel();
        detailScroll.animate().cancel();
        if (!motion) {
            identity.setTranslationX(idShiftX);
            identity.setScaleX(idScale);
            identity.setScaleY(idScale);
            viewport.setTranslationX(listShiftX);
            detailScroll.setAlpha(detailAlpha);
            return;
        }
        identity.animate().translationX(idShiftX).scaleX(idScale).scaleY(idScale)
                .setDuration(220L).setInterpolator(scrollEase).start();
        viewport.animate().translationX(listShiftX).setDuration(220L).setInterpolator(scrollEase).start();
        detailScroll.animate().alpha(detailAlpha).setDuration(open ? 120L : 180L).start();
    }

    @Override protected void onDetachedFromWindow() {
        cancelScroll();
        identity.animate().cancel();
        viewport.animate().cancel();
        detailScroll.animate().cancel();
        removeCallbacks(detailSwap);
        super.onDetachedFromWindow();
    }

    /** Stock settings_bg.xml: radial #49494B -> #1F1F1F centered at (0.18, 0.20), r=600dp. */
    private static final class SettingsBgDrawable extends Drawable {
        private final float radiusPx;
        private final Paint paint = new Paint(Paint.DITHER_FLAG);

        SettingsBgDrawable(float density) {
            radiusPx = 600f * density;
        }

        @Override protected void onBoundsChange(Rect b) {
            if (b.isEmpty()) return;
            paint.setShader(new RadialGradient(
                    b.left + b.width() * 0.18f,
                    b.top + b.height() * 0.20f,
                    radiusPx,
                    0xFF49494B,
                    0xFF1F1F1F,
                    Shader.TileMode.CLAMP));
        }

        @Override public void draw(Canvas canvas) {
            canvas.drawRect(getBounds(), paint);
        }

        @Override public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
            invalidateSelf();
        }

        @Override public void setColorFilter(ColorFilter colorFilter) {
            paint.setColorFilter(colorFilter);
            invalidateSelf();
        }

        @Override public int getOpacity() {
            return PixelFormat.OPAQUE;
        }
    }
}
