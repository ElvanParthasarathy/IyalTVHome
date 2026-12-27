package com.iyal.tv.launcher;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Installed app catalog, banner loading, order storage, and launch helper used by HomeShell.
 */
public class AppAdapter {

    static final class Entry {
        static final int APP = 0, HOME_SETTINGS = 1, CARD = 2, EMPTY = 3;

        final int kind;
        final String label;
        final ComponentName component;
        final String pkg;
        final Drawable banner;
        final Drawable icon;
        /** Text under the tile when it is focused in the grid: the label, plus the caption for a card. */
        final String name;
        /** Ambient glow colour; 0 until sampled from the banner, or the card's accent from the start. */
        int ambient;

        Entry(String label, ComponentName component, Drawable banner, Drawable icon) {
            this(APP, label, component, banner, icon, null, 0);
        }

        Entry(int kind, String label, ComponentName component, Drawable banner, Drawable icon, String caption, int accent) {
            this.kind = kind;
            this.label = label;
            this.component = component;
            this.pkg = component.getPackageName();
            this.banner = banner;
            this.icon = icon;
            this.name = caption == null ? label : label + " \u00B7 " + caption;
            this.ambient = accent;
        }
    }

    static final float FOCUS_SCALE = 1.10f;
    /** Design size of a tile (dp); tiles shrink from here when the columns don't fit, see tileWidthPx. */
    static final float DESIGN_W_DP = 180f, DESIGN_H_DP = 101f;

    /**
     * Tile width for a grid of this inner width: the cell minus room for the focus zoom and the glass
     * highlight, capped at the design size so 4 columns on a 1080p TV look exactly as before.
     */
    static int tileWidthPx(int innerWidthPx, int columns, float density) {
        int design = Math.round(DESIGN_W_DP * density);
        if (innerWidthPx <= 0 || columns <= 0) return design;
        int cell = innerWidthPx / columns;
        int fit = (int) ((cell - 12 * density) / FOCUS_SCALE);
        return Math.max(Math.round(80 * density), Math.min(design, fit));
    }

    static int tileHeightPx(int tileWidthPx) {
        return Math.round(tileWidthPx * DESIGN_H_DP / DESIGN_W_DP);
    }

    /** Height of one grid item: the tile, the name label under it and the item's own padding. */
    static int itemHeightPx(int tileHeightPx, float density) {
        return itemHeightPx(tileHeightPx, true, density);
    }

    /** The same for either layout: the plain grid (dock_row false) uses the compact spacing. */
    static int itemHeightPx(int tileHeightPx, boolean dockRow, float density) {
        return tileHeightPx + Math.round((dockRow ? ITEM_EXTRA_DP : COMPACT_ITEM_EXTRA_DP) * density);
    }

    /**
     * dock_row false: 4dp padding above and below, a 4dp gap and a 20dp name label, and 16dp kept under the last
     * row. The plain grid fits more rows on the screen, and with item_app.xml's roomier spacing the tiles came
     * out small with wide gaps between them.
     */
    static final float COMPACT_ITEM_EXTRA_DP = 4 + 4 + 4 + 20;
    static final float COMPACT_BOTTOM_ROOM_DP = 16;

    /** item_app.xml: 8dp padding above and below, a 7dp gap and the 22dp name label under the tile. */
    static final float ITEM_EXTRA_DP = 45;
    /** DockDecoration's offsets above and below the dock row. */
    static final float DOCK_EXTRA_DP = 6 + 12;
    /** Room kept under the last row rows_below_dock asks for (MainActivity places the dock with the same). */
    static final float BOTTOM_ROOM_DP = 30;
    /** Room kept above the dock for the dock title (48sp hero name plus its 40dp gap) when dock_title is on. */
    static final float TITLE_ROOM_DP = 104;
    /** dock_row false: room above the first row for its zoom and glass (MainActivity places the grid with it). */
    static final float TOP_ROOM_DP = 12;

