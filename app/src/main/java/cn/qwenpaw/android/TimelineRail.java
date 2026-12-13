package cn.qwenpaw.android;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.view.View;

/**
 * The dashed vertical rail behind the "已处理" timeline icons. Drawn instead of using a 1dp view
 * with a dashed background: the dash phase has to continue between rows, and a plain rectangle
 * would paint a solid line.
 */
final class TimelineRail extends View {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private final boolean first,last;

    TimelineRail(Context context,boolean first,boolean last){
        super(context);
        this.first=first;this.last=last;
        density=context.getResources().getDisplayMetrics().density;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f,density));
        paint.setColor(Ui.LINE);
        paint.setPathEffect(new DashPathEffect(new float[]{3*density,4*density},0));
    }

    @Override protected void onDraw(Canvas canvas){
        super.onDraw(canvas);
        float x=getWidth()/2f,top=first?getHeight()/2f:0f,bottom=last?getHeight()/2f:getHeight();
        if(bottom>top)canvas.drawLine(x,top,x,bottom,paint);
    }
}
