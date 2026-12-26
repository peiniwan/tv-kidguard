package com.kidguard.tv;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Parent screen: the switch, the PIN, today's total, the guard's health, and one row per app with its
 * daily allowance. Built in code rather than a layout so it stays readable on a 720p set with only a
 * remote, and so it needs no AndroidX dependency.
 *
 * The screen shows whether the foreground service and the usage-stats grant are actually in place,
 * and (on Android 10+) whether the overlay permission needed to pop the block screen is granted.
 * Works with a remote on TV and with touch on a phone.
 */
public final class KidGuardSettingsActivity extends Activity {

    private static final int[] LIMIT_CHOICES = {0, 1, 15, 20, 30, 45, 60, 90, 120};
    /** Upper bound for a custom daily limit: one full day. */
    private static final int MAX_CUSTOM_MINUTES = 1440;

    private LinearLayout appList;
    private TextView switchRow;
    private TextView totalRow;
    private TextView serviceRow;
    private TextView permissionRow;
    private TextView overlayRow;
    private TextView backgroundRow;
    private View settingsView;
    private View gateView;
    private PinPad gatePad;
    private TextView gateHint;
    private EditText searchBox;
    private ScrollView scrollView;
    private TextView pinRow;
    /** App whose row should get focus after the dialog closes and the list is rebuilt (TV D-pad). */
    private String pendingFocusPkg;

