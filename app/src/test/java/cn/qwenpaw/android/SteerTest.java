package cn.qwenpaw.android;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

/** 追发（steer）的状态、降级与队列拼装逻辑。 */
public class SteerTest {
    private static JSONArray text(String value) {
        return Json.arr(Json.obj("type","text","text",value));
    }

    private static JSONObject steerState(boolean can, String turnId) {
        return Json.obj("can_steer",can,"turn_id",turnId);
    }

    @Test public void steerStateNeedsBothPermissionAndATurn() {
        assertTrue(ChatController.canSteer(steerState(true,"turn-1")));
        assertFalse(ChatController.canSteer(steerState(false,"turn-1")));
        assertFalse("no turn id means nothing to inject into",ChatController.canSteer(steerState(true,"")));
        assertFalse(ChatController.canSteer(null));
    }

    @Test public void steerStatusReachesTheUserRow() {
        Transcript t = new Transcript();
        t.history(new JSONArray().put(Json.obj("id","u1","role","user","content",text("上一句"),
            "metadata",Json.obj("timestamp","2026-12-21T09:00:00+08:00"))));
        t.addUser("steer-1",text("追发一句"),Transcript.Delivery.SENT);
        t.setSteer("steer-1","submitting");

        Transcript.Row steer = lastUser(t);
        assertEquals("submitting",steer.steer);

        t.setSteer("steer-1","accepted");
        assertEquals("accepted",lastUser(t).steer);

        t.setSteer("steer-1","failed","任务已停止");
        Transcript.Row failed = lastUser(t);
        assertEquals("failed",failed.steer);
        assertEquals("任务已停止",failed.steerReason);

        t.setSteer("steer-1","");
        assertEquals("applied clears the badge", "", lastUser(t).steer);
    }

    @Test public void settlingKeepsOnlyFailedSteerBadges() {
        Transcript t = new Transcript();
        t.addUser("a",text("一"),Transcript.Delivery.SENT);
        t.setSteer("a","accepted");
        t.addUser("b",text("二"),Transcript.Delivery.SENT);
        t.setSteer("b","failed","已过期");
        t.addUser("c",text("三"),Transcript.Delivery.SENT);
        t.settleSteer();

        assertEquals("",t.steer("a"));
        assertEquals("failed",t.steer("b"));
        assertEquals("",t.steer("c"));
    }

    @Test public void removingAPendingSteerAlsoDropsItsState() {
        Transcript t = new Transcript();
        t.addUser("s",text("追发"),Transcript.Delivery.SENT);
        t.setSteer("s","submitting");
        assertTrue(t.removeMessage("s"));
        assertEquals(0,t.rows().size());
        assertEquals("",t.steer("s"));
    }

    @Test public void appliedSteerUpdatesTheBubbleInPlace() throws Exception {
        Transcript t = new Transcript();
        t.history(new JSONArray()
            .put(Json.obj("id","u1","role","user","content",text("旧"),"metadata",Json.obj("timestamp","2026-12-21T09:00:00+08:00")))
            .put(Json.obj("id","a1","role","assistant","content",text("回复"),"metadata",Json.obj("timestamp","2026-12-21T09:00:01+08:00"))));
        t.addUser("steer-1",text("追发"),Transcript.Delivery.SENT);
        t.setSteer("steer-1","accepted");

        JSONObject stored = Json.obj("id","srv-9","role","user","content",text("追发"),
            "metadata",Json.obj("timestamp","2026-12-21T09:00:02+08:00",
                "client_message_id","steer-1"));
        t.updateMessage("steer-1",stored);
        t.setSteer("steer-1","");

        List<Transcript.Row> rows = t.rows();
        assertEquals(3,rows.size());
        assertEquals("追发",rows.get(2).text);
        assertEquals("",rows.get(2).steer);
    }

    @Test public void historyReceiptMatchesSteerMetadataKey() {
        Transcript t = new Transcript();
        t.addUser("steer-1",text("追发"),Transcript.Delivery.SENT);
        t.setSteer("steer-1","accepted");
        // Server history carries the same receipt under metadata.client_message_id.
        t.merge(new JSONArray().put(Json.obj("id","srv-9","role","user","content",text("追发"),
            "metadata",Json.obj("timestamp","2026-12-21T09:00:02+08:00","client_message_id","steer-1"))));
        List<Transcript.Row> rows = t.rows();
        assertEquals("merge must not add a duplicate of the steer bubble",1,rows.size());
        assertEquals("steer-1",rows.get(0).messageId);
    }

    @Test public void editingAQueuedMessageKeepsItsAttachments() {
        JSONArray content = new JSONArray();
        content.put(Json.obj("type","text","text","旧文字"));
        content.put(Json.obj("type","image","image_url","https://example/x.png","file_name","x.png"));
        JSONArray edited = ChatController.replaceText(content,"新文字");
        assertEquals(2,edited.length());
        assertEquals("新文字",Json.str(Json.object(edited.opt(0)),"text"));
        assertEquals("image",Json.str(Json.object(edited.opt(1)),"type"));
        // Clearing the text still leaves the attachment so the queued message is not lost.
        JSONArray cleared = ChatController.replaceText(content,"   ");
        assertEquals(1,cleared.length());
        assertEquals("image",Json.str(Json.object(cleared.opt(0)),"type"));
    }

    @Test public void firstTextReadsTheLeadingTextBlock() {
        JSONArray content = new JSONArray();
        content.put(Json.obj("type","image","image_url","u"));
        content.put(Json.obj("type","text","text","说明"));
        assertEquals("说明",ChatController.firstText(content));
    }

    @Test public void streamedSteerMessageFoldsIntoTheOptimisticBubble() {
        Transcript t = new Transcript();
        t.addUser("steer-1",text("哈喽"),Transcript.Delivery.SENT);
        t.setSteer("steer-1","submitting");
        // The server republishes the injected message on the stream under its own id.
        t.accept(Json.obj("object","message","id","msg_srv","role","user","status","completed",
            "content",text("哈喽"),
            "metadata",Json.obj("input_kind","steer","client_message_id","steer-1","append_seq",1)));
        List<Transcript.Row> rows = t.rows();
        assertEquals("the steer message must not appear twice",1,rows.size());
        assertEquals("哈喽",rows.get(0).text);
        assertEquals("steer-1",rows.get(0).messageId);
    }

    @Test public void responseOutputSteerMessageDoesNotDuplicateEither() {
        Transcript t = new Transcript();
        t.addUser("steer-1",text("哈喽"),Transcript.Delivery.SENT);
        t.setSteer("steer-1","submitting");
        JSONObject reply = Json.obj("id","a-1","role","assistant","content",text("老板好"));
        JSONObject steer = Json.obj("id","msg_srv","role","user","content",text("哈喽"),
            "metadata",Json.obj("input_kind","steer","client_message_id","steer-1"));
        t.accept(Json.obj("object","response","status","in_progress","output",Json.arr(reply,steer)));
        int users = 0;
        for (Transcript.Row row : t.rows()) if (row.role.equals("user")) users++;
        assertEquals("only the optimistic steer bubble should exist",1,users);
    }

    private static Transcript.Row lastUser(Transcript t) {
        List<Transcript.Row> rows = t.rows();
        for (int i = rows.size() - 1; i >= 0; i--) if (rows.get(i).role.equals("user")) return rows.get(i);
        throw new AssertionError("no user row");
    }
}