    /**
     * Tile width that fits the columns across and, with rows_below_dock > 0, the dock (with its title above it,
     * if shown) plus that many rows down the grid's height; the smaller wins. With rows_below_dock = 0, or before
     * the grid has a height, only the width counts, as before. Without this, 2 or 3 rows below the dock did not
     * fit: the dock was pushed to the top and its title drew over the clock. With dock_row false there is no band
     * or title to make room for: the first row plus rows_below_dock rows fit under a small top margin.
     */
    static int tileWidthPx(int innerWidthPx, int gridHeightPx, int columns, int rowsBelowDock, boolean dockTitle,
                           boolean dockRow, float density) {
        int w = tileWidthPx(innerWidthPx, columns, density);
        if (gridHeightPx <= 0 || rowsBelowDock <= 0) return w;
        float reserved = (dockRow ? DOCK_EXTRA_DP + BOTTOM_ROOM_DP + (dockTitle ? TITLE_ROOM_DP : 0)
                : TOP_ROOM_DP + COMPACT_BOTTOM_ROOM_DP) * density;
        float perItem = (gridHeightPx - reserved) / (rowsBelowDock + 1);
        float tileH = perItem - (dockRow ? ITEM_EXTRA_DP : COMPACT_ITEM_EXTRA_DP) * density;
        int byHeight = Math.round(tileH * DESIGN_W_DP / DESIGN_H_DP);
        // Shrink at most to MIN_HEIGHT_FIT of the width-only size. Below that the tiles look lost in their wide
        // columns (2 rows under a titled dock came out at 80dp); the rows that still don't fit run off the bottom
        // and scroll, and MainActivity keeps the title's room above the dock.
        return Math.max(Math.max(Math.round(80 * density), Math.round(w * MIN_HEIGHT_FIT)), Math.min(w, byHeight));
    }

    /** The smallest share of the width-only tile size that fitting rows_below_dock into the height may go to. */
    static final float MIN_HEIGHT_FIT = 0.85f;

    private final Context ctx;
    private final boolean lowRam;
    private final boolean needAllIcons;
    /** The owner's saved order (Order): key -> rank. Empty when there is none or it no longer applies. */
    private Map<String, Integer> savedRanks = Collections.emptyMap();
    /** Dock size recorded with the saved order (Order.docked), or -1. */
    private int savedDocked = -1;
    /** Dock order (config.xml dock_apps, or a theme's config.json). */
    private final List<String> favourites;
    /** Never shown as tiles (res/values/config.xml, hidden_apps). */
    private Set<String> hidden;
    /** The theme's hidden_apps; the profile's own hidden apps are added to it. */
    private final Set<String> configHidden;
    /** Apps pre-seeded into the App library's "added" set (config.xml library_apps); empty by default. */
    private final Set<String> libraryPreload;
    private final boolean animations;
    private final boolean advancedEffects;
    /** Packages with a leanback entry at the last reload(): their tiles launch with the leanback category. */
    private Set<String> leanbackPackages = new HashSet<>();
    private final boolean showHomeSettings;
    /** Calmer motion for weak GPUs (config.xml, reduced_motion): shorter transitions. */
    private final boolean reducedMotion;
    /** Package to the action its tile sends instead of the start screen (config.xml, launch_actions). */
    private final Map<String, String> launchActions;
    /** Tile names and bundled banners that replace the app's own (config.xml, app_labels and app_banners). */
    private final Map<String, String> appLabels, appBanners;
    private final List<Entry> items = new ArrayList<>();

    AppAdapter(Context ctx, Config cfg) {
        this(ctx, cfg, true);
    }

