package com.iyal.tv.launcher;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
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
 * Local offline App & Settings quick-search overlay matching the #1A1A1A / Elvan Sans TV style.
 * Zero network calls, instant filtering, DPAD straight from search input into matching app tiles.
 */
final class HomeSearchOverlay {
    interface Callbacks {
        void onAppClicked(int appIndex);
        void onSystemAction(String settingsAction);
        void onSettingsSubpage(int page);
        void onClosed();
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
    private final ScrollView scroll;
    private final LinearLayout resultsCol;
    private final List<QuickShortcut> shortcuts = new ArrayList<>();

    private boolean isTamil;
    private boolean open = false;
    private View firstResultTile;
    private View backButton;

    HomeSearchOverlay(Activity activity, AppAdapter adapter, HomeTheme theme,
                      boolean isTamil, Callbacks callbacks) {
        this.activity = activity;
        this.adapter = adapter;
        this.theme = theme;
        this.isTamil = isTamil;
        this.callbacks = callbacks;

        int sidePad = theme.dp(HomeTheme.SIDE_PAD_DP);

        root = new FrameLayout(activity);
        root.setBackgroundColor(HomeTheme.BG_BASE);
        root.setVisibility(View.GONE);
        root.setAlpha(0f);
        root.setClickable(true);
        root.setFocusable(false);
        root.setTranslationZ(90f * theme.d);
        root.setElevation(90f * theme.d);

        LinearLayout shell = new LinearLayout(activity);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setClipChildren(false);
        shell.setClipToPadding(false);
        shell.setPadding(sidePad, theme.dp(34), sidePad, theme.dp(24));
        root.addView(shell, HomeTheme.matchParent());

        // Header row: back button + title
        LinearLayout topRow = new LinearLayout(activity);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView heading = new TextView(activity);
        heading.setText(isTamil ? "தேடல்" : "Search");
        heading.setTag("search_heading");
        heading.setTextColor(HomeTheme.GRAY_50);
        heading.setTextSize(26f);
        heading.setTypeface(theme.fontMedium);
        topRow.addView(heading, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView closeBtn = makePillButton(isTamil ? "மூடு" : "Close", this::close);
        closeBtn.setTag("search_close");
        backButton = closeBtn;
        topRow.addView(closeBtn);
        shell.addView(topRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Search input box
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(theme.dp(18), 0, theme.dp(12), 0);
        GradientDrawable boxBg = new GradientDrawable();
        boxBg.setColor(0xFF2A2A2A);
        boxBg.setCornerRadius(theme.dp(10));
        boxBg.setStroke(theme.dp(1.5f), 0x44FFFFFF);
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
            boxBg.setStroke(theme.dp(f ? 2.2f : 1.5f), f ? 0xFFF3E4D0 : 0x44FFFFFF);
            icon.setColorFilter(f ? HomeTheme.GRAY_50 : HomeTheme.GRAY_300);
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
                backButton.requestFocus();
                return true;
            }
            return false;
        });
        box.addView(input, new LinearLayout.LayoutParams(0, theme.dp(48), 1f));

        clearBtn = makePillButton(isTamil ? "அழி" : "Clear", () -> {
            input.setText("");
            input.requestFocus();
        });
        clearBtn.setTag("search_clear");
        clearBtn.setVisibility(View.GONE);
        box.addView(clearBtn);

        LinearLayout.LayoutParams boxLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, theme.dp(50));
        boxLp.topMargin = theme.dp(16);
        shell.addView(box, boxLp);

        sectionHint = new TextView(activity);
        sectionHint.setTextColor(0x99DADADA);
        sectionHint.setTextSize(13f);
        sectionHint.setTypeface(theme.fontMedium);
        LinearLayout.LayoutParams shLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        shLp.topMargin = theme.dp(18);
        shLp.bottomMargin = theme.dp(8);
        shell.addView(sectionHint, shLp);

