package com.iyal.tv.launcher;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Full-screen TV settings. Focus stays at 184dp while the list moves under it. */
final class LauncherSettingsPanel extends LinearLayout {
    private final float density;
    private final boolean motion;
    private final TextView category, detail;
    private final ImageView symbol;
    private final FrameLayout host, viewport;
    private final LinearLayout rows;
    private final View selector;
    private final ScrollView detailScroll;
    private View selected;
    private int categoryIcon;
    private CharSequence pageHint;

    LauncherSettingsPanel(Activity activity, CharSequence title, boolean animate) {
        super(activity);
        density = getResources().getDisplayMetrics().density;
        motion = animate;
        setOrientation(HORIZONTAL);
        setBackgroundColor(HomeTheme.BG_BASE);
        LinearLayout identity = new LinearLayout(activity);
        identity.setOrientation(VERTICAL);
        identity.setGravity(Gravity.CENTER_HORIZONTAL);
        identity.setPadding(0, dp(186), 0, 0);
        addView(identity, column(360));
        symbol = new ImageView(activity);
        symbol.setColorFilter(0xFFF0F0F0);
        identity.addView(symbol, dp(136), dp(136));
        category = new TextView(activity);
        category.setId(R.id.panelTitle);
        category.setGravity(Gravity.CENTER_HORIZONTAL);
        category.setTextSize(26);
        category.setTextColor(0xFFF0F0F0);
        category.setTypeface(android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL));
        category.setPadding(0, dp(8), 0, 0);
        identity.addView(category, dp(256), LayoutParams.WRAP_CONTENT);

