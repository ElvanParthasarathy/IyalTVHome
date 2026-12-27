package com.iyal.tv.launcher;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Floating dock navigation bar matching exact reference dimensions and timings:
 * - Solid borderless #2A2A2A pill (28dp radius, 55dp height)
 * - 168x60dp top-anchored radial spotlight (#80FFFFFF -> #003C3614, 30dp snap, 100ms slide)
 * - Fixed 40x40dp icon slots with 32dp #000000 focus circle (1.08->1.20 = 38.4dp, zero overlap)
 * - Icon graphic scales 0.75 (21dp) / 0.8929 (25dp) / 1.00 (28dp), #8F8F8F -> #F0F0F0
 * - Dynamic 12sp #F0F0F0 label snapped after 66ms delay beneath the focused dock icon
 */
final class HomeNavBar {
    private static final float ICON_BOX_DP = 32f;
    private static final float INPUTS_ICON_BOX_DP = 33f;
    private static final float SCALE_UNFOCUSED = 20f / 28f;
    private static final float SCALE_SELECTED_UNFOCUSED = 24f / 28f;
    private static final float SCALE_FOCUSED = 1.0f;
    private static final float BG_SCALE_REST = 1.00f;
    private static final float BG_SCALE_FOCUS = 1.20f;
    private static final float RIGHT_BG_SCALE_REST = 1.00f;
    private static final float RIGHT_BG_SCALE_FOCUS = 1.20f;
    private static final float RIGHT_PLATE_DP = 40f;
    private static final float RIGHT_ICON_UNFOCUSED = 40f / 48f;
    private static final int RIGHT_FILL_REST = 0xFF5A5A5A;
    private static final int RIGHT_GLYPH_REST = 0xFFC2C2C2;
    private static final long DELAY_MS = 66L;
    private static final long BG_FOCUS_DUR_MS = 233L;
    private static final long ICON_FOCUS_DUR_MS = 166L;
    private static final long UNFOCUS_DUR_MS = 66L;
    private static final LinearInterpolator LINEAR = new LinearInterpolator();

    interface Callbacks {
        boolean hasInputs();
        void onNetwork();
        void onInputs();
        void onTabFocused(String kind, String title, int color, int dotIndex, View btn);
        void onProfileClicked();
        void onHomeClicked();
        void onInputsClicked();
        void onRecentClicked();
        void onWifiClicked();
        void onAudioOutputClicked();
        void onMoreAppsClicked();
        void onSettingsClicked();
        void onPinnedFocused(int appIndex, View tile);
        void onPinnedClicked(int appIndex);
        void onPinnedLongClick(int appIndex);
    }

    private final Activity activity;
    private final HomeTheme theme;
    private final Callbacks callbacks;
    private final FrameLayout root;
    private final View pillBg;
    private final View spotlight;
    private final LinearLayout bar;
    private final LinearLayout pinnedRow;
    private final TextView navLabel;
    private final List<View> leftIcons = new ArrayList<>();
    private final List<View> pinnedViews = new ArrayList<>();

    private FrameLayout profileBtn;
    private ImageView profileImg;
    private FrameLayout homeBtn;
    private View homeBgCircle;
    private ImageView homeIcon;
    private FrameLayout inputsBtn;
    private View inputsBgCircle;
    private ImageView inputsIcon;
    private boolean inputsSelected = false;
    private FrameLayout recentBtn;
    private FrameLayout wifiBtn;
    private ImageView wifiIcon;
    private FrameLayout btBtn;
    private final java.util.Map<View, String> quickLabels = new java.util.HashMap<>();
    private final java.util.Map<View, View> quickBgCircles = new java.util.HashMap<>();
    private final java.util.Map<View, ImageView> quickIconViews = new java.util.HashMap<>();
    private View retainedTab;
    private String wifiLabel = "Wi-Fi";
    private FrameLayout moreAppsBtn;
    private View moreAppsPlate;
    private ImageView moreAppsIcon;
    private GradientDrawable moreAppsRest;
    private GradientDrawable moreAppsActive;
    private boolean moreAppsSelected = false;
    private boolean settingsSelected = false;
    private FrameLayout settingsBtn;
    private View settingsRestDisc;
    private View settingsFocusCircle;
    private ImageView settingsIcon;
    private View firstPinnedView;
    private View lastSpotlightTarget;
    private View activeLabelTarget;
    private int lastSlotIndex = 1;
    private boolean homeSelected = true;
    private boolean labelsEnabled = true;
    private float currentFloat = 0f;
    private float actionScroll = 0f;
    private final float dockDeltaY;
    private Runnable pendingLabelShow;

    HomeNavBar(Activity activity, HomeTheme theme, boolean isTamil, Callbacks callbacks) {
        this.activity = activity;
        this.theme = theme;
        this.callbacks = callbacks;
        this.dockDeltaY = theme.dp(HomeTheme.DOCK_FLOAT_Y_DP - HomeTheme.DOCK_REST_Y_DP);

        root = new FrameLayout(activity);
        root.setClipChildren(false);
        root.setClipToPadding(false);
        root.setTranslationZ(60f * theme.d);
        root.setElevation(60f * theme.d);

        pillBg = new View(activity);
        pillBg.setBackgroundResource(R.drawable.home_dock_pill);
        pillBg.setAlpha(0f);
        FrameLayout.LayoutParams dpLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, theme.dp(58), Gravity.TOP);
        dpLp.topMargin = theme.dp(3);
        dpLp.setMarginStart(theme.dp(HomeTheme.SIDE_PAD_DP - 8));
        dpLp.setMarginEnd(theme.dp(HomeTheme.SIDE_PAD_DP - 8));
        root.addView(pillBg, dpLp);

        spotlight = new View(activity);
        spotlight.setBackground(new HomeTheme.OverheadGlowDrawable(theme.d));
        spotlight.setAlpha(0f);
        FrameLayout.LayoutParams spLp = new FrameLayout.LayoutParams(
                theme.dp(168), theme.dp(58), Gravity.TOP | Gravity.START);
        spLp.topMargin = theme.dp(2);
        root.addView(spotlight, spLp);

        bar = new LinearLayout(activity);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setClipChildren(false);
        bar.setClipToPadding(false);
        // Match the 9dp vertical clearance around the resting 40dp end circles.
        int inset = theme.dp(HomeTheme.SIDE_PAD_DP - 8 + 9);
        bar.setPadding(inset, 0, inset, 0);
        // Centered at 32dp inside root (matches stock 5dp torch beam above focused 54dp pinned app).
        FrameLayout.LayoutParams dbLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, theme.dp(52), Gravity.TOP);
        dbLp.topMargin = theme.dp(6);
        root.addView(bar, dbLp);

        profileBtn = makeProfileButton();
        profileBtn.setId(View.generateViewId());
        bar.addView(profileBtn);
        leftIcons.add(profileBtn);

        if (callbacks.hasInputs()) {
            inputsBtn = makeQuickIcon(R.drawable.ic_inputs_nav,
                    activity.getString(R.string.inputs), 0xFF39414E,
                    theme.dp(INPUTS_ICON_BOX_DP), callbacks::onInputsClicked);
            inputsBtn.setId(View.generateViewId());
            inputsBgCircle = inputsBtn.getChildAt(0);
            inputsIcon = findQuickIconImage(inputsBtn);
            bar.addView(inputsBtn);
            leftIcons.add(inputsBtn);
        }

        wifiLabel = activity.getString(R.string.wifi);
        wifiBtn = makeQuickIcon(R.drawable.ic_wifi_nav,
                wifiLabel, 0xFF264047,
                theme.dp(ICON_BOX_DP), callbacks::onWifiClicked);
        wifiBtn.setId(View.generateViewId());
        wifiIcon = findQuickIconImage(wifiBtn);
        bar.addView(wifiBtn);
        leftIcons.add(wifiBtn);

        btBtn = makeQuickIcon(R.drawable.ic_bt_nav,
                activity.getString(R.string.nav_bluetooth), 0xFF2F3A52,
                theme.dp(ICON_BOX_DP), callbacks::onAudioOutputClicked);
        btBtn.setId(View.generateViewId());
        bar.addView(btBtn);
        leftIcons.add(btBtn);

        homeBtn = makeHomeButton();
        homeBtn.setId(View.generateViewId());
        bar.addView(homeBtn);
        leftIcons.add(homeBtn);

        recentBtn = makeQuickIcon(R.drawable.ic_recent_nav,
                activity.getString(R.string.nav_recent), 0xFF343B47,
                theme.dp(ICON_BOX_DP), callbacks::onRecentClicked);
        recentBtn.setId(View.generateViewId());
        bar.addView(recentBtn);
        leftIcons.add(recentBtn);

        // Share the absent Inputs slot across shortcuts, keeping both ends anchored.
        if (inputsBtn == null) {
            int extra = theme.dp(HomeTheme.DOCK_HEIGHT_DP + HomeTheme.NAV_ITEM_SPACING_DP);
            for (int i = 0; i < leftIcons.size(); i++) {
                LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) leftIcons.get(i).getLayoutParams();
                lp.setMarginEnd(lp.getMarginEnd() + (i + 1) * extra / leftIcons.size() - i * extra / leftIcons.size());
            }
        }
        bar.addView(new View(activity), new LinearLayout.LayoutParams(0, 1, 1f));

        pinnedRow = new LinearLayout(activity);
        pinnedRow.setOrientation(LinearLayout.HORIZONTAL);
        pinnedRow.setGravity(Gravity.CENTER_VERTICAL);
        pinnedRow.setClipChildren(false);
        pinnedRow.setClipToPadding(false);
        bar.addView(pinnedRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        moreAppsBtn = makeMoreAppsButton();
        moreAppsBtn.setId(View.generateViewId());
        bar.addView(moreAppsBtn);

        settingsBtn = makeSettingsButton();
        settingsBtn.setId(View.generateViewId());
        bar.addView(settingsBtn);

        navLabel = new TextView(activity);
        navLabel.setText(activity.getString(R.string.nav_home));
        navLabel.setTextColor(HomeTheme.GRAY_50);
        navLabel.setTextSize(12f);
        navLabel.setTypeface(theme.fontMedium);
        navLabel.setGravity(Gravity.CENTER);
        navLabel.setIncludeFontPadding(false);
        navLabel.setSingleLine(true);
        FrameLayout.LayoutParams hlLp = new FrameLayout.LayoutParams(
                theme.dp(150), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        hlLp.topMargin = theme.dp(58);
        root.addView(navLabel, hlLp);
        activeLabelTarget = homeBtn;
    }

    FrameLayout view() { return root; }
    View profileBtn() { return profileBtn; }
    View homeBtn() { return homeBtn; }
    View inputsBtn() { return inputsBtn; }
    View recentBtn() { return recentBtn; }
    View wifiBtn() { return wifiBtn; }
    View btBtn() { return btBtn; }
    View moreAppsBtn() { return moreAppsBtn; }
    View settingsBtn() { return settingsBtn; }
    View firstPinnedView() { return firstPinnedView; }
    int leftCount() { return leftIcons.size(); }
    int dotCount() { return leftIcons.size() + pinnedViews.size() + 2; }

    boolean isDockView(View v) {
        return v == profileBtn || v == homeBtn || v == moreAppsBtn || v == settingsBtn
                || leftIcons.contains(v) || pinnedViews.contains(v);
    }

    int pinnedIndexOf(View v) {
        return pinnedViews.indexOf(v);
    }

    View pinnedViewAt(int idx) {
        return (idx >= 0 && idx < pinnedViews.size()) ? pinnedViews.get(idx) : null;
    }

    void syncLocale(boolean isTamil) {
        if (inputsBtn != null) quickLabels.put(inputsBtn, activity.getString(R.string.inputs));
        quickLabels.put(recentBtn, activity.getString(R.string.nav_recent));
        if (btBtn != null) quickLabels.put(btBtn, activity.getString(R.string.audio_output));
        if (activeLabelTarget == homeBtn) navLabel.setText(activity.getString(R.string.nav_home));
        else if (activeLabelTarget == profileBtn) navLabel.setText(activity.getString(R.string.profile_title));
        else if (activeLabelTarget != null && quickLabels.containsKey(activeLabelTarget)) {
            navLabel.setText(quickLabels.get(activeLabelTarget));
        }
    }

    void refreshNetwork(HomeShell.NetworkState state) {
        if (wifiBtn == null || wifiIcon == null || state == null) return;
        wifiLabel = (state.label != null && !state.label.isEmpty())
                ? state.label : activity.getString(R.string.wifi);
        quickLabels.put(wifiBtn, wifiLabel);
        if (!state.online) {
            wifiIcon.setImageResource(R.drawable.ic_wifi_off_nav);
        } else if (state.ethernet) {
            wifiIcon.setImageResource(R.drawable.ic_ethernet);
        } else {
            wifiIcon.setImageResource(R.drawable.ic_wifi_nav);
        }
        if (activeLabelTarget == wifiBtn && wifiBtn.hasFocus()) {
            navLabel.setText(wifiLabel);
        }
    }

    private static ImageView findQuickIconImage(FrameLayout wrap) {
        for (int i = 0; i < wrap.getChildCount(); i++) {
            View c = wrap.getChildAt(i);
            if (c instanceof ImageView) return (ImageView) c;
        }
        return null;
    }

    void refreshProfile() {
        Profiles.Profile p = Profiles.active(activity);
        if (p != null) {
            profileImg.setImageDrawable(Profiles.loadAvatarDrawable(activity, p, theme.dp(48)));
            profileImg.clearColorFilter();
        } else {
            profileImg.setImageResource(R.drawable.ic_profile_nav);
            profileImg.setColorFilter(HomeTheme.GRAY_300);
        }
    }

    void rebuildPinned(AppAdapter adapter) {
        pinnedRow.removeAllViews();
        pinnedViews.clear();
        firstPinnedView = null;

        int pinnedCount = Math.min(HomeTheme.DOCK_PINNED_COUNT, adapter.appCount());
        int pW = theme.dp(HomeTheme.PINNED_W_DP);
        int pH = theme.dp(HomeTheme.PINNED_H_DP);
        int pGap = theme.dp(HomeTheme.PINNED_GAP_DP);
        for (int i = 0; i < pinnedCount; i++) {
            final int idx = i;
            FrameLayout card = HomeAppGrid.buildSharpBannerSurface(
                    activity, theme, adapter, idx, HomeTheme.PINNED_RADIUS_DP * theme.d);
            if (Build.VERSION.SDK_INT >= 28) {
                card.setOutlineSpotShadowColor(Color.TRANSPARENT);
                card.setOutlineAmbientShadowColor(Color.TRANSPARENT);
            }
            card.setFocusable(true);
            card.setClickable(true);
            card.setLongClickable(true);
            card.setOnFocusChangeListener((v, f) -> {
                if (!f && retainedTab == v) return;
                // Stock Fire TV AppTile: 72x40 -> 96x54dp (1.333x), lifted flat above More Apps / Settings.
                v.animate().scaleX(f ? 4f / 3f : 1f).scaleY(f ? 4f / 3f : 1f)
                        .setDuration(f ? HomeTheme.FOCUS_UP_MS : HomeTheme.FOCUS_DOWN_MS)
                        .setInterpolator(HomeTheme.EASE).start();
                v.setTranslationZ(f ? 2.5f * theme.d : 0f);
                v.setElevation(0f);
                if (f) {
                    pinnedRow.setTranslationZ(20f * theme.d);
                    hideLabelNow();
                    clearOtherSelections(v);
                    updateHomeVisual(false, currentFloat);
                    fadeSpotlightOut();
                    callbacks.onPinnedFocused(idx, v);
                } else if (!pinnedRow.hasFocus() && !pinnedViews.contains(retainedTab)) {
                    pinnedRow.setTranslationZ(0f);
                }
            });
            card.setOnClickListener(v -> callbacks.onPinnedClicked(idx));
            card.setOnLongClickListener(v -> {
                callbacks.onPinnedLongClick(idx);
                return true;
            });

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(pW, pH);
            if (i > 0) lp.setMarginStart(pGap);
            pinnedRow.addView(card, lp);
            pinnedViews.add(card);
            if (i == 0) firstPinnedView = card;
        }
    }

    void wireFocusGraph(View firstProfileAvatar, View firstSettingsTile, View firstHomeGridCard) {
        wireFocusGraph(firstProfileAvatar, firstSettingsTile, null, firstHomeGridCard);
    }

    void wireFocusGraph(View firstProfileAvatar, View firstSettingsTile,
                        View firstInputTile, View firstHomeGridCard) {
        List<View> all = new ArrayList<>(leftIcons);
        for (View pv : pinnedViews) {
            if (pv.getId() == View.NO_ID) pv.setId(View.generateViewId());
            all.add(pv);
        }
        all.add(moreAppsBtn);
        all.add(settingsBtn);

        int n = all.size();
        for (int i = 0; i < n; i++) {
            View v = all.get(i);
            v.setNextFocusLeftId(n > 1 ? all.get((i - 1 + n) % n).getId() : v.getId());
            v.setNextFocusRightId(n > 1 ? all.get((i + 1) % n).getId() : v.getId());
            v.setNextFocusUpId(v.getId());
            if (v == settingsBtn) {
                v.setNextFocusDownId(firstSettingsTile != null ? firstSettingsTile.getId() : v.getId());
            } else if (v == profileBtn) {
                v.setNextFocusDownId(firstProfileAvatar != null ? firstProfileAvatar.getId() : v.getId());
            } else if (inputsBtn != null && v == inputsBtn && firstInputTile != null) {
                v.setNextFocusDownId(firstInputTile.getId());
            } else {
                v.setNextFocusDownId(firstHomeGridCard != null ? firstHomeGridCard.getId() : v.getId());
            }
        }
    }

    void applyFloat(float progress, boolean isHomeMode) {
        currentFloat = progress;
        float clamped = HomeTheme.clamp01(progress);
        updateNavTransform();
        pillBg.setAlpha(HomeTheme.clamp01((clamped - 0.30f) / 0.70f));
        if (!labelsEnabled || clamped > 0.25f || pendingLabelShow != null) {
            navLabel.setAlpha(0f);
        } else if (activeLabelTarget != null && activeLabelTarget.hasFocus()) {
            navLabel.setAlpha(1f - HomeTheme.clamp01(clamped / 0.25f));
        } else if (!isHomeMode) {
            navLabel.setAlpha(0f);
        }
    }

    void applyActionsScroll(float progress) {
        actionScroll = HomeTheme.clamp01(progress);
        updateNavTransform();
    }

    private void updateNavTransform() {
        root.setTranslationY(currentFloat * dockDeltaY - actionScroll * theme.dp(92));
        root.setAlpha(1f - HomeTheme.clamp01(actionScroll / 0.65f));
    }

    void fadeSpotlightOut() {
        spotlight.animate().alpha(0f).setDuration(100).start();
    }

    void slideSpotlightTo(View target, float alpha, boolean animate) {
        if (target == null) {
            spotlight.animate().alpha(0f).setDuration(100).start();
            lastSpotlightTarget = null;
            return;
        }
        int[] tLoc = new int[2];
        int[] wLoc = new int[2];
        target.getLocationInWindow(tLoc);
        root.getLocationInWindow(wLoc);
        // Window coordinates include the focused tile scale around its centre.
        float centerX = (tLoc[0] - wLoc[0]) + target.getWidth() * target.getScaleX() * 0.5f;
        float endX = centerX - spotlight.getWidth() * 0.5f;

        int newSlot = slotOf(target);
        float dir = (newSlot >= lastSlotIndex) ? 1f : -1f;
        // Preserve the direction of travel at the circular dock seam.
        if (target == profileBtn && lastSpotlightTarget == settingsBtn) dir = 1f;
        if (target == settingsBtn && lastSpotlightTarget == profileBtn) dir = -1f;
        lastSlotIndex = newSlot;

        spotlight.animate().cancel();
        if (!animate || spotlight.getAlpha() < 0.05f || lastSpotlightTarget == null) {
            spotlight.setTranslationX(endX);
            spotlight.animate().alpha(alpha).setDuration(animate ? 100 : 0)
                    .setInterpolator(HomeTheme.EASE).start();
        } else {
            // Slide smoothly from current position with no artificial 30dp overshoot/lag.
            spotlight.animate().translationX(endX).alpha(alpha).setDuration(100)
                    .setInterpolator(HomeTheme.EASE).start();
        }
        lastSpotlightTarget = target;
    }

    void updateHomeVisual(boolean focused, float floatTarget) {
        homeSelected = focused || retainedTab == homeBtn
                || (activeLabelTarget == homeBtn && floatTarget > 0.25f);
        boolean lit = focused || homeSelected;
        if (homeBtn != null) homeBtn.setTranslationZ(lit ? 16f * theme.d : 0f);
        animateCircle(homeBgCircle, lit);
        animateIconScale(homeIcon, lit, homeSelected);
        homeIcon.setColorFilter(lit ? HomeTheme.GRAY_50 : HomeTheme.GRAY_300);
        if (focused && floatTarget < 0.25f) {
            showLabelFor(homeBtn, activity.getString(R.string.nav_home));
        } else if (!focused && activeLabelTarget == homeBtn) {
            hideLabelNow();
        }
    }

    private boolean suppressFocusVisuals;

    void setSuppressFocusVisuals(boolean suppress) {
        this.suppressFocusVisuals = suppress;
    }

    void setRetainedTab(View tab) {
        View prev = retainedTab;
        if (prev == tab) return;
        retainedTab = tab;
        if (prev != null) {
            prev.setSelected(false);
            if (!prev.hasFocus()) refreshTabVisual(prev, false);
        }
        if (tab != null) {
            refreshTabVisual(tab, tab.hasFocus());
        }
    }

    private void refreshTabVisual(View v, boolean focused) {
        boolean lit = focused || retainedTab == v;
        if (v == homeBtn) {
            updateHomeVisual(focused, currentFloat);
        } else if (v == profileBtn) {
            v.setTranslationZ(lit ? 16f * theme.d : 0f);
            profileImg.animate().cancel();
            profileImg.animate().scaleX(lit ? 1.0f : 40f / 48f).scaleY(lit ? 1.0f : 40f / 48f)
                    .setStartDelay(lit ? DELAY_MS : 0L)
                    .setDuration(lit ? ICON_FOCUS_DUR_MS : UNFOCUS_DUR_MS)
                    .setInterpolator(lit ? HomeTheme.DECELERATE_1 : LINEAR).start();
        } else if (v == inputsBtn) {
            updateInputsVisual(focused);
        } else if (v == moreAppsBtn) {
            updateMoreAppsVisual(focused);
        } else if (v == settingsBtn) {
            updateSettingsVisual(focused);
        } else if (quickBgCircles.containsKey(v)) {
            View circle = quickBgCircles.get(v);
            ImageView icon = quickIconViews.get(v);
            v.setTranslationZ(lit ? 16f * theme.d : 0f);
            animateCircle(circle, lit);
            animateIconScale(icon, lit, false);
            icon.setColorFilter(lit ? HomeTheme.GRAY_50 : HomeTheme.GRAY_300);
        } else if (pinnedViews.contains(v)) {
            v.setSelected(retainedTab == v);
            v.animate().cancel();
            v.animate().scaleX(lit ? 4f / 3f : 1f).scaleY(lit ? 4f / 3f : 1f)
                    .setDuration(lit ? HomeTheme.FOCUS_UP_MS : HomeTheme.FOCUS_DOWN_MS)
                    .setInterpolator(HomeTheme.EASE).start();
            v.setTranslationZ(lit ? 2.5f * theme.d : 0f);
            v.setElevation(0f);
            if (lit) pinnedRow.setTranslationZ(20f * theme.d);
            else if (!pinnedRow.hasFocus()) pinnedRow.setTranslationZ(0f);
        }
    }

    void setSettingsSelected(boolean selected) {
        this.settingsSelected = selected;
        updateSettingsVisual(settingsBtn != null && settingsBtn.hasFocus());
    }

    private void clearOtherSelections(View focused) {
        if (suppressFocusVisuals) return;
        if (retainedTab != null && retainedTab != focused) {
            View prev = retainedTab;
            retainedTab = null;
            prev.setSelected(false);
            refreshTabVisual(prev, false);
        }
        if (focused != settingsBtn && settingsSelected) {
            settingsSelected = false;
            updateSettingsVisual(false);
        }
        if (focused != moreAppsBtn && moreAppsSelected) {
            moreAppsSelected = false;
            updateMoreAppsVisual(false);
        }
        if (focused != inputsBtn && inputsSelected) {
            inputsSelected = false;
            updateInputsVisual(false);
        }
    }

    void setInputsSelected(boolean selected) {
        this.inputsSelected = selected;
        updateInputsVisual(inputsBtn != null && inputsBtn.hasFocus());
    }

    private void updateInputsVisual(boolean focused) {
        if (inputsBgCircle == null || inputsIcon == null) return;
        boolean lit = focused || inputsSelected;
        inputsBtn.setTranslationZ(lit ? 16f * theme.d : 0f);
        animateCircle(inputsBgCircle, lit);
        animateIconScale(inputsIcon, lit, false);
        inputsIcon.setColorFilter(lit ? HomeTheme.GRAY_50 : HomeTheme.GRAY_300);
    }

    void updateSettingsVisual(boolean focused) {
        boolean lit = focused || settingsSelected;
        settingsRestDisc.animate().cancel();
        settingsRestDisc.animate().alpha(lit ? 0f : 1f).setDuration(lit ? 66L : 100L).start();
        animateRightCircle(settingsFocusCircle, lit);
        animateRightIconScale(settingsIcon, lit);
        settingsIcon.setColorFilter(lit ? HomeTheme.GRAY_50 : RIGHT_GLYPH_REST);
    }

    void setMoreAppsSelected(boolean selected) {
        this.moreAppsSelected = selected;
        updateMoreAppsVisual(moreAppsBtn != null && moreAppsBtn.hasFocus());
    }

    void updateMoreAppsVisual(boolean focused) {
        if (moreAppsPlate == null || moreAppsIcon == null) return;
        boolean lit = focused || moreAppsSelected;
        moreAppsPlate.animate().cancel();
        moreAppsPlate.setBackground(lit ? moreAppsActive : moreAppsRest);
        moreAppsPlate.animate()
                .scaleX(lit ? RIGHT_BG_SCALE_FOCUS : RIGHT_BG_SCALE_REST)
                .scaleY(lit ? RIGHT_BG_SCALE_FOCUS : RIGHT_BG_SCALE_REST)
                .setStartDelay(lit ? DELAY_MS : 0L)
                .setDuration(lit ? BG_FOCUS_DUR_MS : UNFOCUS_DUR_MS)
                .setInterpolator(lit ? HomeTheme.DECELERATE_1 : LINEAR).start();
        animateRightIconScale(moreAppsIcon, lit);
        moreAppsIcon.setColorFilter(lit ? HomeTheme.GRAY_50 : RIGHT_GLYPH_REST);
    }

    private void animateRightIconScale(View icon, boolean focused) {
        float targetScale = focused ? SCALE_FOCUSED : RIGHT_ICON_UNFOCUSED;
        icon.animate().cancel();
        icon.animate()
                .scaleX(targetScale).scaleY(targetScale)
                .setStartDelay(focused ? DELAY_MS : 0L)
                .setDuration(focused ? ICON_FOCUS_DUR_MS : UNFOCUS_DUR_MS)
                .setInterpolator(focused ? HomeTheme.DECELERATE_1 : LINEAR)
                .start();
    }

    private void animateRightCircle(View circle, boolean focused) {
        circle.animate().cancel();
        if (focused) {
            circle.setAlpha(1f);
            circle.animate()
                    .scaleX(RIGHT_BG_SCALE_FOCUS).scaleY(RIGHT_BG_SCALE_FOCUS)
                    .setStartDelay(DELAY_MS)
                    .setDuration(BG_FOCUS_DUR_MS)
                    .setInterpolator(HomeTheme.DECELERATE_1)
                    .start();
        } else {
            circle.setAlpha(0f);
            circle.animate()
                    .scaleX(RIGHT_BG_SCALE_REST).scaleY(RIGHT_BG_SCALE_REST)
                    .setStartDelay(0L)
                    .setDuration(UNFOCUS_DUR_MS)
                    .setInterpolator(LINEAR)
                    .start();
        }
    }

    void setLabelsEnabled(boolean enabled) {
        this.labelsEnabled = enabled;
        if (!enabled) {
            hideLabelNow();
        } else if (activeLabelTarget != null && activeLabelTarget.hasFocus()) {
            alignLabelTo(activeLabelTarget);
            if (currentFloat <= 0.25f && pendingLabelShow == null) {
                navLabel.setAlpha(1f - HomeTheme.clamp01(currentFloat / 0.25f));
            }
        }
    }

    private void alignLabelTo(View target) {
        if (target == null) return;
        int[] tLoc = new int[2];
        int[] wLoc = new int[2];
        target.getLocationInWindow(tLoc);
        root.getLocationInWindow(wLoc);
        // Window coordinates include the focused tile scale around its centre.
        float centerX = (tLoc[0] - wLoc[0]) + target.getWidth() * target.getScaleX() * 0.5f;
        navLabel.setTranslationX(centerX - navLabel.getWidth() * 0.5f);
    }

    private void showLabelFor(View target, String text) {
        activeLabelTarget = target;
        hideLabelNow();
        navLabel.setText(text);
        alignLabelTo(target);
        if (!labelsEnabled || currentFloat > 0.25f) {
            navLabel.setAlpha(0f);
            return;
        }
        Runnable alignAndShow = () -> {
            pendingLabelShow = null;
            if (!labelsEnabled || activeLabelTarget != target || !target.hasFocus() || currentFloat > 0.25f) return;
            alignLabelTo(target);
            navLabel.setAlpha(1f);
        };
        pendingLabelShow = alignAndShow;
        navLabel.setAlpha(0f);
        navLabel.postDelayed(alignAndShow, DELAY_MS);
    }

    private void hideLabelNow() {
        if (pendingLabelShow != null) {
            navLabel.removeCallbacks(pendingLabelShow);
            pendingLabelShow = null;
        }
        navLabel.setAlpha(0f);
    }

    private int slotOf(View v) {
        int li = leftIcons.indexOf(v);
        if (li >= 0) return li;
        int pi = pinnedViews.indexOf(v);
        if (pi >= 0) return leftIcons.size() + pi;
        if (v == moreAppsBtn) return leftIcons.size() + pinnedViews.size();
        if (v == settingsBtn) return leftIcons.size() + pinnedViews.size() + 1;
        return lastSlotIndex;
    }

    private View makeBlackCircle(int fillColor) {
        View circle = new View(activity);
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.OVAL);
        gd.setColor(fillColor);
        circle.setBackground(gd);
        circle.setScaleX(BG_SCALE_REST);
        circle.setScaleY(BG_SCALE_REST);
        circle.setAlpha(0f);
        circle.setElevation(0f);
        circle.setOutlineProvider(null);
        return circle;
    }

    private void animateCircle(View circle, boolean focused) {
        circle.animate().cancel();
        if (focused) {
            circle.setAlpha(1f);
            circle.animate()
                    .scaleX(BG_SCALE_FOCUS).scaleY(BG_SCALE_FOCUS)
                    .setStartDelay(DELAY_MS)
                    .setDuration(BG_FOCUS_DUR_MS)
                    .setInterpolator(HomeTheme.DECELERATE_1)
                    .start();
        } else {
            circle.setAlpha(0f);
            circle.animate()
                    .scaleX(BG_SCALE_REST).scaleY(BG_SCALE_REST)
                    .setStartDelay(0L)
                    .setDuration(UNFOCUS_DUR_MS)
                    .setInterpolator(LINEAR)
                    .start();
        }
    }

    private void animateIconScale(View icon, boolean focused, boolean selected) {
        float targetScale = focused ? SCALE_FOCUSED : (selected ? SCALE_SELECTED_UNFOCUSED : SCALE_UNFOCUSED);
        icon.animate().cancel();
        icon.animate()
                .scaleX(targetScale).scaleY(targetScale)
                .setStartDelay(focused ? DELAY_MS : 0L)
                .setDuration(focused ? ICON_FOCUS_DUR_MS : UNFOCUS_DUR_MS)
                .setInterpolator(focused ? HomeTheme.DECELERATE_1 : LINEAR)
                .start();
    }

    private FrameLayout makeProfileButton() {
        FrameLayout wrap = new FrameLayout(activity);
        wrap.setFocusable(true);
        wrap.setClickable(true);
        wrap.setClipChildren(false);
        int size = theme.dp(HomeTheme.DOCK_HEIGHT_DP);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
        lp.setMarginEnd(theme.dp(HomeTheme.NAV_ITEM_SPACING_DP));
        wrap.setLayoutParams(lp);

        // Stock Fire TV ProfilePickerIcon: 40dp rest -> 48dp focused (1.20x), flat with no black ring or shadow.
        profileImg = new ImageView(activity);
        profileImg.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int avSize = theme.dp(48);
        profileImg.setScaleX(40f / 48f);
        profileImg.setScaleY(40f / 48f);
        wrap.addView(profileImg, new FrameLayout.LayoutParams(avSize, avSize, Gravity.CENTER));

        wrap.setOnFocusChangeListener((v, f) -> {
            if (f && suppressFocusVisuals) return;
            boolean lit = f || retainedTab == v;
            v.setTranslationZ(lit ? 16f * theme.d : 0f);
            profileImg.animate().cancel();
            profileImg.animate().scaleX(lit ? 1.0f : 40f / 48f).scaleY(lit ? 1.0f : 40f / 48f)
                    .setStartDelay(lit ? DELAY_MS : 0L)
                    .setDuration(lit ? ICON_FOCUS_DUR_MS : UNFOCUS_DUR_MS)
                    .setInterpolator(lit ? HomeTheme.DECELERATE_1 : LINEAR).start();
            if (f) {
                clearOtherSelections(v);
                updateHomeVisual(false, currentFloat);
                slideSpotlightTo(v, 1f, true);
                String label = activity.getString(R.string.profile_title);
                showLabelFor(v, label);
                callbacks.onTabFocused("profile", label, 0xFF47335C, leftIcons.indexOf(v), v);
            } else if (activeLabelTarget == v) {
                hideLabelNow();
            }
        });
        wrap.setOnClickListener(v -> callbacks.onProfileClicked());
        return wrap;
    }

    private FrameLayout makeHomeButton() {
        FrameLayout wrap = new FrameLayout(activity);
        wrap.setFocusable(true);
        wrap.setClickable(true);
        wrap.setClipChildren(false);
        int size = theme.dp(HomeTheme.DOCK_HEIGHT_DP);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
        lp.setMarginEnd(theme.dp(HomeTheme.NAV_ITEM_SPACING_DP));
        wrap.setLayoutParams(lp);

        homeBgCircle = makeBlackCircle(HomeTheme.NAV_ICON_CIRCLE);
        int cSize = theme.dp(HomeTheme.NAV_CIRCLE_DP);
        wrap.addView(homeBgCircle, new FrameLayout.LayoutParams(cSize, cSize, Gravity.CENTER));

        homeIcon = new ImageView(activity);
        homeIcon.setImageResource(R.drawable.ic_home_nav);
        homeIcon.setColorFilter(HomeTheme.GRAY_50);
        int iSize = theme.dp(ICON_BOX_DP);
        homeIcon.setScaleX(SCALE_UNFOCUSED);
        homeIcon.setScaleY(SCALE_UNFOCUSED);
        wrap.addView(homeIcon, new FrameLayout.LayoutParams(iSize, iSize, Gravity.CENTER));

        wrap.setOnFocusChangeListener((v, f) -> {
            if (f) {
                clearOtherSelections(v);
                slideSpotlightTo(v, 1f, true);
                String label = activity.getString(R.string.nav_home);
                callbacks.onTabFocused("home", label, 0xFF343B47, leftIcons.indexOf(v), v);
            }
            updateHomeVisual(f, currentFloat);
        });
        wrap.setOnClickListener(v -> callbacks.onHomeClicked());
        return wrap;
    }

    private FrameLayout makeQuickIcon(int iconRes, String title, int color, int iSize, Runnable onClick) {
        FrameLayout wrap = new FrameLayout(activity);
        wrap.setFocusable(true);
        wrap.setClickable(true);
        wrap.setClipChildren(false);
        int size = theme.dp(HomeTheme.DOCK_HEIGHT_DP);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
        lp.setMarginEnd(theme.dp(HomeTheme.NAV_ITEM_SPACING_DP));
        wrap.setLayoutParams(lp);

        View bgCircle = makeBlackCircle(HomeTheme.NAV_ICON_CIRCLE);
        int cSize = theme.dp(HomeTheme.NAV_CIRCLE_DP);
        wrap.addView(bgCircle, new FrameLayout.LayoutParams(cSize, cSize, Gravity.CENTER));

        ImageView icon = new ImageView(activity);
        icon.setImageResource(iconRes);
        icon.setColorFilter(HomeTheme.GRAY_300);
        icon.setScaleX(SCALE_UNFOCUSED);
        icon.setScaleY(SCALE_UNFOCUSED);
        wrap.addView(icon, new FrameLayout.LayoutParams(iSize, iSize, Gravity.CENTER));
        quickLabels.put(wrap, title);
        quickBgCircles.put(wrap, bgCircle);
        quickIconViews.put(wrap, icon);

        wrap.setOnFocusChangeListener((v, f) -> {
            if (v == inputsBtn) {
                updateInputsVisual(f);
            } else {
                boolean lit = f || retainedTab == v;
                v.setTranslationZ(lit ? 16f * theme.d : 0f);
                animateCircle(bgCircle, lit);
                animateIconScale(icon, lit, false);
                icon.setColorFilter(lit ? HomeTheme.GRAY_50 : HomeTheme.GRAY_300);
            }
            if (f) {
                clearOtherSelections(v);
                updateHomeVisual(false, currentFloat);
                slideSpotlightTo(v, 1f, true);
                String label = quickLabels.containsKey(v) ? quickLabels.get(v) : title;
                showLabelFor(v, label);
                String tabKind = (v == inputsBtn) ? "inputs" : "quick";
                callbacks.onTabFocused(tabKind, label, color, leftIcons.indexOf(v), v);
            } else if (activeLabelTarget == v) {
                hideLabelNow();
            }
        });
        wrap.setOnClickListener(v -> onClick.run());
        return wrap;
    }

    private FrameLayout makeMoreAppsButton() {
        FrameLayout wrap = new FrameLayout(activity);
        wrap.setFocusable(true);
        wrap.setClickable(true);
        wrap.setClipChildren(false);
        int size = theme.dp(HomeTheme.DOCK_HEIGHT_DP);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
        lp.setMarginStart(theme.dp(HomeTheme.PINNED_GAP_DP));
        wrap.setLayoutParams(lp);

        moreAppsPlate = new View(activity);
        moreAppsRest = new GradientDrawable();
        moreAppsRest.setColor(RIGHT_FILL_REST);
        moreAppsRest.setCornerRadius(theme.dp(HomeTheme.PINNED_RADIUS_DP));
        moreAppsActive = new GradientDrawable();
        moreAppsActive.setColor(HomeTheme.NAV_ICON_CIRCLE);
        moreAppsActive.setCornerRadius(theme.dp(HomeTheme.PINNED_RADIUS_DP));
        moreAppsPlate.setBackground(moreAppsRest);
        moreAppsPlate.setElevation(0f);
        moreAppsPlate.setOutlineProvider(null);
        int pSize = theme.dp(RIGHT_PLATE_DP);
        moreAppsPlate.setScaleX(RIGHT_BG_SCALE_REST);
        moreAppsPlate.setScaleY(RIGHT_BG_SCALE_REST);
        wrap.addView(moreAppsPlate, new FrameLayout.LayoutParams(pSize, pSize, Gravity.CENTER));

        moreAppsIcon = new ImageView(activity);
        moreAppsIcon.setImageResource(R.drawable.ic_apps_nav);
        moreAppsIcon.setColorFilter(RIGHT_GLYPH_REST);
        // ic_apps_nav fills 67% of its 42x42 viewport: 41dp * (40/48) * 0.67 = 22.9dp (stock: 23.0dp)
        int iSize = theme.dp(41);
        moreAppsIcon.setScaleX(RIGHT_ICON_UNFOCUSED);
        moreAppsIcon.setScaleY(RIGHT_ICON_UNFOCUSED);
        wrap.addView(moreAppsIcon, new FrameLayout.LayoutParams(iSize, iSize, Gravity.CENTER));

        wrap.setOnFocusChangeListener((v, f) -> {
            updateMoreAppsVisual(f);
            if (f) {
                pinnedRow.setTranslationZ(0f);
                clearOtherSelections(v);
                updateHomeVisual(false, currentFloat);
                hideLabelNow();
                slideSpotlightTo(v, 1f, true);
                String label = activity.getString(R.string.nav_more_apps);
                callbacks.onTabFocused("more", label, 0xFF363D4A, leftIcons.size() + pinnedViews.size(), v);
            }
        });
        wrap.setOnClickListener(v -> callbacks.onMoreAppsClicked());
        return wrap;
    }

    private FrameLayout makeSettingsButton() {
        FrameLayout wrap = new FrameLayout(activity);
        wrap.setFocusable(true);
        wrap.setClickable(true);
        wrap.setClipChildren(false);
        int size = theme.dp(HomeTheme.DOCK_HEIGHT_DP);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
        lp.setMarginStart(theme.dp(HomeTheme.PINNED_GAP_DP));
        wrap.setLayoutParams(lp);

        int cSize = theme.dp(RIGHT_PLATE_DP);
        settingsRestDisc = new View(activity);
        GradientDrawable sCircle = new GradientDrawable();
        sCircle.setShape(GradientDrawable.OVAL);
        sCircle.setColor(RIGHT_FILL_REST);
        settingsRestDisc.setBackground(sCircle);
        settingsRestDisc.setScaleX(RIGHT_BG_SCALE_REST);
        settingsRestDisc.setScaleY(RIGHT_BG_SCALE_REST);
        wrap.addView(settingsRestDisc, new FrameLayout.LayoutParams(cSize, cSize, Gravity.CENTER));

        settingsFocusCircle = makeBlackCircle(HomeTheme.NAV_ICON_CIRCLE);
        settingsFocusCircle.setScaleX(RIGHT_BG_SCALE_REST);
        settingsFocusCircle.setScaleY(RIGHT_BG_SCALE_REST);
        wrap.addView(settingsFocusCircle, new FrameLayout.LayoutParams(cSize, cSize, Gravity.CENTER));

        settingsIcon = new ImageView(activity);
        settingsIcon.setImageResource(R.drawable.ic_settings_nav);
        settingsIcon.setColorFilter(RIGHT_GLYPH_REST);
        // ic_settings_nav fills 68.75% of its 36x36 viewport: 44dp * (40/48) * 0.6875 = 25.2dp (stock: 25.0dp)
        int iSize = theme.dp(44);
        settingsIcon.setScaleX(RIGHT_ICON_UNFOCUSED);
        settingsIcon.setScaleY(RIGHT_ICON_UNFOCUSED);
        wrap.addView(settingsIcon, new FrameLayout.LayoutParams(iSize, iSize, Gravity.CENTER));

        wrap.setOnFocusChangeListener((v, f) -> {
            if (f) {
                pinnedRow.setTranslationZ(0f);
                clearOtherSelections(v);
                updateHomeVisual(false, currentFloat);
                hideLabelNow();
                slideSpotlightTo(v, 1f, true);
                String label = activity.getString(R.string.settings);
                callbacks.onTabFocused("settings", label, 0xFF3A3F4B, leftIcons.size() + pinnedViews.size() + 1, v);
            }
            updateSettingsVisual(f);
        });
        wrap.setOnClickListener(v -> callbacks.onSettingsClicked());
        return wrap;
    }

    private boolean isTamil() {
        return activity.getResources().getConfiguration().getLocales().get(0).getLanguage().equals("ta");
    }
}
