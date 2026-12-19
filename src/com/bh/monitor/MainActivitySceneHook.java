package com.bh.monitor;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;

public final class MainActivitySceneHook {

    private static boolean touch500State = false;

    private MainActivitySceneHook() {
    }

    public static void attach(final Activity activity) {
        if (activity == null) return;
        View root = activity.findViewById(android.R.id.content);
        if (root instanceof ViewGroup) {
            wireButtonsRecursively(activity, (ViewGroup) root);
        }
    }

    private static void wireButtonsRecursively(final Activity activity, ViewGroup group) {
        int count = group.getChildCount();
        for (int i = 0; i < count; i++) {
            View child = group.getChildAt(i);
            if (child instanceof ViewGroup) {
                wireButtonsRecursively(activity, (ViewGroup) child);
            } else if (child instanceof android.widget.TextView) {
                String label = ((android.widget.TextView) child).getText().toString().trim();
                if ("HUD".equalsIgnoreCase(label)) {
                    child.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            SceneOverlayController.startHud(activity);
                        }
                    });
                } else if ("60Hz".equalsIgnoreCase(label) || "60".equals(label)) {
                    child.setOnClickListener(hzClick(activity, 60));
                } else if ("90Hz".equalsIgnoreCase(label) || "90".equals(label)) {
                    child.setOnClickListener(hzClick(activity, 90));
                } else if ("120Hz".equalsIgnoreCase(label) || "120".equals(label)) {
                    child.setOnClickListener(hzClick(activity, 120));
                } else if (label.toUpperCase().contains("500HZ")) {
                    child.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            touch500State = !touch500State;
                            SceneOverlayController.setTouch500Hz(activity, touch500State);
                        }
                    });
                }
            }
        }
    }

    private static View.OnClickListener hzClick(final Activity activity, final int hz) {
        return new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                SceneOverlayController.setRefreshRate(activity, hz);
            }
        };
    }
}
