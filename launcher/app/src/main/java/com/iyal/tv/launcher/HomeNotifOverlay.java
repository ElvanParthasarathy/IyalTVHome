package com.iyal.tv.launcher;

import android.app.Activity;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.provider.Settings;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Inline real Android Notifications pane matching HomeSettingsPane's exact
 * HomeSpring + floating pill motion (topMargin = NAV_PILL_BOTTOM_DP).
 * Displays only genuine Android NotificationListenerService records (no synthetic cards).
 */
final class HomeNotifOverlay {
    interface Callbacks {
        void onItemFocused();
        void onOpenSystemAction(String action);
    }

    private final Activity activity;
    private final HomeTheme theme;
    private final Callbacks callbacks;
    private final FrameLayout root;
    private final HomePaneScroll scroll;
    private final LinearLayout listCol;
    private final TextView countLabel;
    private final TextView clearBtn;
    private final List<View> topRowItems = new ArrayList<>();
    private final int restOffset;

    private boolean isTamil;
    private View firstFocusable;

    HomeNotifOverlay(Activity activity, HomeTheme theme, boolean isTamil, Callbacks callbacks) {
        this.activity = activity;
        this.theme = theme;
        this.isTamil = isTamil;
        this.callbacks = callbacks;
        this.restOffset = theme.dp(HomeTheme.DOCK_REST_Y_DP - HomeTheme.DOCK_FLOAT_Y_DP);

        int sidePad = theme.dp(HomeTheme.SIDE_PAD_DP);

        root = new FrameLayout(activity);
        root.setClipChildren(false);
        root.setClipToPadding(false);
        root.setVisibility(View.GONE);
        root.setAlpha(0f);

        LinearLayout shell = new LinearLayout(activity);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setPadding(sidePad, theme.dp(20), sidePad, theme.dp(20));
        root.addView(shell, HomeTheme.matchParent());

        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        countLabel = new TextView(activity);
        countLabel.setTextColor(0xB3DADADA);
        countLabel.setTextSize(14f);
        countLabel.setTypeface(theme.fontMedium);
        header.addView(countLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        clearBtn = makePillButton(isTamil ? "அனைத்தும் அழி" : "Clear all", () -> {
            TvNotificationService.dismissAll();
        });
        header.addView(clearBtn);
        shell.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        scroll = new HomePaneScroll(activity, theme);
        scroll.setFocusable(false);
        scroll.setFocusableInTouchMode(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        listCol = new LinearLayout(activity);
        listCol.setOrientation(LinearLayout.VERTICAL);
        listCol.setPadding(0, theme.dp(14), 0, theme.dp(16));
        scroll.addView(listCol, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        shell.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        rebuild();
    }

    FrameLayout view() { return root; }
    ScrollView scrollView() { return scroll; }
    View firstFocusable() { return firstFocusable != null ? firstFocusable : clearBtn; }

    int realCount() {
        return TvNotificationService.count();
    }

    boolean isTopItem(View v) {
        return v == clearBtn || (clearBtn.getVisibility() != View.VISIBLE && topRowItems.contains(v));
    }

    void setActive(boolean active) {
        root.setDescendantFocusability(active
                ? ViewGroup.FOCUS_AFTER_DESCENDANTS
                : ViewGroup.FOCUS_BLOCK_DESCENDANTS);
    }

    void applyFloat(float progress) {
        root.setTranslationY((1f - progress) * restOffset);
        if (progress < 0.05f && scroll.getScrollY() != 0) scroll.resetScroll();
    }

    void syncLocale(boolean isTamil) {
        this.isTamil = isTamil;
        clearBtn.setText(isTamil ? "அனைத்தும் அழி" : "Clear all");
        rebuild();
    }

    void rebuild() {
        View focused = root.findFocus();
        Object key = focused == null ? null : focused.getTag();
        int index = focused == null ? 0 : Math.max(0, listCol.indexOfChild(focused));
        populate();
        if (focused == null || focused.hasFocus() || firstFocusable == null) return;
        View replacement = key == null ? null : listCol.findViewWithTag(key);
        if (replacement == null) replacement = listCol.getChildAt(Math.min(index, listCol.getChildCount() - 1));
        if (replacement != null) replacement.requestFocus();
    }

    private void populate() {
        listCol.removeAllViews();
        topRowItems.clear();
        firstFocusable = null;

        boolean listenerOn = TvNotificationService.isEnabledInSettings(activity)
                || TvNotificationService.isConnected();
        List<TvNotificationService.Item> items = TvNotificationService.snapshot();

        boolean hasClearable = false;
        for (TvNotificationService.Item it : items) {
            if (it.clearable) {
                hasClearable = true;
                break;
            }
        }
        clearBtn.setVisibility(hasClearable ? View.VISIBLE : View.GONE);
        countLabel.setText(items.isEmpty()
                ? (isTamil ? "Android அறிவிப்புகள்" : "Android notifications")
                : ((isTamil ? "Android அறிவிப்புகள்" : "Android notifications") + " (" + items.size() + ")"));

        if (!listenerOn) {
            addCard(isTamil ? "அறிவிப்பு அணுகல் இயக்கப்படவில்லை" : "Notification access is off",
                    isTamil ? "உண்மையான Android அறிவிப்புகளைப் பெற அனுமதி அளிக்கவும்"
                            : "Enable listener access to receive real Android notifications",
                    "Android",
                    false,
                    () -> {
                        try {
                            activity.startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                        } catch (Exception ignored) {
                            callbacks.onOpenSystemAction(Settings.ACTION_SETTINGS);
                        }
                    },
                    true);
            return;
        }

        if (items.isEmpty()) {
            TextView empty = new TextView(activity);
            boolean connected = TvNotificationService.isConnected();
            empty.setText(connected
                    ? (isTamil ? "செயலில் அறிவிப்புகள் இல்லை" : "No active notifications")
                    : (isTamil ? "மீண்டும் இணைக்கத் தேர்ந்தெடுக்கவும்" : "Select to reconnect notifications"));
            empty.setFocusable(true);
            if (!connected) empty.setOnClickListener(v -> TvNotificationService.refreshNow(activity));
            empty.setOnFocusChangeListener((v, f) -> {
                empty.setTextColor(f ? HomeTheme.GRAY_50 : 0x99DADADA);
                if (f) callbacks.onItemFocused();
            });
            firstFocusable = empty;
            topRowItems.add(empty);
            empty.setTextColor(0x99DADADA);
            empty.setTextSize(15f);
            empty.setTypeface(theme.fontRegular);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, theme.dp(42), 0, theme.dp(42));
            listCol.addView(empty);
            return;
        }

        for (int i = 0; i < items.size(); i++) {
            TvNotificationService.Item item = items.get(i);
            CharSequence ago = DateUtils.getRelativeTimeSpanString(
                    item.whenMs, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS);
            String meta = item.appName + " · " + ago + (item.clearable ? "" : " · System");
            addCard(item.title, item.body, meta, item.isErrorOrAlert,
                    () -> TvNotificationService.openItem(activity, item), i == 0);
            View card = listCol.getChildAt(i);
            card.setTag(item.key);
            if (i == 0 && hasClearable) {
                clearBtn.setId(View.generateViewId());
                card.setId(View.generateViewId());
                card.setNextFocusUpId(clearBtn.getId());
                clearBtn.setNextFocusDownId(card.getId());
            }
        }
    }

    private void addCard(String title, String body, String meta, boolean alert,
                         Runnable onClick, boolean isFirst) {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setFocusable(true);
        card.setClickable(true);
        card.setPadding(theme.dp(18), theme.dp(13), theme.dp(18), theme.dp(13));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(alert ? 0xFF332626 : 0xFF2A2A2A);
        bg.setCornerRadius(theme.dp(HomeTheme.SETTINGS_CARD_RADIUS_DP));
        bg.setStroke(theme.dp(1), alert ? 0x55FF6B6B : 0x22FFFFFF);
        card.setBackground(bg);

        card.setOnFocusChangeListener((v, f) -> {
            bg.setColor(f ? (alert ? 0xFF423030 : 0xFF383838) : (alert ? 0xFF332626 : 0xFF2A2A2A));
            bg.setStroke(theme.dp(f ? 2 : 1), f ? 0xFFF3E4D0 : (alert ? 0x55FF6B6B : 0x22FFFFFF));
            if (f) callbacks.onItemFocused();
        });
        card.setOnClickListener(v -> onClick.run());

        TextView metaTv = new TextView(activity);
        metaTv.setText(meta);
        metaTv.setTextColor(alert ? 0xFFFF9A9A : 0x99DADADA);
        metaTv.setTextSize(11.5f);
        metaTv.setTypeface(theme.fontMedium);
        metaTv.setSingleLine(true);
        metaTv.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(metaTv);

        TextView titleTv = new TextView(activity);
        titleTv.setText(title);
        titleTv.setTextColor(HomeTheme.GRAY_50);
        titleTv.setTextSize(15.5f);
        titleTv.setTypeface(theme.fontMedium);
        titleTv.setMaxLines(2);
        titleTv.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.topMargin = theme.dp(3);
        card.addView(titleTv, tLp);

        if (body != null && !body.isEmpty()) {
            TextView bodyTv = new TextView(activity);
            bodyTv.setText(body);
            bodyTv.setTextColor(0xBBDADADA);
            bodyTv.setTextSize(13f);
            bodyTv.setTypeface(theme.fontRegular);
            bodyTv.setMaxLines(3);
            bodyTv.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            bLp.topMargin = theme.dp(3);
            card.addView(bodyTv, bLp);
        }

        if (firstFocusable == null) firstFocusable = card;
        if (isFirst) topRowItems.add(card);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.bottomMargin = theme.dp(10);
        listCol.addView(card, cLp);
    }

    private TextView makePillButton(String text, Runnable onClick) {
        TextView btn = new TextView(activity);
        btn.setText(text);
        btn.setTextColor(HomeTheme.GRAY_50);
        btn.setTextSize(12.5f);
        btn.setTypeface(theme.fontMedium);
        btn.setFocusable(true);
        btn.setClickable(true);
        btn.setPadding(theme.dp(14), theme.dp(6), theme.dp(14), theme.dp(6));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF383838);
        bg.setCornerRadius(theme.dp(14));
        btn.setBackground(bg);
        btn.setOnFocusChangeListener((v, f) -> {
            bg.setColor(f ? 0xFFF0F0F0 : 0xFF383838);
            btn.setTextColor(f ? 0xFF1A1A1A : HomeTheme.GRAY_50);
            if (f) callbacks.onItemFocused();
        });
        btn.setOnClickListener(v -> onClick.run());
        return btn;
    }
}
