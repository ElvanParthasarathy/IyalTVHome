package com.iyal.tv.launcher;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SoundEffectConstants;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/**
 * Thin coordinator wiring the modular TV Home components:
 *  - {@link HomeTheme}          tokens, easing curves, custom drawables
 *  - {@link HomeSpring}         single critically-damped float spring
 *  - {@link HomeHeroView}       cinema backdrop, clock/date, title slide, dots
 *  - {@link HomeNavBar}         floating dock pill, spotlight, pinned apps
 *  - {@link HomeAppsOverlay}    single shared peek strip / expanded Apps view / Your Apps & Games
 *  - {@link HomeProfilePane}    inline profile switcher & champagne focus plate
 *  - {@link HomeSettingsPane}   5x2 settings card grid
 *  - {@link HomeInputsPane}     inline Inputs pane matching Apps hero, spotlight & per-type details
 *  - {@link HomeOptionsDrawer}  right-edge options menu
 */
final class HomeShell {
    static final int SUB_AUDIO = 1;
    static final int SUB_REMAP = 2;
    static final int SUB_PROFILES = 3;
    static final int SUB_LANGUAGE = 4;
    static final int SUB_UPDATE = 5;
    static final int SUB_ABOUT = 6;
    static final int SUB_SPECIAL = 7;

    static final class NetworkState {
        final boolean online;
        final boolean ethernet;
        final boolean wifi;
        final String label;

        NetworkState(boolean online, boolean ethernet, boolean wifi, String label) {
            this.online = online;
            this.ethernet = ethernet;
            this.wifi = wifi;
            this.label = label;
        }
    }

    interface Actions {
        void onSwitchProfile(Profiles.Profile profile);
        void onEditProfile(Profiles.Profile profile);
        void onAddAccount();
        void onManageAccounts();
        void onNetwork();
        NetworkState networkState();
        void onAudioOutput();
        boolean hasInputs();
        void onInputs();
        java.util.List<HomeInputsPane.InputEntry> listInputs();
        void onGetMoreApps();
        void onSettingsSubpage(int page);
        void onSystemAction(String settingsAction);
        void onSaveOrder();
        void onAppInfo(String pkg);
        void onUninstallApp(String pkg);
    }

    private enum Mode { HOME, PROFILE, SETTINGS, INPUTS, APPS, CONTEXT }
    private enum GridReturn { STRIP, MORE_BTN, HOME_DOCK }

    private final Activity activity;
    private final AppAdapter adapter;
    private final Actions actions;
    private final HomeTheme theme;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final FrameLayout root;

    private final HomeHeroView hero;
    private final HomeNavBar navBar;
    private final HomeAppsOverlay appsOverlay;
    private final HomeContextPane contextPane;
    private final HomeProfilePane profilePane;
    private final HomeSettingsPane settingsPane;
    private final HomeInputsPane inputsPane;
    private final HomeOptionsDrawer optionsDrawer;
    private final HomeSpring spring;
    private final HomeContextRow contextRow;
    private final Runnable updateShelf = this::showShelf;

    private boolean isTamil;
    private boolean suppressingTabFocus;
    private Mode mode = Mode.HOME;
    private Mode pendingMode;
    private final Runnable pendingTabSwap = () -> {
        Mode next = pendingMode;
        pendingMode = null;
        if (next != null) setMode(next, true);
    };
    private View lastDockFocus;
    private View displayedShelfTab;
    private boolean shelfTransitionPending;
    private boolean pendingScrollReset;
    private int focusedAppIndex = 0;
    private boolean appsFromHome = false;
    private GridReturn gridReturn = GridReturn.STRIP;
    private boolean appsDirty = true;
    private boolean movingMode = false;
    private String movingKey = null;
    private int moveOrigin = -1;
    private long lastNavSoundMs = 0L;

