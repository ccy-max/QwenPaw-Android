package cn.qwenpaw.android;

import org.json.JSONObject;
import org.junit.Test;

import java.time.OffsetDateTime;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class ChatStoreTest {
    @Test public void readsServerTimestampWithOffset() {
        JSONObject message=Json.obj("id","m1","metadata",Json.obj("timestamp","2026-06-30T01:56:58.097000+08:00"));
        assertEquals(OffsetDateTime.parse("2026-06-30T01:56:58.097+08:00").toInstant().toEpochMilli(),
            ChatStore.timestampOf(message));
    }

    @Test public void acceptsLegacyNestedTimestamp() {
        JSONObject message=Json.obj("id","m2","metadata",Json.obj("metadata",Json.obj("timestamp","2026-01-02T03:04:05Z")));
        assertEquals(OffsetDateTime.parse("2026-01-02T03:04:05Z").toInstant().toEpochMilli(),
            ChatStore.timestampOf(message));
    }

    @Test public void fallsBackToNowWithoutTimestamp() {
        long before=System.currentTimeMillis();
        long value=ChatStore.timestampOf(Json.obj("id","m3"));
        assertTrue(value>=before&&value<=System.currentTimeMillis());
    }

    @Test public void messageIdIgnoresVolatileServerId() {
        JSONObject a=Json.obj("id","uuid-1","role","assistant","metadata",Json.obj("timestamp","2026-06-30T01:00:00+08:00"),
            "content",Json.arr(Json.obj("type","text","text","hello")));
        JSONObject b=Json.obj("id","uuid-2","role","assistant","metadata",Json.obj("timestamp","2026-06-30T01:00:00+08:00"),
            "content",Json.arr(Json.obj("type","text","text","hello")));
        assertEquals(ChatStore.messageId(a,0),ChatStore.messageId(b,7));
        JSONObject c=Json.obj("role","assistant","metadata",Json.obj("timestamp","2026-06-30T01:00:01+08:00"),
            "content",Json.arr(Json.obj("type","text","text","bye")));
        assertNotEquals(ChatStore.messageId(a,0),ChatStore.messageId(c,0));
    }

    @Test public void repeatedTimestampGetsAnOccurrenceSuffix() {
        java.util.Map<String,Integer> seen=new java.util.HashMap<>();
        JSONObject m=Json.obj("role","user","metadata",Json.obj("timestamp","2026-06-30T01:00:00+08:00"),"content",Json.arr());
        assertNotEquals(ChatStore.messageId(m,0,seen),ChatStore.messageId(m,1,seen));
    }

    @Test public void messageIdFallsBackToStableHash() {
        JSONObject message=Json.obj("role","assistant","content",Json.arr(Json.obj("text","hello")));
        String first=ChatStore.messageId(message,0);
        String second=ChatStore.messageId(message,9);
        assertEquals(first,second);
        assertNotEquals(first,ChatStore.messageId(Json.obj("role","user","content",Json.arr(Json.obj("text","hello"))),0));
    }

    @Test public void retentionCutoffCountsWholeDays() {
        long now=OffsetDateTime.parse("2026-12-12T00:00:00Z").toInstant().toEpochMilli();
        assertEquals(now-30L*86400000L,ChatStore.cutoff(30,now));
    }
}
