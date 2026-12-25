package com.kidguard.tv;

import android.graphics.Insets;
import android.os.Build;
import android.view.View;
import android.view.WindowInsets;

/**
 * targetSdk 35+ forces edge-to-edge on phones (Android 15+): the window now draws under the
 * status bar, navigation bar and keyboard. Add those insets to the base padding of a root view so
 * nothing is covered, while old devices (our Android 6 TV, Android 7 phone) get the plain padding.
 */
final class InsetsHelper {

    private InsetsHelper() {
    }

    static void applyWithPadding(View view, int left, int top, int right, int bottom) {
        view.setPadding(left, top, right, bottom);
        view.setOnApplyWindowInsetsListener((v, insets) -> {
            int l = left;
            int t = top;
            int r = right;
            int b = bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                l += bars.left;
                t += bars.top;
                r += bars.right;
                b += bars.bottom;
            } else {
                l += insets.getSystemWindowInsetLeft();
                t += insets.getSystemWindowInsetTop();
                r += insets.getSystemWindowInsetRight();
                b += insets.getSystemWindowInsetBottom();
            }
            v.setPadding(l, t, r, b);
            return insets;
        });
    }
}
