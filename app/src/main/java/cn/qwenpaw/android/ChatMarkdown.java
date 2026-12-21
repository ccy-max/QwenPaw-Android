package cn.qwenpaw.android;

import android.content.Context;
import android.text.Spannable;
import android.text.Spanned;
import android.text.TextPaint;
import java.util.function.Consumer;
import io.noties.markwon.*;
import io.noties.markwon.ext.tables.TablePlugin;
import io.noties.markwon.ext.strikethrough.StrikethroughPlugin;
import io.noties.markwon.ext.tasklist.TaskListPlugin;
import org.commonmark.node.Code;

/** Shared renderer for chat messages and attachment previews. */
final class ChatMarkdown {
    private ChatMarkdown() {}
    static Markwon create(MainActivity activity){return build(activity,true,activity::openLink);}

    /** Renderer for a standalone document page; links open through the supplied handler. */
    static Markwon createForPage(Context context,Consumer<String> linkOpener){return build(context,true,linkOpener);}

    /**
     * Renderer for rows that are still streaming. Tables are deliberately left out: Markwon lays a
     * table out as spans, so every appended cell re-flows the whole block — that reflow is the blink
     * seen the moment a table starts arriving. During streaming the pipes stay plain text; the final
     * render (row done) switches back to {@link #create} and formats the real table.
     */
    static Markwon createStream(MainActivity activity){return build(activity,false,activity::openLink);}

    /**
     * Inline code chips are ReplacementSpans, so a chip wider than the available line cannot wrap
     * and the layout clips it (table cells were losing the tail of long paths and identifiers).
     * Spans wider than {@code availableWidth} switch to a plain wrapping style; the rest keep the
     * rounded tag.
     */
    static Spanned fitCodeToWidth(Spanned source,TextPaint probe,int availableWidth){
        if(!(source instanceof Spannable spannable)||availableWidth<=0)return source;
        for(CodeTagSpan span:spannable.getSpans(0,spannable.length(),CodeTagSpan.class)){
            int start=spannable.getSpanStart(span),end=spannable.getSpanEnd(span);
            if(span.getSize(probe,spannable,start,end,null)<=availableWidth)continue;
            spannable.removeSpan(span);
            spannable.setSpan(span.wrapFallback(),start,end,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return source;
    }
    private static Markwon build(Context context,boolean tables,Consumer<String> linkOpener){
        Markwon.Builder builder=Markwon.builder(context);
        if(tables)builder.usePlugin(TablePlugin.create(context));
        return builder.usePlugin(StrikethroughPlugin.create()).usePlugin(TaskListPlugin.create(context))
            .usePlugin(new AbstractMarkwonPlugin(){
                @Override public void configureConfiguration(MarkwonConfiguration.Builder builder){
                    builder.linkResolver((view,link)->linkOpener.accept(link));
                }
                /** Matches the console's type ramp: mono code chips and a compact heading scale. */
                @Override public void configureTheme(io.noties.markwon.core.MarkwonTheme.Builder builder){
                    float density=context.getResources().getDisplayMetrics().density;
                    float scaled=context.getResources().getDisplayMetrics().scaledDensity;
                    int code=Math.round(12*scaled);
                    builder.codeBackgroundColor(Ui.CODE_BG).codeTextColor(Ui.INK)
                        .codeTypeface(android.graphics.Typeface.MONOSPACE).codeTextSize(code)
                        .codeBlockBackgroundColor(Ui.SOFT).codeBlockTextColor(Ui.INK)
                        .codeBlockTypeface(android.graphics.Typeface.MONOSPACE).codeBlockTextSize(code)
                        .codeBlockMargin(Math.round(10*density))
                        .headingTextSizeMultipliers(new float[]{1.45f,1.3f,1.18f,1.08f,1.02f,1f})
                        .headingBreakHeight(0)
                        .blockQuoteColor(Ui.LINE);
                }
                /**
                 * Inline code gets a rounded tag with a hairline outline. The default Markwon
                 * CodeSpan only paints TextPaint.bgColor, which is a square rectangle and has no
                 * border; replacing its span factory is the only way to keep that chrome local to
                 * inline code (fenced code blocks are untouched).
                 */
                @Override public void configureSpansFactory(MarkwonSpansFactory.Builder builder){
                    float density=context.getResources().getDisplayMetrics().density;
                    int padH=Math.round(4*density),padV=Math.round(1*density),radius=Math.round(4*density),stroke=Math.max(1,Math.round(density));
                    builder.setFactory(Code.class,(configuration,props)->new CodeTagSpan(configuration.theme(),Ui.CODE_BG,Ui.CODE_LINE,padH,padV,radius,stroke));
                }
            }).build();
    }
}