    private static final int COLOR_BG = Color.parseColor("#0B0B0D");
    private static final int COLOR_ROW = Color.parseColor("#1A1A1F");
    private static final int COLOR_TEXT = Color.parseColor("#F2F2F5");
    private static final int COLOR_DIM = Color.parseColor("#9A9AA5");
    private static final int COLOR_ON = Color.parseColor("#4C8DFF");
    private static final int COLOR_BAD = Color.parseColor("#FF6B6B");
    private static final int COLOR_FOCUS = Color.parseColor("#2A2A33");

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        KidGuardService.start(this);
        // Android 13+: the ongoing status notification is optional, the guard runs either way.
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        }
        FrameLayout shell = new FrameLayout(this);
        settingsView = buildUi();
        settingsView.setVisibility(View.GONE);
        gateView = buildGate();
        shell.addView(settingsView);
        shell.addView(gateView);
        setContentView(shell);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Re-arm the PIN gate whenever the screen leaves the foreground (HOME, recents, screen
        // off). Without this, a child opening the app again from the launcher landed straight
        // back in the still-alive singleTask activity's unlocked settings screen.
        if (gateView == null || gatePad == null) return;
        settingsView.setVisibility(View.GONE);
        gateView.setVisibility(View.VISIBLE);
        gateHint.setText(gateHintText());
        gateHint.setTextColor(COLOR_DIM);
        gatePad.reset();
        gatePad.focus();
        if (searchBox != null && searchBox.getText().length() > 0) {
            searchBox.setText("");
        }
        if (scrollView != null) {
            scrollView.scrollTo(0, 0);
        }
    }

    /**
     * D-pad exits the search field before the EditText sees the key: an EditText keeps DPAD_UP/DOWN
     * for its cursor, so on a TV remote focus got stuck in the search box. Handling it at the
     * window callback is reliable even when the view-level key listener is skipped.
     */
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN && searchBox != null && searchBox.hasFocus()
                && gateView != null && gateView.getVisibility() != View.VISIBLE) {
            int kc = event.getKeyCode();
            if (kc == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (appList != null && appList.getChildCount() > 0) {
                    appList.getChildAt(0).requestFocus();
                    return true;
                }
            } else if (kc == KeyEvent.KEYCODE_DPAD_UP) {
                if (pinRow != null) {
                    pinRow.requestFocus();
                    return true;
                }
            }
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        // A remote with number keys can enter the PIN straight on the gate too.
        if (gateView != null && gateView.getVisibility() == View.VISIBLE && gatePad != null
                && keyCode >= KeyEvent.KEYCODE_0 && keyCode <= KeyEvent.KEYCODE_9) {
            gatePad.type(String.valueOf((char) ('0' + (keyCode - KeyEvent.KEYCODE_0))));
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private String gateHintText() {
        return KidGuard.DEFAULT_PIN.equals(KidGuard.pin(this))
                ? getString(R.string.gate_hint_default)
                : getString(R.string.gate_hint_custom);
    }

    private View buildUi() {
        ScrollView scroll = new ScrollView(this);
        scrollView = scroll;
        scroll.setBackgroundColor(COLOR_BG);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        InsetsHelper.applyWithPadding(root, dp(40), dp(24), dp(40), dp(32));
        scroll.addView(root);

        TextView title = new TextView(this);
        title.setText(R.string.settings_title);
        title.setTextColor(COLOR_TEXT);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        title.setPadding(0, 0, 0, dp(4));
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText(R.string.settings_subtitle);
        sub.setTextColor(COLOR_DIM);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        sub.setPadding(0, 0, 0, dp(18));
        root.addView(sub);

        switchRow = addRow(root, "");
        switchRow.setOnClickListener(v -> {
            KidGuard.setEnabled(this, !KidGuard.enabled(this));
            KidGuardService.start(this);
            refresh();
        });

        serviceRow = addRow(root, "");
        serviceRow.setOnClickListener(v -> {
            KidGuardService.start(this);
            KidGuardService.scheduleWatchdog(this);
            toast(getString(R.string.toast_service_restarted));
            refresh();
        });

        permissionRow = addRow(root, "");
        permissionRow.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
            } catch (RuntimeException e) {
                // Some TV firmwares remove this Settings entry. The adb grant always works.
                KidDialog.alert(this, getString(R.string.usage_dialog_title),
                        getString(R.string.usage_dialog_body, getPackageName()),
                        getString(R.string.got_it), null);
            }
        });

        overlayRow = addRow(root, "");
        overlayRow.setOnClickListener(v -> openOverlaySettings());

        backgroundRow = addRow(root, "");
        backgroundRow.setOnClickListener(v -> openAppDetails());

        totalRow = addRow(root, "");
        totalRow.setOnClickListener(v -> KidDialog.confirm(this,
                getString(R.string.total_confirm_title,
                        KidGuard.formatDuration(this, KidGuard.totalUsedSeconds(this))),
                getString(R.string.total_confirm_msg), getString(R.string.clear), () -> {
                    KidGuard.resetAllToday(this);
                    refresh();
                    toast(getString(R.string.toast_total_cleared));
                }));

        pinRow = addRow(root, getString(R.string.pin_row));
        pinRow.setOnClickListener(v -> changePin());

        TextView head = new TextView(this);
        head.setText(R.string.section_head);
        head.setTextColor(COLOR_TEXT);
        head.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        head.setPadding(0, dp(22), 0, dp(10));
        root.addView(head);

        TextView note = new TextView(this);
        note.setText(R.string.list_note);
        note.setTextColor(COLOR_DIM);
        note.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        note.setPadding(0, 0, 0, dp(10));
        root.addView(note);

        searchBox = new EditText(this);
        searchBox.setHint(R.string.search_hint);
        searchBox.setHintTextColor(COLOR_DIM);
        searchBox.setTextColor(COLOR_TEXT);
        searchBox.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        searchBox.setSingleLine(true);
        searchBox.setInputType(InputType.TYPE_CLASS_TEXT);
        searchBox.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchBox.setPadding(dp(16), dp(12), dp(16), dp(12));
        GradientDrawable searchBg = new GradientDrawable();
        searchBg.setColor(COLOR_ROW);
        searchBg.setCornerRadius(dp(12));
        searchBox.setBackground(searchBg);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.setMargins(0, 0, 0, dp(10));
        root.addView(searchBox, slp);
        searchBox.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                refreshApps();
            }
        });

        appList = new LinearLayout(this);
        appList.setOrientation(LinearLayout.VERTICAL);
        root.addView(appList);
        return scroll;
    }

    /** The PIN gate in front of the settings: a child who opens this screen still cannot change anything. */
    private View buildGate() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackgroundColor(COLOR_BG);
        InsetsHelper.applyWithPadding(box, 0, 0, 0, 0);

        TextView title = new TextView(this);
        title.setText(R.string.gate_title);
        title.setTextColor(COLOR_TEXT);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
        title.setGravity(Gravity.CENTER);
        box.addView(title);

        gateHint = new TextView(this);
        gateHint.setText(gateHintText());
        gateHint.setTextColor(COLOR_DIM);
        gateHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        gateHint.setGravity(Gravity.CENTER);
        gateHint.setPadding(0, dp(8), 0, dp(18));
        box.addView(gateHint);

        gatePad = PinPad.create(this, pin -> {
            if (KidGuard.pinMatches(this, pin)) {
                gateView.setVisibility(View.GONE);
                settingsView.setVisibility(View.VISIBLE);
                refresh();
            } else {
                gatePad.reset();
                gatePad.focus();
                gateHint.setText(R.string.gate_wrong);
                gateHint.setTextColor(COLOR_BAD);
            }
        });
        box.addView(gatePad.view());
        gatePad.focus();
        return box;
    }

    private void refresh() {
        boolean on = KidGuard.enabled(this);
        switchRow.setText(getString(R.string.switch_row,
                getString(on ? R.string.switch_on : R.string.switch_off),
                getString(R.string.switch_label),
                getString(on ? R.string.switch_desc_on : R.string.switch_desc_off)));
        switchRow.setTextColor(on ? COLOR_ON : COLOR_DIM);

        boolean alive = KidGuardService.isRunning();
        serviceRow.setText(getString(R.string.service_row,
                getString(alive ? R.string.service_running : R.string.service_stopped),
                getString(R.string.service_desc)));
        serviceRow.setTextColor(alive ? COLOR_ON : COLOR_BAD);

        boolean granted = KidGuardService.hasUsageAccess(this);
        permissionRow.setText(getString(R.string.service_row,
                getString(granted ? R.string.usage_granted : R.string.usage_denied),
                getString(R.string.usage_desc)));
        permissionRow.setTextColor(granted ? COLOR_ON : COLOR_BAD);

        // Android 10+ blocks background activity starts; holding the overlay permission lifts that.
        // Below 10 the permission is irrelevant, so the row is hidden.
        if (Build.VERSION.SDK_INT >= 29) {
            overlayRow.setVisibility(View.VISIBLE);
            boolean overlay = Settings.canDrawOverlays(this);
            overlayRow.setText(getString(R.string.service_row,
                    getString(overlay ? R.string.overlay_granted : R.string.overlay_denied),
                    getString(R.string.overlay_desc)));
            overlayRow.setTextColor(overlay ? COLOR_ON : COLOR_BAD);
        } else {
            overlayRow.setVisibility(View.GONE);
        }

        backgroundRow.setText(R.string.background_row);

        totalRow.setText(getString(R.string.total_row,
                KidGuard.formatDuration(this, KidGuard.totalUsedSeconds(this))));

        refreshApps();
    }

    /** Renders the app list filtered by the search box; called by refresh() and while typing. */
    private void refreshApps() {
        appList.removeAllViews();
        Set<String> skip = homePackages();
        String raw = searchBox == null ? "" : searchBox.getText().toString().trim();
        String query = raw.toLowerCase(Locale.ROOT);
        int shown = 0;
        for (ResolveInfo info : launchableApps(skip)) {
            String pkg = info.activityInfo.packageName;
            String label = String.valueOf(info.loadLabel(getPackageManager()));
            if (!query.isEmpty()
                    && !label.toLowerCase(Locale.ROOT).contains(query)
                    && !pkg.toLowerCase(Locale.ROOT).contains(query)) {
                continue;
            }
            // buildAppRow adds the row to appList itself.
            buildAppRow(pkg, label);
            shown++;
        }
        if (shown == 0) {
            TextView empty = new TextView(this);
            empty.setText(query.isEmpty()
                    ? getString(R.string.empty_no_apps)
                    : getString(R.string.empty_no_match, raw));
            empty.setTextColor(COLOR_DIM);
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            empty.setPadding(dp(4), dp(10), dp(4), dp(10));
            appList.addView(empty);
        }
        boolean forceFocus = pendingFocusPkg != null;
        View target = null;
        if (forceFocus) {
            for (int i = 0; i < appList.getChildCount(); i++) {
                View child = appList.getChildAt(i);
                if (pendingFocusPkg.equals(child.getTag())) {
                    target = child;
                    break;
                }
            }
            pendingFocusPkg = null;
        }
        if (target == null) target = appList.getChildAt(0);
        boolean typing = searchBox != null && searchBox.hasFocus();
        if (shown > 0 && target != null && (forceFocus || !typing)
                && (gateView == null || gateView.getVisibility() != View.VISIBLE)) {
            target.requestFocus();
        }
    }

    private View buildAppRow(String pkg, String label) {
        int limit = KidGuard.limitMinutes(this, pkg);
        long used = KidGuard.usedSeconds(this, pkg);
        String status;
        String usedText = KidGuard.formatDuration(this, used);
        if (limit > 0) {
            long left = KidGuard.remainingSeconds(this, pkg);
            status = getString(R.string.status_used_over, usedText, limit)
                    + (left == 0 ? getString(R.string.status_locked_suffix) : "");
        } else {
            status = getString(R.string.status_used_unlimited, usedText);
        }
        TextView row = addRow(appList, label + "\n" + status);
        row.setTag(pkg);
        row.setTextColor(limit > 0 ? COLOR_TEXT : COLOR_DIM);
        row.setOnClickListener(v -> pickLimit(pkg, label));
        return row;
    }

    private void pickLimit(String pkg, String label) {
        int current = KidGuard.limitMinutes(this, pkg);
        final int presetCount = LIMIT_CHOICES.length;
        String[] items = new String[presetCount + 1];
        for (int i = 0; i < presetCount; i++) {
            items[i] = (LIMIT_CHOICES[i] == 0
                    ? getString(R.string.limit_unlimited)
                    : getString(R.string.limit_minutes_per_day, LIMIT_CHOICES[i]))
                    + (LIMIT_CHOICES[i] == current ? getString(R.string.limit_current_suffix) : "");
        }
        items[presetCount] = getString(R.string.limit_custom);
        KidDialog.choose(this, label, items, which -> {
            if (which == presetCount) {
                KidDialog.inputNumber(this, getString(R.string.limit_custom_title),
                        getString(R.string.limit_custom_hint, MAX_CUSTOM_MINUTES), 4, value -> {
                            int minutes;
                            try {
                                minutes = Integer.parseInt(value);
                            } catch (NumberFormatException e) {
                                minutes = -1;
                            }
                            if (minutes < 1 || minutes > MAX_CUSTOM_MINUTES) {
                                toast(getString(R.string.toast_limit_range, MAX_CUSTOM_MINUTES));
                                return;
                            }
                            applyLimit(pkg, minutes);
                        });
                return;
            }
            applyLimit(pkg, LIMIT_CHOICES[which]);
        }, getString(R.string.clear_used), () -> {
            KidGuard.resetToday(this, pkg);
            pendingFocusPkg = pkg;
            refresh();
            toast(getString(R.string.toast_used_cleared, label));
        });
    }

    /** Stores a daily limit (0 = unlimited), auto-enables the guard and keeps TV row focus. */
    private void applyLimit(String pkg, int minutes) {
        KidGuard.setLimitMinutes(this, pkg, minutes);
        if (minutes > 0 && !KidGuard.enabled(this)) {
            KidGuard.setEnabled(this, true);
        }
        KidGuardService.start(this);
        pendingFocusPkg = pkg;
        refresh();
    }

    private void changePin() {
        KidDialog.inputPin(this, getString(R.string.change_pin_title),
                getString(R.string.change_pin_hint), value -> {
            if (!value.matches("\\d{4}")) {
                toast(getString(R.string.toast_pin_4_digits));
                return;
            }
            KidGuard.setPin(this, value);
            toast(getString(R.string.toast_pin_updated));
        });
    }

    private void openOverlaySettings() {
        if (Build.VERSION.SDK_INT < 29) return;
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
        } catch (RuntimeException e) {
            // Some ROMs do not export that screen; the app details page is the next best thing.
            openAppDetails();
        }
    }

    private void openAppDetails() {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName())));
        } catch (RuntimeException e) {
            toast(getString(R.string.toast_find_app_settings));
        }
    }

    /** HOME screens are never limited: locking the desktop would lock the whole device. */
    private Set<String> homePackages() {
        Set<String> out = new HashSet<>();
        out.add(getPackageName());
        try {
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            for (ResolveInfo ri : getPackageManager().queryIntentActivities(home,
                    PackageManager.MATCH_ALL)) {
                if (ri.activityInfo != null) out.add(ri.activityInfo.packageName);
            }
        } catch (RuntimeException ignored) {
            // If the query fails only our own package is skipped; the list still works.
        }
        return out;
    }

    private List<ResolveInfo> launchableApps(Set<String> skip) {
        PackageManager pm = getPackageManager();
        Intent launch = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> all = pm.queryIntentActivities(launch, 0);
        List<ResolveInfo> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (ResolveInfo ri : all) {
            if (ri.activityInfo == null) continue;
            String pkg = ri.activityInfo.packageName;
            if (skip.contains(pkg) || !seen.add(pkg)) continue;
            out.add(ri);
        }
        Collections.sort(out, (a, b) -> {
            boolean la = KidGuard.isLimited(this, a.activityInfo.packageName);
            boolean lb = KidGuard.isLimited(this, b.activityInfo.packageName);
            if (la != lb) return la ? -1 : 1;
            return String.valueOf(a.loadLabel(pm)).compareToIgnoreCase(String.valueOf(b.loadLabel(pm)));
        });
        return out;
    }

    /** A focusable row that looks like a card and shows a two-line label. */
    private TextView addRow(ViewGroup parent, String text) {
        TextView row = new TextView(this);
        row.setText(text);
        row.setTextColor(COLOR_TEXT);
        row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(20), dp(14), dp(20), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, dp(8));
        row.setLayoutParams(lp);
        row.setFocusable(true);
        // Not focusableInTouchMode: otherwise the first tap on a phone only focuses the row and
        // does not click it (the same trap as in PinPad).
        row.setBackground(rowBackground(false));
        row.setOnFocusChangeListener((v, hasFocus) -> v.setBackground(rowBackground(hasFocus)));
        parent.addView(row);
        return row;
    }

    private GradientDrawable rowBackground(boolean focused) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(focused ? COLOR_FOCUS : COLOR_ROW);
        d.setCornerRadius(dp(12));
        return d;
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
