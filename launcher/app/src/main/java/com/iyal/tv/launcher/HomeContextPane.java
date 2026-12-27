package com.iyal.tv.launcher;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Dedicated horizontal context shelf for non-Apps dock tabs (Wi-Fi, Bluetooth, Inputs,
 * Pinned app options, and empty Recently opened). Contains zero My Apps / Get More Apps /
 * Your Apps & Games views or state, keeping those strictly isolated inside HomeAppsOverlay.
 */
final class HomeContextPane {
    interface Callbacks {
        void onAppClicked(int appIndex);
        void onAppLongClick(int appIndex);
        void onNavFocusSound();
    }

    private static final float BEVEL_SHADOW_PAD_DP = 20f;
    private static final float HOME_STRIP_SHIFT_DP = 9.75f;
    private static final float HEADER_HEIGHT_DP = 24f;
    private static final float CONTENT_TOP_DP = 283f;
    private static final long DETAILS_HOLD_MS = 350L;

    private final Activity activity;
    private final HomeTheme theme;
    private final Callbacks callbacks;
    private final FrameLayout root;
    private final View backdropBg;
    private final FrameLayout artWrap;
    private final ImageView artPreview;
    private final LinearLayout metaCol;
    private final TextView miniTitle;
    private final TextView miniHint;
    private final LinearLayout contentCol;
    private final TextView rowHeader;
    private final HorizontalScrollView hScroll;
    private final LinearLayout stripRow;
    private final View leftPeekDim;
    private final HomeScrollEngine scroller;
    private final HomeExpandingStrip expander;

    private final Map<Integer, View> tilesByKey = new HashMap<>();
    private final Map<String, Integer> lastKeyByOwner = new HashMap<>();
    private HomeContextRow.Shelf currentShelf;
    private AppAdapter currentAdapter;
    private View firstTile;
    private View focusedTile;
    private int lastKey = Integer.MIN_VALUE;
    private int lastDetailsKey = Integer.MIN_VALUE;
    private float floatProgress = 0f;
    private boolean isTamil;

    private Bitmap maskedArtBmp;
    private Bitmap edgeSrcBmp;
    private Bitmap ambientBmp;
    private Canvas maskedArtCanvas;
    private Canvas edgeSrcCanvas;
    private Paint maskedArtPaint;
    private Shader previewMask;
    private Shader verticalMask;
    private final Paint previewPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Rect previewBounds = new Rect();
    private final Rect savedBounds = new Rect();
    private final Rect edgeFullRect = new Rect(0, 0, 32, 18);
    private final Rect cornerRect = new Rect(0, 0, 2, 2);
    private final Rect maskedFullRect = new Rect(0, 0, 540, 275);
    private final int[] edgePixels = new int[32 * 18];
    private final int[] cornerPixels = new int[4];

