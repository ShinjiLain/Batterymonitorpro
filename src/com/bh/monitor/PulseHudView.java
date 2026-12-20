package com.bh.monitor;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Arrays;
import java.util.Locale;

/** Native Pulse layouts sharing a single telemetry history. */
final class PulseHudView extends LinearLayout {
    interface Host {
        void drag(float dx, float dy, boolean finished);
        void close();
        void modeChanged(PulseHudMode mode);
        void layoutChanged();
    }

    private static final int TEXT = 0xffeff7ff;
    private static final int MUTED = 0xffa1b5c8;
    private final Host host;
    private final History history = new History();
    private PulseHudMode mode;
    private PulseTelemetry.Sample latest;
    private int accent;
    private boolean choosingMode;
    private TextView fps, hz, cpu, gpu, watts, temp, soc, trendLabel;
    private Trend trend;

    PulseHudView(Context context, Host host, PulseHudMode initial) {
        super(context);
        this.host = host;
        mode = initial;
        setOrientation(VERTICAL);
        setElevation(dp(6));
        render();
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    private TextView text(String value, int size, int color, boolean medium) {
        TextView label = new TextView(getContext());
        label.setText(value);
        label.setTextSize(size);
        label.setTextColor(color);
        label.setIncludeFontPadding(false);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        if (medium) label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return label;
    }

    private TextView button(String value, String description) {
        TextView button = text(value, 12, MUTED, true);
        button.setGravity(Gravity.CENTER);
        button.setContentDescription(description);
        GradientDrawable background = new GradientDrawable();
        background.setColor(0x403e596d);
        background.setCornerRadius(dp(9));
        button.setBackground(background);
        return button;
    }

    private TextView handle(String name) {
        TextView handle = text(name, 11, accent, true);
        handle.setGravity(Gravity.CENTER_VERTICAL);
        handle.setContentDescription("Geser posisi Pulse HUD");
        handle.setOnTouchListener(new OnTouchListener() {
            private float x, y;

            @Override public boolean onTouch(View view, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        x = event.getRawX();
                        y = event.getRawY();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float nextX = event.getRawX();
                        float nextY = event.getRawY();
                        host.drag(nextX - x, nextY - y, false);
                        x = nextX;
                        y = nextY;
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        host.drag(0, 0, true);
                        return true;
                    default:
                        return true;
                }
            }
        });
        return handle;
    }

