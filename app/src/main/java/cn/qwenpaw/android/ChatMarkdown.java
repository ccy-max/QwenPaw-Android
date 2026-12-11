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
            }).build();
    }
}