    HomeShell(Activity activity, AppAdapter adapter, Actions actions) {
        this.activity = activity;
        this.adapter = adapter;
        this.actions = actions;
        this.theme = new HomeTheme(activity);
        this.isTamil = isTamilLocale();

        this.root = new FrameLayout(activity);
        this.root.setBackgroundColor(HomeTheme.BG_BASE);
        this.root.setClipChildren(false);
        this.root.setSoundEffectsEnabled(true);

        int dockRestY = theme.dp(HomeTheme.DOCK_REST_Y_DP);

        // 1. Hero backdrop, clock/date, title, dots
        hero = new HomeHeroView(activity, theme);
        root.addView(hero.view(), HomeTheme.matchParent());

        // 2. Inline profile switcher pane
        profilePane = new HomeProfilePane(activity, theme, new HomeProfilePane.Callbacks() {
            @Override public void onProfileSelected(Profiles.Profile profile) {
                actions.onSwitchProfile(profile);
            }
            @Override public void onEditProfile(Profiles.Profile profile) { actions.onEditProfile(profile); }
            @Override public void onAddAccount() { actions.onAddAccount(); }
            @Override public void onManageAccounts() { actions.onManageAccounts(); }
            @Override public void onItemFocused() {
                cancelTabSwap();
                if (mode == Mode.PROFILE) {
                    spring.animateTo(1f);
                    navBar.fadeSpotlightOut();
                }
            }
        });
        FrameLayout.LayoutParams ppLp = HomeTheme.matchParent();
        root.addView(profilePane.view(), ppLp);

        contextRow = new HomeContextRow(activity, adapter, actions);

        // 4. Settings 5x2 grid pane
        settingsPane = new HomeSettingsPane(activity, theme, new HomeSettingsPane.Callbacks() {
            @Override public void onNetwork() { actions.onNetwork(); }
            @Override public void onSystemAction(String settingsAction) { actions.onSystemAction(settingsAction); }
            @Override public void onSettingsSubpage(int page) { actions.onSettingsSubpage(page); }
            @Override public void onTileFocused() {
                cancelTabSwap();
                if (mode == Mode.SETTINGS) {
                    spring.animateTo(1f);
                    navBar.fadeSpotlightOut();
                }
            }
        });
        FrameLayout.LayoutParams ssLp = HomeTheme.matchParent();
        ssLp.topMargin = theme.dp(HomeTheme.NAV_PILL_BOTTOM_DP);
        root.addView(settingsPane.view(), ssLp);

        // 4b. Inline 5-column HDMI/Inputs grid pane matching Apps hero, spotlight & per-type details
        inputsPane = new HomeInputsPane(activity, theme, new HomeInputsPane.Callbacks() {
            @Override public java.util.List<HomeInputsPane.InputEntry> listInputs() {
                return actions.listInputs();
            }
            @Override public void onTileFocused() {
                cancelTabSwap();
                if (mode == Mode.INPUTS) {
                    spring.animateTo(1f);
                    navBar.fadeSpotlightOut();
                }
            }
        });
        root.addView(inputsPane.view(), HomeTheme.matchParent());

        // 5. Unified Apps strip & overlay (single shared layer: peeks beneath dock on Home,
        //    glides smoothly upward 64dp on Down/More Apps with ZERO swap or morph!)
        appsOverlay = new HomeAppsOverlay(activity, theme, isTamil, new HomeAppsOverlay.Callbacks() {
            @Override public void onAppFocused(int appIndex) {
                focusedAppIndex = appIndex;
                if (mode == Mode.HOME && appIndex >= 0) showHeroApp(appIndex, true);
            }
            @Override public void onAppClicked(int appIndex) { adapter.launchAt(appIndex); }
            @Override public void onAppLongClick(int appIndex) { openOptions(appIndex); }
            @Override public void onGetMoreApps() { actions.onGetMoreApps(); }
            @Override public void onFullGridChanged(boolean open) {
                navBar.view().setDescendantFocusability(open
                        ? ViewGroup.FOCUS_BLOCK_DESCENDANTS
                        : ViewGroup.FOCUS_AFTER_DESCENDANTS);
                navBar.view().setVisibility(open ? View.GONE : View.VISIBLE);
                if (open) {
                    navBar.applyActionsScroll(0f);
                    navBar.fadeSpotlightOut();
                }
            }
            @Override public void onActionScroll(float progress) {
                if (mode == Mode.APPS) {
                    navBar.applyActionsScroll(progress);
                } else {
                    navBar.applyActionsScroll(0f);
                }
            }
            @Override public void onNavFocusSound() {
                if (movingMode) return;
                playNavSound(KeyEvent.KEYCODE_DPAD_RIGHT);
            }
        });
        root.addView(appsOverlay.view(), HomeTheme.matchParent());

        // 5b. Dedicated context shelf for Wi-Fi, Bluetooth, Inputs, Pinned options & empty Recent
        //     (strictly isolated from HomeAppsOverlay / My Apps / Get More Apps).
        contextPane = new HomeContextPane(activity, theme, isTamil, new HomeContextPane.Callbacks() {
            @Override public void onAppClicked(int appIndex) { adapter.launchAt(appIndex); }
            @Override public void onAppLongClick(int appIndex) { openOptions(appIndex); }
            @Override public void onNavFocusSound() {
                if (movingMode) return;
                playNavSound(KeyEvent.KEYCODE_DPAD_RIGHT);
            }
        });
        root.addView(contextPane.view(), HomeTheme.matchParent());

        // 6. Floating minimal dock bar
        navBar = new HomeNavBar(activity, theme, isTamil, new HomeNavBar.Callbacks() {
            @Override public boolean hasInputs() { return actions.hasInputs(); }
            @Override public void onNetwork() { actions.onNetwork(); }
            @Override public void onInputs() { actions.onInputs(); }
            @Override public void onTabFocused(String kind, String title, int color, int dotIndex, View btn) {
                // Hiding or rebuilding a focused pane can give Android's first dock child temporary
                // focus. It must not schedule a Profile transition over the new pane.
                if (suppressingTabFocus) return;
                if (lastDockFocus != null && lastDockFocus != btn) {
                    // Defer until the outgoing shelf is hidden so it never snaps while visible.
                    pendingScrollReset = true;
                }
                lastDockFocus = btn;
                if ("more".equals(kind) && mode == Mode.APPS && !appsFromHome) {
                    navBar.setMoreAppsSelected(true);
                    return;
                }
                showHeroSection(title, color, dotIndex, true);
                if ("profile".equals(kind)) {
                    scheduleMode(Mode.PROFILE);
                } else if ("settings".equals(kind)) {
                    scheduleMode(Mode.SETTINGS);
                } else {
                    scheduleMode(Mode.HOME);
                }
                if (spring.target() > 0.5f) spring.animateTo(0f);
            }
            @Override public void onProfileClicked() {
                setMode(Mode.PROFILE, true);
                root.post(() -> {
                    View av = profilePane.firstAvatar();
                    if (av != null) av.requestFocus();
                });
            }
            @Override public void onHomeClicked() {
                setMode(Mode.HOME, true);
                spring.animateTo(0f);
            }
            @Override public void onInputsClicked() {
                if (actions.hasInputs()) {
                    enterShelf();
                    return;
                }
                actions.onInputs();
            }
            @Override public void onRecentClicked() {
                enterShelf();
            }
            @Override public void onWifiClicked() {
                actions.onNetwork();
            }
            @Override public void onAudioOutputClicked() {
                actions.onSystemAction(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS);
            }
            @Override public void onMoreAppsClicked() {
                appsFromHome = false;
                gridReturn = GridReturn.MORE_BTN;
                openFullGridDirect(0, null);
            }
            @Override public void onSettingsClicked() {
                setMode(Mode.SETTINGS, true);
                root.post(() -> {
                    View t = settingsPane.firstTile();
                    if (t != null) t.requestFocus();
                });
            }
            @Override public void onPinnedFocused(int appIndex, View tile) {
                if (suppressingTabFocus) return;
                if (lastDockFocus != null && lastDockFocus != tile) {
                    pendingScrollReset = true;
                }
                lastDockFocus = tile;
                appsOverlay.fadeSpotlightOut();
                scheduleMode(Mode.HOME);
                if (spring.target() > 0.5f) spring.animateTo(0f);
                focusedAppIndex = appIndex;
                showHeroApp(appIndex, true);
            }
            @Override public void onPinnedClicked(int appIndex) { adapter.launchAt(appIndex); }
            @Override public void onPinnedLongClick(int appIndex) { openOptions(appIndex); }
        });
        FrameLayout.LayoutParams dwLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, theme.dp(HomeTheme.DOCK_HEIGHT_DP + 46));
        dwLp.topMargin = dockRestY - theme.dp(11);
        root.addView(navBar.view(), dwLp);

        settingsPane.rebuild(isTamil, navBar.settingsBtn());
        if (actions.hasInputs()) inputsPane.rebuild(navBar.inputsBtn(), isTamil);
        navBar.wireFocusGraph(profilePane.firstAvatar(), settingsPane.firstTile(),
                null, appsOverlay.firstStripTile());
        root.post(() -> navBar.slideSpotlightTo(navBar.homeBtn(), 1f, false));

        profilePane.setActive(false);
        settingsPane.setActive(false);
        inputsPane.setActive(false);
        appsOverlay.setActive(false);

