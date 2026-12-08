package cn.qwenpaw.android;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The streaming fast path must never patch a view it cannot reproduce faithfully. */
public class StreamedTextTest {
    @Test public void growingProseIsPatchedInPlace(){
        assertTrue(StreamedText.canPatch("text","assistant",false,false,false,"你好","你好呀，老板"));
    }

    @Test public void emptyFirstTickIsPatchable(){
        // The stream opens with an empty block; the first real delta must not force a rebuild.
        assertTrue(StreamedText.canPatch("text","assistant",false,false,false,"","第一段"));
    }

    @Test public void finishedTurnRebuilds(){
        // The finished row gains a copy bar and loses the streaming caret, so the view count changes.
        assertFalse(StreamedText.canPatch("text","assistant",true,false,false,"你好","你好呀"));
    }

    @Test public void interruptedAndFailedRebuild(){
        assertFalse(StreamedText.canPatch("text","assistant",false,true,false,"a","ab"));
        assertFalse(StreamedText.canPatch("text","assistant",false,false,true,"a","ab"));
    }

    @Test public void fencedCodeRebuilds(){
        assertFalse(StreamedText.canPatch("text","assistant",false,false,false,"看代码","看代码\n```java\nint a;\n```"));
    }

    @Test public void tableRebuilds(){
        assertFalse(StreamedText.canPatch("text","assistant",false,false,false,"表格：","表格：\n| a | b |\n|---|---|"));
    }

    @Test public void rewrittenTextRebuilds(){
        // A delta that does not extend the previous text means this is a different message.
        assertFalse(StreamedText.canPatch("text","assistant",false,false,false,"第一版","第二版"));
    }

    @Test public void toolAndUserRowsNeverPatch(){
        assertFalse(StreamedText.canPatch("tool","assistant",false,false,false,"","x"));
        assertFalse(StreamedText.canPatch("thinking","assistant",false,false,false,"","x"));
        assertFalse(StreamedText.canPatch("text","user",false,false,false,"","x"));
    }

    @Test public void blockStructureDetection(){
        assertFalse(StreamedText.hasBlockStructure("普通一段话"));
        assertFalse(StreamedText.hasBlockStructure(null));
        assertTrue(StreamedText.hasBlockStructure("```\ncode\n```"));
        assertTrue(StreamedText.hasBlockStructure("| a | b |\n|---|---|"));
        // A stray pipe mid-sentence is prose, not a table.
        assertFalse(StreamedText.hasBlockStructure("用 | 符号连接"));
    }

    @Test public void tableAtStartIsDetected(){
        assertTrue(StreamedText.hasBlockStructure("| a | b |"));
    }
}
