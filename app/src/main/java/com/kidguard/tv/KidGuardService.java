package com.kidguard.tv;

import android.app.ActivityManager;
import android.app.AlarmManager;
import android.app.AppOpsManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

/**
 * Watches which app is in front and adds up its screen time, one tick a second. When a limited app
 * runs out of its daily allowance, the block screen is put in front of it.
 *
 * It is a foreground service, restarted at boot and checked by a watchdog alarm, so it does not
 * depend on being the home screen or on any particular launcher.
 *
 * Android 6 sends no window events, so this polls usage stats. Time is only counted while an app stays
 * in front, which is why the delta between ticks is used rather than a fixed second.
 */
public class KidGuardService extends Service {

    private static final String TAG = "KidGuard";
    private static final long TICK_MS = 1000;
    /** A gap longer than this means the device slept or the service stalled; that time is not watched time. */
    private static final long MAX_GAP_MS = 5000;
    /**
     * How far back to ask for events. An app that stays in front emits no further move-to-front event,
     * so a short window comes back empty while the app is still on screen; the newest event found is
     * cached and kept as "in front" until a newer one replaces it.
     */
    private static final long LOOKBACK_MS = 60_000;
    /** Only used while nothing is cached: far enough back to find the app that is already in front. */
    private static final long COLD_LOOKBACK_MS = 12 * 60 * 60_000L;
    /** Do not restart the block screen more than once every few seconds. */
    private static final long BLOCK_COOLDOWN_MS = 2500;
    private static final int NOTIFICATION_ID = 1001;
    private static final String CHANNEL_ID = "kidguard";
    static final String ACTION_KEEPALIVE = "com.kidguard.tv.action.KEEPALIVE";

    private static boolean running;

