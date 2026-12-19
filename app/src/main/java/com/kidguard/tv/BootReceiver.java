package com.kidguard.tv;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Starts the guard after a reboot and after an APK update. Android 3.1+ keeps a freshly installed app
 * in the "stopped" state until something opens it once; the install script opens the settings screen,
 * which is what makes this receiver eligible for BOOT_COMPLETED afterwards.
 */
public final class BootReceiver extends BroadcastReceiver {

    private static final String[] START_ACTIONS = {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_USER_PRESENT,
            "android.intent.action.QUICKBOOT_POWERON"
    };

    @Override
    public void onReceive(Context ctx, Intent intent) {
        String action = intent == null ? null : intent.getAction();
        if (action == null) return;
        for (String a : START_ACTIONS) {
            if (a.equals(action)) {
                KidGuardService.start(ctx);
                return;
            }
        }
    }
}
