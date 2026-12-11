package cn.qwenpaw.android;

import io.noties.markwon.*;
import io.noties.markwon.ext.tables.TablePlugin;
import io.noties.markwon.ext.strikethrough.StrikethroughPlugin;
import io.noties.markwon.ext.tasklist.TaskListPlugin;

/** Shared renderer for chat messages and attachment previews. */
final class ChatMarkdown {
    private ChatMarkdown() {}
    static Markwon create(MainActivity activity){return build(activity,true);}

    /**
     * Renderer for rows that are still streaming. Tables are deliberately left out: Markwon lays a
     * table out as spans, so every appended cell re-flows the whole block — that reflow is the blink
     * seen the moment a table starts arriving. During streaming the pipes stay plain text; the final
     * render (row done) switches back to {@link #create} and formats the real table.
     */
    static Markwon createStream(MainActivity activity){return build(activity,false);}

    private static Markwon build(MainActivity activity,boolean tables){
        Markwon.Builder builder=Markwon.builder(activity);
        if(tables)builder.usePlugin(TablePlugin.create(activity));
        return builder.usePlugin(StrikethroughPlugin.create()).usePlugin(TaskListPlugin.create(activity))
            .usePlugin(new AbstractMarkwonPlugin(){
                @Override public void configureConfiguration(MarkwonConfiguration.Builder builder){
                    builder.linkResolver((view,link)->activity.openLink(link));
                }
                /** Matches the console's type ramp: mono code chips and a compact heading scale. */
                @Override public void configureTheme(io.noties.markwon.core.MarkwonTheme.Builder builder){
                    float density=activity.getResources().getDisplayMetrics().density;
                    float scaled=activity.getResources().getDisplayMetrics().scaledDensity;
                    int code=Math.round(12*scaled);
                    builder.codeBackgroundColor(Ui.SOFT).codeTextColor(Ui.INK)
                        .codeTypeface(android.graphics.Typeface.MONOSPACE).codeTextSize(code)
                        .codeBlockBackgroundColor(Ui.SOFT).codeBlockTextColor(Ui.INK)
                        .codeBlockTypeface(android.graphics.Typeface.MONOSPACE).codeBlockTextSize(code)
                        .codeBlockMargin(Math.round(10*density))
                        .headingTextSizeMultipliers(new float[]{1.45f,1.3f,1.18f,1.08f,1.02f,1f})
                        .blockQuoteColor(Ui.LINE);
                }
            }).build();
    }
}