    AppAdapter(Context ctx, Config cfg, boolean needAllIcons) {
        this.ctx = ctx;
        android.app.ActivityManager am = (android.app.ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
        lowRam = am != null && am.isLowRamDevice();
        this.needAllIcons = needAllIcons;
        this.favourites = cfg.dockApps;
        this.configHidden = new HashSet<>(cfg.hiddenApps);
        this.hidden = new HashSet<>(configHidden);
        this.libraryPreload = new HashSet<>(cfg.libraryApps);
        this.animations = cfg.animations;
        this.advancedEffects = cfg.animations && cfg.advancedEffects;
        this.showHomeSettings = cfg.showHomeSettingsShortcut;
        this.reducedMotion = cfg.reducedMotion;
        this.launchActions = cfg.launchActions;
        this.appLabels = cfg.appLabels;
        this.appBanners = cfg.appBanners;
    }

    /**
     * Rebuilds the tiles. A shown module card stands in for every tile of its package (same component,
     * so focus follows it); hidden_apps wins over a card, and a card's package in dock_apps takes that slot.
     */
    void reload(List<Cards.Card> cards, List<ResolveInfo> leanback) {
        PackageManager pm = ctx.getPackageManager();
        // The LEANBACK query is shared with the module-card check (MainActivity); copy it before adding
        // library apps so the caller's list stays as it was.
        List<ResolveInfo> found = new ArrayList<>(leanback);
        Set<String> tvPackages = new HashSet<>();
        for (ResolveInfo ri : found) if (ri.activityInfo != null) tvPackages.add(ri.activityInfo.packageName);
        leanbackPackages = tvPackages;
        // Copy before merging: LibraryApps.load() may return an immutable empty set (#419).
        Set<String> added = new HashSet<>(LibraryApps.load(ctx));
        added.addAll(libraryPreload);
        Set<String> removed = LibraryApps.loadRemoved(ctx);
        if (!added.isEmpty()) {
            Set<String> seen = new HashSet<>(tvPackages);
            for (ResolveInfo ri : pm.queryIntentActivities(
                    new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
                if (ri.activityInfo != null && added.contains(ri.activityInfo.packageName)
                        && seen.add(ri.activityInfo.packageName)) found.add(ri);
            }
        }
        Map<String, Cards.Card> cardByPkg = new HashMap<>();
        for (Cards.Card c : cards) cardByPkg.put(c.pkg, c);
        List<Entry> fresh = new ArrayList<>();
        // Some system apps declare two leanback entry points under one name (Sony's Timers & Clock on the
        // BRAVIA VU31), which would show as two identical tiles: keep the first per package and label.
        Set<String> seen = new HashSet<>();
        for (ResolveInfo ri : found) {
            if (ri.activityInfo == null) continue;
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(ctx.getPackageName()) || !ri.activityInfo.exported
                    || !LibraryApps.visible(tvPackages.contains(pkg), hidden.contains(pkg), added.contains(pkg), removed.contains(pkg))) continue;
            ComponentName component = new ComponentName(pkg, ri.activityInfo.name);
            Cards.Card card = cardByPkg.get(pkg);
            if (card != null && !card.component.equals(component)) continue;   // the card stands in for this tile
            // Same cleaner as the card prompt: an app label with a bidi override or line separator must not
            // redraw the tile name as something else (#117).
            String label = card != null ? card.label : Cards.cleanLabel(
                    appLabels.containsKey(pkg) ? appLabels.get(pkg) : String.valueOf(ri.loadLabel(pm)), pkg);
            if (!seen.add(pkg + '\n' + label)) continue;
            Drawable banner = bundledBanner(appBanners.get(pkg));
            if (banner == null) banner = loadBanner(pm, ri);
            Drawable icon = null;
            if (banner == null || needAllIcons) {
                icon = ri.loadIcon(pm);
                if (icon == null) {
                    try {
                        icon = pm.getApplicationIcon(pkg);
                    } catch (Exception ignored) {}
                }
            }
            if (banner == null && (icon == null || emptyArtwork(icon))) {
                icon = pm.getDefaultActivityIcon();
            }
            banner = limitBitmap(banner, lowRam ? 512 : 640, lowRam ? 288 : 360);
            icon = limitBitmap(icon, 192, 192);
            if (card != null) {
                fresh.add(new Entry(Entry.CARD, label, component, banner, icon, card.caption, card.accent));
            } else {
                fresh.add(new Entry(label, component, banner, icon));
            }
        }
        Collections.sort(fresh, (a, b) -> {
            // The owner's own order first; tiles it does not know (new installs) follow by the rule below.
            int saved = Order.compare(savedRanks, a.component.flattenToShortString(), b.component.flattenToShortString());
            if (saved != 0) return saved;
            int fa = favourites.indexOf(a.pkg), fb = favourites.indexOf(b.pkg);
            if (fa >= 0 || fb >= 0) {
                if (fa < 0) return 1;
                if (fb < 0) return -1;
                return Integer.compare(fa, fb);
            }
            // Cards come right after the configured dock apps, before the alphabetical grid.
            boolean ca = a.kind == Entry.CARD, cb = b.kind == Entry.CARD;
            if (ca != cb) return ca ? -1 : 1;
            return a.label.compareToIgnoreCase(b.label);
        });
        // Both Fire TV packages advertise the same MX Player TV banner. Keep the
        // first visible shortcut in the user's order. The library still lists both.
        String mxPackage = null;
        for (int i = 0; i < fresh.size(); i++) {
            Entry e = fresh.get(i);
            if (e.kind != Entry.APP || !isMxTv(e.pkg)) continue;
            if (mxPackage == null) mxPackage = e.pkg;
            else if (!mxPackage.equals(e.pkg)) {
                fresh.remove(i);
                break;
            }
        }
        // Retain the optional Default-home tile until dependent tile-ordering work is merged.
        if (showHomeSettings
                && pm.resolveActivity(new Intent(Settings.ACTION_HOME_SETTINGS), 0) != null) {
            fresh.add(new Entry(Entry.HOME_SETTINGS, ctx.getString(R.string.home_settings),
                    new ComponentName(ctx, HomeSettingsActivity.class), null,
                    IconNormalizer.normalize(ctx, ctx.getDrawable(R.drawable.ic_home_settings)), null, 0));
        }
        items.clear();
        items.addAll(fresh);
    }

    /** A banner_* drawable bundled with the launcher, or null for none or a name that is not one. */
    private Drawable bundledBanner(String name) {
        if (name == null || !name.startsWith("banner_")) return null;
        int id = ctx.getResources().getIdentifier(name, "drawable", ctx.getPackageName());
        return id != 0 ? ctx.getDrawable(id) : null;
    }

    // Bound retained software artwork on low-memory TVs. Package resources may share the source.
    private Drawable limitBitmap(Drawable artwork, int width, int height) {
        if (!(artwork instanceof android.graphics.drawable.BitmapDrawable)) return artwork;
        Bitmap src = ((android.graphics.drawable.BitmapDrawable) artwork).getBitmap();
        if (src == null || src.isRecycled() || src.getConfig() == Bitmap.Config.HARDWARE) return artwork;
        float scale = Math.min((float) width / src.getWidth(), (float) height / src.getHeight());
        if (scale >= 1f) return artwork;
        Bitmap scaled = Bitmap.createScaledBitmap(src, Math.max(1, Math.round(scale * src.getWidth())),
                Math.max(1, Math.round(scale * src.getHeight())), true);
        return new android.graphics.drawable.BitmapDrawable(ctx.getResources(), scaled);
    }

    private Drawable loadBanner(PackageManager pm, ResolveInfo ri) {
        int id = ri.activityInfo.banner;
        if (id == 0) id = ri.activityInfo.applicationInfo.banner;
        Drawable banner = null;
        if (id != 0) {
            try {
                Resources resources = pm.getResourcesForApplication(ri.activityInfo.applicationInfo);
                // Keep at least xhdpi detail rather than downsampling artwork before the focus zoom.
                int density = Math.max(DisplayMetrics.DENSITY_XHIGH, ctx.getResources().getDisplayMetrics().densityDpi);
                banner = resources.getDrawableForDensity(id, density, null);
            } catch (PackageManager.NameNotFoundException | Resources.NotFoundException ignored) {
            }
        }
        if (banner == null) banner = ri.activityInfo.loadBanner(pm);
        // A square "banner" counts as none: the tile shows the app's icon and name instead of a blur.
        if (banner == null || !isBannerShaped(banner.getIntrinsicWidth(), banner.getIntrinsicHeight())) {
            return null;
        }
        return emptyArtwork(banner) ? null : flattenRoundedBanner(banner);
    }

    // Some packages ship a plain fill or vertical gradient for both assets. Inspect
    // software bitmaps once at load time. A single nonuniform scanline preserves art.
    private static boolean emptyArtwork(Drawable drawable) {
        if (!(drawable instanceof android.graphics.drawable.BitmapDrawable)) return false;
        Bitmap bitmap = ((android.graphics.drawable.BitmapDrawable) drawable).getBitmap();
        if (bitmap == null || bitmap.isRecycled() || bitmap.getConfig() == Bitmap.Config.HARDWARE
                || bitmap.getWidth() > 2048 || bitmap.getHeight() > 2048) return false;
        int[] row = new int[bitmap.getWidth()];
        int height = bitmap.getHeight();
        for (int i = 0; i < height; i++) {
            int y = (height / 2 + i) % height;
            bitmap.getPixels(row, 0, row.length, 0, y, row.length, 1);
            if (!uniformRow(row)) return false;
        }
        return true;
    }

    static boolean uniformRow(int[] pixels) {
        for (int i = 1; i < pixels.length; i++) {
            if (pixels[i] != pixels[0]) return false;
        }
        return true;
    }

    /**
     * Some TV apps (e.g. CTx) ship pre-rounded banners with transparent corners that reveal the
     * card background underneath. Flatten those corners once at load time with the banner's own
     * median opaque edge color so every tile renders as a clean edge-to-edge 2dp rectangle without
     * cropping logos. Fully opaque banners pass through untouched with zero extra allocation.
     */
    private Drawable flattenRoundedBanner(Drawable banner) {
        if (banner.getOpacity() == PixelFormat.OPAQUE) return banner;
        int iw = banner.getIntrinsicWidth();
        int ih = banner.getIntrinsicHeight();
        if (iw <= 0 || ih <= 0) return banner;

        // Fast zero-allocation corner check for standard BitmapDrawables
        if (banner instanceof android.graphics.drawable.BitmapDrawable) {
            Bitmap src = ((android.graphics.drawable.BitmapDrawable) banner).getBitmap();
            if (src != null && !src.isRecycled() && src.getConfig() != Bitmap.Config.HARDWARE) {
                int sw = src.getWidth(), sh = src.getHeight();
                if (sw >= 4 && sh >= 4 && !hasTransparentCorner(src, sw, sh)) {
                    return banner;
                }
            }
        }

        // Cap working copy at 640x360 so oversized drawables cannot spike RAM on low-memory sticks.
        int bw = iw, bh = ih;
        if (bw > 640 || bh > 360) {
            float s = Math.min(640f / bw, 360f / bh);
            bw = Math.max(4, Math.round(bw * s));
            bh = Math.max(4, Math.round(bh * s));
        }
        try {
            Bitmap bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bmp);
            Rect oldBounds = new Rect(banner.getBounds());
            banner.setBounds(0, 0, bw, bh);
            banner.draw(c);
            banner.setBounds(oldBounds);

            if (!hasTransparentCorner(bmp, bw, bh)) {
                bmp.recycle();
                return banner;
            }
            int fill = sampleOpaqueEdgeColor(bmp, bw, bh);
            c.drawColor(fill, android.graphics.PorterDuff.Mode.DST_OVER);
            bmp.setHasAlpha(false);
            return new android.graphics.drawable.BitmapDrawable(ctx.getResources(), bmp);
        } catch (Exception ignored) {
            return banner;
        }
    }

