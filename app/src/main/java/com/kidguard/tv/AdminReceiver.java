package com.kidguard.tv;

import android.app.admin.DeviceAdminReceiver;

/**
 * Optional hardening: activating this device admin (dpm set-active-admin) stops the guard from being
 * uninstalled without first deactivating it in Settings. It requests no policies and never locks or
 * wipes the device. Not activated by the install script by default, because it makes uninstall a
 * two-step operation; see README.md for the one-line activation and deactivation commands.
 */
public final class AdminReceiver extends DeviceAdminReceiver {
}
