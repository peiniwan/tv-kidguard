package com.kidguard.tv;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * A ten-minute nudge from AlarmManager. If the firmware cleaned up the background process, the
 * gap in screen-time accounting is at most ten minutes. start() is idempotent, so a healthy
 * service is unaffected.
 */
public final class WatchdogReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context ctx, Intent intent) {
        KidGuardService.start(ctx);
    }
}
