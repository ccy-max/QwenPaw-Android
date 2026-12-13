package cn.qwenpaw.android;

import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.*;

/** Tool rows must read like the console: a human label, and no false "已中断" while work continues. */
public class ToolRowLabelTest {
    private static Transcript.Row row(String name, String params) {
        Transcript.Row r = new Transcript.Row("call:x", "tool", "assistant");
        r.title = name;
        r.params = params;
        r.done = true;
        return r;
    }

    @Test public void explicitTitleWins(){
        Transcript.Row r=row("execute_shell_command","{\"command\":\"gradle assembleDebug\",\"title\":\"修正 field 调用并编译\"}");
        assertEquals("修正 field 调用并编译",ToolCardClassifier.label(r));
    }

    @Test public void shellFallsBackToTheToolName(){
        Transcript.Row r=row("execute_shell_command","{\"command\":\"ls -la\"}");
        assertEquals("执行 execute_shell_command",ToolCardClassifier.label(r));
    }

    @Test public void longToolNamesKeepBothEnds(){
        String name="mcp__aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa__tail";
        String label=ToolCardClassifier.label(row(name,"{}"));
        assertTrue(label.startsWith("执行 mcp__"));
        assertTrue(label.contains("…"));
        assertTrue(label.endsWith("tail"));
    }

    @Test public void filesKeepTheirToolName(){
        assertEquals("执行 read_file",ToolCardClassifier.label(row("read_file","{\"path\":\"/a/b/core.js\"}")));
        assertEquals("执行 edit_file",ToolCardClassifier.label(row("edit_file","{\"path\":\"/a/views-assets.js\"}")));
    }

    @Test public void mediaAndSearchToolsKeepTheirToolName(){
        assertEquals("执行 view_image",ToolCardClassifier.label(row("view_image","{\"image_path\":\"/tmp/shot.png\"}")));
        assertEquals("执行 desktop_screenshot",ToolCardClassifier.label(row("desktop_screenshot","{}")));
        assertEquals("执行 grep_search",ToolCardClassifier.label(row("grep_search","{\"pattern\":\"TODO\"}")));
    }

    @Test public void unknownToolsKeepTheirName(){
        assertEquals("执行 some_plugin_tool",ToolCardClassifier.label(row("some_plugin_tool","{\"a\":1}")));
    }

    /**
     * Regression: a completed model response mid-turn sets terminal, but the agent is still working.
     * Unfinished tool rows must not be reported as interrupted while the stream is open.
     */
    @Test public void runningToolsAreNotMarkedInterruptedMidTurn(){
        Transcript t=new Transcript();
        t.beginTurn();
        t.accept(Json.obj("object","message","id","m","role","assistant","content",
            Json.arr(Json.obj("type","tool_call","id","call:x","function",Json.obj("name","execute_shell_command","arguments","{\"command\":\"ls\"}")))));
        // The model's step response completes while the tool keeps running.
        t.accept(Json.obj("object","response","status","completed","output",new org.json.JSONArray()));
        Transcript.Row tool=t.rows().stream().filter(r->r.kind.equals("tool")).findFirst().orElseThrow();
        assertFalse("running tool must not be interrupted",tool.interrupted);
        assertFalse("running tool must not look finished",tool.done);
    }

    @Test public void toolsStillCloseOutWhenTheStreamEnds(){
        Transcript t=new Transcript();
        t.beginTurn();
        t.accept(Json.obj("object","message","id","m","role","assistant","content",
            Json.arr(Json.obj("type","tool_call","id","call:x","function",Json.obj("name","execute_shell_command","arguments","{\"command\":\"ls\"}")))));
        t.finish(false);
        Transcript.Row tool=t.rows().stream().filter(r->r.kind.equals("tool")).findFirst().orElseThrow();
        assertTrue(tool.done);
        assertTrue(tool.interrupted);
    }
}
