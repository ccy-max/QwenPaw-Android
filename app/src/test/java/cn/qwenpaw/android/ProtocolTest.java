package cn.qwenpaw.android;

import org.junit.Test;
import static org.junit.Assert.*;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public class ProtocolTest {
    @Test public void sseCommentsCrlfMultilineAndDone() throws Exception {
        List<String> events=new ArrayList<>();SseReader.read(new StringReader("\uFEFF: heartbeat\r\nevent: message\r\ndata: first\r\ndata: second\r\n\r\ndata: [DONE]\n\ndata: ignored\n\n"),events::add);
        assertEquals(List.of("first\nsecond"),events);
    }
    @Test public void sseFlushesFinalUnterminatedFrame() throws Exception {
        List<String> events=new ArrayList<>();SseReader.read(new StringReader("data: 最后一帧"),events::add);assertEquals(List.of("最后一帧"),events);
    }
    @Test public void sseIgnoresHeartbeatOnly() throws Exception {List<String> e=new ArrayList<>();SseReader.read(new StringReader(": ping\n\n"),e::add);assertTrue(e.isEmpty());}
    @Test public void acceptsDomainAndPortWithPrefix(){assertEquals("https://example.com:8443/paw",ServerAddress.create("https","example.com","8443","/paw/"));}
    @Test public void acceptsIpv6(){assertEquals("http://[::1]:8088",ServerAddress.create("http","::1","8088",""));}
    @Test(expected=IllegalArgumentException.class) public void rejectsEmbeddedCredentials(){ServerAddress.create("https","user@evil.example","","");}
    @Test(expected=IllegalArgumentException.class) public void rejectsHostPath(){ServerAddress.create("https","example.com/api","","");}
    @Test(expected=IllegalArgumentException.class) public void rejectsZeroPort(){ServerAddress.create("http","localhost","0","");}
    @Test(expected=IllegalArgumentException.class) public void rejectsOutOfRangePort(){ServerAddress.create("http","localhost","65536","");}
    @Test(expected=IllegalArgumentException.class) public void rejectsTraversalPrefix(){ServerAddress.create("https","example.com","","../api");}
    @Test public void originRequiresSchemeHostAndPort(){
        okhttp3.HttpUrl base=okhttp3.HttpUrl.get("https://example.com");
        assertTrue(ApiClient.sameOrigin(base,okhttp3.HttpUrl.get("https://example.com/a")));
        assertFalse(ApiClient.sameOrigin(base,okhttp3.HttpUrl.get("http://example.com/a")));
        assertFalse(ApiClient.sameOrigin(base,okhttp3.HttpUrl.get("https://example.com:8443/a")));
        assertFalse(ApiClient.sameOrigin(base,okhttp3.HttpUrl.get("https://example.com.evil/a")));
    }
    private JSONObject delta(long sequence,String value){return Json.obj("object","content","type","text","msg_id","a","index",0,"delta",true,"text",value,"sequence_number",sequence);}
    @Test public void replayDeltasAreDeduplicated(){Transcript t=new Transcript();t.accept(delta(1,"你"));t.accept(delta(2,"好"));t.accept(delta(1,"你"));assertEquals("你好",t.rows().get(0).text);}
    @Test public void deltaPatchesRowsInPlace(){
        Transcript t=new Transcript();t.accept(delta(1,"你"));List<Transcript.Row> first=t.rows();Transcript.Row before=first.get(0);t.accept(delta(2,"好"));
        List<Transcript.Row> second=t.rows();
        assertSame(first,second);assertEquals("你好",second.get(0).text);assertNotSame(before,second.get(0));
    }
    @Test public void deliveryStateOnlyInvalidatesWhenItChanges(){
        Transcript t=new Transcript();t.addUser("u",Json.arr(Json.obj("type","text","text","hi")),Transcript.Delivery.PENDING);
        int before=t.revision();t.markDelivery("u",Transcript.Delivery.SENT);int sent=t.revision();
        assertTrue(sent>before);
        t.markDelivery("u",Transcript.Delivery.SENT);
        assertEquals(sent,t.revision());
    }
    @Test public void snapshotReplacesAccumulatedDelta(){Transcript t=new Transcript();t.accept(delta(1,"hello"));t.accept(Json.obj("object","message","id","a","role","assistant","content",Json.arr(Json.obj("type","text","text","hello world")),"status","completed"));assertEquals(1,t.rows().size());assertEquals("hello world",t.rows().get(0).text);}
    @Test public void nestedToolArgumentsAreAccumulated(){
        Transcript t=new Transcript();t.accept(Json.obj("object","message","id","m","type","plugin_call","role","assistant","content",new JSONArray()));
        t.accept(Json.obj("object","content","msg_id","m","index",0,"type","data","delta",true,"data",Json.obj("call_id","c","name","write_file","arguments","{\"x\":")));
        t.accept(Json.obj("object","content","msg_id","m","index",0,"type","data","delta",true,"data",Json.obj("arguments","1}")));
        assertEquals("{\"x\":1}",t.rows().get(0).params);assertEquals("write_file",t.rows().get(0).title);
    }
    @Test public void toolOutputPairsAcrossMessagesAndFilesStaySeparate(){
        Transcript t=new Transcript();t.history(Json.arr(
            Json.obj("id","call","type","plugin_call","role","assistant","content",Json.arr(Json.obj("type","data","data",Json.obj("call_id","shared","name","send_file_to_user","arguments","{}")))),
            Json.obj("id","output","type","plugin_call_output","role","assistant","content",Json.arr(Json.obj("type","data","data",Json.obj("call_id","shared","output","[{\"type\":\"data\",\"source\":{\"type\":\"url\",\"url\":\"file:///tmp/a.txt\"},\"name\":\"a.txt\"}]"))))
        ));assertEquals(2,t.rows().size());assertEquals("plugin",t.rows().get(0).kind);assertTrue(t.rows().get(0).done);assertEquals("file",t.rows().get(1).kind);assertEquals("a.txt",t.rows().get(1).title);
    }
    @Test public void viewImageOutputDoesNotCreateADuplicateFileRow(){
        Transcript t=new Transcript();t.history(Json.arr(
            Json.obj("id","u","role","user","content","看这张图"),
            Json.obj("id","call","type","plugin_call","role","assistant","status","completed","content",Json.arr(
                Json.obj("type","data","data",Json.obj("call_id","c1","name","view_image","arguments","{\"image_path\":\"/tmp/shot.png\"}")))),
            Json.obj("id","out","type","plugin_call_output","role","tool","status","completed","content",Json.arr(
                Json.obj("type","data","data",Json.obj("call_id","c1","name","view_image",
                    "output","[{\"type\":\"image\",\"source\":{\"type\":\"base64\",\"media_type\":\"image/png\",\"data\":\"AAAA\"}}]"))))
        ));
        List<Transcript.Row> rows=t.rows();
        assertEquals(2,rows.size());
        assertEquals("plugin",rows.get(1).kind);
        assertEquals("view_image",rows.get(1).title);
        assertTrue("the inline tool preview owns the image",rows.stream().noneMatch(r->r.kind.equals("file")));
    }
    @Test public void pluginAndComponentCallsKeepTheirKinds(){
        Transcript t=new Transcript();t.history(Json.arr(
            Json.obj("id","q","role","user","content","go"),
            Json.obj("id","p","type","plugin_call","content",Json.arr(Json.obj("type","data","data",Json.obj("call_id","p1","name","execute_shell_command","arguments","{}")))),
            Json.obj("id","po","type","plugin_call_output","content",Json.arr(Json.obj("type","data","data",Json.obj("call_id","p1","output","done")))),
            Json.obj("id","c","type","component_call","content",Json.arr(Json.obj("type","data","data",Json.obj("call_id","c1","name","my_component","arguments","{}")))),
            Json.obj("id","co","type","component_call_output","content",Json.arr(Json.obj("type","data","data",Json.obj("call_id","c1","output","ok"))))
        ));
        List<Transcript.Row> rows=t.rows();
        assertEquals("plugin",rows.get(1).kind);assertEquals("execute_shell_command",rows.get(1).title);assertEquals("done",rows.get(1).text);assertFalse(rows.get(1).raw.isEmpty());
        assertEquals("component",rows.get(2).kind);assertEquals("my_component",rows.get(2).title);assertEquals("ok",rows.get(2).text);
    }

    @Test public void reasoningEnvelopeCreatesCollapsibleRow(){Transcript t=new Transcript();t.history(Json.arr(Json.obj("id","a","type","reasoning","role","assistant","status","completed","content",Json.arr(Json.obj("type","text","text","thinking")))));assertEquals("thinking",t.rows().get(0).kind);assertTrue(t.rows().get(0).done);}
    @Test public void olderHistoryPagePrependsAndDropsBoundaryDuplicate(){
        Transcript t=new Transcript();
        t.history(Json.arr(message("u2","user","second"),message("a2","assistant","answer two")));
        t.prepend(Json.arr(message("u1","user","first"),message("a1","assistant","answer one"),message("u2","user","second")));
        List<Transcript.Row> rows=t.rows();
        assertEquals("first",rows.get(0).text);
        assertEquals(2,rows.stream().filter(r->r.role.equals("user")).count());
        assertEquals("second",rows.stream().filter(r->r.role.equals("user")).skip(1).findFirst().orElseThrow().text);
    }
    @Test public void prependKeepsDistinctAssistantMessagesSharingTheTurnTimestamp(){
        String ts="2026-12-18T00:00:00+00:00";
        Transcript t=new Transcript();
        t.history(Json.arr(Json.obj("id","a2","role","assistant","metadata",Json.obj("timestamp",ts),"content","second")));
        t.prepend(Json.arr(Json.obj("id","a1","role","assistant","metadata",Json.obj("timestamp",ts),"content","first")));
        List<Transcript.Row> rows=t.rows();
        assertEquals(2,rows.size());
        assertEquals("first",rows.get(0).text);
        assertEquals("second",rows.get(1).text);
    }
    @Test public void latestPageMergesWithoutLosingOlderRows(){
        Transcript t=new Transcript();
        t.history(Json.arr(message("u1","user","first"),message("a1","assistant","old answer")));
        t.merge(Json.arr(message("a1","assistant","fresh answer"),message("a2","assistant","new answer")));
        List<Transcript.Row> rows=t.rows();
        assertEquals("first",rows.get(0).text);
        assertEquals("fresh answer",rows.get(1).text);
        assertEquals("new answer",rows.get(2).text);
    }
    private JSONObject message(String id,String role,String text){return Json.obj("id",id,"role",role,"content",Json.arr(Json.obj("type","text","text",text)));}
    @Test public void assistantReplyHidesHeadlineAndHorizontalRules(){
        String text="正文\n\n---\n\n第二段\n\n| a | b |\n| --- | --- |\n| 1 | 2 |\n\n⟦ 任务｜状态：完成｜锚点：x ⟧";
        String clean=Transcript.cleanReply(text,"assistant");
        assertFalse(clean.contains("\n---\n"));
        assertFalse(clean.contains("⟦"));
        assertTrue(clean.contains("| --- | --- |"));
        assertTrue(clean.contains("第二段"));
        assertEquals(text,Transcript.cleanReply(text,"user"));
    }
    @Test public void horizontalRulesInsideCodeFenceStay(){
        String text="```\n---\n```";
        assertTrue(Transcript.cleanReply(text,"assistant").contains("---"));
    }
    @Test public void indicesAreBounded(){Transcript t=new Transcript();JSONObject d=delta(1,"x");Json.put(d,"index",Integer.MAX_VALUE);t.accept(d);assertFalse(t.error.isEmpty());}
    @Test public void sequenceNumbersResetBetweenTurns(){Transcript t=new Transcript();t.accept(delta(1,"a"));t.beginTurn();t.accept(delta(1,"b"));assertEquals("ab",t.rows().get(0).text);}
    private JSONArray syntheticMessages(){return Json.arr(
        Json.obj("id","question","role","user","status","completed","content",Json.arr(Json.obj("type","text","text","Draw a flowchart"))),
        Json.obj("id","call","type","plugin_call","role","assistant","status","completed","content",Json.arr(Json.obj("type","data","data",Json.obj("call_id","one","name","example_tool","arguments","{}")))),
        Json.obj("id","output","type","plugin_call_output","role","assistant","status","completed","content",Json.arr(Json.obj("type","data","data",Json.obj("call_id","one","output","[{\"type\":\"text\",\"text\":\"done\"}]")))),
        Json.obj("id","answer","role","assistant","status","completed","content",Json.arr(Json.obj("type","text","text","```mermaid\\ngraph TD; A-->B\\n```")))
    );}
    @Test public void syntheticStreamRendersMermaidAndTool(){
        Transcript t=new Transcript();t.accept(Json.obj("object","response","status","completed","output",syntheticMessages()));
        assertTrue(t.terminal);assertEquals(1,t.rows().stream().filter(r->r.kind.equals("plugin")).count());assertTrue(t.rows().stream().anyMatch(r->r.text.contains("```mermaid")));
    }
    @Test public void syntheticHistoryAndStreamHaveEquivalentVisibleContent(){
        Transcript stream=new Transcript(),history=new Transcript();JSONArray messages=syntheticMessages();stream.accept(Json.obj("object","response","status","completed","output",messages));history.history(messages);
        List<String> left=new ArrayList<>(),right=new ArrayList<>();for(Transcript.Row r:stream.rows())if(!r.role.equals("user"))left.add(r.kind+":"+r.text+":"+r.url);for(Transcript.Row r:history.rows())if(!r.role.equals("user"))right.add(r.kind+":"+r.text+":"+r.url);assertEquals(right,left);
    }

    @Test public void replayOverflowRequestsHistoryResyncInsteadOfErrorRow(){
        Transcript t=new Transcript();
        t.accept(Json.obj("type","reconnect_required","reason","buffer_overflow"));
        assertTrue(t.resyncRequired);assertTrue("overflow is not a generation error",t.error.isEmpty());
        assertTrue(t.consumeResyncRequired());assertFalse(t.resyncRequired);assertFalse(t.consumeResyncRequired());
        t.accept(Json.obj("error","Live replay exceeded its capacity. Persisted history remains available after the run finishes."));
        assertTrue(t.resyncRequired);assertTrue(t.error.isEmpty());
    }
    @Test public void runningReplayInterleavesWithSteerMessagesByTranscriptPosition(){
        Transcript t=new Transcript();
        t.history(Json.arr(
            Json.obj("id","u0","role","user","status","completed","content",Json.arr(Json.obj("type","text","text","start")),
                "metadata",Json.obj("qwenpaw_transcript_position",Json.obj("turn_id","turn-1","ordinal",0))),
            Json.obj("id","u1","role","user","status","completed","content",Json.arr(Json.obj("type","text","text","steer")),
                "metadata",Json.obj("qwenpaw_transcript_position",Json.obj("turn_id","turn-1","ordinal",2)))
        ));
        t.resumeTurn();
        t.accept(Json.obj("id","a1","object","message","role","assistant","type","message","status","completed",
            "content",Json.arr(Json.obj("type","text","text","reply")),
            "metadata",Json.obj("qwenpaw_transcript_position",Json.obj("turn_id","turn-1","ordinal",1))));
        List<String> texts=new ArrayList<>();for(Transcript.Row r:t.rows())texts.add(r.text);
        assertEquals(List.of("start","reply","steer"),texts);
    }
    @Test public void attachmentNamePercentEncodingIsDecoded(){
        assertEquals("车辆管理测试用例.md",Transcript.decodeFileName("%E8%BD%A6%E8%BE%86%E7%AE%A1%E7%90%86%E6%B5%8B%E8%AF%95%E7%94%A8%E4%BE%8B.md"));
        assertEquals("a+b.txt",Transcript.decodeFileName("a+b.txt"));
        assertEquals("100% done.md",Transcript.decodeFileName("100%25 done.md"));
        assertEquals("100%_报告.md",Transcript.decodeFileName("100%_%E6%8A%A5%E5%91%8A.md"));
    }
    @Test public void rowsExposeTranscriptTurnIdForFork(){
        Transcript t=new Transcript();
        t.history(Json.arr(
            Json.obj("id","u0","role","user","status","completed","content",Json.arr(Json.obj("type","text","text","hi")),
                "metadata",Json.obj("qwenpaw_transcript_position",Json.obj("turn_id","turn-42","ordinal",0))),
            Json.obj("id","a0","role","assistant","status","completed","content",Json.arr(Json.obj("type","text","text","done")),
                "metadata",Json.obj("qwenpaw_transcript_position",Json.obj("turn_id","turn-42","ordinal",0)))
        ));
        List<Transcript.Row> rows=t.rows();
        assertEquals("turn-42",rows.get(0).turnId);
        assertEquals("turn-42",rows.get(1).turnId);
        Transcript.Row copy=rows.get(1).copy();
        assertEquals("turn-42",copy.turnId);
        assertTrue(rows.get(1).signature().contains("turn-42"));
    }
}
