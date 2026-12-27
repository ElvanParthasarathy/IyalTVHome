package com.iyal.tv.launcher;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.TextClock;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;

/**
 * The Home date. In Tamil the system writes Saturday and Wednesday as the short planet names; the short weekday names people
 * say are காரி and அறிவன் (the other days are short too), so those two are swapped in after the system has formatted the date.
 */
public class DateClock extends TextClock {
    public DateClock(Context context) {
        super(context);
    }

    public DateClock(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public DateClock(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    @Override
    public void setText(CharSequence text, BufferType type) {
        super.setText(tamilDays(getContext(), text), type);
    }

    static boolean isTaLatn(Locale loc) {
        return loc != null && "ta".equals(loc.getLanguage()) && "Latn".equals(loc.getScript());
    }

    /** Formats a Latin-script Tanglish date (ICU has no ta-Latn CLDR month/weekday tables). */
    static CharSequence formatTaLatnDate(Context ctx, Locale loc, CharSequence fallback) {
        if (ctx == null || !isTaLatn(loc)) return fallback;
        Calendar c = Calendar.getInstance();
        int[] days = {R.string.wd_sun, R.string.wd_mon, R.string.wd_tue, R.string.wd_wed,
                R.string.wd_thu, R.string.wd_fri, R.string.wd_sat};
        int idx = Math.max(0, Math.min(6, c.get(Calendar.DAY_OF_WEEK) - 1));
        String wd = ctx.getString(days[idx]);
        String dayMonth = new SimpleDateFormat("d MMM", Locale.ENGLISH).format(c.getTime());
        return wd + ", " + dayMonth;
    }

    private static CharSequence tamilDays(Context ctx, CharSequence text) {
        Locale loc = Locale.getDefault();
        if (text == null || ctx == null) return text;
        if (isTaLatn(loc)) return formatTaLatnDate(ctx, loc, text);
        if (!"ta".equals(loc.getLanguage())) return text;
        String s = text.toString();
        s = swap(s, Calendar.SATURDAY, ctx.getString(R.string.weekday_sat_ta));
        s = swap(s, Calendar.WEDNESDAY, ctx.getString(R.string.weekday_wed_ta));
        return s;
    }

    /** Replaces the system's name for one weekday, found by formatting that weekday the same way. */
    private static String swap(String s, int day, String name) {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.DAY_OF_WEEK, day);
        String system = new SimpleDateFormat("EEEE", Locale.getDefault()).format(c.getTime());
        return system.isEmpty() || s.startsWith(name) ? s : s.replace(system, name);
    }
}
