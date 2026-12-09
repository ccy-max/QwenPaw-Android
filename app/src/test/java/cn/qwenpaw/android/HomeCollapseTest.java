package cn.qwenpaw.android;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.*;

/** Home grouping collapse: a folded section keeps only its header, state is a stable id. */
public class HomeCollapseTest {
    private static final long NOW = Instant.parse("2026-12-08T04:00:00Z").toEpochMilli();

    private static JSONObject chat(String id, boolean pinned, String group) {
        return Json.obj("id", id, "name", id,
            "updated_at", Instant.ofEpochMilli(NOW - 3600000L).toString(),
            "pinned", pinned, "group_id", group);
    }

    private static JSONObject group(String id) {
        return Json.obj("id", id, "name", id, "kind", "custom");
    }

    @Test public void customGroupHasStableSectionKey() {
        JSONArray groups = Json.arr(group("g1"));
        JSONArray chats = Json.arr(chat("a", false, "g1"));
        List<ChatHistory.HomeRow> rows = ChatHistory.homeRows(chats, groups, NOW);
        assertTrue(rows.get(0).isHeader());
        assertEquals("group:g1", rows.get(0).sectionKey);
    }

    @Test public void bucketsHaveStableSectionKeys() {
        JSONArray chats = Json.arr(chat("pinned", true, "default"), chat("today", false, "default"));
        List<ChatHistory.HomeRow> rows = ChatHistory.homeRows(chats, new JSONArray(), NOW);
        assertEquals("bucket:置顶", rows.get(0).sectionKey);
        assertEquals("bucket:今天", rows.get(2).sectionKey);
    }

    @Test public void collapsedSectionKeepsHeaderAndHidesItsChats() {
        JSONArray groups = Json.arr(group("g1"));
        JSONArray chats = Json.arr(chat("a", false, "g1"), chat("b", false, "g1"));
        List<ChatHistory.HomeRow> full = ChatHistory.homeRows(chats, groups, NOW);
        assertEquals(3, full.size());

        List<ChatHistory.HomeRow> folded = ChatHistory.homeRows(chats, groups, NOW, Set.of("group:g1"));
        assertEquals(1, folded.size());
        assertTrue(folded.get(0).isHeader());
        assertEquals("g1", folded.get(0).header);
    }

    @Test public void foldedBucketHidesOnlyItsOwnRows() {
        JSONArray chats = Json.arr(chat("pinned", true, "default"), chat("today", false, "default"));
        List<ChatHistory.HomeRow> folded = ChatHistory.homeRows(chats, new JSONArray(), NOW,
            Set.of("bucket:今天"));
        // Both headers stay visible (so the user can re-expand), but the folded bucket's chat is gone.
        assertEquals(3, folded.size());
        assertEquals("bucket:置顶", folded.get(0).sectionKey);
        assertEquals("bucket:今天", folded.get(2).sectionKey);
        assertTrue("today's chat should be hidden", folded.stream().noneMatch(
            r -> r.chat != null && "today".equals(Json.str(r.chat, "id"))));
    }

    /** Collapsing everything must leave headers for every section - never a blank list. */
    @Test public void collapsingEverySectionStillLeavesHeaders() {
        JSONArray groups = Json.arr(group("g1"), group("g2"));
        JSONArray chats = Json.arr(chat("a", false, "g1"), chat("b", false, "g2"));
        Set<String> all = Set.of("group:g1", "group:g2", "bucket:今天");
        List<ChatHistory.HomeRow> folded = ChatHistory.homeRows(chats, groups, NOW, all);
        assertTrue("list must not be empty", !folded.isEmpty());
        assertEquals(2, folded.size());
        for (ChatHistory.HomeRow row : folded) assertTrue(row.isHeader());
        assertEquals("group:g1", folded.get(0).sectionKey);
        assertEquals("group:g2", folded.get(1).sectionKey);
    }

    @Test public void emptyFoldedGroupKeepsHeaderOnly() {
        JSONArray groups = Json.arr(group("g1"));
        List<ChatHistory.HomeRow> folded = ChatHistory.homeRows(new JSONArray(), groups, NOW,
            Set.of("group:g1"));
        assertEquals(1, folded.size());
        assertTrue(folded.get(0).isHeader());
    }
}