    private static boolean hasTransparentCorner(Bitmap bmp, int w, int h) {
        int m = Math.min(2, Math.min(w, h) - 1);
        return Color.alpha(bmp.getPixel(0, 0)) < 250
                || Color.alpha(bmp.getPixel(w - 1, 0)) < 250
                || Color.alpha(bmp.getPixel(0, h - 1)) < 250
                || Color.alpha(bmp.getPixel(w - 1, h - 1)) < 250
                || Color.alpha(bmp.getPixel(m, m)) < 250
                || Color.alpha(bmp.getPixel(w - 1 - m, m)) < 250
                || Color.alpha(bmp.getPixel(m, h - 1 - m)) < 250
                || Color.alpha(bmp.getPixel(w - 1 - m, h - 1 - m)) < 250;
    }

    private static int sampleOpaqueEdgeColor(Bitmap bmp, int w, int h) {
        int maxSamples = 64;
        int[] rs = new int[maxSamples];
        int[] gs = new int[maxSamples];
        int[] bs = new int[maxSamples];
        int n = 0;

        int xStart = w / 4, xEnd = (w * 3) / 4;
        int xStep = Math.max(1, (xEnd - xStart) / 16);
        int yTop = Math.min(1, h - 1), yBot = Math.max(0, h - 2);
        for (int x = xStart; x <= xEnd && n < maxSamples - 1; x += xStep) {
            int ct = bmp.getPixel(x, yTop);
            if (Color.alpha(ct) >= 240) {
                rs[n] = Color.red(ct); gs[n] = Color.green(ct); bs[n] = Color.blue(ct); n++;
            }
            if (n < maxSamples) {
                int cb = bmp.getPixel(x, yBot);
                if (Color.alpha(cb) >= 240) {
                    rs[n] = Color.red(cb); gs[n] = Color.green(cb); bs[n] = Color.blue(cb); n++;
                }
            }
        }
        int yStart = h / 4, yEnd = (h * 3) / 4;
        int yStep = Math.max(1, (yEnd - yStart) / 16);
        int xLeft = Math.min(1, w - 1), xRight = Math.max(0, w - 2);
        for (int y = yStart; y <= yEnd && n < maxSamples - 1; y += yStep) {
            int cl = bmp.getPixel(xLeft, y);
            if (Color.alpha(cl) >= 240) {
                rs[n] = Color.red(cl); gs[n] = Color.green(cl); bs[n] = Color.blue(cl); n++;
            }
            if (n < maxSamples) {
                int cr = bmp.getPixel(xRight, y);
                if (Color.alpha(cr) >= 240) {
                    rs[n] = Color.red(cr); gs[n] = Color.green(cr); bs[n] = Color.blue(cr); n++;
                }
            }
        }
        if (n == 0) return 0xFF1A1A1A;
        Arrays.sort(rs, 0, n);
        Arrays.sort(gs, 0, n);
        Arrays.sort(bs, 0, n);
        int mid = n / 2;
        return Color.rgb(rs[mid], gs[mid], bs[mid]);
    }

