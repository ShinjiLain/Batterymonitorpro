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
import android.widget.ScrollView;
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
        void refreshRate(int hz);
    }

    private static final int TEXT = 0xffeff7ff;
    private static final int MUTED = 0xffa1b5c8;
    private final Host host;
    private final History history = new History();
    private final PulseHudOptions options;
    private PulseHudMode mode;
    private PulseTelemetry.Sample latest;
    private int accent;
    private boolean choosingMode;
    private boolean choosingRate;
    private TextView fps, hz, cpu, gpu, watts, temp, soc, trendLabel;
    private Trend trend;
    private Dial dial;

    PulseHudView(Context context, Host host, PulseHudMode initial) {
        super(context);
        this.host = host;
        mode = initial;
        options = new PulseHudOptions(context);
        setOrientation(VERTICAL);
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
        label.setTextSize(size * options.number("text_scale", 100) / 100f);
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

    private void openPicker() {
        choosingRate = false;
        choosingMode = true;
        render();
        host.layoutChanged();
    }

    private TextView modeButton() {
        TextView button = button((mode.ordinal() + 1) + "/" + PulseHudMode.values().length + " ▾",
                "Mode " + mode.label + ". Ketuk atau tekan lama untuk mengganti mode.");
        button.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View view) {
                if (options.is("navigation", "cycle")) selectMode(mode.next(false));
                else openPicker();
            }
        });
        button.setOnLongClickListener(new OnLongClickListener() {
            @Override public boolean onLongClick(View view) {
                if (options.is("navigation", "cycle")) openPicker();
                else selectMode(mode.next(false));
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

    private TextView rateButton() {
        TextView button = button("Hz", "Pilih refresh rate layar");
        button.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View view) {
                choosingMode = false;
                choosingRate = true;
                render();
                host.layoutChanged();
            }
        });
        return button;
    }

    private void renderRatePicker() {
        LinearLayout heading = row();
        heading.addView(handle("●  REFRESH RATE"), new LayoutParams(0, dp(34), 1));
        TextView back = button("Kembali", "Kembali ke HUD");
        back.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View view) {
                choosingRate = false;
                render();
                host.layoutChanged();
            }
        });
        heading.addView(back, new LayoutParams(dp(64), dp(32)));
        addView(heading, new LayoutParams(-1, -2));
        int active = DisplayRefreshController.activeHz(getContext());
        addView(text(active > 0 ? "Mode Android " + active + " Hz" : "Mode belum terbaca",
                11, MUTED, false));
        LinearLayout choices = row();
        for (final int target : new int[]{60, 90, 120, 0}) {
            TextView choice = button(target == 0 ? "Auto" : target + " Hz",
                    target == 0 ? "Refresh rate otomatis" : "Minta " + target + " Hz");
            choice.setOnClickListener(new OnClickListener() {
                @Override public void onClick(View view) {
                    choosingRate = false;
                    render();
                    host.layoutChanged();
                    host.refreshRate(target);
                }
            });
            LayoutParams cell = new LayoutParams(0, dp(34), 1);
            cell.rightMargin = dp(3);
            choices.addView(choice, cell);
        }
        addView(choices, new LayoutParams(-1, -2));
    }

    private void header() {
        LinearLayout header = row();
        header.addView(handle("●  PULSE · " + mode.label), new LayoutParams(0, dp(34), 1));
        header.addView(rateButton(), new LayoutParams(dp(32), dp(32)));
        header.addView(modeButton(), new LayoutParams(dp(58), dp(32)));
        LayoutParams closeParams = new LayoutParams(dp(28), dp(32));
        closeParams.leftMargin = dp(4);
        header.addView(closeButton(), closeParams);
        addView(header, new LayoutParams(-1, -2));
    }

    private TextView metric(LinearLayout row, String label, int size) {
        if (!visible(label)) return null;
        LinearLayout cell = new LinearLayout(getContext());
        cell.setOrientation(VERTICAL);
        cell.setPadding(0, dp(3), dp(2), dp(4));
        cell.addView(text(label, 9, MUTED, true));
        TextView value = text("--", size, TEXT, true);
        cell.addView(value);
        row.addView(cell, new LayoutParams(0, -2, 1));
        return value;
    }

    private boolean visible(String label) {
        String key = null;
        if ("CPU".equals(label)) key = "show_cpu";
        else if ("GPU".equals(label)) key = "show_gpu";
        else if ("BAT W".equals(label)) key = "show_watts";
        else if ("SUHU".equals(label)) key = "show_temp";
        else if ("BATERAI".equals(label)) key = "show_battery";
        else if ("HZ".equals(label)) key = "show_hz";
        return key == null || options.enabled(key);
    }

    private void hero(int size) {
        LinearLayout row = row();
        fps = text("--", size, TEXT, true);
        row.addView(fps, new LayoutParams(-2, -2));
        LinearLayout unit = new LinearLayout(getContext());
        unit.setOrientation(VERTICAL);
        unit.setPadding(dp(8), 0, 0, 0);
        unit.addView(text("DISPLAY FPS", 10, accent, true));
        if (options.enabled("show_hz")) {
            hz = text("-- Hz", 12, MUTED, false);
            unit.addView(hz);
        }
        row.addView(unit, new LayoutParams(-2, -2));
        addView(row, new LayoutParams(-1, -2));
    }

    private void chart(int height) {
        trendLabel = text("Tren belum tersedia", 10, MUTED, false);
        trendLabel.setPadding(0, dp(4), 0, dp(3));
        addView(trendLabel);
        trend = new Trend(getContext(), history, accent, options);
        addView(trend, new LayoutParams(-1, dp(height)));
    }

    private void powerHero() {
        LinearLayout row = row();
        watts = text("--", 32, TEXT, true);
        row.addView(watts, new LayoutParams(-2, -2));
        row.addView(text("  DAYA BATERAI", 10, accent, true));
        addView(row, new LayoutParams(-1, -2));
    }

    private void renderDial() {
        dial = new Dial(getContext(), accent, options);
        addView(dial, new LayoutParams(-1, dp(128)));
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
        row.addView(rateButton(), new LayoutParams(dp(28), dp(30)));
        row.addView(modeButton(), new LayoutParams(dp(56), dp(30)));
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

        TextView navigation = button(options.is("navigation", "cycle")
                ? "Ketuk untuk urut · tahan untuk pilih" : "Ketuk untuk pilih · tahan untuk urut", "Ubah cara berpindah mode");
        navigation.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View view) {
                options.set("navigation", options.is("navigation", "cycle") ? "picker" : "cycle");
                render();
            }
        });
        addView(navigation, new LayoutParams(-1, dp(32)));
        ScrollView scroll = new ScrollView(getContext());
        LinearLayout items = new LinearLayout(getContext());
        items.setOrientation(VERTICAL);
        scroll.addView(items);
        for (final PulseHudMode option : PulseHudMode.values()) {
            LinearLayout item = row();
            item.setPadding(dp(8), 0, dp(8), 0);
            item.addView(text(option.label, 14, option == mode ? accent : TEXT, true),
                    new LayoutParams(0, -2, 1));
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
            items.addView(item, new LayoutParams(-1, dp(40)));
        }
        int screen = getResources().getDisplayMetrics().heightPixels;
        int height = Math.min(dp(40 * PulseHudMode.values().length), Math.max(dp(72), screen * 55 / 100));
        addView(scroll, new LayoutParams(-1, height));
    }

    int preferredWidthDp() {
        return choosingMode || choosingRate ? Math.max(248, mode.widthDp) : mode.widthDp;
    }

    private void render() {
        removeAllViews();
        fps = hz = cpu = gpu = watts = temp = soc = trendLabel = null;
        trend = null;
        dial = null;
        switch (mode) {
            case NANO: accent = 0xff52dfd0; break;
            case STRIP: accent = 0xffaa9cff; break;
            case CARD: accent = 0xff52dfd0; break;
            case GRAPH: accent = 0xff69cfff; break;
            case FOCUS: accent = 0xff52dfd0; break;
            case DIAL: accent = 0xffb4a0ff; break;
            case TIMELINE: accent = 0xff5eead4; break;
            case POWER: accent = 0xffffbe65; break;
            default: accent = 0xff86aaff; break;
        }
        accent = options.accent(accent);
        setElevation(dp(options.number("elevation", 6)));
        GradientDrawable background = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xff1b3043, 0xff101c2a, 0xff0b1520});
        background.setAlpha(Math.round(255 * options.number("opacity", 95) / 100f));
        int radius = options.is("corners", "square") ? 3 : options.is("corners", "pill") ? 24 : 16;
        background.setCornerRadius(dp(radius));
        int border = options.is("border", "strong") ? 2 : options.is("border", "none") ? 0 : 1;
        if (border > 0) background.setStroke(dp(border), 0xff36546b);
        setBackground(background);
        boolean compact = mode == PulseHudMode.NANO && !choosingMode && !choosingRate;
        setPadding(dp(compact ? 8 : 12), dp(compact ? 4 : 8),
                dp(compact ? 8 : 12), dp(compact ? 4 : 10));

        if (choosingRate) {
            renderRatePicker();
        } else if (choosingMode) {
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
            } else if (mode == PulseHudMode.DIAL) {
                renderDial();
                addPerformance();
            } else if (mode == PulseHudMode.POWER) {
                powerHero();
                LinearLayout battery = row();
                temp = metric(battery, "SUHU", 15);
                soc = metric(battery, "BATERAI", 15);
                addView(battery);
                LinearLayout display = row();
                fps = metric(display, "FPS LAYAR", 15);
                hz = metric(display, "HZ", 15);
                addView(display);
            } else if (mode == PulseHudMode.GRID) {
                LinearLayout display = row();
                fps = metric(display, "FPS LAYAR", 17);
                hz = metric(display, "HZ", 17);
                addView(display);
                addPerformance();
                LinearLayout battery = row();
                watts = metric(battery, "BAT W", 15);
                temp = metric(battery, "SUHU", 15);
                addView(battery);
                LinearLayout level = row();
                soc = metric(level, "BATERAI", 15);
                addView(level);
            } else {
                hero(mode == PulseHudMode.FOCUS ? 48 : 34);
                if (mode != PulseHudMode.FOCUS) addPerformance();
                if (mode == PulseHudMode.CARD || mode == PulseHudMode.STUDIO) addBattery();
                if (mode == PulseHudMode.GRAPH || mode == PulseHudMode.STUDIO || mode == PulseHudMode.TIMELINE) {
                    chart(mode == PulseHudMode.TIMELINE ? 68 : 34);
                }
            }
        }
        bind();
    }

    private void addPerformance() {
        LinearLayout metrics = row();
        cpu = metric(metrics, "CPU", 15);
        gpu = metric(metrics, "GPU", 15);
        addView(metrics);
    }

    private void addBattery() {
        LinearLayout metrics = row();
        watts = metric(metrics, "BAT W", 15);
        temp = metric(metrics, "SUHU", 15);
        soc = metric(metrics, "BATERAI", 15);
        addView(metrics);
    }

    void updateOptions() {
        render();
        host.layoutChanged();
    }

    void setExternalMode(PulseHudMode next) {
        mode = next;
        choosingMode = false;
        choosingRate = false;
        render();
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
        history.select(options.get("chart_source", "auto"), latest);
        if (dial != null) {
            dial.sample = latest;
            dial.invalidate();
        }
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
        history.add(sample, options.get("chart_source", "auto"));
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

        void add(PulseTelemetry.Sample sample, String source) {
            fps[next] = (float) sample.fps;
            cpu[next] = (float) sample.cpu;
            next = (next + 1) % fps.length;
            count = Math.min(count + 1, fps.length);
            select(source, sample);
        }

        void select(String source, PulseTelemetry.Sample sample) {
            useFps = "fps".equals(source) || (!"cpu".equals(source) && !Double.isNaN(sample.fps));
            hasCpu = !useFps && !Double.isNaN(sample.cpu);
            max = useFps ? Math.max(60, sample.hz > 0 ? sample.hz : 120) : 100;
        }
    }

    private static final class Trend extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final History history;
        private final int accent;

        private final PulseHudOptions options;

        Trend(Context context, History history, int accent, PulseHudOptions options) {
            super(context);
            this.history = history;
            this.accent = accent;
            this.options = options;
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float width = getWidth();
            float height = getHeight();
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1);
            paint.setColor(0x354b6378);
            if (options.enabled("chart_grid")) for (int i = 1; i < 4; i++) {
                canvas.drawLine(0, height * i / 4, width, height * i / 4, paint);
            }
            Path path = new Path();
            boolean connected = false;
            int count = Math.min(history.count, options.number("chart_samples", 32));
            for (int i = 0; i < count; i++) {
                int index = (history.next - count + i + history.fps.length) % history.fps.length;
                float value = history.useFps ? history.fps[index] : history.cpu[index];
                if (Float.isNaN(value)) {
                    connected = false;
                    continue;
                }
                float x = count <= 1 ? 0 : width * i / (count - 1);
                float y = height - 2 - Math.min(1, Math.max(0, value / history.max)) * (height - 4);
                if (connected) path.lineTo(x, y);
                else path.moveTo(x, y);
                connected = true;
            }
            paint.setStrokeWidth(options.number("chart_line", 2) * getResources().getDisplayMetrics().density);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(accent);
            canvas.drawPath(path, paint);
        }
    }
    private static final class Dial extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int accent;
        private final PulseHudOptions options;
        private PulseTelemetry.Sample sample;

        Dial(Context context, int accent, PulseHudOptions options) {
            super(context);
            this.accent = accent;
            this.options = options;
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float density = getResources().getDisplayMetrics().density;
            float radius = Math.min(getWidth(), getHeight()) * .40f;
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            android.graphics.RectF arc = new android.graphics.RectF(cx - radius, cy - radius, cx + radius, cy + radius);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(5 * density);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(0xff36546b);
            canvas.drawArc(arc, 135, 270, false, paint);
            double max = sample != null && sample.hz > 0 ? Math.max(60, sample.hz) : 120;
            if (sample != null && !Double.isNaN(sample.fps)) {
                paint.setColor(accent);
                canvas.drawArc(arc, 135, (float) (270 * Math.min(1, Math.max(0, sample.fps / max))), false, paint);
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            paint.setTextSize(30 * density * options.number("text_scale", 100) / 100f);
            paint.setColor(TEXT);
            String value = sample == null ? "--" : format(sample.fps, "%.0f");
            canvas.drawText(value, cx, cy + 4 * density, paint);
            paint.setTextSize(10 * density);
            paint.setColor(accent);
            canvas.drawText("FPS LAYAR", cx, cy + 18 * density, paint);
        }
    }

}