        scroll = new ScrollView(activity);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setClipChildren(false);
        scroll.setClipToPadding(false);
        resultsCol = new LinearLayout(activity);
        resultsCol.setOrientation(LinearLayout.VERTICAL);
        resultsCol.setClipChildren(false);
        resultsCol.setClipToPadding(false);
        resultsCol.setPadding(theme.dp(4), theme.dp(6), theme.dp(4), theme.dp(24));
        scroll.addView(resultsCol, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        shell.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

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
    boolean isOpen() { return open; }

    void syncLocale(boolean isTamil) {
        this.isTamil = isTamil;
        View h = root.findViewWithTag("search_heading");
        if (h instanceof TextView) ((TextView) h).setText(isTamil ? "தேடல்" : "Search");
        View c = root.findViewWithTag("search_close");
        if (c instanceof TextView) ((TextView) c).setText(isTamil ? "மூடு" : "Close");
        clearBtn.setText(isTamil ? "அழி" : "Clear");
        input.setHint(isTamil ? "செயலிகள் அல்லது அமைப்புகளைத் தேடு..." : "Search apps or settings...");
        if (open) renderResults(input.getText() == null ? "" : input.getText().toString());
    }

    void open() {
        open = true;
        input.setText("");
        renderResults("");
        root.setVisibility(View.VISIBLE);
        root.animate().cancel();
        root.setAlpha(0f);
        root.animate().alpha(1f).setDuration(180).setInterpolator(HomeTheme.EASE).start();
        root.post(() -> {
            input.requestFocus();
            showKeyboard();
        });
    }

    void close() {
        if (!open) return;
        open = false;
        hideKeyboard();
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

    private void renderResults(String rawQuery) {
        resultsCol.removeAllViews();
        firstResultTile = null;
        scroll.scrollTo(0, 0);

        String q = rawQuery == null ? "" : rawQuery.trim().toLowerCase(Locale.ROOT);
        List<Integer> startsWith = new ArrayList<>();
        List<Integer> contains = new ArrayList<>();
        int total = adapter.appCount();
        for (int i = 0; i < total; i++) {
            String label = adapter.labelAt(i);
            String pkg = adapter.packageAt(i);
            String lLow = label == null ? "" : label.toLowerCase(Locale.ROOT);
            String pLow = pkg == null ? "" : pkg.toLowerCase(Locale.ROOT);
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
                if (s.labelEn.toLowerCase(Locale.ROOT).contains(q)
                        || s.labelTa.toLowerCase(Locale.ROOT).contains(q)
                        || s.keywords.contains(q)) {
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
                - theme.dp(HomeTheme.SIDE_PAD_DP * 2) - theme.dp(8);
        int gap = theme.dp(HomeTheme.GRID_GAP_DP);
        int cols = HomeTheme.GRID_COLS;
        int tileW = (availW - gap * (cols - 1)) / cols;
        int tileH = Math.round(tileW * 9f / 16f);

        // App grid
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
                rLp.bottomMargin = gap;
                resultsCol.addView(row, rLp);
            }
            LinearLayout cell = new LinearLayout(activity);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setClipChildren(false);

            FrameLayout tile = HomeAppGrid.buildSharpBannerSurface(
                    activity, theme, adapter, appIndex, HomeTheme.CARD_RADIUS_DP * theme.d);
            tile.setId(View.generateViewId());
            tile.setFocusable(true);
            tile.setClickable(true);
            GradientDrawable focusRing = new GradientDrawable();
            focusRing.setColor(Color.TRANSPARENT);
            focusRing.setCornerRadius(HomeTheme.CARD_RADIUS_DP * theme.d);
            focusRing.setStroke(theme.dp(3), Color.TRANSPARENT);
            View ringOverlay = new View(activity);
            ringOverlay.setBackground(focusRing);
            tile.addView(ringOverlay, HomeTheme.matchParent());

            if (idx < cols) tile.setNextFocusUpId(input.getId());
            tile.setOnFocusChangeListener((v, f) -> {
                focusRing.setStroke(theme.dp(f ? 3 : 0), f ? 0xFFF3E4D0 : Color.TRANSPARENT);
                v.animate().scaleX(f ? 1.07f : 1f).scaleY(f ? 1.07f : 1f)
                        .setDuration(f ? 180 : 100).setInterpolator(HomeTheme.EASE).start();
                v.setTranslationZ(f ? 6f * theme.d : 0f);
            });
            tile.setOnClickListener(v -> {
                close();
                callbacks.onAppClicked(appIndex);
            });
            if (firstResultTile == null) firstResultTile = tile;

            cell.addView(tile, new LinearLayout.LayoutParams(tileW, tileH));

            TextView name = new TextView(activity);
            name.setText(adapter.labelAt(appIndex));
            name.setTextColor(0xCCE8E8E8);
            name.setTextSize(12f);
            name.setTypeface(theme.fontRegular);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setGravity(Gravity.CENTER_HORIZONTAL);
            LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(
                    tileW, ViewGroup.LayoutParams.WRAP_CONTENT);
            nLp.topMargin = theme.dp(5);
            cell.addView(name, nLp);

            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(tileW, ViewGroup.LayoutParams.WRAP_CONTENT);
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

        // Settings quick-match row (only when searching)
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

            for (QuickShortcut s : matchedShortcuts) {
                LinearLayout item = new LinearLayout(activity);
                item.setOrientation(LinearLayout.HORIZONTAL);
                item.setGravity(Gravity.CENTER_VERTICAL);
                item.setFocusable(true);
                item.setClickable(true);
                item.setPadding(theme.dp(16), theme.dp(12), theme.dp(16), theme.dp(12));
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(0xFF2A2A2A);
                bg.setCornerRadius(theme.dp(8));
                item.setBackground(bg);
                item.setOnFocusChangeListener((v, f) -> {
                    bg.setColor(f ? 0xFF3E3E3E : 0xFF2A2A2A);
                    bg.setStroke(theme.dp(f ? 2 : 0), f ? 0xFFF3E4D0 : Color.TRANSPARENT);
                });
                item.setOnClickListener(v -> {
                    close();
                    s.action.run();
                });

                ImageView iv = new ImageView(activity);
                iv.setImageResource(s.iconRes);
                iv.setColorFilter(HomeTheme.GRAY_50);
                LinearLayout.LayoutParams ivLp = new LinearLayout.LayoutParams(theme.dp(24), theme.dp(24));
                ivLp.setMarginEnd(theme.dp(14));
                item.addView(iv, ivLp);

                TextView tv = new TextView(activity);
                tv.setText(isTamil ? s.labelTa : s.labelEn);
                tv.setTextColor(HomeTheme.GRAY_50);
                tv.setTextSize(15f);
                tv.setTypeface(theme.fontMedium);
                item.addView(tv);

                if (firstResultTile == null) firstResultTile = item;
                LinearLayout.LayoutParams itLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                itLp.bottomMargin = theme.dp(8);
                resultsCol.addView(item, itLp);
            }
        }
    }

    private TextView makePillButton(String text, Runnable onClick) {
        TextView btn = new TextView(activity);
        btn.setText(text);
        btn.setTextColor(HomeTheme.GRAY_50);
        btn.setTextSize(14f);
        btn.setTypeface(theme.fontMedium);
        btn.setFocusable(true);
        btn.setClickable(true);
        btn.setPadding(theme.dp(18), theme.dp(8), theme.dp(18), theme.dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF383838);
        bg.setCornerRadius(theme.dp(18));
        btn.setBackground(bg);
        btn.setOnFocusChangeListener((v, f) -> {
            bg.setColor(f ? 0xFFF0F0F0 : 0xFF383838);
            btn.setTextColor(f ? 0xFF1A1A1A : HomeTheme.GRAY_50);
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

    private void hideKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(input.getWindowToken(), 0);
        } catch (Exception ignored) {
        }
    }
}
