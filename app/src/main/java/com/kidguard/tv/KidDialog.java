package com.kidguard.tv;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.InputFilter;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Dark rounded dialogs matching the rest of the app. The stock AlertDialog under the old
 * Theme.Black theme came out as a black box with grey square buttons, which did not fit the
 * card layout on either a TV or a phone.
 *
 * Controls stay plain focusable/clickable (no focusableInTouchMode), so one tap works on a
 * touchscreen and a D-pad plus OK works on a remote.
 */
final class KidDialog {

    interface ItemListener {
        void onItem(int which);
    }

    interface TextListener {
        void onText(String text);
    }

    static final int COLOR_CARD = Color.parseColor("#1A1A1F");
    static final int COLOR_ROW = Color.parseColor("#26262D");
    static final int COLOR_FOCUS = Color.parseColor("#2E3A55");
    static final int COLOR_TEXT = Color.parseColor("#F2F2F5");
    static final int COLOR_DIM = Color.parseColor("#9A9AA5");
    static final int COLOR_ON = Color.parseColor("#4C8DFF");

    private KidDialog() {
    }

    private static int dp(Context ctx, int value) {
        return (int) (value * ctx.getResources().getDisplayMetrics().density + 0.5f);
    }

    private static GradientDrawable rounded(Context ctx, int color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(ctx, radiusDp));
        return d;
    }

    private static LinearLayout card(Context ctx, String title, String message) {
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(ctx, 22), dp(ctx, 20), dp(ctx, 22), dp(ctx, 16));
        root.setBackground(rounded(ctx, COLOR_CARD, 18));
        root.setClickable(true);

        if (title != null) {
            TextView t = new TextView(ctx);
            t.setText(title);
            t.setTextColor(COLOR_TEXT);
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
            t.setLineSpacing(dp(ctx, 2), 1f);
            root.addView(t);
        }
        if (message != null) {
            TextView m = new TextView(ctx);
            m.setText(message);
            m.setTextColor(COLOR_DIM);
            m.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            m.setLineSpacing(dp(ctx, 3), 1f);
            m.setPadding(0, dp(ctx, 8), 0, 0);
            root.addView(m);
        }
        return root;
    }

    private static TextView makeButton(Context ctx, String label, int color) {
        TextView b = new TextView(ctx);
        b.setText(label);
        b.setTextColor(color);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setPadding(dp(ctx, 16), dp(ctx, 9), dp(ctx, 16), dp(ctx, 9));
        b.setGravity(Gravity.CENTER);
        b.setFocusable(true);
        b.setBackground(rounded(ctx, COLOR_ROW, 10));
        b.setOnFocusChangeListener((v, hasFocus) ->
                v.setBackground(rounded(ctx, hasFocus ? COLOR_FOCUS : COLOR_ROW, 10)));
        return b;
    }

    private static LinearLayout buttonBar(Context ctx) {
        LinearLayout bar = new LinearLayout(ctx);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        bar.setPadding(0, dp(ctx, 14), 0, 0);
        return bar;
    }

    private static TextView addButton(LinearLayout bar, TextView b, Runnable action,
                                      final Dialog[] holder) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(bar.getContext(), 8), 0, 0, 0);
        bar.addView(b, lp);
        b.setOnClickListener(v -> {
            if (holder[0] != null) holder[0].dismiss();
            if (action != null) action.run();
        });
        return b;
    }

    private static Dialog present(Activity activity, View content) {
        Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        FrameLayout wrap = new FrameLayout(activity);
        wrap.setPadding(dp(activity, 20), dp(activity, 20), dp(activity, 20), dp(activity, 20));
        wrap.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        dialog.setContentView(wrap);
        dialog.setCanceledOnTouchOutside(true);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams lp = w.getAttributes();
            int screen = activity.getResources().getDisplayMetrics().widthPixels;
            lp.width = Math.min((int) (screen * 0.9f), dp(activity, 460));
            lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
            lp.dimAmount = 0.72f;
            w.setAttributes(lp);
        }
        return dialog;
    }

    private static Dialog buildAlert(Activity a, String title, String message, String positive,
                                     Runnable onPositive, boolean withCancel) {
        LinearLayout root = card(a, title, message);
        LinearLayout bar = buttonBar(a);
        final Dialog[] box = new Dialog[1];
        TextView ok;
        if (withCancel) {
            addButton(bar, makeButton(a, a.getString(R.string.cancel), COLOR_DIM), null, box);
        }
        ok = addButton(bar, makeButton(a, positive, COLOR_ON), onPositive, box);
        root.addView(bar);
        box[0] = present(a, root);
        box[0].show();
        ok.requestFocus();
        return box[0];
    }

    /** One message, one confirmation button. */
    static Dialog alert(Activity a, String title, String message, String positive,
                        Runnable onPositive) {
        return buildAlert(a, title, message, positive, onPositive, false);
    }

    /** Message with cancel and confirm buttons. */
    static Dialog confirm(Activity a, String title, String message, String positive,
                          Runnable onPositive) {
        return buildAlert(a, title, message, positive, onPositive, true);
    }

    /** Scrollable single-choice list, optionally with a neutral action (e.g. "reset today"). */
    static Dialog choose(Activity a, String title, String[] items, ItemListener onItem,
                         String neutralLabel, Runnable onNeutral) {
        LinearLayout root = card(a, title, null);
        final Dialog[] box = new Dialog[1];

        ScrollView scroll = new ScrollView(a) {
            @Override
            protected void onMeasure(int widthSpec, int heightSpec) {
                int cap = (int) (getResources().getDisplayMetrics().heightPixels * 0.52f);
                super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST));
            }
        };
        LinearLayout list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        TextView first = null;
        for (int i = 0; i < items.length; i++) {
            final int which = i;
            TextView row = new TextView(a);
            row.setText(items[i]);
            row.setTextColor(COLOR_TEXT);
            row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            row.setPadding(dp(a, 16), dp(a, 13), dp(a, 16), dp(a, 13));
            row.setFocusable(true);
            row.setBackground(rounded(a, COLOR_ROW, 10));
            row.setOnFocusChangeListener((v, hasFocus) ->
                    v.setBackground(rounded(a, hasFocus ? COLOR_FOCUS : COLOR_ROW, 10)));
            row.setOnClickListener(v -> {
                if (box[0] != null) box[0].dismiss();
                if (onItem != null) onItem.onItem(which);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, dp(a, 8), 0, 0);
            list.addView(row, lp);
            if (first == null) first = row;
        }
        scroll.addView(list);
        scroll.setVerticalScrollBarEnabled(false);

        LinearLayout bar = buttonBar(a);
        if (neutralLabel != null) {
            addButton(bar, makeButton(a, neutralLabel, COLOR_ON), onNeutral, box);
        }
        addButton(bar, makeButton(a, a.getString(R.string.cancel), COLOR_DIM), null, box);
        root.addView(scroll);
        root.addView(bar);

        box[0] = present(a, root);
        box[0].show();
        if (first != null) first.requestFocus();
        return box[0];
    }

    /** Single numeric input (4-digit PIN, masked) in the same dark style. */
    static Dialog inputPin(Activity a, String title, String hint, final TextListener onOk) {
        return inputNumber(a, title, hint, 4,
                InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD, onOk);
    }

    /** Plain numeric input (e.g. custom daily minutes). */
    static Dialog inputNumber(Activity a, String title, String hint, int maxDigits,
                              final TextListener onOk) {
        return inputNumber(a, title, hint, maxDigits, InputType.TYPE_CLASS_NUMBER, onOk);
    }

    private static Dialog inputNumber(Activity a, String title, String hint, int maxDigits,
                                      int inputType, final TextListener onOk) {
        LinearLayout root = card(a, title, null);
        final Dialog[] box = new Dialog[1];

        final EditText input = new EditText(a);
        input.setInputType(inputType);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(maxDigits)});
        input.setSingleLine(true);
        input.setImeOptions(EditorInfo.IME_ACTION_DONE);
        input.setHint(hint);
        input.setHintTextColor(COLOR_DIM);
        input.setTextColor(COLOR_TEXT);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        input.setPadding(dp(a, 16), dp(a, 13), dp(a, 16), dp(a, 13));
        input.setBackground(rounded(a, COLOR_ROW, 10));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.setMargins(0, dp(a, 14), 0, 0);
        root.addView(input, ilp);

        final Runnable submit = () -> {
            String value = input.getText().toString().trim();
            if (box[0] != null) box[0].dismiss();
            if (onOk != null) onOk.onText(value);
        };
        input.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE
                    || (event != null && event.getKeyCode() == 66 && event.getAction() == 0)) {
                submit.run();
                return true;
            }
            return false;
        });

        LinearLayout bar = buttonBar(a);
        addButton(bar, makeButton(a, a.getString(R.string.cancel), COLOR_DIM), null, box);
        addButton(bar, makeButton(a, a.getString(R.string.save), COLOR_ON), submit, box);
        root.addView(bar);

        box[0] = present(a, root);
        Window w = box[0].getWindow();
        if (w != null) {
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        }
        box[0].show();
        input.requestFocus();
        return box[0];
    }
}
