package com.bh.monitor;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Restores user-enabled battery alarms and refreshes widgets after reboot/update. */
public final class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            BatteryAlarmReceiver.ensureScheduled(context);
            BatteryWidgetProvider.updateAll(context);
        }
    }
}