    /**
     * Some apps declare a small square image as their banner (Rockchip's Media Center ships a 64 px one). Cropped
     * over a 16:9 tile it is a blur. A drawable with no intrinsic size (a colour, a shape) still fills the tile.
     */
    static boolean isBannerShaped(int width, int height) {
        return width <= 0 || height <= 0 || width >= height * 1.4f;
    }

    /** Lets go of every tile and its artwork (Home is in the background and memory is short). */
    void clear() {
        items.clear();
    }

    /** The apps the person in use has chosen not to see; the next reload leaves them out. */
    void setProfileHidden(Set<String> profileHidden) {
        Set<String> all = new HashSet<>(configHidden);
        all.addAll(profileHidden);
        hidden = all;
    }

    void open(Entry e) {
        launch(e);
    }

    /** Opens the tile's activity by explicit component, with no extras: a card can name nothing else. */
    private void launch(Entry e) {
        if (e.kind == Entry.HOME_SETTINGS) {
            ctx.startActivity(new Intent(ctx, HomeSettingsActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return;
        }
        Intent i = new Intent(Intent.ACTION_MAIN)
                .setComponent(e.component)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        // TV apps launch with the same leanback intent as from the stock launcher or the remote, so an app
        // already running resumes instead of restarting; only phone apps added from the library use plain MAIN.
        if (leanbackPackages.contains(e.pkg)) i.addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        String action = launchActions.get(e.pkg);
        if (action != null) {
            // NEW_TASK only: with RESET_TASK_IF_NEEDED, Android just brings a running task of the app to the front
            // ("Activity not started"), so the screen never opens while the app is up, e.g. MagentaTV's boot-time task.
            Intent byAction = new Intent(action).setPackage(e.pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (ctx.getPackageManager().resolveActivity(byAction, 0) != null) i = byAction;
        }
        try {
            ctx.startActivity(i);
            LastOpened.record(ctx, e.pkg);
            if (advancedEffects && !reducedMotion && ctx instanceof Activity) {
                ((Activity) ctx).overridePendingTransition(R.anim.app_open_enter, R.anim.app_open_exit);
            }
        } catch (Exception ex) {
            Toast.makeText(ctx, ctx.getString(R.string.cant_open, e.label), Toast.LENGTH_SHORT).show();
        }
    }

    int appCount() { return items.size(); }

    boolean containsPackage(String pkg) {
        for (Entry entry : items) if (entry.pkg.equals(pkg)) return true;
        return false;
    }

    /** Uses this saved order and dock size from the next reload() (Order.ranks, Order.docked). */
    void setSavedOrder(Map<String, Integer> ranks, int docked) {
        savedRanks = ranks;
        savedDocked = docked;
    }

    /** Tiles that can be moved: everything but the "Default home" tile, which always stays last. */
    int movableCount() {
        int n = items.size();
        return n > 0 && items.get(n - 1).kind == Entry.HOME_SETTINGS ? n - 1 : n;
    }

    /** Keys of the movable tiles in their current order, for Order. */
    List<String> movableKeys() {
        List<String> keys = new ArrayList<>();
        for (int i = 0; i < movableCount(); i++) {
            Entry e = items.get(i);
            if (e.kind != Entry.EMPTY) keys.add(e.component.flattenToShortString());
        }
        return keys;
    }

    /** Moves one tile; the others shift by one. */
    void move(int from, int to) {
        if (from == to || from < 0 || to < 0 || from >= movableCount() || to >= movableCount()) return;
        items.add(to, items.remove(from));
    }

    /** Stable key for the app at a position (its component), or null. */
    String keyAt(int position) {
        return position >= 0 && position < items.size() ? items.get(position).component.flattenToShortString() : null;
    }

    /** Position of the app with this key, or -1 when it is gone. */
    int positionOf(String key) {
        if (key == null) return -1;
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).component.flattenToShortString().equals(key)) return i;
        }
        return -1;
    }

