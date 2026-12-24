package com.kidguard.tv;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The 4-digit keypad the block screen and the parent screen share. Remote-first: the arrows move the
 * focus around the grid and OK types, so no on-screen keyboard (and no letter hunting) is involved.
 */
final class PinPad {

    interface Listener {
        /** A fourth digit was just typed. */
        void onPin(String pin);

        /** After every key press, so the caller can show a hint or shake the dots. */
        default void onChanged(String typed) {
        }
    }

    private static final int COLOR_TEXT = Color.parseColor("#F2F2F5");
    private static final int COLOR_KEY = Color.parseColor("#26262D");
    private static final int COLOR_FOCUS = Color.parseColor("#4C8DFF");
    private static final int MAX = 4;

    private final Context ctx;
    private final LinearLayout root;
    private final TextView display;
    private final StringBuilder typed = new StringBuilder();
    private final TextView[] keys = new TextView[12];
    private final Listener listener;

    private PinPad(Context ctx, Listener listener) {
        this.ctx = ctx;
        this.listener = listener;
        root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);

        display = new TextView(ctx);
        display.setTextColor(COLOR_TEXT);
        display.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        display.setGravity(Gravity.CENTER);
        // Keep "－ － － －" on one line even inside the narrower block-screen card on a phone;
        // 30sp with 0.4em tracking wrapped the fourth dot onto a second line at 360dp width.
        display.setLetterSpacing(0.1f);
        display.setPadding(0, dp(6), 0, dp(14));
        root.addView(display);
        render();

        String[][] rows = {{"1", "2", "3"}, {"4", "5", "6"}, {"7", "8", "9"}, {"←", "0", ""}};
        int index = 0;
        for (String[] row : rows) {
            LinearLayout line = new LinearLayout(ctx);
            line.setOrientation(LinearLayout.HORIZONTAL);
            line.setGravity(Gravity.CENTER);
            for (String label : row) {
                if (label.isEmpty()) {
                    View spacer = new View(ctx);
                    spacer.setLayoutParams(new LinearLayout.LayoutParams(dp(72), dp(52)));
                    line.addView(spacer);
                    index++;
                    continue;
                }
                TextView key = new TextView(ctx);
                key.setText(label);
                key.setTextColor(COLOR_TEXT);
                key.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
                key.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(72), dp(52));
                lp.setMargins(dp(6), dp(5), dp(6), dp(5));
                key.setLayoutParams(lp);
                key.setFocusable(true);
                // Do NOT set focusableInTouchMode(true): on a touchscreen the first tap on a
                // not-yet-focused view is swallowed by requestFocus (View.onTouchEvent skips the
                // click when focus was taken), so typing a PIN needed a double tap on every key.
                // D-pad focus on TV still works because that mode is not touch mode.
                key.setBackground(background(false));
                key.setOnFocusChangeListener((v, hasFocus) -> v.setBackground(background(hasFocus)));
                final String value = label;
                key.setOnClickListener(v -> press(value));
                line.addView(key);
                keys[index++] = key;
            }
            root.addView(line);
        }
    }

    static PinPad create(Context ctx, Listener listener) {
        return new PinPad(ctx, listener);
    }

    View view() {
        return root;
    }

    /** Clears what was typed, for a wrong PIN. */
    void reset() {
        typed.setLength(0);
        render();
    }

    /** Focuses the middle key, so the first arrow press lands somewhere sensible. */
    void focus() {
        root.post(() -> {
            if (keys[4] != null) keys[4].requestFocus();
        });
    }

    /** Types one digit exactly as if its on-screen key was clicked (for TV remote number keys). */
    void type(String digit) {
        press(digit);
    }

    private void press(String label) {
        if ("←".equals(label)) {
            if (typed.length() > 0) typed.setLength(typed.length() - 1);
            render();
            if (listener != null) listener.onChanged(typed.toString());
            return;
        }
        if (typed.length() >= MAX) return;
        typed.append(label);
        render();
        if (listener != null) {
            listener.onChanged(typed.toString());
            if (typed.length() == MAX) listener.onPin(typed.toString());
        }
    }

    private void render() {
        StringBuilder shown = new StringBuilder();
        for (int i = 0; i < MAX; i++) {
            if (i > 0) shown.append(' ');
            shown.append(i < typed.length() ? '●' : '－');
        }
        display.setText(shown.toString());
    }

    private GradientDrawable background(boolean focused) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(focused ? COLOR_FOCUS : COLOR_KEY);
        d.setCornerRadius(dp(12));
        return d;
    }

    private int dp(int value) {
        return (int) (value * ctx.getResources().getDisplayMetrics().density + 0.5f);
    }
}
