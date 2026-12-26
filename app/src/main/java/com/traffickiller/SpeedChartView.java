package com.traffickiller;

import android.content.Context;
import android.graphics.*;
import android.util.AttributeSet;
import android.view.View;

public final class SpeedChartView extends View {
    private final long[] samples = new long[60];
    private int next, count;
    private long lastSample = -500;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path line = new Path();
    private final float dp;
    private Shader gradient;

    public SpeedChartView(Context context, AttributeSet attrs) {
        super(context, attrs);
        dp = getResources().getDisplayMetrics().density;
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setTextSize(12 * dp);
    }

    void clear() {
        next = count = 0;
        lastSample = -500;
        invalidate();
    }

    void add(long speed, long elapsed) {
        if (elapsed < lastSample) clear();
        if (elapsed - lastSample < 450) return;
        lastSample = elapsed;
        samples[next] = speed;
        next = (next + 1) % samples.length;
        count = Math.min(count + 1, samples.length);
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        gradient = new LinearGradient(0, 0, 0, Math.max(1, h),
                0x407C3AED, 0x087C3AED, Shader.TileMode.CLAMP);
    }

    @Override protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        canvas.drawColor(0xFFF8FAFC);
        paint.setStyle(Paint.Style.FILL);
        paint.setStrokeWidth(dp);
        paint.setColor(0xFFE2E8F0);
        for (int i = 1; i < 5; i++) canvas.drawLine(0, h*i/5, w, h*i/5, paint);
        for (int i = 1; i < 6; i++) canvas.drawLine(w*i/6, 0, w*i/6, h, paint);
        paint.setColor(0xFF64748B);
        if (count == 0) {
            paint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(getResources().getString(R.string.chart_hint), w/2, h/2, paint);
            return;
        }
        long peak = 0;
        for (int i = 0; i < count; i++) peak = Math.max(peak, samples[i]);
        paint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(DownloadService.formatSpeed(peak), 4*dp, 14*dp, paint);
        float bottom = h - 8*dp;
        float x = 0, y = 0;
        line.rewind();
        for (int i = 0; i < count; i++) {
            int index = (next + samples.length - count + i) % samples.length;
            x = 5*dp + (w - 10*dp) * i / (samples.length - 1);
            y = bottom - (bottom - 20*dp) * samples[index] / Math.max(1, peak);
            if (i == 0) line.moveTo(x, y);
            else line.lineTo(x, y);
        }
        paint.setColor(0xFF7C3AED);
        paint.setStrokeWidth(2*dp);
        paint.setStyle(Paint.Style.STROKE);
        canvas.drawPath(line, paint);
        paint.setStyle(Paint.Style.FILL);
        line.lineTo(x, bottom);
        line.lineTo(5*dp, bottom);
        line.close();
        paint.setShader(gradient);
        canvas.drawPath(line, paint);
        paint.setShader(null);
        canvas.drawCircle(x, y, 3*dp, paint);
    }
}