    String labelAt(int position) {
        return position >= 0 && position < items.size() ? items.get(position).label : "";
    }

    String packageAt(int position) {
        return position >= 0 && position < items.size() ? items.get(position).pkg : null;
    }

    Drawable bannerAt(int position) {
        return position >= 0 && position < items.size() ? items.get(position).banner : null;
    }

    static boolean isMxTv(String pkg) {
        return "com.amazon.minitv.android.app".equals(pkg)
                || "com.mxtech.videoplayer.television".equals(pkg);
    }

    Drawable homeBannerAt(int position) {
        Drawable banner = bannerAt(position);
        if (banner == null) return new AppFallbackDrawable(iconAt(position));
        Drawable.ConstantState state = banner.getConstantState();
        return state == null ? banner : state.newDrawable(ctx.getResources());
    }

    Drawable iconAt(int position) {
        return position >= 0 && position < items.size() ? items.get(position).icon : null;
    }

    void launchAt(int position) {
        if (position >= 0 && position < items.size()) launch(items.get(position));
    }

    /** A vivid colour sampled from the app's banner (or icon), cached per entry; a card's accent when it set one. */
    int ambientColorAt(int position) {
        if (position < 0 || position >= items.size()) return 0xFF444444;
        Entry e = items.get(position);
        if (e.ambient == 0) e.ambient = vividColor(e.banner != null ? e.banner : e.icon);
        return e.ambient;
    }

