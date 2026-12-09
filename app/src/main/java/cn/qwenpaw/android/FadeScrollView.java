package cn.qwenpaw.android;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.widget.HorizontalScrollView;

/**
 * Horizontal scroller that fades its edges while there is more content off-screen.
 *
 * <p>Rows of chips are wider than the phone, and a hard-clipped chip at the screen edge reads as a
 * layout bug rather than as "scroll me". The platform's horizontal fading edge is deprecated and
 * did not draw here, so the fade is painted directly over the children.
 */
public final class FadeScrollView extends HorizontalScrollView {
    private final Paint fade=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int fadeWidth;

    public FadeScrollView(Context context, int edgeColor, int fadeWidthPx) {
        super(context);
        fadeWidth=Math.max(1,fadeWidthPx);
        setHorizontalScrollBarEnabled(false);
        setWillNotDraw(false);
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        int h=getHeight()-getPaddingTop()-getPaddingBottom();
        if(h<=0) return;
        if(canScrollHorizontally(1)) paintEdge(canvas,getWidth()-fadeWidth,getWidth(),getPaddingTop(),h,false);
        if(canScrollHorizontally(-1)) paintEdge(canvas,0,fadeWidth,getPaddingTop(),h,true);
    }

    private void paintEdge(Canvas canvas, int left, int right, int top, int height, boolean leading) {
        // Rebuilt each draw because the backing colour comes from the parent, not a constant.
        int color=resolveBackground();
        if(color==0) return;
        int clear=color&0x00ffffff;
        // Opaque against the screen edge, transparent towards the content, so hidden chips melt
        // into the page instead of being sliced.
        int[] stops=leading?new int[]{color,clear}:new int[]{clear,color};
        fade.setShader(new LinearGradient(left,0,right,0,stops,null,Shader.TileMode.CLAMP));
        canvas.drawRect(left,top,right,top+height,fade);
    }

    /** Walks up until a parent has a solid background colour we can fade into. */
    private int resolveBackground() {
        android.view.View v=this;
        while(v!=null) {
            android.graphics.drawable.Drawable d=v.getBackground();
            if(d instanceof android.graphics.drawable.ColorDrawable)
                return ((android.graphics.drawable.ColorDrawable)d).getColor();
            if(!(v.getParent() instanceof android.view.View)) break;
            v=(android.view.View)v.getParent();
        }
        return Ui.BG;
    }
}
