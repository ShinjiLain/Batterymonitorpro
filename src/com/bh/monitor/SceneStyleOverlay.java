package com.bh.monitor;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Build;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import java.util.Locale;

/** Overlay style family. SCENE is the base HUD (style 0, owned by SceneOverlayService). */
final class SceneStyleOverlay {
    interface Host { void onNext(); void onClassic(); }
    static final int STRIPBAR = 1, MODERN = 2, BAR = 3, CARD = 4, DOCK = 5;
    private static final int C_BG = 0xFF1E293B, C_LINE = 0xFF64748B, C_TXT = 0xFFE0E7FF, C_MUT = 0xFF94A3B8,
            C_CPU = 0xFF7DD3FC, C_GPU = 0xFFD8B4FE, C_PWR = 0xFFFED7AA, C_OK = 0xFF6EE7B7, C_WARN = 0xFFFBBF24, C_BAD = 0xFFFCA5A5;

    private final Context ctx; private final WindowManager wm; private final Host host;
    private final SharedPreferences prefs; private final float dp;
    private StyleView view; private WindowManager.LayoutParams lp;
    private int style; private boolean dockOpen, locked;
    private double fps = -1, cpu, gpu, watt, temp; private int hz, soc;
    private float[] hc = new float[0], hg = new float[0], hw = new float[0]; private int hn;

    SceneStyleOverlay(Context c, WindowManager w, Host h) {
        ctx = c; wm = w; host = h;
        dp = c.getResources().getDisplayMetrics().density;
        prefs = c.getSharedPreferences("scene_style_pos", Context.MODE_PRIVATE);
    }

    private int px(float v) { return Math.round(v * dp); }
    private int sw() { return ctx.getResources().getDisplayMetrics().widthPixels; }
    private int sh() { return ctx.getResources().getDisplayMetrics().heightPixels; }

