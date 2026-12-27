package com.iyal.tv.launcher;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** The people who use this TV: a name and a vector avatar each (a shape on a colour). Kept in the launcher's preferences. */
final class Profiles {
    static final class Profile {
        final String id;
        String name;
        int shape, color;

        Profile(String id, String name, int shape, int color) {
            this.id = id;
            this.name = name;
            this.shape = shape;
            this.color = color;
        }
    }

    static final int MAX_NAME = 32;
    static final String DEFAULT_ID = "default";
    private static final String PREFS = "profiles", LIST = "list", ACTIVE = "active";
    private static final android.util.LruCache<String, android.graphics.Bitmap> AVATAR_CACHE =
            new android.util.LruCache<>(12);

    static void clearAvatarCache() {
        AVATAR_CACHE.evictAll();
    }

    private Profiles() {
    }

    static List<Profile> list(Context ctx) {
        List<Profile> out = rawList(ctx);
        if (out.isEmpty()) {
            out.add(createAndSaveDefault(ctx));
        }
        return out;
    }

    private static List<Profile> rawList(Context ctx) {
        List<Profile> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(ctx).getString(LIST, "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new Profile(o.getString("id"), o.optString("n"), o.optInt("s"), o.optInt("c")));
            }
        } catch (JSONException ignored) {
        }
        return out;
    }

    private static Profile createAndSaveDefault(Context ctx) {
        boolean tamil = ctx.getResources().getConfiguration().getLocales().get(0).getLanguage().equals("ta");
        Profile fallback = new Profile(DEFAULT_ID, tamil ? "இல்லம்" : "Home", 0, 4);
        List<Profile> one = new ArrayList<>();
        one.add(fallback);
        save(ctx, one);
        prefs(ctx).edit().putBoolean("needs_name_setup", true).apply();
        if (prefs(ctx).getString(ACTIVE, "").isEmpty()) {
            setActive(ctx, fallback.id);
        }
        return fallback;
    }

    static boolean needsNameSetup(Context ctx) {
        return prefs(ctx).getBoolean("needs_name_setup", false);
    }

    /** Seeds a local profile only when no saved profile exists. */
    static void ensureFallbackIfEmpty(Context ctx) {
        if (rawList(ctx).isEmpty()) {
            createAndSaveDefault(ctx);
        }
    }

    private static void save(Context ctx, List<Profile> all) {
        JSONArray a = new JSONArray();
        try {
            for (Profile p : all) a.put(new JSONObject().put("id", p.id).put("n", p.name).put("s", p.shape).put("c", p.color));
        } catch (JSONException ignored) {
        }
        prefs(ctx).edit().putString(LIST, a.toString()).commit();   // on disk now: a kill or a power cut right after must not lose it
    }

    /** The profile in use, or null before the first one is made. */
    static Profile active(Context ctx) {
        List<Profile> all = list(ctx);
        String id = prefs(ctx).getString(ACTIVE, "");
        for (Profile p : all) if (p.id.equals(id)) return p;
        return all.isEmpty() ? null : all.get(0);
    }

    static String activeName(Context ctx) {
        Profile p = active(ctx);
        return p == null ? "" : p.name;
    }

    static void setActive(Context ctx, String id) {
        prefs(ctx).edit().putString(ACTIVE, id).commit();
    }

    static Profile add(Context ctx, String name, int shape, int color) {
        List<Profile> all = list(ctx);
        Profile p = new Profile(UUID.randomUUID().toString().substring(0, 8), clean(name), shape, color);
        all.add(p);
        save(ctx, all);
        prefs(ctx).edit().putBoolean("needs_name_setup", false).apply();
        return p;
    }

    static void update(Context ctx, String id, String name, int shape, int color) {
        List<Profile> all = list(ctx);
        for (Profile p : all) {
            if (!p.id.equals(id)) continue;
            // An explicit avatar edit replaces an old imported photo while keeping the profile ID.
            if (p.shape != shape || p.color != color) {
                photoFile(ctx, id).delete();
                clearAvatarCache();
            }
            p.name = clean(name);
            p.shape = shape;
            p.color = color;
        }
        save(ctx, all);
        prefs(ctx).edit().putBoolean("needs_name_setup", false).apply();
    }

    /** Removes a profile; the last one cannot be removed. */
    static void delete(Context ctx, String id) {
        List<Profile> all = list(ctx);
        if (all.size() <= 1) return;
        for (int i = 0; i < all.size(); i++) if (all.get(i).id.equals(id)) all.remove(i--);
        save(ctx, all);
        clearAvatarCache();
        if (id.equals(prefs(ctx).getString(ACTIVE, ""))) setActive(ctx, all.get(0).id);
    }

    /** What to add to a per-person file name: nothing for the first profile (it keeps the files that were there before
     *  profiles existed), "_id" for the others, so each person has their own app arrangement. */
    static String fileSuffix(Context ctx) {
        List<Profile> all = list(ctx);
        Profile p = active(ctx);
        return p == null || all.isEmpty() || all.get(0).id.equals(p.id) ? "" : "_" + p.id;
    }

    /**
     * The profile screen is for a start of the TV, not for every start of the launcher: Android kills the launcher when it
     * needs memory, and asking again then would be a nuisance. So the choice is remembered with the boot it was made in.
     */
    static boolean chosenThisBoot(Context ctx) {
        SharedPreferences p = prefs(ctx);
        return p.getInt("boot", -1) == bootCount(ctx)
                && android.os.SystemClock.elapsedRealtime() >= p.getLong("boot_at", Long.MAX_VALUE);
    }

    static void markChosen(Context ctx) {
        prefs(ctx).edit().putInt("boot", bootCount(ctx)).putLong("boot_at", android.os.SystemClock.elapsedRealtime()).apply();
    }

    private static int bootCount(Context ctx) {
        return android.provider.Settings.Global.getInt(ctx.getContentResolver(), android.provider.Settings.Global.BOOT_COUNT, 0);
    }

    /** The first profile is the main one: it has every app. The others can hide the ones they do not need. */
    static boolean isMain(Context ctx, String id) {
        List<Profile> all = list(ctx);
        return all.isEmpty() || all.get(0).id.equals(id);
    }

    /** The apps this person does not want on Home (empty for the main profile). */
    static java.util.Set<String> hidden(Context ctx, String id) {
        if (id == null || isMain(ctx, id)) return new java.util.HashSet<>();
        return new java.util.HashSet<>(prefs(ctx).getStringSet("hidden_" + id, new java.util.HashSet<>()));
    }

    static void setHidden(Context ctx, String id, String pkg, boolean hide) {
        java.util.Set<String> now = hidden(ctx, id);
        if (hide) now.add(pkg); else now.remove(pkg);
        prefs(ctx).edit().putStringSet("hidden_" + id, now).apply();
    }

    static String clean(String name) {
        String n = name == null ? "" : name.trim().replaceAll("\\s+", " ");
        if (n.length() > MAX_NAME) n = n.substring(0, MAX_NAME).trim();
        return n;
    }

    static java.io.File photoFile(Context ctx, String id) {
        return new java.io.File(ctx.getFilesDir(), "avatar_" + Math.abs(id.hashCode()) + ".img");
    }

    static int avatarSampleSize(int outWidth, int outHeight, int targetPx) {
        int px = Math.max(1, targetPx);
        int sample = 1;
        if (outWidth > 0 && outHeight > 0) {
            int halfW = outWidth / 2;
            int halfH = outHeight / 2;
            while ((halfW / sample) >= px && (halfH / sample) >= px) {
                sample *= 2;
            }
        }
        return sample;
    }

    /** Preserves an existing cached avatar, with the original local avatar as fallback. */
    static android.graphics.drawable.Drawable loadAvatarDrawable(Context ctx, Profile p, int sizePx) {
        int px = Math.max(1, sizePx);
        java.io.File f = photoFile(ctx, p.id);
        if (f.exists() && f.length() > 0) {
            String key = p.id + ":" + px + ":" + f.lastModified() + ":" + f.length();
            android.graphics.Bitmap cached = AVATAR_CACHE.get(key);
            if (cached != null && !cached.isRecycled()) {
                return new android.graphics.drawable.BitmapDrawable(ctx.getResources(), cached);
            }
            try {
                android.graphics.BitmapFactory.Options bounds = new android.graphics.BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath(), bounds);
                android.graphics.BitmapFactory.Options opts = new android.graphics.BitmapFactory.Options();
                opts.inSampleSize = avatarSampleSize(bounds.outWidth, bounds.outHeight, px);
                android.graphics.Bitmap raw = android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath(), opts);
                if (raw != null) {
                    android.graphics.Bitmap out = android.graphics.Bitmap.createBitmap(px, px, android.graphics.Bitmap.Config.ARGB_8888);
                    android.graphics.Canvas c = new android.graphics.Canvas(out);
                    android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG | android.graphics.Paint.FILTER_BITMAP_FLAG);
                    c.drawCircle(px / 2f, px / 2f, px / 2f, paint);
                    paint.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_IN));
                    android.graphics.Rect dst = new android.graphics.Rect(0, 0, px, px);
                    c.drawBitmap(raw, null, dst, paint);
                    raw.recycle();
                    AVATAR_CACHE.put(key, out);
                    return new android.graphics.drawable.BitmapDrawable(ctx.getResources(), out);
                }
            } catch (Exception ignored) {}
        }
        return new ProfileAvatar(ctx, p.shape, p.color, px);
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