    private TextView modeButton() {
        TextView button = button((mode.ordinal() + 1) + "/5 ▾",
                "Mode " + mode.label + ". Ketuk untuk memilih mode, tekan lama untuk mode berikutnya.");
        button.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View view) {
                choosingMode = true;
                render();
                host.layoutChanged();
            }
        });
        button.setOnLongClickListener(new OnLongClickListener() {
            @Override public boolean onLongClick(View view) {
                selectMode(mode.next(false));
                return true;
            }
        });
        return button;
    }

    private TextView closeButton() {
        TextView button = button("×", "Tutup Pulse HUD");
        button.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View view) {
                host.close();
            }
        });
        return button;
    }

    private void header() {
        LinearLayout header = row();
        header.addView(handle("●  PULSE · " + mode.label), new LayoutParams(0, dp(34), 1));
        header.addView(modeButton(), new LayoutParams(dp(48), dp(32)));
        LayoutParams closeParams = new LayoutParams(dp(28), dp(32));
        closeParams.leftMargin = dp(4);
        header.addView(closeButton(), closeParams);
        addView(header, new LayoutParams(-1, -2));
    }

    private TextView metric(LinearLayout row, String label, int size) {
        LinearLayout cell = new LinearLayout(getContext());
        cell.setOrientation(VERTICAL);
        cell.setPadding(0, dp(3), dp(2), dp(4));
        cell.addView(text(label, 9, MUTED, true));
        TextView value = text("--", size, TEXT, true);
        cell.addView(value);
        row.addView(cell, new LayoutParams(0, -2, 1));
        return value;
    }

    private void hero() {
        LinearLayout row = row();
        fps = text("--", 34, TEXT, true);
        row.addView(fps, new LayoutParams(-2, -2));
        LinearLayout unit = new LinearLayout(getContext());
        unit.setOrientation(VERTICAL);
        unit.setPadding(dp(8), 0, 0, 0);
        unit.addView(text("DISPLAY FPS", 10, accent, true));
        hz = text("-- Hz", 12, MUTED, false);
        unit.addView(hz);
        row.addView(unit, new LayoutParams(-2, -2));
        addView(row, new LayoutParams(-1, -2));
    }

    private void chart() {
        trendLabel = text("Tren belum tersedia", 10, MUTED, false);
        trendLabel.setPadding(0, dp(4), 0, dp(3));
        addView(trendLabel);
        trend = new Trend(getContext(), history, accent);
        addView(trend, new LayoutParams(-1, dp(34)));
    }

    private void renderNano() {
        LinearLayout row = row();
        row.addView(handle("●"), new LayoutParams(dp(24), dp(32)));
        fps = text("--", 23, TEXT, true);
        fps.setGravity(Gravity.RIGHT);
        row.addView(fps, new LayoutParams(0, -2, 1));
        TextView unit = text("FPS", 9, accent, true);
        unit.setPadding(dp(3), 0, dp(5), 0);
        row.addView(unit);
        row.addView(modeButton(), new LayoutParams(dp(44), dp(30)));
        LayoutParams closeParams = new LayoutParams(dp(25), dp(30));
        closeParams.leftMargin = dp(3);
        row.addView(closeButton(), closeParams);
        addView(row, new LayoutParams(-1, -2));
    }

    private void renderPicker() {
        LinearLayout heading = row();
        heading.addView(handle("●  PILIH MODE"), new LayoutParams(0, dp(34), 1));
        TextView back = button("Kembali", "Kembali ke HUD");
        back.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View view) {
                choosingMode = false;
                render();
                host.layoutChanged();
            }
        });
        heading.addView(back, new LayoutParams(dp(64), dp(32)));
        addView(heading, new LayoutParams(-1, -2));

        for (final PulseHudMode option : PulseHudMode.values()) {
            LinearLayout item = row();
            item.setPadding(dp(8), 0, dp(8), 0);
            TextView name = text(option.label, 14, option == mode ? accent : TEXT, true);
            item.addView(name, new LayoutParams(0, -2, 1));
            item.addView(text(option.description, 11, MUTED, false));
            if (option == mode) {
                GradientDrawable selected = new GradientDrawable();
                selected.setColor(0x384f93bd);
                selected.setCornerRadius(dp(8));
                item.setBackground(selected);
            }
            item.setContentDescription("Mode " + option.label + (option == mode ? ", aktif" : ""));
            item.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View view) {
                    selectMode(option);
                }
            });
            addView(item, new LayoutParams(-1, dp(36)));
        }
    }

    int preferredWidthDp() {
        return choosingMode ? Math.max(228, mode.widthDp) : mode.widthDp;
    }

    private void render() {
        removeAllViews();
        fps = hz = cpu = gpu = watts = temp = soc = trendLabel = null;
        trend = null;
        switch (mode) {
            case NANO: accent = 0xff52dfd0; break;
            case STRIP: accent = 0xffaa9cff; break;
            case CARD: accent = 0xff52dfd0; break;
            case GRAPH: accent = 0xff69cfff; break;
            default: accent = 0xff86aaff; break;
        }
        GradientDrawable background = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xf21b3043, 0xf2101c2a, 0xf20b1520});
        background.setCornerRadius(dp(mode == PulseHudMode.NANO ? 20 : 16));
        background.setStroke(dp(1), 0xff36546b);
        setBackground(background);
        boolean compact = mode == PulseHudMode.NANO && !choosingMode;
        setPadding(dp(compact ? 8 : 12), dp(compact ? 4 : 8),
                dp(compact ? 8 : 12), dp(compact ? 4 : 10));

        if (choosingMode) {
            renderPicker();
        } else if (compact) {
            renderNano();
        } else {
            header();
            if (mode == PulseHudMode.STRIP) {
                LinearLayout metrics = row();
                fps = metric(metrics, "FPS LAYAR", 17);
                hz = metric(metrics, "HZ", 17);
                cpu = metric(metrics, "CPU", 17);
                gpu = metric(metrics, "GPU", 17);
                addView(metrics);
            } else {
                hero();
                LinearLayout metrics = row();
                cpu = metric(metrics, "CPU", 15);
                gpu = metric(metrics, "GPU", 15);
                addView(metrics);
                if (mode == PulseHudMode.CARD || mode == PulseHudMode.STUDIO) {
                    LinearLayout battery = row();
                    watts = metric(battery, "BAT W", 15);
                    temp = metric(battery, "SUHU", 15);
                    soc = metric(battery, "BATERAI", 15);
                    addView(battery);
                }
                if (mode == PulseHudMode.GRAPH || mode == PulseHudMode.STUDIO) chart();
            }
        }
        bind();
    }

    private void selectMode(PulseHudMode next) {
        boolean changed = next != mode;
        choosingMode = false;
        mode = next;
        render();
        if (changed) host.modeChanged(mode);
        else host.layoutChanged();
    }

    private static String format(double value, String pattern) {
        return Double.isNaN(value) || Double.isInfinite(value)
                ? "--" : String.format(Locale.US, pattern, value);
    }

    private void bind() {
        if (latest == null) return;
        if (fps != null) fps.setText(format(latest.fps, "%.0f"));
        if (hz != null) {
            hz.setText(latest.hz > 0
                    ? (mode == PulseHudMode.STRIP ? Integer.toString(latest.hz) : latest.hz + " Hz")
                    : "--");
        }
        if (cpu != null) cpu.setText(format(latest.cpu, "%.0f%%"));
        if (gpu != null) gpu.setText(format(latest.gpu, "%.0f%%"));
        if (watts != null) watts.setText(format(latest.watts, "%.1f W"));
        if (temp != null) temp.setText(format(latest.temp, "%.1f°"));
        if (soc != null) soc.setText(format(latest.soc, "%.0f%%"));
        if (trendLabel != null) {
            trendLabel.setText(history.useFps ? "Tren FPS layar"
                    : history.hasCpu ? "Tren CPU" : "Tren belum tersedia");
        }
        if (trend != null) trend.invalidate();
    }

    void update(PulseTelemetry.Sample sample) {
        latest = sample;
        history.add(sample);
        bind();
    }

    private static final class History {
        private final float[] fps = new float[32];
        private final float[] cpu = new float[32];
        private int next, count;
        private float max = 120;
        private boolean useFps, hasCpu;

        History() {
            Arrays.fill(fps, Float.NaN);
            Arrays.fill(cpu, Float.NaN);
        }

        void add(PulseTelemetry.Sample sample) {
            fps[next] = (float) sample.fps;
            cpu[next] = (float) sample.cpu;
            next = (next + 1) % fps.length;
            count = Math.min(count + 1, fps.length);
            useFps = !Double.isNaN(sample.fps);
            hasCpu = !Double.isNaN(sample.cpu);
            max = useFps ? Math.max(60, Math.max(sample.hz > 0 ? sample.hz : 120,
                    (float) sample.fps)) : 100;
        }
    }

    private static final class Trend extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final History history;
        private final int accent;

        Trend(Context context, History history, int accent) {
            super(context);
            this.history = history;
            this.accent = accent;
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float width = getWidth();
            float height = getHeight();
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1);
            paint.setColor(0x354b6378);
            for (int i = 1; i < 4; i++) {
                canvas.drawLine(0, height * i / 4, width, height * i / 4, paint);
            }
            Path path = new Path();
            boolean connected = false;
            for (int i = 0; i < history.count; i++) {
                int index = (history.next - history.count + i + history.fps.length) % history.fps.length;
                float value = history.useFps ? history.fps[index] : history.cpu[index];
                if (Float.isNaN(value)) {
                    connected = false;
                    continue;
                }
                float x = history.count <= 1 ? 0 : width * i / (history.count - 1);
                float y = height - 2 - Math.min(1, Math.max(0, value / history.max)) * (height - 4);
                if (connected) path.lineTo(x, y);
                else path.moveTo(x, y);
                connected = true;
            }
            paint.setStrokeWidth(2);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(accent);
            canvas.drawPath(path, paint);
        }
    }
}
