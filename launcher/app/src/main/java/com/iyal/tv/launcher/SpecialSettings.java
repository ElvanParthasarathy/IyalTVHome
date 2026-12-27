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
        final String titleEn;
        final String titleTa;
        final String descEn;
        final String descTa;
        final String action;
        final boolean needsPackageUri;

        Entry(int iconRes, String titleEn, String titleTa, String descEn, String descTa,
              String action, boolean needsPackageUri) {
            this.iconRes = iconRes;
            this.titleEn = titleEn;
            this.titleTa = titleTa;
            this.descEn = descEn;
            this.descTa = descTa;
            this.action = action;
            this.needsPackageUri = needsPackageUri;
        }

        String title(boolean isTamil) { return isTamil ? titleTa : titleEn; }
        String desc(boolean isTamil) { return isTamil ? descTa : descEn; }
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
                    "Display over other apps", "மற்ற செயலிகள் மேல் காண்பி",
                    "Allow or block apps from drawing overlays on top of other apps.",
                    "பிற செயலிகளின் மேல் தோன்றும் அனுமதியை நிர்வகிக்கவும்.",
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION, false),
            new Entry(R.drawable.ic_menu_info,
                    "Install unknown apps", "அறியப்படாத செயலிகள்",
                    "Choose which apps are allowed to install APK files.",
                    "APK கோப்புகளை நிறுவ அனுமதிக்கப்படும் செயலிகளைத் தேர்ந்தெடுக்கவும்.",
                    "android.settings.MANAGE_UNKNOWN_APP_SOURCES", false),
            new Entry(R.drawable.ic_tile_apps,
                    "Usage access", "பயன்பாட்டு அணுகல்",
                    "Control which apps can view app usage statistics.",
                    "செயலி பயன்பாட்டுத் தரவைப் பார்க்கும் அனுமதியை நிர்வகிக்கவும்.",
                    Settings.ACTION_USAGE_ACCESS_SETTINGS, false),
            new Entry(R.drawable.ic_menu_privacy,
                    "Notification access", "அறிவிப்பு அணுகல்",
                    "Manage apps permitted to read notifications.",
                    "அறிவிப்புகளைப் படிக்கும் செயலிகளின் அனுமதியை நிர்வகிக்கவும்.",
                    "android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS", false),
            new Entry(R.drawable.ic_tile_device,
                    "Picture-in-picture", "படத்தில் படம்",
                    "Control which apps can play video in a floating window.",
                    "மிதக்கும் சாளரத்தில் வீடியோ இயக்கும் செயலிகளைக் கட்டுப்படுத்தவும்.",
                    "android.settings.PICTURE_IN_PICTURE_SETTINGS", false),
            new Entry(R.drawable.ic_menu_info,
                    "All files access", "அனைத்து கோப்பு அணுகல்",
                    "Grant or revoke full storage access for apps that request it.",
                    "அனைத்து கோப்புகளையும் அணுகும் அனுமதியைச் செயலிவாரியாக அமைக்கவும்.",
                    ACTION_ALL_FILES, true),
            new Entry(R.drawable.ic_menu_tv,
                    "Default Home app", "இயல்புநிலை முகப்பு",
                    "Choose which launcher opens when pressing Home.",
                    "முகப்பு பொத்தானை அழுத்தும்போது திறக்கும் செயலியைத் தேர்ந்தெடுக்கவும்.",
                    Settings.ACTION_HOME_SETTINGS, false),
            new Entry(R.drawable.ic_menu_language,
                    "Captions", "துணைத் தலைப்புகள்",
                    "Adjust system caption style, size, and language.",
                    "துணைத் தலைப்பு எழுத்து நடை மற்றும் மொழியை அமைக்கவும்.",
                    Settings.ACTION_CAPTIONING_SETTINGS, false)
    };

    // Hidden vendor settings shown only on Tata Play / Technicolor firmware where exported.
    private static final Entry[] VENDOR_ENTRIES = {
            new Entry(R.drawable.ic_tile_audio,
                    "Default volume", "இயல்புநிலை ஒலியளவு",
                    "Set the startup volume level for this set-top box.",
                    "இந்த சாதனத்தின் தொடக்க ஒலியளவை அமைக்கவும்.",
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
