package com.iyal.tv.launcher;

import android.app.WallpaperManager;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.util.DisplayMetrics;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;

/**
 * Lets tools/theme.sh write the theme files into {@link Config#dir} on firmware where the adb shell is
 * locked out of Android/data (TCL G07, Android 11). Only the files {@link ThemeFiles} allows, and only for
 * callers holding WRITE_SECURE_SETTINGS, which the adb shell has and ordinary apps cannot get.
 *
 *   content write --uri content://com.iyal.tv.launcher.theme/config.json < /data/local/tmp/config.json
 *   content write --uri content://com.iyal.tv.launcher.theme/wallpapers/dusk.jpg < /data/local/tmp/dusk.jpg
 *   content delete --uri content://com.iyal.tv.launcher.theme/config.json
 *   content delete --uri content://com.iyal.tv.launcher.theme/wallpapers      (every image in the collection)
 */
public class ThemeProvider extends ContentProvider {

    private File file(Uri uri) throws FileNotFoundException {
        String path = ThemeFiles.path(uri.getPathSegments());
        File dir = Config.dir(getContext());
        if (dir == null || path == null) throw new FileNotFoundException(String.valueOf(uri));
        File f = new File(dir, path);
        File parent = f.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new FileNotFoundException(String.valueOf(uri));
        return f;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File f = file(uri);
        if (mode.contains("w")) {
            return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_WRITE_ONLY
                    | ParcelFileDescriptor.MODE_CREATE | ParcelFileDescriptor.MODE_TRUNCATE);
        }
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        File dir = Config.dir(getContext());
        if (dir != null && ThemeFiles.isCollection(uri.getPathSegments())) {
            File[] images = new File(dir, ThemeFiles.WALLPAPERS).listFiles((d, name) -> ThemeFiles.collectionImage(name));
            int n = 0;
            if (images != null) for (File f : images) if (f.delete()) n++;
            return n;
        }
        try {
            return file(uri).delete() ? 1 : 0;
        } catch (FileNotFoundException e) {
            return 0;
        }
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        if (!"set_jai_wallpaper".equals(method)) return super.call(method, arg, extras);
        Context ctx = getContext();
        Bundle result = new Bundle();
        if (ctx == null) {
            result.putBoolean("ok", false);
            return result;
        }
        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        int w = Math.max(1920, dm.widthPixels);
        int h = Math.max(1080, dm.heightPixels);
        if (dm.widthPixels > 0 && dm.heightPixels > 0) {
            w = dm.widthPixels;
            h = dm.heightPixels;
        }
        int markW = Math.round(w * (360f / 1920f));
        int markH = Math.round(markW * (98.556f / 208f));
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        try {
            Canvas canvas = new Canvas(bmp);
            canvas.drawColor(Color.BLACK);
            Drawable mark = ctx.getDrawable(R.drawable.ic_jai_mark);
            if (mark != null) {
                int left = (w - markW) / 2;
                int top = (h - markH) / 2;
                mark.setBounds(left, top, left + markW, top + markH);
                mark.draw(canvas);
            }
            WallpaperManager wm = WallpaperManager.getInstance(ctx);
            try {
                wm.suggestDesiredDimensions(w, h);
            } catch (SecurityException ignored) { }
            wm.setBitmap(bmp, null, true, WallpaperManager.FLAG_SYSTEM);
            result.putBoolean("ok", true);
            result.putInt("width", w);
            result.putInt("height", h);
        } catch (IOException | SecurityException e) {
            result.putBoolean("ok", false);
            result.putString("error", String.valueOf(e));
        } finally {
            bmp.recycle();
        }
        return result;
    }

    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri uri) { return null; }
    @Override public Cursor query(Uri uri, String[] p, String s, String[] a, String o) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int update(Uri uri, ContentValues v, String s, String[] a) { return 0; }
}
