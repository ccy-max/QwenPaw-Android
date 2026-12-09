package cn.qwenpaw.android;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.util.*;

import static org.junit.Assert.*;

/** Ordering, clocks and save-mime rules that the transcript depends on. */
public class TranscriptOrderTest {

    private static Transcript.Row row(String id, String kind, String role, int turn) {
        Transcript.Row r = new Transcript.Row(id, kind, role);
        r.turn = turn;
        r.done = true;
        return r;
    }

    /** Agent-sent files used to sit inside the process log; they belong under the final reply. */
    @Test public void agentFileFollowsTheFinalReply() {
        List<Transcript.Row> source = new ArrayList<>();
        Transcript.Row question = row("u1", "text", "user", 0);
        question.text = "导出一下";
        Transcript.Row tool = row("call:t1", "tool", "assistant", 0);
        Transcript.Row file = row("f1", "file", "assistant", 0);
        file.title = "app-debug.apk";
        Transcript.Row answer = row("a1", "text", "assistant", 0);
        answer.text = "已经发给你了";
        source.addAll(List.of(question, tool, file, answer));

        List<Transcript.Row> out = ProcessGroups.project(source, false, new HashMap<>());
        int fileAt = indexOf(out, "f1"), answerAt = indexOf(out, "a1");
        assertTrue("file row should survive projection", fileAt >= 0);
        assertTrue("file should come after the final reply, was " + fileAt + " vs " + answerAt, fileAt > answerAt);
    }

    /** Files without a final reply (interrupted turn) must stay where they are. */
    @Test public void fileStaysWithoutFinalReply() {
        List<Transcript.Row> source = new ArrayList<>();
        source.add(row("u1", "text", "user", 0));
        Transcript.Row file = row("f1", "file", "assistant", 0);
        source.add(file);

        List<Transcript.Row> out = ProcessGroups.project(source, false, new HashMap<>());
        assertTrue(indexOf(out, "f1") >= 0);
    }

    @Test public void messageTimesBecomeRowClocks() {
        Transcript t = new Transcript();
        JSONObject message = Json.obj("id", "m1", "role", "user",
            "metadata", Json.obj("timestamp", "2026-12-09T11:58:05.017248+08:00"),
            "content", Json.arr(Json.obj("type", "text", "text", "早上好")));
        t.history(new JSONArray().put(message));

        long expected = java.time.OffsetDateTime.parse("2026-12-09T11:58:05.017248+08:00")
            .toInstant().toEpochMilli();
        Transcript.Row first = t.rows().get(0);
        assertEquals("user bubble time", expected, first.time);
    }

    @Test public void replyUsesFinishTime() {
        Transcript t = new Transcript();
        JSONObject message = Json.obj("id", "m2", "role", "assistant", "status", "completed",
            "metadata", Json.obj("timestamp", "2026-12-09T16:31:49.759398+08:00",
                "finished_at", "2026-12-09T17:23:31.858745+08:00"),
            "content", Json.arr(Json.obj("type", "text", "text", "做完了")));
        t.history(new JSONArray().put(message));

        long expected = java.time.OffsetDateTime.parse("2026-12-09T17:23:31.858745+08:00")
            .toInstant().toEpochMilli();
        assertEquals("reply time should be the completion time", expected, t.rows().get(0).time);
    }

    /** The document picker keeps the extension only when the MIME type matches it. */
    @Test public void mimeMatchesTheExtension() {
        assertEquals("application/vnd.android.package-archive", MainActivity.mimeFor("app-debug.apk"));
        assertEquals("text/markdown", MainActivity.mimeFor("QwenPaw-对话.md"));
        assertEquals("application/json", MainActivity.mimeFor("data.json"));
    }

    private static int indexOf(List<Transcript.Row> rows, String id) {
        for (int i = 0; i < rows.size(); i++) if (rows.get(i).id.equals(id)) return i;
        return -1;
    }
}
