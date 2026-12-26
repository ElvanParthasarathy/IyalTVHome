package com.iyal.tv.launcher;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.text.TextPaint;
import android.text.TextUtils;

/** A bannerless app uses the same white artwork at dock, grid and preview sizes. */
final class AppFallbackDrawable extends Drawable {
    private final Drawable icon;
    private final String name;
    private final String initials;
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint background = new Paint();
    private final Rect iconBounds = new Rect();
    private String caption;
    private float baseline;

    AppFallbackDrawable(HomeTheme theme, String name, Drawable source) {
        this.name = name;
        initials = source == null ? AppAdapter.initials(name) : null;
        // A preview must never change the bounds of an icon already on screen.
        ConstantState state = source == null ? null : source.getConstantState();
        icon = state == null ? source : state.newDrawable().mutate();
        text.setTypeface(theme.fontMedium);
        text.setTextAlign(Paint.Align.CENTER);
        text.setColor(0xFF1A1A1A);
        background.setColor(0xFFFFFFFF);
        badge.setTypeface(theme.fontBold);
        badge.setTextAlign(Paint.Align.CENTER);
        badge.setColor(0xFF303030);
    }

    @Override protected void onBoundsChange(Rect b) {
        int size = Math.round(b.height() * 0.51f);
        int x = b.centerX() - size / 2;
        int y = b.top + Math.round(b.height() * 0.11f);
        iconBounds.set(x, y, x + size, y + size);
        badge.setTextSize(size * 0.65f);
        text.setTextSize(b.height() * 0.17f);
        caption = TextUtils.ellipsize(name, text, b.width() * 0.9f, TextUtils.TruncateAt.END).toString();
        baseline = b.top + b.height() * 0.79f - (text.ascent() + text.descent()) / 2f;
    }

    @Override public void draw(Canvas canvas) {
        Rect b = getBounds();
        if (b.isEmpty()) return;
        canvas.drawRect(b, background);
        if (icon != null) {
            icon.setBounds(iconBounds);
            icon.draw(canvas);
        } else {
            canvas.drawText(initials, b.exactCenterX(),
                    iconBounds.exactCenterY() - (badge.ascent() + badge.descent()) / 2f, badge);
        }
        canvas.drawText(caption, b.exactCenterX(), baseline, text);
    }

    @Override public void setAlpha(int alpha) {
        background.setAlpha(alpha);
        text.setAlpha(alpha);
        badge.setAlpha(alpha);
        if (icon != null) icon.setAlpha(alpha);
        invalidateSelf();
    }

    @Override public void setColorFilter(ColorFilter filter) {
        background.setColorFilter(filter);
        text.setColorFilter(filter);
        badge.setColorFilter(filter);
        if (icon != null) icon.setColorFilter(filter);
        invalidateSelf();
    }

    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
