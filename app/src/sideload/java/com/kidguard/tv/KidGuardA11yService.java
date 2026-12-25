package com.kidguard.tv;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;

/**
 * Autostart path #2.
 *
 * Some TV firmwares do not deliver BOOT_COMPLETED to ordinary third-party apps, so the boot
 * receiver never fires there. An accessibility service, however, is bound by system_server after
 * boot for as long as it stays listed in Settings.Secure - "enabled_accessibility_services" - and
 * binding it starts this process. It is optional and off by default; enable it with the adb script.
 *
 * The service does nothing with the events it receives; its only job is to hand the process over to
 * KidGuardService. Foreground detection stays on usage stats - adding a second, differently-shaped
 * source of truth would just give us two things to disagree with each other.
 */
public class KidGuardA11yService extends AccessibilityService {

    private static final String TAG = "KidGuard";

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        Log.i(TAG, "a11y connected, starting guard");
        KidGuardService.start(this);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // Intentionally empty: binding is the whole point.
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public boolean onUnbind(Intent intent) {
        Log.i(TAG, "a11y unbound");
        return super.onUnbind(intent);
    }
}
