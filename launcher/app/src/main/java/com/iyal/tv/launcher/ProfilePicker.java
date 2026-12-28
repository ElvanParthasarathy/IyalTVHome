package com.iyal.tv.launcher;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.text.InputFilter;
import android.text.InputType;
import android.text.SpannableString;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SoundEffectConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Full-screen profile flow matching Iyal TV Home:
 *  - Startup chooser ("Who's watching?") with welcome transition into Home
 *  - Local profile editor (name + vector avatar + color) and avatar chooser
 *  - Directional page transitions, focus restoration, and reduced-motion support
 */
final class ProfilePicker extends FrameLayout {
    interface Listener {
        /** A profile was chosen or saved for Home: the screen is done. */
        void onChosen(Profiles.Profile profile);
    }

    private static final int TEXT = HomeTheme.GRAY_50, DIM = 0xFFC2C2C2;
    private static final long WELCOME_HOLD_MS = 1050L;

    private final Listener listener;
    private Runnable onManageAccounts;
    private Runnable onCancel;
    private Consumer<Profiles.Profile> onSettingsReturn;
    private final float d;

    /** Editor state preserved across editor <-> avatar selection. */
    private Profiles.Profile editing;
    private int shape, color;
    private boolean firstRun;
    private boolean fromSettings;
    private boolean directEdit;
    private boolean avatarEdited;
    private boolean returnFocusToIcon;
    private boolean returnFocusToAdd;
    private boolean entrance = true;
    private boolean busy;
    private boolean motion = true;
    private String draftName = "";

    private LinearLayout page;
    private EditText nameField;
    private FrameLayout previewHost;
    private AvatarView previewAvatarView;
    private ImageView previewPhotoView;
    private LinearLayout colorChoices;
    private TextView doneBtn;
    private final List<AvatarView> shapeChoices = new ArrayList<>();
    private final List<SwatchView> swatchViews = new ArrayList<>();
    private final Map<String, View> avatarFaces = new HashMap<>();
    private LinearLayout entranceCol, entranceRow;
    private Runnable pendingWelcome;

    void setMotionEnabled(boolean enabled) { motion = enabled; }
    void setOnManageAccounts(Runnable r) { this.onManageAccounts = r; }
    void setOnCancel(Runnable r) { this.onCancel = r; }
    void setOnSettingsReturn(Consumer<Profiles.Profile> r) { this.onSettingsReturn = r; }

    private void useChooserBackdrop() {
        // Stock Fire TV "Who's Watching Fire TV?" is solid flat #1A1A1A.
        setBackgroundColor(HomeTheme.BG_BASE);
    }

