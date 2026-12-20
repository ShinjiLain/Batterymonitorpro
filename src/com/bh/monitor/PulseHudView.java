package com.bh.monitor;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Arrays;
import java.util.Locale;

/** Compact native overlay. Only the header drags; buttons remain independently clickable. */
final class PulseHudView extends LinearLayout {
    interface Host {
        void drag(float dx,float dy,boolean finished);
        void close();
        void expanded(boolean value);
    }
    private static final int TEXT=0xffeff7ff,MUTED=0xff9db2c6,ACCENT=0xff52dfd0;
    private final Host host;
    private final TextView fps,hz,cpu,gpu,watts,temp,soc,expand,trendLabel;
    private final LinearLayout details;
    private final Trend trend;
    private boolean expanded;

    PulseHudView(Context context,Host listener,boolean showDetails) {
        super(context);host=listener;expanded=showDetails;
        setOrientation(VERTICAL);setPadding(dp(12),dp(8),dp(12),dp(10));
        GradientDrawable bg=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xf21b3043,0xf2101c2a,0xf20b1520});
        bg.setCornerRadius(dp(17));bg.setStroke(dp(1),0xff36546b);setBackground(bg);
        setElevation(dp(6));
        LinearLayout header=row();
        TextView handle=text("●  PULSE",12,ACCENT,true);
        handle.setGravity(Gravity.CENTER_VERTICAL);handle.setContentDescription("Geser posisi Pulse HUD");
        header.addView(handle,new LayoutParams(0,dp(34),1));
        handle.setOnTouchListener(new OnTouchListener() {
            float x,y;
            @Override public boolean onTouch(View v,MotionEvent e) {
                switch(e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN: x=e.getRawX();y=e.getRawY();return true;
                    case MotionEvent.ACTION_MOVE:
                        float nx=e.getRawX(),ny=e.getRawY();host.drag(nx-x,ny-y,false);x=nx;y=ny;return true;
                    case MotionEvent.ACTION_UP: case MotionEvent.ACTION_CANCEL:
                        host.drag(0,0,true);return true;
                    default:return true;
                }
            }
        });
        expand=button(showDetails?"−":"+","Tampilkan atau sembunyikan detail");
        expand.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {setExpanded(!expanded,true);}
        });
        header.addView(expand,new LayoutParams(dp(34),dp(34)));
        TextView close=button("×","Tutup Pulse HUD");
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {host.close();}
        });
        header.addView(close,new LayoutParams(dp(34),dp(34)));
        addView(header,new LayoutParams(-1,-2));
        LinearLayout main=row();main.setGravity(Gravity.CENTER_VERTICAL);
        fps=text("--",32,TEXT,true);fps.setIncludeFontPadding(false);
        main.addView(fps,new LayoutParams(-2,-2));
        LinearLayout unit=new LinearLayout(context);unit.setOrientation(VERTICAL);unit.setPadding(dp(8),0,0,0);
        unit.addView(text("DISPLAY FPS",10,ACCENT,true));
        hz=text("-- Hz",12,MUTED,false);unit.addView(hz);
        main.addView(unit,new LayoutParams(-2,-2));addView(main,new LayoutParams(-1,-2));
        details=new LinearLayout(context);details.setOrientation(VERTICAL);details.setPadding(0,dp(8),0,0);
        LinearLayout first=row(),second=row();
        cpu=metric(first,"CPU");gpu=metric(first,"GPU");
        watts=metric(second,"BAT W");temp=metric(second,"SUHU");soc=metric(second,"BATERAI");
        details.addView(first);details.addView(second);
        trendLabel=text("Tren FPS layar",10,MUTED,false);trendLabel.setPadding(0,dp(5),0,dp(3));details.addView(trendLabel);
        trend=new Trend(context);details.addView(trend,new LayoutParams(-1,dp(34)));
        addView(details,new LayoutParams(-1,-2));setExpanded(showDetails,false);
    }
    private int dp(float n) {return Math.round(n*getResources().getDisplayMetrics().density);}
    private LinearLayout row() {LinearLayout r=new LinearLayout(getContext());r.setOrientation(HORIZONTAL);return r;}
    private TextView text(String value,int size,int color,boolean bold) {
        TextView t=new TextView(getContext());t.setText(value);t.setTextSize(size);t.setTextColor(color);
        t.setIncludeFontPadding(false);if(bold)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        return t;
    }
    private TextView button(String value,String desc) {
        TextView t=text(value,20,MUTED,false);t.setGravity(Gravity.CENTER);t.setContentDescription(desc);
        return t;
    }
    private TextView metric(LinearLayout row,String label) {
        LinearLayout cell=new LinearLayout(getContext());cell.setOrientation(VERTICAL);
        cell.setPadding(0,dp(3),dp(2),dp(5));
        cell.addView(text(label,9,MUTED,true));
        TextView value=text("--",15,TEXT,true);cell.addView(value);
        row.addView(cell,new LayoutParams(0,-2,1));return value;
    }
    private void setExpanded(boolean value,boolean notify) {
        expanded=value;details.setVisibility(value?VISIBLE:GONE);expand.setText(value?"−":"+");
        expand.setContentDescription(value?"Sembunyikan detail":"Tampilkan detail");
        if(notify)host.expanded(value);
    }
    private static String fmt(double n,String format) {
        return Double.isNaN(n)||Double.isInfinite(n)?"--":String.format(Locale.US,format,n);
    }
    void update(PulseTelemetry.Sample s) {
        fps.setText(fmt(s.fps,"%.0f"));hz.setText(s.hz>0?s.hz+" Hz":"-- Hz");
        cpu.setText(fmt(s.cpu,"%.0f%%"));gpu.setText(fmt(s.gpu,"%.0f%%"));
        watts.setText(fmt(s.watts,"%.1f W"));temp.setText(fmt(s.temp,"%.1f°"));soc.setText(fmt(s.soc,"%.0f%%"));
        boolean hasFps=!Double.isNaN(s.fps);
        trendLabel.setText(hasFps?"Tren FPS layar":!Double.isNaN(s.cpu)?"Tren CPU":"Tren belum tersedia");
        trend.add(s.fps,s.cpu,s.hz,hasFps);
    }
    private static final class Trend extends View {
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float[] fps=new float[32],cpu=new float[32];
        private int next,count;private float max=120;private boolean useFps=true;
        Trend(Context c) {super(c);Arrays.fill(fps,Float.NaN);Arrays.fill(cpu,Float.NaN);}
        void add(double f,double c,int hz,boolean mode) {
            fps[next]=(float)f;cpu[next]=(float)c;next=(next+1)%fps.length;count=Math.min(count+1,fps.length);
            max=mode?Math.max(60,hz>0?hz:120):100;useFps=mode;invalidate();
        }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);float w=getWidth(),h=getHeight();
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1);p.setColor(0x354b6378);
            for(int i=1;i<4;i++)canvas.drawLine(0,h*i/4,w,h*i/4,p);
            Path path=new Path();boolean connected=false;
            for(int i=0;i<count;i++) {
                int index=(next-count+i+fps.length)%fps.length;
                float v=useFps?fps[index]:cpu[index];
                if(Float.isNaN(v)){connected=false;continue;}
                float x=count<=1?0:w*i/(count-1),y=h-2-Math.min(1,Math.max(0,v/max))*(h-4);
                if(!connected)path.moveTo(x,y);else path.lineTo(x,y);connected=true;
                p.setStyle(Paint.Style.FILL);p.setColor(ACCENT);canvas.drawCircle(x,y,2,p);
            }
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2);p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);p.setColor(ACCENT);canvas.drawPath(path,p);
        }
    }
}
