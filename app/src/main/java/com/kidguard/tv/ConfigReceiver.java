package com.kidguard.tv;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;
import android.widget.Toast;

/**
 * Lets a parent set allowances from a computer over adb instead of hunting through a TV UI with the
 * remote. Everything is also available on the PIN-gated settings screen; this is only a shortcut.
 *
 * Example:
 *   adb shell am broadcast -a com.kidguard.tv.CONFIGURE \
 *       --es op SET_LIMIT --es pkg com.example.video --ei minutes 30
 *
 * The receiver is protected by WRITE_SECURE_SETTINGS, which the adb shell holds and ordinary apps do
 * not. If a firmware refuses the broadcast, use the settings screen on the TV.
 */
public final class ConfigReceiver extends BroadcastReceiver {

    private static final String TAG = "KidGuardConfig";
    static final String ACTION = "com.kidguard.tv.CONFIGURE";

    @Override
    public void onReceive(Context ctx, Intent intent) {
        if (intent == null || !ACTION.equals(intent.getAction())) return;
        String op = intent.getStringExtra("op");
        if (op == null) {
            Log.w(TAG, "missing op");
            return;
        }
        String pkg = intent.getStringExtra("pkg");
        String note = null;
        switch (op) {
            case "SET_LIMIT": {
                if (pkg == null) { Log.w(TAG, "SET_LIMIT needs --es pkg"); return; }
                int minutes = intent.getIntExtra("minutes", -1);
                if (minutes < 0) { Log.w(TAG, "SET_LIMIT needs --ei minutes"); return; }
                KidGuard.setLimitMinutes(ctx, pkg, minutes);
                note = pkg + " -> " + (minutes == 0 ? "不限" : minutes + " 分钟/天");
                if (minutes > 0 && !KidGuard.enabled(ctx)) KidGuard.setEnabled(ctx, true);
                break;
            }
            case "SET_PIN": {
                String pin = intent.getStringExtra("pin");
                if (pin == null || pin.length() != 4) { Log.w(TAG, "SET_PIN needs a 4-digit --es pin"); return; }
                KidGuard.setPin(ctx, pin);
                note = "密码已更新";
                break;
            }
            case "ENABLE":
                KidGuard.setEnabled(ctx, true);
                note = "家长控制已开启";
                break;
            case "DISABLE":
                KidGuard.setEnabled(ctx, false);
                note = "家长控制已关闭";
                break;
            case "RESET_TODAY":
                // Without a package name this used to return silently while the broadcast still
                // reported result=0, which reads as "done" from adb and is not. Reset everything
                // instead: that is what anyone typing RESET_TODAY with no package means.
                if (pkg == null) {
                    for (String p : KidGuard.limitedPackages(ctx)) KidGuard.resetToday(ctx, p);
                    note = "今天所有用量已清零";
                } else {
                    KidGuard.resetToday(ctx, pkg);
                    note = pkg + " 今天的用量已清零";
                }
                break;
            case "RESET_ALL":
                for (String p : KidGuard.limitedPackages(ctx)) KidGuard.resetToday(ctx, p);
                note = "今天所有用量已清零";
                break;
            case "START":
                KidGuardService.start(ctx);
                note = "守护服务已启动";
                break;
            default:
                Log.w(TAG, "unknown op " + op);
                return;
        }
        Log.i(TAG, op + ": " + note);
        try {
            Toast.makeText(ctx, note, Toast.LENGTH_LONG).show();
        } catch (RuntimeException ignored) {
            // A background receiver on some firmwares cannot show a toast; logcat already has the result.
        }
    }
}