    private void useEditorBackdrop() {
        // Stock Fire TV edit backdrop is dark #1A1A1A with a restrained top-center radial highlight.
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF4C4C4C, HomeTheme.BG_BASE});
        bg.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        bg.setGradientCenter(.5f, 0f);
        bg.setGradientRadius(getResources().getDisplayMetrics().widthPixels * .5f);
        bg.setDither(true);
        setBackground(bg);
    }

    private void revealPage(View view, int direction) {
        if (!motion) return;
        view.animate().cancel();
        view.setAlpha(0f);
        view.setTranslationX(direction * 20f * d);
        view.animate().alpha(1f).translationX(0f)
                .setDuration(direction < 0 ? 220L : 240L)
                .setInterpolator(HomeTheme.EASE).start();
    }

    ProfilePicker(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        this.d = context.getResources().getDisplayMetrics().density;
        useChooserBackdrop();
        setClickable(true);
        setFocusable(false);
        setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
        if (context instanceof android.app.Activity) {
            final android.view.Window window = ((android.app.Activity) context).getWindow();
            window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
                    | android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
            postDelayed(() -> window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
                    | android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED), 900);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        if (pendingWelcome != null) {
            removeCallbacks(pendingWelcome);
            pendingWelcome = null;
        }
        super.onDetachedFromWindow();
    }

    // ---- entry points ------------------------------------------------------------------------------------------------

    void start() {
        start(false);
    }

    void start(boolean atLaunch) {
        fromSettings = false;
        directEdit = false;
        returnFocusToAdd = false;
        setAlpha(1f);
        if (!Profiles.hasProfiles(getContext())) {
            showEditor(null, true, 0);
        } else if (Profiles.needsNameSetup(getContext())) {
            showEditor(Profiles.active(getContext()), true, 0);
        } else {
            showChooser(0);
        }
    }

    void startEdit(Profiles.Profile p) {
        startEdit(p, true);
    }

    void startEdit(Profiles.Profile p, boolean returnToSettings) {
        fromSettings = returnToSettings;
        directEdit = true;
        setAlpha(1f);
        showEditor(p, false, 0);
    }

    void startWelcome(Profiles.Profile p) {
        fromSettings = false;
        directEdit = false;
        busy = false;
        setAlpha(1f);
        useEditorBackdrop();
        removeAllViews();
        page = column();
        page.setGravity(Gravity.CENTER);
        previewHost = new FrameLayout(getContext());
        int sz = (int) (104 * d);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(sz, sz);
        plp.bottomMargin = (int) (28 * d);
        addView(page, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        page.addView(previewHost, plp);
        page.post(() -> {
            if (!isAttachedToWindow()) return;
            finish(p, previewHost);
        });
    }

    private void playEntrance() {
        LinearLayout col = entranceCol, row = entranceRow;
        if (col == null || row == null) return;
        entranceCol = entranceRow = null;
        if (!motion) {
            for (int i = 0; i < col.getChildCount(); i++) col.getChildAt(i).setAlpha(1f);
            for (int i = 0; i < row.getChildCount(); i++) {
                row.getChildAt(i).setAlpha(1f);
                row.getChildAt(i).setTranslationY(0f);
            }
            return;
        }
        for (int i = 0; i < col.getChildCount(); i++) {
            View v = col.getChildAt(i);
            if (v == row) continue;
            v.animate().alpha(1f).setStartDelay(i * 24L).setDuration(180L)
                    .setInterpolator(HomeTheme.EASE).start();
        }
        for (int i = 0; i < row.getChildCount(); i++) {
            View v = row.getChildAt(i);
            v.animate().alpha(1f).translationY(0f).setStartDelay(40L + i * 24L).setDuration(250L)
                    .setInterpolator(HomeTheme.EASE).start();
        }
    }

    /** Back: step back one screen without dropping unsaved name/avatar draft in the editor. */
    boolean onBack() {
        if (busy || page == null) return true;
        if ("avatars".equals(page.getTag())) {
            returnFocusToIcon = true;
            showEditorForm(-1);
            return true;
        }
        if (Boolean.TRUE.equals(page.getTag())) {
            if (firstRun) return true;
            cancelEditor();
            return true;
        }
        return true;
    }

    private void cancelEditor() {
        if (busy) return;
        hideKeyboard();
        if (fromSettings) {
            busy = true;
            setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
            if (onSettingsReturn != null) onSettingsReturn.accept(null);
            else listener.onChosen(Profiles.active(getContext()));
        } else if (onCancel != null) {
            busy = true;
            setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
            onCancel.run();
        } else {
            returnFocusToAdd = editing == null;
            showChooser(-1);
        }
    }

    // ---- the list of people --------------------------------------------------------------------------------------------

    private void showChooser(int direction) {
        List<Profiles.Profile> profiles = Profiles.list(getContext());
        if (profiles.isEmpty()) {
            showEditor(null, true, direction);
            return;
        }
        useChooserBackdrop();
        removeAllViews();
        avatarFaces.clear();
        LinearLayout col = new LinearLayout(getContext());
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        col.setClipChildren(false);
        col.setClipToPadding(false);
        page = col;
        col.setTag(Boolean.FALSE);

        TextView heading = label(getContext().getString(R.string.profile_whos), 32, TEXT, false);
        LinearLayout.LayoutParams hLp = lp(0, 0, 0, 38);
        hLp.gravity = Gravity.CENTER_HORIZONTAL;
        col.addView(heading, hLp);

        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        View focusTarget = null;
        Profiles.Profile active = Profiles.active(getContext());
        List<View> rowViews = new ArrayList<>();
        for (int i = 0; i < profiles.size(); i++) {
            Profiles.Profile p = profiles.get(i);
            android.graphics.drawable.Drawable avatar = Profiles.loadAvatarDrawable(getContext(), p, (int) (104 * d));
            View[] faceOut = new View[1];
            View tile = tile(avatar, p.name, false, faceOut);
            tile.setId(View.generateViewId());
            tile.setOnClickListener(v -> choose(p));
            avatarFaces.put(p.id, faceOut[0]);
            LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams((int) (126 * d), ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) tLp.setMarginStart((int) (14 * d));
            row.addView(tile, tLp);
            rowViews.add(tile);
            if (active != null && p.id.equals(active.id)) focusTarget = tile;
            else if (focusTarget == null && active == null) focusTarget = tile;
        }
        View add = tile(null, getContext().getString(R.string.profile_add), true, null);
        add.setId(View.generateViewId());
        add.setOnClickListener(v -> {
            returnFocusToAdd = true;
            showEditor(null, false, 1);
        });
        LinearLayout.LayoutParams addLp = new LinearLayout.LayoutParams((int) (126 * d), ViewGroup.LayoutParams.WRAP_CONTENT);
        if (!profiles.isEmpty()) addLp.setMarginStart((int) (14 * d));
        row.addView(add, addLp);
        rowViews.add(add);
        col.addView(row, lp(0, 0, 0, 0));

        TextView pill = button(getContext().getString(R.string.manage_accounts));
        pill.setId(View.generateViewId());
        pill.setOnClickListener(v -> {
            if (onManageAccounts != null) onManageAccounts.run();
        });
        pill.setPadding((int) (24 * d), 0, (int) (24 * d), 0);
        pill.setMinWidth((int) (228 * d));
        LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (int) (36 * d));
        pillLp.topMargin = (int) (40 * d);
        pillLp.gravity = Gravity.CENTER_HORIZONTAL;
        col.addView(pill, pillLp);

        // Explicit D-pad graph across profiles, Add Profile, and Manage accounts.
        for (int i = 0; i < rowViews.size(); i++) {
            View v = rowViews.get(i);
            v.setNextFocusUpId(v.getId());
            v.setNextFocusDownId(pill.getId());
            v.setNextFocusLeftId(i > 0 ? rowViews.get(i - 1).getId() : v.getId());
            v.setNextFocusRightId(i < rowViews.size() - 1 ? rowViews.get(i + 1).getId() : v.getId());
        }
        View initial = returnFocusToAdd ? add : (focusTarget != null ? focusTarget : add);
        returnFocusToAdd = false;
        pill.setNextFocusUpId(initial.getId());
        pill.setNextFocusDownId(pill.getId());
        pill.setNextFocusLeftId(pill.getId());
        pill.setNextFocusRightId(pill.getId());

        addView(col, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        unclip(this);
        initial.requestFocus();

        if (entrance && motion && direction == 0) {
            entrance = false;
            entranceCol = col;
            entranceRow = row;
            for (int i = 0; i < col.getChildCount(); i++) {
                if (col.getChildAt(i) != row) col.getChildAt(i).setAlpha(0f);
            }
            for (int i = 0; i < row.getChildCount(); i++) {
                row.getChildAt(i).setAlpha(0f);
                row.getChildAt(i).setTranslationY(16 * d);
            }
            playEntrance();
        } else {
            entrance = false;
            if (direction != 0) revealPage(col, direction);
        }
    }

    private void choose(Profiles.Profile p) {
        if (busy) return;
        Profiles.setActive(getContext(), p.id);
        finish(p, avatarFaces.get(p.id));
    }

    /**
     * Restored welcome transition: the rest of the screen fades out while the chosen circular avatar
     * glides to the center and scales up, and "Vanakkam, <name>" rises beneath it before entering Home.
     */
    void finish(Profiles.Profile p, View face) {
        if (busy) return;
        busy = true;
        hideKeyboard();
        useEditorBackdrop();
        setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        final View stage = page;
        if (face == null) face = previewHost;
        if (!motion || stage == null || face == null || face.getWidth() == 0 || getWidth() == 0 || getHeight() == 0) {
            listener.onChosen(p);
            return;
        }

        int[] f = new int[2], me = new int[2];
        face.getLocationInWindow(f);
        getLocationInWindow(me);
        final int w = face.getWidth(), h = face.getHeight();
        final float startScale = face.getScaleX();
        final android.graphics.drawable.Drawable avatarDraw = Profiles.loadAvatarDrawable(getContext(), p, Math.max(w, h));
        final View big;
        if (avatarDraw instanceof ProfileAvatar) {
            big = new AvatarView(getContext(), p.shape, p.color, false);
        } else {
            ImageView iv = new ImageView(getContext());
            iv.setImageDrawable(avatarDraw);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            big = iv;
        }

        LayoutParams lp = new LayoutParams(w, h);
        // Align to face's visual center so scaled focused avatars start without a snap.
        float centerX = (f[0] - me[0]) + (w * startScale) / 2f;
        float centerY = (f[1] - me[1]) + (h * face.getScaleY()) / 2f;
        lp.leftMargin = Math.round(centerX - w / 2f);
        lp.topMargin = Math.round(centerY - h / 2f);
        big.setScaleX(startScale);
        big.setScaleY(face.getScaleY());
        addView(big, lp);

        stage.animate().cancel();
        stage.animate().alpha(0f).setDuration(220L).setInterpolator(HomeTheme.EASE).start();

        final float scale = 1.35f;
        final float targetCenterY = getHeight() / 2f - 28f * d;
        float dx = getWidth() / 2f - (lp.leftMargin + w / 2f);
        float dy = targetCenterY - (lp.topMargin + h / 2f);
        big.animate().translationX(dx).translationY(dy).scaleX(scale).scaleY(scale)
                .setDuration(480L).setInterpolator(HomeTheme.EASE).start();

        String lead = getContext().getString(R.string.profile_welcome_lead);
        String name = p.name == null ? "" : p.name;
        SpannableString text = new SpannableString(lead + " " + name);
        text.setSpan(new ForegroundColorSpan(0xB3F0F0F0), 0, lead.length(), 0);
        text.setSpan(new StyleSpan(Typeface.BOLD), lead.length() + 1, text.length(), 0);

        TextView greet = label("", 28, TEXT, false);
        greet.setTypeface(boldFace());
        greet.setMaxLines(1);
        greet.setEllipsize(TextUtils.TruncateAt.END);
        greet.setMaxWidth((int) (720 * d));
        greet.setText(text);
        LayoutParams gp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gp.gravity = Gravity.CENTER_HORIZONTAL | Gravity.TOP;
        gp.topMargin = (int) (targetCenterY + h * scale / 2f + 24f * d);
        addView(greet, gp);
        greet.setAlpha(0f);
        greet.setTranslationY(16f * d);
        greet.animate().alpha(1f).translationY(0f).setStartDelay(160L).setDuration(340L)
                .setInterpolator(HomeTheme.EASE).start();

        pendingWelcome = () -> {
            pendingWelcome = null;
            if (isAttachedToWindow()) listener.onChosen(p);
        };
        postDelayed(pendingWelcome, WELCOME_HOLD_MS);
    }

    private Typeface boldFace() {
        try {
            return getContext().getResources().getFont(R.font.elvansans_bold_font);
        } catch (Exception e) {
            return UiFont.get(getContext(), R.string.font_medium);
        }
    }

    // ---- editor ------------------------------------------------------------------------------------------------------

    private void showEditor(Profiles.Profile p, boolean first, int direction) {
        editing = p;
        firstRun = first;
        shape = p == null ? 0 : p.shape;
        color = p == null ? 4 : p.color;
        avatarEdited = false;
        returnFocusToIcon = false;
        draftName = first || p == null ? "" : p.name;
        showEditorForm(direction);
    }

    private void showEditorForm(int direction) {
        useEditorBackdrop();
        removeAllViews();
        shapeChoices.clear();
        swatchViews.clear();
        colorChoices = null;
        doneBtn = null;
        previewAvatarView = null;
        previewPhotoView = null;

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
        nameField.setId(View.generateViewId());
        nameField.setText(draftName);
        nameField.setSelection(draftName.length());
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
        nameField.setBackground(inputFocusBg());
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            GradientDrawable cursor = new GradientDrawable();
            cursor.setSize(Math.max(2, Math.round(2 * d)), Math.round(20 * d));
            cursor.setColor(TEXT);
            nameField.setTextCursorDrawable(cursor);
        }
        nameField.setCursorVisible(!draftName.isEmpty());
        nameField.setOnFocusChangeListener((v, focused) ->
                nameField.setCursorVisible(focused && nameField.length() > 0));
        nameField.setOnClickListener(v -> {
            nameField.setCursorVisible(true);
            InputMethodManager imm = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(nameField, 0);
        });
        nameField.setOnEditorActionListener((v, action, event) -> {
            hideKeyboard();
            return true;
        });
        fields.addView(nameField, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (40 * d)));

        TextView icon = button(getContext().getString(R.string.profile_icon));
        icon.setId(View.generateViewId());
        icon.setOnClickListener(v -> {
            draftName = nameField.getText().toString();
            hideKeyboard();
            showAvatarChooser();
        });
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (40 * d));
        iconLp.topMargin = (int) (12 * d);
        fields.addView(icon, iconLp);
        col.addView(form, lp(0, 68, 0, 0));

        col.addView(new View(getContext()), new LinearLayout.LayoutParams(1, 0, 1f));
        LinearLayout buttons = new LinearLayout(getContext());
        buttons.setGravity(Gravity.CENTER);
        TextView cancel = null;
        if (!firstRun) {
            cancel = button(getContext().getString(R.string.profile_cancel));
            cancel.setId(View.generateViewId());
            cancel.setOnClickListener(v -> cancelEditor());
            buttons.addView(cancel, new LinearLayout.LayoutParams((int) (168 * d), (int) (36 * d)));
        }
        TextView save = button(getContext().getString(R.string.profile_save));
        save.setId(View.generateViewId());
        save.setOnClickListener(v -> save());
        LinearLayout.LayoutParams saveLp = new LinearLayout.LayoutParams((int) (168 * d), (int) (36 * d));
        saveLp.leftMargin = firstRun ? 0 : (int) (12 * d);
        buttons.addView(save, saveLp);
        col.addView(buttons);

        // Explicit focus graph: zero stray diagonal jumps or off-screen escapes.
        nameField.setNextFocusUpId(nameField.getId());
        nameField.setNextFocusDownId(icon.getId());
        nameField.setNextFocusLeftId(nameField.getId());
        nameField.setNextFocusRightId(nameField.getId());
        nameField.setOnKeyListener((v, code, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (code == KeyEvent.KEYCODE_DPAD_UP) return true;
            if (code == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (icon.requestFocus()) playSoundEffect(SoundEffectConstants.NAVIGATION_DOWN);
                return true;
            }
            if (nameField.length() == 0 && (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT)) {
                return true;
            }
            return false;
        });
        icon.setNextFocusUpId(nameField.getId());
        icon.setNextFocusDownId(save.getId());
        icon.setNextFocusLeftId(icon.getId());
        icon.setNextFocusRightId(icon.getId());
        if (cancel != null) {
            cancel.setNextFocusUpId(icon.getId());
            cancel.setNextFocusDownId(cancel.getId());
            cancel.setNextFocusLeftId(cancel.getId());
            cancel.setNextFocusRightId(save.getId());
            save.setNextFocusLeftId(cancel.getId());
        } else {
            save.setNextFocusLeftId(save.getId());
        }
        save.setNextFocusUpId(icon.getId());
        save.setNextFocusDownId(save.getId());
        save.setNextFocusRightId(save.getId());

        addView(col, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        unclip(this);
        if (returnFocusToIcon) {
            returnFocusToIcon = false;
            icon.requestFocus();
        } else {
            nameField.requestFocus();
        }
        revealPage(col, direction);
    }

    // ---- avatar chooser ----------------------------------------------------------------------------------------------

    private void showAvatarChooser() {
        useEditorBackdrop();
        removeAllViews();
        shapeChoices.clear();
        swatchViews.clear();
        previewAvatarView = null;
        previewPhotoView = null;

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
                choice.setId(View.generateViewId());
                choice.setFocusable(true);
                choice.setContentDescription(i == ProfileAvatar.JAI_CHARACTER ? "Jai" : Integer.toString(i + 1));
                choice.setOnClickListener(v -> {
                    shape = index;
                    avatarEdited = true;
                    refreshPreview();
                    refreshShapes();
                });
                choice.setOnFocusChangeListener((v, focused) -> {
                    long dur = motion ? 150L : 0L;
                    v.animate().cancel();
                    v.animate().scaleX(focused ? 1.1f : 1f).scaleY(focused ? 1.1f : 1f)
                            .setDuration(dur).setInterpolator(HomeTheme.EASE).start();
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
            SwatchView swatch = new SwatchView(getContext(), i);
            swatch.setId(View.generateViewId());
            swatch.setFocusable(true);
            swatch.setClickable(true);
            swatch.setOnClickListener(v -> {
                if (shape == ProfileAvatar.JAI_CHARACTER) return;
                color = index;
                avatarEdited = true;
                refreshPreview();
                refreshShapes();
            });
            swatch.setOnFocusChangeListener((v, focused) -> {
                long dur = motion ? 120L : 0L;
                v.animate().cancel();
                v.animate().scaleX(focused ? 1.16f : 1f).scaleY(focused ? 1.16f : 1f)
                        .setDuration(dur).setInterpolator(HomeTheme.EASE).start();
                v.invalidate();
            });
            swatchViews.add(swatch);
            LinearLayout.LayoutParams swatchLp = new LinearLayout.LayoutParams((int) (32 * d), (int) (32 * d));
            swatchLp.setMargins((int) (5 * d), 0, (int) (5 * d), 0);
            colorChoices.addView(swatch, swatchLp);
        }
        col.addView(colorChoices, lp(0, 16, 0, 0));

        doneBtn = button(getContext().getString(R.string.profile_done));
        doneBtn.setId(View.generateViewId());
        doneBtn.setOnClickListener(v -> {
            returnFocusToIcon = true;
            showEditorForm(-1);
        });
        LinearLayout.LayoutParams doneLp = new LinearLayout.LayoutParams((int) (228 * d), (int) (36 * d));
        doneLp.topMargin = (int) (24 * d);
        col.addView(doneBtn, doneLp);

        wireAvatarFocusGraph();

        addView(col, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        unclip(this);
        refreshShapes();
        shapeChoices.get(Math.max(0, Math.min(shape, shapeChoices.size() - 1))).requestFocus();
        revealPage(col, 1);
    }

    private void wireAvatarFocusGraph() {
        final int cols = 5;
        for (int i = 0; i < shapeChoices.size(); i++) {
            View v = shapeChoices.get(i);
            int r = i / cols, c = i % cols;
            v.setNextFocusLeftId(c > 0 ? shapeChoices.get(i - 1).getId() : v.getId());
            v.setNextFocusRightId(c < cols - 1 && i + 1 < shapeChoices.size() ? shapeChoices.get(i + 1).getId() : v.getId());
            v.setNextFocusUpId(r > 0 ? shapeChoices.get(i - cols).getId() : v.getId());
            if (i + cols < shapeChoices.size()) {
                v.setNextFocusDownId(shapeChoices.get(i + cols).getId());
            }
        }
        for (int i = 0; i < swatchViews.size(); i++) {
            View v = swatchViews.get(i);
            v.setNextFocusLeftId(i > 0 ? swatchViews.get(i - 1).getId() : v.getId());
            v.setNextFocusRightId(i < swatchViews.size() - 1 ? swatchViews.get(i + 1).getId() : v.getId());
            int avatarCol = Math.min(4, i / 2);
            int upIdx = Math.min(shapeChoices.size() - 1, cols + avatarCol);
            v.setNextFocusUpId(shapeChoices.get(upIdx).getId());
            v.setNextFocusDownId(doneBtn.getId());
        }
        doneBtn.setNextFocusLeftId(doneBtn.getId());
        doneBtn.setNextFocusRightId(doneBtn.getId());
        doneBtn.setNextFocusDownId(doneBtn.getId());
    }

    private void save() {
        if (busy) return;
        String name = Profiles.clean(nameField.getText().toString());
        if (name.isEmpty()) {
            nameField.requestFocus();
            nameField.setHintTextColor(0xFFF28B82);
            return;
        }
        busy = true;
        hideKeyboard();
        setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        Profiles.Profile saved;
        if (editing == null) {
            saved = Profiles.add(getContext(), name, shape, color);
        } else {
            int saveShape = avatarEdited ? shape : editing.shape;
            int saveColor = avatarEdited ? color : editing.color;
            Profiles.update(getContext(), editing.id, name, saveShape, saveColor);
            saved = new Profiles.Profile(editing.id, name, saveShape, saveColor);
        }
        if (fromSettings) {
            if (onSettingsReturn != null) onSettingsReturn.accept(saved);
            else listener.onChosen(Profiles.active(getContext()));
        } else if (firstRun || editing == null) {
            Profiles.setActive(getContext(), saved.id);
            busy = false;
            finish(saved, previewHost);
        } else if (directEdit) {
            listener.onChosen(saved);
        } else {
            busy = false;
            setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
            showChooser(-1);
        }
    }

    private void refreshPreview() {
        if (previewHost == null) return;
        boolean showExistingPhoto = !avatarEdited && editing != null
                && Profiles.photoFile(getContext(), editing.id).exists()
                && Profiles.photoFile(getContext(), editing.id).length() > 0;
        if (showExistingPhoto) {
            if (previewPhotoView == null) {
                previewHost.removeAllViews();
                previewAvatarView = null;
                previewPhotoView = new ImageView(getContext());
                previewPhotoView.setScaleType(ImageView.ScaleType.FIT_CENTER);
                previewHost.addView(previewPhotoView, new LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            }
            previewPhotoView.setImageDrawable(Profiles.loadAvatarDrawable(
                    getContext(), editing, Math.max((int) (104 * d), 96)));
            return;
        }
        if (previewAvatarView == null) {
            previewHost.removeAllViews();
            previewPhotoView = null;
            previewAvatarView = new AvatarView(getContext(), shape, color, false);
            previewHost.addView(previewAvatarView, new LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } else {
            previewAvatarView.set(shape, color, false);
        }
    }

    /** Updates character choices, swatch rings, and focus targets when switching between Jai and colored avatars. */
    private void refreshShapes() {
        for (int i = 0; i < shapeChoices.size(); i++) {
            shapeChoices.get(i).set(i, color, i == shape);
        }
        boolean editable = shape != ProfileAvatar.JAI_CHARACTER;
        if (colorChoices != null) {
            colorChoices.animate().cancel();
            if (motion) colorChoices.animate().alpha(editable ? 1f : .25f).setDuration(150L).setInterpolator(HomeTheme.EASE).start();
            else colorChoices.setAlpha(editable ? 1f : .25f);
            for (int i = 0; i < swatchViews.size(); i++) {
                SwatchView sw = swatchViews.get(i);
                sw.setChosen(editable && i == color);
                sw.setFocusable(editable);
                sw.setEnabled(editable);
            }
        }
        if (doneBtn != null) {
            int activeSwatchId = (editable && !swatchViews.isEmpty())
                    ? swatchViews.get(Math.max(0, Math.min(color, swatchViews.size() - 1))).getId()
                    : shapeChoices.get(Math.max(0, Math.min(shape, shapeChoices.size() - 1))).getId();
            doneBtn.setNextFocusUpId(activeSwatchId);
            for (int i = 5; i < shapeChoices.size(); i++) {
                int target = editable ? swatchViews.get(Math.min(swatchViews.size() - 1, (i - 5) * 2)).getId() : doneBtn.getId();
                shapeChoices.get(i).setNextFocusDownId(target);
            }
        }
    }

    // ---- pieces ------------------------------------------------------------------------------------------------------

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
        t.setTypeface(bold ? boldFace() : UiFont.get(getContext(), R.string.font_regular));
        return t;
    }

    private View tile(android.graphics.drawable.Drawable avatar, String name, boolean plus, View[] faceOut) {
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
            ImageView plusIcon = new ImageView(getContext());
            plusIcon.setImageResource(R.drawable.ic_add_nav);
            plusIcon.setColorFilter(DIM);
            int iconSz = (int) (36 * d);
            circle.addView(plusIcon, new LayoutParams(iconSz, iconSz, Gravity.CENTER));
            inner = circle;
        } else if (avatar instanceof ProfileAvatar) {
            inner = new AvatarView(getContext(), (ProfileAvatar) avatar);
        } else {
            ImageView iv = new ImageView(getContext());
            iv.setImageDrawable(avatar);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            inner = iv;
        }
        inner.setElevation(4 * d);
        plateFrame.addView(inner, new LayoutParams(innerSize, innerSize, Gravity.CENTER));
        if (faceOut != null) faceOut[0] = inner;
        t.addView(plateFrame, new LinearLayout.LayoutParams(plateSize, plateSize));

        TextView label = label(shortLabel(name), 14, DIM, false);
        label.setMaxLines(2);
        label.setGravity(Gravity.CENTER_HORIZONTAL);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setMaxWidth((int) (104 * d));
        t.addView(label, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT) {{
            topMargin = (int) (15 * d);
        }});

        float focusScale = 116f / 104f;
        t.setOnFocusChangeListener((x, f) -> {
            long dur = motion ? (f ? HomeTheme.FOCUS_UP_MS : HomeTheme.FOCUS_DOWN_MS) : 0L;
            focusPlate.animate().cancel();
            focusPlate.animate().alpha(f ? 1f : 0f).setDuration(dur).setInterpolator(HomeTheme.EASE).start();
            inner.animate().cancel();
            inner.animate().scaleX(f ? focusScale : 1f).scaleY(f ? focusScale : 1f)
                    .setDuration(dur).setInterpolator(HomeTheme.EASE).start();
            label.setTypeface(UiFont.get(getContext(), f ? R.string.font_medium : R.string.font_regular));
            label.setTextColor(f ? TEXT : DIM);
            plateFrame.setSelected(f);
            plateFrame.invalidate();
        });
        return t;
    }

    private static String shortLabel(String name) {
        return HomeTheme.shortLabel(name);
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
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, focused);
        s.addState(new int[]{}, normal);
        b.setBackground(s);
        b.setTextColor(new ColorStateList(new int[][]{{android.R.attr.state_focused}, {}},
                new int[]{HomeTheme.BG_BASE, TEXT}));
        return b;
    }

    private android.graphics.drawable.Drawable inputFocusBg() {
        StateListDrawable s = new StateListDrawable();
        GradientDrawable f = new GradientDrawable();
        f.setColor(0xFF525252);
        f.setCornerRadius(20 * d);
        f.setStroke(Math.max(2, Math.round(2 * d)), TEXT);
        GradientDrawable n = new GradientDrawable();
        n.setColor(0xFF3F3F3F);
        n.setCornerRadius(20 * d);
        s.addState(new int[]{android.R.attr.state_focused}, f);
        s.addState(new int[]{}, n);
        return s;
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null && nameField != null) imm.hideSoftInputFromWindow(nameField.getWindowToken(), 0);
    }

    /** Reuses a single ProfileAvatar instance per view to avoid per-frame allocations during focus scales. */
    private static final class AvatarView extends View {
        private int shape, color;
        private boolean chosen;
        private ProfileAvatar avatar;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF bounds = new RectF();

        AvatarView(Context c, int shape, int color, boolean choice) {
            super(c);
            set(shape, color, false);
        }

        AvatarView(Context c, ProfileAvatar avatar) {
            super(c);
            this.avatar = avatar;
            this.shape = avatar.character();
            this.color = avatar.gradient();
        }

        void set(int shape, int color, boolean chosen) {
            boolean needRebuild = avatar == null || this.shape != shape
                    || (shape != ProfileAvatar.JAI_CHARACTER && this.color != color);
            this.shape = shape;
            this.color = color;
            this.chosen = chosen;
            if (needRebuild) {
                avatar = new ProfileAvatar(getContext(), shape, color, 0);
            }
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            bounds.set(0, 0, w, h);
            if (avatar != null) {
                avatar.setBounds(0, 0, w, h);
                avatar.draw(canvas);
            }
            if (isSelected() || isFocused() || chosen) {
                float d = getResources().getDisplayMetrics().density;
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(3f * d);
                paint.setColor(chosen || isSelected() ? 0xFFFFFFFF : 0x99FFFFFF);
                float r = Math.min(w, h) / 2f - 1.5f * d;
                canvas.drawCircle(bounds.centerX(), bounds.centerY(), r, paint);
            }
        }
    }

    /** Color swatch with a crisp selection & focus ring so the active gradient is always visible. */
    private static final class SwatchView extends View {
        private final int gradientIndex;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF bounds = new RectF();
        private boolean chosen;

        SwatchView(Context c, int gradientIndex) {
            super(c);
            this.gradientIndex = gradientIndex;
            fill.setStyle(Paint.Style.FILL);
            ring.setStyle(Paint.Style.STROKE);
        }

        void setChosen(boolean chosen) {
            if (this.chosen == chosen) return;
            this.chosen = chosen;
            invalidate();
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            float d = getResources().getDisplayMetrics().density;
            float pad = 3f * d;
            bounds.set(pad, pad, w - pad, h - pad);
            fill.setShader(ProfileAvatar.gradientShader(gradientIndex, bounds));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float d = getResources().getDisplayMetrics().density;
            float cx = w / 2f, cy = h / 2f;
            float radius = Math.min(w, h) / 2f - 3f * d;
            canvas.drawCircle(cx, cy, radius, fill);
            if (chosen || isFocused()) {
                ring.setStrokeWidth(2.2f * d);
                ring.setColor(isFocused() ? 0xFFFFFFFF : 0xCCFFFFFF);
                canvas.drawCircle(cx, cy, Math.min(w, h) / 2f - 1.2f * d, ring);
            }
        }
    }
}
