package com.iyal.tv.launcher;

import android.app.Activity;
import android.graphics.Color;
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
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.HashMap;
import java.util.Map;

/**
 * Exact TV Apps view ("Your apps & channels"):
 *  - Default view: MiniDetails hero (light-weight app title + hint on left, blended app art +
 *    color-matched glow on right), horizontal scrolling 16:9 banner strip with elliptical spotlight
 *    and champagne bevel, plus "My Apps" and "Get More Apps" dark matte action cards directly below.
 *  - Clicking "My Apps" opens the full 5-column installed apps grid (Back returns to strip).
 */
final class HomeAppsOverlay {
    interface Callbacks {
        void onAppFocused(int appIndex);
        void onAppClicked(int appIndex);
        void onAppLongClick(int appIndex);
        void onGetMoreApps();
        void onFullGridChanged(boolean open);
        void onActionScroll(float progress);
        void onNavFocusSound();
    }

    private final Activity activity;
    private final HomeTheme theme;
    private final Callbacks callbacks;
    private final FrameLayout root;

    private static final float HOME_STRIP_SHIFT_DP = 9.75f;
    private static final float HOME_ACTION_TUCK_DP = 47.5f;
    private static final float ACTION_REST_TOP_DP = 224f;
    private static final float ACTION_ROW_GAP_DP = 10f;
    private static final float HEADER_HEIGHT_DP = 24f;
    private static final float CONTENT_TOP_DP = 283f;
    private static final float BEVEL_SHADOW_PAD_DP = 10f;

    // Default horizontal view ("Your apps & channels" — ALSO the peeking row on Home!)
    private final FrameLayout stripPane;
    private final View backdropBg;
    private final FrameLayout artWrap;
    private final FrameLayout glowLayer;
    private final View ambientGlowA;
    private final View ambientGlowB;
    private final LinearLayout metaCol;
    private final LinearLayout actionsMetaCol;
    private final TextView actionsHeader;
    private final TextView actionsTitle;
    private final TextView actionsSubtitle;
    private final LinearLayout contentCol;
    private final ImageView artPreview;
    private final TextView miniTitle;
    private final TextView miniHint;
    private final TextView rowHeader;
    private final View spotlight;
    private final HorizontalScrollView hScroll;
    private final View leftPeekDim;
    private final LinearLayout stripRow;
    private final HorizontalScrollView actionScroll;
    private final View actionLeftPeekDim;
    private final LinearLayout actionRow;
    private View myAppsCard;
    private View getMoreCard;
    private View focusedStripTile;
    private View focusedActionCard;
    private final Map<Integer, View> stripTilesByIdx = new HashMap<>();
    private final HomeSpring actionSpring;
    private final HomeScrollEngine stripScroller;
    private final HomeScrollEngine actionScroller;
    private final HomeExpandingStrip stripExpander;
    private final HomeExpandingStrip actionExpander;
    private int stripStartIndex = 0;
    private int targetStripScrollX = 0;
    private int targetActionScrollX = 0;
    private float floatProgress = 0f;
    private float actionProgress = 0f;
    private boolean actionsFocused = false;
    private boolean lastActionWasMyApps = true;

    // Full 6-column Fire TV "Your Apps & Games" view (pixel-matched to ftv_apps.xml / ftv_apps.png / ftv_yag_scroll.mp4)
    private final FrameLayout fullGridPane;
    private final TextView fullGridTitle;
    private final FrameLayout fullGridTrayHost;
    private final View fullGridTopFade;
    private final ScrollView fullGridScroll;
    private final LinearLayout fullGridRows;
    private final HomeScrollEngine fullGridScroller;
    private int fullGridTileH = 0;
    private int fullGridRowGap = 0;
    private int fullGridScrimH = 0;
    private final Map<Integer, View> gridTilesByIdx = new HashMap<>();

    private boolean useGlowA = true;
    private float spotlightFade = 0f;
    private float lastSpotlightOwnerAlpha = 0f;
    private android.animation.ValueAnimator spotlightFadeAnim;
    private boolean showingFullGrid = false;
    private boolean isTamil = false;
    private boolean builtOnce = false;
    private int lastAppIndex = -1;
    private int lastStripIndex = 0;
    private int lastStripScrollX = 0;
    private View firstStripTile;
    private View firstGridTile;

