package com.kidguard.tv;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Per-app daily screen-time limits. All state lives in one SharedPreferences file, so a reboot keeps
 * today's counters: usage is keyed by the date and simply stops matching at midnight.
 *
 * All state is local: KidGuardService reads usage events and KidBlockActivity is the gate. These
 * preferences are private to com.kidguard.tv.
 */
public final class KidGuard {

    static final String PREFS = "kid_guard";
    static final String DEFAULT_PIN = "1234";
    /** Minutes a correct PIN adds to one app when the child asks for more. */
    static final int BONUS_MINUTES = 15;

    private static final String KEY_ENABLED = "enabled";
    private static final String KEY_PIN = "pin";
    private static final String KEY_DAY = "day";
    private static final String KEY_TOTAL = "total_seconds";

    private KidGuard() {
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static String today() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }

    /** Clears the day's total when the date changes; per-app counters are keyed by day already. */
    private static void rollover(Context ctx) {
        SharedPreferences p = prefs(ctx);
        String day = today();
        if (!day.equals(p.getString(KEY_DAY, ""))) {
            // New day: drop yesterday's per-app counters too, otherwise the prefs file keeps
            // growing forever with one used:/bonus: key per app per day.
            SharedPreferences.Editor e = p.edit();
            String usedPrefix = "used:" + day + ":";
            String bonusPrefix = "bonus:" + day + ":";
            for (String key : p.getAll().keySet()) {
                if ((key.startsWith("used:") && !key.startsWith(usedPrefix))
                        || (key.startsWith("bonus:") && !key.startsWith(bonusPrefix))) {
                    e.remove(key);
                }
            }
            e.putString(KEY_DAY, day).putLong(KEY_TOTAL, 0L).apply();
        }
    }

    // ---- master switch ----

    static boolean enabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_ENABLED, false);
    }

    static void setEnabled(Context ctx, boolean on) {
        prefs(ctx).edit().putBoolean(KEY_ENABLED, on).apply();
    }

    // ---- parent PIN ----

    static String pin(Context ctx) {
        return prefs(ctx).getString(KEY_PIN, DEFAULT_PIN);
    }

    static void setPin(Context ctx, String value) {
        prefs(ctx).edit().putString(KEY_PIN, value).apply();
    }

    static boolean pinMatches(Context ctx, String attempt) {
        return attempt != null && attempt.equals(pin(ctx));
    }

    // ---- per-app limit, in minutes; 0 means unlimited ----

    static int limitMinutes(Context ctx, String pkg) {
        return prefs(ctx).getInt("limit:" + pkg, 0);
    }

    static void setLimitMinutes(Context ctx, String pkg, int minutes) {
        prefs(ctx).edit().putInt("limit:" + pkg, Math.max(0, minutes)).apply();
    }

    static boolean isLimited(Context ctx, String pkg) {
        return limitMinutes(ctx, pkg) > 0;
    }

    /** Every package that has a limit set, whether or not it is installed any more. */
    static Set<String> limitedPackages(Context ctx) {
        Set<String> out = new HashSet<>();
        for (String key : prefs(ctx).getAll().keySet()) {
            if (key.startsWith("limit:") && prefs(ctx).getInt(key, 0) > 0) {
                out.add(key.substring("limit:".length()));
            }
        }
        return out;
    }

    // ---- counters ----

    private static String usedKey(String pkg) {
        return "used:" + today() + ":" + pkg;
    }

    private static String bonusKey(String pkg) {
        return "bonus:" + today() + ":" + pkg;
    }

    static long usedSeconds(Context ctx, String pkg) {
        rollover(ctx);
        return prefs(ctx).getLong(usedKey(pkg), 0L);
    }

    static long bonusSeconds(Context ctx, String pkg) {
        rollover(ctx);
        return prefs(ctx).getLong(bonusKey(pkg), 0L);
    }

    static void addUsed(Context ctx, String pkg, long seconds) {
        if (seconds <= 0) return;
        rollover(ctx);
        SharedPreferences p = prefs(ctx);
        p.edit()
                .putLong(usedKey(pkg), p.getLong(usedKey(pkg), 0L) + seconds)
                .putLong(KEY_TOTAL, p.getLong(KEY_TOTAL, 0L) + seconds)
                .apply();
    }

    static void addBonus(Context ctx, String pkg, long seconds) {
        SharedPreferences p = prefs(ctx);
        p.edit().putLong(bonusKey(pkg), p.getLong(bonusKey(pkg), 0L) + seconds).apply();
    }

    /** Today's allowance in seconds: the limit plus anything a parent added. */
    static long allowanceSeconds(Context ctx, String pkg) {
        return limitMinutes(ctx, pkg) * 60L + bonusSeconds(ctx, pkg);
    }

    static long remainingSeconds(Context ctx, String pkg) {
        return Math.max(0L, allowanceSeconds(ctx, pkg) - usedSeconds(ctx, pkg));
    }

    /** True when this app has been watched for its whole allowance today. */
    static boolean blocked(Context ctx, String pkg) {
        return isLimited(ctx, pkg) && usedSeconds(ctx, pkg) >= allowanceSeconds(ctx, pkg);
    }

    static long totalUsedSeconds(Context ctx) {
        rollover(ctx);
        return prefs(ctx).getLong(KEY_TOTAL, 0L);
    }

    /** Localized duration such as "1 h 20 min", for the block screen and the settings rows. */
    static String formatDuration(Context ctx, long seconds) {
        long m = Math.max(0L, seconds) / 60L;
        if (m < 60) return ctx.getString(R.string.duration_minutes, m);
        return ctx.getString(R.string.duration_hours_minutes, m / 60, m % 60);
    }

    /** Wipes today's counters for one app, and keeps the day total in step with it. */
    static void resetToday(Context ctx, String pkg) {
        SharedPreferences p = prefs(ctx);
        String key = usedKey(pkg);
        long removed = p.getLong(key, 0L);
        long total = Math.max(0L, p.getLong(KEY_TOTAL, 0L) - removed);
        p.edit().remove(key).remove(bonusKey(pkg)).putLong(KEY_TOTAL, total).apply();
    }

    /** Clears every app's used time for today (including apps since set back to hidden/unlimited). */
    static void resetAllToday(Context ctx) {
        SharedPreferences p = prefs(ctx);
        SharedPreferences.Editor e = p.edit();
        String usedPrefix = "used:" + today() + ":";
        String bonusPrefix = "bonus:" + today() + ":";
        for (String key : p.getAll().keySet()) {
            if (key.startsWith(usedPrefix) || key.startsWith(bonusPrefix)) {
                e.remove(key);
            }
        }
        e.putLong(KEY_TOTAL, 0L).apply();
    }
}
