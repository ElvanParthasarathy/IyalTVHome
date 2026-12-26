package com.iyal.tv.launcher;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.Color;

/** Keep the app's own artwork intact, including square and adaptive icons. */
final class AppFallbackDrawable extends Drawable {
    private final Drawable icon;
    private final Paint background = new Paint();
    private final Rect iconBounds = new Rect();

    AppFallbackDrawable(Drawable source) {
        ConstantState state = source == null ? null : source.getConstantState();
        icon = state == null ? source : state.newDrawable().mutate();
        background.setColor(Color.WHITE);
    }

    @Override protected void onBoundsChange(Rect b) {
        if (icon == null) return;
        int w = Math.max(1, icon.getIntrinsicWidth());
        int h = Math.max(1, icon.getIntrinsicHeight());
        float scale = Math.min(b.width() * 0.88f / w, b.height() * 0.88f / h);
        int dx = Math.round(w * scale / 2), dy = Math.round(h * scale / 2);
        iconBounds.set(b.centerX() - dx, b.centerY() - dy, b.centerX() + dx, b.centerY() + dy);
    }

    @Override public void draw(Canvas canvas) {
        canvas.drawRect(getBounds(), background);
        if (icon != null) {
            icon.setBounds(iconBounds);
            icon.draw(canvas);
        }
    }

    @Override public void setAlpha(int alpha) {
        background.setAlpha(alpha);
        if (icon != null) icon.setAlpha(alpha);
        invalidateSelf();
    }

    @Override public void setColorFilter(ColorFilter filter) {
        background.setColorFilter(filter);
        if (icon != null) icon.setColorFilter(filter);
        invalidateSelf();
    }

    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
