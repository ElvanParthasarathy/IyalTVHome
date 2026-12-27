package com.iyal.tv.launcher;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;
import android.view.View;
import java.util.ArrayList;

/** One bounded, on-demand shelf. No polling, artwork downloads or background playback. */
final class HomeContextRow {
    static final class Action {
        final int icon;
        final String title;
        final String hint;
        final android.graphics.drawable.Drawable artwork;
        final Runnable run;

        Action(int icon, String title, Runnable run) {
            this(icon, title, null, null, run);
        }

        Action(int icon, String title, String hint, android.graphics.drawable.Drawable artwork, Runnable run) {
            this.icon = icon;
            this.title = title;
            this.hint = hint;
            this.artwork = artwork;
            this.run = run;
        }
    }

    static final class Shelf {
        String owner;
        String heading;
        final ArrayList<Integer> order = new ArrayList<>();
        final ArrayList<Action> actions = new ArrayList<>();

        boolean hasSameCards(Shelf other) {
            if (other == null || !java.util.Objects.equals(owner, other.owner)
                    || !order.equals(other.order) || actions.size() != other.actions.size()) return false;
            for (int i = 0; i < actions.size(); i++) {
                Action a = actions.get(i), b = other.actions.get(i);
                if (a.icon != b.icon || !java.util.Objects.equals(a.title, b.title)
                        || !java.util.Objects.equals(a.hint, b.hint)
                        || (a.artwork == null) != (b.artwork == null)) return false;
            }
            return true;
        }

        void action(int icon, String title, Runnable run) {
            action(icon, title, null, null, run);
        }

        void action(int icon, String title, String hint, android.graphics.drawable.Drawable artwork, Runnable run) {
            actions.add(new Action(icon, title, hint, artwork, run));
            // Positive and zero keys are adapter positions. Negative keys are local actions.
            order.add(-actions.size());
        }
    }

    private final Activity activity;
    private final AppAdapter apps;
    private final HomeShell.Actions actions;

    HomeContextRow(Activity activity, AppAdapter apps, HomeShell.Actions actions) {
        this.activity = activity;
        this.apps = apps;
        this.actions = actions;
    }

    Shelf build(HomeNavBar dock, View tab, boolean ta) {
        Shelf shelf = new Shelf();
        int pinned = dock.pinnedIndexOf(tab);
        shelf.owner = pinned >= 0 ? apps.packageAt(pinned)
                : tab == dock.wifiBtn() ? "wifi" : tab == dock.inputsBtn() ? "inputs"
                : tab == dock.btBtn() ? "audio" : "recent";
        if (pinned >= 0 && pinned < apps.appCount()) {
            String pkg = apps.packageAt(pinned);
            long last = history().getLong(pkg, 0);
            shelf.heading = last == 0 ? (ta ? "செயலி விருப்பங்கள்" : "App options")
                    : activity.getString(R.string.last_opened, LastOpened.describe(activity, last));
            shelf.order.add(pinned);
            shelf.action(R.drawable.ic_menu_info, activity.getString(R.string.library_app_info),
                    () -> actions.onAppInfo(pkg));
        } else if (tab == dock.wifiBtn()) {
            HomeShell.NetworkState state = actions.networkState();
            shelf.heading = state != null && !TextUtils.isEmpty(state.label) ? state.label : "Wi-Fi";
            shelf.action(R.drawable.ic_tile_network, ta ? "பிணைய அமைப்புகள்" : "Network settings", actions::onNetwork);
        } else if (tab == dock.inputsBtn()) {
            shelf.heading = ta ? "உள்ளீடுகள்" : "Inputs";
            for (HomeInputsPane.InputEntry entry : actions.listInputs()) {
                shelf.action(entry.iconRes, entry.label,
                        HomeInputsPane.buildHint(entry, ta), entry.artwork, entry.action);
            }
            if (shelf.actions.isEmpty()) {
                shelf.action(R.drawable.ic_inputs_nav, ta ? "உள்ளீடுகள்" : "Inputs", null, null, actions::onInputs);
            }
        } else if (tab == dock.btBtn()) {
            shelf.heading = ta ? "ஒலி மற்றும் இணைப்புகள்" : "Sound and connections";
            shelf.action(R.drawable.ic_tile_audio, activity.getString(R.string.audio_output), actions::onAudioOutput);
            shelf.action(R.drawable.ic_menu_bluetooth, ta ? "புளூடூத்" : "Bluetooth",
                    () -> actions.onSystemAction(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS));
        } else {
            shelf.heading = ta ? "சமீபத்தில் திறந்தவை" : "Recently opened";
            shelf.action(R.drawable.ic_recent_nav,
                    ta ? "சமீபத்தில் திறந்த செயலிகள் இல்லை" : "No apps opened yet",
                    ta ? "திறக்கும் செயலிகள் இங்கே காட்டப்படும்" : "Apps you open will appear here",
                    null, () -> {});
        }
        return shelf;
    }

    ArrayList<Integer> order(boolean recentOnly) {
        SharedPreferences history = history();
        ArrayList<Integer> recent = new ArrayList<>();
        for (int i = 0; i < apps.appCount(); i++) {
            String pkg = apps.packageAt(i);
            if (pkg != null && history.getLong(pkg, 0) > 0) recent.add(i);
        }
        recent.sort((a,b) -> Long.compare(history.getLong(apps.packageAt(b), 0),
                history.getLong(apps.packageAt(a), 0)));
        if (recentOnly) return recent;
        while (recent.size() > 2) recent.remove(recent.size() - 1);
        for (int i = HomeTheme.DOCK_PINNED_COUNT; i < apps.appCount() && recent.size() < 5; i++)
            if (!recent.contains(i)) recent.add(i);
        if (recent.isEmpty()) for (int i = 0; i < apps.appCount(); i++) recent.add(i);
        return recent;
    }

    private SharedPreferences history() {
        Profiles.Profile profile = Profiles.active(activity);
        return activity.getSharedPreferences("recent_" + (profile == null ? "" : profile.id), Context.MODE_PRIVATE);
    }
}