    HomeAppsOverlay(Activity activity, HomeTheme theme, boolean isTamil, Callbacks callbacks) {
        this.activity = activity;
        this.theme = theme;
        this.callbacks = callbacks;
        this.isTamil = isTamil;

        int sidePad = theme.dp(HomeTheme.SIDE_PAD_DP);

        root = new FrameLayout(activity);
        root.setClipChildren(false);
        root.setClipToPadding(false);
        root.setVisibility(View.VISIBLE);
        root.setAlpha(1f);

        // ============================================================
        // 1. DEFAULT "Your apps & channels" horizontal strip view
        //    (Single shared layer: peeks beneath Home navbar at p=0,
        //     glides smoothly upward 64dp to expanded Apps view at p=1)
        // ============================================================
        stripPane = new FrameLayout(activity);
        stripPane.setClipChildren(false);
        stripPane.setClipToPadding(false);
        root.addView(stripPane, HomeTheme.matchParent());

        // Solid #121212 backdrop that fades in as the Home hero fades out
        backdropBg = new View(activity);
        backdropBg.setBackgroundColor(HomeTheme.BG_BASE);
        backdropBg.setAlpha(0f);
        stripPane.addView(backdropBg, HomeTheme.matchParent());

        // Right-side blended color ambient glow container
        glowLayer = new FrameLayout(activity);
        glowLayer.setAlpha(0f);
        ambientGlowA = new View(activity);
        ambientGlowB = new View(activity);
        ambientGlowB.setAlpha(0f);
        glowLayer.addView(ambientGlowA, HomeTheme.matchParent());
        glowLayer.addView(ambientGlowB, HomeTheme.matchParent());

        // Right-side vivid focused app artwork melted seamlessly into glowLayer.
        // Pre-masked ONCE per app change into a single reusable offscreen bitmap (ZERO saveLayer
        // and ZERO LinearGradient allocations during animations — huge win on Fire TV & Mi TV Stick).
        artWrap = new FrameLayout(activity);
        artWrap.setAlpha(0f);
        artPreview = new ImageView(activity);
        artPreview.setScaleType(ImageView.ScaleType.FIT_XY);
        artPreview.setAlpha(0.92f);
        artWrap.addView(artPreview, HomeTheme.matchParent());

        // Put ambient color glow behind the masked artwork (melts seamlessly with zero edge!)
        stripPane.addView(glowLayer, HomeTheme.matchParent());

        FrameLayout.LayoutParams artLp = new FrameLayout.LayoutParams(
                theme.dp(540), theme.dp(275), Gravity.TOP | Gravity.END);
        artLp.topMargin = theme.dp(72);
        stripPane.addView(artWrap, artLp);

        // Left-side MiniDetails title & hint
        metaCol = new LinearLayout(activity);
        metaCol.setOrientation(LinearLayout.VERTICAL);
        metaCol.setAlpha(0f);
        miniTitle = new TextView(activity);
        miniTitle.setTextColor(HomeTheme.GRAY_50);
        miniTitle.setTextSize(30f);
        miniTitle.setTypeface(theme.fontRegular);
        miniTitle.setSingleLine(true);
        miniTitle.setEllipsize(TextUtils.TruncateAt.END);
        metaCol.addView(miniTitle);

        miniHint = new TextView(activity);
        miniHint.setText(hintText(isTamil));
        miniHint.setTextColor(0xB3DADADA);
        miniHint.setTextSize(12.5f);
        miniHint.setTypeface(theme.fontRegular);
        miniHint.setPadding(0, theme.dp(4), 0, 0);
        metaCol.addView(miniHint);

        FrameLayout.LayoutParams mcLp = new FrameLayout.LayoutParams(
                theme.dp(460), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        mcLp.setMarginStart(sidePad);
        mcLp.topMargin = theme.dp(132);
        stripPane.addView(metaCol, mcLp);

        // Fire TV second-stage header shown when user scrolls down to My Apps / Get More Apps
        actionsMetaCol = new LinearLayout(activity);
        actionsMetaCol.setOrientation(LinearLayout.VERTICAL);
        actionsMetaCol.setAlpha(0f);

        actionsHeader = new TextView(activity);
        actionsHeader.setText(isTamil ? "உங்கள் செயலிகள் & அலைவரிசைகள்" : "Your Apps & Channels");
        actionsHeader.setTextColor(HomeTheme.GRAY_50);
        actionsHeader.setTextSize(14f);
        actionsHeader.setTypeface(theme.fontMedium);
        actionsMetaCol.addView(actionsHeader);

        actionsTitle = new TextView(activity);
        actionsTitle.setText(isTamil ? "எனது செயலிகள்" : "My Apps");
        actionsTitle.setTextColor(HomeTheme.GRAY_50);
        actionsTitle.setTextSize(30f);
        actionsTitle.setTypeface(theme.fontRegular);
        actionsTitle.setPadding(0, theme.dp(16), 0, 0);
        actionsMetaCol.addView(actionsTitle);

        actionsSubtitle = new TextView(activity);
        actionsSubtitle.setText(isTamil ? "உங்கள் அனைத்து செயலிகளையும் காண்க" : "View all of your apps");
        actionsSubtitle.setTextColor(0xB3DADADA);
        actionsSubtitle.setTextSize(13f);
        actionsSubtitle.setTypeface(theme.fontRegular);
        actionsSubtitle.setPadding(0, theme.dp(22), 0, 0);
        actionsMetaCol.addView(actionsSubtitle);

        FrameLayout.LayoutParams amcLp = new FrameLayout.LayoutParams(
                theme.dp(500), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        amcLp.setMarginStart(sidePad);
        amcLp.topMargin = theme.dp(40);
        stripPane.addView(actionsMetaCol, amcLp);

        // Elliptical radial spotlight behind focused tile or action card
        spotlight = new View(activity);
        spotlight.setBackground(new HomeTheme.EllipticalSpotlightDrawable(
                HomeTheme.SPOTLIGHT_CARD_CENTER, HomeTheme.SPOTLIGHT_CARD_EDGE));
        spotlight.setAlpha(0f);
        spotlight.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        stripPane.addView(spotlight, new FrameLayout.LayoutParams(
                theme.dp(320), theme.dp(165), Gravity.TOP | Gravity.START));

        // Vertical stack: section header + horizontal scrolling banner strip + action cards row
        // Exact live Fire TV (ftv_motion_ref.mp4) dimensions at 960x540dp:
        //  - rowHeader:    y = 283..307dp (text bottom at ~303.5dp)
        //  - hScroll:      y = 307..443dp (fixed 136dp outer height, cards vertically centered)
        //  - actionScroll: y = 453..589dp (10dp gap below focused bevel; unfocused card top = 473.75dp)
        int fullW = activity.getResources().getDisplayMetrics().widthPixels - sidePad * 2;
        int initGap = theme.dp(HomeTheme.GRID_GAP_DP);
        int initTileW = (fullW - initGap * (HomeTheme.GRID_COLS - 1)) / HomeTheme.GRID_COLS;
        int initTileH = Math.round(initTileW * 9f / 16f);
        stripExpander = new HomeExpandingStrip(theme);
        stripExpander.configure(initTileW, initTileH, initGap);
        actionExpander = new HomeExpandingStrip(theme);
        actionExpander.configure(initTileW, initTileH, initGap);

        contentCol = new LinearLayout(activity);
        contentCol.setOrientation(LinearLayout.VERTICAL);
        contentCol.setClipChildren(false);
        contentCol.setClipToPadding(false);
        FrameLayout.LayoutParams ccLp = HomeTheme.matchParent();
        ccLp.topMargin = theme.dp(CONTENT_TOP_DP);
        stripPane.addView(contentCol, ccLp);

        rowHeader = new TextView(activity);
        rowHeader.setText(isTamil ? "உங்கள் செயலிகள் & அலைவரிசைகள்" : "Your apps & channels");
        rowHeader.setTextColor(HomeTheme.GRAY_50);
        rowHeader.setTextSize(14f);
        rowHeader.setTypeface(theme.fontMedium);
        rowHeader.setGravity(Gravity.BOTTOM | Gravity.START);
        rowHeader.setIncludeFontPadding(false);
        rowHeader.setPadding(sidePad, 0, sidePad, theme.dp(3.5f));
        rowHeader.setAlpha(0f);
        contentCol.addView(rowHeader, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, theme.dp(HEADER_HEIGHT_DP)));

        // Override native jump-scroll so HomeScrollEngine owns 100% of strip scrolling (400ms tap / 37px/f hold).
        hScroll = new HorizontalScrollView(activity) {
            @Override
            protected int computeScrollDeltaToGetChildRectOnScreen(android.graphics.Rect rect) {
                return 0;
            }
        };
        hScroll.setFocusable(false);
        hScroll.setHorizontalScrollBarEnabled(false);
        hScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        hScroll.setClipChildren(false);
        hScroll.setClipToPadding(false);
        // Exact Fire TV GridConstants: start = 52dp, end = GRID_END_SCROLL (2000dp) so even the
        // very last app anchors flush at 50dp outer / 55dp inner (GridComponentKt$GridItemRow$2.java:148).
        hScroll.setPadding(sidePad, 0, theme.dp(2000), 0);
        stripRow = new LinearLayout(activity);
        stripRow.setOrientation(LinearLayout.HORIZONTAL);
        stripRow.setGravity(Gravity.CENTER_VERTICAL);
        stripRow.setClipChildren(false);
        stripRow.setClipToPadding(false);
        hScroll.addView(stripRow, new HorizontalScrollView.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, stripExpander.outerH()));
        contentCol.addView(hScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, stripExpander.outerH()));

