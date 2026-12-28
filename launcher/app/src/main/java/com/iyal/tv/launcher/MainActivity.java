package com.iyal.tv.launcher;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.ResolveInfo;
import android.content.pm.ChangedPackages;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.Uri;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.SoundEffectConstants;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.animation.AnimationUtils;
import android.view.animation.LayoutAnimationController;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.TextClock;
import android.widget.PopupWindow;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.FloatPropertyCompat;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;
import androidx.recyclerview.widget.DefaultItemAnimator;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.io.File;
import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * tvOS style home: black, a pinned dock row, an app grid, and one glass highlight that springs between tiles.
 */
public class MainActivity extends Activity {

    /** Sent by QuickSettingsActivity: open Launcher settings from here so Home rebuilds when they close. */
    /** The system input switcher, forwarded here by InputsRequestActivity while handle_view_inputs is on. */
    static final String ACTION_VIEW_INPUTS = "com.android.tv.action.VIEW_INPUTS";
    /** A remapped button asked for the Settings panel (RemapService). */
    static final String ACTION_OPEN_SETTINGS = "com.iyal.tv.launcher.OPEN_SETTINGS";
    /** Tiles per row and dock slots (res/values/config.xml, columns). Set in onCreate. */
    static int COLUMNS = 4;
    private static final long MINUTE_MS = 60_000L;
    private String liveTvPkg;
    private long settingsRevision;
    private long lastHomePressTime = 0;
    private long idleClockMs;
    private final Runnable showIdleClock = () -> startActivity(new Intent(this, ClockActivity.class));
    private String liveTvAction;
    private String liveTvInputId;
    private String inputAction;
    private String inputUriScheme;
    private String sourcePanelService;
    private String sourcePanelAction;
    private String sourcePanelExtra;
    private boolean coocaaSources;
    private AppAdapter adapter;
    private FrameLayout root;
    private boolean animations;
    private boolean advancedEffects;
    private String vpnApp;
    private float density;
    private boolean moduleCards;
    private int[] settingsKeycodes = new int[0];
    private boolean settingsKeyPanel;
    private boolean reducedMotion;
    private boolean bootToLiveTv;
    private Set<String> hiddenApps = Collections.emptySet();
    private List<Cards.Card> cards = Collections.emptyList();
    private boolean settingsRecreationPending;
    private Dialog cardPrompt;
    private boolean promptsPaused;
    private boolean stopped;
    private boolean started;
    private final TileRefresh tileRefresh = new TileRefresh();
    private int packageSequence;
    private PopupWindow openPopup;
    private List<String> dockApps;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ConnectivityManager.NetworkCallback networkCallback = new ConnectivityManager.NetworkCallback() {
        @Override public void onAvailable(@NonNull Network network) { handler.post(() -> { if (homeShell != null) homeShell.refreshStatus(); }); }
        @Override public void onLost(@NonNull Network network) { handler.post(() -> { if (homeShell != null) homeShell.refreshStatus(); }); }
    };
    private final TvInputManager.TvInputCallback inputCallback = new TvInputManager.TvInputCallback() {
        @Override public void onInputAdded(String inputId) { if (homeShell != null) homeShell.refreshStatus(); }
        @Override public void onInputRemoved(String inputId) { if (homeShell != null) homeShell.refreshStatus(); }
    };
    private final ConnectivityManager.NetworkCallback vpnCallback = new ConnectivityManager.NetworkCallback() {
        @Override public void onAvailable(@NonNull Network network) { handler.post(() -> { if (homeShell != null) homeShell.refreshStatus(); }); }
        @Override public void onLost(@NonNull Network network) { handler.post(() -> { if (homeShell != null) homeShell.refreshStatus(); }); }
    };
    private final IntentFilter packageFilter = new IntentFilter();
    private final BroadcastReceiver packageReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            // Updates send REMOVED followed by ADDED; keep the tile until the new APK is ready.
            if (Intent.ACTION_PACKAGE_REMOVED.equals(intent.getAction())
                    && intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return;
            // In the background this only marks the tiles stale; onResume rebuilds them once.
            if (!tileRefresh.onPackagesChanged()) return;
            reloadApps(false);
        }
    };
    // Right after boot the clock is often wrong until network time arrives; don't wait a minute to catch up.

    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleHelper.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        density = getResources().getDisplayMetrics().density;
        // config.xml, overlaid by config.json from a pushed theme (see Config and tools/theme.sh).
        Config cfg = Config.load(this);
        // restore_key_services: after a force stop, put back the remote's accessibility helpers that Android took
        // off the list (needs WRITE_SECURE_SETTINGS, granted by build-and-install with RESTORE_KEY_SERVICES=1).
        if (cfg.restoreKeyServices) ServiceRepair.restore(this);
        settingsRevision = settingsRevision();
        applyViewInputsHandler(cfg.handleViewInputs);
        settingsKeycodes = cfg.settingsKeycodes;
        settingsKeyPanel = cfg.settingsKeyPanel;
        COLUMNS = cfg.columns;
        animations = cfg.animations;
        advancedEffects = cfg.animations && cfg.advancedEffects;
        reducedMotion = cfg.reducedMotion;
        liveTvPkg = cfg.liveTvPackage;
        idleClockMs = cfg.homeIdleClockMinutes * MINUTE_MS;
        bootToLiveTv = cfg.bootToLiveTv;
        liveTvAction = cfg.liveTvAction;
        liveTvInputId = cfg.liveTvInputId;
        inputAction = cfg.inputAction;
        inputUriScheme = cfg.inputUriScheme;
        sourcePanelService = cfg.sourcePanelService;
        sourcePanelAction = cfg.sourcePanelAction;
        sourcePanelExtra = cfg.sourcePanelExtra;
        coocaaSources = cfg.coocaaSources;

        Motion.init(this);
        audioOutput = new AudioOutput(this, this::onAudioChanged);
        audioOutput.open();
        root = findViewById(R.id.root);
        appliedLang = LocaleHelper.getLanguage(this);
        root.setBackgroundColor(cfg.backgroundColor);
        getWindow().setBackgroundDrawable(overlayMode() && !settingsHostMode()
                ? new ColorDrawable(Color.TRANSPARENT) : new ColorDrawable(HomeTheme.BG_BASE));
        vpnApp = cfg.vpnApp;
        moduleCards = cfg.moduleCards;
        hiddenApps = new HashSet<>(cfg.hiddenApps);
        adapter = new AppAdapter(this, cfg, false);
        dockApps = cfg.dockApps;
        Profiles.Profile loadedFor = Profiles.active(this);
        loadedProfileId = loadedFor == null ? null : loadedFor.id;
        Order savedOrder = Order.load(Order.file(this));
        adapter.setSavedOrder(Order.ranks(savedOrder, dockApps), Order.docked(savedOrder, dockApps));
        adapter.setProfileHidden(Profiles.hidden(this, loadedProfileId));
        packageFilter.addAction(Intent.ACTION_PACKAGE_ADDED);
        packageFilter.addAction(Intent.ACTION_PACKAGE_REMOVED);
        packageFilter.addAction(Intent.ACTION_PACKAGE_CHANGED);
        packageFilter.addDataScheme("package");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(packageReceiver, packageFilter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(packageReceiver, packageFilter);
        }
        ConnectivityManager cm = getApplicationContext().getSystemService(ConnectivityManager.class);
        TvInputManager tim = (TvInputManager) getSystemService(TV_INPUT_SERVICE);
        if (tim != null) tim.registerCallback(inputCallback, handler);
        if (cm != null) {
            cm.registerDefaultNetworkCallback(networkCallback);
            cm.registerNetworkCallback(new NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
                    .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                    .build(), vpnCallback);
        }
        if (!overlayMode()) {
            homeShell = new HomeShell(this, adapter, new HomeShell.Actions() {
                @Override public void onSwitchProfile(Profiles.Profile profile) {
                    profileChosen = true;
                    boolean switching = loadedProfileId != null && !loadedProfileId.equals(profile.id);
                    if (switching) {
                        showProfileWelcome(profile);
                    } else {
                        Profiles.setActive(MainActivity.this, profile.id);
                        Profiles.markChosen(MainActivity.this);
                        applyProfile();
                        if (homeShell != null) homeShell.focusDefault();
                    }
                }
                @Override public void onEditProfile(Profiles.Profile profile) { openEditLocalProfile(profile); }
                @Override public void onAddAccount() { openAddLocalProfile(); }
                @Override public void onManageAccounts() {
                    panelOpener = getCurrentFocus();
                    panelOpenerSettingsIndex = -1;
                    panelOpenerManageBtn = true;
                    openSettingsSubpage(HomeShell.SUB_PROFILES);
                }
                @Override public void onNetwork() {
                    panelOpener = getCurrentFocus();
                    panelOpenerSettingsIndex = homeShell != null ? homeShell.settingsFocusedIndex() : -1;
                    panelOpenerManageBtn = false;
                    if (requestWifiNamePermission()) openNetworkPill();
                }
                @Override public HomeShell.NetworkState networkState() { return readHomeNetworkState(); }
                @Override public void onAudioOutput() {
                    panelOpener = getCurrentFocus();
                    panelOpenerSettingsIndex = homeShell != null ? homeShell.settingsFocusedIndex() : -1;
                    panelOpenerManageBtn = false;
                    openSettingsSubpage(HomeShell.SUB_AUDIO);
                }
                @Override public boolean hasInputs() { return hasTvInputs(); }
                @Override public void onInputs() { panelOpener = getCurrentFocus(); panelOpenerSettingsIndex = -1; panelOpenerManageBtn = false; showInputs(); }
                @Override public List<HomeInputsPane.InputEntry> listInputs() { return buildHomeInputEntries(); }
                @Override public void onGetMoreApps() { openPlayStore(); }
                @Override public void onSettingsSubpage(int page) {
                    panelOpener = getCurrentFocus();
                    panelOpenerSettingsIndex = homeShell != null ? homeShell.settingsFocusedIndex() : -1;
                    panelOpenerManageBtn = false;
                    openSettingsSubpage(page);
                }
                @Override public void onSystemAction(String settingsAction) {
                    panelOpener = getCurrentFocus();
                    openSliding(Settings.ACTION_BLUETOOTH_SETTINGS.equals(settingsAction)
                            ? pairingIntent() : systemIntent(settingsAction));
                }
                @Override public void onSaveOrder() {
                    List<String> keys = adapter.movableKeys();
                    int docked = Math.min(6, keys.size());
                    Order order = new Order(Order.dockKey(dockApps), keys, docked);
                    if (Order.save(Order.file(MainActivity.this), order)) {
                        adapter.setSavedOrder(Order.ranks(order, dockApps), Order.docked(order, dockApps));
                    }
                }
                @Override public void onAppInfo(String pkg) {
                    try {
                        startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:" + pkg)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    } catch (Exception ignored) {}
                }
                @Override public void onUninstallApp(String pkg) {
                    try {
                        startActivity(new Intent(Intent.ACTION_DELETE,
                                Uri.parse("package:" + pkg)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    } catch (Exception ignored) {}
                }
            });
            for (int i = 0; i < root.getChildCount(); i++) {
                View child = root.getChildAt(i);
                child.setVisibility(View.GONE);
                if (child instanceof ViewGroup) {
                    ((ViewGroup) child).setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
                }
            }
            root.addView(homeShell.view(), new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            homeShell.setMotionEnabled(animations && !reducedMotion);
            if (shouldShowProfileGateAtLaunch()) {
                // Hide Home completely until a profile is chosen/created so Home never flashes at boot.
                homeShell.view().setVisibility(View.INVISIBLE);
            } else {
                homeShell.refreshApps();
                root.post(() -> {
                    if (homeShell != null) homeShell.focusDefault();
                });
            }
        }
        // Not after recreate(): the launch intent survives it and would open the settings again.
        if (!settingsHostMode() && savedInstanceState == null && !openInputsIfAsked(getIntent())) openSettingsIfAsked(getIntent());
        if (!overlayMode()) {
            // Run synchronously in onCreate so the very first frame lands directly on ProfilePicker.
            startProfileFlow();
        } else if (!settingsHostMode()) hideHomeForOverlay();   // nothing of Home is shown, only the panel
    }

    /**
     * handle_view_inputs: switch InputsRequestActivity, the VIEW_INPUTS handler, on or off. It is disabled in the
     * manifest, so a TV with its own input picker never sees it; only the sets that need it turn it on. Written
     * only when the state differs, so an ordinary start does not touch the package manager.
     */
    private void applyViewInputsHandler(boolean on) {
        ComponentName handler = new ComponentName(this, InputsRequestActivity.class);
        PackageManager pm = getPackageManager();
        int want = on ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DEFAULT;
        if (pm.getComponentEnabledSetting(handler) != want) {
            pm.setComponentEnabledSetting(handler, want, PackageManager.DONT_KILL_APP);
        }
    }

    /**
     * VIEW_INPUTS, forwarded by InputsRequestActivity while handle_view_inputs is on: open the Inputs menu once
     * the pill is on screen. The intent is replaced so a later recreate() does not
     * open it again. Nothing to do when the TV has no inputs to list (the pill is hidden then).
     * top_menu hides the pill, so the list hangs under the gear there, as in showInputs().
     */
    private boolean openSettingsIfAsked(Intent intent) {
        if (intent == null || !ACTION_OPEN_SETTINGS.equals(intent.getAction())) return false;
        setIntent(new Intent(Intent.ACTION_MAIN));
        panelOpener = null;
        root.post(() -> {
            if (!isFinishing() && !isDestroyed() && openPopup == null) showSettingsPanel(0);
        });
        return true;
    }

    private boolean openInputsIfAsked(Intent intent) {
        if (intent == null || !ACTION_VIEW_INPUTS.equals(intent.getAction())) return false;
        setIntent(new Intent(Intent.ACTION_MAIN));
        if (!hasTvInputs()) return true;
        root.post(() -> {
            if (!isFinishing() && !isDestroyed()) showInputs();
        });
        return true;
    }

    /**
     * Home pressed while Home is already in front: singleTask delivers it here, then onResume runs.
     * Back to the top with the first dock tile focused, like the stock launcher. Back from an app
     * never comes this way, so returning to the app you left from is unchanged (#118).
     */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (openInputsIfAsked(intent)) return;
        if (openSettingsIfAsked(intent)) return;
        if (intent != null && intent.hasCategory(Intent.CATEGORY_HOME)) { reopenSettingsRow = -1; reopenAudioPage = false; reopenRemapPage = false; reopenSpecialSub = -1; reopenSpecialRow = -1; reopenLeft = false; panelOpener = null; returnProfileId = null; returnProfileRow = -1; returnProfileEdit = false; }   // Home: no panel
        if (intent == null || !intent.hasCategory(Intent.CATEGORY_HOME)) return;
        pendingNetworkOpen = false;
        clearPendingPickerCleanup();
        if (openPopup instanceof SidePopup) ((SidePopup) openPopup).keepWhenLeaving = false;
        closePopup(openPopup);
        if (profilePicker != null && Profiles.hasProfiles(this) && !Profiles.needsNameSetup(this)) {
            profilePicker.animate().cancel();
            ViewGroup parent = (ViewGroup) profilePicker.getParent();
            if (parent != null) parent.removeView(profilePicker);
            profilePicker = null;
            profileChosen = true;
            Profiles.markChosen(this);
            root.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        }
        if (!overlayMode() && homeShell != null && Profiles.hasProfiles(this) && !Profiles.needsNameSetup(this)) {
            boolean wasHidden = homeShell.view().getVisibility() != View.VISIBLE || homeShell.view().getAlpha() < 0.99f;
            homeShell.view().setVisibility(View.VISIBLE);
            homeShell.view().setAlpha(1f);
            if (loadedProfileId == null) {
                Profiles.Profile active = Profiles.active(this);
                if (active != null) {
                    rebuildForProfile(active);
                } else {
                    homeShell.refreshApps();
                }
            } else if (wasHidden) {
                homeShell.refreshApps();
            }
            homeShell.focusDefault();
            return;
        }
        if (homeShell != null) {
            homeShell.focusDefault();
            return;
        }
        if (stopped) tileRefresh.onHomeAgain();
    }

    @Override protected void onStart() { super.onStart(); stopped = false; started = true; tileRefresh.onStart(); }

    @Override protected void onResume() {
        super.onResume();
        homeResumed = true;
        if (!overlayMode()) homeInFront = true;
        if (overlayMode() && !settingsHostMode()) hideHomeForOverlay();
        if (Config.settingsChanged(settingsRevision, settingsRevision())) { recreate(); return; }
        restartIdleClock();
        promptsPaused = false;
        if (!overlayMode() && appliedLang != null && !appliedLang.equals(LocaleHelper.getLanguage(this))) {
            applyLanguage(LocaleHelper.getLanguage(this));
        }
        if (homeShell != null) {
            if (!overlayMode() && profilePicker == null && homeShell.view().getVisibility() != View.VISIBLE
                    && Profiles.hasProfiles(this) && !Profiles.needsNameSetup(this)) {
                homeShell.view().setVisibility(View.VISIBLE);
                homeShell.view().setAlpha(1f);
                if (loadedProfileId == null && Profiles.active(this) != null) {
                    rebuildForProfile(Profiles.active(this));
                } else {
                    homeShell.refreshApps();
                }
                homeShell.focusDefault();
            } else {
                homeShell.refreshProfile();
                homeShell.refreshStatus();
            }
        }
        switch (tileRefresh.onResume(packagesChangedSinceRebuild())) {
            case REBUILD: reloadApps(true); break;
            case REFOCUS: reloadApps(true, false, false); break;
            default: break;
        }
        if (!overlayMode() && openLiveTvAfterBoot()) return;
        if (openPopup instanceof SidePopup) {
            SidePopup sp = (SidePopup) openPopup;
            if (sp.keepWhenLeaving) {
                sp.keepWhenLeaving = false;
                if (sp.panel instanceof LauncherSettingsPanel) {
                    ((LauncherSettingsPanel) sp.panel).setExternalDrawerOpen(false);
                }
            }
        }
        reopenPanelIfDue();
        root.removeCallbacks(repairRemap);
        root.postDelayed(repairRemap, 5000);
    }

    private long settingsRevision() {
        return getSharedPreferences(Config.SETTINGS_NAME, MODE_PRIVATE).getLong(Config.SETTINGS_REVISION_KEY, 0);
    }

    /** Rebuilds the tiles (and the module cards), then puts focus back where it was. */
    private void reloadApps(boolean animate) {
        reloadApps(animate, true);
    }

    /** @param rebuild false keeps the tiles as they are and only puts focus back (TileRefresh.Action.REFOCUS). */
    private void reloadApps(boolean animate, boolean rebuild) {
        reloadApps(animate, rebuild, true);
    }

    /**
     * @param entrance false puts focus back as an animated reload would, without replaying the tiles' entrance:
     *                 on a return to the same tiles it would only mark a change that didn't happen.
     */
    private void reloadApps(boolean animate, boolean rebuild, boolean entrance) {
        if (rebuild) reloadTiles();
        showCardPrompt();
    }

    private boolean packagesChangedSinceRebuild() {
        ChangedPackages changed = getPackageManager().getChangedPackages(packageSequence);
        return changed != null && !changed.getPackageNames().isEmpty();
    }

    private int currentPackageSequence(int since) {
        ChangedPackages changed = getPackageManager().getChangedPackages(since);
        return changed != null ? changed.getSequenceNumber() : since;
    }

    /**
     * Rebuilds the tiles; the module cards the owner chose to show stand in for their app's tile.
     * Every step into the card code runs under CardFeature: if it fails, the tiles are the ordinary
     * ones and cards stay off for this process.
     */
    private void reloadTiles() {
        final List<Cards.Card> none = Collections.emptyList();
        final List<ResolveInfo> leanback = getPackageManager().queryIntentActivities(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER), 0);
        cards = moduleCards ? CardFeature.run(() -> Cards.discover(this, hiddenApps,
                () -> Cards.load(Cards.storeFile(this)), leanback), none) : none;
        adapter.reload(cards.isEmpty() ? none : CardFeature.run(() -> Cards.shown(cards), none), leanback);
        if (homeShell != null) {
            homeShell.clearCache();
            homeShell.setMotionEnabled(animations && !reducedMotion);
            homeShell.refreshApps();
        }
        packageSequence = currentPackageSequence(packageSequence);
    }

    @Override public void onUserInteraction() { super.onUserInteraction(); restartIdleClock(); }
    private void restartIdleClock() { root.removeCallbacks(showIdleClock); if (idleClockMs > 0) root.postDelayed(showIdleClock, idleClockMs); }

    @Override protected void onPause() {
        super.onPause();
        RemapService.setCapture(null);
        homeResumed = false;
        if (!overlayMode()) homeInFront = false;
        if (reopenSettingsRow >= 0) reopenLeft = true;
        root.removeCallbacks(showIdleClock);
        if (cardPrompt != null) cardPrompt.dismiss();
        if (!settingsHostMode() && !(openPopup instanceof SidePopup && ((SidePopup) openPopup).keepWhenLeaving)) {
            closePopup(openPopup);
        }
    }

    @Override protected void onStop() {
        super.onStop();
        started = false;
        stopped = true;
        tileRefresh.onStop();
        if (overlayMode() && !settingsHostMode() && reopenSettingsRow < 0 && !isFinishing()) finish();
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        boolean due = level >= TRIM_MEMORY_BACKGROUND || level == TRIM_MEMORY_RUNNING_LOW || level == TRIM_MEMORY_RUNNING_CRITICAL;
        if (!due || started) return;
        if (homeShell != null) homeShell.releaseBackgroundArtwork();
        HomeTheme.clearBevelCache();
        ProfileAvatar.clearCache();
        Profiles.clearAvatarCache();
        adapter.clear();
        tileRefresh.invalidate();
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus) root.removeCallbacks(reopenRun);
        else { reopenPanelIfDue(); showCardPrompt(); }
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        if (audioOutput != null) audioOutput.close();
        unregisterReceiver(packageReceiver);
        ConnectivityManager cm = getApplicationContext().getSystemService(ConnectivityManager.class);
        TvInputManager tim = (TvInputManager) getSystemService(TV_INPUT_SERVICE);
        if (tim != null) tim.unregisterCallback(inputCallback);
        if (cm != null) { cm.unregisterNetworkCallback(networkCallback); cm.unregisterNetworkCallback(vpnCallback); }
    }

    private boolean handleSettingsKey(KeyEvent event) {
        for (int code : settingsKeycodes) {
            if (event.getKeyCode() != code) continue;
            if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
                open(systemIntent(Settings.ACTION_SETTINGS));
            }
            return true;
        }
        return false;
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (profilePicker != null) {
            if (event.getKeyCode() == KeyEvent.KEYCODE_BACK || event.getKeyCode() == KeyEvent.KEYCODE_ESCAPE) {
                if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) profilePicker.onBack();
                return true;
            }
            return super.dispatchKeyEvent(event);
        }
        if (homeShell != null && openPopup == null && cardPrompt == null && homeShell.handleKey(event)) return true;
        if (handleSettingsKey(event)) return true;
        return super.dispatchKeyEvent(event);
    }

    @Override public void onBackPressed() { }

    private HomeShell.NetworkState readHomeNetworkState() {
        boolean online = false, wifi = false, ethernet = false;
        String label = getString(R.string.wifi);
        try {
            ConnectivityManager cm = getApplicationContext().getSystemService(ConnectivityManager.class);
            for (Network net : cm != null ? cm.getAllNetworks() : new Network[0]) {
                NetworkCapabilities caps = cm.getNetworkCapabilities(net);
                if (caps == null) continue;
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue;
                if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue;
                online = true;
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) ethernet = true;
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) wifi = true;
            }
            if (!online) {
                label = getString(R.string.offline);
            } else if (ethernet) {
                label = getString(R.string.ethernet);
            } else if (wifi) {
                WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                WifiInfo info = wm != null ? wm.getConnectionInfo() : null;
                String ssid = info != null ? info.getSSID() : null;
                if (ssid != null) {
                    ssid = ssid.replace("\"", "").trim();
                    if (!ssid.isEmpty() && !ssid.contains("unknown") && !ssid.equals("0x")) label = ssid;
                }
            }
        } catch (Exception ignored) {
        }
        return new HomeShell.NetworkState(online, ethernet, wifi, label);
    }

    /** Shows the Wi-Fi network name on the button when we can read it, otherwise the connection type. */

    private void openNetworkPill() {
        Intent i = vpnApp.isEmpty() ? null : getPackageManager().getLeanbackLaunchIntentForPackage(vpnApp);
        if (i == null && !vpnApp.isEmpty()) i = getPackageManager().getLaunchIntentForPackage(vpnApp);
        // The network screen (or the VPN app) the same way as Settings: in our own task, with the dim and fade. As a new
        // task it left Home stopped behind it and the Mi TV Stick (Android 9) showed a black screen.
        if (i != null) open(i);
        else openSliding(systemIntent(Settings.ACTION_WIFI_SETTINGS));
    }


    /** Every settings entry shares the standard intent and the vendor fallback (SystemSettings). */
    private Intent systemIntent(String standardAction) {
        return SystemSettings.intent(this, standardAction);
    }

    private boolean hasTvInputs() {
        if (liveTvIntent() != null || !sourcePanelService.isEmpty()
                || (coocaaSources && !CoocaaSources.list(this).isEmpty())) return true;
        TvInputManager tim = (TvInputManager) getSystemService(TV_INPUT_SERVICE);
        if (tim != null) {
            for (TvInputInfo info : tim.getTvInputList()) {
                if (info.isPassthroughInput() && !info.isHidden(this)) return true;
            }
        }
        return false;
    }

    /** Hides the Inputs pill when it would have nothing to list: streaming boxes have no HDMI-in, AV or tuner. */

    private boolean openLiveTvAfterBoot() {
        if (!bootToLiveTv) return false;
        int boot = Settings.Global.getInt(getContentResolver(), Settings.Global.BOOT_COUNT, -1);
        SharedPreferences prefs = getSharedPreferences("boot", MODE_PRIVATE);
        if (boot < 0 || prefs.getInt("live_tv_boot", -1) == boot) return false;
        prefs.edit().putInt("live_tv_boot", boot).apply();
        Intent i = liveTvIntent();
        if (i == null) return false;
        open(i);
        return true;
    }

    /** The Live TV app's launch intent: its leanback entry point, or the configured action if it has none. */
    private Intent liveTvIntent() {
        if (liveTvPkg.isEmpty()) return null;
        Intent i = getPackageManager().getLeanbackLaunchIntentForPackage(liveTvPkg);
        if (i != null || liveTvAction.isEmpty()) return i;
        Intent byAction = new Intent(liveTvAction).setPackage(liveTvPkg);
        return getPackageManager().resolveActivity(byAction, 0) != null ? byAction : null;
    }

    /** The TV's own source-selection panel, for TVs that have no TvInputManager (TCL Android TV 9): a
     *  service, or an activity on sets whose panel is a dialog (BYINTEK U4's QuickSourceActivity). */
    private void openSourcePanel() {
        Intent i = new Intent(sourcePanelAction);
        ComponentName c = ComponentName.unflattenFromString(sourcePanelService);
        if (c != null) i.setComponent(c);
        int eq = sourcePanelExtra.indexOf('=');
        if (eq > 0) {
            try {
                i.putExtra(sourcePanelExtra.substring(0, eq).trim(),
                        Integer.parseInt(sourcePanelExtra.substring(eq + 1).trim()));
            } catch (NumberFormatException ignored) {
            }
        }
        try {
            if (getPackageManager().resolveActivity(i, 0) != null) {
                startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return;
            }
            startService(i);
        } catch (Exception e) {
            Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
        }
    }

    private void open(Intent i) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * Opens a Settings screen from the Settings panel: it slides in from the right over the panel, which stays, and
     * Home dims a little behind it, instead of the system's zoom for a new task (no animation at all on some TVs).
     */
    private void openSlidingFromPanel(PopupWindow popup, Intent i) {
        if (popup instanceof SidePopup) {
            SidePopup sp = (SidePopup) popup;
            sp.keepWhenLeaving = true;
            if (sp.panel instanceof LauncherSettingsPanel) {
                ((LauncherSettingsPanel) sp.panel).setExternalDrawerOpen(true);
            }
        }
        openSliding(i);
    }

    private void openSliding(Intent i) {
        // In our own task, not a new one: a Settings screen that is a translucent panel only leaves the screen below it
        // showing when both are in the same task. As a new task it got a stack of its own and Android stopped Home
        // behind it, which showed as a black screen on the Mi TV Stick (Android 9). Home (singleTask) then closes it.
        try {
            startActivity(i);
            if (animations && !reducedMotion) overridePendingTransition(R.anim.settings_open_enter, R.anim.settings_open_exit);
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
        }
    }

    /** `input_sources` in config.xml: "HW5=23" maps the framework input whose id ends in /HW5 to a vendor
     *  source number; "HW8=-" leaves that input out of the Inputs menu (a port the board reports but the set
     *  does not have). Returns the number, -1 for a left-out input, or null when the input is not listed. */
    private Integer mappedSource(String inputId) {
        if (inputId == null) return null;
        String hw = inputId.substring(inputId.lastIndexOf('/') + 1);
        for (String m : getResources().getStringArray(R.array.input_sources)) {
            int eq = m.indexOf('=');
            if (eq <= 0 || !m.substring(0, eq).trim().equals(hw)) continue;
            String v = m.substring(eq + 1).trim();
            if (v.equals("-")) return -1;
            try { return Integer.parseInt(v); } catch (NumberFormatException e) { return null; }
        }
        return null;
    }

    /** Switches to a passthrough input (HDMI, AV). An input mapped in `input_sources` is opened by sending
     *  `input_action` with its source number as the int extra "input" (Xiaomi China firmware, whose tvplayer
     *  answers com.xiaomi.mitv.tvplayer.EXTSRC_PLAY and nothing else). Otherwise the standard way is
     *  ACTION_VIEW on its channel URI, which the Live TV app handles; where nothing takes that, the
     *  configured `input_action` is sent with the same URI instead (XGIMI's HDMI player only answers
     *  com.xgimi.action.hdmiPlayer). With `input_uri_scheme` set (YaOS: live-tv) the same URI goes out
     *  with that scheme and no MIME type. A player guarded by a permission this build does not declare
     *  throws SecurityException, which used to take Home down with it (YaOS before the manifest asked
     *  for ACCESS_TV_SOURCE). */
    private void openInput(String inputId) {
        Integer source = mappedSource(inputId);
        if (source != null && source >= 0 && !inputAction.isEmpty()) {
            try {
                startActivity(new Intent(inputAction).putExtra("input", source.intValue())
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return;
            } catch (ActivityNotFoundException | SecurityException e) {
                // fall through to the standard way
            }
        }
        Uri uri = TvContract.buildChannelUriForPassthroughInput(inputId);
        Intent view = (inputUriScheme.isEmpty()
                ? new Intent(Intent.ACTION_VIEW).setDataAndType(uri, "vnd.android.cursor.item/channel")
                : new Intent(Intent.ACTION_VIEW, uri.buildUpon().scheme(inputUriScheme).build()))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(view);
            return;
        } catch (ActivityNotFoundException | SecurityException e) {
            if (inputAction.isEmpty()) {
                Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
                return;
            }
        }
        open(new Intent(inputAction).setDataAndType(uri, "vnd.android.cursor.item/channel"));
    }

    /** Dropdown menu under the Inputs pill: HDMI ports (with connection state), AV and Live TV. */
    private void showInputs() {
        // A configured source panel and no Live TV row to offer next to it: the panel is the whole menu.
        // The BYINTEK U4 needs this, as its TvInputManager lists three HDMI ports and an AV input it doesn't have.
        List<CoocaaSources.Source> coocaa = coocaaSources ? CoocaaSources.list(this) : Collections.emptyList();
        if (coocaa.isEmpty() && !sourcePanelService.isEmpty() && liveTvIntent() == null) {
            openSourcePanel();
            return;
        }
        // top_menu: the pill is gone, so the list hangs under the gear, growing inward from the right.
        // Read the switch, not the pill: show_inputs_pill=false hides the pill too, and there the list
        // keeps its usual place.
        // Google TV style: a panel that slides in on the right edge, full height, with the sources listed under a title.
        View panel = getLayoutInflater().inflate(R.layout.panel_inputs, root, false);
        LinearLayout rows = panel.findViewById(R.id.rows);
        final PopupWindow popup = sidePopup(panel);

        TvInputManager tim = (TvInputManager) getSystemService(TV_INPUT_SERVICE);
        boolean sawNonHdmi = false;
        String tunerId = null;
        boolean tunerIsHw = false;
        boolean tunerIsAnalog = false;
        if (tim != null) {
            List<TvInputInfo> inputs = new ArrayList<>(tim.getTvInputList());
            // HDMI ports first in port order, then AV and the rest.
            Collections.sort(inputs, (a, b) -> {
                boolean ha = a.getType() == TvInputInfo.TYPE_HDMI, hb = b.getType() == TvInputInfo.TYPE_HDMI;
                if (ha != hb) return ha ? -1 : 1;
                return String.valueOf(a.loadLabel(this)).compareToIgnoreCase(String.valueOf(b.loadLabel(this)));
            });
            // An HDMI-CEC device (an Apple TV, a soundbar) gets an input of its own whose parent is the
            // port it sits on, so the port and the device would each get a row (Vestel MT7332: "HDMI 1"
            // and "HDMI Apple TV"). The device takes its port's row instead, and a bare port is listed
            // only when nothing on it speaks CEC.
            Set<String> inputIds = new HashSet<>();
            for (TvInputInfo info : inputs) inputIds.add(info.getId());
            Map<String, List<TvInputInfo>> cecDevices = new HashMap<>();
            for (TvInputInfo info : inputs) {
                String parent = info.getParentId();
                if (parent == null || !inputIds.contains(parent)) continue;
                if (!info.isPassthroughInput() || info.isHidden(this)) continue;
                List<TvInputInfo> onPort = cecDevices.get(parent);
                if (onPort == null) cecDevices.put(parent, onPort = new ArrayList<>());
                onPort.add(info);
            }
            // Some TVs (Sony) report every HDMI port as connected whether or not anything is plugged in,
            // so drop the HDMI status then. A TV with every port really in use loses it too.
            int hdmiPorts = 0, hdmiConnected = 0;
            for (TvInputInfo info : inputs) {
                if (!info.isPassthroughInput() || info.getType() != TvInputInfo.TYPE_HDMI) continue;
                if (info.getParentId() != null && inputIds.contains(info.getParentId())) continue;
                hdmiPorts++;
                if (tim.getInputState(info.getId()) == TvInputManager.INPUT_STATE_CONNECTED) hdmiConnected++;
            }
            boolean hdmiStateBogus = hdmiPorts > 1 && hdmiConnected == hdmiPorts;
            for (TvInputInfo info : inputs) {
                if (info.getType() == TvInputInfo.TYPE_TUNER
                        && (info.getServiceInfo().applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                        && (liveTvInputId.isEmpty() || liveTvInputId.equals(info.getId()))) {
                    // Prefer a hardware tuner: the framework names those ".../HW<n>". System apps such as
                    // AirPlay also register software inputs of type TUNER and may sort first (seen on TCL G05).
                    // Among tuners of the same kind, skip an analog input when another is present.
                    // MediaTek names them AnalogInputService and TunerInputService; alphabetical order
                    // would pick the analog one, and Live TV then opens a dead ATV source.
                    boolean hw = info.getId().matches(".*/HW\\d+$");
                    boolean analog = info.getId().toLowerCase(Locale.ROOT).contains("analog");
                    boolean better = tunerId == null
                            || (hw && !tunerIsHw)
                            || (hw == tunerIsHw && tunerIsAnalog && !analog)
                            || (hw == tunerIsHw && analog == tunerIsAnalog
                                    && info.getId().compareTo(tunerId) < 0);
                    if (better) {
                        tunerId = info.getId();
                        tunerIsHw = hw;
                        tunerIsAnalog = analog;
                    }
                }
                // Inputs hidden in the TV's Settings > Inputs stay out of the menu too.
                if (!info.isPassthroughInput() || info.isHidden(this)) continue;
                // input_sources can leave out ports the board reports but the set does not have ("HW8=-").
                if (Integer.valueOf(-1).equals(mappedSource(info.getId()))) continue;
                // A CEC device's row is added with its port, below.
                if (info.getParentId() != null && inputIds.contains(info.getParentId())) continue;
                CharSequence l = info.loadLabel(this);
                String label = l == null ? info.getId() : l.toString();
                boolean hdmi = info.getType() == TvInputInfo.TYPE_HDMI;
                if (hdmi && !label.toUpperCase(Locale.ROOT).contains("HDMI")) label = "HDMI " + label;
                CharSequence custom = info.loadCustomLabel(this);
                boolean named = custom != null && custom.length() > 0 && !custom.toString().equals(label);
                if (!hdmi && rows.getChildCount() > 0 && !sawNonHdmi) addSeparator(rows);
                if (!hdmi) sawNonHdmi = true;
                List<TvInputInfo> devices = cecDevices.get(info.getId());
                if (devices != null) {
                    // "Apple TV · HDMI 1": the device's own name (or the one given to it or to its port in
                    // Settings > Inputs), then the port. Opening the device's input also makes it the CEC
                    // active source, which wakes it.
                    for (TvInputInfo device : devices) {
                        CharSequence name = device.loadCustomLabel(this);
                        if (name == null || name.length() == 0) name = named ? custom : device.loadLabel(this);
                        String deviceLabel = name == null || name.length() == 0 ? label : name + " \u00B7 " + label;
                        final String deviceId = device.getId();
                        int state = hdmiStateBogus ? -1 : tim.getInputState(deviceId);
                        addInputRow(rows, popup, R.drawable.ic_tile_hdmi, deviceLabel, state, () -> openInput(deviceId));
                    }
                    continue;
                }
                // The name given in Settings > Inputs (e.g. "MacBook Pro") goes first, the port after it.
                if (named) label = custom + " \u00B7 " + label;
                final String id = info.getId();
                boolean arc = id.toLowerCase(Locale.ROOT).contains("arc")
                        || label.toUpperCase(Locale.ROOT).contains("ARC");
                // Analog AV jacks have no hotplug detection, and some TVs report them as always connected
                // (TCL Smart TV Pro G03 says "Connected" with nothing plugged in), so AV rows show no state.
                int state = !hdmi || hdmiStateBogus ? -1 : tim.getInputState(id);
                addInputRow(rows, popup,
                        hdmi ? R.drawable.ic_tile_hdmi : arc ? R.drawable.ic_tile_arc : R.drawable.ic_av,
                        label, state, () -> openInput(id));
            }
        }
        // Coocaa OS registers nothing with TvInputManager; com.skyworth.tv lists its sources instead.
        if (rows.getChildCount() == 0) {
            for (CoocaaSources.Source s : coocaa) {
                int icon = "HDMI".equals(s.name) ? R.drawable.ic_input
                        : "VOD".equals(s.name) ? R.drawable.ic_livetv : R.drawable.ic_av;
                addInputRow(rows, popup, icon, s.label, -1, () -> {
                    if (!CoocaaSources.open(this, s)) {
                        Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
                    }
                });
            }
        }
        // Nothing to list where there is no TvInputManager: the TV's own source panel switches inputs.
        if (rows.getChildCount() == 0 && !sourcePanelService.isEmpty()) {
            addInputRow(rows, popup, R.drawable.ic_input, getString(R.string.inputs), -1, this::openSourcePanel);
        }
        Intent liveTv = liveTvIntent();
        if (liveTv != null && tunerId != null) {
            // Tune that input only when the Live TV package itself handles the URI.
            // The unrestricted input player also resolves it (that is how HDMI opens), but on the
            // AIWA AI PONT SA that player stays black, and the Live TV package does not handle the
            // URI at all, which used to toast "Not available on this TV". Keep the leanback activity
            // then: it is the same path as the Live TV tile. Do not drop the package restriction.
            // An explicit tuner uses its channel collection (e.g. DVB-S rather than DVB-T/C).
            // Keep the legacy passthrough route for automatic selection: some OEM players need it.
            // If the configured input is absent, tunerId stays null and the app opens normally.
            boolean configured = !liveTvInputId.isEmpty();
            Intent tuned = new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(configured ? TvContract.buildChannelsUriForInput(tunerId)
                                    : TvContract.buildChannelUriForPassthroughInput(tunerId),
                            configured ? TvContract.Channels.CONTENT_TYPE : TvContract.Channels.CONTENT_ITEM_TYPE)
                    .setPackage(liveTvPkg);
            if (tuned.resolveActivity(getPackageManager()) != null) liveTv = tuned;
        }
        if (liveTv != null) {
            if (rows.getChildCount() > 0) addSeparator(rows);
            final Intent liveTvIntent = liveTv;
            addInputRow(rows, popup, R.drawable.ic_livetv, getString(R.string.live_tv), -1, () -> open(liveTvIntent));
        }
        if (rows.getChildCount() == 0) {
            Toast.makeText(this, R.string.no_inputs, Toast.LENGTH_SHORT).show();
            return;
        }

        slideIn(popup, panel);
        rows.getChildAt(0).requestFocus();
    }

    /** Returns structured HDMI / AV / Coocaa / Live TV entries for the inline HomeInputsPane grid. */
    private List<HomeInputsPane.InputEntry> buildHomeInputEntries() {
        List<HomeInputsPane.InputEntry> out = new ArrayList<>();
        List<CoocaaSources.Source> coocaa = coocaaSources ? CoocaaSources.list(this) : Collections.emptyList();
        TvInputManager tim = (TvInputManager) getSystemService(TV_INPUT_SERVICE);
        String tunerId = null;
        boolean tunerIsHw = false;
        boolean tunerIsAnalog = false;

        if (tim != null) {
            List<TvInputInfo> inputs = new ArrayList<>(tim.getTvInputList());
            Collections.sort(inputs, (a, b) -> {
                boolean ha = a.getType() == TvInputInfo.TYPE_HDMI, hb = b.getType() == TvInputInfo.TYPE_HDMI;
                if (ha != hb) return ha ? -1 : 1;
                return String.valueOf(a.loadLabel(this)).compareToIgnoreCase(String.valueOf(b.loadLabel(this)));
            });
            Set<String> inputIds = new HashSet<>();
            for (TvInputInfo info : inputs) inputIds.add(info.getId());
            Map<String, List<TvInputInfo>> cecDevices = new HashMap<>();
            for (TvInputInfo info : inputs) {
                String parent = info.getParentId();
                if (parent == null || !inputIds.contains(parent)) continue;
                if (!info.isPassthroughInput() || info.isHidden(this)) continue;
                List<TvInputInfo> onPort = cecDevices.get(parent);
                if (onPort == null) cecDevices.put(parent, onPort = new ArrayList<>());
                onPort.add(info);
            }
            int hdmiPorts = 0, hdmiConnected = 0;
            for (TvInputInfo info : inputs) {
                if (!info.isPassthroughInput() || info.getType() != TvInputInfo.TYPE_HDMI) continue;
                if (info.getParentId() != null && inputIds.contains(info.getParentId())) continue;
                hdmiPorts++;
                if (tim.getInputState(info.getId()) == TvInputManager.INPUT_STATE_CONNECTED) hdmiConnected++;
            }
            boolean hdmiStateBogus = hdmiPorts > 1 && hdmiConnected == hdmiPorts;
            for (TvInputInfo info : inputs) {
                if (info.getType() == TvInputInfo.TYPE_TUNER
                        && (info.getServiceInfo().applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                        && (liveTvInputId.isEmpty() || liveTvInputId.equals(info.getId()))) {
                    boolean hw = info.getId().matches(".*/HW\\d+$");
                    boolean analog = info.getId().toLowerCase(Locale.ROOT).contains("analog");
                    boolean better = tunerId == null
                            || (hw && !tunerIsHw)
                            || (hw == tunerIsHw && tunerIsAnalog && !analog)
                            || (hw == tunerIsHw && analog == tunerIsAnalog
                                    && info.getId().compareTo(tunerId) < 0);
                    if (better) {
                        tunerId = info.getId();
                        tunerIsHw = hw;
                        tunerIsAnalog = analog;
                    }
                }
                if (!info.isPassthroughInput() || info.isHidden(this)) continue;
                if (Integer.valueOf(-1).equals(mappedSource(info.getId()))) continue;
                if (info.getParentId() != null && inputIds.contains(info.getParentId())) continue;
                CharSequence l = info.loadLabel(this);
                String label = l == null ? info.getId() : l.toString();
                boolean hdmi = info.getType() == TvInputInfo.TYPE_HDMI;
                if (hdmi && !label.toUpperCase(Locale.ROOT).contains("HDMI")) label = "HDMI " + label;
                CharSequence custom = info.loadCustomLabel(this);
                boolean named = custom != null && custom.length() > 0 && !custom.toString().equals(label);
                List<TvInputInfo> devices = cecDevices.get(info.getId());
                if (devices != null) {
                    for (TvInputInfo device : devices) {
                        CharSequence name = device.loadCustomLabel(this);
                        if (name == null || name.length() == 0) name = named ? custom : device.loadLabel(this);
                        String deviceLabel = name == null || name.length() == 0 ? label : name + " \u00B7 " + label;
                        final String deviceId = device.getId();
                        int state = hdmiStateBogus ? -1 : tim.getInputState(deviceId);
                        Drawable art = loadInputIcon(device);
                        if (art == null) art = loadInputIcon(info);
                        out.add(new HomeInputsPane.InputEntry(
                                deviceLabel, inputStateLabel(state),
                                R.drawable.ic_tile_hdmi, art, 0xFF1D4ED8,
                                "HDMI", () -> openInput(deviceId)));
                    }
                    continue;
                }
                if (named) label = custom + " \u00B7 " + label;
                final String id = info.getId();
                boolean arc = id.toLowerCase(Locale.ROOT).contains("arc")
                        || label.toUpperCase(Locale.ROOT).contains("ARC");
                int state = !hdmi || hdmiStateBogus ? -1 : tim.getInputState(id);
                int iconRes = hdmi ? R.drawable.ic_tile_hdmi : arc ? R.drawable.ic_tile_arc : R.drawable.ic_av;
                int accent = (hdmi || arc) ? 0xFF1D4ED8 : 0xFF0E7490;
                String category = hdmi ? "HDMI" : arc ? "HDMI ARC" : "AV";
                out.add(new HomeInputsPane.InputEntry(
                        label, inputStateLabel(state),
                        iconRes, loadInputIcon(info), accent,
                        category, () -> openInput(id)));
            }
        }
        if (out.isEmpty()) {
            for (CoocaaSources.Source s : coocaa) {
                boolean isHdmi = "HDMI".equals(s.name);
                boolean isVod = "VOD".equals(s.name);
                int iconRes = isHdmi ? R.drawable.ic_tile_hdmi
                        : isVod ? R.drawable.ic_livetv : R.drawable.ic_av;
                int accent = isHdmi ? 0xFF1D4ED8 : isVod ? 0xFF0F766E : 0xFF0E7490;
                String category = isHdmi ? "HDMI" : isVod ? getString(R.string.live_tv) : "AV";
                out.add(new HomeInputsPane.InputEntry(
                        s.label, null, iconRes, null, accent, category, () -> {
                    if (!CoocaaSources.open(this, s)) {
                        Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
                    }
                }));
            }
        }
        if (out.isEmpty() && !sourcePanelService.isEmpty()) {
            out.add(new HomeInputsPane.InputEntry(
                    getString(R.string.inputs), null,
                    R.drawable.ic_tile_hdmi, null, 0xFF39414E,
                    getString(R.string.inputs), this::openSourcePanel));
        }
        Intent liveTv = liveTvIntent();
        if (liveTv != null && tunerId != null) {
            boolean configured = !liveTvInputId.isEmpty();
            Intent tuned = new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(configured ? TvContract.buildChannelsUriForInput(tunerId)
                                    : TvContract.buildChannelUriForPassthroughInput(tunerId),
                            configured ? TvContract.Channels.CONTENT_TYPE : TvContract.Channels.CONTENT_ITEM_TYPE)
                    .setPackage(liveTvPkg);
            if (tuned.resolveActivity(getPackageManager()) != null) liveTv = tuned;
        }
        if (liveTv != null) {
            final Intent liveTvIntent = liveTv;
            out.add(new HomeInputsPane.InputEntry(
                    getString(R.string.live_tv), null,
                    R.drawable.ic_livetv, null, 0xFF0F766E,
                    getString(R.string.live_tv), () -> open(liveTvIntent)));
        }
        return out;
    }

    private void openPlayStore() {
        PackageManager pm = getPackageManager();
        Intent play = pm.getLeanbackLaunchIntentForPackage("com.android.vending");
        if (play == null) play = pm.getLaunchIntentForPackage("com.android.vending");
        if (play == null) {
            Intent market = new Intent(Intent.ACTION_VIEW, Uri.parse("market://"))
                    .setPackage("com.android.vending");
            if (market.resolveActivity(pm) != null) play = market;
        }
        if (play != null) {
            open(play);
            return;
        }
        Toast.makeText(this, getString(R.string.home_play_store_missing), Toast.LENGTH_SHORT).show();
    }

    private Drawable loadInputIcon(TvInputInfo info) {
        try {
            return info.loadIcon(this);
        } catch (Exception ignored) {
            return null;
        }
    }

    private String inputStateLabel(int state) {
        // Match old addInputRow(): skip INPUT_STATE_CONNECTED_STANDBY (many TVs report standby on empty ports)
        if (state == TvInputManager.INPUT_STATE_CONNECTED) return getString(R.string.connected);
        if (state == TvInputManager.INPUT_STATE_DISCONNECTED) return getString(R.string.not_connected);
        return null;
    }

    /** The side panel's window: leaving (Back, a row, a tap outside) slides it out instead of cutting it. */
    private final class SidePopup extends PopupWindow {
        private final View panel;
        private boolean closing;
        /** Back (the window dismisses itself on it) goes up one level instead of closing, while this is set. */
        Runnable backHandler;
        CharSequence directTitle;
        /** The panel stays open while another app is in front (see onPause), as the Settings panel does. */
        boolean keepWhenLeaving;
        /** When hosted directly inside SettingsHostActivity's root view instead of a PopupWindow. */
        boolean hosted;

        SidePopup(View panel, int width, int height) {
            super(panel, width, height, true);
            this.panel = panel;
        }

        @Override
        public boolean isShowing() {
            if (hosted) return !isFinishing() && !isDestroyed() && panel.getParent() != null;
            return super.isShowing();
        }

        /** Closes the panel whatever its Back handler says: a row chosen, the launcher leaving. */
        void close() {
            // A row chosen: no slide-out, which looked awkward when choosing again and again. Back still slides it out.
            backHandler = null;
            closing = true;
            if (hosted) {
                if (openPopup == this) openPopup = null;
                clearPendingPickerCleanup();
                if (!isFinishing()) {
                    finish();
                    overridePendingTransition(0, 0);
                }
                return;
            }
            super.dismiss();
        }

        @Override
        public void dismiss() {
            if (directTitle != null && directTitle.toString().contentEquals(
                    ((TextView) panel.findViewById(R.id.panelTitle)).getText())) {
                close();
                return;
            }
            if (backHandler != null) {
                backHandler.run();
                return;
            }
            if (closing) return;
            if (hosted) {
                if (reducedMotion || !animations || panel.getWindowToken() == null) {
                    close();
                    return;
                }
                closing = true;
                panel.animate().cancel();
                panel.animate().alpha(0f).setDuration(220)
                        .setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator())
                        .withEndAction(() -> {
                            if (openPopup == this) openPopup = null;
                            clearPendingPickerCleanup();
                            if (!isFinishing()) {
                                finish();
                                overridePendingTransition(0, 0);
                            }
                        }).start();
                return;
            }
            if (!isShowing() || reducedMotion || !animations || panel.getWindowToken() == null) {
                super.dismiss();
                return;
            }
            closing = true;
            panel.animate().cancel();
            if (panel instanceof LauncherSettingsPanel) {
                // Stock Fire TV SettingsWindowAnimationStyle: 350ms in-place alpha fade out.
                panel.animate().alpha(0f).setDuration(350)
                        .setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator())
                        .withEndAction(() -> SidePopup.super.dismiss()).start();
            } else {
                boolean rtl = getResources().getBoolean(R.bool.rtl_menu_bar);
                panel.animate().translationX((rtl ? -1 : 1) * panel.getWidth()).alpha(Motion.lowEnd ? 1f : 0f).setDuration(200)
                        .setInterpolator(new android.view.animation.PathInterpolator(0.3f, 0f, 0.8f, 0.15f))
                        .withEndAction(() -> SidePopup.super.dismiss()).start();
            }
        }
    }

    /** Closes a popup for good (a side panel's Back handler is skipped). */
    private void closePopup(PopupWindow popup) {
        if (popup == null) return;
        if (popup instanceof SidePopup) ((SidePopup) popup).close();
        else popup.dismiss();
    }

    /** A full-height panel on the right edge of the screen (Google TV's side panel), dismissed by Back. */
    private PopupWindow sidePopup(View panel) {
        final SidePopup popup = new SidePopup(panel, panel instanceof LauncherSettingsPanel
                ? ViewGroup.LayoutParams.MATCH_PARENT : (int) (360 * density), ViewGroup.LayoutParams.MATCH_PARENT);
        popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));   // needed for Back to dismiss
        popup.setOutsideTouchable(true);
        popup.setAnimationStyle(0);
        popup.setElevation(0f);
        popup.setOnDismissListener(() -> {
            if (openPopup == popup) openPopup = null;
            clearPendingPickerCleanup();
            if (overlayMode()) {
                // The overlay has nothing but the panel: once it is closed, and no Settings screen is about to bring it
                // back, the screen is done and the app underneath is in front again.
                root.post(() -> {
                    if (!isFinishing() && openPopup == null && reopenSettingsRow < 0 && profilePicker == null) {
                        finish();
                        overridePendingTransition(0, 0);
                    }
                });
                return;
            }
            // Closed with Back (not because Home left, and not to open something else): the focus goes back to the button
            // that opened it, not to the apps.
            final View opener = panelOpener;
            final int settingsIdx = panelOpenerSettingsIndex;
            final boolean wasManageBtn = panelOpenerManageBtn;
            root.post(() -> {
                if (isFinishing() || isDestroyed() || !homeResumed || openPopup != null || profilePicker != null
                        || reopenSettingsRow >= 0) return;
                if (opener != null && opener.isAttachedToWindow() && opener.isFocusable()
                        && opener.requestFocus()) {
                    return;
                }
                if (homeShell != null && settingsIdx >= 0) {
                    homeShell.focusSettingsTile(settingsIdx);
                } else if (homeShell != null && wasManageBtn) {
                    homeShell.focusProfileManage();
                } else if (homeShell != null) {
                    homeShell.focusDefault();
                }
            });
        });
        openPopup = popup;
        return popup;
    }

    /** The top-bar button whose panel is open (Settings), or null when the panel was opened some other way. */
    private View panelOpener;
    private int panelOpenerSettingsIndex = -1;
    private boolean panelOpenerManageBtn;

    /**
     * Slides the side panel in from the right edge. The slide starts on the panel's first drawn frame: starting it
     * when the window is only being added skips its first frames, which made it jump in.
     */
    private void slideIn(PopupWindow popup, View panel) {
        boolean rtl = getResources().getBoolean(R.bool.rtl_menu_bar);
        boolean isFull = panel instanceof LauncherSettingsPanel;
        if (settingsHostMode() && popup instanceof SidePopup && isFull) {
            ((SidePopup) popup).hosted = true;
            root.removeAllViews();
            panel.setAlpha(0f);
            root.addView(panel, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            panel.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
                @Override public boolean onPreDraw() {
                    panel.getViewTreeObserver().removeOnPreDrawListener(this);
                    panel.animate().alpha(1f).setDuration(reducedMotion || !animations ? 0 : 220)
                            .setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator()).start();
                    return true;
                }
            });
            return;
        }
        panel.setTranslationX(isFull ? 0f : (rtl ? -1 : 1) * 360 * density);
        panel.setAlpha(!isFull && Motion.lowEnd ? 1f : 0f);
        popup.showAtLocation(root, (rtl ? Gravity.START : Gravity.END) | Gravity.TOP, 0, 0);
        panel.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                panel.getViewTreeObserver().removeOnPreDrawListener(this);
                if (isFull) {
                    if (pendingPickerCleanup != null) {
                        // Direct crossfade from ProfilePicker into Settings (zero Home flash).
                        long dur = reducedMotion || !animations ? 0L : 220L;
                        if (dur == 0L) {
                            panel.setAlpha(1f);
                            clearPendingPickerCleanup();
                        } else {
                            panel.animate().alpha(1f).setDuration(dur)
                                    .setInterpolator(HomeTheme.EASE)
                                    .withEndAction(MainActivity.this::clearPendingPickerCleanup).start();
                        }
                    } else {
                        // Stock Fire TV SettingsWindowAnimationStyle: 350ms in-place alpha fade in.
                        panel.animate().alpha(1f).setDuration(reducedMotion || !animations ? 0 : 350)
                                .setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator()).start();
                    }
                } else {
                    panel.animate().translationX(0f).alpha(1f).setDuration(reducedMotion || !animations ? 0 : 320)
                            .setInterpolator(new android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)).start();
                }
                return true;
            }
        });
    }

    private void marquee(TextView text, boolean on) {
        TitleScroller.set(text, on);
    }

    /** Fades a menu row's text and icons between light (off the pill) and dark (on it). */
    private void tintRow(View row, boolean onPill) {
        final TextView title = row.findViewById(R.id.title);
        final TextView status = row.findViewById(R.id.status);
        final ImageView icon = row.findViewById(R.id.icon);
        final ImageView check = row.findViewById(R.id.check);
        final int lightMain = 0xFFE8EAED, darkMain = 0xFF202124, lightDim = 0xFF9AA0A6, darkDim = 0xFF5F6368;
        Object running = row.getTag(R.id.title);
        if (running instanceof ValueAnimator) ((ValueAnimator) running).cancel();
        Object last = row.getTag(R.id.status);
        float from = last instanceof Float ? (Float) last : (onPill ? 0f : 1f);
        float to = onPill ? 1f : 0f;
        final ArgbEvaluator argb = new ArgbEvaluator();
        ValueAnimator animator = ValueAnimator.ofFloat(from, to);
        animator.setDuration(animations && !reducedMotion ? 200 : 0);
        animator.addUpdateListener(a -> {
            float t = (Float) a.getAnimatedValue();
            row.setTag(R.id.status, t);
            int main = (Integer) argb.evaluate(t, lightMain, darkMain);
            int dim = (Integer) argb.evaluate(t, lightDim, darkDim);
            title.setTextColor(main);
            status.setTextColor(dim);
            if (icon.getTag() == null) icon.setImageTintList(ColorStateList.valueOf(main));
            check.setImageTintList(ColorStateList.valueOf(main));
        });
        row.setTag(R.id.title, animator);
        animator.start();
    }

    /** Glides a side panel's highlight to the row that just took focus. */
    private void moveHighlight(LinearLayout rows, View row) {
        if (!(rows.getParent() instanceof ViewGroup)) return;
        final View highlight = ((ViewGroup) rows.getParent()).findViewById(R.id.highlight);
        if (highlight == null) return;
        if (row.getHeight() == 0) {
            row.post(() -> {
                if (row.hasFocus() || row.isFocused()) moveHighlight(rows, row);
            });
            return;
        }
        ViewGroup.LayoutParams lp = highlight.getLayoutParams();
        if (lp.height != row.getHeight()) {
            lp.height = row.getHeight();
            highlight.setLayoutParams(lp);
        }
        float y = row.getTop();
        // The text turns dark on the pill and light off it in step with the pill, not ahead of it: switched at once,
        // the old row's light text sat on the light pill (and the new row's dark text on the dark panel) for the
        // length of the glide, and both vanished.
        View previous = (View) highlight.getTag(R.id.rowsHost);
        if (previous != null && previous != row) tintRow(previous, false);
        tintRow(row, true);
        highlight.setTag(R.id.rowsHost, row);
        highlight.animate().cancel();
        if (highlight.getAlpha() == 0f) {
            highlight.setTranslationY(y);
            highlight.animate().alpha(1f).setDuration(animations && !reducedMotion ? 160 : 0).start();
        } else {
            highlight.animate().translationY(y).setDuration(animations && !reducedMotion ? 240 : 0)
                    .setInterpolator(new android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)).start();
        }
    }

    private PopupWindow glassPopup(View panel, int width) {
        final PopupWindow popup = new PopupWindow(panel, width, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));   // needed for Back to dismiss
        popup.setOutsideTouchable(true);
        popup.setAnimationStyle(0);
        popup.setElevation(0f);
        popup.setOnDismissListener(() -> {
            if (openPopup == popup) openPopup = null;
        });
        openPopup = popup;
        return popup;
    }

    /** Drop in: fade and unfold from the top edge, hanging under the anchor pill. */
    private void dropIn(PopupWindow popup, View panel, View anchor, int gravity) {
        panel.setAlpha(0f);
        panel.setPivotY(0f);
        panel.setScaleY(0.92f);
        panel.setTranslationY(-8 * density);
        popup.showAsDropDown(anchor, 0, (int) (10 * density), gravity);
        panel.animate().alpha(1f).scaleY(1f).translationY(0f).setDuration(reducedMotion ? Motion.REDUCED_MS : 220)
                .setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)).start();
    }

    private void addSeparator(LinearLayout rows) {
        View line = new View(this);
        line.setBackgroundColor(0x1FFFFFFF);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) density);
        int m = (int) (6 * density), h = (int) (12 * density);
        lp.setMargins(h, m, h, m);
        rows.addView(line, lp);
    }

    private void addInputRow(LinearLayout rows, PopupWindow popup, int iconRes, String title, int state, Runnable action) {
        View row = addMenuRow(rows, popup, iconRes, title, action);
        TextView status = row.findViewById(R.id.status);
        // This TV reports "standby" for every port whether or not something is plugged in, so only
        // definite states are shown.
        if (state == TvInputManager.INPUT_STATE_CONNECTED) {
            status.setText(R.string.connected);
            status.setVisibility(View.VISIBLE);
        } else if (state == TvInputManager.INPUT_STATE_DISCONNECTED) {
            status.setText(R.string.not_connected);
            status.setVisibility(View.VISIBLE);
        }
        // The side panel's rows are a little taller, like Google TV's.
        row.getLayoutParams().height = (int) (56 * density);
    }

    /**
     * One row of a Google TV style menu (item_menu): Material icon and label, a light pill when focused. The OK-up
     * that opened the menu (holding OK) must not activate its first row, so a row acts on an OK that went down on it.
     */
    /** Each text that names the TV in full, with the short form (தொ.கா.) used only when the full one does not fit. */
    private static final int[][] TV_NAMES = {
            {R.string.language_system_default, R.string.language_system_default_short},
            {R.string.settings_tv, R.string.settings_tv_short},
            {R.string.audio_tv_speaker, R.string.audio_tv_speaker_short},
            {R.string.live_tv, R.string.live_tv_short}};

    /** Sets the text; if it is one of the TV_NAMES it is shown in full when it fits its place and short when it would be cut. */
    private void fitTv(TextView tv, CharSequence text) {
        tv.setText(text);
        tv.setTag(R.id.fit_short, null);
        for (int[] pair : TV_NAMES) {
            if (!getString(pair[0]).contentEquals(text) && !getString(pair[1]).contentEquals(text)) continue;
            tv.setTag(R.id.fit_short, pair);
            if (tv.getTag(R.id.fit_listener) == null) {
                tv.setTag(R.id.fit_listener, Boolean.TRUE);
                tv.addOnLayoutChangeListener((v, l, tp, r, b, ol, ot, or, ob) -> {
                    if (r - l != or - ol) tv.post(() -> applyFit(tv));
                });
            }
            applyFit(tv);
            return;
        }
    }

    private void applyFit(TextView tv) {
        int[] pair = (int[]) tv.getTag(R.id.fit_short);
        if (pair == null) return;
        String full = getString(pair[0]);
        int room = tv.getWidth() - tv.getPaddingLeft() - tv.getPaddingRight();
        String pick = room <= 0 || tv.getPaint().measureText(full) <= room ? full : getString(pair[1]);
        if (!pick.contentEquals(tv.getText())) tv.setText(pick);
    }

    private View addMenuRow(LinearLayout rows, PopupWindow popup, int iconRes, CharSequence title, Runnable action) {
        return addMenuRow(rows, popup, iconRes, title, action, true);
    }

    /**
     * closes false: the panel is not closed when the row is chosen (the action changes what the panel shows).
     */
    private View addMenuRow(LinearLayout rows, PopupWindow popup, int iconRes, CharSequence title, Runnable action,
                            boolean closes) {
        View row = getLayoutInflater().inflate(R.layout.item_menu, rows, false);
        ImageView icon = row.findViewById(R.id.icon);
        if (iconRes != 0) icon.setImageResource(iconRes);
        else icon.setVisibility(View.GONE);
        fitTv(row.findViewById(R.id.title), title);
        row.setOnClickListener(v -> {
            if (closes) closePopup(popup);
            action.run();
        });
        final boolean[] pressed = {false};
        row.setOnKeyListener((v, code, event) -> {
            if (code != KeyEvent.KEYCODE_DPAD_CENTER && code != KeyEvent.KEYCODE_ENTER) return false;
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                if (event.getRepeatCount() == 0) pressed[0] = true;
                return true;
            }
            boolean activate = pressed[0];
            pressed[0] = false;
            if (activate) {
                v.playSoundEffect(SoundEffectConstants.CLICK);
                if (closes) closePopup(popup);
                action.run();
            }
            return true;
        });
        LauncherSettingsPanel settings = popup.getContentView() instanceof LauncherSettingsPanel
                ? (LauncherSettingsPanel) popup.getContentView() : null;
        if (settings != null) settings.styleRow(row);
        row.setOnFocusChangeListener((v, focused) -> {
            if (focused) {
                if (settings != null) settings.focusRow(v);
                else moveHighlight(rows, v);
            }
            // A name too long for the panel scrolls once the row has been focused for a moment, then stops, like the
            // stock launcher's titles; off the row it is cut with an ellipsis again.
            marquee((TextView) v.findViewById(R.id.title), focused);
            marquee((TextView) v.findViewById(R.id.status), focused);
        });
        rows.addView(row);
        return row;
    }


    // ---- launcher settings and module cards -------------------------------------------------------
    private void showSettingsPanel(int focusRow) {
        if (homeShell != null) {
            homeShell.focusSettings();
            return;
        }
        showSettingsPanel(focusRow, false);
    }

    /** audioPage: opens on the Sound output page itself (coming back from the Bluetooth pairing screen), Back from it to the list. */
    private void showSettingsPanel(int focusRow, boolean audioPage) {
        showSettingsPanel(focusRow, audioPage, false);
    }

    /** profilesPage: opens on the Manage profiles page (coming back from the profile editor), Back from it to the list. */
    private void showSettingsPanel(int focusRow, boolean audioPage, boolean profilesPage) {
        audioPage &= audioOutput != null && audioOutput.available();
        View panel = new LauncherSettingsPanel(this, getString(profilesPage ? R.string.profile_manage_title
                : audioPage ? R.string.audio_output : R.string.settings), animations && !reducedMotion);
        PopupWindow popup = sidePopup(panel);
        if (profilesPage) {
            pageReturnIndex = focusRow;
            fillProfileRows(panel, popup);
        } else if (audioPage) {
            pageReturnIndex = focusRow;
            fillAudioRows(panel, popup);
        } else {
            fillSettingsRows(panel, popup);
        }
        slideIn(popup, panel);
        LinearLayout rows = panel.findViewById(R.id.rows);
        int at = profilesPage ? 0 : audioPage ? rows.getChildCount() - 1 : Math.max(0, Math.min(focusRow, rows.getChildCount() - 1));
        rows.getChildAt(Math.max(0, at)).requestFocus();
    }

    /** Opens one of Iyal TV Home's real Settings sub-pages directly from a Fire TV Settings card. */
    private void openSettingsSubpage(int page) {
        openSettingsSubpage(page, false);
    }

    private void openSettingsSubpage(int page, boolean returningFromPairing) {
        if (!overlayMode() && !settingsHostMode()) {
            if (page == HomeShell.SUB_AUDIO && (audioOutput == null || !audioOutput.available())) {
                openSliding(systemIntent(Settings.ACTION_SOUND_SETTINGS));
                return;
            }
            Intent host = new Intent(this, SettingsHostActivity.class)
                    .putExtra(SettingsHostActivity.EXTRA_PAGE, page);
            startActivity(host);
            if (animations && !reducedMotion) overridePendingTransition(0, 0);
            return;
        }
        hostedPage = page;
        hostedSpecialSub = pendingSpecialSub;
        String title;
        switch (page) {
            case HomeShell.SUB_AUDIO:
                if (audioOutput == null || !audioOutput.available()) {
                    openSliding(systemIntent(Settings.ACTION_SOUND_SETTINGS));
                    return;
                }
                title = getString(R.string.audio_output);
                break;
            case HomeShell.SUB_REMAP:    title = getString(R.string.remap_title); break;
            case HomeShell.SUB_PROFILES: title = getString(R.string.manage_accounts); break;
            case HomeShell.SUB_LANGUAGE: title = getString(R.string.language_label); break;
            case HomeShell.SUB_UPDATE:   title = getString(R.string.about_update_title); break;
            case HomeShell.SUB_ABOUT:    title = getString(R.string.about_title); break;
            case HomeShell.SUB_SPECIAL:
                title = getString(R.string.settings_special_access);
                break;
            default:
                showSettingsPanel(0);
                return;
        }
        View panel = new LauncherSettingsPanel(this, title, animations && !reducedMotion);
        PopupWindow popup = sidePopup(panel);
        pageReturnIndex = -1;
        profilesListReturnIndex = -1;
        profileActionsReturnIndex = -1;
        String focusProfileId = null;
        int focusProfileRow = -1;
        Profiles.Profile editReturnProfile = null;
        if (page == HomeShell.SUB_PROFILES) {
            ((LauncherSettingsPanel) panel).setFallbackPage(
                    R.drawable.ic_tile_account, getString(R.string.profiles_hint));
            focusProfileId = returnProfileId;
            focusProfileRow = returnProfileRow;
            if (returnProfileEdit && returnProfileId != null) {
                List<Profiles.Profile> list = Profiles.list(this);
                for (int i = 0; i < list.size(); i++) {
                    Profiles.Profile candidate = list.get(i);
                    if (candidate.id.equals(returnProfileId)) {
                        editReturnProfile = candidate;
                        pageReturnIndex = i;
                        profilesListReturnIndex = i;
                        break;
                    }
                }
            }
            returnProfileId = null;
            returnProfileRow = -1;
            returnProfileEdit = false;
        }
        // Back from a direct sub-page closes the panel right back to the Fire TV card that opened it.
        ((SidePopup) popup).directTitle = title;
        switch (page) {
            case HomeShell.SUB_AUDIO:    fillAudioRows(panel, popup); break;
            case HomeShell.SUB_REMAP:    fillRemapRows(panel, popup); break;
            case HomeShell.SUB_PROFILES:
                if (editReturnProfile != null) {
                    ((LauncherSettingsPanel) panel).setPage(editReturnProfile.name);
                    fillProfileActions(panel, popup, editReturnProfile);
                } else {
                    fillProfileRows(panel, popup);
                }
                break;
            case HomeShell.SUB_LANGUAGE: fillLanguageRows(panel, popup); break;
            case HomeShell.SUB_UPDATE:   fillUpdatePage(panel, popup); break;
            case HomeShell.SUB_ABOUT:    fillAboutRows(panel, popup); break;
            case HomeShell.SUB_SPECIAL:
                ((LauncherSettingsPanel) panel).setFallbackPage(R.drawable.ic_tile_system,
                        getString(R.string.settings_special_hint));
                if (pendingSpecialSub == 1) {
                    ((LauncherSettingsPanel) panel).setPage(specialVendorTitle());
                    fillVendorSettingsRows(panel, popup);
                } else if (pendingSpecialSub == 2) {
                    ((LauncherSettingsPanel) panel).setPage(getString(R.string.special_all_files));
                    fillAllFilesAppsRows(panel, popup);
                } else {
                    fillSpecialAccessRows(panel, popup);
                }
                break;
        }
        slideIn(popup, panel);
        LinearLayout rows = panel.findViewById(R.id.rows);
        if (rows.getChildCount() > 0) {
            int at = returningFromPairing ? rows.getChildCount() - 1 : 0;
            if (page == HomeShell.SUB_SPECIAL) {
                if (pendingSpecialRow >= 0 && pendingSpecialRow < rows.getChildCount()) {
                    at = pendingSpecialRow;
                }
                pendingSpecialSub = -1;
                pendingSpecialRow = -1;
            } else if (page == HomeShell.SUB_PROFILES) {
                if (editReturnProfile != null) {
                    for (int i = 0; i < rows.getChildCount(); i++) {
                        if (Boolean.TRUE.equals(rows.getChildAt(i).getTag(R.id.profile_edit_row))) {
                            at = i;
                            break;
                        }
                    }
                } else if (focusProfileId != null) {
                    for (int i = 0; i < rows.getChildCount(); i++) {
                        if (focusProfileId.equals(rows.getChildAt(i).getTag(R.id.profile_row_id))) {
                            at = i;
                            break;
                        }
                    }
                } else if (focusProfileRow >= 0) {
                    at = Math.min(focusProfileRow, rows.getChildCount() - 1);
                }
            } else if (page == HomeShell.SUB_LANGUAGE) {
                for (int i = 0; i < rows.getChildCount(); i++) {
                    if (Boolean.TRUE.equals(rows.getChildAt(i).getTag(R.id.check))) {
                        at = i;
                        break;
                    }
                }
            }
            rows.getChildAt(at).requestFocus();
        }
    }

    /** Where the Profiles row is in the Settings list, for coming back to it from the profile editor. */
    private int profilesRowIndex;

    /** The Bluetooth pairing screen is in front: Back reopens the Sound output page, not the Settings list. */
    private boolean reopenAudioPage;
    private boolean reopenRemapPage;
    private int reopenSpecialSub = -1;
    private int reopenSpecialRow = -1;
    private int pendingSpecialSub = -1;
    private int pendingSpecialRow = -1;
    private int specialMainReturnIndex = -1;

    /**
     * Back from a Settings screen: the panel that opened it comes back, sliding in again, on the same row. Only once Home
     * has the window focus: TCL's TV settings is an activity that ends at once and leaves a floating window of its own
     * on screen, so Home is resumed at that moment but is not in front, and opening our panel then put it behind TCL's.
     * Called from onResume and again when the window gains the focus; whichever comes last, with the focus, opens it.
     */
    private void reopenPanelIfDue() {
        if (reopenSettingsRow < 0 || !reopenLeft || !homeResumed || (reopenNeedsFocus && !hasWindowFocus()) || openPopup != null) return;
        root.removeCallbacks(reopenRun);
        // The wait is for the focus that comes right after the screen opened, before its floating window is up; once the
        // owner has had that window and closed it, there is nothing to wait for.
        boolean early = android.os.SystemClock.uptimeMillis() - reopenLaunchedAt < 2500;
        if (reopenDelayMs > 0 && early) root.postDelayed(reopenRun, reopenDelayMs);
        else root.post(reopenRun);
    }

    /** How long Home must keep the focus before the panel comes back: TCL's floating window appears a moment after Home resumes. */
    private int reopenDelayMs;
    /** Only for a screen that leaves a floating window of its own behind (TCL's TV settings); a normal screen reopens at once. */
    private boolean reopenNeedsFocus;
    /** Home has really been paused since the screen was opened: before that, a focus change is only our own popup closing. */
    private boolean reopenLeft;
    /** Between onResume and onPause. A focus event can still reach a paused Home (our own popup closing as the screen opens). */
    private boolean homeResumed;
    private long reopenLaunchedAt;

    private final Runnable reopenRun = this::reopenNow;

    private void reopenNow() {
        if (reopenSettingsRow < 0 || !reopenLeft || !homeResumed || (reopenNeedsFocus && !hasWindowFocus()) || openPopup != null || isFinishing() || isDestroyed()) return;
        final int row = reopenSettingsRow;
        final boolean audioPage = reopenAudioPage;
        final boolean remapPage = reopenRemapPage;
        final int specialSub = reopenSpecialSub;
        final int specialRow = reopenSpecialRow;
        reopenRemapPage = false;
        reopenSpecialSub = -1;
        reopenSpecialRow = -1;
        reopenSettingsRow = -1;
        reopenAudioPage = false;
        reopenDelayMs = 0;
        reopenNeedsFocus = false;
        reopenLeft = false;
        if (homeShell != null && audioPage) {
            openSettingsSubpage(HomeShell.SUB_AUDIO, true);
        } else if (homeShell != null && remapPage) {
            openSettingsSubpage(HomeShell.SUB_REMAP);
        } else if (homeShell != null && specialSub >= 0) {
            pendingSpecialSub = specialSub;
            pendingSpecialRow = specialRow;
            openSettingsSubpage(HomeShell.SUB_SPECIAL);
        } else {
            showSettingsPanel(row, audioPage);
        }
    }

    /**
     * The row of the Settings panel that opened a Settings screen, while that screen is in front: -1 when none. The
     * panel closes as the screen opens; coming back with Back opens it again on that row (onResume). Home clears it
     * (onNewIntent), so Home then shows no panel.
     */
    private int reopenSettingsRow = -1;

    /** The Settings list: System settings, TV settings (when this TV has them) and Home language. */
    private void fillSettingsRows(View panel, PopupWindow popup) {
        LinearLayout rows = panel.findViewById(R.id.rows);
        addMenuRow(rows, popup, R.drawable.ic_settings, getString(R.string.settings_system), () -> {
            openSlidingFromPanel(popup, systemIntent(Settings.ACTION_SETTINGS));
        }, false).getLayoutParams().height = Math.round(64 * density);
        final Intent tvSettings = tvSettingsIntent();
        if (tvSettings != null) addMenuRow(rows, popup, R.drawable.ic_menu_tv, getString(R.string.settings_tv), () -> {
            openSlidingFromPanel(popup, tvSettings);
        }, false).getLayoutParams().height = Math.round(64 * density);
        // Audio output: only on a TV with Bluetooth and a paired audio device.
        if (audioOutput != null && audioOutput.available()) {
            AudioOutput.Sink now = audioOutput.active();
            final View[] self = new View[1];
            View audioRow = addMenuRow(rows, popup, now == null ? R.drawable.ic_menu_speaker : R.drawable.ic_menu_bluetooth,
                    getString(R.string.audio_output),
                    () -> {
                        markReturnRow(rows, self[0]);
                        swapPanelContent(panel, getString(R.string.audio_output), true, () -> fillAudioRows(panel, popup));
                    }, false);
            self[0] = audioRow;
            audioRow.getLayoutParams().height = Math.round(64 * density);
            TextView status = audioRow.findViewById(R.id.status);
            fitTv(status, now == null ? getString(R.string.audio_tv_speaker) : now.name);
            status.setVisibility(View.VISIBLE);
        }
        // Button remapper: a page inside this panel, like Sound output and Home language.
        final View[] selfRemap = new View[1];
        selfRemap[0] = addMenuRow(rows, popup, R.drawable.ic_menu_remote, getString(R.string.remap_title), () -> {
            markReturnRow(rows, selfRemap[0]);
            swapPanelContent(panel, getString(R.string.remap_title), true, () -> fillRemapRows(panel, popup));
        }, false);
        selfRemap[0].getLayoutParams().height = Math.round(64 * density);
        final View[] selfProfile = new View[1];
        selfProfile[0] = addMenuRow(rows, popup, R.drawable.ic_menu_person, getString(R.string.profile_title), () -> {
            markReturnRow(rows, selfProfile[0]);
            swapPanelContent(panel, getString(R.string.profile_manage_title), true, () -> fillProfileRows(panel, popup));
        }, false);
        selfProfile[0].getLayoutParams().height = Math.round(64 * density);
        profilesRowIndex = rows.indexOfChild(selfProfile[0]);
        // The Profiles row wears the picture of the person in use, not a generic icon.
        Profiles.Profile inUse = Profiles.active(this);
        if (inUse != null) {
            ImageView personIcon = selfProfile[0].findViewById(R.id.icon);
            personIcon.setImageTintList(null);
            personIcon.setImageDrawable(Profiles.loadAvatarDrawable(this, inUse, (int) (44 * density)));
        }
        Profiles.Profile current = Profiles.active(this);
        if (current != null) setRowStatus(selfProfile[0], current.name);
        // Home language is part of this panel: the panel stays where it is and only its content changes.
        final View[] selfLang = new View[1];
        View languageRow = addMenuRow(rows, popup, R.drawable.ic_menu_language, getString(R.string.language_label),
                () -> {
                    markReturnRow(rows, selfLang[0]);
                    swapPanelContent(panel, getString(R.string.language_label), true, () -> fillLanguageRows(panel, popup));
                }, false);
        selfLang[0] = languageRow;
        languageRow.getLayoutParams().height = Math.round(64 * density);
        final View[] selfAbout = new View[1];
        selfAbout[0] = addMenuRow(rows, popup, R.drawable.ic_menu_info, getString(R.string.about_title), () -> {
            markReturnRow(rows, selfAbout[0]);
            aboutSettingsIndex = rows.indexOfChild(selfAbout[0]);
            swapPanelContent(panel, getString(R.string.about_title), true, () -> fillAboutRows(panel, popup));
        }, false);
        selfAbout[0].getLayoutParams().height = Math.round(64 * density);
    }

    /** Coming back from a list, the focus returns to the row that opened it, not to the top of the list. */
    private void markReturnRow(LinearLayout rows, View row) {
        for (int i = 0; i < rows.getChildCount(); i++) rows.getChildAt(i).setTag(R.id.check, null);
        if (row != null) row.setTag(R.id.check, Boolean.TRUE);
        // The list is built again when the page closes, so the row itself is gone by then: remember its place.
        pageReturnIndex = row == null ? -1 : rows.indexOfChild(row);
    }

    /** Which row of the Settings list opened the page that is showing; Back puts the focus on it. */
    private int pageReturnIndex = -1;

    // ---- Button remapper ------------------------------------------------------------------------------------------
    /** The row of the Settings list that opened the remapper, for Back and for coming back from Accessibility. */
    private int remapSettingsIndex = -1;
    private Runnable remapTimeout;

    private void backToSettings(View panel, PopupWindow popup) {
        RemapService.setCapture(null);
        root.removeCallbacks(remapTimeout);
        ((SidePopup) popup).backHandler = null;
        pageReturnIndex = remapSettingsIndex;
        swapPanelContent(panel, getString(R.string.settings), false, () -> fillSettingsRows(panel, popup));
    }

    private void backToRemap(View panel, PopupWindow popup) {
        pageReturnIndex = -1;
        swapPanelContent(panel, getString(R.string.remap_title), false, () -> fillRemapRows(panel, popup));
    }

    /** The remapper page: the buttons that have a job, a way to add one, and the permission it needs. */
    private void fillRemapRows(View panel, PopupWindow popup) {
        LinearLayout rows = panel.findViewById(R.id.rows);
        final int h = Math.round(64 * density);
        if (pageReturnIndex >= 0) remapSettingsIndex = pageReturnIndex;
        ((SidePopup) popup).backHandler = () -> backToSettings(panel, popup);
        if (!RemapService.isEnabled(this)) {
            View allow = addMenuRow(rows, popup, R.drawable.ic_menu_remote, getString(R.string.remap_allow), () -> {
                if (RemapService.enable(this)) {
                    root.postDelayed(() -> swapPanelContent(panel, getString(R.string.remap_title), true,
                            () -> fillRemapRows(panel, popup)), 500);
                    return;
                }
                // No way to switch it on from here: the TV's Accessibility screen, keeping the panel open behind it.
                openSlidingFromPanel(popup, systemIntent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            }, false);
            allow.getLayoutParams().height = h;
            setRowStatus(allow, getString(R.string.remap_allow_hint));
            return;
        }
        // Enabled in Settings but not started by Android (after an install or an update): start it now, not 5 seconds from now.
        if (!RemapService.isConnected()) RemapService.repair(this);
        final View[] add = new View[1];
        add[0] = addMenuRow(rows, popup, R.drawable.ic_menu_remote, getString(R.string.remap_add), () -> {
            if (!RemapService.isConnected()) {
                RemapService.repair(this);
                Toast.makeText(this, R.string.remap_starting, Toast.LENGTH_SHORT).show();
                return;
            }
            TextView title = add[0].findViewById(R.id.title);
            title.setText(R.string.remap_waiting);
            setRowStatus(add[0], getString(R.string.remap_waiting_hint));
            root.removeCallbacks(remapTimeout);
            remapTimeout = () -> {
                RemapService.setCapture(null);
                title.setText(R.string.remap_add);
                setRowStatus(add[0], getString(R.string.remap_add_hint));
            };
            root.postDelayed(remapTimeout, 10000);
            RemapService.setCapture((code, scan) -> {
                root.removeCallbacks(remapTimeout);
                RemapService.setCapture(null);
                if (isFinishing() || isDestroyed() || openPopup != popup) return;
                openRemapChooser(panel, popup, code, scan);
            });
        }, false);
        add[0].getLayoutParams().height = h;
        setRowStatus(add[0], getString(R.string.remap_add_hint));
        for (ButtonMap.Entry e : ButtonMap.list(this)) {
            View row = addMenuRow(rows, popup, R.drawable.ic_menu_remote, ButtonMap.keyName(e.keyCode, e.scanCode),
                    () -> openRemapChooser(panel, popup, e.keyCode, e.scanCode), false);
            row.getLayoutParams().height = h;
            setRowStatus(row, remapActionLabel(e));
        }
    }

    private String remapActionLabel(ButtonMap.Entry e) {
        switch (e.action) {
            case ButtonMap.ACTION_APP: return e.label.isEmpty() ? getString(R.string.remap_open_app) : e.label;
            case ButtonMap.ACTION_HOME: return getString(R.string.remap_home);
            case ButtonMap.ACTION_SETTINGS: return getString(R.string.remap_settings);
            case ButtonMap.ACTION_INPUTS: return getString(R.string.remap_inputs);
            case ButtonMap.ACTION_MEDIA:
            case ButtonMap.ACTION_SYSTEM: return e.label;
            default: return getString(R.string.remap_block);
        }
    }

    private void openRemapChooser(View panel, PopupWindow popup, int code, int scan) {
        swapPanelContent(panel, ButtonMap.keyName(code, scan), true, () -> fillRemapChooser(panel, popup, code, scan));
    }

    private void saveRemap(View panel, PopupWindow popup, int code, int scan, String action, String arg, String label) {
        ButtonMap.set(this, code, scan, action, arg, label);
        backToRemap(panel, popup);
    }

    /** What one button does: the choices, with a tick on the current one. */
    private void fillRemapChooser(View panel, PopupWindow popup, int code, int scan) {
        LinearLayout rows = panel.findViewById(R.id.rows);
        final int h = Math.round(64 * density);
        ((SidePopup) popup).backHandler = () -> backToRemap(panel, popup);
        ButtonMap.Entry cur = ButtonMap.find(this, code, scan);
        String now = cur == null ? "" : cur.action;
        View app = addMenuRow(rows, popup, R.drawable.ic_apps, getString(R.string.remap_open_app), () -> {
            pageReturnIndex = -1;
            swapPanelContent(panel, getString(R.string.remap_choose_app), true, () -> fillRemapApps(panel, popup, code, scan));
        }, false);
        if (cur != null && ButtonMap.ACTION_APP.equals(now)) setRowStatus(app, cur.label);
        View home = addMenuRow(rows, popup, R.drawable.ic_menu_tv, getString(R.string.remap_home),
                () -> saveRemap(panel, popup, code, scan, ButtonMap.ACTION_HOME, "", ""), false);
        View settings = addMenuRow(rows, popup, R.drawable.ic_settings, getString(R.string.remap_settings),
                () -> saveRemap(panel, popup, code, scan, ButtonMap.ACTION_SETTINGS, "", ""), false);
        View inputs = null;
        if (hasTvInputs()) {
            inputs = addMenuRow(rows, popup, R.drawable.ic_menu_tv, getString(R.string.remap_inputs),
                    () -> saveRemap(panel, popup, code, scan, ButtonMap.ACTION_INPUTS, "", ""), false);
        }
        View media = addMenuRow(rows, popup, R.drawable.ic_menu_remote, getString(R.string.remap_media_group), () -> {
            pageReturnIndex = -1;
            swapPanelContent(panel, getString(R.string.remap_media_group), true,
                    () -> fillRemapGroup(panel, popup, code, scan, ButtonMap.ACTION_MEDIA, ButtonMap.MEDIA_IDS, MEDIA_LABELS));
        }, false);
        View quick = addMenuRow(rows, popup, R.drawable.ic_settings, getString(R.string.remap_sys_group), () -> {
            pageReturnIndex = -1;
            swapPanelContent(panel, getString(R.string.remap_sys_group), true,
                    () -> fillRemapGroup(panel, popup, code, scan, ButtonMap.ACTION_SYSTEM, ButtonMap.SYSTEM_IDS, SYSTEM_LABELS));
        }, false);
        if (cur != null && ButtonMap.ACTION_MEDIA.equals(now)) setRowStatus(media, cur.label);
        if (cur != null && ButtonMap.ACTION_SYSTEM.equals(now)) setRowStatus(quick, cur.label);
        View block = addMenuRow(rows, popup, R.drawable.ic_menu_remote, getString(R.string.remap_block),
                () -> saveRemap(panel, popup, code, scan, ButtonMap.ACTION_BLOCK, "", ""), false);
        View[] all = {app, home, settings, inputs, media, quick, block};
        String[] actions = {ButtonMap.ACTION_APP, ButtonMap.ACTION_HOME, ButtonMap.ACTION_SETTINGS, ButtonMap.ACTION_INPUTS,
                ButtonMap.ACTION_MEDIA, ButtonMap.ACTION_SYSTEM, ButtonMap.ACTION_BLOCK};
        for (int i = 0; i < all.length; i++) {
            if (all[i] == null) continue;
            all[i].getLayoutParams().height = h;
            if (actions[i].equals(now)) {
                all[i].findViewById(R.id.check).setVisibility(View.VISIBLE);
                all[i].setTag(R.id.check, Boolean.TRUE);
            }
        }
        if (cur != null) {
            View remove = addMenuRow(rows, popup, R.drawable.ic_menu_delete, getString(R.string.remap_remove),
                    () -> saveRemap(panel, popup, code, scan, null, "", ""), false);
            remove.getLayoutParams().height = h;
        }
    }

    private static final int[] MEDIA_LABELS = {R.string.remap_media_play_pause, R.string.remap_media_next, R.string.remap_media_previous,
            R.string.remap_media_rewind, R.string.remap_media_fast_forward, R.string.remap_media_stop, R.string.remap_media_vol_up,
            R.string.remap_media_vol_down, R.string.remap_media_mute};
    private static final int[] SYSTEM_LABELS = {R.string.remap_sys_wifi, R.string.remap_sys_bluetooth, R.string.remap_sys_display,
            R.string.remap_sys_apps, R.string.remap_sys_storage, R.string.remap_sys_date, R.string.remap_sys_accessibility,
            R.string.remap_sys_developer};

    /** One group of jobs (media and volume, or the settings pages): the choices, with a tick on the current one. */
    private void fillRemapGroup(View panel, PopupWindow popup, int code, int scan, String action, String[] ids, int[] labels) {
        LinearLayout rows = panel.findViewById(R.id.rows);
        final int h = Math.round(64 * density);
        ((SidePopup) popup).backHandler = () -> {
            pageReturnIndex = -1;
            swapPanelContent(panel, ButtonMap.keyName(code, scan), false, () -> fillRemapChooser(panel, popup, code, scan));
        };
        ButtonMap.Entry cur = ButtonMap.find(this, code, scan);
        for (int i = 0; i < ids.length; i++) {
            final String id = ids[i], label = getString(labels[i]);
            View row = addMenuRow(rows, popup, 0, label, () -> saveRemap(panel, popup, code, scan, action, id, label), false);
            row.getLayoutParams().height = h;
            if (cur != null && action.equals(cur.action) && id.equals(cur.arg)) {
                row.findViewById(R.id.check).setVisibility(View.VISIBLE);
                row.setTag(R.id.check, Boolean.TRUE);
            }
        }
    }

    /** The apps to choose from for "Open an app": everything with a launcher entry except this launcher. */
    private void fillRemapApps(View panel, PopupWindow popup, int code, int scan) {
        LinearLayout rows = panel.findViewById(R.id.rows);
        final int h = Math.round(64 * density);
        ((SidePopup) popup).backHandler = () -> {
            pageReturnIndex = -1;
            swapPanelContent(panel, ButtonMap.keyName(code, scan), false, () -> fillRemapChooser(panel, popup, code, scan));
        };
        PackageManager pm = getPackageManager();
        java.util.Map<String, String> apps = new java.util.TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        java.util.Map<String, String> byLabel = new java.util.HashMap<>();
        for (String category : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            for (ResolveInfo ri : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(category), 0)) {
                String pkg = ri.activityInfo.packageName;
                if (pkg.equals(getPackageName()) || byLabel.containsValue(pkg)) continue;
                String label = String.valueOf(ri.loadLabel(pm));
                while (apps.containsKey(label)) label = label + " ";
                apps.put(label, pkg);
                byLabel.put(label, pkg);
            }
        }
        ButtonMap.Entry cur = ButtonMap.find(this, code, scan);
        for (java.util.Map.Entry<String, String> a : apps.entrySet()) {
            final String label = a.getKey().trim(), pkg = a.getValue();
            View row = addMenuRow(rows, popup, 0, label,
                    () -> saveRemap(panel, popup, code, scan, ButtonMap.ACTION_APP, pkg, label), false);
            row.getLayoutParams().height = h;
            if (cur != null && ButtonMap.ACTION_APP.equals(cur.action) && pkg.equals(cur.arg)) {
                row.findViewById(R.id.check).setVisibility(View.VISIBLE);
                row.setTag(R.id.check, Boolean.TRUE);
            }
        }
    }

    // ---- profiles --------------------------------------------------------------------------------------------------
    /** Set once a profile was chosen in this process: the picker opens on every start of the launcher, not on every Home press. */
    private static boolean profileChosen;

    /** Overlay: Home's own views (and their black background) must not show over the app behind the panel. */
    private void hideHomeForOverlay() {
        root.setBackgroundColor(0);
        for (int i = 0; i < root.getChildCount(); i++) root.getChildAt(i).setVisibility(View.GONE);
    }

    /** True in SettingsOverlayActivity / SettingsHostActivity: no Home shell is built. */
    protected boolean overlayMode() {
        return false;
    }

    /** True in SettingsHostActivity: opaque Activity hosting LauncherSettingsPanel directly. */
    protected boolean settingsHostMode() {
        return false;
    }

    private int hostedPage = -1;
    private int hostedSpecialSub = -1;
    private String appliedLang;

    final void launchHostedSettingsPage(int page, int focusRow, int specialSub, int specialReturn) {
        appliedLang = LocaleHelper.getLanguage(this);
        pendingSpecialSub = specialSub;
        pendingSpecialRow = focusRow;
        specialMainReturnIndex = specialReturn;
        openSettingsSubpage(page, false);
        if (openPopup instanceof SidePopup && focusRow > 0) {
            LinearLayout rows = ((SidePopup) openPopup).panel.findViewById(R.id.rows);
            if (rows != null && focusRow < rows.getChildCount()) rows.getChildAt(focusRow).requestFocus();
        }
    }

    final void saveHostedSettingsState(Bundle out) {
        out.putInt(SettingsHostActivity.EXTRA_PAGE, hostedPage >= 0 ? hostedPage : HomeShell.SUB_SPECIAL);
        out.putInt(SettingsHostActivity.EXTRA_SPECIAL_SUB, hostedSpecialSub);
        out.putInt(SettingsHostActivity.EXTRA_SPECIAL_RETURN_ROW, specialMainReturnIndex);
        int focused = 0;
        if (openPopup instanceof SidePopup) {
            LinearLayout rows = ((SidePopup) openPopup).panel.findViewById(R.id.rows);
            if (rows != null) {
                View f = rows.findFocus();
                int idx = f != null ? rows.indexOfChild(f) : -1;
                if (idx >= 0) focused = idx;
            }
        }
        out.putInt(SettingsHostActivity.EXTRA_FOCUS_ROW, focused);
    }

    final boolean handleHostedBack() {
        if (openPopup instanceof SidePopup) {
            openPopup.dismiss();
            return true;
        }
        return false;
    }

    /** The real Home is resumed (in front). RemapService opens Settings in it then, and as an overlay otherwise. */
    static volatile boolean homeInFront;
    private final Runnable repairRemap = () -> RemapService.repair(this);
    /** The profile whose app arrangement this screen was built with; a different choice rebuilds the screen. */
    private String loadedProfileId;
    private ProfilePicker profilePicker;
    private HomeShell homeShell;

    private boolean shouldShowProfileGateAtLaunch() {
        return !overlayMode() && (!Profiles.hasProfiles(this)
                || Profiles.needsNameSetup(this)
                || (!profileChosen && !Profiles.chosenThisBoot(this)));
    }

    /** Local profiles keep their names, avatars and per-person app order on this device. */
    private void startProfileFlow() {
        if (!Profiles.hasProfiles(this) || Profiles.needsNameSetup(this)) {
            if (homeShell != null) homeShell.view().setVisibility(View.INVISIBLE);
            showProfilePicker(false, null, true);
            return;
        }
        if (!profileChosen && !Profiles.chosenThisBoot(this)) {
            if (homeShell != null) homeShell.view().setVisibility(View.INVISIBLE);
            showProfilePicker(false, null, true);
            return;
        }
        profileChosen = true;
        if (homeShell != null) homeShell.view().setVisibility(View.VISIBLE);
        applyProfile();
    }

    /** The profile in use: its name on the greeting and its avatar on the top bar. */
    private void applyProfile() {
        Profiles.Profile p = Profiles.active(this);
        if (homeShell != null) {
            homeShell.refreshProfile();
            homeShell.refreshStatus();
        }
    }

    private void showProfilePicker() {
        showProfilePicker(false, null, false);
    }

    /** The profile screen: the list of people to choose from, or (editor) just the editor for one person, or a new one (target null). */
    private void showProfilePicker(boolean editor, Profiles.Profile target) {
        showProfilePicker(editor, target, false);
    }

    private void showProfilePicker(boolean editor, Profiles.Profile target, boolean atLaunch) {
        showProfilePicker(editor, target, atLaunch, editor);
    }

    private int returnProfileRow = -1;
    private String returnProfileId;
    private boolean returnProfileEdit;
    private Runnable pendingPickerCleanup;

    private void clearPendingPickerCleanup() {
        Runnable r = pendingPickerCleanup;
        pendingPickerCleanup = null;
        if (r != null) r.run();
    }

    private void showProfileWelcome(Profiles.Profile target) {
        clearPendingPickerCleanup();
        if (profilePicker != null || target == null) return;
        Profiles.setActive(this, target.id);
        Profiles.markChosen(this);
        ViewGroup parent = (root.getParent() instanceof ViewGroup) ? (ViewGroup) root.getParent() : (ViewGroup) findViewById(android.R.id.content);
        final ViewGroup host = parent != null ? parent : root;
        final int focusability = root.getDescendantFocusability();
        root.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        profilePicker = new ProfilePicker(this, chosen -> {
            final ProfilePicker picker = profilePicker;
            root.setDescendantFocusability(focusability);
            applyProfile();
            if (homeShell != null) {
                homeShell.view().setVisibility(View.VISIBLE);
                homeShell.view().setAlpha(1f);
                if (loadedProfileId == null) {
                    loadedProfileId = chosen.id;
                    rebuildForProfile(chosen);
                    homeShell.refreshApps();
                } else if (!loadedProfileId.equals(chosen.id)) {
                    rebuildForProfile(chosen);
                }
            } else if (loadedProfileId != null && !loadedProfileId.equals(chosen.id)) {
                rebuildForProfile(chosen);
            }
            if (homeShell != null) homeShell.focusDefault();
            long dur = animations && !reducedMotion ? 260L : 0L;
            Runnable done = () -> {
                picker.animate().cancel();
                host.removeView(picker);
                if (profilePicker == picker) profilePicker = null;
                root.post(() -> {
                    if (homeShell != null) homeShell.focusDefault();
                });
            };
            if (dur == 0L) done.run();
            else picker.animate().alpha(0f).setDuration(dur).setInterpolator(HomeTheme.EASE).withEndAction(done).start();
        });
        profilePicker.setMotionEnabled(animations && !reducedMotion);
        host.addView(profilePicker, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        profilePicker.startWelcome(target);
    }

    private void showProfilePicker(boolean editor, Profiles.Profile target, boolean atLaunch, boolean returnToSettings) {
        clearPendingPickerCleanup();
        if (profilePicker != null) return;
        final View profileOpener = getCurrentFocus();
        final PopupWindow closingPopup = openPopup;
        // The editor opened from Settings gives Settings back, on the Manage profiles page, when it is left.
        final boolean fromSettings = returnToSettings;
        ViewGroup parent = (root.getParent() instanceof ViewGroup) ? (ViewGroup) root.getParent() : (ViewGroup) findViewById(android.R.id.content);
        final ViewGroup host = parent != null ? parent : root;
        final int focusability = root.getDescendantFocusability();
        root.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);   // nothing under the picker takes keys
        profilePicker = new ProfilePicker(this, chosen -> {
            profileChosen = true;
            Profiles.markChosen(this);
            final ProfilePicker picker = profilePicker;
            root.setDescendantFocusability(focusability);
            applyProfile();
            // Another person: Home is rebuilt with their arrangement right here, behind the picker, which then fades
            // away directly onto Home (never flashing the profile pane underneath).
            final boolean wasHidden = homeShell != null && homeShell.view().getVisibility() != View.VISIBLE;
            final boolean switched = loadedProfileId != null && !loadedProfileId.equals(chosen.id);
            if (homeShell != null) {
                homeShell.view().setVisibility(View.VISIBLE);
                homeShell.view().setAlpha(1f);
            }
            if (loadedProfileId == null) {
                loadedProfileId = chosen.id;
                rebuildForProfile(chosen);
                if (homeShell != null) homeShell.refreshApps();
            } else if (switched) {
                rebuildForProfile(chosen);
            } else if (wasHidden && homeShell != null) {
                homeShell.refreshApps();
            }
            final boolean returnToProfilePane = editor && target != null && !fromSettings;
            final boolean restoreOpener = !returnToProfilePane && editor && !switched
                    && profileOpener != null && profileOpener.isAttachedToWindow();
            if (!returnToProfilePane && !restoreOpener && homeShell != null) homeShell.focusDefault();
            long dur = animations && !reducedMotion ? (switched ? 260L : 180L) : 0L;
            Runnable done = () -> {
                picker.animate().cancel();
                host.removeView(picker);
                if (profilePicker == picker) profilePicker = null;
                root.post(() -> {
                    if (returnToProfilePane && homeShell != null) {
                        homeShell.focusProfileEdit(chosen.id);
                    } else if (restoreOpener) {
                        profileOpener.requestFocus();
                    } else if (homeShell != null) {
                        homeShell.focusDefault();
                    } else {
                    }
                });
            };
            if (dur == 0L) done.run();
            else picker.animate().alpha(0f).setDuration(dur).setInterpolator(HomeTheme.EASE).withEndAction(done).start();
        });
        profilePicker.setMotionEnabled(animations && !reducedMotion);
        profilePicker.setOnCancel(() -> {
            final ProfilePicker picker = profilePicker;
            if (picker == null) return;
            root.setDescendantFocusability(focusability);
            long dur = animations && !reducedMotion ? 180L : 0L;
            Runnable done = () -> {
                host.removeView(picker);
                if (profilePicker == picker) profilePicker = null;
                root.post(() -> {
                    if (editor && target != null && !fromSettings && homeShell != null) {
                        homeShell.focusProfileEdit(target.id);
                    } else if (profileOpener != null && profileOpener.isAttachedToWindow() && profileOpener.isFocusable()) {
                        profileOpener.requestFocus();
                    } else if (homeShell != null) homeShell.focusDefault();
                });
            };
            if (dur == 0L) done.run();
            else picker.animate().alpha(0f).setDuration(dur).setInterpolator(HomeTheme.EASE).withEndAction(done).start();
        });
        profilePicker.setOnSettingsReturn(saved -> {
            final ProfilePicker picker = profilePicker;
            if (picker == null) return;
            root.setDescendantFocusability(focusability);
            if (saved != null) {
                if (loadedProfileId != null && loadedProfileId.equals(saved.id)) applyProfile();
                returnProfileId = saved.id;
                returnProfileRow = -1;
                returnProfileEdit = target != null;
            }
            pendingPickerCleanup = () -> {
                if (picker.getParent() instanceof ViewGroup) ((ViewGroup) picker.getParent()).removeView(picker);
                if (profilePicker == picker) profilePicker = null;
            };
            if (!isFinishing() && !isDestroyed() && openPopup == null) {
                if (homeShell != null) openSettingsSubpage(HomeShell.SUB_PROFILES);
                else showSettingsPanel(profilesRowIndex, false, true);
            } else {
                clearPendingPickerCleanup();
            }
        });
        profilePicker.setOnManageAccounts(() -> {
            final ProfilePicker picker = profilePicker;
            if (picker == null) return;
            root.setDescendantFocusability(focusability);
            host.removeView(picker);
            profilePicker = null;
            root.post(() -> {
                if (!isFinishing() && !isDestroyed()) {
                    panelOpener = (profileOpener != null && profileOpener.isAttachedToWindow()) ? profileOpener : null;
                    if (homeShell != null) openSettingsSubpage(HomeShell.SUB_PROFILES);
                    else showSettingsPanel(profilesRowIndex, false, true);
                }
            });
        });
        host.addView(profilePicker, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (editor) profilePicker.startEdit(target, returnToSettings);
        else profilePicker.start(atLaunch);
        if (closingPopup != null) {
            final ProfilePicker added = profilePicker;
            added.post(() -> {
                if (openPopup == closingPopup) closePopup(closingPopup);
            });
        }
    }

    /** Home with another profile's arrangement of the apps (and its shortcuts from the library), in place. */
    private void rebuildForProfile(Profiles.Profile p) {
        loadedProfileId = p.id;
        Order saved = Order.load(Order.file(this));
        adapter.setSavedOrder(Order.ranks(saved, dockApps), Order.docked(saved, dockApps));
        adapter.setProfileHidden(Profiles.hidden(this, p.id));
        reloadApps(true, true, true);
    }

    /** Switch to a profile from Settings, without the picker. */
    private void switchProfile(Profiles.Profile p) {
        Profiles.setActive(this, p.id);
        applyProfile();
        if (loadedProfileId != null && !loadedProfileId.equals(p.id)) rebuildForProfile(p);
    }

    // ---- Settings: manage profiles --------------------------------------------------------------------------------
    private int profilesSettingsIndex = -1;
    private int profilesListReturnIndex = -1;
    private int profileActionsReturnIndex = -1;

    /** The people of this TV: pick one to switch to, edit or delete, or add another. */
    private void fillProfileRows(View panel, PopupWindow popup) {
        LinearLayout rows = panel.findViewById(R.id.rows);
        final int h = Math.round(64 * density);
        if (pageReturnIndex >= 0 && profilesListReturnIndex < 0) profilesListReturnIndex = pageReturnIndex;
        if (((SidePopup) popup).directTitle == null) {
            ((SidePopup) popup).backHandler = () -> {
                ((SidePopup) popup).backHandler = null;
                pageReturnIndex = profilesSettingsIndex;
                swapPanelContent(panel, getString(R.string.settings), false, () -> fillSettingsRows(panel, popup));
            };
        } else {
            ((SidePopup) popup).backHandler = null;
        }
        Profiles.Profile active = Profiles.active(this);
        List<Profiles.Profile> allProfiles = Profiles.list(this);
        for (int i = 0; i < allProfiles.size(); i++) {
            Profiles.Profile p = allProfiles.get(i);
            final int rowIdx = i;
            View row = addMenuRow(rows, popup, R.drawable.ic_menu_person, p.name, () -> {
                profilesListReturnIndex = rowIdx;
                pageReturnIndex = rowIdx;
                ((LauncherSettingsPanel) panel).setFallbackPage(
                        R.drawable.ic_tile_account, getString(R.string.profile_actions_hint));
                swapPanelContent(panel, p.name, true, () -> fillProfileActions(panel, popup, p));
            }, false);
            row.setTag(R.id.profile_row_id, p.id);
            ImageView icon = row.findViewById(R.id.icon);
            icon.setImageTintList(null);
            icon.setImageDrawable(Profiles.loadAvatarDrawable(this, p, (int) (44 * density)));
            row.getLayoutParams().height = h;
            String email = p.id.startsWith("google:") ? p.id.substring("google:".length()) : "";
            if (active != null && active.id.equals(p.id)) {
                setRowStatus(row, email.isEmpty() ? getString(R.string.profile_current) : email + " · " + getString(R.string.profile_current));
            } else if (!email.isEmpty()) {
                setRowStatus(row, email);
            }
        }
        final int addRowIdx = allProfiles.size();
        View add = addMenuRow(rows, popup, R.drawable.ic_menu_add, getString(R.string.profile_add), () -> {
            returnProfileRow = addRowIdx;
            returnProfileId = null;
            returnProfileEdit = false;
            showProfilePicker(true, null, false, true);
        }, false);
        add.getLayoutParams().height = h;
    }

    private void openAddLocalProfile() {
        showProfilePicker(true, null, false, false);
    }

    private void openEditLocalProfile(Profiles.Profile profile) {
        showProfilePicker(true, profile, false, false);
    }

    private static final int REQ_WIFI_NAME = 9102;
    private static final String PREF_WIFI_LOC_ASKED = "wifi_loc_asked";

    private boolean pendingNetworkOpen;

    private boolean requestWifiNamePermission() {
        if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            android.content.SharedPreferences sp = getSharedPreferences(Config.SETTINGS_NAME, MODE_PRIVATE);
            if (sp.getBoolean(PREF_WIFI_LOC_ASKED, false)) {
                return true;
            }
            sp.edit().putBoolean(PREF_WIFI_LOC_ASKED, true).apply();
            pendingNetworkOpen = true;
            requestPermissions(new String[]{android.Manifest.permission.ACCESS_COARSE_LOCATION,
                    android.Manifest.permission.ACCESS_FINE_LOCATION}, REQ_WIFI_NAME);
            return false;
        }
        return true;
    }

    @Override public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                                    @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_WIFI_NAME) {
            if (homeShell != null) homeShell.refreshStatus();
            handler.post(() -> {
                if (!pendingNetworkOpen) return;
                pendingNetworkOpen = false;
                if (!isFinishing() && !isDestroyed()) openNetworkPill();
            });
        }
    }

    /** Every app of the TV, ticked when this person sees it on Home. */
    private void fillProfileApps(View panel, PopupWindow popup, Profiles.Profile p) {
        LinearLayout rows = panel.findViewById(R.id.rows);
        final int h = Math.round(64 * density);
        ((SidePopup) popup).backHandler = () -> {
            pageReturnIndex = profileActionsReturnIndex;
            Profiles.Profile now = Profiles.active(this);
            if (now != null && now.id.equals(p.id)) {   // the person in use changed what they see: Home follows
                adapter.setProfileHidden(Profiles.hidden(this, p.id));
                reloadApps(true, true, false);
            }
            ((LauncherSettingsPanel) panel).setFallbackPage(
                    R.drawable.ic_tile_account, getString(R.string.profile_actions_hint));
            swapPanelContent(panel, p.name, false, () -> fillProfileActions(panel, popup, p));
        };
        PackageManager pm = getPackageManager();
        java.util.Map<String, String> apps = new java.util.TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (String category : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            for (ResolveInfo ri : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(category), 0)) {
                String pkg = ri.activityInfo.packageName;
                if (pkg.equals(getPackageName()) || !seen.add(pkg)) continue;
                String label = String.valueOf(ri.loadLabel(pm));
                while (apps.containsKey(label)) label = label + " ";
                apps.put(label, pkg);
            }
        }
        java.util.Set<String> hidden = Profiles.hidden(this, p.id);
        for (java.util.Map.Entry<String, String> a : apps.entrySet()) {
            final String pkg = a.getValue();
            final View[] self = new View[1];
            self[0] = addMenuRow(rows, popup, 0, a.getKey().trim(), () -> {
                boolean nowHidden = !Profiles.hidden(this, p.id).contains(pkg);
                Profiles.setHidden(this, p.id, pkg, nowHidden);
                self[0].findViewById(R.id.check).setVisibility(nowHidden ? View.GONE : View.VISIBLE);
            }, false);
            self[0].getLayoutParams().height = h;
            if (!hidden.contains(pkg)) self[0].findViewById(R.id.check).setVisibility(View.VISIBLE);
        }
    }

    private void fillProfileActions(View panel, PopupWindow popup, Profiles.Profile p) {
        LinearLayout rows = panel.findViewById(R.id.rows);
        final int h = Math.round(64 * density);
        final Runnable backToList = () -> {
            CharSequence parentTitle = ((SidePopup) popup).directTitle;
            pageReturnIndex = profilesListReturnIndex;
            ((LauncherSettingsPanel) panel).setFallbackPage(
                    R.drawable.ic_tile_account, getString(R.string.profiles_hint));
            swapPanelContent(panel, parentTitle != null ? parentTitle.toString() : getString(R.string.manage_accounts),
                    false, () -> fillProfileRows(panel, popup));
        };
        ((SidePopup) popup).backHandler = backToList;
        Profiles.Profile active = Profiles.active(this);
        boolean isActive = active != null && active.id.equals(p.id);
        String email = p.id.startsWith("google:") ? p.id.substring("google:".length()) : "";
        if (!isActive) {
            addMenuRow(rows, popup, R.drawable.ic_menu_person, getString(R.string.profile_switch_to, p.name), () -> switchProfile(p))
                    .getLayoutParams().height = h;
        }

        View editRow = addMenuRow(rows, popup, R.drawable.ic_settings, getString(R.string.profile_edit_one), () -> {
            returnProfileId = p.id;
            returnProfileRow = -1;
            returnProfileEdit = true;
            showProfilePicker(true, p, false, true);
        }, false);
        editRow.setTag(R.id.profile_edit_row, Boolean.TRUE);
        editRow.getLayoutParams().height = h;
        if (!Profiles.isMain(this, p.id)) {
            // The first profile has every app; the others choose which ones they see.
            final View[] appsRef = new View[1];
            appsRef[0] = addMenuRow(rows, popup, R.drawable.ic_apps, getString(R.string.profile_apps), () -> {
                profileActionsReturnIndex = rows.indexOfChild(appsRef[0]);
                ((LauncherSettingsPanel) panel).setFallbackPage(
                        R.drawable.ic_apps, getString(R.string.profile_apps_hint));
                swapPanelContent(panel, getString(R.string.profile_apps), true, () -> fillProfileApps(panel, popup, p));
            }, false);
            appsRef[0].getLayoutParams().height = h;
            int hiddenCount = Profiles.hidden(this, p.id).size();
            if (hiddenCount > 0) setRowStatus(appsRef[0], String.valueOf(hiddenCount));
        }
        if (Profiles.list(this).size() > 1) {
            final View[] delRef = new View[1];
            delRef[0] = addMenuRow(rows, popup, R.drawable.ic_menu_delete, getString(R.string.profile_delete), () -> {
                profileActionsReturnIndex = rows.indexOfChild(delRef[0]);
                ((LauncherSettingsPanel) panel).setFallbackPage(
                        R.drawable.ic_menu_delete, getString(R.string.profile_delete_confirm_hint, p.name));
                swapPanelContent(panel, getString(R.string.profile_delete), true,
                        () -> fillProfileDeleteConfirm(panel, popup, p, backToList));
            }, false);
            delRef[0].getLayoutParams().height = h;
        }
    }

    private void fillProfileDeleteConfirm(View panel, PopupWindow popup, Profiles.Profile p, Runnable backToList) {
        LinearLayout rows = panel.findViewById(R.id.rows);
        final int h = Math.round(64 * density);
        final Runnable backToActions = () -> {
            pageReturnIndex = profileActionsReturnIndex;
            ((LauncherSettingsPanel) panel).setFallbackPage(
                    R.drawable.ic_tile_account, getString(R.string.profile_actions_hint));
            swapPanelContent(panel, p.name, false, () -> fillProfileActions(panel, popup, p));
        };
        ((SidePopup) popup).backHandler = backToActions;
        addMenuRow(rows, popup, 0, getString(R.string.profile_delete_cancel), backToActions, false)
                .getLayoutParams().height = h;
        addMenuRow(rows, popup, R.drawable.ic_menu_delete, getString(R.string.profile_delete), () -> {
            Profiles.delete(this, p.id);
            Profiles.Profile now = Profiles.active(this);
            if (now != null && loadedProfileId != null && !loadedProfileId.equals(now.id)) {
                applyProfile();
                rebuildForProfile(now);
            }
            profilesListReturnIndex = Math.max(0, Math.min(profilesListReturnIndex, Profiles.list(this).size() - 1));
            backToList.run();
        }, false).getLayoutParams().height = h;
    }

    private AudioOutput audioOutput;
    /** The Audio output list while it is on screen (so a connection coming or going can update it), else null. */
    private View audioPanel;
    private PopupWindow audioPopup;

    /** The Bluetooth audio state changed: refresh the list if it is showing. */
    private void onAudioChanged() {
        if (audioPanel != null) root.post(this::refreshAudioRows);
    }

    /** Audio output: the TV speaker and each paired Bluetooth audio device, a tick on the one in use. */
    private void fillAudioRows(View panel, PopupWindow popup) {
        audioPanel = panel;
        audioPopup = popup;
        final Runnable back = () -> {
            ((SidePopup) popup).backHandler = null;
            audioPanel = null;
            swapPanelContent(panel, getString(R.string.settings), false, () -> fillSettingsRows(panel, popup));
        };
        ((SidePopup) popup).backHandler = back;
        buildAudioRows(panel, popup);
    }

    /** Devices that were asked to connect and have not answered yet (by address), so their row says "Connecting…". */
    private final java.util.Set<String> audioPending = new java.util.HashSet<>();

    private void buildAudioRows(View panel, PopupWindow popup) {
        LinearLayout rows = panel.findViewById(R.id.rows);
        List<AudioOutput.Sink> sinks = audioOutput.sinks();
        // The one in use first, then the other saved devices, each by name.
        java.util.Collections.sort(sinks, (x, y) -> {
            if (x.connected() != y.connected()) return x.connected() ? -1 : 1;
            return x.name.compareToIgnoreCase(y.name);
        });
        boolean anyOn = false;
        for (AudioOutput.Sink s : sinks) anyOn |= s.connected();
        final int rowHeight = Math.round(64 * density);

        // The TV's own speaker: always there, and what the sound uses whenever no device is connected.
        View tv = addMenuRow(rows, popup, R.drawable.ic_menu_speaker, getString(R.string.audio_tv_speaker), () -> {
            audioPending.clear();
            if (!audioOutput.useTv()) Toast.makeText(this, R.string.audio_failed, Toast.LENGTH_SHORT).show();
            root.postDelayed(this::refreshAudioRows, 500);
        }, false);
        tv.getLayoutParams().height = rowHeight;
        setRowStatus(tv, getString(R.string.audio_builtin));
        if (!anyOn) {
            tv.findViewById(R.id.check).setVisibility(View.VISIBLE);
            tv.setTag(R.id.check, Boolean.TRUE);
        }

        // Saved Bluetooth devices. One that is switched off or out of range says so, and trying it says why it failed.
        for (AudioOutput.Sink s : sinks) {
            final String address = s.device.getAddress();
            View row = addMenuRow(rows, popup, R.drawable.ic_menu_bluetooth, s.name, () -> {
                if (!audioOutput.useBluetooth(s)) {
                    Toast.makeText(this, R.string.audio_failed, Toast.LENGTH_SHORT).show();
                } else if (!s.connected()) {
                    audioPending.add(address);
                    // No answer in 12 seconds: it is off, or too far. Say so and keep the sound on the TV.
                    root.postDelayed(() -> {
                        if (!audioPending.remove(address)) return;
                        for (AudioOutput.Sink now : audioOutput.sinks()) {
                            if (now.device.getAddress().equals(address) && !now.connected()) {
                                audioOutput.cancel(now.device);
                                Toast.makeText(this, getString(R.string.audio_connect_failed, now.name), Toast.LENGTH_LONG).show();
                            }
                        }
                        root.postDelayed(this::refreshAudioRows, 400);
                    }, 12000);
                }
                root.postDelayed(this::refreshAudioRows, 500);
            }, false);
            row.getLayoutParams().height = rowHeight;
            if (s.connected()) {
                audioPending.remove(address);
                int battery = s.battery();
                setRowStatus(row, battery < 0 ? getString(R.string.audio_connected)
                        : getString(R.string.audio_connected_battery, battery));
                row.findViewById(R.id.check).setVisibility(View.VISIBLE);
                row.setTag(R.id.check, Boolean.TRUE);
            } else if (s.connecting() || audioPending.contains(address)) {
                setRowStatus(row, getString(R.string.audio_connecting));
            } else {
                setRowStatus(row, getString(R.string.audio_not_connected));
            }
        }

        // Nothing saved, or a new one to save: Bluetooth settings (the pairing itself is the TV's own screen).
        View add = addMenuRow(rows, popup, R.drawable.ic_menu_bluetooth, getString(R.string.audio_add), () -> {
            openSlidingFromPanel(popup, pairingIntent());
        }, false);
        add.getLayoutParams().height = rowHeight;
        setRowStatus(add, getString(audioOutput.bluetoothOn() ? R.string.audio_add_hint : R.string.audio_bt_off));
    }

    /**
     * The TV's "add an accessory" screen, where a speaker or headphones is paired. Android TV answers
     * CONNECT_INPUT for it (the standard Bluetooth settings action has no handler on these TVs); where nothing does,
     * the TV's Settings opens instead.
     */
    private Intent pairingIntent() {
        for (String action : new String[]{"com.google.android.intent.action.CONNECT_INPUT",
                Settings.ACTION_BLUETOOTH_SETTINGS, "android.settings.CONTROLLERS_SETTINGS"}) {
            Intent pair = new Intent(action);
            ResolveInfo resolved = getPackageManager().resolveActivity(pair, PackageManager.MATCH_DEFAULT_ONLY);
            if (resolved != null && !resolved.activityInfo.name.contains("CTSDummy")) return pair;
        }
        return systemIntent(Settings.ACTION_SETTINGS);
    }

    private void setRowStatus(View row, CharSequence text) {
        TextView status = row.findViewById(R.id.status);
        status.setText(text);
        status.setVisibility(View.VISIBLE);
        if (openPopup != null && openPopup.getContentView() instanceof LauncherSettingsPanel) {
            ((LauncherSettingsPanel) openPopup.getContentView()).updateDetail(row);
        }
    }

    /** Rebuilds the open Audio output list in place, keeping the focus on the same row number. */
    private void refreshAudioRows() {
        final View panel = audioPanel;
        final PopupWindow popup = audioPopup;
        if (panel == null || popup == null || !popup.isShowing()) return;
        LinearLayout rows = panel.findViewById(R.id.rows);
        int focused = -1;
        for (int i = 0; i < rows.getChildCount(); i++) if (rows.getChildAt(i).hasFocus()) focused = i;
        rows.removeAllViews();
        View highlight = panel.findViewById(R.id.highlight);
        highlight.animate().cancel();
        highlight.setTag(R.id.rowsHost, null);
        buildAudioRows(panel, popup);
        View target = rows.getChildAt(Math.max(0, Math.min(focused < 0 ? 0 : focused, rows.getChildCount() - 1)));
        if (target != null) target.requestFocus();
    }

    /** Home language: System default, English, Tamil. Back returns to the Settings list inside the same panel. */
    private int aboutSettingsIndex = -1;
    private int aboutReturnIndex = -1;

    private boolean isTamilLocale() {
        return getResources().getConfiguration().getLocales().get(0).getLanguage().equals("ta");
    }

    private String specialVendorTitle() {
        return getString(R.string.settings_vendor_title);
    }

    private void fillSpecialAccessRows(View panel, PopupWindow popup) {
        LinearLayout rows = panel.findViewById(R.id.rows);
        final int h = Math.round(64 * density);
        final String mainTitle = getString(R.string.settings_special_access);
        ((SidePopup) popup).backHandler = null;

        List<SpecialSettings.Entry> entries = new java.util.ArrayList<>(SpecialSettings.availableSpecial(this));
        entries.addAll(SpecialSettings.availableVendor(this));
        for (SpecialSettings.Entry entry : entries) {
            final int rowIdx = rows.getChildCount();
            final String eTitle = entry.title(this);
            final String eDesc = entry.desc(this);
            if (entry.needsPackageUri) {
                View row = addMenuRow(rows, popup, entry.iconRes, eTitle, () -> {
                    specialMainReturnIndex = rowIdx;
                    hostedSpecialSub = 2;
                    ((LauncherSettingsPanel) panel).setFallbackPage(entry.iconRes, eDesc);
                    swapPanelContent(panel, eTitle, true, () -> fillAllFilesAppsRows(panel, popup));
                }, false);
                row.getLayoutParams().height = h;
                row.setContentDescription(eDesc);
            } else {
                View row = addMenuRow(rows, popup, entry.iconRes, eTitle, () -> {
                    openSlidingFromPanel(popup, SpecialSettings.intentFor(entry));
                }, false);
                row.getLayoutParams().height = h;
                row.setContentDescription(eDesc);
            }
        }
        if (rows.getChildCount() == 0) {
            View empty = addMenuRow(rows, popup, R.drawable.ic_menu_info,
                    getString(R.string.not_available), () -> closePopup(popup), false);
            empty.getLayoutParams().height = h;
        }
        ((SidePopup) popup).directTitle = mainTitle;
    }

    private void fillVendorSettingsRows(View panel, PopupWindow popup) {
        LinearLayout rows = panel.findViewById(R.id.rows);
        final int h = Math.round(64 * density);
        final String mainTitle = getString(R.string.settings_special_access);
        ((SidePopup) popup).backHandler = () -> {
            pageReturnIndex = specialMainReturnIndex;
            ((LauncherSettingsPanel) panel).setFallbackPage(R.drawable.ic_tile_system,
                    getString(R.string.settings_special_hint));
            swapPanelContent(panel, mainTitle, false, () -> fillSpecialAccessRows(panel, popup));
        };
        for (SpecialSettings.Entry entry : SpecialSettings.availableVendor(this)) {
            View row = addMenuRow(rows, popup, entry.iconRes, entry.title(this), () -> {
                openSlidingFromPanel(popup, SpecialSettings.intentFor(entry));
            }, false);
            row.getLayoutParams().height = h;
            row.setContentDescription(entry.desc(this));
        }
    }

    private void fillAllFilesAppsRows(View panel, PopupWindow popup) {
        LinearLayout rows = panel.findViewById(R.id.rows);
        final int h = Math.round(64 * density);
        final String mainTitle = getString(R.string.settings_special_access);
        ((SidePopup) popup).backHandler = () -> {
            hostedSpecialSub = 0;
            pageReturnIndex = specialMainReturnIndex;
            ((LauncherSettingsPanel) panel).setFallbackPage(R.drawable.ic_tile_system,
                    getString(R.string.settings_special_hint));
            swapPanelContent(panel, mainTitle, false, () -> fillSpecialAccessRows(panel, popup));
        };
        List<SpecialSettings.AppTarget> apps = SpecialSettings.allFilesApps(this);
        for (SpecialSettings.AppTarget target : apps) {
            View row = addMenuRow(rows, popup, R.drawable.ic_tile_apps, target.label, () -> {
                openSlidingFromPanel(popup, SpecialSettings.allFilesIntent(target.packageName));
            }, false);
            row.getLayoutParams().height = h;
            setRowStatus(row, target.packageName);
        }
        if (apps.isEmpty()) {
            View empty = addMenuRow(rows, popup, R.drawable.ic_menu_info,
                    getString(R.string.special_all_files_empty),
                    () -> ((SidePopup) popup).backHandler.run(), false);
            empty.getLayoutParams().height = h;
        }
    }

    private void fillAboutRows(View panel, PopupWindow popup) {
        LinearLayout rows = panel.findViewById(R.id.rows);
        final int h = Math.round(64 * density);
        final Runnable backToSettings = () -> {
            ((SidePopup) popup).backHandler = null;
            pageReturnIndex = aboutSettingsIndex;
            swapPanelContent(panel, getString(R.string.settings), false, () -> fillSettingsRows(panel, popup));
        };
        ((SidePopup) popup).backHandler = backToSettings;

        String version = BuildConfig.VERSION_NAME;
        final View[] appRowRef = new View[1];
        appRowRef[0] = addMenuRow(rows, popup, R.drawable.ic_menu_info, getString(R.string.about_app_title), () -> {
            aboutReturnIndex = rows.indexOfChild(appRowRef[0]);
            pageReturnIndex = -1;
            swapPanelContent(panel, getString(R.string.about_app_title), true, () -> fillAboutAppFacts(panel, popup));
        }, false);
        appRowRef[0].getLayoutParams().height = h;
        setRowStatus(appRowRef[0], getString(R.string.about_version, version));

        final View[] devRowRef = new View[1];
        devRowRef[0] = addMenuRow(rows, popup, R.drawable.ic_menu_person, getString(R.string.about_from), () -> {
            aboutReturnIndex = rows.indexOfChild(devRowRef[0]);
            pageReturnIndex = -1;
            swapPanelContent(panel, getString(R.string.about_from), true, () -> fillDeveloperRows(panel, popup));
        }, false);
        devRowRef[0].getLayoutParams().height = h;
        setRowStatus(devRowRef[0], getString(R.string.about_designer_value));

        final View[] privacyRowRef = new View[1];
        privacyRowRef[0] = addMenuRow(rows, popup, R.drawable.ic_menu_privacy, getString(R.string.legal_privacy_title), () -> {
            aboutReturnIndex = rows.indexOfChild(privacyRowRef[0]);
            pageReturnIndex = -1;
            swapPanelContent(panel, getString(R.string.legal_privacy_title), true, () -> fillLegalRows(panel, popup,
                    new String[][]{
                            {getString(R.string.legal_privacy_local_h), getString(R.string.legal_privacy_local_b)},
                            {getString(R.string.legal_privacy_ads_h), getString(R.string.legal_privacy_ads_b)},
                            {getString(R.string.legal_privacy_updates_h), getString(R.string.legal_privacy_updates_b)},
                    }));
        }, false);
        privacyRowRef[0].getLayoutParams().height = h;

        final View[] termsRowRef = new View[1];
        termsRowRef[0] = addMenuRow(rows, popup, R.drawable.ic_menu_terms, getString(R.string.legal_terms_title), () -> {
            aboutReturnIndex = rows.indexOfChild(termsRowRef[0]);
            pageReturnIndex = -1;
            swapPanelContent(panel, getString(R.string.legal_terms_title), true, () -> fillLegalRows(panel, popup,
                    new String[][]{
                            {getString(R.string.legal_terms_use_h), getString(R.string.legal_terms_use_b)},
                            {getString(R.string.legal_terms_warranty_h), getString(R.string.legal_terms_warranty_b)},
                    }));
        }, false);
        termsRowRef[0].getLayoutParams().height = h;

        final View[] ossRowRef = new View[1];
        ossRowRef[0] = addMenuRow(rows, popup, R.drawable.ic_menu_code, getString(R.string.legal_oss_title), () -> {
            aboutReturnIndex = rows.indexOfChild(ossRowRef[0]);
            pageReturnIndex = -1;
            swapPanelContent(panel, getString(R.string.legal_oss_title), true, () -> fillLegalRows(panel, popup,
                    new String[][]{
                            {"Material Symbols Rounded", "Google · Apache License 2.0"},
                            {"AndroidX", "Apache License 2.0 — The Android Open Source Project."},
                            {"Elvan Sans", "Custom Tamil + Latin typography by IraPs Ondru."},
                    }));
        }, false);
        ossRowRef[0].getLayoutParams().height = h;
    }

    private void fillUpdatePage(View panel, PopupWindow popup) {
        LinearLayout rows = panel.findViewById(R.id.rows);
        String version = BuildConfig.VERSION_NAME;
        boolean play = AppUpdateChecker.isPlayStoreChannel(this);
        class UpdateAction implements Runnable {
            View row;
            AppUpdateChecker.Result release;
            boolean busy;

            void status(String text) {
                if (row.getParent() == rows) {
                    setRowStatus(row, text);
                    ((LauncherSettingsPanel) panel).updateDetail(row);
                }
            }

            @Override public void run() {
                if (busy) return;
                if (play) {
                    open(new Intent(Intent.ACTION_VIEW,
                            android.net.Uri.parse("market://details?id=" + getPackageName()))
                            .setPackage("com.android.vending"));
                    return;
                }
                busy = true;
                AppUpdateChecker.Result ready = release;
                status(ready == null ? getString(R.string.about_update_checking)
                        : getString(R.string.about_update_downloading, ready.versionName, 0));
                new Thread(() -> {
                    try {
                        if (ready == null) {
                            AppUpdateChecker.Result result = AppUpdateChecker.check(MainActivity.this);
                            runOnUiThread(() -> checked(result));
                        } else {
                            boolean launched = AppUpdateChecker.downloadAndInstall(MainActivity.this, ready.apkUrl,
                                    pct -> runOnUiThread(() -> status(getString(R.string.about_update_downloading,
                                            ready.versionName, pct))));
                            runOnUiThread(() -> {
                                busy = false;
                                status(getString(launched ? R.string.about_update_installing : R.string.about_update_permission));
                            });
                        }
                    } catch (Exception failure) {
                        String reason = failure.getMessage();
                        if (reason == null || reason.trim().isEmpty()) {
                            reason = failure.getClass().getSimpleName();
                        }
                        final String displayReason = reason;
                        runOnUiThread(() -> {
                            busy = false;
                            status(getString(R.string.about_update_error, displayReason));
                        });
                    }
                }, "launcher-update").start();
            }

            void checked(AppUpdateChecker.Result result) {
                busy = false;
                if (row.getParent() != rows) return;
                if (!result.newer) {
                    status(getString(R.string.about_update_latest, version));
                } else if (result.apkUrl == null || result.apkUrl.isEmpty()) {
                    status(getString(R.string.update_no_file, result.versionName));
                } else {
                    release = result;
                    ((TextView) row.findViewById(R.id.title)).setText(getString(R.string.update_install, result.versionName));
                    if (!result.notes.isEmpty()) row.setContentDescription(result.notes.replace("### ", ""));
                    status(getString(R.string.about_update_available, result.versionName));
                }
            }
        }
        UpdateAction action = new UpdateAction();
        action.row = addMenuRow(rows, popup, R.drawable.ic_tile_update,
                getString(play ? R.string.update_play : R.string.update_check), action, false);
        action.row.getLayoutParams().height = Math.round(64 * density);
        View versionRow = addMenuRow(rows, popup, R.drawable.ic_tile_about,
                getString(R.string.fact_version), () -> {}, false);
        versionRow.getLayoutParams().height = Math.round(64 * density);
        setRowStatus(versionRow, getString(R.string.about_update_ready, version, AppUpdateChecker.sourceLabel(this)));
        versionRow.setContentDescription(getString(R.string.fact_package) + "\n" + getPackageName()
                + "\n\n" + getString(R.string.fact_build) + "\n" + BuildConfig.VERSION_CODE);
        if (play) action.status(getString(R.string.about_update_play, version));
        else action.run();
    }

    private void fillAboutAppFacts(View panel, PopupWindow popup) {
        LinearLayout rows = panel.findViewById(R.id.rows);
        final int h = Math.round(64 * density);
        ((SidePopup) popup).backHandler = () -> {
            pageReturnIndex = aboutReturnIndex;
            swapPanelContent(panel, getString(R.string.about_title), false, () -> fillAboutRows(panel, popup));
        };
        int[] icons = {
                R.drawable.ic_menu_info,
                R.drawable.ic_menu_code,
                R.drawable.ic_apps,
                R.drawable.ic_menu_update,
                R.drawable.ic_menu_person,
        };
        String[][] facts = {
                {getString(R.string.fact_version), BuildConfig.VERSION_NAME},
                {getString(R.string.fact_build), String.valueOf(BuildConfig.VERSION_CODE)},
                {getString(R.string.fact_package), getPackageName()},
                {getString(R.string.fact_source), AppUpdateChecker.sourceLabel(this)},
                {getString(R.string.about_designer), getString(R.string.about_designer_value)},
        };
        for (int i = 0; i < facts.length; i++) {
            String[] f = facts[i];
            View row = addMenuRow(rows, popup, icons[i], f[0], () -> {}, false);
            row.getLayoutParams().height = h;
            row.setContentDescription(f[1]);
        }
    }

    private void fillDeveloperRows(View panel, PopupWindow popup) {
        fillLegalRows(panel, popup, new String[][]{
                {getString(R.string.about_designer), getString(R.string.about_designer_value)},
                {getString(R.string.about_from), getString(R.string.about_dev_bio)},
        });
    }

    private void fillLegalRows(View panel, PopupWindow popup, String[][] sections) {
        LinearLayout rows = panel.findViewById(R.id.rows);
        ((SidePopup) popup).backHandler = () -> {
            pageReturnIndex = aboutReturnIndex;
            swapPanelContent(panel, getString(R.string.about_title), false, () -> fillAboutRows(panel, popup));
        };
        for (String[] sec : sections) {
            View row = addMenuRow(rows, popup, 0, sec[0], () -> {}, false);
            row.getLayoutParams().height = Math.round(64 * density);
            row.setContentDescription(sec[1]);
        }
    }

    private void fillLanguageRows(View panel, PopupWindow popup) {
        LinearLayout rows = panel.findViewById(R.id.rows);
        final Runnable back = () -> {
            ((SidePopup) popup).backHandler = null;
            swapPanelContent(panel, getString(R.string.settings), false, () -> fillSettingsRows(panel, popup));
        };
        ((SidePopup) popup).backHandler = back;
        String current = LocaleHelper.getLanguage(this);
        String[] codes = {"system", "ta", "ta-Latn", "en"};
        String[] labels = {getString(R.string.language_system_default), getString(R.string.language_tamil),
                getString(R.string.language_thamizh), getString(R.string.language_english)};
        String[] subs = {getString(R.string.language_sub_system), getString(R.string.language_sub_tamil),
                getString(R.string.language_sub_thamizh), getString(R.string.language_sub_english)};
        String activeSummary = getString(R.string.language_summary_head) + "\n" + currentLanguageDisplay(current, labels);
        for (int i = 0; i < codes.length; i++) {
            final String code = codes[i];
            View row = addMenuRow(rows, popup, 0, labels[i], () -> {
                if (code.equals(LocaleHelper.getLanguage(this))) return;
                applyLanguage(code);
                refreshLanguagePanel(panel, popup);
            }, false);
            row.getLayoutParams().height = Math.round(64 * density);
            setRowStatus(row, subs[i]);
            row.setContentDescription(activeSummary);
            if (code.equals(current)) {
                row.findViewById(R.id.check).setVisibility(View.VISIBLE);
                row.setTag(R.id.check, Boolean.TRUE);
            }
        }
    }

    private static String currentLanguageDisplay(String code, String[] labels) {
        if ("ta".equals(code)) return labels[1];
        if ("ta-Latn".equals(code)) return labels[2];
        if ("en".equals(code)) return labels[3];
        return labels[0];
    }

    /**
     * Switches the launcher's language where it stands: the screen is not rebuilt, so nothing moves, the focus stays
     * and the open panel stays open. The saved choice is what the next start reads (LocaleHelper.wrap).
     */
    private void applyLanguage(String code) {
        LocaleHelper.setLanguage(this, code);
        appliedLang = code;
        java.util.Locale locale = "system".equals(code) || code.isEmpty()
                ? android.content.res.Resources.getSystem().getConfiguration().getLocales().get(0)
                : LocaleHelper.getLocaleForTag(code);
        java.util.Locale.setDefault(locale);
        android.content.res.Configuration config = new android.content.res.Configuration(getResources().getConfiguration());
        config.setLocales(new android.os.LocaleList(locale));
        getResources().updateConfiguration(config, getResources().getDisplayMetrics());
        // The texts that are set once, at start, in the layout or in code.
        if (homeShell != null) homeShell.syncLocale();
    }

    /** The open language list in the new language: the title and the first row's name change, the ticks move. */
    private void refreshLanguagePanel(View panel, PopupWindow popup) {
        String title = getString(R.string.language_label);
        if (popup instanceof SidePopup && ((SidePopup) popup).directTitle != null) {
            ((SidePopup) popup).directTitle = title;
        }
        ((LauncherSettingsPanel) panel).refreshLocale(title, getString(R.string.language_hint));
        LinearLayout rows = panel.findViewById(R.id.rows);
        String current = LocaleHelper.getLanguage(this);
        String[] codes = {"system", "ta", "ta-Latn", "en"};
        String[] labels = {getString(R.string.language_system_default), getString(R.string.language_tamil),
                getString(R.string.language_thamizh), getString(R.string.language_english)};
        String[] subs = {getString(R.string.language_sub_system), getString(R.string.language_sub_tamil),
                getString(R.string.language_sub_thamizh), getString(R.string.language_sub_english)};
        String activeSummary = getString(R.string.language_summary_head) + "\n" + currentLanguageDisplay(current, labels);
        for (int i = 0; i < codes.length && i < rows.getChildCount(); i++) {
            View row = rows.getChildAt(i);
            fitTv(row.findViewById(R.id.title), labels[i]);
            setRowStatus(row, subs[i]);
            row.setContentDescription(activeSummary);
            row.findViewById(R.id.check).setVisibility(codes[i].equals(current) ? View.VISIBLE : View.GONE);
            row.setTag(R.id.check, codes[i].equals(current) ? Boolean.TRUE : null);
            if (row.hasFocus()) ((LauncherSettingsPanel) panel).updateDetail(row);
        }
    }

    /**
     * Puts the digits of the time, the date's digits and the divider on one centre line, and that line level with the
     * middle of the top-bar pill. The centre comes from the digits' real height and the text baseline, not from the line
     * boxes, so it does not depend on the font: a Tamil day period or date (with its taller line box) sits the same as
     * Latin text.
     */
    private void swapPanelContent(View panel, CharSequence title, boolean forward, Runnable fill) {
        LauncherSettingsPanel settings = (LauncherSettingsPanel) panel;
        LinearLayout rows = settings.findViewById(R.id.rows);
        rows.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        rows.removeAllViews();
        settings.setPage(title);
        fill.run();
        int index = 0;
        for (int i = 0; i < rows.getChildCount(); i++) {
            if (Boolean.TRUE.equals(rows.getChildAt(i).getTag(R.id.check))) index = i;
        }
        if (!forward) {
            if (pageReturnIndex >= 0 && pageReturnIndex < rows.getChildCount()) index = pageReturnIndex;
            pageReturnIndex = -1;
        }
        rows.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        View target = rows.getChildAt(index);
        if (target != null) target.requestFocus();
    }

    /** The maker's own TV settings app, when this TV has one and it can be opened; otherwise null (no row is shown). */
    private Intent tvSettingsIntent() {
        PackageManager pm = getPackageManager();
        for (String value : getResources().getStringArray(R.array.tv_settings_components)) {
            ComponentName component = ComponentName.unflattenFromString(value);
            if (component == null) continue;
            try {
                ActivityInfo info = pm.getActivityInfo(component, 0);
                if (info.exported && info.isEnabled()) return new Intent(Intent.ACTION_MAIN).setComponent(component);
            } catch (PackageManager.NameNotFoundException ignored) {
            }
        }
        return null;
    }

    /** The side panel (panel_inputs) with its title set; its rows are added to R.id.rows. */
    private View inflateSidePanel(CharSequence title) {
        View panel = getLayoutInflater().inflate(R.layout.panel_inputs, root, false);
        ((TextView) panel.findViewById(R.id.panelTitle)).setText(title);
        return panel;
    }

    /** True for an app the owner installed (not one that came with the TV), which Uninstall can remove. */
    private boolean isRemovable(String pkg) {
        try {
            ApplicationInfo ai = getPackageManager().getApplicationInfo(pkg, 0);
            return (ai.flags & ApplicationInfo.FLAG_SYSTEM) == 0;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    /**
     * Asks about the next card that has no decision for its current signing key. One prompt at a
     * time, only over a laid out grid with window focus (not under a popup or another app), and
     * the next one follows as soon as this one is answered. Nothing is shown until the owner says Show.
     */
    private void showCardPrompt() {
        if (!moduleCards || promptsPaused || cardPrompt != null || !hasWindowFocus() || isFinishing()) return;
        if (cards.isEmpty() || !CardFeature.working()) return;
        CardFeature.run(() -> {
            showCardPromptNow();
            return null;
        }, null);
    }

    private void showCardPromptNow() {
        final Cards.Card card = Cards.firstPending(cards);
        if (card == null) return;

        View panel = getLayoutInflater().inflate(R.layout.dialog_card_prompt, root, false);
        ((TextView) panel.findViewById(R.id.title)).setText(getString(R.string.card_prompt_title, card.appLabel));
        ((TextView) panel.findViewById(R.id.body)).setText(card.state == Cards.State.RESIGNED
                ? getString(R.string.card_prompt_resigned, card.appLabel)
                : card.state == Cards.State.RELABELLED
                ? getString(R.string.card_prompt_relabelled, card.appLabel)
                : getString(R.string.card_prompt_body, card.appLabel));
        TextView names = panel.findViewById(R.id.names);
        if (Cards.fold(card.label).equals(Cards.fold(card.appLabel))) names.setVisibility(View.GONE);
        else names.setText(getString(R.string.card_prompt_names, card.label, card.appLabel));
        ((TextView) panel.findViewById(R.id.identity)).setText(
                getString(R.string.card_prompt_identity, card.pkg, Cards.shortDigest(card.digest)));
        TextView keep = panel.findViewById(R.id.btnKeep);
        TextView show = panel.findViewById(R.id.btnShow);

        final Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(panel);
        dialog.setCanceledOnTouchOutside(false);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout((int) (440 * density), ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setDimAmount(0.6f);
        }
        // One decision per prompt: the buttons and Back (cancel) all end here.
        final boolean[] decided = {false};
        View.OnClickListener choose = v -> {
            if (decided[0]) return;
            decided[0] = true;
            cardPrompt = null;
            dialog.dismiss();
            decideCard(card, v.getId() == R.id.btnShow);   // guards its own card calls; the tile reload stays outside
        };
        keep.setOnClickListener(choose);
        show.setOnClickListener(choose);
        dialog.setOnCancelListener(d -> choose.onClick(keep));
        dialog.setOnDismissListener(d -> {
            if (cardPrompt == dialog) cardPrompt = null;
        });
        // Left and Right move between the two buttons; Up and Down stay put; the ends don't wrap.
        View.OnKeyListener keys = (v, keyCode, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) return true;
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) return v.getId() == R.id.btnKeep;
            return keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && v.getId() == R.id.btnShow;
        };
        keep.setOnKeyListener(keys);
        show.setOnKeyListener(keys);
        cardPrompt = dialog;
        dialog.show();
        keep.requestFocus();
    }

    /** Writes the owner's decision and rebuilds the tiles; focus is left where it is. */
    private void decideCard(Cards.Card card, boolean show) {
        boolean saved = CardFeature.run(() -> Cards.decide(Cards.storeFile(this), card, show), false);
        if (!saved) {
            Toast.makeText(this, R.string.card_not_saved, Toast.LENGTH_SHORT).show();
            promptsPaused = true;
        }
        reloadTiles();
    }

    /** Dropdown under the Settings pill (hold OK): every discovered card, its package and key; OK toggles Shown and Hidden. */
    private void showModuleCards() {
        if (cards.isEmpty() || !CardFeature.working()) {
            Toast.makeText(this, R.string.no_module_cards, Toast.LENGTH_SHORT).show();
            return;
        }
        CardFeature.run(() -> {
            showModuleCardsNow();
            return null;
        }, null);
    }

    private void showModuleCardsNow() {
        View anchor = root;
        View panel = getLayoutInflater().inflate(R.layout.popup_cards, root, false);
        LinearLayout rows = panel.findViewById(R.id.rows);
        final PopupWindow popup = glassPopup(panel, (int) (400 * density));
        List<Cards.Card> listed = new ArrayList<>(cards);
        Collections.sort(listed, Cards::byLabel);
        for (Cards.Card card : listed) {
            View row = getLayoutInflater().inflate(R.layout.item_card_row, rows, false);
            row.setTag(card.pkg);
            ((TextView) row.findViewById(R.id.title)).setText(card.label);
            TextView app = row.findViewById(R.id.app);
            if (Cards.fold(card.label).equals(Cards.fold(card.appLabel))) app.setVisibility(View.GONE);
            else app.setText(getString(R.string.card_app_name, card.appLabel));
            ((TextView) row.findViewById(R.id.pkg)).setText(card.pkg);
            ((TextView) row.findViewById(R.id.digest)).setText(Cards.longDigest(card.digest));
            final String pkg = card.pkg;
            row.setOnClickListener(v -> CardFeature.run(() -> {
                // The list stays open; the decision is for the card as it is now, not as it was listed.
                Cards.Card now = cardFor(pkg);
                if (now == null) return null;
                decideCard(now, now.state != Cards.State.SHOWN);
                // Every row, not only this one: a toggle can move another card across the limit of 8.
                updateCardStates(rows);
                return null;
            }, null));
            rows.addView(row);
        }
        updateCardStates(rows);
        // Scroll inside the panel instead of running off the bottom of a 720p screen.
        panel.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        int[] at = new int[2];
        anchor.getLocationInWindow(at);
        int room = root.getHeight() - (at[1] + anchor.getHeight()) - (int) (34 * density);
        popup.setHeight(Math.min(panel.getMeasuredHeight(), Math.max(room, (int) (120 * density))));
        // Hebrew places Settings on the left: align the outer panel inward, like its parent menu.
        dropIn(popup, panel, anchor, getResources().getBoolean(R.bool.rtl_menu_bar)
                ? Gravity.START : Gravity.END);
        rows.getChildAt(0).requestFocus();
    }

    private Cards.Card cardFor(String pkg) {
        for (Cards.Card c : cards) if (c.pkg.equals(pkg)) return c;
        return null;
    }

    /** Writes the state of every row in the Module cards list from the current card list. */
    private void updateCardStates(LinearLayout rows) {
        List<Cards.Card> drawn = Cards.shown(cards);
        for (int i = 0; i < rows.getChildCount(); i++) {
            View row = rows.getChildAt(i);
            Cards.Card card = row.getTag() instanceof String ? cardFor((String) row.getTag()) : null;
            ((TextView) row.findViewById(R.id.state)).setText(card != null ? stateText(card, drawn.contains(card)) : "");
        }
    }

    /** The row's state: a card the owner set to Shown but which is beyond the eight drawn says so. */
    private String stateText(Cards.Card card, boolean drawn) {
        switch (card.state) {
            case SHOWN:
                return getString(drawn ? R.string.card_state_shown : R.string.card_state_over_limit);
            case HIDDEN:
                return getString(R.string.card_state_hidden);
            case RESIGNED:
                return getString(R.string.card_state_new_key);
            case RELABELLED:
                return getString(R.string.card_state_new_label);
            default:
                return getString(R.string.card_state_new);
        }
    }
}
