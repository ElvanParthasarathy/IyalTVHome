package com.iyal.tv.launcher;

import android.app.Notification;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Lightweight NotificationListenerService capturing active TV & app notifications
 * (errors, updates, downloads, pairing alerts) for the navbar Notifications panel.
 */
public final class TvNotificationService extends NotificationListenerService {
    static final class Item {
        final String key;
        final String pkg;
        final String appName;
        final String title;
        final String body;
        final long whenMs;
        final boolean clearable;
        final boolean isErrorOrAlert;
        final PendingIntent intent;

        Item(String key, String pkg, String appName, String title, String body,
             long whenMs, boolean clearable, boolean isErrorOrAlert, PendingIntent intent) {
            this.key = key;
            this.pkg = pkg;
            this.appName = appName;
            this.title = title;
            this.body = body;
            this.whenMs = whenMs;
            this.clearable = clearable;
            this.isErrorOrAlert = isErrorOrAlert;
            this.intent = intent;
        }
    }

    interface Listener {
        void onNotificationsChanged();
    }

    private static final int MAX_ITEMS = 30;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final List<Item> ITEMS = new ArrayList<>();
    private static volatile WeakReference<TvNotificationService> instanceRef = new WeakReference<>(null);
    private static volatile Listener activeListener;
    private static volatile boolean localCards;

    static void useLocalCards(boolean enabled) {
        localCards = enabled;
        if (!enabled) {
            synchronized (ITEMS) { ITEMS.clear(); }
        } else {
            TvNotificationService service = instanceRef.get();
            if (service != null) service.rebuildFromActive();
        }
    }

    static void setListener(Listener listener) {
        activeListener = listener;
    }

    static void clearListener(Listener listener) {
        if (activeListener == listener) activeListener = null;
    }

    static boolean isConnected() {
        return instanceRef.get() != null;
    }

    static boolean isEnabledInSettings(Context ctx) {
        try {
            String flat = Settings.Secure.getString(ctx.getContentResolver(), "enabled_notification_listeners");
            if (flat == null || flat.isEmpty()) return false;
            String target = new ComponentName(ctx, TvNotificationService.class).flattenToString();
            String shortTarget = new ComponentName(ctx, TvNotificationService.class).flattenToShortString();
            for (String entry : flat.split(":")) {
                if (target.equals(entry) || shortTarget.equals(entry)) return true;
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    static List<Item> snapshot() {
        synchronized (ITEMS) {
            return new ArrayList<>(ITEMS);
        }
    }

    static int count() {
        synchronized (ITEMS) {
            return ITEMS.size();
        }
    }

    static void refreshNow(Context ctx) {
        TvNotificationService svc = instanceRef.get();
        if (svc != null) {
            svc.rebuildFromActive();
        } else if (isEnabledInSettings(ctx)) {
            try {
                NotificationListenerService.requestRebind(
                        new ComponentName(ctx, TvNotificationService.class));
            } catch (Exception ignored) {
            }
        }
    }

    static void dismissAll() {
        TvNotificationService svc = instanceRef.get();
        if (svc == null) return;
        List<String> keys = new ArrayList<>();
        for (Item item : snapshot()) if (item.clearable) keys.add(item.key);
        if (keys.isEmpty()) return;
        try {
            svc.cancelNotifications(keys.toArray(new String[0]));
        } catch (RuntimeException ignored) {
            svc.rebuildFromActive();
        }
        // Only system removal callbacks change the list. Preserve ongoing and filtered entries.
    }

    static void openItem(Context ctx, Item item) {
        if (item == null) return;
        if (item.intent != null) {
            try {
                item.intent.send();
                return;
            } catch (Exception ignored) {
            }
        }
        if (item.pkg != null && !item.pkg.isEmpty()) {
            try {
                Intent launch = ctx.getPackageManager().getLeanbackLaunchIntentForPackage(item.pkg);
                if (launch == null) launch = ctx.getPackageManager().getLaunchIntentForPackage(item.pkg);
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(launch);
                }
            } catch (Exception ignored) {
            }
        }
    }

    private static void notifyUi() {
        MAIN.post(() -> {
            Listener l = activeListener;
            if (l != null) l.onNotificationsChanged();
        });
    }

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        instanceRef = new WeakReference<>(this);
        rebuildFromActive();
    }

    @Override
    public void onListenerDisconnected() {
        super.onListenerDisconnected();
        if (instanceRef.get() != this) return;
        instanceRef = new WeakReference<>(null);
        synchronized (ITEMS) { ITEMS.clear(); }
        notifyUi();
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        rebuildFromActive();
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        rebuildFromActive();
    }

    private void rebuildFromActive() {
        if (!localCards) return;
        StatusBarNotification[] active;
        try {
            active = getActiveNotifications();
        } catch (Exception e) {
            return;
        }
        if (active == null) return;

        PackageManager pm = getPackageManager();
        String selfPkg = getPackageName();
        List<Item> next = new ArrayList<>();
        for (StatusBarNotification sbn : active) {
            if (sbn == null) continue;
            Notification n = sbn.getNotification();
            if (n == null) continue;
            String pkg = sbn.getPackageName();
            if (selfPkg.equals(pkg)) continue;

            // Keep all real Android notifications (clearable + real system/USB/error alerts),
            // skipping only silent media-playback transport controls and empty entries.
            String cat = n.category;
            String ch = android.os.Build.VERSION.SDK_INT >= 26 ? n.getChannelId() : "";
            if (Notification.CATEGORY_TRANSPORT.equals(cat)
                    || "MediaPlayback".equals(ch)
                    || "com.amazon.alexa.externalmediaplayer.fireos".equals(pkg)) {
                continue;
            }
            boolean isAlert = Notification.CATEGORY_ERROR.equals(cat)
                    || Notification.CATEGORY_SYSTEM.equals(cat);
            boolean isSystemAndroid = "android".equals(pkg);
            if (!sbn.isClearable() && !isAlert && !isSystemAndroid) continue;

            Bundle ex = n.extras;
            String title = ex != null ? str(ex.getCharSequence(Notification.EXTRA_TITLE)) : "";
            String body = ex != null ? str(ex.getCharSequence(Notification.EXTRA_BIG_TEXT)) : "";
            if (body.isEmpty() && ex != null) body = str(ex.getCharSequence(Notification.EXTRA_TEXT));
            if (title.isEmpty() && body.isEmpty()) continue;

            String appName = pkg;
            try {
                ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
                CharSequence label = pm.getApplicationLabel(ai);
                if (!TextUtils.isEmpty(label)) appName = label.toString();
            } catch (Exception ignored) {
            }
            if (title.isEmpty()) title = appName;

            next.add(new Item(
                    sbn.getKey(), pkg, appName, title, body,
                    sbn.getPostTime(), sbn.isClearable(), isAlert, n.contentIntent));
        }

        Collections.sort(next, Comparator.comparingLong((Item a) -> a.whenMs).reversed());
        if (next.size() > MAX_ITEMS) next = new ArrayList<>(next.subList(0, MAX_ITEMS));

        synchronized (ITEMS) {
            ITEMS.clear();
            ITEMS.addAll(next);
        }
        notifyUi();
    }

    private static String str(CharSequence cs) {
        return cs == null ? "" : cs.toString().trim();
    }
}
