package cn.qwenpaw.android;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;

/**
 * A small rotating arc, used as the "this step is still running" marker.
 *
 * <p>Drawn by hand instead of using {@code progressBarStyleSmall}: at small sizes the platform
 * indeterminate drawable rendered as a solid blue square, which looked like a bullet rather than
 * a spinner. An arc always keeps its shape at any size.
 *
 * <p>The sweep angle comes from the system clock rather than from an animator's own progress.
 * The transcript rebinds a running step on every stream tick, so a per-view animator restarted
 * from 0° a dozen times a second and the ring visibly stuttered and reset. Reading the clock means
 * a rebuilt view picks up exactly where the previous one was.
 */
final class SpinRing extends View {
    /** One full turn. Kept here so every ring shares one continuous timeline. */
    private static final long PERIOD_MS=900;
    /** Fraction of the circle left open behind the sweep: the gap is what reads as "spinning". */
    private static final float SWEEP_DEGREES=300f;

    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int color;
    private final android.animation.ValueAnimator ticker;

    SpinRing(Context context,int color){
        super(context);
        this.color=color;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        // The ticker only schedules redraws; the angle itself is computed from the clock in onDraw.
        ticker=android.animation.ValueAnimator.ofFloat(0f,1f);
        ticker.setDuration(PERIOD_MS/6);
        ticker.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        ticker.setInterpolator(new android.view.animation.LinearInterpolator());
        ticker.addUpdateListener(a->invalidate());
    }

    /** Phase of the shared timeline, so a recycled view never restarts the animation. */
    static float phaseDegrees(){
        return (SystemClock.uptimeMillis()%PERIOD_MS)*(360f/PERIOD_MS);
    }

    @Override protected void onMeasure(int widthSpec,int heightSpec){
        int size=resolveSize(getSuggestedMinimumWidth(),widthSpec);
        setMeasuredDimension(size,resolveSize(getSuggestedMinimumHeight(),heightSpec));
    }

    @Override protected void onDraw(Canvas canvas){
        float size=Math.min(getWidth(),getHeight());
        float stroke=Math.max(1.5f,size*0.13f);
        paint.setStrokeWidth(stroke);
        RectF arc=new RectF(stroke/2,stroke/2,size-stroke/2,size-stroke/2);
        // Faint full ring for the track, then the accent sweep that rotates over it.
        paint.setColor(color);
        paint.setAlpha(38);
        canvas.drawArc(arc,0,360,false,paint);
        paint.setAlpha(255);
        canvas.drawArc(arc,phaseDegrees(),SWEEP_DEGREES,false,paint);
    }

    @Override protected void onAttachedToWindow(){
        super.onAttachedToWindow();
        if(!ticker.isStarted())ticker.start();
    }

    @Override protected void onDetachedFromWindow(){
        ticker.cancel();
        super.onDetachedFromWindow();
    }
}
