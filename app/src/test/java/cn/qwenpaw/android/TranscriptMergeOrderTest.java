package cn.qwenpaw.android;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

/**
 * A message the user sends while the previous reply is still streaming must not jump behind that
 * reply when the turn settles and the server history is merged back in.
 */
public class TranscriptMergeOrderTest {
    private static JSONObject user(String id, String text, String receipt, String ts) throws Exception {
        JSONObject meta = Json.obj("timestamp", ts);
        if (receipt != null) meta.put("metadata", Json.obj("qwenpaw_client_message_id", receipt));
        return Json.obj("id", id, "role", "user", "content",
            Json.arr(Json.obj("type", "text", "text", text)), "metadata", meta);
    }

    private static JSONObject assistant(String id, String text, String ts) {
        return Json.obj("id", id, "role", "assistant", "status", "completed",
            "content", Json.arr(Json.obj("type", "text", "text", text)),
            "metadata", Json.obj("timestamp", ts, "finished_at", ts));
    }

    private static List<String> texts(Transcript t) {
        List<String> out = new ArrayList<>();
        for (Transcript.Row r : t.rows()) out.add(r.role + ":" + r.text);
        return out;
    }

    @Test public void settledUserMessageStaysBeforeTheReplyItTriggered() throws Exception {
        Transcript t = new Transcript();
        t.history(new JSONArray().put(assistant("a1", "上一轮回复", "2026-12-20T18:20:00+08:00")));
        t.beginTurn();
        t.addUser("receipt-1", Json.arr(Json.obj("type", "text", "text", "这一次可以了")));
        // The reply streams in while the server has not yet stored the user message under its id.
        t.accept(Json.obj("object", "message", "id", "srv-c", "role", "assistant", "status", "in_progress",
            "content", Json.arr(Json.obj("type", "text", "text", "好，那就以 1.2.27 为基准版本"))));
        // Turn settles: server history now carries the stored user message with the client receipt.
        t.merge(new JSONArray()
            .put(assistant("a1", "上一轮回复", "2026-12-20T18:20:00+08:00"))
            .put(user("srv-u", "这一次可以了", "receipt-1", "2026-12-20T18:22:00+08:00"))
            .put(assistant("srv-c", "好，那就以 1.2.27 为基准版本", "2026-12-20T18:23:00+08:00")));
        t.finish(false);

        assertEquals(List.of("assistant:上一轮回复", "user:这一次可以了", "assistant:好，那就以 1.2.27 为基准版本"),
            texts(t));
    }

    @Test public void regeneratedAssistantIdsDoNotReshuffleTheTranscript() throws Exception {
        Transcript t = new Transcript();
        t.history(new JSONArray()
            .put(user("u1", "问一句", null, "2026-12-20T18:20:00+08:00"))
            .put(assistant("a-old", "答一句", "2026-12-20T18:20:00+08:00")));
        // The server rewrites the top-level id on read, so the merge arrives with a fresh id but
        // the same timestamp and role.
        t.merge(new JSONArray()
            .put(user("u1-new", "问一句", null, "2026-12-20T18:20:00+08:00"))
            .put(assistant("a-new", "答一句", "2026-12-20T18:20:00+08:00")));
        assertEquals(List.of("user:问一句", "assistant:答一句"), texts(t));
    }
}
