package com.iyal.tv.launcher;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Inline offline App & Settings search pane matching HomeSettingsPane's exact
 * HomeSpring + floating pill motion (topMargin = NAV_PILL_BOTTOM_DP).
 */
final class HomeSearchOverlay {
    interface Callbacks {
        void onAppClicked(int appIndex);
        void onSystemAction(String settingsAction);
        void onSettingsSubpage(int page);
        void onItemFocused();
        void onRequestUp();
    }

    private static final class QuickShortcut {
        final String labelEn;
        final String labelTa;
        final String keywords;
        final int iconRes;
        final Runnable action;

        QuickShortcut(String labelEn, String labelTa, String keywords, int iconRes, Runnable action) {
            this.labelEn = labelEn;
            this.labelTa = labelTa;
            this.keywords = keywords;
            this.iconRes = iconRes;
            this.action = action;
        }
    }

    private final Activity activity;
    private final AppAdapter adapter;
    private final HomeTheme theme;
    private final Callbacks callbacks;
    private final FrameLayout root;
    private final EditText input;
    private final TextView clearBtn;
    private final TextView sectionHint;
    private final HomePaneScroll scroll;
    private final LinearLayout resultsCol;
    private final List<QuickShortcut> shortcuts = new ArrayList<>();
    private final int restOffset;

    private boolean isTamil;
    private View firstResultTile;

