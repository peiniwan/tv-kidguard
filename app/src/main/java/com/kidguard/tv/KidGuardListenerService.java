package com.kidguard.tv;

import android.service.notification.NotificationListenerService;
import android.util.Log;

/**
 * Autostart path #3, optional and off by default.
 *
 * A service listed in Settings.Secure "enabled_notification_listeners" is bound by system_server
 * after boot, and that bind starts the process - no broadcast involved, so firmwares that withhold
 * BOOT_COMPLETED from third-party apps cannot stop it. onListenerConnected runs once the binding is
 * live.
 *
 * Nothing is read from notifications.
 */
public class KidGuardListenerService extends NotificationListenerService {

    private static final String TAG = "KidGuard";

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        Log.i(TAG, "notification listener connected, starting guard");
        KidGuardService.start(this);
    }
}
