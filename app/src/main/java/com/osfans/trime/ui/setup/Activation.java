// SPDX-License-Identifier: GPL-3.0-or-later
package com.osfans.trime.ui.setup;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Foreground-only, user-authorized IME setup after successful deployment. No folder access
 * or write access to secure settings. Recheck the real state after each system UI.
 */
public final class Activation {
    private static final String ENABLE = "ime.enableRequested";
    private static final String PICK = "ime.pickRequested";
    private static final long GRACE_MS = 1800;
    private final Activity host;
    private final InputMethodManager manager;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = this::check;
    private boolean resumed, enabledRequested, pickRequested;
    private long waitUntil;
    private Step shown;

    public enum Step { ENABLE, PICK, DONE, WAIT, HELP_ENABLE, HELP_PICK }

    public static Step next(boolean enabled, boolean selected, boolean askedEnable,
                            boolean askedPick, boolean settling) {
        if (selected) return Step.DONE;
        if (enabled) {
            if (!askedPick) return Step.PICK;
            return settling ? Step.WAIT : Step.HELP_PICK;
        }
        if (!askedEnable && !askedPick) return Step.ENABLE;
        return settling ? Step.WAIT : Step.HELP_ENABLE;
    }

    public static boolean configured(Context context) {
        if (!context.getSharedPreferences("integrated", 0).getBoolean("configured", false)) return false;
        // A retained app preference does not imply that Android kept the IME enabled.
        try {
            InputMethodManager imm = (InputMethodManager) context.getSystemService(Context.INPUT_METHOD_SERVICE);
            for (InputMethodInfo ime : imm.getEnabledInputMethodList())
                if (context.getPackageName().equals(ime.getPackageName())) return true;
        } catch (RuntimeException ignored) { }
        return false;
    }

    public Activation(Activity activity, Bundle saved) {
        host = activity;
        manager = (InputMethodManager) host.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (saved != null) {
            enabledRequested = saved.getBoolean(ENABLE);
            pickRequested = saved.getBoolean(PICK);
        }
    }

    public void save(Bundle out) {
        out.putBoolean(ENABLE, enabledRequested);
        out.putBoolean(PICK, pickRequested);
    }

    public void resume() {
        resumed = true;
        waitUntil = SystemClock.uptimeMillis() + GRACE_MS;
        wake();
    }

    public void pause() {
        resumed = false;
        handler.removeCallbacks(tick);
    }

    public void wake() {
        if (!resumed) return;
        handler.removeCallbacks(tick);
        handler.post(tick);
    }

    private boolean selected() {
        if (Build.VERSION.SDK_INT >= 34) {
            try {
                InputMethodInfo current = manager.getCurrentInputMethodInfo();
                if (current != null) return host.getPackageName().equals(current.getPackageName());
            } catch (RuntimeException ignored) { /* Try the published default below. */ }
        }
        try {
            String id = Settings.Secure.getString(host.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
            ComponentName name = id == null ? null : ComponentName.unflattenFromString(id);
            return name != null && host.getPackageName().equals(name.getPackageName());
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private boolean enabled() {
        try {
            for (InputMethodInfo ime : manager.getEnabledInputMethodList()) {
                if (host.getPackageName().equals(ime.getPackageName())) return true;
            }
        } catch (RuntimeException ignored) { /* Allow a manual retry. */ }
        return false;
    }

    private void check() {
        if (!resumed || host.isFinishing() || host.isDestroyed()) return;
        boolean isSelected = selected();
        if (!isSelected && !host.hasWindowFocus()) {
            // The system picker can remain on top without pausing this activity.
            if (pickRequested && SystemClock.uptimeMillis() < waitUntil) later();
            return;
        }
        Step step = next(enabled(), isSelected, enabledRequested, pickRequested,
            SystemClock.uptimeMillis() < waitUntil);
        switch (step) {
            case DONE:
                host.getSharedPreferences("integrated", 0).edit().putBoolean("configured", true).apply();
                host.finish();
                return;
            case ENABLE:
                enabledRequested = true;
                try {
                    host.startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS));
                    // No automatic relaunch on cancel. Some OEMs silently ignore this intent.
                    waitUntil = SystemClock.uptimeMillis() + GRACE_MS;
                    later();
                } catch (RuntimeException notAvailable) {
                    help(Step.HELP_ENABLE);
                }
                return;
            case PICK:
                pickRequested = true;
                waitUntil = SystemClock.uptimeMillis() + GRACE_MS;
                try {
                    manager.showInputMethodPicker();
                    later();
                } catch (RuntimeException notAvailable) {
                    help(Step.HELP_PICK);
                }
                return;
            case WAIT:
                later();
                return;
            default:
                help(step);
        }
    }

    private void later() {
        handler.removeCallbacks(tick);
        handler.postDelayed(tick, 250);
    }

    // Only shown if the system screen was unavailable or the user came back unfinished.
    private void help(Step step) {
        if (shown == step) return;
        shown = step;
        boolean enable = step == Step.HELP_ENABLE;
        int pad = (int) (24 * host.getResources().getDisplayMetrics().density);
        ScrollView page = new ScrollView(host);
        page.setFillViewport(true);
        page.setBackgroundColor(Color.WHITE);
        LinearLayout content = new LinearLayout(host);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER);
        content.setPadding(pad, 2 * pad, pad, 2 * pad);
        TextView text = new TextView(host);
        text.setTextColor(Color.rgb(18, 36, 78));
        text.setTextSize(18);
        text.setText(enable ?
            "请在系统的输入法管理里启用「球球同文1.0.7」，再返回这里选择输入法。" :
            "请在系统输入法列表中选择「球球同文1.0.7」。也可以在系统设置里将它设为默认输入法。");
        text.setPadding(0, 0, 0, pad);
        content.addView(text);
        Button retry = new Button(host);
        retry.setText(enable ? "打开输入法管理" : "选择输入法");
        retry.setOnClickListener(v -> {
            enabledRequested = false;
            pickRequested = false;
            wake();
        });
        content.addView(retry);
        Button leave = new Button(host);
        leave.setText("稍后再说");
        leave.setOnClickListener(v -> host.finish());
        content.addView(leave);
        page.addView(content);
        host.setContentView(page);
    }
}
