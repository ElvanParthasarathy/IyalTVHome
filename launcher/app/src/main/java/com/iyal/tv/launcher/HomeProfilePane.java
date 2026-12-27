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
        void onEditProfile(Profiles.Profile profile);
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
    private final java.util.List<View> avatarViews = new java.util.ArrayList<>();
    private final java.util.List<View> editButtons = new java.util.ArrayList<>();
    private final java.util.Map<String, View> editByProfileId = new java.util.HashMap<>();
    private final java.util.Map<String, View> avatarByProfileId = new java.util.HashMap<>();
    private final java.util.Map<String, Runnable> lightGroupByProfileId = new java.util.HashMap<>();
    private final java.util.List<Runnable> hideAllVisuals = new java.util.ArrayList<>();
    private String boundProfiles;

    private String profileSignature(boolean isTamil) {
        String locTag = activity.getResources().getConfiguration().getLocales().get(0).toLanguageTag();
        StringBuilder key = new StringBuilder(locTag).append(':').append(isTamil);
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
        for (Runnable hide : hideAllVisuals) hide.run();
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
        return v != null && avatarViews.contains(v);
    }

    boolean isEditBtn(View v) {
        return v != null && editButtons.contains(v);
    }

    boolean isManageBtn(View v) {
        return manageBtn != null && v == manageBtn;
    }

    View manageBtn() {
        return manageBtn;
    }

    private boolean isOverlayBlocked() {
        android.view.ViewParent p = root.getParent();
        while (p instanceof ViewGroup) {
            if (((ViewGroup) p).getDescendantFocusability() == ViewGroup.FOCUS_BLOCK_DESCENDANTS) return true;
            p = p.getParent();
        }
        return false;
    }

    void focusProfileEdit(String profileId) {
        Runnable light = profileId != null ? lightGroupByProfileId.get(profileId) : null;
        if (light != null) light.run();
        View edit = profileId != null ? editByProfileId.get(profileId) : null;
        if (edit != null) {
            edit.setVisibility(View.VISIBLE);
            edit.setAlpha(1f);
            edit.setFocusable(true);
            if (manageBtn != null) manageBtn.setNextFocusUpId(edit.getId());
            edit.requestFocus();
            return;
        }
        View av = profileId != null ? avatarByProfileId.get(profileId) : null;
        if (av != null) av.requestFocus();
        else if (firstAvatar != null) firstAvatar.requestFocus();
    }

    void rebuild(View profileDockBtn, boolean isTamil) {
        boundProfiles = profileSignature(isTamil);
        root.removeAllViews();
        avatarViews.clear();
        editButtons.clear();
        editByProfileId.clear();
        avatarByProfileId.clear();
        lightGroupByProfileId.clear();
        hideAllVisuals.clear();
        firstAvatar = null;
        heading = null;
        manageBtn = null;
        lastPeekMode = true;
        root.setTranslationY(peekShiftPx);

        // 1. Exact Fire TV "Who's Watching...?" heading (32sp, #F0F0F0, top=140dp)
        heading = new TextView(activity);
        heading.setText(activity.getString(R.string.profile_whos));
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

        // 3. Exact Fire TV Profile Settings button (228x32dp, 14sp, top=436dp, #1A1A1A focused / #C2C2C2 rest)
        manageBtn = new TextView(activity);
        manageBtn.setText(activity.getString(R.string.manage_accounts));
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

        List<Profiles.Profile> all = Profiles.list(activity);
        int size = theme.dp(HomeTheme.PROFILE_AVATAR_DP);
        int gap = theme.dp(14); // exact Fire TV R.dimen.list_spacing (ProfilePickerFragment.java)
        int slotW = theme.dp(HomeTheme.PROFILE_TILE_W_DP);
        int slotH = theme.dp(202);

        for (int i = 0; i < all.size(); i++) {
            final Profiles.Profile p = all.get(i);
            ImageView iv = new ImageView(activity);
            iv.setImageDrawable(Profiles.loadAvatarDrawable(activity, p, size));
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            View[] parts = makeProfileSlot(iv, HomeTheme.shortLabel(p.name), size, p,
                    () -> callbacks.onProfileSelected(p),
                    () -> callbacks.onEditProfile(p));
            View slot = parts[0];
            View av = parts[1];
            View edit = parts[2];
            av.setId(View.generateViewId());
            edit.setId(View.generateViewId());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(slotW, slotH);
            if (i > 0) lp.setMarginStart(gap);
            row.addView(slot, lp);
            avatarViews.add(av);
            editButtons.add(edit);
            avatarByProfileId.put(p.id, av);
            editByProfileId.put(p.id, edit);
            if (i == 0) firstAvatar = av;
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

        View[] addParts = makeProfileSlot(
                plusCircle,
                activity.getString(R.string.profile_add),
                size,
                null,
                callbacks::onAddAccount,
                null);
        View addSlot = addParts[0];
        View addItem = addParts[1];
        addItem.setId(View.generateViewId());
        LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(slotW, slotH);
        if (!all.isEmpty()) aLp.setMarginStart(gap);
        row.addView(addSlot, aLp);
        avatarViews.add(addItem);
        if (firstAvatar == null) firstAvatar = addItem;

        FrameLayout.LayoutParams rLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        rLp.topMargin = theme.dp(216);
        root.addView(row, rLp);

        int upId = profileDockBtn != null ? profileDockBtn.getId() : View.NO_ID;
        if (firstAvatar != null) {
            if (profileDockBtn != null) profileDockBtn.setNextFocusDownId(firstAvatar.getId());
            View firstDown = !editButtons.isEmpty() ? editButtons.get(0) : firstAvatar;
            manageBtn.setNextFocusUpId(firstDown.getId());
        }
        manageBtn.setNextFocusDownId(manageBtn.getId());
        manageBtn.setNextFocusLeftId(manageBtn.getId());
        manageBtn.setNextFocusRightId(manageBtn.getId());
        for (int i = 0; i < avatarViews.size(); i++) {
            View av = avatarViews.get(i);
            if (upId != View.NO_ID) av.setNextFocusUpId(upId);
            av.setNextFocusLeftId(i > 0 ? avatarViews.get(i - 1).getId() : av.getId());
            av.setNextFocusRightId(i < avatarViews.size() - 1 ? avatarViews.get(i + 1).getId() : av.getId());
            if (i < editButtons.size()) {
                View edit = editButtons.get(i);
                av.setNextFocusDownId(edit.getId());
                edit.setNextFocusUpId(av.getId());
                edit.setNextFocusDownId(manageBtn.getId());
                edit.setNextFocusLeftId(edit.getId());
                edit.setNextFocusRightId(edit.getId());
            } else {
                av.setNextFocusDownId(manageBtn.getId());
            }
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

    private View[] makeProfileSlot(View inner, String name, int size, Profiles.Profile profile,
                                   Runnable onClick, Runnable onEdit) {
        FrameLayout slot = new FrameLayout(activity);
        slot.setFocusable(false);
        slot.setClipChildren(false);
        slot.setClipToPadding(false);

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
        slot.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, theme.dp(166), Gravity.TOP | Gravity.CENTER_HORIZONTAL));

        // Optional inline circular pencil edit button matching stock Fire TV (~28dp, #5A5A5A rest / #DADADA focused).
        final FrameLayout pencil;
        final ImageView pencilGlyph;
        final GradientDrawable pencilRest;
        final GradientDrawable pencilFocus;
        if (profile != null && onEdit != null) {
            pencil = new FrameLayout(activity);
            pencil.setFocusable(false);
            pencil.setClickable(true);
            pencil.setAlpha(0f);
            pencil.setVisibility(View.INVISIBLE);
            pencil.setContentDescription(activity.getString(R.string.profile_edit_one) + " " + profile.name);
            pencilRest = new GradientDrawable();
            pencilRest.setShape(GradientDrawable.OVAL);
            pencilRest.setColor(0xFF5A5A5A);
            pencilFocus = new GradientDrawable(
                    GradientDrawable.Orientation.RIGHT_LEFT,
                    new int[]{0xFFDADADA, 0xFFFFFFFF});
            pencilFocus.setShape(GradientDrawable.OVAL);
            pencil.setBackground(pencilRest);
            pencilGlyph = new ImageView(activity);
            pencilGlyph.setImageResource(R.drawable.ic_edit_profile);
            pencilGlyph.setColorFilter(0xFFF0F0F0);
            int iconSz = theme.dp(14);
            pencil.addView(pencilGlyph, new FrameLayout.LayoutParams(iconSz, iconSz, Gravity.CENTER));
            FrameLayout.LayoutParams pLp = new FrameLayout.LayoutParams(
                    theme.dp(28), theme.dp(28), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
            pLp.topMargin = theme.dp(169);
            slot.addView(pencil, pLp);
        } else {
            pencil = null;
            pencilGlyph = null;
            pencilRest = null;
            pencilFocus = null;
        }

        final float focusScale = 116f / HomeTheme.PROFILE_AVATAR_DP;
        final float labelShiftPx = theme.dp(11);
        final boolean[] groupLit = {false};
        final boolean[] avatarLit = {false};
        final java.util.function.BiConsumer<Boolean, Boolean> setGroupVisual = (lit, ring) -> {
            long dur = motion ? ((lit || ring) ? HomeTheme.FOCUS_UP_MS : HomeTheme.FOCUS_DOWN_MS) : 0L;
            if (avatarLit[0] != ring) {
                avatarLit[0] = ring;
                focusPlate.animate().cancel();
                focusPlate.animate().alpha(ring ? 1f : 0f).setDuration(dur).setInterpolator(HomeTheme.EASE).start();
                inner.animate().cancel();
                inner.animate().scaleX(ring ? focusScale : 1f).scaleY(ring ? focusScale : 1f)
                        .setDuration(dur).setInterpolator(HomeTheme.EASE).start();
                tv.animate().cancel();
                tv.animate().translationY(ring ? labelShiftPx : 0f).setDuration(dur).setInterpolator(HomeTheme.EASE).start();
                tv.setMaxWidth(theme.dp(ring ? 108 : 100));
                tv.setTypeface(ring ? theme.fontMedium : theme.fontRegular);
                tv.setTextColor(ring ? HomeTheme.GRAY_50 : 0xFFC2C2C2);
            }
            if (groupLit[0] != lit) {
                groupLit[0] = lit;
                if (pencil != null) {
                    pencil.animate().cancel();
                    if (lit) {
                        pencil.setFocusable(true);
                        pencil.setVisibility(View.VISIBLE);
                        if (dur == 0L) pencil.setAlpha(1f);
                        else pencil.animate().alpha(1f).setDuration(dur).setInterpolator(HomeTheme.EASE).start();
                    } else {
                        pencil.setFocusable(false);
                        if (dur == 0L) {
                            pencil.setAlpha(0f);
                            pencil.setVisibility(View.INVISIBLE);
                        } else {
                            pencil.animate().alpha(0f).setDuration(dur).setInterpolator(HomeTheme.EASE)
                                    .withEndAction(() -> {
                                        if (!groupLit[0]) pencil.setVisibility(View.INVISIBLE);
                                    }).start();
                        }
                    }
                }
            }
        };
        hideAllVisuals.add(() -> {
            groupLit[0] = false;
            avatarLit[0] = false;
            focusPlate.animate().cancel();
            focusPlate.setAlpha(0f);
            inner.animate().cancel();
            inner.setScaleX(1f);
            inner.setScaleY(1f);
            tv.animate().cancel();
            tv.setTranslationY(0f);
            tv.setTypeface(theme.fontRegular);
            tv.setTextColor(0xFFC2C2C2);
            if (pencil != null) {
                pencil.animate().cancel();
                pencil.setAlpha(0f);
                pencil.setVisibility(View.INVISIBLE);
                pencil.setFocusable(false);
                pencil.setBackground(pencilRest);
                pencilGlyph.setColorFilter(0xFFF0F0F0);
            }
        });

        if (profile != null && onEdit != null) {
            lightGroupByProfileId.put(profile.id, () -> setGroupVisual.accept(true, false));
        }
        col.setOnFocusChangeListener((v, f) -> {
            if (f) {
                setGroupVisual.accept(true, true);
                if (manageBtn != null) {
                    manageBtn.setNextFocusUpId(pencil != null ? pencil.getId() : col.getId());
                }
                callbacks.onItemFocused();
            } else {
                slot.post(() -> {
                    if (isOverlayBlocked()) return;
                    if (!col.hasFocus() && (pencil == null || !pencil.hasFocus())) {
                        setGroupVisual.accept(false, false);
                    }
                });
            }
        });
        col.setOnClickListener(v -> onClick.run());

        if (pencil != null) {
            pencil.setOnFocusChangeListener((v, f) -> {
                pencil.setBackground(f ? pencilFocus : pencilRest);
                pencilGlyph.setColorFilter(f ? 0xFF1A1A1A : 0xFFF0F0F0);
                if (f) {
                    // Match stock Fire TV: hide avatar ring while the pencil edit button has focus.
                    setGroupVisual.accept(true, false);
                    if (manageBtn != null) manageBtn.setNextFocusUpId(pencil.getId());
                    callbacks.onItemFocused();
                } else {
                    slot.post(() -> {
                        if (isOverlayBlocked()) return;
                        if (!col.hasFocus() && !pencil.hasFocus()) {
                            setGroupVisual.accept(false, false);
                        }
                    });
                }
            });
            pencil.setOnClickListener(v -> onEdit.run());
        }
        return new View[]{slot, col, pencil};
    }
}
