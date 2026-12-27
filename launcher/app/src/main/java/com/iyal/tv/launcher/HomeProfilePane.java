package com.iyal.tv.launcher;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * Inline Profile Switcher pane matched to Fire TV's decompiled ProfilePickerFragment.java,
 * ProfilePickerFragmentNodePresenterDI.java, ProfileAdapter.java, ProfileGroup.java,
 * profile_picker_fragment.xml, profile_group.xml, button.xml, colors.xml, and dimens.xml:
 *  - Full-screen FrameLayout (topMargin=0) sliding as ONE unit: peek_y=129dp -> expanded_y=0dp
 *  - "Who's watching?" heading: 32sp Regular, #F0F0F0, top=140dp (hidden in peek mode)
 *  - Avatar / Add row: 104dp -> 116dp focused, 124dp champagne ring, gap=14dp (list_spacing), top=216dp
 *  - Labels: top=122dp unfocused -> 133dp focused (+11dp shift), width 100dp -> 108dp, Regular -> Medium
 *  - "Profile Settings" / "Manage accounts": 228x32dp, 2dp radius, #5A5A5A rest / white focus, #C2C2C2 -> #1A1A1A
 *  - Exact ProfilePickerFragment peek fade: heading & button fade OUT 200ms in peek, IN 300ms focused
 */
final class HomeProfilePane {
    interface Callbacks {
        void onProfileSelected(Profiles.Profile profile);
        void onAddAccount();
        void onManageAccounts();
        void onItemFocused();
    }

    private final Activity activity;
    private final HomeTheme theme;
    private final Callbacks callbacks;
    private final FrameLayout root;
    private TextView heading;
    private LinearLayout row;
    private TextView manageBtn;
    private View firstAvatar;
    private String boundProfiles;

    private String profileSignature(boolean isTamil) {
        StringBuilder key = new StringBuilder(Boolean.toString(isTamil));
        Profiles.Profile active = Profiles.active(activity);
        key.append('|').append(active == null ? "" : active.id);
        for (Profiles.Profile profile : Profiles.list(activity)) {
            key.append('|').append(profile.id).append(':').append(profile.name)
                    .append(':').append(profile.shape).append(':').append(profile.color)
                    .append(':').append(Profiles.photoFile(activity, profile.id).lastModified());
        }
        return key.toString();
    }

    boolean hasCurrentProfiles(boolean isTamil) {
        return root.getChildCount() > 0 && profileSignature(isTamil).equals(boundProfiles);
    }
    private final int peekShiftPx;
    private boolean lastPeekMode = true;
    private boolean motion = true;

    void setMotionEnabled(boolean enabled) {
        this.motion = enabled;
    }

    HomeProfilePane(Activity activity, HomeTheme theme, Callbacks callbacks) {
        this.activity = activity;
        this.theme = theme;
        this.callbacks = callbacks;
        // Exact Fire TV profile_picker_fragment_peek_y = 129dp (circle top = 216 + 129 + 10 = 355dp,
        // matching live stock Fire TV ftv_profile.png = 356.0dp).
        this.peekShiftPx = theme.dp(129);

        root = new FrameLayout(activity);
        root.setClipChildren(false);
        root.setClipToPadding(false);
        root.setTranslationY(peekShiftPx);
        root.setVisibility(View.GONE);
        root.setAlpha(0f);
    }

    FrameLayout view() {
        return root;
    }

    View firstAvatar() {
        return firstAvatar;
    }

    void setActive(boolean active) {
        root.setDescendantFocusability(active
                ? ViewGroup.FOCUS_AFTER_DESCENDANTS
                : ViewGroup.FOCUS_BLOCK_DESCENDANTS);
    }

    void resetPeek() {
        lastPeekMode = true;
        if (heading != null) {
            heading.animate().cancel();
            heading.setAlpha(0f);
            heading.setVisibility(View.INVISIBLE);
        }
        if (manageBtn != null) {
            manageBtn.animate().cancel();
            manageBtn.setAlpha(0f);
            manageBtn.setVisibility(View.INVISIBLE);
            manageBtn.setFocusable(false);
        }
        root.setTranslationY(peekShiftPx);
    }

