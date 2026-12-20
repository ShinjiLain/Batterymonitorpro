package com.bh.monitor;

import android.app.Activity;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ResultReceiver;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

/** Visible launcher that waits for Pulse to attach before returning to the previous app. */
public final class PulseHudPermissionActivity extends Activity {
    private final Handler main = new Handler(Looper.getMainLooper());
    private TextView status;
    private ProgressBar progress;
    private Button action;
    private boolean resumed, starting, failed, destroyed;
    private int attempt;

    private final Runnable timeout = new Runnable() {
        @Override public void run() {
            if (!starting || destroyed) return;
            attempt++;
            starting = false;
            if (PulseHudService.running) finish();
            else showFailure();
        }
    };

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        FrameLayout root = new FrameLayout(this);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(20), dp(18), dp(20), dp(14));
        GradientDrawable background = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xff1b3043, 0xff0b1520});
        background.setCornerRadius(dp(18));
        background.setStroke(dp(1), 0xff36546b);
        panel.setBackground(background);

        TextView title = new TextView(this);
        title.setText("Pulse Mini HUD");
        title.setTextSize(22);
        title.setTextColor(0xffeff7ff);
        panel.addView(title);
        status = new TextView(this);
        status.setTextSize(15);
        status.setTextColor(0xffb5cadb);
        status.setPadding(0, dp(8), 0, dp(8));
        panel.addView(status);
        progress = new ProgressBar(this);
        panel.addView(progress, new LinearLayout.LayoutParams(dp(24), dp(24)));
        action = new Button(this);
        panel.addView(action);
        Button cancel = new Button(this);
        cancel.setText("Batal");
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                cancelLaunch();
            }
        });
        panel.addView(cancel);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        params.leftMargin = dp(24);
        params.rightMargin = dp(24);
        root.addView(panel, params);
        setContentView(root);
        showLoading();
    }

    @Override public void onResume() {
        super.onResume();
        resumed = true;
        maybeStart();
    }

    @Override public void onPause() {
        resumed = false;
        super.onPause();
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) maybeStart();
    }

    private void maybeStart() {
        if (status == null || destroyed || isFinishing()) return;
        PulseLaunchGate.Action decision = PulseLaunchGate.decide(resumed, hasWindowFocus(),
                Settings.canDrawOverlays(this), PulseHudService.running, starting, failed);
        switch (decision) {
            case REQUEST_PERMISSION:
                showPermission();
                break;
            case ALREADY_RUNNING:
                finish();
                break;
            case SHOW_ERROR:
                showFailure();
                break;
            case START:
                startPulse();
                break;
            default:
                break;
        }
    }

    private void showLoading() {
        status.setText("Menyiapkan Pulse Mini HUD…");
        progress.setVisibility(View.VISIBLE);
        action.setVisibility(View.GONE);
    }

    private void showPermission() {
        status.setText("Izinkan Battery Monitor Pro tampil di atas aplikasi lain untuk menampilkan Pulse.");
        progress.setVisibility(View.GONE);
        action.setVisibility(View.VISIBLE);
        action.setText("Buka izin overlay");
        action.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                try {
                    startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:" + getPackageName())));
                } catch (RuntimeException error) {
                    status.setText("Pengaturan overlay tidak tersedia pada perangkat ini.");
                }
            }
        });
    }

    private void showFailure() {
        failed = true;
        status.setText("Pulse belum dapat ditampilkan. Periksa izin tampil di atas aplikasi lain, lalu coba lagi.");
        progress.setVisibility(View.GONE);
        action.setVisibility(View.VISIBLE);
        action.setText("Coba lagi");
        action.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                failed = false;
                maybeStart();
            }
        });
    }

    private void startPulse() {
        starting = true;
        showLoading();
        final int current = ++attempt;
        ResultReceiver result = new ResultReceiver(main) {
            @Override protected void onReceiveResult(int code, Bundle data) {
                if (destroyed || current != attempt || isFinishing()) return;
                main.removeCallbacks(timeout);
                starting = false;
                if (code == PulseHudService.RESULT_READY) {
                    finish();
                } else if (code == PulseHudService.RESULT_PERMISSION_REQUIRED) {
                    showPermission();
                } else {
                    showFailure();
                }
            }
        };
        Intent service = new Intent(this, PulseHudService.class)
                .putExtra(PulseHudService.EXTRA_START_RESULT, result);
        try {
            startForegroundService(service);
            main.postDelayed(timeout, 10000);
        } catch (RuntimeException error) {
            android.util.Log.w("PulseHud", "Could not start Pulse", error);
            starting = false;
            showFailure();
        }
    }

    private void cancelLaunch() {
        attempt++;
        main.removeCallbacks(timeout);
        if (starting) stopService(new Intent(this, PulseHudService.class));
        finish();
    }

    @Override public void onBackPressed() {
        cancelLaunch();
    }

    @Override protected void onDestroy() {
        destroyed = true;
        attempt++;
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
