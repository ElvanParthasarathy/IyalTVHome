package com.iyal.tv.launcher;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.text.TextUtils;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;

/** One bounded, on-demand shelf. No polling, artwork downloads or background playback. */
final class HomeContextRow extends LinearLayout {
    private final Activity activity;
    private final HomeTheme theme;
    private final AppAdapter apps;
    private final HomeShell.Actions actions;
    private final TextView heading;
    private final LinearLayout row;
    private final int width, height;
    private View owner;

    HomeContextRow(Activity activity, HomeTheme theme, AppAdapter apps, HomeShell.Actions actions) {
        super(activity);
        this.activity = activity;
        this.theme = theme;
        this.apps = apps;
        this.actions = actions;
        setOrientation(VERTICAL);
        setClipChildren(false);
        setClipToPadding(false);
        int pad = theme.dp(HomeTheme.SIDE_PAD_DP);
        setPadding(pad, 0, pad, 0);
        width = (getResources().getDisplayMetrics().widthPixels - 2 * pad - theme.dp(4 * 10)) / 5;
        height = Math.round(width * 9f / 16);
        heading = new TextView(activity);
        heading.setTypeface(theme.fontMedium);
        heading.setTextSize(15);
        heading.setTextColor(HomeTheme.GRAY_50);
        heading.setSingleLine(true);
        heading.setEllipsize(TextUtils.TruncateAt.END);
        addView(heading, LayoutParams.MATCH_PARENT, theme.dp(36));
        row = new LinearLayout(activity);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        addView(row, LayoutParams.MATCH_PARENT, height);
        setVisibility(GONE);
    }

    void hide() {
        animate().cancel();
        setVisibility(GONE);
        owner = null;
        row.removeAllViews();
    }

    boolean enter() {
        return row.getChildCount() > 0 && row.getChildAt(0).requestFocus();
    }

    void show(HomeNavBar dock, View tab, boolean ta) {
        if (owner == tab && hasFocus()) return;
        owner = tab;
        row.removeAllViews();
        int pinned = dock.pinnedIndexOf(tab);
        if (pinned >= 0 && pinned < apps.appCount()) {
            String pkg = apps.packageAt(pinned);
            long last = history().getLong(pkg, 0);
            heading.setText(last == 0 ? (ta ? "செயலி விருப்பங்கள்" : "App options")
                    : activity.getString(R.string.last_opened, LastOpened.describe(activity, last)));
            banner(pinned);
            addPlayback(pkg, pinned, ta);
            action(R.drawable.ic_menu_info, activity.getString(R.string.library_app_info),
                    () -> actions.onAppInfo(pkg));
        } else if (tab == dock.wifiBtn()) {
            HomeShell.NetworkState state = actions.networkState();
            heading.setText(state != null && !TextUtils.isEmpty(state.label) ? state.label : "Wi-Fi");
            action(R.drawable.ic_tile_network, ta ? "பிணைய அமைப்புகள்" : "Network settings", actions::onNetwork);
        } else if (tab == dock.btBtn()) {
            heading.setText(ta ? "ஒலி மற்றும் இணைப்புகள்" : "Sound and connections");
            action(R.drawable.ic_tile_audio, activity.getString(R.string.audio_output), actions::onAudioOutput);
            action(R.drawable.ic_menu_bluetooth, ta ? "புளூடூத்" : "Bluetooth",
                    () -> actions.onSystemAction(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS));
        } else {
            boolean recent = tab == dock.recentBtn();
            SharedPreferences history = history();
            ArrayList<Integer> indices = new ArrayList<>();
            for (int i = 0; i < apps.appCount(); i++) {
                String pkg = apps.packageAt(i);
                if (pkg != null && history.getLong(pkg, 0) > 0) indices.add(i);
            }
            indices.sort((a,b) -> Long.compare(history.getLong(apps.packageAt(b), 0),
                    history.getLong(apps.packageAt(a), 0)));
            if (recent) {
                heading.setText(indices.isEmpty() ? (ta ? "சமீபத்தில் திறந்த செயலிகள் இல்லை" : "No apps opened yet")
                        : activity.getString(R.string.last_opened,
                            LastOpened.describe(activity, history.getLong(apps.packageAt(indices.get(0)), 0))));
            } else {
                // The dock already contains favourites. Fill the free slots with
                // other visible apps instead of showing a second copy of the dock.
                heading.setText(indices.isEmpty() ? (ta ? "உங்கள் செயலிகள்" : "Your apps")
                        : (ta ? "சமீபத்தியவை மற்றும் பிற செயலிகள்" : "Recent and other apps"));
                while (indices.size() > 2) indices.remove(indices.size() - 1);
                for (int i = HomeTheme.DOCK_PINNED_COUNT; i < apps.appCount() && indices.size() < 5; i++)
                    if (!indices.contains(i)) indices.add(i);
            }
            for (int i = 0; i < Math.min(5, indices.size()); i++) banner(indices.get(i));
            if (!recent && indices.isEmpty()) heading.setText(ta ? "செயலிகள்" : "Apps");
            if (indices.isEmpty()) action(R.drawable.ic_tile_apps, ta ? "எனது செயலிகள்" : "My Apps",
                    () -> dock.moreAppsBtn().performClick());
        }
        animate().cancel();
        setVisibility(VISIBLE);
        setAlpha(0f);
        animate().alpha(1f).setDuration(200).setInterpolator(HomeTheme.EASE).start();
    }