    void applyFloat(float progress) {
        float clamped = HomeTheme.clamp01(progress);
        // Slide the entire pane (heading + avatar row + button) as one unit, matching
        // ProfilePickerFragmentNodePresenterDI (peek_y=129dp -> expanded_y=0dp).
        root.setTranslationY((1f - clamped) * peekShiftPx);
        boolean isPeek = clamped < 0.35f;
        if (isPeek != lastPeekMode) {
            lastPeekMode = isPeek;
            if (isPeek) {
                fadeChrome(heading, false, 200L);
                fadeChrome(manageBtn, false, 200L);
                if (manageBtn != null) manageBtn.setFocusable(false);
            } else {
                fadeChrome(heading, true, 300L);
                fadeChrome(manageBtn, true, 300L);
                if (manageBtn != null) manageBtn.setFocusable(true);
            }
        }
    }

    private void fadeChrome(View v, boolean show, long durationMs) {
        if (v == null) return;
        v.animate().cancel();
        long dur = motion ? durationMs : 0L;
        if (show) {
            v.setVisibility(View.VISIBLE);
            if (dur == 0L) v.setAlpha(1f);
            else v.animate().alpha(1f).setDuration(dur).setInterpolator(HomeTheme.EASE).start();
        } else {
            if (dur == 0L) {
                v.setAlpha(0f);
                if (lastPeekMode) v.setVisibility(View.INVISIBLE);
            } else {
                v.animate().alpha(0f).setDuration(dur).setInterpolator(HomeTheme.EASE).withEndAction(() -> {
                    if (lastPeekMode) v.setVisibility(View.INVISIBLE);
                }).start();
            }
        }
    }

    boolean isAvatar(View v) {
        return row != null && v != null && v.getParent() == row;
    }

    boolean isManageBtn(View v) {
        return manageBtn != null && v == manageBtn;
    }

    void rebuild(View profileDockBtn, boolean isTamil) {
        boundProfiles = profileSignature(isTamil);
        root.removeAllViews();
        firstAvatar = null;
        heading = null;
        manageBtn = null;
        lastPeekMode = true;
        root.setTranslationY(peekShiftPx);

        // 1. Exact Fire TV "Who's Watching...?" heading (32sp, #F0F0F0, top=140dp)
        heading = new TextView(activity);
        heading.setText(isTamil ? "யார் பார்க்கிறார்கள்?" : "Who's watching?");
        heading.setTextColor(HomeTheme.GRAY_50);
        heading.setTextSize(32f);
        heading.setTypeface(theme.fontRegular);
        heading.setGravity(Gravity.CENTER);
        heading.setIncludeFontPadding(false);
        heading.setAlpha(0f);
        heading.setVisibility(View.INVISIBLE);
        FrameLayout.LayoutParams hLp = new FrameLayout.LayoutParams(
                theme.dp(640), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        hLp.topMargin = theme.dp(140);
        root.addView(heading, hLp);

        // 2. Centered horizontal avatar row (top=216dp, exact match to profile_picker_fragment.xml)
        row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        row.setClipChildren(false);
        row.setClipToPadding(false);

        List<Profiles.Profile> all = Profiles.list(activity);
        int size = theme.dp(HomeTheme.PROFILE_AVATAR_DP);
        int gap = theme.dp(14); // exact Fire TV R.dimen.list_spacing (ProfilePickerFragment.java)

        for (int i = 0; i < all.size(); i++) {
            final Profiles.Profile p = all.get(i);
            ImageView iv = new ImageView(activity);
            iv.setImageDrawable(Profiles.loadAvatarDrawable(activity, p, size));
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            View item = makeCircleItem(iv, HomeTheme.shortLabel(p.name), size,
                    () -> callbacks.onProfileSelected(p));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    theme.dp(HomeTheme.PROFILE_TILE_W_DP), theme.dp(HomeTheme.PROFILE_TILE_H_DP));
            if (i > 0) lp.setMarginStart(gap);
            row.addView(item, lp);
            if (i == 0) firstAvatar = item;
        }

        // Exact Fire TV add_button_circle.xml (#2A2A2A -> #4A4A4A vertical gradient)
        FrameLayout plusCircle = new FrameLayout(activity);
        GradientDrawable plusBg = new GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{0xFF2A2A2A, 0xFF4A4A4A});
        plusBg.setShape(GradientDrawable.OVAL);
        plusCircle.setBackground(plusBg);
        ImageView plus = new ImageView(activity);
        plus.setImageResource(R.drawable.ic_add_nav);
        plus.setColorFilter(0xFFC2C2C2);
        int plusSz = theme.dp(36);
        plusCircle.addView(plus, new FrameLayout.LayoutParams(plusSz, plusSz, Gravity.CENTER));

