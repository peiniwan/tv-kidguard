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

    private static final int[] LIMIT_CHOICES = {0, 1, 15, 30, 45, 60, 90, 120};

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
                ? "请输入 4 位家长密码（出厂默认 1234）"
                : "请输入 4 位家长密码";
    }

    private View buildUi() {
        ScrollView scroll = new ScrollView(this);
        scrollView = scroll;
        scroll.setBackgroundColor(COLOR_BG);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(40), dp(24), dp(40), dp(32));
        scroll.addView(root);

        TextView title = new TextView(this);
        title.setText("家长控制");
        title.setTextColor(COLOR_TEXT);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        title.setPadding(0, 0, 0, dp(4));
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("为每个应用设置每天能看多久，到点就锁住\n遥控器 / 手指都能操作");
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
            toast("守护服务已重新启动");
            refresh();
        });

        permissionRow = addRow(root, "");
        permissionRow.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
            } catch (RuntimeException e) {
                // Some TV firmwares remove this Settings entry. The adb grant always works.
                KidDialog.alert(this, "找不到「使用情况访问」",
                        "用电脑通过 adb 运行一次：\n\nadb shell appops set "
                                + getPackageName() + " GET_USAGE_STATS allow\n\n"
                                + "或在系统设置里依次打开：\n设置 → 应用 → 特殊应用权限 → 使用情况访问 → 本应用。\n"
                                + "仓库里的 tools/kidguard_adb.py 也会自动授权。",
                        "知道了", null);
            }
        });

        overlayRow = addRow(root, "");
        overlayRow.setOnClickListener(v -> openOverlaySettings());

        backgroundRow = addRow(root, "");
        backgroundRow.setOnClickListener(v -> openAppDetails());

        totalRow = addRow(root, "");
        totalRow.setOnClickListener(v -> KidDialog.confirm(this,
                "今天已看 " + KidGuard.formatDuration(KidGuard.totalUsedSeconds(this)),
                "把所有应用今天的已用时长清零？\n各应用的每天限额保持不变。", "清零", () -> {
                    KidGuard.resetAllToday(this);
                    refresh();
                    toast("今天的用量已清零");
                }));

        pinRow = addRow(root, "修改家长密码（当前 4 位）");
        pinRow.setOnClickListener(v -> changePin());

        TextView head = new TextView(this);
        head.setText("每个应用能看多久");
        head.setTextColor(COLOR_TEXT);
        head.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        head.setPadding(0, dp(22), 0, dp(10));
        root.addView(head);

        TextView note = new TextView(this);
        note.setText("桌面（启动器）不列入，避免把整台设备锁住。0 = 不限时长。");
        note.setTextColor(COLOR_DIM);
        note.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        note.setPadding(0, 0, 0, dp(10));
        root.addView(note);

        searchBox = new EditText(this);
        searchBox.setHint("搜索应用：名称或包名");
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

        TextView title = new TextView(this);
        title.setText("家长设置");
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
                gateHint.setText("密码不对，再试一次");
                gateHint.setTextColor(COLOR_BAD);
            }
        });
        box.addView(gatePad.view());
        gatePad.focus();
        return box;
    }

    private void refresh() {
        boolean on = KidGuard.enabled(this);
        switchRow.setText((on ? "● 已开启" : "○ 已关闭") + "    家长控制\n"
                + (on ? "设了时长的应用到点会锁住" : "不限制任何应用，用量也不计入"));
        switchRow.setTextColor(on ? COLOR_ON : COLOR_DIM);

        boolean alive = KidGuardService.isRunning();
        serviceRow.setText((alive ? "● 守护服务运行中" : "○ 守护服务未运行") + "\n点这里重新启动（开机自启已配置）");
        serviceRow.setTextColor(alive ? COLOR_ON : COLOR_BAD);

        boolean granted = KidGuardService.hasUsageAccess(this);
        permissionRow.setText((granted ? "● 使用情况访问已授权" : "○ 未授权：无法计时，也不会拦截")
                + "\n点这里打开系统设置；没有入口时用电脑跑 adb 授权");
        permissionRow.setTextColor(granted ? COLOR_ON : COLOR_BAD);

        // Android 10+ blocks background activity starts; holding the overlay permission lifts that.
        // Below 10 the permission is irrelevant, so the row is hidden.
        if (Build.VERSION.SDK_INT >= 29) {
            overlayRow.setVisibility(View.VISIBLE);
            boolean overlay = Settings.canDrawOverlays(this);
            overlayRow.setText((overlay ? "● 悬浮窗权限已授权" : "○ 悬浮窗权限未授权：到点可能弹不出拦截页")
                    + "\n点这里开启「显示在其他应用上层」（Android 10+ 需要）");
            overlayRow.setTextColor(overlay ? COLOR_ON : COLOR_BAD);
        } else {
            overlayRow.setVisibility(View.GONE);
        }

        backgroundRow.setText("系统自启动 / 省电设置\n点这里打开应用详情，允许自启动、电池不限制（部分机型需要）");

        totalRow.setText("今天总共看了 " + KidGuard.formatDuration(KidGuard.totalUsedSeconds(this))
                + "\n清零今天所有已用时长（各应用限额不变）");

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
            empty.setText(query.isEmpty() ? "没有可设置的应用" : "没有匹配「" + raw + "」的应用");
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
        if (limit > 0) {
            long left = KidGuard.remainingSeconds(this, pkg);
            status = "已用 " + KidGuard.formatDuration(used) + " / " + limit + " 分钟"
                    + (left == 0 ? "   已锁" : "");
        } else {
            status = "已用 " + KidGuard.formatDuration(used) + "    不限";
        }
        TextView row = addRow(appList, label + "\n" + status);
        row.setTag(pkg);
        row.setTextColor(limit > 0 ? COLOR_TEXT : COLOR_DIM);
        row.setOnClickListener(v -> pickLimit(pkg, label));
        return row;
    }

    private void pickLimit(String pkg, String label) {
        int current = KidGuard.limitMinutes(this, pkg);
        String[] items = new String[LIMIT_CHOICES.length];
        for (int i = 0; i < LIMIT_CHOICES.length; i++) {
            items[i] = (LIMIT_CHOICES[i] == 0 ? "不限时长" : LIMIT_CHOICES[i] + " 分钟 / 天")
                    + (LIMIT_CHOICES[i] == current ? "  （当前）" : "");
        }
        KidDialog.choose(this, label, items, which -> {
            KidGuard.setLimitMinutes(this, pkg, LIMIT_CHOICES[which]);
            if (LIMIT_CHOICES[which] > 0 && !KidGuard.enabled(this)) {
                KidGuard.setEnabled(this, true);
            }
            KidGuardService.start(this);
            pendingFocusPkg = pkg;
            refresh();
        }, "清零已用", () -> {
            KidGuard.resetToday(this, pkg);
            pendingFocusPkg = pkg;
            refresh();
            toast(label + " 今天的已用时长已清零（限额不变）");
        });
    }

    private void changePin() {
        KidDialog.inputPin(this, "修改家长密码", "输入新的 4 位数字", value -> {
            if (!value.matches("\\d{4}")) {
                toast("必须是 4 位数字");
                return;
            }
            KidGuard.setPin(this, value);
            toast("密码已更新");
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
            toast("请到系统设置 → 应用里找到本应用");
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