    private static int vividColor(Drawable live) {
        if (live == null) return 0xFF444444;
        // Draw a private copy: changing the bounds of the drawable an ImageView shows would blank the tile.
        Drawable d = live.getConstantState() != null ? live.getConstantState().newDrawable().mutate() : live;
        Rect saved = new Rect(d.getBounds());
        int n = 12;
        Bitmap bmp = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        d.setBounds(0, 0, n, n);
        d.draw(c);
        d.setBounds(saved);
        int[] px = new int[n * n];
        bmp.getPixels(px, 0, n, 0, 0, n, n);
        bmp.recycle();
        float[] hsv = new float[3];
        int best = 0xFF444444;
        float bestScore = -1f;
        long r = 0, g = 0, b = 0;
        for (int p : px) {
            int pr = (p >> 16) & 0xFF, pg = (p >> 8) & 0xFF, pb = p & 0xFF;
            r += pr;
            g += pg;
            b += pb;
            int max = Math.max(pr, Math.max(pg, pb));
            int min = Math.min(pr, Math.min(pg, pb));
            float sat = max == 0 ? 0f : (max - min) / (float) max;
            float val = max / 255f;
            float score = sat * Math.min(1f, val * 1.4f);   // saturated and not too dark
            if (score > bestScore) {
                bestScore = score;
                best = p;
            }
        }
        if (bestScore < 0.25f) {   // nearly monochrome banner (e.g. white): use its average, lifted
            int avg = Color.rgb((int) (r / (n * n)), (int) (g / (n * n)), (int) (b / (n * n)));
            Color.colorToHSV(avg, hsv);
            hsv[2] = Math.max(hsv[2], 0.55f);
            return Color.HSVToColor(hsv);
        }
        Color.colorToHSV(best, hsv);
        hsv[1] = Math.min(1f, hsv[1] * 1.1f);
        hsv[2] = Math.max(0.5f, hsv[2]);
        return Color.HSVToColor(hsv);
    }
}
