package cn.qwenpaw.android;

import org.json.*;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

/** Attachment rows must always carry a usable name, even when the server sends an empty one. */
public class AttachmentRowTest {
    private static JSONObject call(String id,String name) {
        return Json.obj("object","message","id","call-"+id,"type","plugin_call","role","assistant",
            "status","completed","content",
            Json.arr(Json.obj("type","data","data",Json.obj("call_id",id,"name",name,"arguments","{}"))));
    }
    private static JSONObject output(String id,String payload) {
        return Json.obj("object","message","id","output-"+id,"type","plugin_call_output","role","assistant",
            "status","completed","content",
            Json.arr(Json.obj("type","data","data",Json.obj("call_id",id,"state","success","output",payload))));
    }
    private static String payload(String name) {
        return Json.text(Json.arr(Json.obj("type","data","id","f1",
            "source",Json.obj("type","url","url","file:///tmp/out/app-debug.apk",
                "media_type","application/vnd.android.package-archive"),
            "name",name)));
    }
    private static Transcript.Row fileRow(Transcript t) {
        return t.rows().stream().filter(r->r.kind.equals("file")).findFirst().orElseThrow();
    }

    @Test public void attachmentKeepsTheNameTheServerSent() {
        Transcript t=new Transcript();
        t.addUser("u",new JSONArray());
        t.accept(call("send","send_file_to_user"));
        t.accept(output("send",payload("app-debug.apk")));
        assertEquals("app-debug.apk",fileRow(t).title);
    }

    /** An empty name used to win over the fallback and render a nameless file card. */
    @Test public void blankAttachmentNameFallsBackToTheUrlBasename() {
        Transcript t=new Transcript();
        t.addUser("u",new JSONArray());
        t.accept(call("send","send_file_to_user"));
        t.accept(output("send",payload("")));
        String title=fileRow(t).title;
        assertFalse("title should never be blank",title==null||title.isBlank());
        assertTrue("expected the url basename, got "+title,title.endsWith("app-debug.apk"));
    }
}
