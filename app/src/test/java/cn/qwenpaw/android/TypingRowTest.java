package cn.qwenpaw.android;

import org.junit.Test;

import java.util.HashMap;
import java.util.List;

import static org.junit.Assert.*;

public class TypingRowTest {
    private Transcript.Row user() {
        Transcript.Row row = new Transcript.Row("u1", "text", "user");
        row.text = "hi"; row.turn = 0; row.done = true;
        return row;
    }

    @Test public void runningTurnWithoutOutputShowsTypingRow() {
        List<Transcript.Row> out = ProcessGroups.project(List.of(user()), true, new HashMap<>());
        assertEquals("typing", out.get(out.size() - 1).kind);
    }

    @Test public void noTypingRowOnceAssistantOutputArrives() {
        Transcript.Row reply = new Transcript.Row("a1", "text", "assistant");
        reply.text = "hello"; reply.turn = 0;
        List<Transcript.Row> out = ProcessGroups.project(List.of(user(), reply), true, new HashMap<>());
        assertTrue(out.stream().noneMatch(r -> r.kind.equals("typing")));
    }

    @Test public void noTypingRowWhenIdle() {
        List<Transcript.Row> out = ProcessGroups.project(List.of(user()), false, new HashMap<>());
        assertTrue(out.stream().noneMatch(r -> r.kind.equals("typing")));
    }

    @Test public void processRowAlreadyCountsAsActivity() {
        Transcript.Row tool = new Transcript.Row("t1", "plugin", "assistant");
        tool.title = "read_file"; tool.turn = 0;
        List<Transcript.Row> out = ProcessGroups.project(List.of(user(), tool), true, new HashMap<>());
        assertTrue(out.stream().noneMatch(r -> r.kind.equals("typing")));
    }
}