        // Subtle left-edge peek fade over the previous card (matches ftv_motion_ref.mp4 f029: bright & crisp)
        leftPeekDim = new View(activity);
        leftPeekDim.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0x55121212, 0x22121212, 0x00121212}));
        leftPeekDim.setAlpha(0f);
        leftPeekDim.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        FrameLayout.LayoutParams lpdLp = new FrameLayout.LayoutParams(
                theme.dp(46), stripExpander.outerH(), Gravity.TOP | Gravity.START);
        lpdLp.topMargin = theme.dp(CONTENT_TOP_DP + HEADER_HEIGHT_DP);
        stripPane.addView(leftPeekDim, lpdLp);

        // Action cards directly below: "My Apps" & "Get More Apps" using the EXACT SAME
        // HomeExpandingStrip layout-expansion geometry, 5dp bevel, 4dp gap, and 400ms scroll engine!
        actionScroll = new HorizontalScrollView(activity) {
            @Override
            protected int computeScrollDeltaToGetChildRectOnScreen(android.graphics.Rect rect) {
                return 0;
            }
        };
        actionScroll.setFocusable(false);
        actionScroll.setHorizontalScrollBarEnabled(false);
        actionScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        actionScroll.setClipChildren(false);
        actionScroll.setClipToPadding(false);
        actionScroll.setPadding(sidePad, 0, theme.dp(2000), 0);
        actionScroll.setAlpha(1f);

        actionRow = new LinearLayout(activity);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        actionRow.setGravity(Gravity.CENTER_VERTICAL);
        actionRow.setClipChildren(false);
        actionRow.setClipToPadding(false);
        actionScroll.addView(actionRow, new HorizontalScrollView.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, actionExpander.outerH()));
        LinearLayout.LayoutParams asLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, actionExpander.outerH());
        asLp.topMargin = theme.dp(ACTION_ROW_GAP_DP);
        contentCol.addView(actionScroll, asLp);
        rebuildActionCards(isTamil);

        // Subtle left-edge peek dim over My Apps when Get More Apps is focused (ftv_motion_ref.mp4 f103)
        actionLeftPeekDim = new View(activity);
        actionLeftPeekDim.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0x55121212, 0x22121212, 0x00121212}));
        actionLeftPeekDim.setAlpha(0f);
        actionLeftPeekDim.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        FrameLayout.LayoutParams alpdLp = new FrameLayout.LayoutParams(
                theme.dp(46), actionExpander.outerH(), Gravity.TOP | Gravity.START);
        alpdLp.topMargin = theme.dp(ACTION_REST_TOP_DP);
        stripPane.addView(actionLeftPeekDim, alpdLp);

        stripScroller = new HomeScrollEngine(theme, false, new HomeScrollEngine.Sink() {
            @Override public int getOffset() { return hScroll.getScrollX(); }
            @Override public void setOffset(int offset) {
                hScroll.scrollTo(offset, 0);
                float detailsAlpha = HomeTheme.clamp01((floatProgress - 0.16f) / 0.64f);
                float upperKeep = 1f - HomeTheme.clamp01(actionProgress / 0.44f);
                leftPeekDim.setAlpha(detailsAlpha * upperKeep
                        * HomeTheme.clamp01(offset / (float) Math.max(1, theme.dp(24))));
            }
        });
        actionScroller = new HomeScrollEngine(theme, false, new HomeScrollEngine.Sink() {
            @Override public int getOffset() { return actionScroll.getScrollX(); }
            @Override public void setOffset(int offset) {
                actionScroll.scrollTo(offset, 0);
                float actVis = HomeTheme.clamp01((actionProgress - 0.50f) / 0.44f)
                        * HomeTheme.clamp01((floatProgress - 0.16f) / 0.64f);
                actionLeftPeekDim.setAlpha(actVis * HomeTheme.clamp01(offset / (float) Math.max(1, theme.dp(24))));
            }
        });
        actionSpring = new HomeSpring(new HomeSpring.Listener() {
            @Override public void onUpdate(float progress) {
                actionProgress = progress;
                applyCombinedTransforms();
                callbacks.onActionScroll(progress);
            }
            @Override public void onSettled(float target) {
                actionProgress = target;
                applyCombinedTransforms();
                callbacks.onActionScroll(target);
            }
        });

        // ============================================================
        // 2. EXACT Fire TV "Your Apps & Games" screen (from ftv_apps.xml + ftv_apps.png + ftv_yag_scroll.mp4):
        //    - Background #1A1A1A flat -> 105.5dp bottom fade scrim (#000A0A0A -> #F00B0C0B)
        //    - FIXED centered title 30sp Light/Regular, #F0F0F0, top=34dp
        //    - FIXED 6-col pinned tray (#2A2A2A, radius 4.5dp, pad 26dp ALL sides) at top=96dp
        //    - ONLY overflow rows below the pinned tray scroll vertically inside fullGridScroll
        //    - Tiles 131.5x74dp (16:9), H=4dp, V=4dp, centered focus scale=1.32x
        //    - Centered bottom hint at bottomMargin=29dp over the fade scrim
        // ============================================================
        int trayMargin = Math.round(49.5f * theme.d);
        int yagCols = HomeTheme.PINNED_COUNT;
        int trayW = activity.getResources().getDisplayMetrics().widthPixels - trayMargin * 2;
        int trayPad = theme.dp(26);
        int yagGap = theme.dp(HomeTheme.GRID_GAP_DP);
        int yagTileW = (trayW - trayPad * 2 - yagGap * (yagCols - 1)) / yagCols;
        int yagTileH = Math.round(yagTileW * 9f / 16f);
        this.fullGridTileH = yagTileH;
        this.fullGridRowGap = yagGap;
        int trayH = trayPad * 2 + yagTileH;
        int headerBandH = theme.dp(96) + trayH;
        this.fullGridScrimH = Math.round(105.5f * theme.d);

        fullGridPane = new FrameLayout(activity);
        fullGridPane.setBackgroundColor(0xFF1A1A1A);
        fullGridPane.setClipChildren(false);
        fullGridPane.setClipToPadding(false);
        fullGridPane.setVisibility(View.GONE);
        root.addView(fullGridPane, HomeTheme.matchParent());

        // Scrollable overflow rows viewport BELOW the fixed pinned tray.
        // Return 0 from computeScrollDeltaToGetChildRectOnScreen so our 260ms animator owns scrolling.
        fullGridScroll = new ScrollView(activity) {
            @Override
            protected int computeScrollDeltaToGetChildRectOnScreen(android.graphics.Rect rect) {
                return 0;
            }
        };
        fullGridScroll.setFocusable(false);
        fullGridScroll.setVerticalScrollBarEnabled(false);
        fullGridScroll.setSmoothScrollingEnabled(false);
        fullGridScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        fullGridScroll.setClipChildren(true);
        fullGridScroll.setClipToPadding(false);
        fullGridScroll.setOnScrollChangeListener((v, sx, sy, osx, osy) -> updateTopFade(sy));
        fullGridScroller = new HomeScrollEngine(theme, true, new HomeScrollEngine.Sink() {
            @Override public int getOffset() { return fullGridScroll.getScrollY(); }
            @Override public void setOffset(int offset) {
                fullGridScroll.scrollTo(0, offset);
                updateTopFade(offset);
            }
        });
        fullGridRows = new LinearLayout(activity);
        fullGridRows.setOrientation(LinearLayout.VERTICAL);
        fullGridRows.setClipChildren(false);
        fullGridRows.setClipToPadding(false);
        // 26dp top padding leaves exact Fire TV gap below tray AND room for Row 1's 1.32x bevel overhang.
        fullGridRows.setPadding(trayMargin, theme.dp(26), trayMargin, fullGridScrimH + theme.dp(32));
        fullGridScroll.addView(fullGridRows, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        FrameLayout.LayoutParams gsLp = HomeTheme.matchParent();
        gsLp.topMargin = headerBandH;
        fullGridPane.addView(fullGridScroll, gsLp);

        // Subtle mask directly under the fixed tray edge (26dp covers the paddingTop gap cleanly so
        // scrolled-off rows never leave a hard cut-off sliver peeking under the pinned tray).
        fullGridTopFade = new View(activity);
        fullGridTopFade.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF1A1A1A, 0xFC1A1A1A, 0x001A1A1A}));
        fullGridTopFade.setAlpha(0f);
        fullGridTopFade.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        FrameLayout.LayoutParams tfLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, theme.dp(26), Gravity.TOP);
        tfLp.topMargin = headerBandH;
        fullGridPane.addView(fullGridTopFade, tfLp);

        // Fixed top header band (#1A1A1A) containing Title + Pinned 6-col Tray (drawn ABOVE scrolled rows;
        // at scrollY==0 fullGridScroll lifts slightly so Row 1's focused bevel overlaps the tray like stock Fire TV).
        FrameLayout headerBand = new FrameLayout(activity);
        headerBand.setBackgroundColor(0xFF1A1A1A);
        headerBand.setClipChildren(false);
        headerBand.setClipToPadding(false);
        fullGridPane.addView(headerBand, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, headerBandH, Gravity.TOP));
        fullGridScroll.setClipChildren(false);
        fullGridScroll.setTranslationZ(2f * theme.d);
        fullGridTopFade.setTranslationZ(1f * theme.d);

        fullGridTitle = new TextView(activity);
        fullGridTitle.setText(isTamil ? "உங்கள் செயலிகள் & விளையாட்டுகள்" : "Your Apps & Games");
        fullGridTitle.setTextColor(HomeTheme.GRAY_50);
        fullGridTitle.setTextSize(30f);
        android.graphics.Typeface titleLight;
        try {
            titleLight = android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL);
        } catch (Exception e) {
            titleLight = theme.fontRegular;
        }
        fullGridTitle.setTypeface(titleLight);
        fullGridTitle.setGravity(Gravity.CENTER);
        fullGridTitle.setIncludeFontPadding(false);
        FrameLayout.LayoutParams fgtLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        fgtLp.topMargin = theme.dp(34);
        headerBand.addView(fullGridTitle, fgtLp);

        fullGridTrayHost = new FrameLayout(activity);
        fullGridTrayHost.setClipChildren(false);
        fullGridTrayHost.setClipToPadding(false);
        FrameLayout.LayoutParams thLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, trayH, Gravity.TOP);
        thLp.topMargin = theme.dp(96);
        thLp.leftMargin = trayMargin;
        thLp.rightMargin = trayMargin;
        headerBand.addView(fullGridTrayHost, thLp);

        // Exact Fire TV bottom fade scrim (y = 434.5..540dp -> height 105.5dp)
        View yagScrim = new View(activity);
        GradientDrawable scrimGrad = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x000A0A0A, 0x880D0D0D, 0xE60B0C0B, 0xF50B0C0B});
        yagScrim.setBackground(scrimGrad);
        yagScrim.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        yagScrim.setTranslationZ(4f * theme.d);
        fullGridPane.addView(yagScrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, fullGridScrimH, Gravity.BOTTOM));

        TextView yagHint = new TextView(activity);
        yagHint.setTag("yag_hint");
        yagHint.setText(yagHintText(isTamil));
        yagHint.setTextColor(HomeTheme.GRAY_50);
        yagHint.setTextSize(14f);
        yagHint.setTypeface(theme.fontRegular);
        yagHint.setGravity(Gravity.CENTER);
        yagHint.setTranslationZ(5f * theme.d);
        FrameLayout.LayoutParams yhLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        yhLp.bottomMargin = theme.dp(29);
        fullGridPane.addView(yagHint, yhLp);
    }

    FrameLayout view() { return root; }
    View firstApp() { return showingFullGrid ? firstGridTile : firstStripTile; }
    View firstStripTile() { return firstStripTile; }
    View tileAt(int appIndex) {
        return showingFullGrid ? gridTilesByIdx.get(appIndex) : stripTilesByIdx.get(appIndex);
    }
    boolean hasBuilt() { return builtOnce; }
    boolean isShowingFullGrid() { return showingFullGrid; }
    boolean isInActionsView() { return actionsFocused || actionProgress > 0.3f; }
    boolean isStripTile(View v) { return v != null && v.getParent() == stripRow; }

    boolean shouldThrottleKey(KeyEvent event) {
        if (showingFullGrid) return fullGridScroller.shouldConsumeKey(event);
        if (actionsFocused) return actionScroller.shouldConsumeKey(event);
        return stripScroller.shouldConsumeKey(event);
    }

    void exitActionsToStrip() {
        actionsFocused = false;
        focusedActionCard = null;
        actionExpander.clearFocus(true);
        scrollActionsTo(0);
        actionSpring.animateTo(0f);
        View t = restoreFocusTarget();
        if (t != null) t.requestFocus();
    }

    void resetActionScroll() {
        actionsFocused = false;
        focusedActionCard = null;
        actionProgress = 0f;
        targetActionScrollX = 0;
        actionScroller.snapTo(0);
        actionLeftPeekDim.setAlpha(0f);
        actionExpander.clearFocus(false);
        actionSpring.snapTo(0f);
        applyCombinedTransforms();
        callbacks.onActionScroll(0f);
    }

    void saveScroll() {
        lastStripScrollX = targetStripScrollX;
        stripExpander.clearFocus(true);
        int stripPos = Math.max(0, lastStripIndex - stripStartIndex);
        int restX = stripExpander.baseLeft(stripPos);
        if (Math.abs(hScroll.getScrollX() - restX) > 1) {
            targetStripScrollX = restX;
            lastStripScrollX = restX;
            stripScroller.scrollTo(restX, true);
        }
    }

    View restoreFocusTarget() {
        if (showingFullGrid) return firstGridTile;
        View t = stripTilesByIdx.get(lastStripIndex);
        if (t == null) t = firstStripTile;
        int stripPos = Math.max(0, lastStripIndex - stripStartIndex);
        final int targetX = stripExpander.baseLeft(stripPos);
        if (Math.abs(hScroll.getScrollX() - targetX) > theme.dp(4f)) {
            targetStripScrollX = targetX;
            lastStripScrollX = targetX;
            stripScroller.snapTo(targetX);
        }
        return t;
    }

    void applyFloat(float progress) {
        floatProgress = progress;
        if (showingFullGrid) {
            root.setTranslationY(0f);
            root.setAlpha(1f);
            backdropBg.setAlpha(1f);
            contentCol.setTranslationY(0f);
            actionsMetaCol.setAlpha(0f);
            return;
        }
        applyCombinedTransforms();
    }

    private void applyCombinedTransforms() {
        if (showingFullGrid) return;
        float clamped = HomeTheme.clamp01(floatProgress);
        float ap = HomeTheme.clamp01(actionProgress);
        float bgAlpha = HomeTheme.clamp01(clamped / 0.55f);
        float detailsAlpha = HomeTheme.clamp01((clamped - 0.16f) / 0.64f);
        // Gate hero title & artwork until the sliding navbar pill clears the hero band (p > 0.48)
        // so cyan banner art / text never bleeds behind the dock on HOME <-> STRIP.
        float heroDetailsAlpha = HomeTheme.clamp01((clamped - 0.48f) / 0.52f);
        // Non-overlapping crossfade between Strip (ap: 0..0.44) and My Apps (ap: 0.50..0.94)
        // so "Send Files To TV" and "My Apps" never overlap mid-transition.
        float upperKeep = 1f - HomeTheme.clamp01(ap / 0.44f);
        float actMetaAlpha = detailsAlpha * HomeTheme.clamp01((ap - 0.50f) / 0.44f);

        root.setTranslationY(0f);
        backdropBg.setAlpha(Math.max(bgAlpha, actMetaAlpha));
        artWrap.setAlpha(heroDetailsAlpha * upperKeep);
        glowLayer.setAlpha(heroDetailsAlpha * upperKeep);
        metaCol.setAlpha(heroDetailsAlpha * upperKeep);
        metaCol.setTranslationY((1f - heroDetailsAlpha) * theme.dp(16) - ap * theme.dp(42));

        actionsMetaCol.setAlpha(actMetaAlpha);
        actionsMetaCol.setTranslationY((1f - ap) * theme.dp(32));

        rowHeader.setAlpha(detailsAlpha * upperKeep);
        hScroll.setAlpha(upperKeep);
        hScroll.setTranslationZ(ap < 0.2f ? 4f * theme.d : 0f);
        float stripPeekFade = HomeTheme.clamp01(hScroll.getScrollX() / (float) Math.max(1, theme.dp(24)));
        leftPeekDim.setAlpha(detailsAlpha * upperKeep * stripPeekFade);
        // Keep My Apps / Get More Apps visible underneath the peeking Home strip (ftv_motion_ref.mp4 f000).
        actionScroll.setAlpha(1f);
        actionScroll.setTranslationZ(ap >= 0.2f ? 4f * theme.d : 0f);
        float actPeekFade = HomeTheme.clamp01(actionScroll.getScrollX() / (float) Math.max(1, theme.dp(24)));
        actionLeftPeekDim.setAlpha(actMetaAlpha * actPeekFade);

        // Exact Fire TV vertical positions (ftv_motion_ref.mp4):
        //  - HOME (p=0):  strip = 337.5..432dp, My Apps = 436..530.5dp (4dp below strip)
        //  - APPS (p=1):  strip outer = 307..443dp, My Apps top = 473.75dp (30.75dp below bevel)
        //  - MY APPS:     My Apps outer = 224..360dp (234x136dp, centered with Get More Apps)
        float baseShift = (1f - clamped) * theme.dp(HOME_STRIP_SHIFT_DP);
        float actionTuck = -(1f - clamped) * theme.dp(HOME_ACTION_TUCK_DP);
        actionScroll.setTranslationY(actionTuck);

        float contentTop = contentCol.getTop() > 0 ? contentCol.getTop() : theme.dp(CONTENT_TOP_DP);
        float actScrollTop = actionScroll.getTop() > 0
                ? actionScroll.getTop()
                : theme.dp(HEADER_HEIGHT_DP) + stripExpander.outerH() + theme.dp(ACTION_ROW_GAP_DP);
        float actionShift = -ap * (contentTop + actScrollTop - theme.dp(ACTION_REST_TOP_DP));
        contentCol.setTranslationY(baseShift + actionShift);

        if ((focusedStripTile != null || focusedActionCard != null) && spotlightFade > 0.01f) {
            syncSpotlightPosition();
        }
        applySpotlightAlpha();
    }

    void setActive(boolean active) {
        root.setDescendantFocusability(active
                ? ViewGroup.FOCUS_AFTER_DESCENDANTS
                : ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        if (active) {
            stripPane.setDescendantFocusability(showingFullGrid
                    ? ViewGroup.FOCUS_BLOCK_DESCENDANTS : ViewGroup.FOCUS_AFTER_DESCENDANTS);
            fullGridPane.setDescendantFocusability(showingFullGrid
                    ? ViewGroup.FOCUS_AFTER_DESCENDANTS : ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        } else {
            stripExpander.stop();
            actionExpander.stop();
        }
    }

    void syncLocale(boolean isTamil) {
        this.isTamil = isTamil;
        miniHint.setText(hintText(isTamil));
        rowHeader.setText(isTamil ? "உங்கள் செயலிகள் & அலைவரிசைகள்" : "Your apps & channels");
        actionsHeader.setText(isTamil ? "உங்கள் செயலிகள் & அலைவரிசைகள்" : "Your Apps & Channels");
        updateActionsMeta(lastActionWasMyApps, false);
        fullGridTitle.setText(isTamil ? "உங்கள் செயலிகள் & விளையாட்டுகள்" : "Your Apps & Games");
        View hint = fullGridPane.findViewWithTag("yag_hint");
        if (hint instanceof TextView) ((TextView) hint).setText(yagHintText(isTamil));
        rebuildActionCards(isTamil);
    }

    void showMoveHint(boolean moving, boolean isTamil) {
        String txt = moving
                ? (isTamil
                    ? "திசை பொத்தான்களால் நகர்த்தவும் · OK சேமிக்க · Back ரத்து செய்ய"
                    : "Use D-pad to move · Press OK to drop · Back to cancel")
                : hintText(isTamil);
        miniHint.setText(txt);
        View yag = fullGridPane.findViewWithTag("yag_hint");
        if (yag instanceof TextView) {
            ((TextView) yag).setText(moving ? txt : yagHintText(isTamil));
        }
    }

    void clearSpotlight() {
        focusedStripTile = null;
        focusedActionCard = null;
        cancelSpotlightFade();
        spotlightFade = 0f;
        lastSpotlightOwnerAlpha = 0f;
        spotlight.animate().cancel();
        spotlight.setAlpha(0f);
    }

    void fadeSpotlightOut() {
        focusedStripTile = null;
        focusedActionCard = null;
        spotlight.animate().cancel();
        animateSpotlightFade(0f, 120L);
    }

    void closeFullGridToStrip() {
        showingFullGrid = false;
        stripPane.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        stripPane.setVisibility(View.VISIBLE);
        View restore = restoreFocusTarget();
        if (restore != null) restore.requestFocus();
        fullGridPane.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        fullGridPane.setVisibility(View.GONE);
        callbacks.onFullGridChanged(false);
        stripPane.post(() -> {
            View target = restoreFocusTarget();
            if (target != null) target.requestFocus();
        });
    }

    void closeFullGridHidden() {
        fullGridScroller.cancel();
        showingFullGrid = false;
        fullGridPane.animate().cancel();
        fullGridPane.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        fullGridPane.setVisibility(View.GONE);
        stripPane.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        stripPane.setVisibility(View.VISIBLE);
        callbacks.onFullGridChanged(false);
    }

    void openFullGrid() {
        openFullGrid(0, null);
    }

    void openFullGrid(int focusIndex, Runnable onReady) {
        stripExpander.stop();
        actionExpander.stop();
        resetActionScroll();
        showingFullGrid = true;
        callbacks.onFullGridChanged(true);
        fullGridPane.animate().cancel();
        fullGridPane.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        fullGridPane.setVisibility(View.VISIBLE);
        fullGridPane.setAlpha(0f);
        View target = gridTilesByIdx.get(focusIndex);
        if (target == null) target = firstGridTile;
        if (target != null) target.requestFocus();
        stripPane.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        stripPane.setVisibility(View.GONE);
        fullGridPane.animate().alpha(1f).setDuration(180).setInterpolator(HomeTheme.EASE).start();
        final int targetIdx = focusIndex;
        fullGridPane.post(() -> {
            View t = gridTilesByIdx.get(targetIdx);
            if (t == null) t = firstGridTile;
            if (t != null) t.requestFocus();
            scrollOverflowForApp(targetIdx, false);
            if (onReady != null) onReady.run();
        });
    }

    private void updateTopFade(int scrollY) {
        float fade = HomeTheme.clamp01(scrollY / (float) Math.max(1, theme.dp(8)));
        fullGridTopFade.setAlpha(fade);
        // Allow Row 1's focused bevel to cleanly overlap the pinned tray edge at scrollY == 0
        // (matching stock Fire TV f0036); clip strictly beneath the tray once scrolled.
        boolean atTop = scrollY <= 1;
        fullGridScroll.setClipChildren(!atTop);
        fullGridScroll.setTranslationZ(atTop ? 2f * theme.d : 0f);
    }

    void scrollOverflowForApp(int appIdx, boolean animate) {
        int yagCols = HomeTheme.PINNED_COUNT;
        int targetY;
        if (appIdx < yagCols) {
            targetY = 0;
        } else {
            int overflowRow = (appIdx / yagCols) - 1;
            int rowStride = fullGridTileH + fullGridRowGap;
            int viewH = fullGridScroll.getHeight();
            if (viewH <= 0) return;
            int maxScroll = Math.max(0, fullGridRows.getHeight() - viewH);
            // Match Fire TV ftv_yag_scroll.mp4 (f0036, f0061, f0086):
            // Row 1 & Row 2 stay at scrollY=0; deeper rows snap exact top of (overflowRow - 1)
            // directly under the tray paddingTop so no hard half-clipped sliver peeks through.
            if (overflowRow <= 1) {
                targetY = 0;
            } else {
                targetY = Math.max(0, Math.min(maxScroll, (overflowRow - 1) * rowStride));
            }
        }
        fullGridScroller.scrollTo(targetY, animate);
    }

    void rebuild(AppAdapter adapter) {
        stripExpander.clear();
        stripRow.removeAllViews();
        fullGridTrayHost.removeAllViews();
        fullGridRows.removeAllViews();
        stripTilesByIdx.clear();
        gridTilesByIdx.clear();
        firstStripTile = null;
        firstGridTile = null;

        int total = adapter.appCount();
        int fullW = activity.getResources().getDisplayMetrics().widthPixels - theme.dp(HomeTheme.SIDE_PAD_DP * 2);
        int gap = theme.dp(HomeTheme.GRID_GAP_DP);
        int cols = HomeTheme.GRID_COLS;
        int tileW = (fullW - gap * (cols - 1)) / cols;
        int tileH = Math.round(tileW * 9f / 16f);
        stripExpander.configure(tileW, tileH, gap);

        // 1. Horizontal scrolling strip ("Your apps & channels" — skip the 6 pinned dock apps)
        builtOnce = true;
        int start = total > HomeTheme.PINNED_COUNT ? HomeTheme.PINNED_COUNT : 0;
        stripStartIndex = start;
        lastStripIndex = total > 0 ? Math.max(start, Math.min(total - 1, lastStripIndex)) : 0;
        for (int i = start; i < total; i++) {
            final int appIdx = i;
            final int stripPos = i - start;
            View c = makeExpandingStripCard(adapter, appIdx, stripPos);
            c.setId(View.generateViewId());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(tileW, tileH);
            if (i > start) lp.setMarginStart(gap);
            stripRow.addView(c, lp);
            stripTilesByIdx.put(i, c);
            if (i == start) firstStripTile = c;
            if (myAppsCard != null) c.setNextFocusDownId(myAppsCard.getId());
        }
        stripExpander.clearFocus(false);
        if (stripRow.getHeight() != stripExpander.outerH() && stripRow.getLayoutParams() != null) {
            stripRow.getLayoutParams().height = stripExpander.outerH();
        }

        // Link horizontal strip endpoints cleanly
        for (int i = 0; i < stripRow.getChildCount(); i++) {
            View v = stripRow.getChildAt(i);
            v.setNextFocusLeftId(i > 0 ? stripRow.getChildAt(i - 1).getId() : v.getId());
            v.setNextFocusRightId(i < stripRow.getChildCount() - 1 ? stripRow.getChildAt(i + 1).getId() : v.getId());
        }
        if (myAppsCard != null && firstStripTile != null) {
            myAppsCard.setNextFocusUpId(firstStripTile.getId());
        }
        if (getMoreCard != null && firstStripTile != null) {
            getMoreCard.setNextFocusUpId(firstStripTile.getId());
        }

        // 2. Exact Fire TV "Your Apps & Games" tray + 6-col grid (from ftv_apps.xml + ftv_apps.png)
        int yagCols = HomeTheme.PINNED_COUNT;
        int trayMargin = Math.round(49.5f * theme.d);
        int trayW = activity.getResources().getDisplayMetrics().widthPixels - trayMargin * 2;
        int trayPad = theme.dp(26);
        int yagAvailW = trayW - trayPad * 2;
        int yagGap = theme.dp(HomeTheme.GRID_GAP_DP);
        int yagTileW = (yagAvailW - yagGap * (yagCols - 1)) / yagCols;
        int yagTileH = Math.round(yagTileW * 9f / 16f);

        // Top rounded pinned dock tray (#2A2A2A, radius 4.5dp, pad 26dp all sides) — FIXED above scrolling rows
        int pinnedCount = Math.min(yagCols, total);
        if (pinnedCount > 0) {
            LinearLayout tray = new LinearLayout(activity);
            tray.setOrientation(LinearLayout.HORIZONTAL);
            tray.setClipChildren(false);
            tray.setClipToPadding(false);
            tray.setPadding(trayPad, trayPad, trayPad, trayPad);
            GradientDrawable trayBg = new GradientDrawable();
            trayBg.setColor(HomeTheme.GRAY_700);
            trayBg.setCornerRadius(4.5f * theme.d);
            tray.setBackground(trayBg);
            fullGridTrayHost.addView(tray, HomeTheme.matchParent());

            for (int i = 0; i < yagCols; i++) {
                if (i < pinnedCount) {
                    View c = HomeAppGrid.makeBannerCard(activity, theme, adapter, i, false,
                            false, HomeAppGrid.YAG_FOCUS_SCALE,
                            (appIdx, v, h) -> {
                                callbacks.onAppFocused(appIdx);
                                scrollOverflowForApp(appIdx, true);
                            },
                            callbacks::onAppClicked,
                            callbacks::onAppLongClick);
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(yagTileW, yagTileH);
                    if (i > 0) lp.setMarginStart(yagGap);
                    tray.addView(c, lp);
                    gridTilesByIdx.put(i, c);
                    if (i == 0) firstGridTile = c;
                } else {
                    LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(yagTileW, yagTileH);
                    sp.setMarginStart(yagGap);
                    tray.addView(new View(activity), sp);
                }
            }
        }

        // Remaining installed apps aligned cleanly in 6 columns inside fullGridScroll (H=4dp, V=4dp)
        LinearLayout row = null;
        int col = 0;
        for (int i = yagCols; i < total; i++) {
            if (col == 0) {
                row = HomeAppGrid.makeGridRow(theme, activity, yagGap);
                row.setPadding(trayPad, 0, trayPad, 0);
                fullGridRows.addView(row);
            }
            View c = HomeAppGrid.makeBannerCard(activity, theme, adapter, i, false,
                    false, HomeAppGrid.YAG_FOCUS_SCALE,
                    (appIdx, v, h) -> {
                        callbacks.onAppFocused(appIdx);
                        scrollOverflowForApp(appIdx, true);
                    },
                    callbacks::onAppClicked,
                    callbacks::onAppLongClick);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, yagTileH, 1f);
            if (col > 0) lp.setMarginStart(yagGap);
            row.addView(c, lp);
            gridTilesByIdx.put(i, c);
            col = (col + 1) % yagCols;
        }
        if (row != null && col > 0) {
            while (col < yagCols) {
                View placeholder = new View(activity);
                GradientDrawable phBg = new GradientDrawable();
                phBg.setColor(0xFF252525);
                phBg.setCornerRadius(HomeTheme.CARD_RADIUS_DP * theme.d);
                placeholder.setBackground(phBg);
                placeholder.setFocusable(false);
                LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, yagTileH, 1f);
                sp.setMarginStart(yagGap);
                row.addView(placeholder, sp);
                col++;
            }
        }

        // Wire deterministic 6-column D-pad focus graph across pinned tray + grid rows
        for (int i = 0; i < total; i++) {
            View v = gridTilesByIdx.get(i);
            if (v == null) continue;
            if (v.getId() == View.NO_ID) v.setId(View.generateViewId());
        }
        for (int i = 0; i < total; i++) {
            View v = gridTilesByIdx.get(i);
            if (v == null) continue;
            int colIdx = i % yagCols;
            int leftIdx = colIdx > 0 ? i - 1 : i;
            int rightIdx = (colIdx < yagCols - 1 && i + 1 < total) ? i + 1 : i;
            int upIdx = i >= yagCols ? i - yagCols : i;
            int downIdx = i + yagCols < total ? i + yagCols : i;
            View lv = gridTilesByIdx.get(leftIdx);
            View rv = gridTilesByIdx.get(rightIdx);
            View uv = gridTilesByIdx.get(upIdx);
            View dv = gridTilesByIdx.get(downIdx);
            if (lv != null) v.setNextFocusLeftId(lv.getId());
            if (rv != null) v.setNextFocusRightId(rv.getId());
            if (uv != null) v.setNextFocusUpId(uv.getId());
            if (dv != null) v.setNextFocusDownId(dv.getId());
        }

        if (total > 0) {
            updateMiniDetails(adapter, lastStripIndex, false);
        }
    }

    private View makeExpandingStripCard(AppAdapter adapter, int appIdx, int stripPos) {
        FrameLayout outer = new FrameLayout(activity);
        outer.setFocusable(true);
        outer.setClickable(true);
        outer.setLongClickable(true);
        outer.setClipChildren(false);
        outer.setClipToPadding(false);

        FrameLayout surface = HomeAppGrid.buildSharpBannerSurface(
                activity, theme, adapter, appIdx, HomeTheme.CARD_RADIUS_DP * theme.d, true);
        outer.addView(surface, HomeTheme.matchParent());

        int shadowPad = theme.dp(BEVEL_SHADOW_PAD_DP);
        int outerW = stripExpander.outerW();
        int outerH = stripExpander.outerH();
        int expandTop = (outerH - stripExpander.tileH()) / 2;
        HomeExpandingStrip.LiveBevelDrawable bevelDrawable = stripExpander.createBevelDrawable(
                HomeTheme.BEVEL_OUTER_RADIUS_DP * theme.d,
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

        stripExpander.add(outer, surface, bevelView, bevelDrawable);

        LinearInterpolator linear = new LinearInterpolator();
        outer.setOnFocusChangeListener((v, f) -> {
            if (f) {
                boolean wasActionsFocused = actionsFocused;
                View prevStrip = focusedStripTile;
                lastStripIndex = appIdx;
                focusedActionCard = null;
                focusedStripTile = v;
                if (actionsFocused || actionSpring.target() > 0.5f) {
                    actionsFocused = false;
                    actionExpander.clearFocus(true);
                    scrollActionsTo(0);
                    actionSpring.animateTo(0f);
                }
                if (myAppsCard != null) myAppsCard.setNextFocusUpId(v.getId());
                if (getMoreCard != null) getMoreCard.setNextFocusUpId(v.getId());
                stripExpander.setFocusedIndex(stripPos, true);
                updateMiniDetails(adapter, appIdx, true);
                int tx = scrollStripToIndex(stripPos);
                moveSpotlightTo(v, tx);
                // Play manual tick ONLY for horizontal strip <-> strip moves (HorizontalScrollView
                // swallows LEFT/RIGHT; HOME->strip and My Apps->strip already play natively).
                if (prevStrip != null && prevStrip != v && !wasActionsFocused) {
                    callbacks.onNavFocusSound();
                }
                callbacks.onAppFocused(appIdx);
            } else {
                v.post(() -> {
                    if (!stripRow.hasFocus()) stripExpander.clearFocus(true);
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
        outer.setOnClickListener(v -> callbacks.onAppClicked(appIdx));
        outer.setOnLongClickListener(v -> {
            callbacks.onAppLongClick(appIdx);
            return true;
        });
        return outer;
    }

    private void rebuildActionCards(boolean isTamil) {
        actionExpander.clear();
        actionRow.removeAllViews();
        int fullW = activity.getResources().getDisplayMetrics().widthPixels - theme.dp(HomeTheme.SIDE_PAD_DP * 2);
        int gap = theme.dp(HomeTheme.GRID_GAP_DP);
        int cardW = (fullW - gap * (HomeTheme.GRID_COLS - 1)) / HomeTheme.GRID_COLS;
        int cardH = Math.round(cardW * 9f / 16f);
        actionExpander.configure(cardW, cardH, gap);

        myAppsCard = makeActionCard(isTamil ? "எனது செயலிகள்" : "My Apps", true, 0, this::openFullGrid);
        myAppsCard.setId(View.generateViewId());
        actionRow.addView(myAppsCard, new LinearLayout.LayoutParams(cardW, cardH));

        getMoreCard = makeActionCard(isTamil ? "மேலும் செயலிகள் பெறு" : "Get More Apps", false, 1, callbacks::onGetMoreApps);
        getMoreCard.setId(View.generateViewId());
        LinearLayout.LayoutParams gmLp = new LinearLayout.LayoutParams(cardW, cardH);
        gmLp.setMarginStart(gap);
        actionRow.addView(getMoreCard, gmLp);

        myAppsCard.setNextFocusLeftId(myAppsCard.getId());
        myAppsCard.setNextFocusRightId(getMoreCard.getId());
        myAppsCard.setNextFocusDownId(myAppsCard.getId());
        getMoreCard.setNextFocusLeftId(myAppsCard.getId());
        getMoreCard.setNextFocusRightId(getMoreCard.getId());
        getMoreCard.setNextFocusDownId(getMoreCard.getId());
        actionExpander.clearFocus(false);
    }

    private View makeActionCard(String label, boolean isMyApps, int actionPos, Runnable onClick) {
        FrameLayout outer = new FrameLayout(activity);
        outer.setFocusable(true);
        outer.setClickable(true);
        outer.setClipChildren(false);
        outer.setClipToPadding(false);

        GradientDrawable restBg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{HomeTheme.SETTINGS_CARD_TOP, HomeTheme.SETTINGS_CARD_BOT});
        restBg.setCornerRadius(HomeTheme.CARD_RADIUS_DP * theme.d);
        restBg.setStroke(Math.max(1, theme.dp(0.8f)), 0x16FFFFFF);
        GradientDrawable focusBg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF525252, 0xFF333333});
        focusBg.setCornerRadius(HomeTheme.CARD_RADIUS_DP * theme.d);
        focusBg.setStroke(0, 0);

        FrameLayout surface = new FrameLayout(activity);
        TextView tv = new TextView(activity);
        tv.setText(label);
        tv.setTextColor(HomeTheme.GRAY_50);
        tv.setTextSize(11.8f);
        tv.setTypeface(theme.fontMedium);
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(restBg);
        surface.addView(tv, HomeTheme.matchParent());
        outer.addView(surface, HomeTheme.matchParent());

        int shadowPad = theme.dp(BEVEL_SHADOW_PAD_DP);
        int outerW = actionExpander.outerW();
        int outerH = actionExpander.outerH();
        int expandTop = (outerH - actionExpander.tileH()) / 2;
        HomeExpandingStrip.LiveBevelDrawable bevelDrawable = actionExpander.createBevelDrawable(
                HomeTheme.BEVEL_OUTER_RADIUS_DP * theme.d,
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

        actionExpander.add(outer, surface, bevelView, bevelDrawable);

        LinearInterpolator linear = new LinearInterpolator();
        outer.setOnFocusChangeListener((v, f) -> {
            tv.setBackground(f ? focusBg : restBg);
            if (f) {
                boolean wasActionsFocused = actionsFocused;
                boolean switchedAction = lastActionWasMyApps != isMyApps;
                focusedStripTile = null;
                focusedActionCard = v;
                boolean animateMeta = wasActionsFocused && switchedAction;
                actionsFocused = true;
                stripExpander.clearFocus(true);
                actionExpander.setFocusedIndex(actionPos, true);
                updateActionsMeta(isMyApps, animateMeta);
                // Play manual tick ONLY for horizontal My Apps <-> Get More Apps moves;
                // vertical strip -> My Apps already plays NAVIGATION_DOWN via ViewRootImpl.
                if (wasActionsFocused && switchedAction) {
                    callbacks.onNavFocusSound();
                }
                actionSpring.animateTo(1f);
                int ax = scrollActionsToIndex(actionPos);
                moveSpotlightToAction(v, ax);
            } else {
                v.post(() -> {
                    if (!actionRow.hasFocus()) actionExpander.clearFocus(true);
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
        outer.setOnClickListener(v -> onClick.run());
        return outer;
    }

    private void updateActionsMeta(boolean isMyApps, boolean animate) {
        lastActionWasMyApps = isMyApps;
        String title = isMyApps
                ? (isTamil ? "எனது செயலிகள்" : "My Apps")
                : (isTamil ? "மேலும் செயலிகள் பெறு" : "Get More Apps");
        String subtitle = isMyApps
                ? (isTamil ? "உங்கள் அனைத்து செயலிகளையும் காண்க" : "View all of your apps")
                : (isTamil ? "Google Play Store-இல் புதிய செயலிகளைக் காண்க" : "Browse more apps on Google Play Store");
        if (animate) {
            actionsTitle.animate().cancel();
            actionsTitle.animate().alpha(0f).setDuration(80).withEndAction(() -> {
                actionsTitle.setText(title);
                actionsTitle.animate().alpha(1f).setDuration(180).setInterpolator(HomeTheme.EASE).start();
            }).start();
            actionsSubtitle.animate().cancel();
            actionsSubtitle.animate().alpha(0f).setDuration(80).withEndAction(() -> {
                actionsSubtitle.setText(subtitle);
                actionsSubtitle.animate().alpha(1f).setDuration(180).setInterpolator(HomeTheme.EASE).start();
            }).start();
        } else {
            actionsTitle.setText(title);
            actionsTitle.setAlpha(1f);
            actionsSubtitle.setText(subtitle);
            actionsSubtitle.setAlpha(1f);
        }
    }

    private android.graphics.Bitmap maskedArtBmp;
    private android.graphics.Canvas maskedArtCanvas;
    private android.graphics.Paint maskedArtPaint;
    private android.graphics.Shader maskLeft;
    private android.graphics.Shader maskTop;
    private android.graphics.Shader maskBottom;

    private android.graphics.Bitmap renderMaskedArt(Drawable src) {
        if (src == null) return null;
        final int w = 540;
        final int h = 275;
        if (maskedArtBmp == null || maskedArtBmp.isRecycled()) {
            maskedArtBmp = android.graphics.Bitmap.createBitmap(
                    w, h, android.graphics.Bitmap.Config.ARGB_8888);
            maskedArtCanvas = new android.graphics.Canvas(maskedArtBmp);
            maskedArtPaint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            maskedArtPaint.setXfermode(new android.graphics.PorterDuffXfermode(
                    android.graphics.PorterDuff.Mode.DST_IN));
            maskLeft = new android.graphics.LinearGradient(
                    0f, 0f, w * 0.44f, 0f,
                    new int[]{0x00FFFFFF, 0x44FFFFFF, 0xCCFFFFFF, 0xFFFFFFFF},
                    new float[]{0f, 0.25f, 0.65f, 1f},
                    android.graphics.Shader.TileMode.CLAMP);
            maskTop = new android.graphics.LinearGradient(
                    0f, 0f, 0f, 44f,
                    new int[]{0x00FFFFFF, 0xFFFFFFFF},
                    null, android.graphics.Shader.TileMode.CLAMP);
            maskBottom = new android.graphics.LinearGradient(
                    0f, h - 92f, 0f, h,
                    new int[]{0xFFFFFFFF, 0x00FFFFFF},
                    null, android.graphics.Shader.TileMode.CLAMP);
        }
        maskedArtCanvas.drawColor(Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR);
        int iw = src.getIntrinsicWidth();
        int ih = src.getIntrinsicHeight();
        int dl = 0, dt = 0, dr = w, db = h;
        if (iw > 0 && ih > 0) {
            float scale = Math.max(w / (float) iw, h / (float) ih);
            int sw = Math.round(iw * scale);
            int sh = Math.round(ih * scale);
            dl = (w - sw) / 2;
            dt = (h - sh) / 2;
            dr = dl + sw;
            db = dt + sh;
        }
        android.graphics.Rect oldBounds = new android.graphics.Rect(src.getBounds());
        src.setBounds(dl, dt, dr, db);
        src.draw(maskedArtCanvas);
        src.setBounds(oldBounds);

        maskedArtPaint.setShader(maskLeft);
        maskedArtCanvas.drawRect(0f, 0f, w, h, maskedArtPaint);
        maskedArtPaint.setShader(maskTop);
        maskedArtCanvas.drawRect(0f, 0f, w, h, maskedArtPaint);
        maskedArtPaint.setShader(maskBottom);
        maskedArtCanvas.drawRect(0f, 0f, w, h, maskedArtPaint);
        return maskedArtBmp;
    }

    private void updateMiniDetails(AppAdapter adapter, int index, boolean animate) {
        if (index < 0 || index >= adapter.appCount()) return;
        if (index == lastAppIndex && animate) return;
        lastAppIndex = index;

        String label = adapter.labelAt(index);
        int color = HomeTheme.brandColor(adapter.packageAt(index), adapter.ambientColorAt(index));
        Drawable art = adapter.bannerAt(index);
        if (art == null) art = adapter.iconAt(index);

        if (animate) {
            miniTitle.animate().cancel();
            miniTitle.animate().alpha(0f).setDuration(80).withEndAction(() -> {
                miniTitle.setText(label);
                miniTitle.animate().alpha(1f).setDuration(180).setInterpolator(HomeTheme.EASE).start();
            }).start();
            artPreview.animate().cancel();
            final Drawable finalArt = art;
            artPreview.animate().alpha(0f).setDuration(80).withEndAction(() -> {
                artPreview.setImageBitmap(renderMaskedArt(finalArt));
                artPreview.invalidate();
                artPreview.animate().alpha(0.92f).setDuration(200).setInterpolator(HomeTheme.EASE).start();
            }).start();
        } else {
            miniTitle.setText(label);
            miniTitle.setAlpha(1f);
            artPreview.setImageBitmap(renderMaskedArt(art));
            artPreview.invalidate();
            artPreview.setAlpha(0.92f);
        }

        int glowColor = (0xA8 << 24) | (color & 0x00FFFFFF);
        GradientDrawable grad = new GradientDrawable();
        grad.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        grad.setGradientCenter(0.76f, 0.28f);
        grad.setGradientRadius(theme.dp(480));
        grad.setColors(new int[]{glowColor, (0x44 << 24) | (color & 0x00FFFFFF), Color.TRANSPARENT});

        if (!animate) {
            ambientGlowA.setBackground(grad);
            ambientGlowA.setAlpha(1f);
            ambientGlowB.setAlpha(0f);
            useGlowA = true;
            return;
        }
        View inc = useGlowA ? ambientGlowB : ambientGlowA;
        View out = useGlowA ? ambientGlowA : ambientGlowB;
        useGlowA = !useGlowA;
        inc.setBackground(grad);
        inc.animate().cancel();
        out.animate().cancel();
        inc.animate().alpha(1f).setDuration(260).setInterpolator(new LinearInterpolator()).start();
        out.animate().alpha(0f).setDuration(260).setInterpolator(new LinearInterpolator()).start();
    }

    private int scrollStripToIndex(int stripPos) {
        int targetX = stripExpander.targetScrollForIndex(stripPos);
        targetStripScrollX = targetX;
        lastStripScrollX = targetX;
        stripScroller.scrollTo(targetX, true);
        return targetX;
    }

    private int scrollActionsToIndex(int actionPos) {
        return scrollActionsTo(actionExpander.targetScrollForIndex(actionPos));
    }

    private int scrollActionsTo(int targetX) {
        targetActionScrollX = targetX;
        actionScroller.scrollTo(targetX, true);
        return targetX;
    }

    private float[] actionSpotlightCenter() {
        float anchorX = theme.dp(HomeTheme.SIDE_PAD_DP - HomeExpandingStrip.ANCHOR_SHIFT_DP);
        float cx = anchorX + actionExpander.outerW() * 0.5f;
        float cy = contentCol.getTop() + contentCol.getTranslationY()
                + actionScroll.getTop() + actionScroll.getTranslationY()
                + actionExpander.outerH() * 0.5f;
        return new float[]{cx, cy};
    }

    private void syncSpotlightPosition() {
        if (focusedActionCard != null) {
            float[] pt = actionSpotlightCenter();
            spotlight.setTranslationX(pt[0] - spotlight.getWidth() * 0.5f);
            spotlight.setTranslationY(pt[1] - spotlight.getHeight() * 0.5f);
            return;
        }
        if (focusedStripTile == null) return;
        float[] pt = stripSpotlightCenter();
        spotlight.setTranslationX(pt[0] - spotlight.getWidth() * 0.5f);
        spotlight.setTranslationY(pt[1] - spotlight.getHeight() * 0.5f);
    }

    private float[] stripSpotlightCenter() {
        float anchorX = theme.dp(HomeTheme.SIDE_PAD_DP - HomeExpandingStrip.ANCHOR_SHIFT_DP);
        float cx = anchorX + stripExpander.outerW() * 0.5f;
        float cy = contentCol.getTop() + contentCol.getTranslationY()
                + hScroll.getTop() + stripExpander.outerH() * 0.5f;
        return new float[]{cx, cy};
    }

    private void cancelSpotlightFade() {
        if (spotlightFadeAnim != null) {
            spotlightFadeAnim.cancel();
            spotlightFadeAnim = null;
        }
    }

    private float spotlightOwnerAlpha() {
        if (focusedActionCard != null) {
            float clamped = HomeTheme.clamp01(floatProgress);
            float ap = HomeTheme.clamp01(actionProgress);
            return HomeTheme.clamp01((clamped - 0.16f) / 0.64f)
                    * HomeTheme.clamp01((ap - 0.50f) / 0.44f);
        }
        if (focusedStripTile != null) {
            float clamped = HomeTheme.clamp01(floatProgress);
            float ap = HomeTheme.clamp01(actionProgress);
            return HomeTheme.clamp01((clamped - 0.16f) / 0.64f)
                    * (1f - HomeTheme.clamp01(ap / 0.44f));
        }
        return lastSpotlightOwnerAlpha;
    }

    private void applySpotlightAlpha() {
        float ownerAlpha = spotlightOwnerAlpha();
        if (focusedActionCard != null || focusedStripTile != null) {
            lastSpotlightOwnerAlpha = ownerAlpha;
        }
        spotlight.setAlpha(spotlightFade * ownerAlpha);
    }

    private void animateSpotlightFade(float target, long durationMs) {
        cancelSpotlightFade();
        float start = spotlightFade;
        if (Math.abs(target - start) < 0.005f) {
            spotlightFade = target;
            applySpotlightAlpha();
            return;
        }
        spotlightFadeAnim = android.animation.ValueAnimator.ofFloat(start, target);
        spotlightFadeAnim.setDuration(durationMs);
        spotlightFadeAnim.setInterpolator(HomeTheme.EASE);
        spotlightFadeAnim.addUpdateListener(anim -> {
            spotlightFade = (float) anim.getAnimatedValue();
            applySpotlightAlpha();
        });
        spotlightFadeAnim.start();
    }

    private void moveSpotlightToAction(View card, int scrollX) {
        focusedStripTile = null;
        focusedActionCard = card;
        targetActionScrollX = scrollX;
        Runnable place = () -> {
            if (focusedActionCard != card) return;
            float[] pt = actionSpotlightCenter();
            float tx = pt[0] - spotlight.getWidth() * 0.5f;
            float ty = pt[1] - spotlight.getHeight() * 0.5f;
            spotlight.animate().cancel();
            float ownerAlpha = spotlightOwnerAlpha();
            if (spotlight.getAlpha() < 0.05f || ownerAlpha < 0.5f) {
                spotlight.setTranslationX(tx);
                spotlight.setTranslationY(ty);
                animateSpotlightFade(1f, 160L);
            } else {
                spotlight.animate().translationX(tx).translationY(ty)
                        .setDuration(220).setInterpolator(HomeTheme.EASE).start();
                animateSpotlightFade(1f, 160L);
            }
        };
        if (actionScroll.getHeight() > 0) place.run();
        else card.post(place);
    }

    private void moveSpotlightTo(View card, int scrollX) {
        focusedActionCard = null;
        focusedStripTile = card;
        targetStripScrollX = scrollX;
        Runnable place = () -> {
            if (focusedStripTile != card) return;
            float[] pt = stripSpotlightCenter();
            float tx = pt[0] - spotlight.getWidth() * 0.5f;
            float ty = pt[1] - spotlight.getHeight() * 0.5f;
            spotlight.animate().cancel();
            float ownerAlpha = spotlightOwnerAlpha();
            if (spotlight.getAlpha() < 0.05f || ownerAlpha < 0.5f) {
                spotlight.setTranslationX(tx);
                spotlight.setTranslationY(ty);
                animateSpotlightFade(1f, 160L);
            } else {
                spotlight.animate().translationX(tx).translationY(ty)
                        .setDuration(220).setInterpolator(HomeTheme.EASE).start();
                animateSpotlightFade(1f, 160L);
            }
        };
        if (hScroll.getHeight() > 0) place.run();
        else card.post(place);
    }

    private static String hintText(boolean isTamil) {
        return isTamil
                ? "நகர்த்த அல்லது நிர்வகிக்க Menu அழுத்தவும்"
                : "Press Menu to move or manage this app";
    }

    private static String yagHintText(boolean isTamil) {
        return isTamil
                ? "நகர்த்த, நீக்க & மேலும் பலவற்றுக்கு Menu அழுத்தவும்"
                : "Press Menu to move, remove and more";
    }
}