        View addItem = makeCircleItem(
                plusCircle,
                isTamil ? "கணக்கைச் சேர்" : "Add Profile",
                size,
                callbacks::onAddAccount);
        LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(
                theme.dp(HomeTheme.PROFILE_TILE_W_DP), theme.dp(HomeTheme.PROFILE_TILE_H_DP));
        if (!all.isEmpty()) aLp.setMarginStart(gap);
        row.addView(addItem, aLp);
        if (firstAvatar == null) firstAvatar = addItem;

        FrameLayout.LayoutParams rLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        rLp.topMargin = theme.dp(216);
        root.addView(row, rLp);

        // 3. Exact Fire TV Profile Settings button (228x32dp, 14sp, top=436dp, #1A1A1A focused / #C2C2C2 rest)
        manageBtn = new TextView(activity);
        manageBtn.setText(isTamil ? "கணக்குகளை நிர்வகி" : "Manage accounts");
        manageBtn.setTextColor(0xFFC2C2C2);
        manageBtn.setTextSize(14f);
        manageBtn.setTypeface(theme.fontRegular);
        manageBtn.setGravity(Gravity.CENTER);
        manageBtn.setSingleLine(true);
        manageBtn.setIncludeFontPadding(false);
        manageBtn.setFocusable(false);
        manageBtn.setClickable(true);
        manageBtn.setAlpha(0f);
        manageBtn.setVisibility(View.INVISIBLE);
        manageBtn.setBackground(makeFireTvButtonBg(theme));
        manageBtn.setOnFocusChangeListener((v, f) -> {
            ((TextView) v).setTextColor(f ? 0xFF1A1A1A : 0xFFC2C2C2);
            if (f) callbacks.onItemFocused();
        });
        manageBtn.setOnClickListener(v -> callbacks.onManageAccounts());
        manageBtn.setId(View.generateViewId());
        FrameLayout.LayoutParams mLp = new FrameLayout.LayoutParams(
                theme.dp(228), theme.dp(32), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        mLp.topMargin = theme.dp(436);
        root.addView(manageBtn, mLp);

        int upId = profileDockBtn != null ? profileDockBtn.getId() : View.NO_ID;
        if (firstAvatar != null) {
            if (firstAvatar.getId() == View.NO_ID) firstAvatar.setId(View.generateViewId());
            if (profileDockBtn != null) profileDockBtn.setNextFocusDownId(firstAvatar.getId());
            manageBtn.setNextFocusUpId(firstAvatar.getId());
        }
        manageBtn.setNextFocusDownId(manageBtn.getId());
        manageBtn.setNextFocusLeftId(manageBtn.getId());
        manageBtn.setNextFocusRightId(manageBtn.getId());
        for (int i = 0; i < row.getChildCount(); i++) {
            View av = row.getChildAt(i);
            if (av.getId() == View.NO_ID) av.setId(View.generateViewId());
        }
        for (int i = 0; i < row.getChildCount(); i++) {
            View av = row.getChildAt(i);
            if (upId != View.NO_ID) av.setNextFocusUpId(upId);
            av.setNextFocusDownId(manageBtn.getId());
            av.setNextFocusLeftId(i > 0 ? row.getChildAt(i - 1).getId() : av.getId());
            av.setNextFocusRightId(i < row.getChildCount() - 1 ? row.getChildAt(i + 1).getId() : av.getId());
        }
    }