        // 7. Right-edge OPTIONS drawer
        optionsDrawer = new HomeOptionsDrawer(activity, theme, isTamil, new HomeOptionsDrawer.Callbacks() {
            @Override public void onOpen(int appIndex) { adapter.launchAt(appIndex); }
            @Override public void onMove(int appIndex) { startMove(appIndex); }
            @Override public void onMoveToFront(int appIndex) {
                if (appIndex > 0) {
                    adapter.move(appIndex, 0);
                    actions.onSaveOrder();
                    refreshApps();
                    View v = appsOverlay.isShowingFullGrid()
                            ? appsOverlay.tileAt(0)
                            : appsOverlay.firstStripTile();
                    if (v != null) v.requestFocus();
                }
            }
            @Override public void onMoreInfo(String pkg) { actions.onAppInfo(pkg); }
            @Override public void onUninstall(String pkg) { actions.onUninstallApp(pkg); }
        });
        root.addView(optionsDrawer.view(), HomeTheme.matchParent());

        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {
                updateStatusUi();
            }
            @Override public void onViewDetachedFromWindow(View v) {
                ui.removeCallbacks(updateShelf);
            }
        });
        refreshStatus();

        // 8. Synchronized spring driver
        spring = new HomeSpring(new HomeSpring.Listener() {
            @Override public void onUpdate(float progress) { applyFloatProgress(progress); }
            @Override public void onSettled(float target) {
                if (target < 0.1f) {
                    hero.flushPending(adapter);
                    if (mode != Mode.HOME && mode != Mode.APPS) {
                        appsOverlay.view().setVisibility(View.GONE);
                    }
                    if (mode != Mode.HOME && mode != Mode.CONTEXT) {
                        contextPane.view().setVisibility(View.GONE);
                    }
                } else if (target > 0.9f && (mode == Mode.APPS || mode == Mode.CONTEXT || mode == Mode.INPUTS)) {
                    hero.view().setVisibility(View.GONE);
                }
            }
        });
        applyFloatProgress(0f);
    }

    View view() {
        return root;
    }

    private void resetContentScrollBelow() {
        appsOverlay.resetContentScroll();
        contextPane.resetScroll();
        settingsPane.view().scrollTo(0, 0);
        inputsPane.scrollView().scrollTo(0, 0);
    }

    private void flushPendingScrollReset() {
        if (!pendingScrollReset) return;
        pendingScrollReset = false;
        resetContentScrollBelow();
    }

    private void queueShelf() {
        queueShelf(false);
    }

    private void queueShelf(boolean dockTransition) {
        ui.removeCallbacks(updateShelf);
        if (mode != Mode.HOME) return;
        boolean changingTab = dockTransition && displayedShelfTab != null
                && displayedShelfTab != lastDockFocus;
        if (changingTab && !shelfTransitionPending) {
            appsOverlay.fadeSpotlightOut();
            appsOverlay.view().animate().cancel();
            contextPane.view().animate().cancel();
            long outMs = HomeTheme.animMs(90L, 0L);
            if (outMs == 0L) {
                appsOverlay.view().setAlpha(0f);
                contextPane.view().setAlpha(0f);
            } else {
                appsOverlay.view().animate().alpha(0f).setDuration(outMs).start();
                contextPane.view().animate().alpha(0f).setDuration(outMs).start();
            }
            shelfTransitionPending = true;
        }
        // Keep the lower area clear until dock focus settles, including reversals
        // back to the previous tab and adapter refreshes during a held arrow.
        ui.postDelayed(updateShelf, shelfTransitionPending ? HomeTheme.animMs(300L, 160L) : 60);
    }

    private View currentShelfTab() {
        if (mode == Mode.APPS && !appsFromHome) return navBar.moreAppsBtn();
        return lastDockFocus != null && lastDockFocus.isAttachedToWindow()
                ? lastDockFocus : navBar.homeBtn();
    }

    private boolean isContextTab(View tab) {
        return tab != null && (tab == navBar.wifiBtn() || tab == navBar.inputsBtn()
                || tab == navBar.btBtn() || navBar.pinnedIndexOf(tab) >= 0);
    }

    private boolean isAppTab(View tab) {
        return tab != null && (tab == navBar.homeBtn() || tab == navBar.moreAppsBtn()
                || tab == navBar.recentBtn());
    }

    private boolean usesContextPane(View tab) {
        return isContextTab(tab) || (tab == navBar.recentBtn() && contextRow.order(true).isEmpty());
    }

    private boolean rebuildCurrentShelf() {
        View tab = currentShelfTab();
        if (!appTab(tab)) return false;
        displayedShelfTab = tab;
        if (usesContextPane(tab)) {
            appsOverlay.setActive(false);
            appsOverlay.fadeSpotlightOut();
            appsOverlay.view().setVisibility(View.GONE);
            contextPane.show(contextRow.build(navBar, tab, isTamil), adapter, false);
            return true;
        }
        contextPane.setActive(false);
        contextPane.view().setVisibility(View.GONE);
        contextPane.releaseArtwork();
        boolean more = tab == navBar.moreAppsBtn();
        boolean recent = tab == navBar.recentBtn();
        java.util.List<Integer> order = recent || tab == navBar.homeBtn()
                ? contextRow.order(recent) : null;
        appsOverlay.setActionsVisible(!recent);
        String key = more ? "more" : recent ? "recent" : "home";
        String title = more ? activity.getString(R.string.home_apps_channels)
                : recent ? activity.getString(R.string.nav_recent)
                : activity.getString(R.string.your_apps);
        appsOverlay.showApps(order, title, key);
        return true;
    }

    private void showShelf() {
        ui.removeCallbacks(updateShelf);
        if (mode != Mode.HOME || pendingMode != null || !root.isAttachedToWindow()) return;
        View tab = currentShelfTab();
        if (!appTab(tab)) {
            appsOverlay.view().setVisibility(View.GONE);
            contextPane.view().setVisibility(View.GONE);
            return;
        }
        boolean reveal = shelfTransitionPending;
        shelfTransitionPending = false;
        flushPendingScrollReset();
        rebuildCurrentShelf();
        View active = usesContextPane(tab) ? contextPane.view() : appsOverlay.view();
        active.animate().cancel();
        active.setVisibility(View.VISIBLE);
        if (reveal) {
            long inMs = HomeTheme.animMs(90L, 0L);
            if (inMs == 0L) {
                active.setAlpha(1f);
            } else {
                active.setAlpha(0f);
                active.animate().alpha(1f).setDuration(inMs)
                        .setInterpolator(HomeTheme.EASE).start();
            }
        } else {
            active.setAlpha(1f);
        }
    }

    private boolean appTab(View tab) {
        return isAppTab(tab) || isContextTab(tab);
    }

    private void enterShelf() {
        shelfTransitionPending = false;
        setMode(Mode.HOME, true);
        showShelf();
        View tab = currentShelfTab();
        if (usesContextPane(tab)) {
            if (contextPane.firstTile() == null) return;
            playNavSound(KeyEvent.KEYCODE_DPAD_DOWN);
            setMode(Mode.CONTEXT, true);
            return;
        }
        if (appsOverlay.firstStripTile() == null) return;
        appsFromHome = tab != navBar.moreAppsBtn();
        gridReturn = GridReturn.STRIP;
        playNavSound(KeyEvent.KEYCODE_DPAD_DOWN);
        setMode(Mode.APPS, true);
    }

    void clearCache() { appsOverlay.releaseHiddenGrid(); }

    void releaseBackgroundArtwork() {
        ui.removeCallbacks(updateShelf);
        cancelTabSwap();
        boolean wasSuppressed = suppressingTabFocus;
        suppressingTabFocus = true;
        navBar.setSuppressFocusVisuals(true);
        try {
            appsOverlay.releaseBackgroundArtwork();
            contextPane.releaseAll();
        } finally {
            navBar.setSuppressFocusVisuals(false);
            suppressingTabFocus = wasSuppressed;
        }
        appsDirty = true;
    }

    void focusSettings() {
        navBar.settingsBtn().requestFocus();
        setMode(Mode.SETTINGS, true);
        View tile = settingsPane.firstTile();
        if (tile != null) tile.requestFocus();
    }

    void focusDefault() {
        cancelTabSwap();
        if (movingMode) finishMove(false);
        if (optionsDrawer.isOpen()) optionsDrawer.close();
        if (appsOverlay.isShowingFullGrid()) appsOverlay.closeFullGridHidden();
        appsOverlay.resetActionScroll();
        gridReturn = GridReturn.STRIP;
        appsFromHome = true;
        lastDockFocus = navBar.homeBtn();
        setMode(Mode.HOME, false);
        spring.snapTo(0f);
        navBar.homeBtn().requestFocus();
        showShelf();
    }

    boolean handleKey(KeyEvent event) {
        int code = event.getKeyCode();
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
        boolean up = event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled();

        if (code == KeyEvent.KEYCODE_MENU) {
            if (up && !optionsDrawer.isOpen() && !movingMode
                    && focusedAppIndex >= 0 && focusedAppIndex < adapter.appCount()) {
                if (mode == Mode.HOME || mode == Mode.APPS) {
                    openOptions(focusedAppIndex);
                }
            }
            return true;
        }

        if (movingMode) {
            if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER
                    || code == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                if (up) finishMove(true);
                return true;
            }
            if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) {
                if (up) finishMove(false);
                return true;
            }
            if (down) {
                switch (code) {
                    case KeyEvent.KEYCODE_DPAD_LEFT:  stepMove(-1, code); return true;
                    case KeyEvent.KEYCODE_DPAD_RIGHT: stepMove(+1, code); return true;
                    case KeyEvent.KEYCODE_DPAD_UP:    stepMove(-(mode == Mode.APPS ? HomeTheme.PINNED_COUNT : HomeTheme.GRID_COLS), code); return true;
                    case KeyEvent.KEYCODE_DPAD_DOWN:  stepMove(+(mode == Mode.APPS ? HomeTheme.PINNED_COUNT : HomeTheme.GRID_COLS), code); return true;
                }
            }
            return true;
        }

        if (optionsDrawer.isOpen()) {
            if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) {
                if (up) optionsDrawer.close();
                return true;
            }
            if (optionsDrawer.handleDpadKey(code, down)) {
                return true;
            }
        }

        if (code == KeyEvent.KEYCODE_BACK) {
            if (up) handleBack();
            return true;
        }

        if (!optionsDrawer.isOpen() && (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN
                || code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT)) {
            View curCheck = activity.getCurrentFocus();
            if (curCheck == null || curCheck == settingsPane.view() || curCheck == inputsPane.scrollView()) {
                if (down) {
                    View target = (lastDockFocus != null && lastDockFocus.isAttachedToWindow())
                            ? lastDockFocus : navBar.homeBtn();
                    target.requestFocus();
                }
                return true;
            }
        }

        if (!optionsDrawer.isOpen() && (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN)) {
            View cur = activity.getCurrentFocus();
            if (cur != null) {
                if (code == KeyEvent.KEYCODE_DPAD_DOWN && navBar.isDockView(cur)) {
                    if (down) {
                        lastDockFocus = cur;
                        if (cur == navBar.profileBtn()) {
                            if (mode != Mode.PROFILE) setMode(Mode.PROFILE, true);
                            View avatar = profilePane.firstAvatar();
                            if (avatar != null && avatar.requestFocus()) playNavSound(code);
                        } else if (cur == navBar.settingsBtn() && settingsPane.firstTile() != null) {
                            if (mode != Mode.SETTINGS) setMode(Mode.SETTINGS, true);
                            playNavSound(code);
                            settingsPane.firstTile().requestFocus();
                        } else if (mode == Mode.APPS && cur == navBar.moreAppsBtn()) {
                            View restore = appsOverlay.restoreFocusTarget();
                            if (restore != null && restore.requestFocus()) playNavSound(code);
                        } else {
                            enterShelf();
                        }
                    }
                    return true;
                }
                if (code == KeyEvent.KEYCODE_DPAD_UP) {
                    if (navBar.isDockView(cur)) return true;
                    if (mode == Mode.APPS && !appsOverlay.isShowingFullGrid() && appsOverlay.isStripTile(cur)) {
                        if (down) {
                            appsOverlay.saveScroll();
                            appsOverlay.fadeSpotlightOut();
                            View target = appsFromHome
                                    ? ((lastDockFocus != null && lastDockFocus.isAttachedToWindow())
                                        ? lastDockFocus : navBar.homeBtn())
                                    : navBar.moreAppsBtn();
                            playNavSound(code);
                            navBar.view().setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
                            target.requestFocus();
                            setMode(Mode.HOME, true);
                        }
                        return true;
                    }
                    if (mode == Mode.CONTEXT && contextPane.isTile(cur)) {
                        if (down) {
                            contextPane.saveScroll();
                            View target = (lastDockFocus != null && lastDockFocus.isAttachedToWindow())
                                    ? lastDockFocus : navBar.homeBtn();
                            playNavSound(code);
                            navBar.view().setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
                            target.requestFocus();
                            setMode(Mode.HOME, true);
                        }
                        return true;
                    }
                    if (mode == Mode.SETTINGS && settingsPane.isTopRowTile(cur)) {
                        if (down) {
                            playNavSound(code);
                            navBar.settingsBtn().requestFocus();
                        }
                        return true;
                    }
                    if (mode == Mode.INPUTS && inputsPane.isTopRowTile(cur)) {
                        if (down && navBar.inputsBtn() != null) {
                            playNavSound(code);
                            inputsPane.clearSpotlight();
                            navBar.inputsBtn().requestFocus();
                        }
                        return true;
                    }
                    if (mode == Mode.PROFILE && profilePane.isAvatar(cur)) {
                        if (down) {
                            playNavSound(code);
                            navBar.profileBtn().requestFocus();
                        }
                        return true;
                    }
                }
            }
        }

        if (mode == Mode.PROFILE && !optionsDrawer.isOpen()
                && (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT)) {
            View curProf = activity.getCurrentFocus();
            if (profilePane.isManageBtn(curProf) || profilePane.isEditBtn(curProf)) return true;
            if (code == KeyEvent.KEYCODE_DPAD_LEFT && curProf == profilePane.firstAvatar()) return true;
        }

        // Distance-based key throttle from Fire TV's GridScrollModifierNode so held/fast arrows
        // stay silky smooth instead of queuing past the visible scroll position.
        if (mode == Mode.APPS && appsOverlay.shouldThrottleKey(event)) {
            return true;
        }
        if (mode == Mode.CONTEXT && contextPane.shouldThrottleKey(event)) {
            return true;
        }
        // ScrollView consumes Down without a tick. Own the successful move and
        // consume it here so Android cannot deliver a second focus change or sound.
        if (mode == Mode.APPS && code == KeyEvent.KEYCODE_DPAD_DOWN) {
            View current = activity.getCurrentFocus();
            if (current != null && (appsOverlay.isShowingFullGrid() || appsOverlay.isStripTile(current))) {
                if (down && appsOverlay.moveDown(current)) playNavSound(code);
                return true;
            }
        }
        // Android's ViewRootImpl already plays one native focus sound for unhandled arrow moves
        // (handleKey returning false) when soundEffectsEnabled=true. Only swallowed branches above
        // call playNavSound() directly — avoiding the duplicate echo on top/bottom & card moves.
        return false;
    }

    boolean handleBack() {
        if (movingMode) {
            finishMove(false);
            return true;
        }
        if (optionsDrawer.isOpen()) {
            optionsDrawer.close();
            return true;
        }
        if (mode == Mode.APPS) {
            if (appsOverlay.isShowingFullGrid()) {
                if (gridReturn == GridReturn.MORE_BTN) {
                    gridReturn = GridReturn.STRIP;
                    appsOverlay.closeFullGridHidden();
                    setMode(Mode.HOME, true);
                    navBar.moreAppsBtn().requestFocus();
                } else if (gridReturn == GridReturn.HOME_DOCK) {
                    gridReturn = GridReturn.STRIP;
                    appsOverlay.closeFullGridHidden();
                    setMode(Mode.HOME, true);
                    View target = (lastDockFocus != null && lastDockFocus.isAttachedToWindow())
                            ? lastDockFocus : navBar.homeBtn();
                    target.requestFocus();
                } else {
                    appsOverlay.closeFullGridToStrip();
                }
                return true;
            }
            if (appsOverlay.isInActionsView()) {
                appsOverlay.exitActionsToStrip();
                return true;
            }
            appsOverlay.saveActionScroll();
            View target = (appsFromHome && lastDockFocus != null && lastDockFocus.isAttachedToWindow())
                    ? lastDockFocus : navBar.moreAppsBtn();
            navBar.view().setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            target.requestFocus();
            setMode(Mode.HOME, true);
            return true;
        }
        if (mode == Mode.CONTEXT) {
            contextPane.saveScroll();
            View target = (lastDockFocus != null && lastDockFocus.isAttachedToWindow())
                    ? lastDockFocus : navBar.homeBtn();
            navBar.view().setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            target.requestFocus();
            setMode(Mode.HOME, true);
            return true;
        }
        if (mode == Mode.SETTINGS || mode == Mode.INPUTS) {
            if (mode == Mode.SETTINGS) {
                if (settingsPane.view().hasFocus()) {
                    spring.animateTo(0f);
                    navBar.settingsBtn().requestFocus();
                } else {
                    setMode(Mode.HOME, true);
                    navBar.homeBtn().requestFocus();
                }
                return true;
            }
            setMode(Mode.HOME, true);
            if (navBar.inputsBtn() != null) navBar.inputsBtn().requestFocus();
            else navBar.homeBtn().requestFocus();
            return true;
        }
        if (mode == Mode.PROFILE) {
            if (profilePane.view().hasFocus()) {
                spring.animateTo(0f);
                navBar.profileBtn().requestFocus();
            } else {
                setMode(Mode.HOME, true);
                navBar.homeBtn().requestFocus();
            }
            return true;
        }
        if (spring.target() > 0.5f) {
            spring.animateTo(0f);
            navBar.homeBtn().requestFocus();
            return true;
        }
        return false;
    }

    void syncLocale() {
        suppressingTabFocus = true;
        navBar.setSuppressFocusVisuals(true);
        try {
            syncLocaleInner();
        } finally {
            navBar.setSuppressFocusVisuals(false);
            suppressingTabFocus = false;
        }
    }

    private void syncLocaleInner() {
        int settingsFocus = settingsPane.focusedIndex();
        isTamil = isTamilLocale();
        hero.syncLocale();
        navBar.syncLocale(isTamil);
        appsOverlay.syncLocale(isTamil);
        contextPane.syncLocale(isTamil);
        appsOverlay.saveScroll();
        contextPane.saveScroll();
        appsOverlay.rebuild(adapter);
        if (usesContextPane(currentShelfTab())) {
            contextPane.show(contextRow.build(navBar, currentShelfTab(), isTamil), adapter, true);
        } else {
            rebuildCurrentShelf();
        }
        appsDirty = false;
        optionsDrawer.syncLocale(isTamil);
        refreshStatus();
        settingsPane.rebuild(isTamil, navBar.settingsBtn());
        if (actions.hasInputs()) inputsPane.rebuild(navBar.inputsBtn(), isTamil);
        else inputsPane.syncLocale(isTamil);
        navBar.wireFocusGraph(profilePane.firstAvatar(), settingsPane.firstTile(),
                null, appsOverlay.firstStripTile());
        if (mode == Mode.SETTINGS && settingsFocus >= 0) {
            View tile = settingsPane.tileAt(settingsFocus);
            if (tile != null) tile.requestFocus();
            navBar.setSettingsSelected(true);
            navBar.setRetainedTab(navBar.settingsBtn());
        }
        if (mode == Mode.PROFILE) profilePane.rebuild(navBar.profileBtn(), isTamil);
        if (hero.hasSection()) {
            String title;
            int color;
            if (mode == Mode.SETTINGS) {
                title = activity.getString(R.string.settings);
                color = 0xFF3A3F4B;
            } else if (mode == Mode.INPUTS) {
                title = activity.getString(R.string.inputs);
                color = 0xFF39414E;
            } else if (mode == Mode.PROFILE) {
                title = activity.getString(R.string.profile_title);
                color = 0xFF47335C;
            } else if (navBar.moreAppsBtn().hasFocus()) {
                title = activity.getString(R.string.nav_more_apps);
                color = 0xFF363D4A;
            } else {
                title = activity.getString(R.string.nav_home);
                color = 0xFF343B47;
            }
            showHeroSection(title, color, hero.lastDotIndex(), false);
        }
    }

    void setMotionEnabled(boolean enabled) {
        profilePane.setMotionEnabled(enabled);
    }

    int settingsFocusedIndex() {
        return settingsPane.focusedIndex();
    }

    void focusSettingsTile(int index) {
        cancelTabSwap();
        suppressingTabFocus = true;
        try {
            setMode(Mode.SETTINGS, true);
            View tile = settingsPane.tileAt(index);
            if (tile == null) tile = settingsPane.firstTile();
            if (tile != null) tile.requestFocus();
        } finally {
            suppressingTabFocus = false;
        }
    }

    void focusProfileManage() {
        cancelTabSwap();
        suppressingTabFocus = true;
        try {
            setMode(Mode.PROFILE, true);
            View btn = profilePane.manageBtn();
            if (btn != null) {
                btn.setFocusable(true);
                btn.setVisibility(View.VISIBLE);
                btn.setAlpha(1f);
                btn.requestFocus();
            } else if (profilePane.firstAvatar() != null) {
                profilePane.firstAvatar().requestFocus();
            }
        } finally {
            suppressingTabFocus = false;
        }
    }

    void focusProfileEdit(String profileId) {
        if (mode == Mode.PROFILE) {
            profilePane.focusProfileEdit(profileId);
        }
    }

    void refreshProfile() {
        navBar.refreshProfile();
        if (mode == Mode.PROFILE && !profilePane.hasCurrentProfiles(isTamil)) {
            suppressingTabFocus = true;
            try {
                profilePane.rebuild(navBar.profileBtn(), isTamil);
                profilePane.applyFloat(spring.target());
            } finally {
                suppressingTabFocus = false;
            }
        }
    }

    void refreshStatus() {
        queueShelf();
        updateStatusUi();
    }

    private void updateStatusUi() {
        navBar.refreshNetwork(actions.networkState());
    }

    void refreshApps() {
        View curFocus = activity.getCurrentFocus();
        int restorePinnedIdx = curFocus != null ? navBar.pinnedIndexOf(curFocus) : -1;
        boolean restoreHomeBtn = curFocus == navBar.homeBtn();
        int contextPin = lastDockFocus != null ? navBar.pinnedIndexOf(lastDockFocus) : -1;

        refreshProfile();
        navBar.rebuildPinned(adapter);
        if (contextPin >= 0) lastDockFocus = navBar.pinnedViewAt(contextPin);
        appsOverlay.saveScroll();
        contextPane.saveScroll();
        appsOverlay.rebuild(adapter);
        if (usesContextPane(currentShelfTab())) {
            contextPane.show(contextRow.build(navBar, currentShelfTab(), isTamil), adapter, true);
        } else {
            rebuildCurrentShelf();
        }
        appsDirty = false;
        boolean preserveSection = hero.hasSection() && restorePinnedIdx < 0;
        hero.rebuildDots(navBar.dotCount(), preserveSection ? hero.lastDotIndex() :
                navBar.leftCount() + Math.min(focusedAppIndex, Math.max(0, Math.min(HomeTheme.DOCK_PINNED_COUNT, adapter.appCount()) - 1)));
        navBar.wireFocusGraph(profilePane.firstAvatar(), settingsPane.firstTile(),
                null, appsOverlay.firstStripTile());

        if (!preserveSection) {
            if (adapter.appCount() > 0) {
                showHeroApp(Math.min(Math.max(0, focusedAppIndex), adapter.appCount() - 1), false);
            } else {
                hero.setFallbackTitle(R.string.app_name);
            }
        }

        queueShelf();
        if (restorePinnedIdx >= 0) {
            View pv = navBar.pinnedViewAt(restorePinnedIdx);
            if (pv != null) pv.requestFocus();
            else navBar.homeBtn().requestFocus();
        } else if (restoreHomeBtn) {
            navBar.homeBtn().requestFocus();
        } else if (mode == Mode.CONTEXT) {
            boolean wasSuppressed = suppressingTabFocus;
            suppressingTabFocus = true;
            try {
                contextPane.setActive(true);
                View target = contextPane.restoreFocusTarget();
                if (target != null) target.requestFocus();
            } finally {
                suppressingTabFocus = wasSuppressed;
            }
        } else if (mode == Mode.APPS && !appsOverlay.isInActionsView()) {
            boolean wasSuppressed = suppressingTabFocus;
            suppressingTabFocus = true;
            try {
                appsOverlay.setActive(true);
                View target = appsOverlay.restoreFocusTarget();
                if (target != null) target.requestFocus();
            } finally {
                suppressingTabFocus = wasSuppressed;
            }
        }
    }

    private void applyFloatProgress(float p) {
        float clamped = HomeTheme.clamp01(p);
        navBar.applyFloat(p, mode == Mode.HOME);
        hero.applyFloat(clamped);
        if (mode == Mode.PROFILE) profilePane.applyFloat(p);
        if (mode == Mode.SETTINGS) settingsPane.applyFloat(p);
        if (mode == Mode.INPUTS) inputsPane.applyFloat(p);
        if (mode == Mode.HOME || mode == Mode.APPS) appsOverlay.applyFloat(p);
        if (mode == Mode.HOME || mode == Mode.CONTEXT) contextPane.applyFloat(p);
    }

    private void cancelTabSwap() {
        if (pendingMode == null) return;
        ui.removeCallbacks(pendingTabSwap);
        pendingMode = null;
    }

    private void scheduleMode(Mode next) {
        if (next == Mode.HOME) queueShelf(true);
        else {
            ui.removeCallbacks(updateShelf);
            shelfTransitionPending = false;
        }
        // A held arrow may cross several pinned apps before the pane catches up.
        // Keep the first deadline for the same destination, cancel it on reversal.
        if (pendingMode == next) return;
        boolean reversing = pendingMode != null;
        cancelTabSwap();
        hero.view().setVisibility(View.VISIBLE);
        if (this.mode == next) {
            if (!reversing) return;
            if (next == Mode.HOME) {
                boolean ctx = usesContextPane(currentShelfTab());
                View target = ctx ? contextPane.view() : appsOverlay.view();
                target.animate().cancel();
                target.setVisibility(appTab(lastDockFocus) ? View.VISIBLE : View.GONE);
                target.setAlpha(shelfTransitionPending ? 0f : 1f);
                queueShelf(true);
            } else if (next == Mode.PROFILE) {
                profilePane.view().animate().cancel();
                profilePane.view().setVisibility(View.VISIBLE);
                profilePane.view().setAlpha(1f);
            } else if (next == Mode.SETTINGS) {
                settingsPane.view().animate().cancel();
                settingsPane.view().setVisibility(View.VISIBLE);
                settingsPane.view().setAlpha(1f);
            } else if (next == Mode.INPUTS) {
                inputsPane.view().animate().cancel();
                inputsPane.view().setVisibility(View.VISIBLE);
                inputsPane.view().setAlpha(1f);
            }
            return;
        }
        appsOverlay.fadeSpotlightOut();
        inputsPane.clearSpotlight();
        long outMs = HomeTheme.animMs(90L, 0L);
        if (outMs == 0L) {
            if (mode == Mode.HOME || mode == Mode.APPS) appsOverlay.view().setAlpha(0f);
            if (mode == Mode.HOME || mode == Mode.CONTEXT) contextPane.view().setAlpha(0f);
            if (mode == Mode.PROFILE) profilePane.view().setAlpha(0f);
            if (mode == Mode.SETTINGS) settingsPane.view().setAlpha(0f);
            if (mode == Mode.INPUTS) inputsPane.view().setAlpha(0f);
        } else {
            if (mode == Mode.HOME || mode == Mode.APPS) appsOverlay.view().animate().alpha(0f).setDuration(outMs).start();
            if (mode == Mode.HOME || mode == Mode.CONTEXT) contextPane.view().animate().alpha(0f).setDuration(outMs).start();
            if (mode == Mode.PROFILE) profilePane.view().animate().alpha(0f).setDuration(outMs).start();
            if (mode == Mode.SETTINGS) settingsPane.view().animate().alpha(0f).setDuration(outMs).start();
            if (mode == Mode.INPUTS) inputsPane.view().animate().alpha(0f).setDuration(outMs).start();
        }
        pendingMode = next;
        ui.postDelayed(pendingTabSwap, HomeTheme.animMs(180L, 120L));
    }

    private void setMode(Mode next, boolean animate) {
        if (this.mode == next && animate) {
            if (pendingMode != null) scheduleMode(next);
            return;
        }
        boolean wasSuppressed = suppressingTabFocus;
        suppressingTabFocus = true;
        try {
            setModeInner(next, animate);
        } finally {
            suppressingTabFocus = wasSuppressed;
        }
    }

    private void setModeInner(Mode next, boolean animate) {
        cancelTabSwap();
        Mode prev = this.mode;
        this.mode = next;
        ui.removeCallbacks(updateShelf);
        if (next != Mode.APPS) appsOverlay.releaseHiddenGrid();

        // Always cancel any in-flight fade-out animators so they cannot overwrite alpha=1f after mode change!
        profilePane.view().animate().cancel();
        settingsPane.view().animate().cancel();
        inputsPane.view().animate().cancel();
        appsOverlay.view().animate().cancel();
        contextPane.view().animate().cancel();

        // Hide all inline panes when switching modes (target mode below re-enables its own).
        navBar.setInputsSelected(next == Mode.INPUTS
                || (next == Mode.CONTEXT && lastDockFocus == navBar.inputsBtn()));

        if (next == Mode.HOME) {
            if (prev == Mode.APPS && appsOverlay.view().getVisibility() == View.VISIBLE) {
                appsOverlay.saveScroll();
            }
            if (prev == Mode.CONTEXT && contextPane.view().getVisibility() == View.VISIBLE) {
                contextPane.saveScroll();
            }
            appsOverlay.saveActionScroll();
            navBar.applyActionsScroll(0f);
            navBar.view().setVisibility(View.VISIBLE);
            navBar.setLabelsEnabled(true);
            navBar.view().setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            navBar.setMoreAppsSelected(false);
            navBar.setSettingsSelected(false);
            navBar.setRetainedTab(null);
            hero.view().setVisibility(View.VISIBLE);
            profilePane.setActive(false);
            settingsPane.setActive(false);
            inputsPane.setActive(false);
            inputsPane.clearSpotlight();
            appsOverlay.setActive(false);
            appsOverlay.fadeSpotlightOut();
            contextPane.setActive(false);
            profilePane.view().setVisibility(View.GONE);
            settingsPane.view().setVisibility(View.GONE);
            inputsPane.view().setVisibility(View.GONE);
            if (appsDirty || !appsOverlay.hasBuilt()) {
                appsOverlay.rebuild(adapter);
                rebuildCurrentShelf();
                appsDirty = false;
            }
            boolean ctx = usesContextPane(currentShelfTab());
            View active = ctx ? contextPane.view() : appsOverlay.view();
            View other = ctx ? appsOverlay.view() : contextPane.view();
            other.setVisibility(View.GONE);
            if (ctx) appsOverlay.fadeSpotlightOut();
            else contextPane.releaseArtwork();
            active.setVisibility(View.VISIBLE);
            active.setTranslationY(0f);
            active.setScaleX(1f);
            active.setScaleY(1f);
            if (animate) {
                if ((prev == Mode.APPS && !ctx) || (prev == Mode.CONTEXT && ctx)) {
                    active.setAlpha(1f);
                    spring.animateTo(0f);
                } else {
                    spring.snapTo(0f);
                    if (ctx) contextPane.applyFloat(0f);
                    else appsOverlay.applyFloat(0f);
                    long fadeMs = HomeTheme.animMs(220L, 80L);
                    active.setAlpha(0f);
                    active.animate().alpha(1f).setDuration(fadeMs).setInterpolator(HomeTheme.EASE).start();
                }
            } else {
                spring.snapTo(0f);
                if (ctx) contextPane.applyFloat(0f);
                else appsOverlay.applyFloat(0f);
                active.setAlpha(1f);
            }
            navBar.updateHomeVisual(navBar.homeBtn().hasFocus(), spring.target());
            if (!appTab(lastDockFocus)) {
                appsOverlay.view().setVisibility(View.GONE);
                contextPane.view().setVisibility(View.GONE);
            }
            queueShelf();
            navBar.wireFocusGraph(profilePane.firstAvatar(), settingsPane.firstTile(),
                    inputsPane.firstTile(), appsOverlay.firstStripTile());
        } else if (next == Mode.PROFILE) {
            appsOverlay.resetActionScroll();
            navBar.applyActionsScroll(0f);
            navBar.view().setVisibility(View.VISIBLE);
            navBar.setLabelsEnabled(false);
            navBar.view().setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            navBar.setMoreAppsSelected(false);
            navBar.setSettingsSelected(false);
            navBar.setRetainedTab(navBar.profileBtn());
            hero.view().setVisibility(View.VISIBLE);
            profilePane.setActive(true);
            settingsPane.setActive(false);
            inputsPane.setActive(false);
            inputsPane.clearSpotlight();
            appsOverlay.setActive(false);
            appsOverlay.clearSpotlight();
            contextPane.setActive(false);
            contextPane.releaseArtwork();
            contextPane.view().setVisibility(View.GONE);
            if (!profilePane.hasCurrentProfiles(isTamil)) {
                profilePane.rebuild(navBar.profileBtn(), isTamil);
            } else {
                profilePane.resetPeek();
            }
            appsOverlay.view().setVisibility(View.GONE);
            settingsPane.view().setVisibility(View.GONE);
            inputsPane.view().setVisibility(View.GONE);
            flushPendingScrollReset();
            profilePane.view().setVisibility(View.VISIBLE);
            spring.snapTo(0f);
            profilePane.applyFloat(0f);
            profilePane.view().setAlpha(0f);
            profilePane.view().animate().alpha(1f).setDuration(HomeTheme.animMs(220L, 80L)).setInterpolator(HomeTheme.EASE).start();
            navBar.updateHomeVisual(false, spring.target());
            navBar.wireFocusGraph(profilePane.firstAvatar(), settingsPane.firstTile(),
                    inputsPane.firstTile(), appsOverlay.firstStripTile());
        } else if (next == Mode.SETTINGS) {
            appsOverlay.resetActionScroll();
            navBar.applyActionsScroll(0f);
            navBar.view().setVisibility(View.VISIBLE);
            navBar.setLabelsEnabled(false);
            navBar.view().setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            navBar.setMoreAppsSelected(false);
            navBar.setSettingsSelected(true);
            navBar.setRetainedTab(navBar.settingsBtn());
            hero.view().setVisibility(View.VISIBLE);
            profilePane.setActive(false);
            settingsPane.setActive(true);
            inputsPane.setActive(false);
            inputsPane.clearSpotlight();
            appsOverlay.setActive(false);
            appsOverlay.clearSpotlight();
            appsOverlay.view().setVisibility(View.GONE);
            contextPane.setActive(false);
            contextPane.releaseArtwork();
            contextPane.view().setVisibility(View.GONE);
            profilePane.view().setVisibility(View.GONE);
            inputsPane.view().setVisibility(View.GONE);
            flushPendingScrollReset();
            settingsPane.view().setVisibility(View.VISIBLE);
            settingsPane.view().scrollTo(0, 0);
            spring.snapTo(0f);
            settingsPane.view().setAlpha(0f);
            settingsPane.view().animate().alpha(1f).setDuration(HomeTheme.animMs(220L, 80L)).setInterpolator(HomeTheme.EASE).start();
            navBar.updateHomeVisual(false, spring.target());
            navBar.wireFocusGraph(profilePane.firstAvatar(), settingsPane.firstTile(),
                    inputsPane.firstTile(), appsOverlay.firstStripTile());
        } else if (next == Mode.INPUTS) {
            appsOverlay.resetActionScroll();
            navBar.applyActionsScroll(0f);
            navBar.view().setVisibility(View.VISIBLE);
            navBar.setLabelsEnabled(true);
            navBar.view().setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            navBar.setMoreAppsSelected(false);
            navBar.setSettingsSelected(false);
            navBar.setRetainedTab(navBar.inputsBtn());
            hero.view().setVisibility(View.VISIBLE);
            profilePane.setActive(false);
            settingsPane.setActive(false);
            inputsPane.rebuild(navBar.inputsBtn(), isTamil);
            inputsPane.setActive(true);
            appsOverlay.setActive(false);
            appsOverlay.clearSpotlight();
            appsOverlay.view().setVisibility(View.GONE);
            contextPane.setActive(false);
            contextPane.releaseArtwork();
            contextPane.view().setVisibility(View.GONE);
            profilePane.view().setVisibility(View.GONE);
            settingsPane.view().setVisibility(View.GONE);
            flushPendingScrollReset();
            inputsPane.view().setVisibility(View.VISIBLE);
            inputsPane.scrollView().scrollTo(0, 0);
            spring.snapTo(0f);
            inputsPane.applyFloat(0f);
            inputsPane.view().setAlpha(0f);
            inputsPane.view().animate().alpha(1f).setDuration(HomeTheme.animMs(220L, 80L)).setInterpolator(HomeTheme.EASE).start();
            navBar.updateHomeVisual(false, spring.target());
            navBar.wireFocusGraph(profilePane.firstAvatar(), settingsPane.firstTile(),
                    inputsPane.firstTile(), appsOverlay.firstStripTile());
        } else if (next == Mode.CONTEXT) {
            appsOverlay.resetActionScroll();
            appsOverlay.setActive(false);
            appsOverlay.clearSpotlight();
            appsOverlay.view().setVisibility(View.GONE);
            navBar.applyActionsScroll(0f);
            navBar.view().setVisibility(View.VISIBLE);
            navBar.setLabelsEnabled(false);
            navBar.view().setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            navBar.setMoreAppsSelected(false);
            navBar.setSettingsSelected(false);
            navBar.setRetainedTab(lastDockFocus);
            navBar.updateHomeVisual(false, 1f);
            profilePane.setActive(false);
            settingsPane.setActive(false);
            inputsPane.setActive(false);
            inputsPane.clearSpotlight();
            profilePane.view().setVisibility(View.GONE);
            settingsPane.view().setVisibility(View.GONE);
            inputsPane.view().setVisibility(View.GONE);
            contextPane.setActive(true);
            contextPane.view().setVisibility(View.VISIBLE);
            contextPane.view().setAlpha(1f);
            contextPane.view().setTranslationY(0f);
            contextPane.view().setScaleX(1f);
            contextPane.view().setScaleY(1f);
            navBar.fadeSpotlightOut();
            if (animate) {
                if (prev != Mode.HOME) {
                    spring.snapTo(0f);
                    contextPane.applyFloat(0f);
                }
                spring.animateTo(1f);
            } else {
                spring.snapTo(1f);
                contextPane.applyFloat(1f);
                hero.view().setVisibility(View.GONE);
            }
            root.post(() -> {
                View current = activity.getCurrentFocus();
                if (mode != Mode.CONTEXT || (current != null && !navBar.isDockView(current))) return;
                View target = contextPane.restoreFocusTarget();
                if (target != null) target.requestFocus();
            });
        } else if (next == Mode.APPS) {
            contextPane.setActive(false);
            contextPane.releaseArtwork();
            contextPane.view().setVisibility(View.GONE);
            navBar.view().setVisibility(appsOverlay.isShowingFullGrid() ? View.GONE : View.VISIBLE);
            navBar.setLabelsEnabled(false);
            navBar.view().setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            navBar.setMoreAppsSelected(!appsFromHome);
            navBar.setSettingsSelected(false);
            navBar.setRetainedTab(appsFromHome ? lastDockFocus : navBar.moreAppsBtn());
            navBar.updateHomeVisual(false, 1f);
            profilePane.setActive(false);
            settingsPane.setActive(false);
            inputsPane.setActive(false);
            inputsPane.clearSpotlight();
            profilePane.view().setVisibility(View.GONE);
            settingsPane.view().setVisibility(View.GONE);
            inputsPane.view().setVisibility(View.GONE);
            appsOverlay.setActive(true);
            if (appsDirty || !appsOverlay.hasBuilt()) {
                appsOverlay.rebuild(adapter);
                rebuildCurrentShelf();
                appsDirty = false;
            }
            appsOverlay.view().setVisibility(View.VISIBLE);
            appsOverlay.view().setAlpha(1f);
            appsOverlay.view().setTranslationY(0f);
            appsOverlay.view().setScaleX(1f);
            appsOverlay.view().setScaleY(1f);
            navBar.fadeSpotlightOut();
            if (animate) {
                if (prev != Mode.HOME) {
                    spring.snapTo(0f);
                    appsOverlay.applyFloat(0f);
                }
                spring.animateTo(1f);
            } else {
                spring.snapTo(1f);
                appsOverlay.applyFloat(1f);
                hero.view().setVisibility(View.GONE);
            }
            root.post(() -> {
                View current = activity.getCurrentFocus();
                if (mode != Mode.APPS || appsOverlay.isShowingFullGrid()
                        || (current != null && !navBar.isDockView(current))) return;
                View target = appsOverlay.restoreFocusTarget();
                if (target != null) {
                    navBar.moreAppsBtn().setNextFocusDownId(target.getId());
                    target.requestFocus();
                }
            });
        }
    }

    private void openFullGridDirect(int focusIndex, Runnable onReady) {
        cancelTabSwap();
        appsOverlay.view().animate().cancel();
        if (appsDirty || !appsOverlay.hasBuilt()) {
            appsOverlay.rebuild(adapter);
            rebuildCurrentShelf();
            appsDirty = false;
        }
        profilePane.setActive(false);
        settingsPane.setActive(false);
        inputsPane.setActive(false);
        inputsPane.clearSpotlight();
        contextPane.setActive(false);
        contextPane.releaseArtwork();
        contextPane.view().setVisibility(View.GONE);
        navBar.setInputsSelected(false);
        profilePane.view().setVisibility(View.GONE);
        settingsPane.view().setVisibility(View.GONE);
        inputsPane.view().setVisibility(View.GONE);
        hero.view().setVisibility(View.GONE);
        mode = Mode.APPS;
        spring.snapTo(1f);
        appsOverlay.setActive(true);
        appsOverlay.view().setVisibility(View.VISIBLE);
        appsOverlay.view().setAlpha(1f);
        appsOverlay.view().setTranslationY(0f);
        appsOverlay.view().setScaleX(1f);
        appsOverlay.view().setScaleY(1f);
        appsOverlay.applyFloat(1f);
        appsOverlay.openFullGrid(focusIndex, onReady);
    }

    private void openOptions(int appIndex) {
        if (appIndex < 0 || appIndex >= adapter.appCount()) return;
        View source = mode == Mode.APPS ? appsOverlay.tileAt(appIndex)
                : mode == Mode.CONTEXT ? contextPane.restoreFocusTarget()
                : tileOnHome(appIndex);
        // A Menu press on a navigation icon must not act on the last app visited.
        if (source == null || !source.hasFocus()) return;
        String pkg = adapter.packageAt(appIndex);
        boolean canUninstall = false;
        if (pkg != null) {
            try {
                android.content.pm.ApplicationInfo ai =
                        activity.getPackageManager().getApplicationInfo(pkg, 0);
                canUninstall = (ai.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) == 0;
            } catch (Exception ignored) {}
        }
        boolean showMoveToFront = (mode == Mode.APPS);
        optionsDrawer.open(source, appIndex, pkg, showMoveToFront, canUninstall, isTamil);
    }

    private void startMove(int appIndex) {
        if (appIndex < 0 || appIndex >= adapter.movableCount()) return;
        moveOrigin = appIndex;
        // Reordering is strictly inside Your Apps & Games ONLY.
        // If triggered from Home dock or the apps strip, open Your Apps & Games and move there.
        if (mode != Mode.APPS || !appsOverlay.isShowingFullGrid()) {
            gridReturn = (mode == Mode.HOME) ? GridReturn.HOME_DOCK : GridReturn.STRIP;
            final String key = adapter.keyAt(appIndex);
            openFullGridDirect(appIndex, () -> {
                movingMode = true;
                movingKey = key;
                appsOverlay.showMoveHint(true, isTamil);
                highlightMovingTile();
            });
            return;
        }
        movingMode = true;
        movingKey = adapter.keyAt(appIndex);
        appsOverlay.showMoveHint(true, isTamil);
        highlightMovingTile();
    }

    private void stepMove(int delta, int keyCode) {
        if (movingKey == null) return;
        int cur = adapter.positionOf(movingKey);
        if (cur < 0) return;
        int max = Math.max(0, adapter.movableCount() - 1);
        int target = Math.max(0, Math.min(max, cur + delta));
        if (target == cur) return;
        playNavSound(keyCode);
        adapter.move(cur, target);
        refreshApps();
        highlightMovingTile();
    }

    private void playNavSound(int keyCode) {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastNavSoundMs < 60L) return;
        lastNavSoundMs = now;
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:    root.playSoundEffect(SoundEffectConstants.NAVIGATION_UP); break;
            case KeyEvent.KEYCODE_DPAD_DOWN:  root.playSoundEffect(SoundEffectConstants.NAVIGATION_DOWN); break;
            case KeyEvent.KEYCODE_DPAD_LEFT:  root.playSoundEffect(SoundEffectConstants.NAVIGATION_LEFT); break;
            case KeyEvent.KEYCODE_DPAD_RIGHT: root.playSoundEffect(SoundEffectConstants.NAVIGATION_RIGHT); break;
        }
    }

    private void highlightMovingTile() {
        int idx = adapter.positionOf(movingKey);
        if (idx < 0) return;
        focusedAppIndex = idx;
        View target = mode == Mode.APPS ? appsOverlay.tileAt(idx) : tileOnHome(idx);
        float moveScale = (mode == Mode.APPS && appsOverlay.isShowingFullGrid()) ? 1.34f : 1.22f;
        if (target != null) {
            target.requestFocus();
            appsOverlay.scrollOverflowForApp(idx, true);
            target.post(() -> {
                if (!movingMode || !target.isAttachedToWindow() || !target.hasFocus()) return;
                target.animate().scaleX(moveScale).scaleY(moveScale).setDuration(120)
                        .setInterpolator(HomeTheme.EASE_ACCEL_DECEL).start();
                target.setAlpha(1f);
            });
        }
    }

    private void finishMove(boolean save) {
        String key = movingKey;
        movingMode = false;
        movingKey = null;
        if (save) {
            actions.onSaveOrder();
        } else {
            // Each step moves just this entry, preserving the order of all others.
            adapter.move(adapter.positionOf(key), moveOrigin);
        }
        moveOrigin = -1;
        appsOverlay.showMoveHint(false, isTamil);
        refreshApps();
        int idx = adapter.positionOf(key);
        View v = mode == Mode.APPS ? appsOverlay.tileAt(idx) : tileOnHome(idx);
        if (v != null) {
            v.setAlpha(1f);
            v.requestFocus();
        }
    }

    private View tileOnHome(int appIndex) {
        View pv = navBar.pinnedViewAt(appIndex);
        return pv != null ? pv : appsOverlay.tileAt(appIndex);
    }

    private void showHeroApp(int index, boolean animate) {
        int activeDot = index < HomeTheme.DOCK_PINNED_COUNT ? (navBar.leftCount() + index) : -1;
        hero.showApp(adapter, index, navBar.dotCount(), activeDot, animate);
    }

    private void showHeroSection(String title, int color, int dotIndex, boolean animate) {
        hero.showSection(title, color, navBar.dotCount(), dotIndex, animate);
    }

    private boolean isTamilLocale() {
        return activity.getResources().getConfiguration().getLocales().get(0).getLanguage().equals("ta");
    }
}