    private final Handler handler = new Handler();
    private String lastPackage;
    private long lastAt;
    private long lastBlockAt;
    private boolean statsDenied;
    /** Newest move-to-front event seen so far, and its timestamp: what "in front" means between events. */
    private String cachedPackage;
    private long cachedAt;
    private String[] packages;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            try {
                step();
            } catch (RuntimeException e) {
                Log.w(TAG, "tick failed", e);
            }
            handler.postDelayed(this, TICK_MS);
        }
    };

    public static boolean isRunning() {
        return running;
    }

    /** Idempotent: the boot receiver and the watchdog both call this, sometimes while it is already up. */
    public static void start(Context ctx) {
        try {
            Intent i = new Intent(ctx.getApplicationContext(), KidGuardService.class);
            i.setAction(ACTION_KEEPALIVE);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ctx.getApplicationContext().startForegroundService(i);
            } else {
                ctx.getApplicationContext().startService(i);
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "could not start guard", e);
        }
    }

    /** Call once, from the boot receiver or the settings screen, to keep the guard alive after a kill. */
    public static void scheduleWatchdog(Context ctx) {
        AlarmManager am = (AlarmManager) ctx.getApplicationContext().getSystemService(ALARM_SERVICE);
        if (am == null) return;
        Intent i = new Intent(ctx.getApplicationContext(), WatchdogReceiver.class);
        PendingIntent pi = PendingIntent.getBroadcast(ctx.getApplicationContext(), 1, i,
                pendingFlags());
        // Was 60 s. Some TV firmwares treat an app that restarts itself every minute as misbehaving
        // and force-stop it, which also wipes this alarm - the guard died faster than the watchdog
        // could help. Ten minutes is plenty: the foreground service and START_STICKY handle normal
        // cases, this only catches the rare real kill.
        long interval = 10 * 60_000L;
        am.setInexactRepeating(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + interval, interval, pi);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        running = true;
        promoteToForeground();
        scheduleWatchdog(this);
        handler.postDelayed(tick, TICK_MS);
        Log.i(TAG, "guard service up");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // Restarted by the system after a kill: the counters are on disk, so picking up again is enough.
        promoteToForeground();
        return START_STICKY;
    }

    /** Android 14+ needs the foreground service type at startForeground time as well as in the manifest. */
    private void promoteToForeground() {
        Notification n = notification(!hasUsageAccess(this));
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIFICATION_ID, n);
        }
    }

    @Override
    public void onDestroy() {
        running = false;
        handler.removeCallbacks(tick);
        Log.i(TAG, "guard service down");
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private Notification notification(boolean needsPermission) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm != null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID, getString(R.string.notif_channel_name),
                    NotificationManager.IMPORTANCE_MIN);
            ch.setDescription(getString(R.string.notif_channel_desc));
            nm.createNotificationChannel(ch);
        }
        Intent open = new Intent(this, KidGuardSettingsActivity.class);
        PendingIntent content = PendingIntent.getActivity(this, 2, open,
                pendingFlags());
        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        b.setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(needsPermission
                        ? getString(R.string.notif_title_need_usage)
                        : getString(R.string.notif_title_guard))
                .setContentText(needsPermission
                        ? getString(R.string.notif_text_need_usage)
                        : getString(R.string.notif_text_guard))
                .setContentIntent(content)
                .setOngoing(true)
                .setPriority(Notification.PRIORITY_MIN)
                .setCategory(Notification.CATEGORY_SERVICE);
        return b.build();
    }

    /** Android 12+ refuses a PendingIntent without an explicit mutability flag. */
    private static int pendingFlags() {
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
        return flags;
    }

    /** True when the adb appops grant (or the TV's own Usage Access screen) is in place. */
    public static boolean hasUsageAccess(Context ctx) {
        try {
            AppOpsManager ops = (AppOpsManager) ctx.getSystemService(APP_OPS_SERVICE);
            if (ops == null) return false;
            return ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                    android.os.Process.myUid(), ctx.getPackageName()) == AppOpsManager.MODE_ALLOWED;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private void step() {
        long now = SystemClock.elapsedRealtime();
        String front = foregroundPackage();
        long gap = lastAt == 0 ? 0 : now - lastAt;

        // Master switch off: the service stays alive (so it is ready the moment a parent turns it on)
        // but neither counts time nor blocks anything. Reopening this screen does not inherit a stale gap.
        if (!KidGuard.enabled(this)) {
            lastPackage = front;
            lastAt = now;
            return;
        }

        // A dark screen (standby, or a screensaver that turns the panel off) is not watched time.
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        boolean screenOn = pm == null || pm.isInteractive();

        if (gap > 0 && gap <= MAX_GAP_MS && screenOn && front != null && front.equals(lastPackage)) {
            if (KidGuard.isLimited(this, front)) {
                KidGuard.addUsed(this, front, gap / 1000L);
                Log.d(TAG, "front=" + front + " gap=" + gap + " used=" + KidGuard.usedSeconds(this, front)
                        + " limit=" + KidGuard.limitMinutes(this, front));
                if (KidGuard.blocked(this, front)) {
                    showBlock(front);
                }
            }
        } else if (front == null || !front.equals(lastPackage)) {
            Log.d(TAG, "front=" + front + " gap=" + gap + " last=" + lastPackage + " screenOn=" + screenOn);
        }

        // The block screen closes itself when it is fully covered (KidBlockActivity.onStop). An app that
        // comes back to the front after that is caught by the next tick, so nothing to dismiss here.

        lastPackage = front;
        lastAt = now;
    }

    private void showBlock(String pkg) {
        long now = SystemClock.elapsedRealtime();
        if (now - lastBlockAt < BLOCK_COOLDOWN_MS) return;
        if (!KidGuard.enabled(this)) return;
        if (KidBlockActivity.isShowing()) return;
        lastBlockAt = now;

        // Android 10+ blocks activity starts from the background unless the app holds "display over
        // other apps" (SYSTEM_ALERT_WINDOW). Without it the popup may be silently dropped; say so in
        // logcat instead of leaving a guard that looks alive but never blocks.
        if (Build.VERSION.SDK_INT >= 29 && !Settings.canDrawOverlays(this)) {
            Log.w(TAG, "no overlay permission: Android 10+ may block the block screen");
        }

        // Go home first: the limited app drops to the background, its video stops, and the block screen
        // then covers the desktop rather than a picture that keeps talking behind it.
        try {
            startActivity(new Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_HOME)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException e) {
            Log.w(TAG, "could not go home", e);
        }

        // Killing it a moment later is what actually silences it: an app still coming out of the
        // foreground cannot be killed, so this waits for the home screen to take over.
        handler.postDelayed(() -> {
            try {
                ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
                if (am != null) am.killBackgroundProcesses(pkg);
            } catch (RuntimeException e) {
                Log.w(TAG, "could not stop " + pkg, e);
            }
            try {
                startActivity(KidBlockActivity.intentFor(this, pkg)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
            } catch (RuntimeException e) {
                Log.w(TAG, "could not show the block screen", e);
            }
        }, 500);
    }

    /** Package in front now: the newest move-to-front event seen, remembered until a newer one arrives. */
    private String foregroundPackage() {
        if (statsDenied) return null;
        UsageStatsManager stats = (UsageStatsManager) getSystemService(USAGE_STATS_SERVICE);
        if (stats == null) return cachedPackage;
        try {
            long now = System.currentTimeMillis();
            // With nothing cached yet, a 60 s window is useless: if the TV has been sitting on the same
            // app since before this process started - the normal case after a boot-time revive - there
            // is no move-to-front event in range at all, and the guard stays blind until the child
            // happens to switch apps. Seen live: 6 minutes of "no events yet and nothing cached" while
            // the home screen was up. So look far back once, take the newest event, then narrow down.
            long window = cachedPackage == null ? COLD_LOOKBACK_MS : LOOKBACK_MS;
            UsageEvents events = stats.queryEvents(now - window, now);
            if (events == null) return cachedPackage;
            UsageEvents.Event event = new UsageEvents.Event();
            int seen = 0;
            while (events.hasNextEvent()) {
                events.getNextEvent(event);
                seen++;
                if (event.getEventType() != UsageEvents.Event.MOVE_TO_FOREGROUND) continue;
                if (event.getTimeStamp() <= cachedAt) continue;
                String found = event.getPackageName();
                // This firmware's events carry the class name but not always the package name.
                if (found == null) found = packageOf(event.getClassName());
                if (found != null) {
                    cachedAt = event.getTimeStamp();
                    cachedPackage = found;
                }
            }
            if (seen == 0 && cachedPackage == null) {
                Log.d(TAG, "no events in " + window + " ms and nothing cached");
            }
            return cachedPackage;
        } catch (SecurityException denied) {
            // Usage access was taken away: stay quiet instead of spinning on a permission error.
            statsDenied = true;
            Log.w(TAG, "usage access not granted", denied);
            return cachedPackage;
        }
    }

    /** Longest installed package name that the class name belongs to, or null. */
    private String packageOf(String className) {
        if (className == null) return null;
        if (packages == null) {
            java.util.List<android.content.pm.PackageInfo> all =
                    getPackageManager().getInstalledPackages(0);
            String[] names = new String[all.size()];
            for (int i = 0; i < all.size(); i++) names[i] = all.get(i).packageName;
            packages = names;
        }
        String best = null;
        for (String name : packages) {
            if (className.startsWith(name) && (best == null || name.length() > best.length())) {
                best = name;
            }
        }
        return best;
    }
}