    HomeContextPane(Activity activity, HomeTheme theme, boolean isTamil, Callbacks callbacks) {
        this.activity = activity;
        this.theme = theme;
        this.isTamil = isTamil;
        this.callbacks = callbacks;

        int sidePad = theme.dp(HomeTheme.SIDE_PAD_DP);
        int fullW = activity.getResources().getDisplayMetrics().widthPixels - sidePad * 2;
        int initGap = theme.dp(HomeTheme.GRID_GAP_DP);
        int initTileW = (fullW - initGap * (HomeTheme.GRID_COLS - 1)) / HomeTheme.GRID_COLS;
        int initTileH = Math.round(initTileW * 9f / 16f);
        expander = new HomeExpandingStrip(theme);
        expander.configure(initTileW, initTileH, initGap);

        root = new FrameLayout(activity);
        root.setClipChildren(false);
        root.setClipToPadding(false);
        root.setVisibility(View.GONE);
        root.setAlpha(0f);

        backdropBg = new View(activity);
        backdropBg.setBackgroundColor(HomeTheme.BG_BASE);
        backdropBg.setAlpha(0f);
        root.addView(backdropBg, HomeTheme.matchParent());

        artWrap = new FrameLayout(activity);
        artWrap.setAlpha(0f);
        artPreview = new ImageView(activity);
        artPreview.setScaleType(ImageView.ScaleType.FIT_XY);
        artWrap.addView(artPreview, HomeTheme.matchParent());
        FrameLayout.LayoutParams artLp = new FrameLayout.LayoutParams(
                theme.dp(540), theme.dp(275), Gravity.TOP | Gravity.END);
        artLp.topMargin = theme.dp(72);
        root.addView(artWrap, artLp);

        metaCol = new LinearLayout(activity);
        metaCol.setOrientation(LinearLayout.VERTICAL);
        metaCol.setAlpha(0f);
        miniTitle = new TextView(activity);
        miniTitle.setTextColor(HomeTheme.GRAY_50);
        miniTitle.setTextSize(26f);
        miniTitle.setTypeface(theme.fontRegular);
        miniTitle.setSingleLine(true);
        miniTitle.setEllipsize(TextUtils.TruncateAt.END);
        metaCol.addView(miniTitle);

        miniHint = new TextView(activity);
        miniHint.setTextColor(0xB3DADADA);
        miniHint.setTextSize(14f);
        miniHint.setTypeface(theme.fontRegular);
        miniHint.setPadding(0, theme.dp(4), 0, 0);
        metaCol.addView(miniHint);
        FrameLayout.LayoutParams mcLp = new FrameLayout.LayoutParams(
                theme.dp(460), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        mcLp.setMarginStart(sidePad);
        mcLp.topMargin = theme.dp(132);
        root.addView(metaCol, mcLp);

        contentCol = new LinearLayout(activity);
        contentCol.setOrientation(LinearLayout.VERTICAL);
        contentCol.setClipChildren(false);
        contentCol.setClipToPadding(false);
        FrameLayout.LayoutParams ccLp = HomeTheme.matchParent();
        ccLp.topMargin = theme.dp(CONTENT_TOP_DP);
        root.addView(contentCol, ccLp);

        rowHeader = new TextView(activity);
        rowHeader.setTextColor(HomeTheme.GRAY_50);
        rowHeader.setTextSize(16f);
        rowHeader.setTypeface(theme.fontBold);
        rowHeader.setGravity(Gravity.BOTTOM | Gravity.START);
        rowHeader.setIncludeFontPadding(false);
        rowHeader.setPadding(sidePad, 0, sidePad, theme.dp(3.5f));
        rowHeader.setAlpha(0f);
        contentCol.addView(rowHeader, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, theme.dp(HEADER_HEIGHT_DP)));

        hScroll = new HorizontalScrollView(activity) {
            @Override
            protected int computeScrollDeltaToGetChildRectOnScreen(Rect rect) {
                return 0;
            }
        };
        hScroll.setFocusable(false);
        hScroll.setHorizontalScrollBarEnabled(false);
        hScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        hScroll.setClipChildren(false);
        hScroll.setClipToPadding(false);
        hScroll.setPadding(sidePad, 0, theme.dp(2000), 0);
        stripRow = new LinearLayout(activity);
        stripRow.setOrientation(LinearLayout.HORIZONTAL);
        stripRow.setGravity(Gravity.CENTER_VERTICAL);
        stripRow.setClipChildren(false);
        stripRow.setClipToPadding(false);
        hScroll.addView(stripRow, new HorizontalScrollView.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, expander.outerH()));
        contentCol.addView(hScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, expander.outerH()));

        leftPeekDim = new View(activity);
        leftPeekDim.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0x551A1A1A, 0x221A1A1A, 0x001A1A1A}));
        leftPeekDim.setAlpha(0f);
        leftPeekDim.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        FrameLayout.LayoutParams lpdLp = new FrameLayout.LayoutParams(
                theme.dp(46), expander.outerH(), Gravity.TOP | Gravity.START);
        lpdLp.topMargin = theme.dp(CONTENT_TOP_DP + HEADER_HEIGHT_DP);
        root.addView(leftPeekDim, lpdLp);

        scroller = new HomeScrollEngine(theme, false, new HomeScrollEngine.Sink() {
            @Override public int getOffset() { return hScroll.getScrollX(); }
            @Override public void setOffset(int offset) {
                hScroll.scrollTo(offset, 0);
                float detailsAlpha = HomeTheme.clamp01((floatProgress - 0.16f) / 0.64f);
                leftPeekDim.setAlpha(detailsAlpha
                        * HomeTheme.clamp01(offset / (float) Math.max(1, theme.dp(24))));
            }
        });
    }

    FrameLayout view() { return root; }
    View firstTile() { return firstTile; }
    boolean isTile(View v) { return v != null && v.getParent() == stripRow; }
    void syncLocale(boolean isTamil) { this.isTamil = isTamil; }

    void setActive(boolean active) {
        root.setDescendantFocusability(active
                ? ViewGroup.FOCUS_AFTER_DESCENDANTS
                : ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        if (!active && expander.activeIndex() >= 0) {
            expander.clearFocus(true);
        }
    }

    boolean shouldThrottleKey(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_UP) {
            scroller.setContinuous(false);
            return false;
        }
        return scroller.shouldConsumeKey(event);
    }

    void show(HomeContextRow.Shelf shelf, AppAdapter adapter) {
        show(shelf, adapter, false);
    }

    void show(HomeContextRow.Shelf shelf, AppAdapter adapter, boolean forceRebuild) {
        if (shelf == null || adapter == null) return;
        currentAdapter = adapter;
        rowHeader.setText(shelf.heading);
        if (!forceRebuild && currentShelf != null && shelf.hasSameCards(currentShelf)
                && !tilesByKey.isEmpty()) {
            return;
        }
        if (currentShelf != null && currentShelf.order.contains(lastKey)) {
            lastKeyByOwner.put(currentShelf.owner, lastKey);
        }
        currentShelf = shelf;
        expander.clear();
        stripRow.removeAllViews();
        tilesByKey.clear();
        firstTile = null;
        focusedTile = null;
        lastDetailsKey = Integer.MIN_VALUE;

        Integer remembered = lastKeyByOwner.get(shelf.owner);
        if (remembered != null && shelf.order.contains(remembered)) {
            lastKey = remembered;
        } else {
            lastKey = shelf.order.isEmpty() ? Integer.MIN_VALUE : shelf.order.get(0);
        }
        scroller.snapTo(0);

        int fullW = activity.getResources().getDisplayMetrics().widthPixels
                - theme.dp(HomeTheme.SIDE_PAD_DP * 2);
        int gap = theme.dp(HomeTheme.GRID_GAP_DP);
        int tileW = (fullW - gap * (HomeTheme.GRID_COLS - 1)) / HomeTheme.GRID_COLS;
        int tileH = Math.round(tileW * 9f / 16f);
        expander.configure(tileW, tileH, gap);

        for (int pos = 0; pos < shelf.order.size(); pos++) {
            int key = shelf.order.get(pos);
            View card = makeCard(shelf, adapter, key, pos);
            card.setId(View.generateViewId());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(tileW, tileH);
            if (pos > 0) lp.setMarginStart(gap);
            stripRow.addView(card, lp);
            tilesByKey.put(key, card);
            if (pos == 0) firstTile = card;
            card.setNextFocusDownId(card.getId());
        }
        expander.clearFocus(false);
        if (stripRow.getHeight() != expander.outerH() && stripRow.getLayoutParams() != null) {
            stripRow.getLayoutParams().height = expander.outerH();
        }
        for (int i = 0; i < stripRow.getChildCount(); i++) {
            View v = stripRow.getChildAt(i);
            v.setNextFocusLeftId(i > 0 ? stripRow.getChildAt(i - 1).getId() : v.getId());
            v.setNextFocusRightId(i < stripRow.getChildCount() - 1 ? stripRow.getChildAt(i + 1).getId() : v.getId());
        }

        if (!shelf.order.isEmpty()) {
            int pos = positionOf(lastKey);
            if (pos > 0) scroller.snapTo(expander.baseLeft(pos));
            updateDetails(shelf, adapter, lastKey, false);
        }
    }

    View restoreFocusTarget() {
        View t = tilesByKey.get(lastKey);
        return t != null ? t : firstTile;
    }

    void saveScroll() {
        if (currentShelf != null && currentShelf.order.contains(lastKey)) {
            lastKeyByOwner.put(currentShelf.owner, lastKey);
        }
        expander.clearFocus(true);
        int restX = expander.baseLeft(positionOf(lastKey));
        if (scroller.target() != restX) scroller.scrollTo(restX, true);
    }

    void resetScroll() {
        lastKeyByOwner.clear();
        lastKey = (currentShelf != null && !currentShelf.order.isEmpty())
                ? currentShelf.order.get(0) : Integer.MIN_VALUE;
        expander.clearFocus(false);
        scroller.snapTo(0);
        hScroll.scrollTo(0, 0);
        leftPeekDim.setAlpha(0f);
    }

    void applyFloat(float progress) {
        floatProgress = progress;
        float clamped = HomeTheme.clamp01(progress);
        float bgAlpha = HomeTheme.clamp01(clamped / 0.55f);
        float detailsAlpha = HomeTheme.clamp01((clamped - 0.16f) / 0.64f);
        float heroDetailsAlpha = HomeTheme.clamp01((clamped - 0.48f) / 0.52f);

        backdropBg.setAlpha(bgAlpha);
        artWrap.setAlpha(heroDetailsAlpha);
        metaCol.setAlpha(heroDetailsAlpha);
        metaCol.setTranslationY((1f - heroDetailsAlpha) * theme.dp(16));
        rowHeader.setAlpha(detailsAlpha);
        leftPeekDim.setAlpha(detailsAlpha
                * HomeTheme.clamp01(hScroll.getScrollX() / (float) Math.max(1, theme.dp(24))));
        contentCol.setTranslationY((1f - clamped) * theme.dp(HOME_STRIP_SHIFT_DP));
    }

    void releaseArtwork() {
        artPreview.setImageDrawable(null);
        maskedArtCanvas = null;
        edgeSrcCanvas = null;
        maskedArtBmp = null;
        edgeSrcBmp = null;
        ambientBmp = null;
        lastDetailsKey = Integer.MIN_VALUE;
    }

    void releaseAll() {
        root.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        expander.clear();
        scroller.snapTo(0);
        stripRow.removeAllViews();
        tilesByKey.clear();
        firstTile = null;
        focusedTile = null;
        currentShelf = null;
        releaseArtwork();
    }

    private int positionOf(int key) {
        return currentShelf == null ? 0 : Math.max(0, currentShelf.order.indexOf(key));
    }

    private View makeCard(HomeContextRow.Shelf shelf, AppAdapter adapter, int key, int pos) {
        FrameLayout outer = new FrameLayout(activity);
        outer.setFocusable(true);
        outer.setClickable(true);
        outer.setClipChildren(false);
        outer.setClipToPadding(false);

        HomeContextRow.Action action = key < 0 ? shelf.actions.get(-key - 1) : null;
        FrameLayout surface;
        if (action == null) {
            outer.setLongClickable(true);
            surface = HomeAppGrid.buildSharpBannerSurface(
                    activity, theme, adapter, key, HomeTheme.STRIP_RADIUS_DP * theme.d);
        } else {
            outer.setLongClickable(false);
            outer.setContentDescription(action.title);
            surface = HomeAppsOverlay.buildActionSurface(
                    activity, theme, action.title, action.icon, HomeTheme.STRIP_RADIUS_DP);
        }
        outer.addView(surface, HomeTheme.matchParent());

        int shadowPad = theme.dp(BEVEL_SHADOW_PAD_DP);
        int outerW = expander.outerW();
        int outerH = expander.outerH();
        int expandTop = (outerH - expander.tileH()) / 2;
        HomeExpandingStrip.LiveBevelDrawable bevelDrawable = expander.createBevelDrawable(
                HomeTheme.EXPANDING_BEVEL_OUTER_RADIUS_DP * theme.d,
                HomeExpandingStrip.BEVEL_DP * theme.d,
                shadowPad);
        View bevelView = new View(activity);
        bevelView.setBackground(bevelDrawable);
        bevelView.setAlpha(0f);
        FrameLayout.LayoutParams bLp = new FrameLayout.LayoutParams(
                outerW + shadowPad * 2, outerH + shadowPad * 2, Gravity.TOP | Gravity.START);
        bLp.leftMargin = -shadowPad;
        bLp.topMargin = -expandTop - shadowPad;
        outer.addView(bevelView, bLp);

        expander.add(outer, surface, bevelView, bevelDrawable);

        LinearInterpolator linear = new LinearInterpolator();
        outer.setOnFocusChangeListener((v, f) -> {
            if (f) {
                View prev = focusedTile;
                lastKey = key;
                if (currentShelf != null) lastKeyByOwner.put(currentShelf.owner, key);
                focusedTile = v;
                expander.setFocusedIndex(pos, true);
                updateDetails(shelf, adapter, key, true);
                scroller.scrollTo(expander.targetScrollForIndex(pos), true);
                if (prev != null && prev != v) callbacks.onNavFocusSound();
            } else {
                v.post(() -> {
                    if (!v.isSelected() && !stripRow.hasFocus()) expander.clearFocus(true);
                });
            }
        });
        outer.setOnKeyListener((v, keyCode, event) -> {
            if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
                if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                    v.animate().cancel();
                    v.animate().scaleX(0.96f).scaleY(0.96f)
                            .setDuration(HomeSettingsPane.TILE_KEYDOWN_MS).setInterpolator(linear).start();
                } else if (event.getAction() == KeyEvent.ACTION_UP) {
                    v.animate().cancel();
                    v.animate().scaleX(1f).scaleY(1f)
                            .setDuration(HomeSettingsPane.TILE_KEYUP_MS).setInterpolator(HomeTheme.EASE).start();
                }
            }
            return false;
        });
        if (action != null) {
            outer.setOnClickListener(v -> action.run.run());
        } else {
            outer.setOnClickListener(v -> callbacks.onAppClicked(key));
            outer.setOnLongClickListener(v -> {
                callbacks.onAppLongClick(key);
                return true;
            });
        }
        return outer;
    }

    private void updateDetails(HomeContextRow.Shelf shelf, AppAdapter adapter, int key, boolean animate) {
        if (key >= adapter.appCount()
                || (key < 0 && (-key - 1 >= shelf.actions.size()))) {
            return;
        }
        if (key == lastDetailsKey && animate) return;
        lastDetailsKey = key;
        HomeContextRow.Action action = key < 0 ? shelf.actions.get(-key - 1) : null;
        String label = action == null ? adapter.labelAt(key) : action.title;
        Drawable art = action == null ? adapter.homeBannerAt(key)
                : (action.artwork != null ? action.artwork : activity.getDrawable(action.icon).mutate());
        if (action != null && action.artwork == null && art != null) art.setTint(HomeTheme.GRAY_50);
        miniHint.setText(action == null
                ? (isTamil ? "நகர்த்த அல்லது நிர்வகிக்க Menu அழுத்தவும்" : "Press Menu to move or manage this app")
                : (action.hint != null ? action.hint : ""));

        miniTitle.animate().cancel();
        artPreview.animate().cancel();
        if (animate) {
            long delay = artPreview.getAlpha() >= 0.99f ? DETAILS_HOLD_MS : 0L;
            miniTitle.animate().alpha(0f).setStartDelay(delay).setDuration(80).withEndAction(() -> {
                miniTitle.setText(label);
                miniTitle.animate().alpha(1f).setStartDelay(0).setDuration(180).setInterpolator(HomeTheme.EASE).start();
            }).start();
            artPreview.animate().alpha(0f).setStartDelay(delay).setDuration(80).withEndAction(() -> {
                artPreview.setImageBitmap(renderMaskedArt(art));
                artPreview.invalidate();
                artPreview.animate().alpha(1f).setStartDelay(0).setDuration(200).setInterpolator(HomeTheme.EASE).start();
            }).start();
        } else {
            miniTitle.setText(label);
            miniTitle.setAlpha(1f);
            artPreview.setImageBitmap(renderMaskedArt(art));
            artPreview.invalidate();
            artPreview.setAlpha(1f);
        }
    }

    private Bitmap renderMaskedArt(Drawable src) {
        if (src == null) return null;
        final int w = 540, h = 275;
        if (maskedArtBmp == null || maskedArtBmp.isRecycled()) {
            maskedArtBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            maskedArtCanvas = new Canvas(maskedArtBmp);
            edgeSrcBmp = Bitmap.createBitmap(32, 18, Bitmap.Config.ARGB_8888);
            edgeSrcCanvas = new Canvas(edgeSrcBmp);
            ambientBmp = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
            maskedArtPaint = new Paint(Paint.DITHER_FLAG);
            maskedArtPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
            previewMask = new LinearGradient(0, 0, w, 0,
                    new int[]{0x00FFFFFF, 0x00FFFFFF, 0x26FFFFFF, 0x80FFFFFF, 0xD9FFFFFF, 0xFFFFFFFF},
                    new float[]{0f, 0.08f, 0.22f, 0.36f, 0.50f, 0.62f},
                    Shader.TileMode.CLAMP);
            verticalMask = new LinearGradient(0, 0, 0, h,
                    new int[]{0x00FFFFFF, 0x20FFFFFF, 0x88FFFFFF, 0xFFFFFFFF, 0xFFFFFFFF, 0x88FFFFFF, 0x20FFFFFF, 0x00FFFFFF},
                    new float[]{0f, 0.12f, 0.24f, 0.34f, 0.62f, 0.76f, 0.90f, 1f},
                    Shader.TileMode.CLAMP);
        }
        int iw = src.getIntrinsicWidth(), ih = src.getIntrinsicHeight();
        float aspect = iw > 0 && ih > 0 ? iw / (float) ih : 16f / 9f;
        int halfW = Math.min(138, Math.round(78 * aspect));
        int halfH = Math.max(1, Math.round(halfW / aspect));
        savedBounds.set(src.getBounds());
        edgeSrcCanvas.drawColor(HomeTheme.BG_BASE);
        src.setBounds(edgeFullRect);
        src.draw(edgeSrcCanvas);
        edgeSrcBmp.getPixels(edgePixels, 0, 32, 0, 0, 32, 18);
        cornerPixels[0] = edgePixels[2 * 32 + 2];
        cornerPixels[1] = edgePixels[2 * 32 + 29];
        cornerPixels[2] = edgePixels[15 * 32 + 2];
        cornerPixels[3] = edgePixels[15 * 32 + 29];
        ambientBmp.setPixels(cornerPixels, 0, 2, 0, 0, 2, 2);
        maskedArtCanvas.drawColor(HomeTheme.BG_BASE);
        maskedArtCanvas.drawBitmap(ambientBmp, cornerRect, maskedFullRect, previewPaint);
        previewBounds.set(323 - halfW, 121 - halfH, 323 + halfW, 121 + halfH);
        src.setBounds(previewBounds);
        src.draw(maskedArtCanvas);
        src.setBounds(savedBounds);
        maskedArtPaint.setShader(previewMask);
        maskedArtCanvas.drawRect(0, 0, w, h, maskedArtPaint);
        maskedArtPaint.setShader(verticalMask);
        maskedArtCanvas.drawRect(0, 0, w, h, maskedArtPaint);
        return maskedArtBmp;
    }

    boolean matchesOwner(String owner) {
        return currentShelf != null && Objects.equals(currentShelf.owner, owner);
    }
}
