package cn.qwenpaw.android;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** Three dots that pulse in sequence, shown while the agent has not produced any output yet. */
final class TypingDots extends View {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int dotRadius, gap;
    private final android.animation.ValueAnimator animator;
    private float phase;

    TypingDots(Context context,int color,int radius,int gap){
        super(context);
        paint.setColor(color);
        this.dotRadius=radius;
        this.gap=gap;
        animator=android.animation.ValueAnimator.ofFloat(0f,3f);
        animator.setDuration(1100);
        animator.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        animator.addUpdateListener(a->{phase=(float)a.getAnimatedValue();invalidate();});
    }

    @Override protected void onMeasure(int widthSpec,int heightSpec){
        setMeasuredDimension(resolveSize(dotRadius*2*3+gap*2,widthSpec),resolveSize(dotRadius*2,heightSpec));
    }

    @Override protected void onDraw(Canvas canvas){
        float cy=getHeight()/2f;
        for(int i=0;i<3;i++){
            // Each dot rises in brightness in turn, then rests at a low alpha.
            float distance=Math.abs(phase-i);
            float alpha=distance>=1f?0.24f:0.24f+(0.76f*(1f-distance));
            paint.setAlpha(Math.round(alpha*255));
            canvas.drawCircle(dotRadius+i*(dotRadius*2+gap),cy,dotRadius,paint);
        }
    }

    @Override protected void onAttachedToWindow(){super.onAttachedToWindow();if(!animator.isStarted())animator.start();}
    @Override protected void onDetachedFromWindow(){animator.cancel();super.onDetachedFromWindow();}
    void stop(){if(animator.isStarted())animator.cancel();}
}