        viewport = new FrameLayout(activity);
        viewport.setBackgroundColor(0xFF252525);
        addView(viewport, column(300));
        selector = new View(activity);
        selector.setId(R.id.highlight);
        selector.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFFF0F0F0, 0xFFDADADA}));
        selector.setAlpha(0);
        FrameLayout.LayoutParams bar = new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(64));
        bar.topMargin = dp(184);
        viewport.addView(selector, bar);

        host = new FrameLayout(activity) {
            @Override protected void onMeasure(int width, int height) {
                super.onMeasure(width, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            }
        };
        host.setId(R.id.rowsHost);
        viewport.addView(host, LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        rows = new LinearLayout(activity);
        rows.setOrientation(VERTICAL);
        rows.setId(R.id.rows);
        host.addView(rows, LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);

        detailScroll = new ScrollView(activity);
        detailScroll.setVerticalScrollBarEnabled(false);
        detailScroll.setOverScrollMode(OVER_SCROLL_NEVER);
        detailScroll.setFocusable(false);
        detailScroll.setBackgroundColor(0xFF1E1E1E);
        addView(detailScroll, column(300));
        detail = new TextView(activity);
        detail.setTextSize(14);
        detail.setTextColor(0xFFC2C2C2);
        detail.setTypeface(UiFont.get(activity, R.string.font_regular));
        detail.setLineSpacing(dp(2), 1.07f);
        detail.setPadding(dp(40), dp(202), dp(50), dp(40));
        detailScroll.addView(detail, LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        setPage(title);
    }

    private int dp(int value) { return Math.round(density * value); }
    private LayoutParams column(int weight) { return new LayoutParams(0, LayoutParams.MATCH_PARENT, weight); }

    void setPage(CharSequence title) {
        category.setText(title);
        categoryIcon = R.drawable.ic_tile_system;
        pageHint = "";
        int[][] pages = {
            {R.string.about_update_title, R.drawable.ic_tile_update, R.string.update_hint},
            {R.string.about_app_title, R.drawable.ic_tile_about, R.string.about_hint},
            {R.string.about_from, R.drawable.ic_tile_account, R.string.about_hint},
            {R.string.legal_privacy_title, R.drawable.ic_tile_about, R.string.about_hint},
            {R.string.legal_terms_title, R.drawable.ic_tile_about, R.string.about_hint},
            {R.string.legal_oss_title, R.drawable.ic_tile_about, R.string.about_hint},
            {R.string.about_title, R.drawable.ic_tile_about, R.string.about_hint},
            {R.string.language_label, R.drawable.ic_tile_globe, R.string.language_hint},
            {R.string.profile_manage_title, R.drawable.ic_tile_account, R.string.profiles_hint},
            {R.string.audio_output, R.drawable.ic_tile_audio, R.string.audio_hint},
            {R.string.remap_title, R.drawable.ic_tile_remote, R.string.remap_add_hint},
        };
        for (int[] page : pages) {
            if (getResources().getString(page[0]).contentEquals(title)) {
                categoryIcon = page[1];
                pageHint = getResources().getString(page[2]);
                break;
            }
        }
        symbol.setImageResource(categoryIcon);
        selected = null;
        selector.setAlpha(0);
        host.animate().cancel();
        detail.setText(pageHint);
        if (motion && isLaidOut()) {
            setAlpha(0.4f);
            animate().alpha(1).setDuration(180).start();
        }
    }

    void styleRow(View row) {
        row.setPaddingRelative(dp(24), 0, dp(25), 0);
        TextView title = row.findViewById(R.id.title);
        title.setTextSize(16);
        title.setTextColor(0xFFC2C2C2);
        ImageView icon = row.findViewById(R.id.icon);
        icon.setVisibility(GONE);
        ((MarginLayoutParams) ((View) title.getParent()).getLayoutParams()).setMarginStart(0);
        row.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
            if (v.hasFocus() && (v != selected || t != ot)) focusRow(v);
        });
    }

    void focusRow(View row) {
        if (!row.hasFocus() || row.getHeight() == 0) return;
        boolean first = selected == null || selected.getParent() != rows;
        if (!first) paintRow(selected, false);
        selected = row;
        paintRow(row, true);
        selector.setAlpha(1);
        host.animate().cancel();
        float y = dp(184) - row.getTop();
        if (!motion || first) host.setTranslationY(y);
        else host.animate().translationY(y).setDuration(220).setInterpolator(HomeTheme.EASE).start();
        updateDetail(row);
    }

    private void paintRow(View row, boolean active) {
        int color = active ? HomeTheme.BG_BASE : 0xFFC2C2C2;
        ((TextView) row.findViewById(R.id.title)).setTextColor(color);
        ((TextView) row.findViewById(R.id.status)).setTextColor(active ? 0xFF424242 : 0xFFAAAAAA);
        ((ImageView) row.findViewById(R.id.check)).setColorFilter(color);
    }

    void updateDetail(View row) {
        if (row != selected) return;
        TextView status = row.findViewById(R.id.status);
        CharSequence body = row.getContentDescription();
        if (body == null && pageHint.length() == 0
                && status.getVisibility() == VISIBLE) body = status.getText();
        if (body == null || body.length() == 0) body = pageHint;
        if (body.length() == 0) body = ((TextView) row.findViewById(R.id.title)).getText();
        detail.setText(body);
        detailScroll.scrollTo(0, 0);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        int key = event.getKeyCode();
        if (key == KeyEvent.KEYCODE_DPAD_RIGHT || key == KeyEvent.KEYCODE_DPAD_LEFT) {
            int direction = key == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1;
            if (detailScroll.canScrollVertically(direction)) {
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    detailScroll.scrollBy(0, direction * dp(240));
                }
                return true;
            }
        }
        if (key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN) {
            int direction = key == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : -1;
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                for (int i = rows.indexOfChild(rows.findFocus()) + direction;
                     i >= 0 && i < rows.getChildCount(); i += direction) {
                    if (rows.getChildAt(i).requestFocus()) {
                        playSoundEffect(direction > 0 ? android.view.SoundEffectConstants.NAVIGATION_DOWN
                                : android.view.SoundEffectConstants.NAVIGATION_UP);
                        break;
                    }
                }
            }
            return true;
        }
        return super.dispatchKeyEvent(event);
    }
}
