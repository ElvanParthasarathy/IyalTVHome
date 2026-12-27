package com.iyal.tv.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputFilter;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * The profile screen that covers Home: "Who's watching?" with one avatar per profile (like Google TV's account
 * screen), an editor to make a profile (a typed name, a character, a gradient).
 * Built in code from vector avatars, so there are no images to size.
 */
final class ProfilePicker extends FrameLayout {
    interface Listener {
        /** A profile was chosen: the screen is done. */
        void onChosen(Profiles.Profile profile);
    }

    private static final int BG = HomeTheme.BG_BASE, TEXT = 0xFFF0F0F0, DIM = 0xFFC2C2C2, ACCENT = 0xFFF0F0F0;
    private final Listener listener;
    private Runnable onManageAccounts;
    private final float d;
    private boolean editMode;
    /** Editor state. */
    private Profiles.Profile editing;
    private int shape, color;
    private boolean firstRun;
    private LinearLayout page;
    private EditText nameField;
    private View previewHost;
    private String draftName = "";
    private LinearLayout colorChoices;
    private final java.util.List<AvatarView> shapeChoices = new java.util.ArrayList<>();
    private boolean motion = true;

    void setMotionEnabled(boolean enabled) { motion = enabled; }

    private void useProfileBackdrop() {
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF3D3D3D, HomeTheme.BG_BASE});
        bg.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        bg.setGradientCenter(.35f, .3f);
        bg.setGradientRadius(getResources().getDisplayMetrics().widthPixels * .7f);
        setBackground(bg);
    }

    private void revealPage(View view) {
        if (!motion) return;
        view.setAlpha(0f);
        view.setTranslationX(20f * d);
        view.animate().alpha(1f).translationX(0f).setDuration(250L)
                .setInterpolator(HomeTheme.EASE).start();
    }

    ProfilePicker(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        this.d = context.getResources().getDisplayMetrics().density;
        // Exact Fire TV charcoal background (zero bluish Google TV radial tint)
        useProfileBackdrop();
        setClickable(true);
        setFocusable(false);
        setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
        // The TV's keyboard would open by itself over the name and take the arrow keys, so the window starts with it hidden
        // and the screen does not pan. That is only for the start: "always hidden" is applied every time the window gets
        // the focus back, and the keyboard's microphone opens the Google voice screen, so on coming back it hid the
        // keyboard and dropped the dictated text. After the first moment the window leaves the keyboard as it is.
        if (context instanceof android.app.Activity) {
            final android.view.Window window = ((android.app.Activity) context).getWindow();
            window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
                    | android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
            postDelayed(() -> window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
                    | android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED), 900);
        }
    }

    private boolean fromSettings;
    /** Only the first showing of the list slides in; the Edit toggle redraws it plainly. */
    private boolean entrance = true;

    // ---- entry points ------------------------------------------------------------------------------------------------
    /** First run: nobody yet, so ask for a name. Otherwise the list of people. */
    void start() {
        start(false);
    }

    /**
     * atLaunch: the TV has just started (or the launcher has), so the screen waits for its window to be in front before it
     * comes in. Opened by the owner from Home (the profile button) it comes in at once: no focus event follows then, and
     * waiting for one made the screen appear seconds after the tap.
     */
    void start(boolean atLaunch) {
        fromSettings = false;
        waitingToShow = false;
        setAlpha(1f);
        if (Profiles.needsNameSetup(getContext())) {
            showEditor(Profiles.active(getContext()), true);
        } else showChooser();
    }

    private boolean waitingToShow;
    private LinearLayout entranceCol, entranceRow;

    /** The texts fade in, then each picture rises in turn. */
    private void playEntrance() {
        LinearLayout col = entranceCol, row = entranceRow;
        if (col == null || row == null) return;
        entranceCol = entranceRow = null;
        for (int i = 0; i < col.getChildCount(); i++) {
            View v = col.getChildAt(i);
            if (v == row) continue;
            v.animate().alpha(1f).setStartDelay(i * 24L).setDuration(180).start();
        }
        for (int i = 0; i < row.getChildCount(); i++) {
            View v = row.getChildAt(i);
            v.animate().alpha(1f).translationY(0f).setStartDelay(40 + i * 24L).setDuration(250)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator(1.8f)).start();
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasWindowFocus) {
        super.onWindowFocusChanged(hasWindowFocus);
        if (hasWindowFocus && waitingToShow) {
            // Within the first minute or so after power-on the boot animation may still be fading out: wait a little longer.
            boolean justBooted = android.os.SystemClock.elapsedRealtime() < 90_000;
            postDelayed(this::showNow, justBooted ? 1600 : 150);
        }
    }

    private void showNow() {
        if (!waitingToShow) return;
        waitingToShow = false;
        animate().alpha(1f).setDuration(650).setInterpolator(new android.view.animation.DecelerateInterpolator(1.4f)).start();
        playEntrance();
    }

    /** Open directly to edit a profile (p) or add one (null) from Settings. */
    void startEdit(Profiles.Profile p) {
        fromSettings = true;
        showEditor(p, false);
    }

    /** Back: out of the editor to the list. The list itself cannot be left without choosing someone. */
    boolean onBack() {
        if (busy || page == null) return true;
        if ("avatars".equals(page.getTag())) {
            showEditorForm();
            return true;
        }
        if (Boolean.TRUE.equals(page.getTag())) {   // the editor
            if (firstRun) return true;
            hideKeyboard();
            if (fromSettings) {
                leaveToSettings();
                return true;
            }
            showChooser();
            return true;
        }
        if (editMode) {
            editMode = false;
            showChooser();
        }
        return true;
    }

    // ---- the list of people --------------------------------------------------------------------------------------------
    private void showChooser() {
        removeAllViews();
        // Exact Fire TV profile_picker_fragment.xml layout
        FrameLayout stage = new FrameLayout(getContext());
        stage.setClipChildren(false);
        stage.setClipToPadding(false);

        LinearLayout col = new LinearLayout(getContext());
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setClipChildren(false);
        col.setClipToPadding(false);
        page = col;
        col.setTag(Boolean.FALSE);

        TextView heading = label(getContext().getString(editMode ? R.string.profile_pick_edit : R.string.profile_whos),
                32, TEXT, false);
        LinearLayout.LayoutParams hLp = lp(0, 140, 0, 38);
        hLp.gravity = Gravity.CENTER_HORIZONTAL;
        col.addView(heading, hLp);

        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        View first = null;
        Profiles.Profile active = Profiles.active(getContext());
        List<Profiles.Profile> profiles = Profiles.list(getContext());
        for (int i = 0; i < profiles.size(); i++) {
            Profiles.Profile p = profiles.get(i);
            android.graphics.drawable.Drawable avatar = Profiles.loadAvatarDrawable(getContext(), p, (int) (104 * d));
            View tile = tile(avatar, p.name, false);
            tile.setOnClickListener(v -> choose(p));
            tiles.put(p.id, tile);
            LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams((int) (126 * d), ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) tLp.setMarginStart((int) (17.5f * d));
            row.addView(tile, tLp);
            if (active != null && p.id.equals(active.id)) first = tile;
            else if (first == null && active == null) first = tile;
        }
        View add = tile(null, getContext().getString(R.string.profile_add), true);
        add.setOnClickListener(v -> showEditor(null, false));
        LinearLayout.LayoutParams addLp = new LinearLayout.LayoutParams((int) (126 * d), ViewGroup.LayoutParams.WRAP_CONTENT);
        if (!profiles.isEmpty()) addLp.setMarginStart((int) (17.5f * d));
        row.addView(add, addLp);
        col.addView(row, lp(0, 0, 0, 0));

        col.addView(new View(getContext()), new LinearLayout.LayoutParams(1, 0, 1f));

        TextView pill = button(getContext().getString(R.string.manage_accounts));
        pill.setOnClickListener(v -> {
            if (onManageAccounts != null) onManageAccounts.run();
            else showChooser();
        });
        pill.setPadding((int) (24 * d), 0, (int) (24 * d), 0);
        pill.setMinWidth((int) (228 * d));
        LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (int) (36 * d));
        pillLp.bottomMargin = (int) (72 * d);
        pillLp.gravity = Gravity.CENTER_HORIZONTAL;
        col.addView(pill, pillLp);
        addView(col, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        unclip(this);
        (first != null ? first : add).requestFocus();
        if (entrance && motion) {
            // The first showing (after boot) comes in rather than appearing: the texts fade, each picture rises in turn.
            entrance = false;
            entranceCol = col;
            entranceRow = row;
            for (int i = 0; i < col.getChildCount(); i++) if (col.getChildAt(i) != row) col.getChildAt(i).setAlpha(0f);
            for (int i = 0; i < row.getChildCount(); i++) {
                row.getChildAt(i).setAlpha(0f);
                row.getChildAt(i).setTranslationY(16 * d);
            }
            if (!waitingToShow) playEntrance();
        }
    }

    private final java.util.Map<String, View> tiles = new java.util.HashMap<>();
    private boolean busy;

    private void choose(Profiles.Profile p) {
        Profiles.setActive(getContext(), p.id);
        View tile = tiles.get(p.id);
        finish(p, tile instanceof ViewGroup ? ((ViewGroup) tile).getChildAt(0) : null);
    }

    /**
     * The welcome, as part of choosing: the rest of the screen fades away while the chosen picture glides to the middle
     * and grows, and "வணக்கம், name" rises in under it. Then the launcher is told, and the screen leaves.
     */
    void finish(Profiles.Profile p, View face) {
        if (busy) return;
        busy = true;
        hideKeyboard();
        setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        if (!motion || page == null) {
            listener.onChosen(p);
            return;
        }
        page.animate().alpha(0f).translationY(-8f * d).setDuration(180L)
                .setInterpolator(HomeTheme.EASE).withEndAction(() -> listener.onChosen(p)).start();
    }

    private void showEditor(Profiles.Profile p, boolean first) {
        editing = p;
        firstRun = first;
        shape = p == null ? 0 : p.shape;
        color = p == null ? 4 : p.color;
        draftName = first || p == null ? "" : p.name;
        showEditorForm();
    }

    private void showEditorForm() {
        removeAllViews();
        shapeChoices.clear();
        colorChoices = null;
        LinearLayout col = column();
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(0, (int) (72 * d), 0, (int) (72 * d));
        page = col;
        col.setTag(Boolean.TRUE);
        col.addView(label(getContext().getString(firstRun ? R.string.profile_first
                : editing == null ? R.string.profile_new : R.string.profile_edit_one), 30, TEXT, false));
        TextView hint = label(getContext().getString(R.string.profile_setup_hint), 15, DIM, false);
        hint.setMaxLines(2);
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams((int) (580 * d), (int) (40 * d));
        hintLp.topMargin = (int) (16 * d);
        col.addView(hint, hintLp);

        LinearLayout form = new LinearLayout(getContext());
        form.setGravity(Gravity.CENTER_VERTICAL);
        previewHost = new FrameLayout(getContext());
        form.addView(previewHost, new LinearLayout.LayoutParams((int) (104 * d), (int) (104 * d)));
        refreshPreview();
        LinearLayout fields = new LinearLayout(getContext());
        fields.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams fieldsLp = new LinearLayout.LayoutParams((int) (228 * d), ViewGroup.LayoutParams.WRAP_CONTENT);
        fieldsLp.leftMargin = (int) (44 * d);
        form.addView(fields, fieldsLp);
        nameField = new EditText(getContext());
        nameField.setText(draftName);
        nameField.setHint(R.string.profile_name_hint);
        nameField.setHintTextColor(DIM);
        nameField.setTextColor(TEXT);
        nameField.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        nameField.setTypeface(UiFont.get(getContext(), R.string.font_regular));
        nameField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PERSON_NAME | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        nameField.setSingleLine(true);
        nameField.setGravity(Gravity.CENTER);
        nameField.setIncludeFontPadding(false);
        nameField.setFilters(new InputFilter[]{new InputFilter.LengthFilter(Profiles.MAX_NAME)});
        nameField.setImeOptions(EditorInfo.IME_ACTION_DONE);
        nameField.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        nameField.setShowSoftInputOnFocus(false);
        nameField.setPadding((int) (16 * d), 0, (int) (16 * d), 0);
        nameField.setBackground(focusBg(0xFF474747, 0xFF666666, 20));
        nameField.setOnClickListener(v -> {
            InputMethodManager imm = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(nameField, 0);
        });
        nameField.setOnEditorActionListener((v, action, event) -> { hideKeyboard(); return true; });
        fields.addView(nameField, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (40 * d)));
        TextView icon = button(getContext().getString(R.string.profile_icon));
        icon.setId(View.generateViewId());
        icon.setOnClickListener(v -> {
            draftName = nameField.getText().toString();
            hideKeyboard();
            showAvatarChooser();
        });
        nameField.setNextFocusDownId(icon.getId());
        nameField.setOnKeyListener((v, code, event) -> {
            if (code != KeyEvent.KEYCODE_DPAD_DOWN || event.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (icon.requestFocus()) playSoundEffect(android.view.SoundEffectConstants.NAVIGATION_DOWN);
            return true;
        });
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (40 * d));
        iconLp.topMargin = (int) (12 * d);
        fields.addView(icon, iconLp);
        col.addView(form, lp(0, 68, 0, 0));
        col.addView(new View(getContext()), new LinearLayout.LayoutParams(1, 0, 1f));
        LinearLayout buttons = new LinearLayout(getContext());
        buttons.setGravity(Gravity.CENTER);
        if (!firstRun) {
            TextView cancel = button(getContext().getString(R.string.profile_cancel));
            cancel.setOnClickListener(v -> { hideKeyboard(); if (fromSettings) leaveToSettings(); else showChooser(); });
            buttons.addView(cancel, new LinearLayout.LayoutParams((int) (168 * d), (int) (36 * d)));
        }
        TextView save = button(getContext().getString(R.string.profile_save));
        save.setOnClickListener(v -> save());
        LinearLayout.LayoutParams saveLp = new LinearLayout.LayoutParams((int) (168 * d), (int) (36 * d));
        saveLp.leftMargin = firstRun ? 0 : (int) (12 * d);
        buttons.addView(save, saveLp);
        col.addView(buttons);
        addView(col, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        unclip(this);
        nameField.requestFocus();
        revealPage(col);
    }

    private void showAvatarChooser() {
        removeAllViews();
        shapeChoices.clear();
        LinearLayout col = column();
        page = col;
        col.setTag("avatars");
        col.addView(label(getContext().getString(R.string.profile_icon), 30, TEXT, false), lp(0, 0, 0, 20));
        previewHost = new FrameLayout(getContext());
        col.addView(previewHost, new LinearLayout.LayoutParams((int) (88 * d), (int) (88 * d)));
        refreshPreview();
        LinearLayout grid = new LinearLayout(getContext());
        grid.setOrientation(LinearLayout.VERTICAL);
        for (int row = 0; row < (ProfileAvatar.CHARACTERS + 4) / 5; row++) {
            LinearLayout line = new LinearLayout(getContext());
            line.setGravity(Gravity.CENTER);
            for (int i = row * 5; i < Math.min(ProfileAvatar.CHARACTERS, row * 5 + 5); i++) {
                final int index = i;
                AvatarView choice = new AvatarView(getContext(), i, color, true);
                choice.setFocusable(true);
                choice.setContentDescription(i == ProfileAvatar.JAI_CHARACTER ? "Jai" : Integer.toString(i + 1));
                choice.setOnClickListener(v -> { shape = index; refreshPreview(); refreshShapes(); });
                choice.setOnFocusChangeListener((v, focused) -> {
                    v.animate().scaleX(focused ? 1.1f : 1f).scaleY(focused ? 1.1f : 1f)
                            .setDuration(motion ? 150L : 0L).setInterpolator(HomeTheme.EASE).start();
                    v.invalidate();
                });
                shapeChoices.add(choice);
                LinearLayout.LayoutParams choiceLp = new LinearLayout.LayoutParams((int) (58 * d), (int) (58 * d));
                choiceLp.setMargins((int) (9 * d), (int) (5 * d), (int) (9 * d), (int) (5 * d));
                line.addView(choice, choiceLp);
            }
            grid.addView(line);
        }
        col.addView(grid, lp(0, 16, 0, 0));
        colorChoices = new LinearLayout(getContext());
        colorChoices.setGravity(Gravity.CENTER);
        for (int i = 0; i < ProfileAvatar.GRADIENTS.length; i++) {
            final int index = i;
            View swatch = new View(getContext());
            GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, ProfileAvatar.GRADIENTS[i]);
            bg.setShape(GradientDrawable.OVAL);
            swatch.setBackground(bg);
            swatch.setFocusable(true);
            swatch.setOnClickListener(v -> { color = index; refreshPreview(); refreshShapes(); });
            swatch.setOnFocusChangeListener((v, focused) -> v.animate().scaleX(focused ? 1.15f : 1f)
                    .scaleY(focused ? 1.15f : 1f).setDuration(motion ? 120L : 0L).start());
            LinearLayout.LayoutParams swatchLp = new LinearLayout.LayoutParams((int) (30 * d), (int) (30 * d));
            swatchLp.setMargins((int) (6 * d), 0, (int) (6 * d), 0);
            colorChoices.addView(swatch, swatchLp);
        }
        col.addView(colorChoices, lp(0, 16, 0, 0));
        TextView done = button(getContext().getString(R.string.profile_done));
        done.setOnClickListener(v -> showEditorForm());
        LinearLayout.LayoutParams doneLp = new LinearLayout.LayoutParams((int) (228 * d), (int) (36 * d));
        doneLp.topMargin = (int) (24 * d);
        col.addView(done, doneLp);
        addView(col, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        unclip(this);
        refreshShapes();
        shapeChoices.get(Math.max(0, Math.min(shape, shapeChoices.size() - 1))).requestFocus();
        revealPage(col);
    }

    private void save() {
        String name = Profiles.clean(nameField.getText().toString());
        if (name.isEmpty()) {
            nameField.requestFocus();
            nameField.setHintTextColor(0xFFF28B82);
            return;
        }
        hideKeyboard();
        Profiles.Profile saved;
        if (editing == null) {
            saved = Profiles.add(getContext(), name, shape, color);
        } else {
            Profiles.update(getContext(), editing.id, name, shape, color);
            saved = new Profiles.Profile(editing.id, name, shape, color);
        }
        if (firstRun || editing == null) {
            Profiles.setActive(getContext(), saved.id);
            finish(saved, null);
        } else if (fromSettings) {
            leaveToSettings();
        } else {
            showChooser();
        }
    }

    /** Opened from Settings: the editor is the whole job, so leaving it closes the screen (the launcher gets the profile in use). */
    private void leaveToSettings() {
        Profiles.Profile act = Profiles.active(getContext());
        if (act != null) listener.onChosen(act);
        else showChooser();
    }

    private void refreshPreview() {
        ((FrameLayout) previewHost).removeAllViews();
        ((FrameLayout) previewHost).addView(new AvatarView(getContext(), shape, color, false),
                new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    /** The shape choices wear the colour chosen. */
    private void refreshShapes() {
        for (int i = 0; i < shapeChoices.size(); i++) shapeChoices.get(i).set(i, color, i == shape);
        if (colorChoices != null) {
            boolean editable = shape != ProfileAvatar.JAI_CHARACTER;
            colorChoices.setAlpha(editable ? 1f : .25f);
            for (int i = 0; i < colorChoices.getChildCount(); i++) {
                colorChoices.getChildAt(i).setFocusable(editable);
                colorChoices.getChildAt(i).setEnabled(editable);
            }
        }
    }

    // ---- pieces ------------------------------------------------------------------------------------------------------
    /** A view that grows when focused (or draws a ring) must not be cut off by the box of the row it is in. */
    private static void unclip(View v) {
        if (!(v instanceof ViewGroup)) return;
        ViewGroup g = (ViewGroup) v;
        g.setClipChildren(false);
        g.setClipToPadding(false);
        for (int i = 0; i < g.getChildCount(); i++) unclip(g.getChildAt(i));
    }

    private LinearLayout column() {
        LinearLayout col = new LinearLayout(getContext());
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        return col;
    }

    private LinearLayout.LayoutParams lp(int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.setMargins((int) (l * d), (int) (t * d), (int) (r * d), (int) (b * d));
        return p;
    }

    private TextView label(String text, int sp, int color, boolean bold) {
        TextView t = new TextView(getContext());
        t.setText(text);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setGravity(Gravity.CENTER);
        t.setIncludeFontPadding(false);
        t.setTypeface(UiFont.get(getContext(), bold ? R.string.font_medium : R.string.font_regular));
        return t;
    }

    /** One person in the list: Fire TV focus_plate.xml + add_button_circle.xml (zero radial glow). */
    private View tile(android.graphics.drawable.Drawable avatar, String name, boolean plus) {
        LinearLayout t = new LinearLayout(getContext());
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setFocusable(true);
        t.setClickable(true);
        t.setClipChildren(false);
        t.setClipToPadding(false);

        int plateSize = (int) (124 * d);
        int innerSize = (int) (104 * d);
        FrameLayout plateFrame = new FrameLayout(getContext());
        plateFrame.setClipChildren(false);
        plateFrame.setClipToPadding(false);

        View focusPlate = new View(getContext());
        GradientDrawable plateGrad = new GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{0xFFFFFFFF, 0xFFFFF0DA, 0xFFB4AEA2});
        plateGrad.setShape(GradientDrawable.OVAL);
        focusPlate.setBackground(plateGrad);
        focusPlate.setAlpha(0f);
        plateFrame.addView(focusPlate, new LayoutParams(plateSize, plateSize));

        View inner;
        if (plus) {
            FrameLayout circle = new FrameLayout(getContext());
            GradientDrawable bg = new GradientDrawable(
                    GradientDrawable.Orientation.BOTTOM_TOP,
                    new int[]{0xFF2A2A2A, 0xFF4A4A4A});
            bg.setShape(GradientDrawable.OVAL);
            circle.setBackground(bg);
            android.widget.ImageView plusIcon = new android.widget.ImageView(getContext());
            plusIcon.setImageResource(R.drawable.ic_add_nav);
            plusIcon.setColorFilter(0xFFC2C2C2);
            int iconSz = (int) (36 * d);
            circle.addView(plusIcon, new LayoutParams(iconSz, iconSz, Gravity.CENTER));
            inner = circle;
        } else if (avatar instanceof ProfileAvatar) {
            inner = new AvatarView(getContext(), (ProfileAvatar) avatar);
        } else {
            android.widget.ImageView iv = new android.widget.ImageView(getContext());
            iv.setImageDrawable(avatar);
            iv.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
            inner = iv;
        }
        inner.setElevation(4 * d);
        plateFrame.addView(inner, new LayoutParams(innerSize, innerSize, Gravity.CENTER));
        t.addView(plateFrame, new LinearLayout.LayoutParams(plateSize, plateSize));

        TextView label = label(shortLabel(name), 14, DIM, false);
        label.setMaxLines(2);
        label.setGravity(Gravity.CENTER_HORIZONTAL);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        label.setMaxWidth((int) (104 * d));
        t.addView(label, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT) {{
            topMargin = (int) (15 * d);
        }});

        float focusScale = 116f / 104f;
        t.setOnFocusChangeListener((x, f) -> {
            focusPlate.animate().cancel();
            focusPlate.animate().alpha(f ? 1f : 0f).setDuration(f ? 250 : 85).start();
            inner.animate().scaleX(f ? focusScale : 1f).scaleY(f ? focusScale : 1f)
                    .setDuration(f ? 250 : 85).start();
            label.setTextColor(f ? TEXT : DIM);
            plateFrame.setSelected(f);
            plateFrame.invalidate();
        });
        return t;
    }

    private static String shortLabel(String name) {
        if (name == null) return "";
        String t = name.trim();
        if (t.length() <= 13) return t;
        int space = t.indexOf(' ');
        return space > 0 ? t.substring(0, space) : t;
    }

    private android.graphics.drawable.GradientDrawable makeRadialGlow(int color) {
        android.graphics.drawable.GradientDrawable gd = new android.graphics.drawable.GradientDrawable();
        gd.setGradientType(android.graphics.drawable.GradientDrawable.RADIAL_GRADIENT);
        gd.setGradientRadius(68 * d);
        int soft = (color & 0x00FFFFFF) | 0x4D000000;
        gd.setColors(new int[]{soft, soft & 0x00FFFFFF});
        return gd;
    }

    /** Picks a soft ambient glow color from the avatar photo, or crisp white if dark/monochrome. */
    private static int sampleGlowColor(android.graphics.drawable.Drawable d) {
        if (d instanceof android.graphics.drawable.BitmapDrawable) {
            android.graphics.Bitmap bmp = ((android.graphics.drawable.BitmapDrawable) d).getBitmap();
            if (bmp != null && !bmp.isRecycled()) {
                float[] hsv = new float[3];
                int stepX = Math.max(1, bmp.getWidth() / 12);
                int stepY = Math.max(1, bmp.getHeight() / 12);
                long rSum = 0, gSum = 0, bSum = 0, count = 0;
                for (int y = 0; y < bmp.getHeight(); y += stepY) {
                    for (int x = 0; x < bmp.getWidth(); x += stepX) {
                        int c = bmp.getPixel(x, y);
                        if (Color.alpha(c) < 128) continue;
                        Color.colorToHSV(c, hsv);
                        if (hsv[1] > 0.25f && hsv[2] > 0.25f) {
                            rSum += Color.red(c);
                            gSum += Color.green(c);
                            bSum += Color.blue(c);
                            count++;
                        }
                    }
                }
                if (count > 0) {
                    return Color.argb(0x88, (int) (rSum / count), (int) (gSum / count), (int) (bSum / count));
                }
            }
        }
        return 0x66FFFFFF;
    }

    private TextView button(String text) {
        TextView b = label(text, 16, TEXT, false);
        b.setFocusable(true);
        b.setClickable(true);
        GradientDrawable focused = new GradientDrawable(
                GradientDrawable.Orientation.RIGHT_LEFT,
                new int[]{0xFFDADADA, 0xFFFFFFFF});
        focused.setCornerRadius(20 * d);
        GradientDrawable normal = new GradientDrawable();
        normal.setColor(HomeTheme.GRAY_500);
        normal.setCornerRadius(20 * d);
        android.graphics.drawable.StateListDrawable s = new android.graphics.drawable.StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, focused);
        s.addState(new int[]{}, normal);
        b.setBackground(s);
        b.setTextColor(new android.content.res.ColorStateList(new int[][]{{android.R.attr.state_focused}, {}},
                new int[]{0xFF000000, TEXT}));
        return b;
    }

    private android.graphics.drawable.Drawable focusBg(int normal, int focused, int radiusDp) {
        android.graphics.drawable.StateListDrawable s = new android.graphics.drawable.StateListDrawable();
        GradientDrawable f = new GradientDrawable();
        f.setColor(focused);
        f.setCornerRadius(radiusDp * d);
        GradientDrawable n = new GradientDrawable();
        n.setColor(normal);
        n.setCornerRadius(radiusDp * d);
        s.addState(new int[]{android.R.attr.state_focused}, f);
        s.addState(new int[]{}, n);
        return s;
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null && nameField != null) imm.hideSoftInputFromWindow(nameField.getWindowToken(), 0);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        return super.dispatchKeyEvent(event);
    }

    /** A profile's picture as a view: also the plain "+" circle (shape -1), and the shape choices of the editor (small, ringed when chosen). */
    private static final class AvatarView extends View {
        private int shape, color;
        private boolean choice, chosen;
        private ProfileAvatar fixed;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        AvatarView(Context c, int shape, int color, boolean choice) {
            super(c);
            set(shape, color, false);
            this.choice = choice;
        }

        AvatarView(Context c, ProfileAvatar avatar) {
            super(c);
            this.fixed = avatar;
        }

        void set(int shape, int color, boolean chosen) {
            this.shape = shape;
            this.color = color;
            this.chosen = chosen;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float d = getResources().getDisplayMetrics().density;
            RectF b = new RectF(0, 0, getWidth(), getHeight());
            if (fixed != null) {
                fixed.setBounds(0, 0, getWidth(), getHeight());
                fixed.draw(canvas);
            } else if (shape < 0) {   // the "add" tile: a dark circle with a plus
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xFF2A2B2E);
                canvas.drawCircle(b.centerX(), b.centerY(), Math.min(b.width(), b.height()) / 2f, paint);
                paint.setColor(0xFFE8EAED);
                float g = b.width() * 0.3f, t = 3 * d;
                canvas.drawRoundRect(b.centerX() - g / 2, b.centerY() - t / 2, b.centerX() + g / 2, b.centerY() + t / 2, t, t, paint);
                canvas.drawRoundRect(b.centerX() - t / 2, b.centerY() - g / 2, b.centerX() + t / 2, b.centerY() + g / 2, t, t, paint);
            } else {
                ProfileAvatar a = new ProfileAvatar(getContext(), shape, color, 0);
                a.setBounds(0, 0, getWidth(), getHeight());
                a.draw(canvas);
            }
            if (isSelected() || isFocused() || chosen) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(3 * d);
                paint.setColor(chosen || isSelected() ? 0xFFFFFFFF : 0x80FFFFFF);
                canvas.drawCircle(b.centerX(), b.centerY(), Math.min(b.width(), b.height()) / 2f - 1.5f * d, paint);
            }
        }
    }

    void setOnManageAccounts(Runnable r) {
        this.onManageAccounts = r;
    }

}