    HomeSearchOverlay(Activity activity, AppAdapter adapter, HomeTheme theme,
                      boolean isTamil, Callbacks callbacks) {
        this.activity = activity;
        this.adapter = adapter;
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
        shell.setClipChildren(false);
        shell.setClipToPadding(false);
        shell.setPadding(sidePad, theme.dp(20), sidePad, 0);
        root.addView(shell, HomeTheme.matchParent());

        // Search input box
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(theme.dp(18), 0, theme.dp(12), 0);
        GradientDrawable boxBg = new GradientDrawable();
        boxBg.setColor(0xFF2A2A2A);
        boxBg.setCornerRadius(theme.dp(32));
        box.setBackground(boxBg);

        ImageView icon = new ImageView(activity);
        icon.setImageResource(R.drawable.ic_search_nav);
        icon.setColorFilter(HomeTheme.GRAY_300);
        LinearLayout.LayoutParams icLp = new LinearLayout.LayoutParams(theme.dp(22), theme.dp(22));
        icLp.setMarginEnd(theme.dp(12));
        box.addView(icon, icLp);

        input = new EditText(activity);
        input.setId(View.generateViewId());
        input.setSingleLine(true);
        input.setHint(isTamil ? "செயலிகள் அல்லது அமைப்புகளைத் தேடு..." : "Search apps or settings...");
        input.setHintTextColor(0x88DADADA);
        input.setTextColor(HomeTheme.GRAY_50);
        input.setTextSize(17f);
        input.setTypeface(theme.fontRegular);
        input.setBackgroundColor(Color.TRANSPARENT);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        input.setOnFocusChangeListener((v, f) -> {
            boxBg.setColor(f ? 0xFF444444 : 0xFF292929);
            icon.setColorFilter(f ? HomeTheme.GRAY_50 : HomeTheme.GRAY_300);
            if (f) callbacks.onItemFocused();
        });
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int c, int a) {}
            @Override public void onTextChanged(CharSequence s, int st, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                String q = s == null ? "" : s.toString();
                clearBtn.setVisibility(q.isEmpty() ? View.GONE : View.VISIBLE);
                renderResults(q);
            }
        });
        input.setOnEditorActionListener((v, actionId, ev) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH
                    || actionId == EditorInfo.IME_ACTION_DONE
                    || actionId == EditorInfo.IME_ACTION_GO) {
                hideKeyboard();
                if (firstResultTile != null) firstResultTile.requestFocus();
                return true;
            }
            return false;
        });
        input.setOnKeyListener((v, code, ev) -> {
            if (ev.getAction() == KeyEvent.ACTION_DOWN && code == KeyEvent.KEYCODE_DPAD_DOWN) {
                hideKeyboard();
                if (firstResultTile != null) {
                    firstResultTile.requestFocus();
                    return true;
                }
            }
            if (ev.getAction() == KeyEvent.ACTION_DOWN && code == KeyEvent.KEYCODE_DPAD_UP) {
                hideKeyboard();
                callbacks.onRequestUp();
                return true;
            }
            return false;
        });
        box.addView(input, new LinearLayout.LayoutParams(0, theme.dp(48), 1f));

        clearBtn = makePillButton(isTamil ? "அழி" : "Clear", () -> {
            input.setText("");
            input.requestFocus();
        });
        clearBtn.setVisibility(View.GONE);
        box.addView(clearBtn);
        shell.addView(box, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, theme.dp(48)));

        sectionHint = new TextView(activity);
        sectionHint.setTextColor(0x99DADADA);
        sectionHint.setTextSize(13f);
        sectionHint.setTypeface(theme.fontMedium);
        LinearLayout.LayoutParams shLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        shLp.topMargin = theme.dp(16);
        shLp.bottomMargin = theme.dp(6);
        shell.addView(sectionHint, shLp);

        scroll = new HomePaneScroll(activity, theme);
        scroll.setFocusable(false);
        scroll.setFocusableInTouchMode(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setClipChildren(true);
        // Clip in the fixed parent's coordinates, independently of the scroll offset.
        FrameLayout viewportClip = new FrameLayout(activity);
        viewportClip.addView(scroll, HomeTheme.matchParent());
        scroll.setClipToPadding(true);
        resultsCol = new LinearLayout(activity);
        resultsCol.setOrientation(LinearLayout.VERTICAL);
        resultsCol.setClipChildren(false);
        resultsCol.setClipToPadding(false);
        resultsCol.setPadding(theme.dp(16), theme.dp(15), theme.dp(16), theme.dp(20));
        scroll.addView(resultsCol, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams viewport = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        viewport.setMargins(-theme.dp(16), 0, -theme.dp(16), 0);
        shell.addView(viewportClip, viewport);

        buildShortcuts();
    }

    private void buildShortcuts() {
        shortcuts.clear();
        shortcuts.add(new QuickShortcut("System settings", "முறைமை அமைப்புகள்", "settings system",
                R.drawable.ic_tile_system, () -> callbacks.onSystemAction(Settings.ACTION_SETTINGS)));
        shortcuts.add(new QuickShortcut("Network / Wi-Fi", "பிணையம் / வைஃபை", "wifi network internet",
                R.drawable.ic_tile_network, () -> callbacks.onSystemAction(Settings.ACTION_WIFI_SETTINGS)));
        shortcuts.add(new QuickShortcut("Audio / Bluetooth", "ஒலி / புளூடூத்", "audio bluetooth speaker sound",
                R.drawable.ic_tile_audio, () -> callbacks.onSettingsSubpage(HomeShell.SUB_AUDIO)));
        shortcuts.add(new QuickShortcut("Button remapper", "பொத்தான் மாற்றி", "remote button remap key",
                R.drawable.ic_tile_remote, () -> callbacks.onSettingsSubpage(HomeShell.SUB_REMAP)));
        shortcuts.add(new QuickShortcut("Profiles", "பயனர்கள்", "profiles account user",
                R.drawable.ic_tile_account, () -> callbacks.onSettingsSubpage(HomeShell.SUB_PROFILES)));
        shortcuts.add(new QuickShortcut("Language", "முகப்பு மொழி", "language tamil english",
                R.drawable.ic_tile_globe, () -> callbacks.onSettingsSubpage(HomeShell.SUB_LANGUAGE)));
        shortcuts.add(new QuickShortcut("Applications", "செயலிகள்", "apps applications uninstall storage",
                R.drawable.ic_tile_apps, () -> callbacks.onSystemAction(Settings.ACTION_MANAGE_ALL_APPLICATIONS_SETTINGS)));
        shortcuts.add(new QuickShortcut("App update", "செயலி புதுப்பிப்பு", "update version",
                R.drawable.ic_tile_update, () -> callbacks.onSettingsSubpage(HomeShell.SUB_UPDATE)));
        shortcuts.add(new QuickShortcut("My device", "எனது சாதனம்", "device info fire tv storage",
                R.drawable.ic_tile_device, () -> callbacks.onSystemAction(Settings.ACTION_DEVICE_INFO_SETTINGS)));
        shortcuts.add(new QuickShortcut("About", "பற்றி", "about info",
                R.drawable.ic_tile_about, () -> callbacks.onSettingsSubpage(HomeShell.SUB_ABOUT)));
    }

    FrameLayout view() { return root; }
    View inputView() { return input; }
    ScrollView scrollView() { return scroll; }

    void setActive(boolean active) {
        root.setDescendantFocusability(active
                ? ViewGroup.FOCUS_AFTER_DESCENDANTS
                : ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        if (!active && root.getVisibility() == View.VISIBLE) {
            hideKeyboard();
            scroll.resetScroll();
            firstResultTile = null;
            resultsCol.removeAllViews();
        }
    }

    void applyFloat(float progress) {
        root.setTranslationY((1f - progress) * restOffset);
        if (progress < 0.05f && scroll.getScrollY() != 0) scroll.resetScroll();
    }

    void syncLocale(boolean isTamil) {
        this.isTamil = isTamil;
        clearBtn.setText(isTamil ? "அழி" : "Clear");
        input.setHint(isTamil ? "செயலிகள் அல்லது அமைப்புகளைத் தேடு..." : "Search apps or settings...");
        refreshApps();
    }

    void refreshApps() {
        if (root.getVisibility() == View.VISIBLE) {
            View focused = resultsCol.findFocus();
            Object key = focused != null ? focused.getTag() : null;
            renderResults(input.getText().toString());
            if (focused != null) {
                View match = key == null ? null : resultsCol.findViewWithTag(key);
                if (match == null) match = firstResultTile;
                (match == null ? input : match).requestFocus();
            }
        }
    }

    void prepareForOpen() {
        if (input.length() > 0) input.setText("");
        else renderResults("");
    }

    void focusInput(boolean showIme) {
        input.requestFocus();
        if (showIme) showKeyboard();
    }

    void hideKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(input.getWindowToken(), 0);
        } catch (Exception ignored) {
        }
    }

    // The floating dock overlaps the untransformed result bounds during expansion.
    // Resolve neighbours in logical rows, even if a repeated press precedes the next frame.
    boolean moveResult(KeyEvent event) {
        int code = event.getKeyCode();
        if (code != KeyEvent.KEYCODE_DPAD_UP && code != KeyEvent.KEYCODE_DPAD_DOWN
                && code != KeyEvent.KEYCODE_DPAD_LEFT && code != KeyEvent.KEYCODE_DPAD_RIGHT) return false;
        View current = resultsCol.findFocus();
        if (current == null || !(current.getParent() instanceof LinearLayout)) return false;
        LinearLayout row = (LinearLayout) current.getParent();
        int rowIndex = resultsCol.indexOfChild(row);
        if (rowIndex < 0) return false;
        if (event.getAction() != KeyEvent.ACTION_DOWN || scroll.throttle(event)) return true;
        int column = row.indexOfChild(current);
        View next = null;
        if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) {
            next = row.getChildAt(column + (code == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1));
        } else {
            int step = code == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1;
            for (int i = rowIndex + step; i >= 0 && i < resultsCol.getChildCount(); i += step) {
                View candidate = resultsCol.getChildAt(i);
                if (!(candidate instanceof LinearLayout)) continue;
                LinearLayout destination = (LinearLayout) candidate;
                for (int c = Math.min(column, destination.getChildCount() - 1); c >= 0; c--) {
                    if (destination.getChildAt(c).isFocusable()) {
                        next = destination.getChildAt(c);
                        break;
                    }
                }
                if (next != null) break;
            }
            if (next == null && step < 0) next = input;
        }
        if (next != null && next.isFocusable() && next.requestFocus()) {
            int dir = code == KeyEvent.KEYCODE_DPAD_UP ? View.FOCUS_UP
                    : code == KeyEvent.KEYCODE_DPAD_DOWN ? View.FOCUS_DOWN
                    : code == KeyEvent.KEYCODE_DPAD_LEFT ? View.FOCUS_LEFT : View.FOCUS_RIGHT;
            root.playSoundEffect(android.view.SoundEffectConstants.getContantForFocusDirection(dir));
        }
        return true;
    }

    private static String searchable(String text) {
        return text == null ? "" : text.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}\\p{M}]", "");
    }

    private void renderResults(String rawQuery) {
        resultsCol.removeAllViews();
        firstResultTile = null;
        scroll.resetScroll();

        String q = searchable(rawQuery);
        List<Integer> startsWith = new ArrayList<>();
        List<Integer> contains = new ArrayList<>();
        int total = adapter.appCount();
        for (int i = 0; i < total; i++) {
            String label = adapter.labelAt(i);
            String pkg = adapter.packageAt(i);
            String lLow = searchable(label);
            String pLow = searchable(pkg);
            if (q.isEmpty()) {
                startsWith.add(i);
            } else if (lLow.startsWith(q)) {
                startsWith.add(i);
            } else if (lLow.contains(q) || pLow.contains(q)) {
                contains.add(i);
            }
        }
        startsWith.addAll(contains);

        List<QuickShortcut> matchedShortcuts = new ArrayList<>();
        if (!q.isEmpty()) {
            for (QuickShortcut s : shortcuts) {
                if (searchable(s.labelEn).contains(q)
                        || searchable(s.labelTa).contains(q)
                        || searchable(s.keywords).contains(q)) {
                    matchedShortcuts.add(s);
                }
            }
        }

        if (q.isEmpty()) {
            sectionHint.setText((isTamil ? "அனைத்து செயலிகள்" : "All apps") + " (" + startsWith.size() + ")");
        } else {
            int found = startsWith.size() + matchedShortcuts.size();
            sectionHint.setText(found == 0
                    ? (isTamil ? "முடிவுகள் ஏதுமில்லை" : "No matches found")
                    : ((isTamil ? "முடிவுகள்" : "Results") + " (" + found + ")"));
        }

        int availW = activity.getResources().getDisplayMetrics().widthPixels
                - theme.dp(HomeTheme.SIDE_PAD_DP * 2);
        int gap = theme.dp(HomeTheme.GRID_GAP_DP);
        int cols = HomeTheme.GRID_COLS;
        int tileW = (availW - gap * (cols - 1)) / cols;
        int tileH = Math.round(tileW * 9f / 16f);

        LinearLayout row = null;
        int col = 0;
        for (int idx = 0; idx < startsWith.size(); idx++) {
            final int appIndex = startsWith.get(idx);
            if (col == 0) {
                row = new LinearLayout(activity);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setClipChildren(false);
                row.setClipToPadding(false);
                LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rLp.bottomMargin = theme.dp(8);
                resultsCol.addView(row, rLp);
            }
            View cell = HomeAppGrid.makeBannerCard(activity, theme, adapter, appIndex,
                    false, false, 1.11f, false, (index, card, grid) -> {
                        callbacks.onItemFocused();
                        if (card.getParent() instanceof View) {
                            ((View) card.getParent()).setTranslationZ(theme.dp(22));
                        }
                    }, index -> {
                        hideKeyboard();
                        callbacks.onAppClicked(index);
                    }, index -> {});
            cell.setLongClickable(false);
            cell.setId(View.generateViewId());
            cell.setContentDescription(adapter.labelAt(appIndex));
            cell.setTag(adapter.packageAt(appIndex));
            if (idx < cols) cell.setNextFocusUpId(input.getId());
            if (firstResultTile == null) firstResultTile = cell;
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(tileW, tileH);
            if (col > 0) cLp.setMarginStart(gap);
            row.addView(cell, cLp);
            col = (col + 1) % cols;
        }
        if (row != null && col > 0) {
            while (col < cols) {
                LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(tileW, 1);
                sp.setMarginStart(gap);
                row.addView(new View(activity), sp);
                col++;
            }
        }

        if (!matchedShortcuts.isEmpty()) {
            TextView sHdr = new TextView(activity);
            sHdr.setText(isTamil ? "அமைப்புகள்" : "Settings");
            sHdr.setTextColor(0x99DADADA);
            sHdr.setTextSize(13f);
            sHdr.setTypeface(theme.fontMedium);
            LinearLayout.LayoutParams shLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            shLp.topMargin = theme.dp(12);
            shLp.bottomMargin = theme.dp(8);
            resultsCol.addView(sHdr, shLp);

            int column = 0;
            for (QuickShortcut shortcut : matchedShortcuts) {
                if (column == 0) {
                    row = new LinearLayout(activity);
                    row.setClipChildren(false);
                    resultsCol.addView(row, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                }
                View item = HomeSettingsPane.makeTile(activity, theme, shortcut.iconRes,
                        isTamil ? shortcut.labelTa : shortcut.labelEn, null, () -> {
                            hideKeyboard();
                            shortcut.action.run();
                        }, callbacks::onItemFocused);
                item.setId(View.generateViewId());
                item.setTag(shortcut);
                if (startsWith.isEmpty() && matchedShortcuts.indexOf(shortcut) < cols) item.setNextFocusUpId(input.getId());
                if (firstResultTile == null) firstResultTile = item;
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(tileW, theme.dp(HomeTheme.SETTINGS_CARD_H_DP));
                if (column > 0) lp.setMarginStart(gap);
                lp.bottomMargin = gap;
                row.addView(item, lp);
                column = (column + 1) % cols;
            }
        }
    }

    private TextView makePillButton(String text, Runnable onClick) {
        TextView btn = new TextView(activity);
        btn.setText(text);
        btn.setTextColor(HomeTheme.GRAY_50);
        btn.setTextSize(13f);
        btn.setTypeface(theme.fontMedium);
        btn.setFocusable(true);
        btn.setClickable(true);
        btn.setPadding(theme.dp(16), theme.dp(7), theme.dp(16), theme.dp(7));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF383838);
        bg.setCornerRadius(theme.dp(16));
        btn.setBackground(bg);
        btn.setOnFocusChangeListener((v, f) -> {
            bg.setColor(f ? 0xFFF0F0F0 : 0xFF383838);
            btn.setTextColor(f ? 0xFF1A1A1A : HomeTheme.GRAY_50);
            if (f) callbacks.onItemFocused();
        });
        btn.setOnClickListener(v -> onClick.run());
        return btn;
    }

    private void showKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
        } catch (Exception ignored) {
        }
    }
}
