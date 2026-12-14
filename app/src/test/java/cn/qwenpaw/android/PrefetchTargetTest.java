package cn.qwenpaw.android;

import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class PrefetchTargetTest {
    private static JSONObject chat(String id,String status){
        return Json.obj("id",id,"name",id,"status",status);
    }

    @Test public void picksTheLastOpenedIdleChat(){
        JSONArray chats=Json.arr(chat("a","idle"),chat("b","idle"),chat("c","running"));
        assertEquals("b",Json.str(ChatController.prefetchTarget(chats,"b"),"id"));
    }

    @Test public void runningLastChatFallsBackToFirstIdle(){
        JSONArray chats=Json.arr(chat("a","idle"),chat("b","running"),chat("c","idle"));
        assertEquals("a",Json.str(ChatController.prefetchTarget(chats,"b"),"id"));
    }

    @Test public void ignoresRunningChatsEntirely(){
        JSONArray chats=Json.arr(chat("a","running"),chat("b","running"));
        assertNull(ChatController.prefetchTarget(chats,"b"));
    }

    @Test public void emptyListHasNoTarget(){
        assertNull(ChatController.prefetchTarget(new JSONArray(),"a"));
    }
}
