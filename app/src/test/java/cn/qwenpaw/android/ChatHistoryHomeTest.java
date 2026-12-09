package cn.qwenpaw.android;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class ChatHistoryHomeTest {
    private static final long NOW = Instant.parse("2026-12-08T04:00:00Z").toEpochMilli();

    private static JSONObject chat(String id,long offsetMs,boolean pinned,String group) {
        return Json.obj("id",id,"name",id,
            "updated_at",Instant.ofEpochMilli(NOW-offsetMs).toString(),
            "pinned",pinned,"group_id",group);
    }

    private static JSONObject group(String id,String name,String kind) {
        return Json.obj("id",id,"name",name,"kind",kind);
    }

    private static List<ChatHistory.HomeRow> rows(JSONArray chats,JSONArray groups) {
        return ChatHistory.homeRows(chats,groups,NOW);
    }

    private static String headers(List<ChatHistory.HomeRow> rows) {
        StringBuilder out=new StringBuilder();
        for(ChatHistory.HomeRow row:rows) if(row.isHeader()) out.append(row.header).append('|');
        return out.toString();
    }

    @Test public void fallsBackToTimeBucketsWithoutGroups() {
        JSONArray chats=Json.arr(
            chat("pinned",40L*86400000L,true,"default"),
            chat("today",3600000L,false,"default"),
            chat("week",3L*86400000L,false,"default"),
            chat("month",20L*86400000L,false,"default"),
            chat("older",60L*86400000L,false,"default"));
        assertEquals("置顶|今天|最近 7 天|最近 30 天|更早|", headers(rows(chats,new JSONArray())));
    }

    @Test public void rendersOfficialGroupsInServerOrder() {
        JSONArray groups=Json.arr(group("default","Uncategorized","default"),group("g1","项目A","custom"));
        JSONArray chats=Json.arr(chat("a",3600000L,false,"default"),chat("b",3600000L,false,"g1"));
        List<ChatHistory.HomeRow> rows=rows(chats,groups);
        assertEquals("今天|项目A|", headers(rows));
        assertEquals("a",Json.str(rows.get(1).chat,"id"));
        assertEquals("b",Json.str(rows.get(3).chat,"id"));
    }

    @Test public void keepsServerGroupOrderBeforeDefault() {
        JSONArray groups=Json.arr(group("g1","项目A","custom"),group("default","Uncategorized","default"));
        JSONArray chats=Json.arr(chat("a",3600000L,false,"default"),chat("b",3600000L,false,"g1"));
        assertEquals("项目A|今天|", headers(rows(chats,groups)));
    }

    @Test public void treatsMissingGroupIdAsDefaultGroup() {
        JSONArray groups=Json.arr(group("default","Uncategorized","default"),group("g1","项目A","custom"));
        JSONArray chats=Json.arr(chat("a",3600000L,false,""),chat("b",3600000L,false,"g1"));
        assertEquals("今天|项目A|", headers(rows(chats,groups)));
    }

    @Test public void putsUnknownGroupIdsIntoBuckets() {
        JSONArray groups=Json.arr(group("default","Uncategorized","default"));
        JSONArray chats=Json.arr(chat("orphan",3600000L,false,"missing"));
        assertEquals("今天|", headers(rows(chats,groups)));
    }

    @Test public void showsEmptyCustomGroupWithHint() {
        JSONArray groups=Json.arr(group("g1","项目A","custom"));
        List<ChatHistory.HomeRow> rows=rows(new JSONArray(),groups);
        assertEquals(2,rows.size());
        assertEquals("项目A",rows.get(0).header);
        assertEquals("这个分组还没有对话",rows.get(1).hint);
    }

    @Test public void mapsBuiltInGroupNames() {
        assertEquals("未分组",ChatHistory.groupName(group("default","Uncategorized","default")));
        assertEquals("定时任务",ChatHistory.groupName(group("cron","Cron","cron")));
        assertEquals("子智能体",ChatHistory.groupName(group("subagents","Subagents","subagents")));
        assertEquals("项目A",ChatHistory.groupName(group("g1","项目A","custom")));
    }
}
