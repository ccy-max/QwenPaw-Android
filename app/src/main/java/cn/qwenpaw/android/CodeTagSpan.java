package cn.qwenpaw.android;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.TextPaint;
import android.text.style.ReplacementSpan;

import io.noties.markwon.core.MarkwonTheme;

/**
 * Inline markdown code, drawn as a quiet rounded tag instead of a hard text-paint rectangle.
 *
 * <p>Markwon's default {@code CodeSpan} only sets {@code TextPaint.bgColor}, which cannot draw a
 * border or rounded corners. A replacement span lets the tag carry the deeper fill and the
 * hairline outline while keeping the theme's mono typeface and size.
 */
final class CodeTagSpan extends ReplacementSpan {
    private final MarkwonTheme theme;
    private final int background,border;
    private final float padH,padV,radius,strokeWidth;
    private final Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint outline=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect=new RectF();

    CodeTagSpan(MarkwonTheme theme,int background,int border,int padH,int padV,int radius,int strokeWidth){
        this.theme=theme;this.background=background;this.border=border;
        this.padH=padH;this.padV=padV;this.radius=radius;this.strokeWidth=strokeWidth;
        outline.setStyle(Paint.Style.STROKE);
    }

    @Override public int getSize(Paint paint,CharSequence text,int start,int end,Paint.FontMetricsInt fm){
        TextPaint code=new TextPaint();code.set(paint);theme.applyCodeTextStyle(code);
        Paint.FontMetricsInt metrics=code.getFontMetricsInt();
        if(fm!=null){
            // Include the vertical breathing room in the line metrics so the tag is not clipped
            // by the first or last line of a message.
            fm.top=Math.min(fm.top,metrics.top-(int)padV);
            fm.ascent=Math.min(fm.ascent,metrics.ascent-(int)padV);
            fm.descent=Math.max(fm.descent,metrics.descent+(int)padV);
            fm.bottom=Math.max(fm.bottom,metrics.bottom+(int)padV);
        }
        return (int)Math.ceil(code.measureText(text,start,end)+padH*2+strokeWidth);
    }

    @Override public void draw(Canvas canvas,CharSequence text,int start,int end,float x,int top,int y,int bottom,Paint paint){
        TextPaint code=new TextPaint();code.set(paint);theme.applyCodeTextStyle(code);
        code.setTextAlign(Paint.Align.LEFT);
        float textWidth=code.measureText(text,start,end);
        Paint.FontMetricsInt metrics=code.getFontMetricsInt();
        float left=x+strokeWidth/2f;
        float right=x+textWidth+padH*2+strokeWidth/2f;
        float tagTop=y+metrics.ascent-padV;
        float tagBottom=y+metrics.descent+padV;
        rect.set(left,tagTop,right,tagBottom);
        fill.setColor(background);canvas.drawRoundRect(rect,radius,radius,fill);
        outline.setColor(border);outline.setStrokeWidth(strokeWidth);canvas.drawRoundRect(rect,radius,radius,outline);
        canvas.drawText(text,start,end,x+padH+strokeWidth/2f,y,code);
    }

    /**
     * Fallback for a tag wider than the line it must fit in. A ReplacementSpan is atomic: layout
     * keeps it on one line and clips whatever exceeds the line, which is how long paths like
     * {@code src/views/login/index.vue} lost their tail inside table cells. This plain character
     * style keeps the mono typeface and the soft fill but lets the layout break the text.
     */
    android.text.style.CharacterStyle wrapFallback(){return new WrappingCodeSpan(theme,background);}

    private static final class WrappingCodeSpan extends android.text.style.CharacterStyle {
        private final MarkwonTheme theme;
        private final int background;
        WrappingCodeSpan(MarkwonTheme theme,int background){this.theme=theme;this.background=background;}
        @Override public void updateDrawState(TextPaint tp){
            theme.applyCodeTextStyle(tp);
            tp.setColor(Ui.INK);
            tp.bgColor=background;
        }
    }

    @Override public void updateMeasureState(TextPaint paint){theme.applyCodeTextStyle(paint);}

    @Override public void updateDrawState(TextPaint paint){theme.applyCodeTextStyle(paint);}
}
