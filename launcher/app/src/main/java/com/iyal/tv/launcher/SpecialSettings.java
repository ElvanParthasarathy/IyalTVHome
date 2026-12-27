package com.iyal.tv.launcher;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Resolves hidden/special Android TV settings and vendor-specific (e.g. Tata Play / Technicolor)
 * settings dynamically. Only entries backed by a usable, exported, non-stub activity appear.
 */
final class SpecialSettings {
    static final String ACTION_ALL_FILES = "android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION";
    private static final String PERM_MANAGE_EXTERNAL_STORAGE = "android.permission.MANAGE_EXTERNAL_STORAGE";

    static final class Entry {
        final int iconRes;
        final int titleRes;
        final int descRes;
        final String action;
        final boolean needsPackageUri;

        Entry(int iconRes, int titleRes, int descRes, String action, boolean needsPackageUri) {
            this.iconRes = iconRes;
            this.titleRes = titleRes;
            this.descRes = descRes;
            this.action = action;
            this.needsPackageUri = needsPackageUri;
        }

        String title(Context ctx) { return ctx.getString(titleRes); }
        String desc(Context ctx) { return ctx.getString(descRes); }
    }

    static final class AppTarget {
        final String label;
        final String packageName;

        AppTarget(String label, String packageName) {
            this.label = label;
            this.packageName = packageName;
        }
    }

    // Only settings actually hidden from stock Android TV / Tata Sky Settings menus.
    private static final Entry[] SPECIAL_ENTRIES = {
            new Entry(R.drawable.ic_menu_privacy,
                    R.string.special_overlay, R.string.special_overlay_desc,
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION, false),
            new Entry(R.drawable.ic_menu_info,
                    R.string.special_unknown_apps, R.string.special_unknown_apps_desc,
                    "android.settings.MANAGE_UNKNOWN_APP_SOURCES", false),
            new Entry(R.drawable.ic_tile_apps,
                    R.string.special_usage, R.string.special_usage_desc,
                    Settings.ACTION_USAGE_ACCESS_SETTINGS, false),
            new Entry(R.drawable.ic_menu_privacy,
                    R.string.special_notif, R.string.special_notif_desc,
                    "android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS", false),
            new Entry(R.drawable.ic_tile_device,
                    R.string.special_pip, R.string.special_pip_desc,
                    "android.settings.PICTURE_IN_PICTURE_SETTINGS", false),
            new Entry(R.drawable.ic_menu_info,
                    R.string.special_all_files, R.string.special_all_files_desc,
                    ACTION_ALL_FILES, true),
            new Entry(R.drawable.ic_menu_tv,
                    R.string.special_home, R.string.special_home_desc,
                    Settings.ACTION_HOME_SETTINGS, false),
            new Entry(R.drawable.ic_menu_language,
                    R.string.special_captions, R.string.special_captions_desc,
                    Settings.ACTION_CAPTIONING_SETTINGS, false)
    };

    // Hidden vendor settings shown only on Tata Play / Technicolor firmware where exported.
    private static final Entry[] VENDOR_ENTRIES = {
            new Entry(R.drawable.ic_tile_audio,
                    R.string.special_default_volume, R.string.special_default_volume_desc,
                    "technicolor.intent.action.DEFAULT_VOLUME", false)
    };

    private SpecialSettings() {}

    static boolean isUsableActivityName(String name) {
        if (name == null || name.isEmpty()) return false;
        return !name.contains("CTSDummy")
                && !name.contains("EmptyStubActivity")
                && !name.contains("frameworkpackagestubs");
    }

    static boolean isUsable(ResolveInfo ri) {
        return ri != null && ri.activityInfo != null
                && ri.activityInfo.exported
                && isUsableActivityName(ri.activityInfo.name);
    }

    private static boolean resolves(PackageManager pm, String pkgName, Entry entry) {
        Intent intent = entry.needsPackageUri
                ? new Intent(entry.action, Uri.parse("package:" + pkgName))
                : new Intent(entry.action);
        return isUsable(pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY));
    }

    static List<Entry> availableSpecial(Context ctx) {
        PackageManager pm = ctx.getPackageManager();
        String pkg = ctx.getPackageName();
        List<Entry> out = new ArrayList<>();
        for (Entry e : SPECIAL_ENTRIES) {
            if (resolves(pm, pkg, e)) out.add(e);
        }
        return out;
    }

    static List<Entry> availableVendor(Context ctx) {
        PackageManager pm = ctx.getPackageManager();
        String pkg = ctx.getPackageName();
        List<Entry> out = new ArrayList<>();
        for (Entry e : VENDOR_ENTRIES) {
            if (resolves(pm, pkg, e)) out.add(e);
        }
        return out;
    }

    static boolean hasAny(Context ctx) {
        return !availableVendor(ctx).isEmpty() || !availableSpecial(ctx).isEmpty();
    }

    /** Apps declaring MANAGE_EXTERNAL_STORAGE, for per-package All Files Access launch. */
    static List<AppTarget> allFilesApps(Context ctx) {
        PackageManager pm = ctx.getPackageManager();
        List<AppTarget> out = new ArrayList<>();
        for (PackageInfo pi : pm.getInstalledPackages(PackageManager.GET_PERMISSIONS)) {
            if (pi.requestedPermissions == null || pi.applicationInfo == null) continue;
            if (pi.packageName.equals(ctx.getPackageName())) continue;
            boolean wants = false;
            for (String perm : pi.requestedPermissions) {
                if (PERM_MANAGE_EXTERNAL_STORAGE.equals(perm)) {
                    wants = true;
                    break;
                }
            }
            if (!wants) continue;
            CharSequence l = pi.applicationInfo.loadLabel(pm);
            String label = (l == null || l.length() == 0) ? pi.packageName : l.toString();
            out.add(new AppTarget(label, pi.packageName));
        }
        Collections.sort(out, (a, b) -> a.label.compareToIgnoreCase(b.label));
        return out;
    }

    static Intent intentFor(Entry entry) {
        return new Intent(entry.action);
    }

    static Intent allFilesIntent(String pkg) {
        return new Intent(ACTION_ALL_FILES, Uri.parse("package:" + pkg));
    }
}
