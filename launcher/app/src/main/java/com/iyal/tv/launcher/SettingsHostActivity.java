package com.iyal.tv.launcher;

import android.os.Bundle;

/**
 * Real Activity host for LauncherSettingsPanel sub-pages (Special access, Sound output, Button
 * remapper, Profiles, Language, Software update, About). Keeps an opaque window underneath
 * launchMode=0 external drawers and saves/restores the open page and focused row across recreation.
 */
public class SettingsHostActivity extends MainActivity {
    static final String EXTRA_PAGE = "settings_page";
    static final String EXTRA_FOCUS_ROW = "settings_focus_row";
    static final String EXTRA_SPECIAL_SUB = "settings_special_sub";
    static final String EXTRA_SPECIAL_RETURN_ROW = "settings_special_return_row";

    @Override
    protected boolean overlayMode() {
        return true;
    }

    @Override
    protected boolean settingsHostMode() {
        return true;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (isFinishing() || isDestroyed()) return;
        Bundle src = savedInstanceState != null ? savedInstanceState : getIntent().getExtras();
        int page = src != null ? src.getInt(EXTRA_PAGE, HomeShell.SUB_SPECIAL) : HomeShell.SUB_SPECIAL;
        int focusRow = src != null ? src.getInt(EXTRA_FOCUS_ROW, 0) : 0;
        int specialSub = src != null ? src.getInt(EXTRA_SPECIAL_SUB, -1) : -1;
        int specialReturn = src != null ? src.getInt(EXTRA_SPECIAL_RETURN_ROW, -1) : -1;
        launchHostedSettingsPage(page, focusRow, specialSub, specialReturn);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        saveHostedSettingsState(outState);
    }

    @Override
    public void onBackPressed() {
        if (!handleHostedBack()) finish();
    }
}