    static StateListDrawable makeFireTvButtonBg(HomeTheme theme) {
        // Full pill shape (20dp radius) with Fire TV colors (#5A5A5A rest, #DADADA->#FFFFFF focused)
        GradientDrawable focused = new GradientDrawable(
                GradientDrawable.Orientation.RIGHT_LEFT,
                new int[]{0xFFDADADA, 0xFFFFFFFF});
        focused.setCornerRadius(theme.dp(20f));
        GradientDrawable normal = new GradientDrawable();
        normal.setColor(0xFF5A5A5A);
        normal.setCornerRadius(theme.dp(20f));
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, focused);
        states.addState(new int[]{}, normal);
        return states;
    }

    private View makeCircleItem(View inner, String name, int size, Runnable onClick) {
        // Top-anchored FrameLayout matching profile_group.xml / profile_add_button.xml ConstraintLayout:
        // plate=124dp at top=0, avatar/plus=104dp centered at top=10dp, label at top=122dp -> 133dp focused.
        FrameLayout col = new FrameLayout(activity);
        col.setFocusable(true);
        col.setClickable(true);
        col.setClipChildren(false);
        col.setClipToPadding(false);

        int plateSize = theme.dp(HomeTheme.PROFILE_PLATE_DP);
        int innerTop = (plateSize - size) / 2;

        // Exact Fire TV focus_plate.xml oval ring (NO ambient radial glow)
        View focusPlate = new View(activity);
        GradientDrawable plate = new GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{0xFFFFFFFF, 0xFFFFF0DA, 0xFFB4AEA2});
        plate.setShape(GradientDrawable.OVAL);
        focusPlate.setBackground(plate);
        focusPlate.setAlpha(0f);
        col.addView(focusPlate, new FrameLayout.LayoutParams(
                plateSize, plateSize, Gravity.TOP | Gravity.CENTER_HORIZONTAL));

        inner.setElevation(4f * theme.d);
        FrameLayout.LayoutParams innerLp = new FrameLayout.LayoutParams(
                size, size, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        innerLp.topMargin = innerTop;
        col.addView(inner, innerLp);

        TextView tv = new TextView(activity);
        tv.setText(name);
        tv.setTextColor(0xFFC2C2C2);
        tv.setTextSize(14f);
        tv.setTypeface(theme.fontRegular);
        tv.setIncludeFontPadding(false);
        tv.setMaxWidth(theme.dp(100));
        tv.setMaxLines(2);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams tvLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        tvLp.topMargin = theme.dp(122);
        col.addView(tv, tvLp);

        float focusScale = 116f / HomeTheme.PROFILE_AVATAR_DP;
        float labelShiftPx = theme.dp(11); // 122dp -> 133dp (profile_name_selected_margin_top)
        col.setOnFocusChangeListener((v, f) -> {
            long dur = motion ? (f ? HomeTheme.FOCUS_UP_MS : HomeTheme.FOCUS_DOWN_MS) : 0L;
            focusPlate.animate().cancel();
            focusPlate.animate().alpha(f ? 1f : 0f)
                    .setDuration(dur)
                    .setInterpolator(HomeTheme.EASE).start();
            inner.animate().cancel();
            inner.animate().scaleX(f ? focusScale : 1f).scaleY(f ? focusScale : 1f)
                    .setDuration(dur)
                    .setInterpolator(HomeTheme.EASE).start();
            tv.animate().cancel();
            tv.animate().translationY(f ? labelShiftPx : 0f)
                    .setDuration(dur)
                    .setInterpolator(HomeTheme.EASE).start();
            tv.setMaxWidth(theme.dp(f ? 108 : 100));
            tv.setTypeface(f ? theme.fontMedium : theme.fontRegular);
            tv.setTextColor(f ? HomeTheme.GRAY_50 : 0xFFC2C2C2);
            if (f) callbacks.onItemFocused();
        });
        col.setOnClickListener(v -> onClick.run());
        return col;
    }
}