    void show(int s) {
        hide();
        style = s; dockOpen = false;
        view = new StyleView(ctx);
        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE;
        lp = new WindowManager.LayoutParams(px(10), px(10), type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        boolean fullWidth = s == STRIPBAR || s == BAR;
        lp.width = fullWidth ? sw() : (s == MODERN ? px(252) : (s == CARD ? px(164) : px(48)));
        lp.height = s == STRIPBAR ? px(34) : (s == MODERN ? px(136) : (s == BAR ? px(28) : (s == CARD ? px(98) : px(64))));
        lp.x = fullWidth ? 0 : prefs.getInt("x" + s, px(12));
        lp.y = prefs.getInt("y" + s, s == STRIPBAR ? px(30) : (s == BAR ? px(24) : px(120)));
        clamp();
        try { wm.addView(view, lp); } catch (Exception e) { view = null; }
    }

    void hide() {
        if (view != null) { try { wm.removeView(view); } catch (Exception ignored) {} view = null; }
    }

    boolean isShowing() { return view != null; }

    void setLocked(boolean value) { locked = value; }

    void update(double fpsNum, int hz, double cpu, double gpu, double watt, double temp, int soc,
                float[] hc, float[] hg, float[] hw, int hn) {
        this.fps = fpsNum; this.hz = hz; this.cpu = cpu; this.gpu = gpu; this.watt = watt;
        this.temp = temp; this.soc = soc; this.hc = hc; this.hg = hg; this.hw = hw; this.hn = hn;
        if (view != null) view.invalidate();
    }

    private void clamp() {
        lp.x = Math.max(0, Math.min(sw() - lp.width, lp.x));
        lp.y = Math.max(0, Math.min(sh() - lp.height, lp.y));
    }
    private void apply() { try { if (view != null) wm.updateViewLayout(view, lp); } catch (Exception ignored) {} }
    private void save() { prefs.edit().putInt("x" + style, lp.x).putInt("y" + style, lp.y).apply(); }
    private int fpsCol() { return fps >= 55 ? C_OK : (fps >= 30 ? C_WARN : (fps >= 0 ? C_BAD : C_MUT)); }
    private String fpsStr() { return fps >= 0 ? String.format(Locale.US, "%.0f", fps) : "--"; }
    private static String pct(double v) { return String.format(Locale.US, "%.0f%%", v); }

    private void toggleDock() {
        boolean right = lp.x + lp.width / 2 >= sw() / 2;
        dockOpen = !dockOpen;
        lp.width = dockOpen ? px(196) : px(48);
        lp.x = right ? sw() - lp.width : 0;
        apply();
        if (view != null) view.invalidate();
    }

    private void release() {
        if (style == DOCK) { lp.x = (lp.x + lp.width / 2 < sw() / 2) ? 0 : sw() - lp.width; apply(); }
        save();
    }

    private final class StyleView extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF r = new RectF();
        private final RectF backHit = new RectF();
        private final Typeface mono = Typeface.create("sans-serif", Typeface.BOLD);
        private float lx, ly;
        private final GestureDetector gd = new GestureDetector(ctx, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { lx = e.getRawX(); ly = e.getRawY(); return true; }
            @Override public boolean onSingleTapUp(MotionEvent e) {
                if (backHit.contains(e.getX(), e.getY())) host.onClassic();
                else if (style == DOCK && !dockOpen) toggleDock();
                else host.onNext();
                return true;
            }
            @Override public void onLongPress(MotionEvent e) { host.onClassic(); }
            @Override public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) {
                if (locked) return false;
                if (style != BAR && style != STRIPBAR) lp.x += Math.round(b.getRawX() - lx);
                lp.y += Math.round(b.getRawY() - ly);
                lx = b.getRawX(); ly = b.getRawY();
                clamp(); apply();
                return true;
            }
        });

        StyleView(Context c) { super(c); }

        @Override public boolean onTouchEvent(MotionEvent e) {
            gd.onTouchEvent(e);
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) release();
            return true;
        }

        private float tx(Canvas c, String s, float x, float y, int col, float sp) {
            p.setStyle(Paint.Style.FILL); p.setColor(col); p.setTextSize(sp * dp); p.setTypeface(mono);
            c.drawText(s, x, y, p);
            return x + p.measureText(s);
        }

        private void txc(Canvas c, String s, float cx, float y, int col, float sp) {
            p.setTextSize(sp * dp); p.setTypeface(mono);
            tx(c, s, cx - p.measureText(s) / 2f, y, col, sp);
        }

        private void spark(Canvas c, float[] a, double max, float l, float t, float rt, float b, int col) {
            if (a == null || hn < 2) return;
            path.reset();
            float step = (rt - l) / (hn - 1);
            for (int i = 0; i < hn; i++) {
                float y = b - (float) Math.max(0, Math.min(1, a[i] / max)) * (b - t);
                if (i == 0) path.moveTo(l, y); else path.lineTo(l + i * step, y);
            }
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.6f * dp); p.setColor(col);
            c.drawPath(path, p);
        }

        private double maxW() {
            double m = 8;
            for (int i = 0; i < hn && i < hw.length; i++) m = Math.max(m, hw[i] * 1.15);
            return m;
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            backHit.setEmpty();
            float rad = (style == STRIPBAR || style == BAR) ? px(8) : ((style == MODERN || style == CARD) ? px(14) : h / 2f);
            r.set(0, 0, w, h);
            p.setStyle(Paint.Style.FILL);
            p.setShader(new android.graphics.LinearGradient(0, 0, w, h,
                    new int[]{0xFF334155, 0xFF263449, 0xFF1E293B}, null, android.graphics.Shader.TileMode.CLAMP));
            c.drawRoundRect(r, rad, rad, p);
            p.setShader(null);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp); p.setColor(C_LINE); c.drawRoundRect(r, rad, rad, p);
            if (style == STRIPBAR) stripbar(c, w, h);
            else if (style == MODERN) modern(c, w);
            else if (style == BAR) bar(c, w, h);
            else if (style == CARD) card(c, w);
            else dock(c, w);
        }

        private void chip(Canvas c, float l, float t, float rt, float b) {
            r.set(l, t, rt, b);
            p.setStyle(Paint.Style.FILL);
            p.setShader(new android.graphics.LinearGradient(l, t, rt, b,
                    new int[]{0xFF334155, 0xFF263449, 0xFF1E293B}, null, android.graphics.Shader.TileMode.CLAMP));
            c.drawRoundRect(r, px(8), px(8), p);
            p.setShader(null);
            txc(c, "\u2039 HUD", (l + rt) / 2f, (t + b) / 2f + px(3.5f), 0xFFE0E7FF, 9f);
        }

        private void stripbar(Canvas c, float w, float h) {
            float y = h / 2f + px(3.4f), x = px(9), gap = px(7);
            c.save();
            c.clipRect(0, 0, w - px(52), h);
            p.setStyle(Paint.Style.FILL);
            p.setColor(fpsCol());
            c.drawCircle(x + px(2), h / 2f, px(2.7f), p);
            x = tx(c, fpsStr() + " FPS", x + px(8), y, fpsCol(), 9.4f) + gap;
            x = tx(c, "CPU " + pct(cpu), x, y, C_CPU, 9.1f) + gap;
            x = tx(c, "GPU " + pct(gpu), x, y, C_GPU, 9.1f) + gap;
            x = tx(c, hz + "Hz", x, y, C_TXT, 8.8f) + gap;
            x = tx(c, String.format(Locale.US, "%.1fW", watt), x, y, C_PWR, 8.8f) + gap;
            x = tx(c, String.format(Locale.US, "%.0f°", temp), x, y, temp >= 42 ? C_BAD : C_WARN, 8.8f) + gap;
            tx(c, soc + "%", x, y, C_TXT, 8.8f);
            c.restore();
            chip(c, w - px(48), px(3), w - px(4), h - px(3));
            backHit.set(w - px(51), 0, w, h);
            p.setStyle(Paint.Style.FILL);
            p.setColor(C_CPU);
            c.drawRect(0, h - px(2), w * (float)Math.max(0, Math.min(100, cpu)) / 100f, h - px(1), p);
        }

        private void modern(Canvas c, float w) {
            float m = px(12);
            float x = tx(c, fpsStr(), m, px(39), fpsCol(), 29f);
            tx(c, "FPS", x + px(4), px(38), C_MUT, 9.5f);
            String hzText = hz + " Hz";
            p.setTextSize(10 * dp);
            tx(c, hzText, w - m - p.measureText(hzText) - px(48), px(23), C_TXT, 10f);
            chip(c, w - px(50), px(8), w - px(9), px(30));
            backHit.set(w - px(54), 0, w, px(38));
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(px(1));
            p.setColor(0x6638BDF8);
            c.drawLine(m, px(48), w - m, px(48), p);
            spark(c, hc, 100, m, px(58), w - m, px(85), C_CPU);
            spark(c, hg, 100, m, px(58), w - m, px(85), C_GPU);
            float y = px(108), gap = px(9);
            x = tx(c, "CPU " + pct(cpu), m, y, C_CPU, 9.2f) + gap;
            x = tx(c, "GPU " + pct(gpu), x, y, C_GPU, 9.2f) + gap;
            x = tx(c, String.format(Locale.US, "%.1fW", watt), x, y, C_PWR, 9.2f) + gap;
            tx(c, String.format(Locale.US, "%.0f°  %d%%", temp, soc), x, y,
                    temp >= 42 ? C_BAD : C_TXT, 9.2f);
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFF263449);
            r.set(m, px(120), w - m, px(124));
            c.drawRoundRect(r, px(2), px(2), p);
            p.setColor(fpsCol());
            r.right = m + (w - 2 * m) * (float)Math.max(0, Math.min(1, fps / Math.max(1, hz)));
            c.drawRoundRect(r, px(2), px(2), p);
        }

        private void bar(Canvas c, float w, float h) {
            float y = h / 2f + px(4), x = px(10), g = px(10);
            c.save(); c.clipRect(0, 0, w - px(50), h);
            p.setStyle(Paint.Style.FILL); p.setColor(fpsCol());
            c.drawCircle(x + px(3), h / 2f, px(3), p);
            x = tx(c, fpsStr() + " fps", x + px(11), y, fpsCol(), 10.5f) + g;
            x = tx(c, "CPU " + pct(cpu), x, y, C_CPU, 10.5f) + g;
            x = tx(c, "GPU " + pct(gpu), x, y, C_GPU, 10.5f) + g;
            x = tx(c, String.format(Locale.US, "%.1fW", watt), x, y, C_PWR, 10.5f) + g;
            x = tx(c, String.format(Locale.US, "%.0f\u00B0C", temp), x, y, temp >= 42 ? C_BAD : C_WARN, 10.5f) + g;
            tx(c, soc + "%", x, y, C_TXT, 10.5f);
            c.restore();
            chip(c, w - px(46), px(3), w - px(4), h - px(3));
            backHit.set(w - px(50), 0, w, h);
            p.setStyle(Paint.Style.FILL); p.setColor(C_CPU);
            c.drawRect(px(8), h - px(2), px(8) + (w - px(16)) * (float) Math.min(100, cpu) / 100f, h - px(1), p);
        }

        private void card(Canvas c, float w) {
            float m = px(10);
            float x = tx(c, fpsStr(), m, px(30), fpsCol(), 24f);
            tx(c, " fps", x, px(30), C_MUT, 10f);
            String hzs = hz + "Hz";
            p.setTextSize(10 * dp);
            tx(c, hzs, w - m - px(34) - px(6) - p.measureText(hzs), px(30), C_MUT, 10f);
            chip(c, w - m - px(34), px(8), w - m, px(26));
            backHit.set(w - m - px(46), 0, w, px(36));
            spark(c, hg, 100, m, px(38), w - m, px(70), C_GPU);
            spark(c, hc, 100, m, px(38), w - m, px(70), C_CPU);
            spark(c, hw, maxW(), m, px(38), w - m, px(70), C_PWR);
            float y = px(88), g = px(6);
            x = tx(c, "C " + pct(cpu), m, y, C_CPU, 9.5f) + g;
            x = tx(c, "G " + pct(gpu), x, y, C_GPU, 9.5f) + g;
            x = tx(c, String.format(Locale.US, "%.1fW", watt), x, y, C_PWR, 9.5f) + g;
            tx(c, String.format(Locale.US, "%.0f\u00B0", temp), x, y, temp >= 42 ? C_BAD : C_WARN, 9.5f);
        }

        private void dock(Canvas c, float w) {
            float cx = dockOpen ? px(24) : w / 2f;
            txc(c, fpsStr(), cx, px(28), fpsCol(), 15f);
            txc(c, "FPS", cx, px(40), C_MUT, 8f);
            p.setStyle(Paint.Style.FILL); p.setColor(0xFF263449);
            c.drawRect(cx - px(14), px(47), cx + px(14), px(51), p);
            p.setColor(C_CPU);
            c.drawRect(cx - px(14), px(47), cx - px(14) + px(28) * (float) Math.min(100, cpu) / 100f, px(51), p);
            if (!dockOpen) return;
            float x0 = px(52), g = px(6);
            float x = tx(c, "CPU " + pct(cpu), x0, px(26), C_CPU, 9.5f) + g;
            tx(c, "GPU " + pct(gpu), x, px(26), C_GPU, 9.5f);
            x = tx(c, String.format(Locale.US, "%.1fW", watt), x0, px(46), C_PWR, 9.5f) + g;
            x = tx(c, String.format(Locale.US, "%.0f\u00B0C", temp), x, px(46), temp >= 42 ? C_BAD : C_WARN, 9.5f) + g;
            tx(c, soc + "%", x, px(46), C_TXT, 9.5f);
            chip(c, w - px(52), px(16), w - px(14), px(48));
            backHit.set(w - px(56), 0, w, getHeight());
        }
    }
}