    private SharedPreferences history() {
        Profiles.Profile profile = Profiles.active(activity);
        return activity.getSharedPreferences("recent_" + (profile == null ? "" : profile.id), Context.MODE_PRIVATE);
    }

    private void banner(int index) {
        View tile = HomeAppGrid.makeBannerCard(activity, theme, apps, index, false, false,
                1.11f, (i,v,g) -> {}, apps::launchAt, i -> {});
        tile.setLongClickable(false);
        tile.setContentDescription(apps.labelAt(index));
        addTile(tile);
    }

    private void action(int icon, String title, Runnable run) {
        addTile(HomeSettingsPane.makeTile(activity, theme, icon, title, null, true, run, null));
    }

    private void addTile(View v) {
        v.setId(View.generateViewId());
        v.setNextFocusUpId(owner.getId());
        v.setNextFocusDownId(v.getId());
        v.setNextFocusRightId(v.getId());
        int n = row.getChildCount();
        View previous = n == 0 ? null : row.getChildAt(n - 1);
        v.setNextFocusLeftId(previous == null ? v.getId() : previous.getId());
        if (previous != null) previous.setNextFocusRightId(v.getId());
        LayoutParams lp = new LayoutParams(width, height);
        if (n > 0) lp.setMarginStart(theme.dp(10));
        row.addView(v, lp);
    }

    private void addPlayback(String pkg, int index, boolean ta) {
        if (pkg == null || !TvNotificationService.isConnected()) return;
        try {
            MediaSessionManager manager = activity.getSystemService(MediaSessionManager.class);
            if (manager == null) return;
            for (MediaController session : manager.getActiveSessions(
                    new ComponentName(activity, TvNotificationService.class))) {
                if (!pkg.equals(session.getPackageName())) continue;
                PlaybackState state = session.getPlaybackState();
                if (state == null || (state.getState() != PlaybackState.STATE_PLAYING
                        && state.getState() != PlaybackState.STATE_PAUSED)) continue;
                MediaMetadata metadata = session.getMetadata();
                CharSequence title = metadata == null ? null : metadata.getText(MediaMetadata.METADATA_KEY_TITLE);
                boolean playing = state.getState() == PlaybackState.STATE_PLAYING;
                String label = playing ? (ta ? "இப்போது இயங்குகிறது" : "Now playing")
                        : (ta ? "இடைநிறுத்தப்பட்டது" : "Paused");
                heading.setText(TextUtils.isEmpty(title) ? label : label + " · " + title);
                PendingIntent player = session.getSessionActivity();
                if (player != null && pkg.equals(player.getCreatorPackage())) {
                    action(R.drawable.ic_menu_open, ta ? "பிளேயருக்குத் திரும்பு" : "Return to player", () -> {
                        try { player.send(); }
                        catch (PendingIntent.CanceledException e) { apps.launchAt(index); }
                    });
                }
                return;
            }
        } catch (RuntimeException unavailable) {
            // Permission can disappear while a session is being read. The local actions still work.
        }
    }
}
