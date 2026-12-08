package cn.qwenpaw.android;

import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.*;

/** Guards the UI fixes that came out of on-device review. */
public class UiRegressionsTest {

    /** Item 1: a session with cache figures but no context estimate must still show its rate. */
    @Test public void cacheRateDoesNotDependOnContextEstimate(){
        UsageSnapshot s=UsageSnapshot.parse(Json.obj(
            "usage",Json.obj("session_cache_observed",true,"session_cache_hit_rate",66.5,
                "session_cache_read_tokens",665,"session_cache_eligible_input_tokens",1000)));
        assertNotNull(s);
        assertTrue("cache must be reported without a context estimate",s.hasCache());
        assertEquals(66.5,s.cachePercent(),0.001);
        assertFalse("context is genuinely unknown here",s.hasContext());
    }

    /** Item 1: "observed but nothing eligible" is unknown, not a 0% hit rate. */
    @Test public void emptyCacheIsUnknownRatherThanZero(){
        UsageSnapshot s=UsageSnapshot.parse(Json.obj(
            "usage",Json.obj("session_cache_observed",true,"session_cache_hit_rate",JSONObject.NULL,
                "session_cache_read_tokens",0,"session_cache_eligible_input_tokens",0)));
        assertNotNull(s);
        assertFalse(s.hasCache());
        assertTrue(Double.isNaN(s.cachePercent()));
    }

    /** Item 1: a rate is derived when the server only sends the counters. */
    @Test public void cacheRateFallsBackToCounters(){
        UsageSnapshot s=UsageSnapshot.parse(Json.obj(
            "usage",Json.obj("session_cache_observed",true,
                "session_cache_read_tokens",250,"session_cache_eligible_input_tokens",1000)));
        assertNotNull(s);
        assertTrue(s.hasCache());
        assertEquals(25.0,s.cachePercent(),0.001);
    }

    /** Item 2: the collapsed thinking preview follows the newest text, not the oldest. */
    @Test public void thinkingPreviewFollowsTheTail(){
        StringBuilder long0=new StringBuilder();
        for(int i=0;i<200;i++)long0.append("step").append(i).append(' ');
        String tail=MessageAdapter.thinkingTail(long0.toString());
        assertTrue(tail.startsWith("…"));
        assertTrue(tail.length()<long0.length());
        assertTrue("newest reasoning must survive the cut",tail.contains("step199"));
        assertFalse(tail.contains("step0 "));
        assertEquals("short text is shown whole","简短思考",MessageAdapter.thinkingTail("简短思考"));
        assertEquals("",MessageAdapter.thinkingTail(null));
    }

    /** Item 7: an uploaded picture is tagged so the bubble can draw a thumbnail. */
    @Test public void uploadedImageKeepsItsMediaType(){
        Transcript t=new Transcript();
        t.addUser("u1",Json.arr(
            Json.obj("type","image","image_url","/tmp/shot.png","file_name","shot.png")));
        Transcript.Row image=t.rows().stream().filter(r->r.kind.equals("file")).findFirst().orElseThrow();
        assertEquals("image",image.mediaType);
        assertEquals("/tmp/shot.png",image.url);
        assertEquals("shot.png",image.title);
    }

    /** Item 7: a non-picture attachment must stay a plain file row. */
    @Test public void uploadedFileIsNotTreatedAsPicture(){
        Transcript t=new Transcript();
        t.addUser("u1",Json.arr(
            Json.obj("type","file","file_url","/tmp/report.pdf","file_name","report.pdf")));
        Transcript.Row file=t.rows().stream().filter(r->r.kind.equals("file")).findFirst().orElseThrow();
        assertEquals("",file.mediaType);
        assertEquals("report.pdf",file.title);
    }

    /**
     * Regression: reopening a chat that is still running must not retire its live turn, or every
     * in-flight tool showed 已中断 while the desktop console still showed 执行中.
     */
    @Test public void resumingARunningChatKeepsItsTurnOpen(){
        Transcript t=new Transcript();
        t.history(Json.arr(Json.obj("id","u1","role","user","content",Json.arr(Json.obj("type","text","text","hi"))),
            Json.obj("id","a1","role","assistant","content",Json.arr(
                Json.obj("type","tool_call","id","call:x","name","execute_shell_command","state","finished")))));
        // Reconnect path: the turn is still streaming server-side.
        t.resumeTurn();
        Transcript.Row tool=t.rows().stream().filter(r->r.kind.equals("tool")).findFirst().orElseThrow();
        assertFalse("a live tool must not be reported as interrupted",tool.interrupted);
        assertFalse(tool.done);
    }

    /** A genuinely cancelled turn still marks its unfinished rows as interrupted. */
    @Test public void cancelledTurnStillMarksInterrupted(){
        Transcript t=new Transcript();
        t.history(Json.arr(Json.obj("id","u1","role","user","content",Json.arr(Json.obj("type","text","text","hi"))),
            Json.obj("id","a1","role","assistant","content",Json.arr(
                Json.obj("type","tool_call","id","call:x","name","execute_shell_command","state","finished")))));
        t.beginTurn();
        t.finish(true);
        Transcript.Row tool=t.rows().stream().filter(r->r.kind.equals("tool")).findFirst().orElseThrow();
        assertTrue(tool.done);
        assertTrue(tool.interrupted);
    }

    /** Item 2: an unfinished reasoning block is "running", so the two-line preview applies. */
    @Test public void unfinishedReasoningIsStillRunning(){
        Transcript t=new Transcript();
        t.addUser("u1",Json.arr(Json.obj("type","text","text","hi")));
        t.accept(Json.obj("object","message","id","a1","role","assistant","content",
            Json.arr(Json.obj("type","thinking","thinking","still reasoning","finished_at",JSONObject.NULL))));
        Transcript.Row thought=t.rows().stream().filter(r->r.kind.equals("thinking")).findFirst().orElseThrow();
        assertFalse("unfinished reasoning must not look done",thought.done);

        Transcript done=new Transcript();
        done.addUser("u1",Json.arr(Json.obj("type","text","text","hi")));
        done.accept(Json.obj("object","message","id","a2","role","assistant","content",
            Json.arr(Json.obj("type","thinking","thinking","done","finished_at","2026-12-08T22:00:00"))));
        Transcript.Row finished=done.rows().stream().filter(r->r.kind.equals("thinking")).findFirst().orElseThrow();
        assertTrue("a finished reasoning block is done",finished.done);
    }

    /** Item 7: history re-serialises a stored picture as an inline data URI; that must be a picture row. */
    @Test public void historyBase64ImageBecomesPictureRow(){
        Transcript t=new Transcript();
        t.history(Json.arr(Json.obj("id","u1","role","user","content",Json.arr(
            Json.obj("type","data","source",Json.obj("type","base64","media_type","image/png","data","iVBORw0KGgo="))))));
        Transcript.Row row=t.rows().stream().filter(r->r.kind.equals("file")).findFirst().orElseThrow();
        assertEquals("image",row.mediaType);
        assertTrue("inline bytes must be kept as a data URI",row.url.startsWith("data:image/png;base64,"));
        assertFalse("the row needs a real name, not a data-uri fragment",row.title.startsWith("data:"));
    }
}
