package com.bh.monitor;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

public class HudService extends Service {
    private static final String CHANNEL_ID = "bh_hud_channel";
    private static final int NOTIF_ID = 101;
    private static volatile boolean running = false;
    private static volatile String line1 = "BAT  --.-V  --mA  --W";
    private static volatile String line2 = "--.-°C  R:--mΩ  --%";
    private static volatile int accentColor = 0xFF22D3EE;

    private WindowManager wm;
    private LinearLayout root;
    private TextView tv1;
    private TextView tv2;
    private GradientDrawable bg;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable uiTick = new Runnable() {
        @Override
        public void run() {
            if (!running) {
                return;
            }
            if (tv1 != null) tv1.setText(line1);
            if (tv2 != null) tv2.setText(line2);
            if (bg != null) bg.setStroke(dp(1), accentColor);
            handler.postDelayed(this, 350L);
        }
    };

    public static boolean isRunning() {
        return running;
    }

    public static void updateTelemetry(String l1, String l2, int accent) {
        line1 = l1;
        line2 = l2;
        accentColor = accent;
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    @Override
    public void onCreate() {
        super.onCreate();
        if (!Settings.canDrawOverlays(this)) {
            stopSelf();
            return;
        }
        createNotificationChannel();
        Intent launch = new Intent(this, MainActivity.class);
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, launch,
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification notif = new Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("Battery Monitor Pro HUD")
            .setContentText("Mini-HUD aktif di atas layar")
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentIntent(pi)
            .setOngoing(true)
            .build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIF_ID, notif);
        }

        wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        if (wm == null) {
            stopSelf();
            return;
        }

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setGravity(Gravity.CENTER_VERTICAL);
        root.setPadding(dp(10), dp(6), dp(8), dp(6));

        bg = new GradientDrawable();
        bg.setColor(0xDD070C14);
        bg.setCornerRadius(dp(10));
        bg.setStroke(dp(1), accentColor);
        root.setBackground(bg);

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);

        tv1 = new TextView(this);
        tv1.setTextColor(Color.WHITE);
        tv1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        tv1.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        tv1.setText(line1);

        tv2 = new TextView(this);
        tv2.setTextColor(0xFF94A3B8);
        tv2.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        tv2.setTypeface(Typeface.MONOSPACE, Typeface.NORMAL);
        tv2.setText(line2);

        textCol.addView(tv1);
        textCol.addView(tv2);

        TextView closeBtn = new TextView(this);
        closeBtn.setText("  ×");
        closeBtn.setTextColor(0xFFEF4444);
        closeBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        closeBtn.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        closeBtn.setPadding(dp(6), dp(2), dp(2), dp(2));
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                stopSelf();
            }
        });

        root.addView(textCol);
        root.addView(closeBtn);

        final WindowManager.LayoutParams params = new WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        );
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = dp(12);
        params.y = dp(90);

        root.setOnTouchListener(new View.OnTouchListener() {
            private int startX, startY;
            private float touchX, touchY;
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = params.x;
                        startY = params.y;
                        touchX = event.getRawX();
                        touchY = event.getRawY();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        params.x = startX + (int) (event.getRawX() - touchX);
                        params.y = startY + (int) (event.getRawY() - touchY);
                        try {
                            if (wm != null && root != null) {
                                wm.updateViewLayout(root, params);
                            }
                        } catch (Exception ignored) {
                        }
                        return true;
                    default:
                        return false;
                }
            }
        });

        try {
            wm.addView(root, params);
            running = true;
            handler.post(uiTick);
        } catch (Exception e) {
            running = false;
            stopSelf();
        }
    }

    private void createNotificationChannel() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "Floating Mini-HUD", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
    }

    @Override
    public void onDestroy() {
        running = false;
        handler.removeCallbacks(uiTick);
        if (wm != null && root != null) {
            try {
                wm.removeView(root);
            } catch (Exception ignored) {
            }
        }
        root = null;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
