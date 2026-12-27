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
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.view.KeyEvent;
import android.widget.TextView;

import java.util.List;

/** Use Fire OS's own notification center. Other TVs get a bounded, local card row. */
final class HomeNotifOverlay {
    interface Callbacks {
        void onItemFocused();
        void onOpenSystemAction(String action);
    }

    private final Activity activity;
    private final HomeTheme theme;
    private final Callbacks callbacks;
    private final FrameLayout root;
    private final HorizontalScrollView scroll;
    private final HomeScrollEngine motion;
    private boolean nativeCenter;
    private final LinearLayout listCol;
    private final TextView countLabel;
    private final TextView clearBtn;
    private final int restOffset;

    private boolean isTamil;
    private View firstFocusable;

    HomeNotifOverlay(Activity activity, HomeTheme theme, boolean isTamil, Callbacks callbacks) {
        this.activity = activity;
        this.theme = theme;
        this.isTamil = isTamil;
        this.callbacks = callbacks;
        nativeCenter = nativeIntent().resolveActivity(activity.getPackageManager()) != null;
        TvNotificationService.useLocalCards(!nativeCenter);
        this.restOffset = theme.dp(HomeTheme.DOCK_REST_Y_DP - HomeTheme.DOCK_FLOAT_Y_DP);

        int sidePad = theme.dp(HomeTheme.SIDE_PAD_DP);

        root = new FrameLayout(activity);
        root.setBackgroundColor(HomeTheme.BG_BASE);
        root.setClipChildren(false);
        root.setClipToPadding(false);
        root.setVisibility(View.GONE);
        root.setAlpha(0f);

        LinearLayout shell = new LinearLayout(activity);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setPadding(0, theme.dp(34), 0, theme.dp(24));
        shell.setClipChildren(false);
        root.addView(shell, HomeTheme.matchParent());

        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setPadding(sidePad, 0, sidePad, 0);
        header.setGravity(Gravity.CENTER_VERTICAL);

        countLabel = new TextView(activity);
        countLabel.setTextColor(HomeTheme.GRAY_50);
        countLabel.setTextSize(28f);
        countLabel.setTypeface(theme.fontMedium);
        header.addView(countLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        clearBtn = makePillButton(isTamil ? "அனைத்தும் அழி" : "Clear all", () -> {
            TvNotificationService.dismissAll();
        });
        header.addView(clearBtn);
        shell.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        scroll = new HorizontalScrollView(activity) {
            @Override protected int computeScrollDeltaToGetChildRectOnScreen(android.graphics.Rect r) { return 0; }
        };
        scroll.setFocusable(false);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        motion = new HomeScrollEngine(theme, false, new HomeScrollEngine.Sink() {
            @Override public int getOffset() { return scroll.getScrollX(); }
            @Override public void setOffset(int x) { scroll.scrollTo(x, 0); }
        });
        listCol = new LinearLayout(activity);
        listCol.setOrientation(LinearLayout.HORIZONTAL);
        listCol.setGravity(Gravity.CENTER_VERTICAL);
        listCol.setClipChildren(false);
        listCol.setClipToPadding(false);
        listCol.setPadding(sidePad, 0, sidePad, 0);
        scroll.addView(listCol, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
        shell.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
    }

    private static Intent nativeIntent() {
        return new Intent("com.amazon.tv.action.NOTIFICATION_CENTER").setPackage("com.amazon.tv.notificationcenter");
    }

    boolean openNative() {
        if (!nativeCenter) return false;
        try {
            activity.startActivity(nativeIntent());
            return true;
        } catch (android.content.ActivityNotFoundException | SecurityException e) {
            nativeCenter = false;
            TvNotificationService.useLocalCards(true);
            return false;
        }
    }

    boolean move(KeyEvent event) {
        int key = event.getKeyCode();
        if (key != KeyEvent.KEYCODE_DPAD_LEFT && key != KeyEvent.KEYCODE_DPAD_RIGHT) return false;
        if (event.getAction() != KeyEvent.ACTION_DOWN || motion.shouldConsumeKey(event)) return true;
        int index = listCol.indexOfChild(listCol.findFocus());
        if (index >= 0) {
            boolean right = key == KeyEvent.KEYCODE_DPAD_RIGHT;
            View next = listCol.getChildAt(index + (right ? 1 : -1));
            if (next != null && next.requestFocus()) root.playSoundEffect(right
                    ? android.view.SoundEffectConstants.NAVIGATION_RIGHT : android.view.SoundEffectConstants.NAVIGATION_LEFT);
        }
        return true;
    }

    FrameLayout view() { return root; }
    HorizontalScrollView scrollView() { return scroll; }
    View firstFocusable() { return firstFocusable != null ? firstFocusable : clearBtn; }

    int realCount() {
        return nativeCenter ? 0 : TvNotificationService.count();
    }

    boolean isTopItem(View v) {
        return v == clearBtn || clearBtn.getVisibility() != View.VISIBLE;
    }

    void setActive(boolean active) {
        if (!active) {
            motion.snapTo(0);
            listCol.removeAllViews();
            firstFocusable = null;
        }
        root.setDescendantFocusability(active
                ? ViewGroup.FOCUS_AFTER_DESCENDANTS
                : ViewGroup.FOCUS_BLOCK_DESCENDANTS);
    }

    void applyFloat(float progress) {
        root.setTranslationY(0f);
    }

    void syncLocale(boolean isTamil) {
        this.isTamil = isTamil;
        clearBtn.setText(isTamil ? "அனைத்தும் அழி" : "Clear all");
        if (root.isShown()) rebuild();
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
                    "");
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
            empty.setTextColor(0x99DADADA);
            empty.setTextSize(15f);
            empty.setTypeface(theme.fontRegular);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, theme.dp(42), 0, theme.dp(42));
            listCol.addView(empty, activity.getResources().getDisplayMetrics().widthPixels - theme.dp(104), theme.dp(240));
            return;
        }

