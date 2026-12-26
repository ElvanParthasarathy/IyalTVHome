package com.iyal.tv.launcher;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Environment;
import android.os.StatFs;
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

import java.util.List;

/**
 * Right-aligned Notifications & TV Health Alerts drawer matching #1A1A1A / Elvan Sans style.
 * Always shows built-in alerts (offline Wi-Fi, low storage, listener access state) even before
 * NotificationListenerService permission is granted, plus live system/app notifications.
 */
final class HomeNotifOverlay {
    interface Callbacks {
        HomeShell.NetworkState networkState();
        void onOpenSystemAction(String action);
        void onClosed();
    }

    private final Activity activity;
    private final HomeTheme theme;
    private final Callbacks callbacks;
    private final FrameLayout root;
    private final LinearLayout listCol;
    private final TextView titleView;
    private final TextView clearBtn;
    private final TextView closeBtn;

    private boolean isTamil;
    private boolean open = false;
    private View firstFocusable;

    HomeNotifOverlay(Activity activity, HomeTheme theme, boolean isTamil, Callbacks callbacks) {
        this.activity = activity;
        this.theme = theme;
        this.isTamil = isTamil;
        this.callbacks = callbacks;

        root = new FrameLayout(activity);
        root.setBackgroundColor(0x99000000);
        root.setVisibility(View.GONE);
        root.setAlpha(0f);
        root.setClickable(true);
        root.setFocusable(false);
        root.setTranslationZ(90f * theme.d);
        root.setElevation(90f * theme.d);
        root.setOnClickListener(v -> close());

        LinearLayout panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(0xFF1F1F1F);
        panel.setClickable(true);
        panel.setPadding(theme.dp(24), theme.dp(28), theme.dp(24), theme.dp(20));
        FrameLayout.LayoutParams pLp = new FrameLayout.LayoutParams(
                theme.dp(430), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END);
        root.addView(panel, pLp);

        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        titleView = new TextView(activity);
        titleView.setText(isTamil ? "அறிவிப்புகள்" : "Notifications");
        titleView.setTextColor(HomeTheme.GRAY_50);
        titleView.setTextSize(22f);
        titleView.setTypeface(theme.fontMedium);
        header.addView(titleView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        clearBtn = makePillButton(isTamil ? "அனைத்தும் அழி" : "Clear all", () -> {
            TvNotificationService.dismissAll();
            rebuild();
        });
        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cbLp.setMarginEnd(theme.dp(8));
        header.addView(clearBtn, cbLp);

        closeBtn = makePillButton(isTamil ? "மூடு" : "Close", this::close);
        header.addView(closeBtn);
        panel.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ScrollView scroll = new ScrollView(activity);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        listCol = new LinearLayout(activity);
        listCol.setOrientation(LinearLayout.VERTICAL);
        listCol.setPadding(0, theme.dp(16), 0, theme.dp(12));
        scroll.addView(listCol, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
    }

    FrameLayout view() { return root; }
    boolean isOpen() { return open; }

    int alertCount() {
        int n = TvNotificationService.count();
        HomeShell.NetworkState ns = callbacks.networkState();
        if (ns != null && !ns.online) n++;
        if (isStorageLow()) n++;
        return n;
    }

    void syncLocale(boolean isTamil) {
        this.isTamil = isTamil;
        titleView.setText(isTamil ? "அறிவிப்புகள்" : "Notifications");
        clearBtn.setText(isTamil ? "அனைத்தும் அழி" : "Clear all");
        closeBtn.setText(isTamil ? "மூடு" : "Close");
        if (open) rebuild();
    }

    void open() {
        open = true;
        TvNotificationService.refreshNow(activity);
        rebuild();
        root.setVisibility(View.VISIBLE);
        root.animate().cancel();
        root.setAlpha(0f);
        root.animate().alpha(1f).setDuration(180).setInterpolator(HomeTheme.EASE).start();
        root.post(() -> {
            if (firstFocusable != null) firstFocusable.requestFocus();
            else closeBtn.requestFocus();
        });
    }

    void close() {
        if (!open) return;
        open = false;
        root.animate().cancel();
        root.animate().alpha(0f).setDuration(140).withEndAction(() -> {
            root.setVisibility(View.GONE);
            callbacks.onClosed();
        }).start();
    }

    boolean handleBack() {
        if (!open) return false;
        close();
        return true;
    }

    void refreshIfOpen() {
        if (open) rebuild();
    }

    private void rebuild() {
        listCol.removeAllViews();
        firstFocusable = null;

        // Section 1: TV / Launcher Health Alerts (always available)
        HomeShell.NetworkState ns = callbacks.networkState();
        if (ns != null && !ns.online) {
            addCard(isTamil ? "இணையம் துண்டிக்கப்பட்டுள்ளது" : "No internet connection",
                    isTamil ? "வைஃபை அமைப்புகளைத் திறக்க அழுத்தவும்" : "Press OK to open Wi-Fi settings",
                    isTamil ? "பிணையம்" : "Network",
                    true,
                    () -> {
                        close();
                        callbacks.onOpenSystemAction(Settings.ACTION_WIFI_SETTINGS);
                    });
        }
        if (isStorageLow()) {
            long mb = availableStorageMb();
            addCard(isTamil ? "சேமிப்பு இடம் குறைவு" : "Low storage space",
                    (isTamil ? "மீதமுள்ள இடம்: " : "Remaining free space: ") + mb + " MB",
                    isTamil ? "சேமிப்பு" : "Storage",
                    true,
                    () -> {
                        close();
                        callbacks.onOpenSystemAction(Settings.ACTION_MANAGE_ALL_APPLICATIONS_SETTINGS);
                    });
        }
        boolean listenerOn = TvNotificationService.isEnabledInSettings(activity)
                || TvNotificationService.isConnected();
        if (!listenerOn) {
            addCard(isTamil ? "கணினி அறிவிப்பு அனுமதி தேவை" : "Notification access not granted",
                    isTamil ? "பிற செயலி பிழைகளைக் காண அனுமதி அளிக்கவும் (Fire TV-இல் adb வழியாக இயக்கவும்)"
                            : "Enable notification access to show app & system errors (grant via adb on Fire TV)",
                    isTamil ? "அனுமதி" : "Setup",
                    false,
                    () -> {
                        try {
                            close();
                            activity.startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                        } catch (Exception ignored) {
                            callbacks.onOpenSystemAction(Settings.ACTION_SETTINGS);
                        }
                    });
        }

        // Section 2: Active System & App Notifications
        List<TvNotificationService.Item> items = TvNotificationService.snapshot();
        clearBtn.setVisibility(items.isEmpty() ? View.GONE : View.VISIBLE);

        if (!items.isEmpty()) {
            for (TvNotificationService.Item item : items) {
                CharSequence ago = DateUtils.getRelativeTimeSpanString(
                        item.whenMs, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS);
                String meta = item.appName + " · " + ago;
                addCard(item.title, item.body, meta, item.isErrorOrAlert, () -> {
                    close();
                    TvNotificationService.openItem(activity, item);
                });
            }
        } else if (listCol.getChildCount() == 0) {
            TextView empty = new TextView(activity);
            empty.setText(isTamil ? "அறிவிப்புகள் ஏதுமில்லை" : "No notifications");
            empty.setTextColor(0x99DADADA);
            empty.setTextSize(15f);
            empty.setTypeface(theme.fontRegular);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, theme.dp(48), 0, theme.dp(48));
            listCol.addView(empty);
        } else if (listenerOn) {
            TextView empty = new TextView(activity);
            empty.setText(isTamil ? "புதிய செயலி அறிவிப்புகள் இல்லை" : "No active app notifications");
            empty.setTextColor(0x88DADADA);
            empty.setTextSize(14f);
            empty.setTypeface(theme.fontRegular);
            empty.setPadding(theme.dp(4), theme.dp(12), theme.dp(4), 0);
            listCol.addView(empty);
        }
    }

    private void addCard(String title, String body, String meta, boolean alert, Runnable onClick) {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setFocusable(true);
        card.setClickable(true);
        card.setPadding(theme.dp(16), theme.dp(12), theme.dp(16), theme.dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(alert ? 0xFF332626 : 0xFF2A2A2A);
        bg.setCornerRadius(theme.dp(10));
        bg.setStroke(theme.dp(1), alert ? 0x55FF6B6B : 0x22FFFFFF);
        card.setBackground(bg);

        card.setOnFocusChangeListener((v, f) -> {
            bg.setColor(f ? (alert ? 0xFF423030 : 0xFF3A3A3A) : (alert ? 0xFF332626 : 0xFF2A2A2A));
            bg.setStroke(theme.dp(f ? 2 : 1), f ? 0xFFF3E4D0 : (alert ? 0x55FF6B6B : 0x22FFFFFF));
        });
        card.setOnClickListener(v -> onClick.run());

        TextView metaTv = new TextView(activity);
        metaTv.setText(meta);
        metaTv.setTextColor(alert ? 0xFFFF9A9A : 0x99DADADA);
        metaTv.setTextSize(11f);
        metaTv.setTypeface(theme.fontMedium);
        metaTv.setSingleLine(true);
        metaTv.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(metaTv);

        TextView titleTv = new TextView(activity);
        titleTv.setText(title);
        titleTv.setTextColor(HomeTheme.GRAY_50);
        titleTv.setTextSize(15f);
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
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.bottomMargin = theme.dp(10);
        listCol.addView(card, cLp);
    }

    private TextView makePillButton(String text, Runnable onClick) {
        TextView btn = new TextView(activity);
        btn.setText(text);
        btn.setTextColor(HomeTheme.GRAY_50);
        btn.setTextSize(12f);
        btn.setTypeface(theme.fontMedium);
        btn.setFocusable(true);
        btn.setClickable(true);
        btn.setPadding(theme.dp(12), theme.dp(6), theme.dp(12), theme.dp(6));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF383838);
        bg.setCornerRadius(theme.dp(14));
        btn.setBackground(bg);
        btn.setOnFocusChangeListener((v, f) -> {
            bg.setColor(f ? 0xFFF0F0F0 : 0xFF383838);
            btn.setTextColor(f ? 0xFF1A1A1A : HomeTheme.GRAY_50);
        });
        btn.setOnClickListener(v -> onClick.run());
        return btn;
    }

    private static boolean isStorageLow() {
        return availableStorageMb() < 500L;
    }

    private static long availableStorageMb() {
        try {
            StatFs fs = new StatFs(Environment.getDataDirectory().getPath());
            return fs.getAvailableBytes() / (1024L * 1024L);
        } catch (Exception e) {
            return Long.MAX_VALUE;
        }
    }
}
