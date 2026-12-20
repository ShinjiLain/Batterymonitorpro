package com.bh.monitor;

import android.content.Context;
import android.content.SharedPreferences;

/** Shared Pulse appearance settings. Values are written by the control panel and HUD. */
final class PulseHudOptions {
    static final String PREFS = "pulse_hud_options";
    private final SharedPreferences preferences;

    PulseHudOptions(Context context) {
        preferences = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    String get(String key, String fallback) {
        return preferences.getString(key, fallback);
    }

    boolean is(String key, String value) {
        return value.equals(get(key, ""));
    }

    boolean enabled(String key) {
        return !"off".equals(get(key, "on"));
    }

    int number(String key, int fallback) {
        try {
            return Integer.parseInt(get(key, Integer.toString(fallback)));
        } catch (NumberFormatException error) {
            return fallback;
        }
    }

    int accent(int fallback) {
        String color = get("accent", "auto");
        if ("cyan".equals(color)) return 0xff52dfd0;
        if ("amber".equals(color)) return 0xffffbe65;
        if ("violet".equals(color)) return 0xffb4a0ff;
        if ("blue".equals(color)) return 0xff86aaff;
        return fallback;
    }

    void set(String key, String value) {
        preferences.edit().putString(key, value).apply();
    }
}
