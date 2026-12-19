package com.kidguard.tv;

import android.app.Activity;
import android.app.AlertDialog;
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
        // Remotes that carry digits can type straight into the pad.
        if (keyCode >= KeyEvent.KEYCODE_0 && keyCode <= KeyEvent.KEYCODE_9) {
            View focused = getCurrentFocus();
            if (focused instanceof TextView) {
                TextView key = (TextView) focused;
                for (String label : new String[]{"0", "1", "2", "3", "4", "5", "6", "7", "8", "9"}) {
                    if (label.contentEquals(key.getText())) {
                        key.performClick();
                        return true;
                    }
                }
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
        root.setPadding(dp(48), dp(24), dp(48), dp(24));

        TextView title = new TextView(this);
        title.setText("今天看够啦");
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
        card.setPadding(dp(28), dp(16), dp(28), dp(16));

        TextView hint = new TextView(this);
        hint.setText("输入 4 位家长密码，可再获得 " + KidGuard.BONUS_MINUTES + " 分钟");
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
        return "「" + name + "」今天已经看了 " + KidGuard.formatDuration(used) + "\n这块份额用完了，明天再来。";
    }

    private void checkPin(String attempt) {
        if (KidGuard.pinMatches(this, attempt)) {
            offerParentChoices();
            return;
        }
        pad.reset();
        pad.focus();
        message.setText("密码不对，再试一次。");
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
        new AlertDialog.Builder(this)
                .setTitle("家长操作")
                .setItems(new String[]{
                        "再给 " + KidGuard.BONUS_MINUTES + " 分钟",
                        "重置今天（重新给一份完整时长）",
                        "进入家长设置（改各个应用的时长）"
                }, (dialog, which) -> {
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
                })
                .setOnCancelListener(dialog -> {
                    pad.reset();
                    pad.focus();
                })
                .setNegativeButton("取消", (d, w) -> {
                    pad.reset();
                    pad.focus();
                })
                .show();
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
