package com.bh.monitor;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Visible permission/start fallback for the Quick Settings tile. */
public final class PulseHudPermissionActivity extends Activity {
    private TextView status;
    private Button grant;
    private boolean startFailed;
    private int dp(float n) {return Math.round(n*getResources().getDisplayMetrics().density);}
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_VERTICAL);root.setPadding(dp(24),dp(24),dp(24),dp(24));
        root.setBackgroundColor(0xff101c2a);
        TextView title=new TextView(this);title.setText("Pulse Mini HUD");title.setTextColor(0xffeff7ff);
        title.setTextSize(26);root.addView(title);
        status=new TextView(this);status.setTextColor(0xffb5cadb);status.setTextSize(15);
        status.setPadding(0,dp(12),0,dp(16));root.addView(status);
        grant=new Button(this);root.addView(grant);
        grant.setOnClickListener(new android.view.View.OnClickListener() {
            @Override public void onClick(android.view.View v) {
                if (Settings.canDrawOverlays(PulseHudPermissionActivity.this)) {startPulse();return;}
                try {startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:"+getPackageName())));}
                catch (RuntimeException error) {status.setText("Pengaturan overlay tidak tersedia pada perangkat ini.");}
            }
        });
        Button cancel=new Button(this);cancel.setText("Batal");
        cancel.setOnClickListener(new android.view.View.OnClickListener() {
            @Override public void onClick(android.view.View v) {finish();}
        });
        root.addView(cancel);
        setContentView(root);
    }
    @Override public void onResume() {
        super.onResume();
        if (Settings.canDrawOverlays(this) && !startFailed) {startPulse();return;}
        if (Settings.canDrawOverlays(this)) {
            status.setText("Layanan belum dapat dimulai. Coba mulai kembali.");grant.setText("Mulai ulang");
        } else {
            status.setText("Izinkan Battery Monitor Pro tampil di atas aplikasi lain untuk menampilkan Pulse Mini HUD.");
            grant.setText("Buka izin overlay");
        }
    }
    private void startPulse() {
        if (PulseHudService.running) {finish();return;}
        try {
            Intent i=new Intent(this,PulseHudService.class);
            if (Build.VERSION.SDK_INT>=26) startForegroundService(i);else startService(i);
            finish();
        } catch (RuntimeException error) {
            startFailed=true;status.setText("Layanan belum dapat dimulai. Coba mulai kembali.");grant.setText("Mulai ulang");
        }
    }
}
