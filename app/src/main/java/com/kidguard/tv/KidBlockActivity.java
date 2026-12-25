package com.kidguard.tv;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Full-screen block: this app's daily allowance is gone. The remote can only work the keypad, and only
 * a correct parent PIN adds more time.
 *
 * A HOME press still returns to the launcher, which holds nothing to watch; KidGuardService puts this
 * screen straight back the moment the limited app comes to the front again.
 */
public final class KidBlockActivity extends Activity {

    static final String EXTRA_PKG = "com.kidguard.tv.extra.BLOCK_PKG";

    /** The instance on screen, so the service can close it once the child goes back to the launcher. */
    private static KidBlockActivity current;

    private String pkg = "";
    private TextView message;
    private PinPad pad;

    private static final int COLOR_BG = Color.parseColor("#0B0B0D");
    private static final int COLOR_CARD = Color.parseColor("#1A1A1F");
    private static final int COLOR_TEXT = Color.parseColor("#F2F2F5");
    private static final int COLOR_DIM = Color.parseColor("#9A9AA5");
    private static final int COLOR_BAD = Color.parseColor("#FF6B6B");

    static Intent intentFor(Context ctx, String pkg) {
        return new Intent(ctx, KidBlockActivity.class).putExtra(EXTRA_PKG, pkg);
    }

    static boolean isShowing() {
        return current != null;
    }

    static void dismissIfShowing() {
        KidBlockActivity showing = current;
        if (showing != null) showing.finish();
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (getIntent() != null && getIntent().hasExtra(EXTRA_PKG)) {
            pkg = getIntent().getStringExtra(EXTRA_PKG);
        }
        setContentView(buildUi());
    }

    @Override
    protected void onResume() {
        super.onResume();
        current = this;
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (current == this) current = null;
    }

    /**
     * Fully covered means the child went back to the launcher (HOME), which holds nothing to watch.
     * Closing here is what gets the block screen out of the way without a package-name guess in the
     * service: the block screen and the launcher share one package, so the name cannot tell them apart.
     */
    @Override
    protected void onStop() {
        super.onStop();
        if (!isChangingConfigurations()) finish();
    }

    @Override
    public void onBackPressed() {
        // The way out is the parent PIN, not the back key.
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        // Remotes that carry digits type straight into the pad. (The old code clicked whichever
        // key happened to be focused, so pressing 1-4 just typed the focused digit over and over.)
        if (keyCode >= KeyEvent.KEYCODE_0 && keyCode <= KeyEvent.KEYCODE_9) {
            if (pad != null) {
                pad.type(String.valueOf((char) ('0' + (keyCode - KeyEvent.KEYCODE_0))));
            }
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(COLOR_BG);
        // Tight side padding: the 3-column keypad (3 x (72dp + 12dp margins) = 252dp) otherwise
        // overflowed the card on a 360dp-wide phone and the outer keys 1/3 were clipped.
        // InsetsHelper also keeps the card clear of Android 15+ edge-to-edge system bars.
        InsetsHelper.applyWithPadding(root, dp(16), dp(24), dp(16), dp(24));

        TextView title = new TextView(this);
        title.setText(R.string.block_title);
        title.setTextColor(COLOR_TEXT);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 38);
        title.setGravity(Gravity.CENTER);
        root.addView(title);

        message = new TextView(this);
        message.setTextColor(COLOR_DIM);
        message.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        message.setGravity(Gravity.CENTER);
        message.setPadding(0, dp(10), 0, dp(16));
        message.setText(describe());
        root.addView(message);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER);
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(COLOR_CARD);
        cardBg.setCornerRadius(dp(20));
        card.setBackground(cardBg);
        card.setPadding(dp(12), dp(16), dp(12), dp(16));

        TextView hint = new TextView(this);
        hint.setText(getString(R.string.block_hint, KidGuard.BONUS_MINUTES));
        hint.setTextColor(COLOR_DIM);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        hint.setGravity(Gravity.CENTER);
        card.addView(hint);

        pad = PinPad.create(this, new PinPad.Listener() {
            @Override
            public void onPin(String pin) {
                checkPin(pin);
            }
        });
        card.addView(pad.view());
        root.addView(card);
        pad.focus();
        return root;
    }

    private String describe() {
        String name = pkg;
        try {
            PackageManager pm = getPackageManager();
            name = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (Exception ignored) {
            // Uninstalled or hidden: the package name still says which app ran out.
        }
        long used = KidGuard.usedSeconds(this, pkg);
        return getString(R.string.block_desc, name, KidGuard.formatDuration(this, used));
    }

    private void checkPin(String attempt) {
        if (KidGuard.pinMatches(this, attempt)) {
            offerParentChoices();
            return;
        }
        pad.reset();
        pad.focus();
        message.setText(R.string.block_wrong);
        message.setTextColor(COLOR_BAD);
        message.postDelayed(() -> {
            if (isFinishing()) return;
            message.setText(describe());
            message.setTextColor(COLOR_DIM);
        }, 2500);
    }

    /**
     * What a parent can do at the set: top the allowance up a little, clear today's count so the app
     * starts a fresh share (the evening case: watched 30 minutes in the morning, 30 more after dinner),
     * or go straight to the settings to set another app's allowance.
     */
    private void offerParentChoices() {
        Dialog dialog = KidDialog.choose(this, getString(R.string.block_menu_title), new String[]{
                getString(R.string.block_bonus, KidGuard.BONUS_MINUTES),
                getString(R.string.block_reset),
                getString(R.string.block_settings)
        }, which -> {
            if (which == 0) {
                KidGuard.addBonus(this, pkg, KidGuard.BONUS_MINUTES * 60L);
                finish();
            } else if (which == 1) {
                KidGuard.resetToday(this, pkg);
                finish();
            } else {
                // The settings screen has its own PIN gate, so the extra is not a way around it.
                startActivity(new Intent(this, KidGuardSettingsActivity.class));
                finish();
            }
        }, null, null);
        dialog.setOnDismissListener(d -> {
            pad.reset();
            pad.focus();
        });
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