        for (int i = 0; i < items.size(); i++) {
            TvNotificationService.Item item = items.get(i);
            CharSequence ago = DateUtils.getRelativeTimeSpanString(
                    item.whenMs, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS);
            String meta = item.appName;
            addCard(item.title, item.body, meta, item.isErrorOrAlert,
                    () -> TvNotificationService.openItem(activity, item), ago);
            View card = listCol.getChildAt(i);
            card.setTag(item.key);
            if (hasClearable) {
                if (i == 0) clearBtn.setId(View.generateViewId());
                card.setId(View.generateViewId());
                card.setNextFocusUpId(clearBtn.getId());
                if (i == 0) clearBtn.setNextFocusDownId(card.getId());
            }
        }
    }

    private void addCard(String title, String body, String meta, boolean alert,
                         Runnable onClick, CharSequence time) {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setFocusable(true);
        card.setClickable(true);
        card.setPadding(theme.dp(18), theme.dp(22), theme.dp(18), theme.dp(16));
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF444444, 0xFF292929});
        bg.setCornerRadius(theme.dp(HomeTheme.CARD_RADIUS_DP));
        card.setBackground(bg);
        card.setOnFocusChangeListener((v, f) -> {
            bg.setColors(f ? new int[]{0xFF696969, 0xFF383838} : new int[]{0xFF444444, 0xFF292929});
            v.animate().scaleX(f ? 1.12f : 1f).scaleY(f ? 1.12f : 1f)
                    .setDuration(HomeTheme.FOCUS_UP_MS).setInterpolator(HomeTheme.EASE).start();
            v.setTranslationZ(f ? theme.dp(10) : 0);
            if (f) {
                callbacks.onItemFocused();
                if (clearBtn.getVisibility() == View.VISIBLE && v.getId() != View.NO_ID) {
                    clearBtn.setNextFocusDownId(v.getId());
                }
                int i = listCol.indexOfChild(v);
                int target = i * theme.dp(234);
                int max = listCol.getChildCount() * theme.dp(234) - theme.dp(10)
                        + theme.dp(104) - activity.getResources().getDisplayMetrics().widthPixels;
                motion.scrollTo(Math.max(0, Math.min(target, max)), true);
            }
        });
        ImageView bell = new ImageView(activity);
        bell.setImageResource(R.drawable.ic_notif_nav);
        bell.setColorFilter(alert ? 0xFFFF9A9A : HomeTheme.GRAY_50);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(theme.dp(76), theme.dp(76));
        iconLp.gravity = Gravity.CENTER_HORIZONTAL;
        iconLp.bottomMargin = theme.dp(30);
        card.addView(bell, iconLp);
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
        TextView timestamp = new TextView(activity);
        timestamp.setText(time);
        timestamp.setTypeface(theme.fontRegular);
        timestamp.setTextColor(0xFFDADADA);
        timestamp.setTextSize(12f);
        timestamp.setGravity(Gravity.BOTTOM);
        card.addView(timestamp, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(theme.dp(224), theme.dp(300));
        if (listCol.getChildCount() > 0) cLp.setMarginStart(theme.dp(10));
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
        bg.setColor(0xFF525252);
        bg.setCornerRadius(theme.dp(14));
        btn.setBackground(bg);
        btn.setOnFocusChangeListener((v, f) -> {
            bg.setColor(f ? 0xFFF0F0F0 : 0xFF525252);
            btn.setTextColor(f ? 0xFF1A1A1A : HomeTheme.GRAY_50);
            if (f) callbacks.onItemFocused();
        });
        btn.setOnClickListener(v -> onClick.run());
        return btn;
    }
}
