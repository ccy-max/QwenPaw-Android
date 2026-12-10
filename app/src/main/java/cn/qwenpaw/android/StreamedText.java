package cn.qwenpaw.android;

import java.util.Objects;

/**
 * Decides whether a streaming answer can be patched into the already-bound prose view.
 *
 * <p>The transcript used to rebuild the row on every stream tick: every view was torn down and the
 * whole markdown string re-parsed. At the render cadence that produced visible lumps — a burst of
 * text, a pause, another burst — because nothing could be updated in between. Reusing the view and
 * only swapping the text keeps the answer flowing smoothly.
 *
 * <p>Reuse is only safe while the shape of the content is stable. A table, a fenced code block or a
 * finished turn changes the view count, so those ticks still rebuild.
 */
final class StreamedText {
    private StreamedText(){}

    /** True when {@code next} can replace {@code previous} inside the same TextView. */
    static boolean canPatch(String kind,String role,boolean done,boolean interrupted,boolean failed,
                            boolean flat,String previous,String next){
        if(!Objects.equals(kind,"text")||!Objects.equals(role,"assistant"))return false;
        if(done||interrupted||failed)return false;
        if(previous==null||next==null)return false;
        // Markdown text only ever grows during streaming, so a shrink means a different message.
        if(!next.startsWith(previous))return false;
        // A live row rendered as one TextView has a stable shape even when it contains a fence or a
        // table, so it can be patched in place. Rebuilding those rows on every delta was the flash:
        // long answers with code blocks tore the whole row down each time the model emitted text.
        return flat||!hasBlockStructure(next);
    }

    /**
     * A running thinking step only shows a two-line tail, so the row shape never changes while it
     * streams. Patching that one TextView avoids rebuilding the row - which used to restart the
     * spinner animation and made reasoning look like it was not flowing at all.
     */
    static boolean canPatchThinking(boolean done,boolean interrupted,boolean failed,
                                    String previous,String next){
        if(done||interrupted||failed)return false;
        if(previous==null||next==null)return false;
        return next.startsWith(previous);
    }

    /** Content whose layout depends on more than one paragraph of flowed text. */
    static boolean hasBlockStructure(String text){
        if(text==null||text.isEmpty())return false;
        if(text.contains("```"))return true;
        return text.contains("\n|")||text.startsWith("|");
    }
}
