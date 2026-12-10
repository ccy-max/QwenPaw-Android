package cn.qwenpaw.android;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The streaming fast path must never patch a view it cannot reproduce faithfully. */
public class StreamedTextTest {
    @Test public void growingProseIsPatchedInPlace(){
        assertTrue(StreamedText.canPatch("text","assistant",false,false,false,false,"你好","你好呀，老板"));
    }

    @Test public void emptyFirstTickIsPatchable(){
        // The stream opens with an empty block; the first real delta must not force a rebuild.
        assertTrue(StreamedText.canPatch("text","assistant",false,false,false,false,"","第一段"));
    }

    @Test public void finishedTurnRebuilds(){
        // The finished row gains a copy bar and loses the streaming caret, so the view count changes.
        assertFalse(StreamedText.canPatch("text","assistant",true,false,false,false,"你好","你好呀"));
    }

    @Test public void interruptedAndFailedRebuild(){
        assertFalse(StreamedText.canPatch("text","assistant",false,true,false,false,"a","ab"));
        assertFalse(StreamedText.canPatch("text","assistant",false,false,true,false,"a","ab"));
    }

    @Test public void fencedCodeRebuilds(){
        assertFalse(StreamedText.canPatch("text","assistant",false,false,false,false,"看代码","看代码\n```java\nint a;\n```"));
    }

    @Test public void tableRebuilds(){
        assertFalse(StreamedText.canPatch("text","assistant",false,false,false,false,"表格：","表格：\n| a | b |\n|---|---|"));
    }

    @Test public void flatLiveRowPatchesThroughCodeAndTables(){
        // A live answer rendered as one TextView keeps its shape; fences and tables must not force a
        // rebuild that makes the row blink on every delta.
        assertTrue(StreamedText.canPatch("text","assistant",false,false,false,true,"看代码","看代码\n```java\nint a;\n```"));
        assertTrue(StreamedText.canPatch("text","assistant",false,false,false,true,"表格：","表格：\n| a | b |\n|---|---|"));
        assertFalse(StreamedText.canPatch("text","assistant",false,false,false,true,"第一版","第二版"));
    }

    @Test public void rewrittenTextRebuilds(){
        // A delta that does not extend the previous text means this is a different message.
        assertFalse(StreamedText.canPatch("text","assistant",false,false,false,false,"第一版","第二版"));
    }

    @Test public void toolAndUserRowsNeverPatch(){
        assertFalse(StreamedText.canPatch("tool","assistant",false,false,false,false,"","x"));
        assertFalse(StreamedText.canPatch("thinking","assistant",false,false,false,false,"","x"));
        assertFalse(StreamedText.canPatch("text","user",false,false,false,false,"","x"));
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

    @Test public void intermediateOutputStaysPatchableAcrossTicks(){
        // An intermediate (non-final) assistant text keeps its phase stable while it grows;
        // every delta must be patchable in place, otherwise the block visibly blinks.
        String prior="开关显示";
        for(String delta:new String[]{"开关显示 checked","开关显示 checked=false","开关显示 checked=false，说明","开关显示 checked=false，说明实际情况"}){
            assertTrue(StreamedText.canPatch("text","assistant",false,false,false,false,prior,delta));
            prior=delta;
        }
    }

    @Test public void thinkingTailPatchesAcrossTicks(){
        // A running thinking step streams by extending its text; its two-line preview must be
        // patchable in place or the row rebuild restarts the spinner and the flow looks frozen.
        String prior="分析";
        for(String delta:new String[]{"分析用户","分析用户意","分析用户意图","分析用户意图，逐步","分析用户意图，逐步推理"}){
            assertTrue(StreamedText.canPatchThinking(false,false,false,prior,delta));
            prior=delta;
        }
    }

    @Test public void thinkingFinishedOrRewrittenRebuilds(){
        assertFalse(StreamedText.canPatchThinking(true,false,false,"a","ab"));
        assertFalse(StreamedText.canPatchThinking(false,true,false,"a","ab"));
        assertFalse(StreamedText.canPatchThinking(false,false,true,"a","ab"));
        assertFalse(StreamedText.canPatchThinking(false,false,false,"第二版","第一版"));
    }

    @Test public void thinkingTailShownFromEnd(){
        assertEquals("短文本",MessageAdapter.thinkingTail("短文本"));
        String longText="A".repeat(400);
        String tail=MessageAdapter.thinkingTail(longText);
        assertTrue(tail.startsWith("…")&&tail.length()<longText.length());
    }
}
