package cn.qwenpaw.android;

import org.json.*;
import java.time.*;
import java.util.*;

final class ChatHistory {
    private static final java.time.format.DateTimeFormatter CLOCK=java.time.format.DateTimeFormatter.ofPattern("HH:mm");
    static JSONObject newConsoleChat(String sessionId) {
        // The server upgrades this explicit placeholder on the first textual turn, then generates a title.
        return Json.obj("name","New Chat","session_id",sessionId,"user_id","default","channel","console",
                "meta",Json.obj("console_placeholder_name","New Chat"));
    }
    static final long PENDING_TTL_MS=24L*60*60*1000;
    /** Main-surface list/detail paths; PawApp-owned chats stay inside their owning app like on the web. */
    static String listPath(boolean archived) {return "/chats?channel=console&archived="+archived+"&include_app_owned=false";}
    static String detailPath(String chatId) {return "/chats/"+ApiClient.enc(chatId)+"?include_app_owned=false&full_history=false";}
    static String statusPath(String chatId) {return "/chats/"+ApiClient.enc(chatId)+"/status";}
    /** Whether persisted history already contains the user message sent with this client receipt. */
    static boolean hasReceipt(JSONArray history,String receipt) {
        if(receipt==null || receipt.isEmpty())return false;
        for(int i=0;i<history.length();i++){
            JSONObject meta=Json.object(Json.object(history.opt(i)).opt("metadata"));
            JSONObject original=meta.optJSONObject("metadata");if(original==null)original=meta;
            if(receipt.equals(Json.str(original,"qwenpaw_client_message_id")))return true;
        }
        return false;
    }
    static JSONObject pending(String id,JSONArray content,long now) {return Json.obj("id",id,"content",content,"at",now);}
    /**
     * The server persists the running turn's user message only after the run ends, so a reopened running chat
     * restores the locally cached prompt (as the web console does) unless history already has it or it is stale.
     */
    static JSONObject pendingToRestore(String saved,JSONArray history,long now) {
        if(saved==null || saved.isEmpty())return null;
        JSONObject value=Json.object(Json.parse(saved));String id=Json.str(value,"id");
        if(id.isEmpty() || !(value.opt("content") instanceof JSONArray))return null;
        long at=value.optLong("at",0);
        if(at<=0 || now-at>PENDING_TTL_MS || now<at-PENDING_TTL_MS || hasReceipt(history,id))return null;
        return value;
    }
    static boolean syncName(JSONObject current,JSONArray latest) {
        if(current==null || current.optString("id").isEmpty())return false;
        for(int i=0;i<latest.length();i++) {
            JSONObject item=latest.optJSONObject(i);
            if(item==null || !current.optString("id").equals(item.optString("id")))continue;
            String name=Json.str(item,"name");
            if(name.isBlank() || name.equals(current.optString("name")))return false;
            Json.put(current,"name",name);return true;
        }
        return false;
    }
    static List<JSONObject> sorted(JSONArray source) {
        List<JSONObject> result=new ArrayList<>();
        Map<JSONObject,Long> times=new IdentityHashMap<>();
        for(int i=0;i<source.length();i++){JSONObject chat=source.optJSONObject(i);if(chat!=null){result.add(chat);times.put(chat,time(chat));}}
        // Parsing every ISO timestamp inside the comparator made sorting O(n log n) parses.
        result.sort(Comparator.<JSONObject,Boolean>comparing(x->x.optBoolean("pinned")).reversed()
                .thenComparing(Comparator.comparingLong((JSONObject x)->times.getOrDefault(x,Long.MIN_VALUE)).reversed()));
        return result;
    }
    private static long time(JSONObject chat) {
        Long updated=parse(chat.optString("updated_at"));
        Long created=parse(chat.optString("created_at"));
        return updated!=null?updated:created!=null?created:Long.MIN_VALUE;
    }

    /** One line of the home list: a section header, an empty-group hint, or a chat. */
    static final class HomeRow {
        final String header;
        final String icon;
        final String hint;
        final JSONObject chat;
        /** Stable id of the group/bucket this header belongs to; null for chats and hints. */
        final String sectionKey;
        HomeRow(String header,String icon,String sectionKey){this.header=header;this.icon=icon;this.sectionKey=sectionKey;this.hint=null;this.chat=null;}
        private HomeRow(String hint){this.header=null;this.icon=null;this.sectionKey=null;this.hint=hint;this.chat=null;}
        HomeRow(JSONObject chat){this.header=null;this.icon=null;this.sectionKey=null;this.hint=null;this.chat=chat;}
        static HomeRow hint(String text){return new HomeRow(text);}
        boolean isHeader(){return header!=null;}
        boolean isHint(){return hint!=null;}
    }

    private static final String GROUP_DEFAULT="未分组", GROUP_CRON="定时任务", GROUP_SUBAGENTS="子智能体";
    private static final String BUCKET_PINNED="置顶", BUCKET_TODAY="今天", BUCKET_WEEK="最近 7 天",
        BUCKET_MONTH="最近 30 天", BUCKET_OLDER="更早";

    static String groupName(JSONObject group) {
        String id=Json.str(group,"id"), kind=Json.str(group,"kind");
        if("default".equals(id) || "default".equals(kind)) return GROUP_DEFAULT;
        if("cron".equals(id) || "cron".equals(kind)) return GROUP_CRON;
        if("subagents".equals(id) || "subagents".equals(kind)) return GROUP_SUBAGENTS;
        String name=Json.str(group,"name");
        return name.isBlank()?GROUP_DEFAULT:name;
    }

    private static String groupIcon(JSONObject group) {
        String kind=Json.str(group,"kind"),id=Json.str(group,"id");
        if("default".equals(id)||"default".equals(kind)) return "chat";
        if("cron".equals(id)||"cron".equals(kind)) return "clock";
        if("subagents".equals(id)||"subagents".equals(kind)) return "spark";
        return "folder";
    }

    /**
     * Official-style home grouping: server groups in their own order, with the default group
     * split into pinned/today/7d/30d/older buckets. Falls back to buckets when groups are absent.
     */
    static List<HomeRow> homeRows(JSONArray chats, JSONArray groups, long now) {
        return homeRows(chats,groups,now,java.util.Collections.emptySet());
    }
    /**
     * Builds the visible home rows. A collapsed section keeps only its header so the user sees
     * where to tap; the set survives process death through SharedPreferences.
     */
    static List<HomeRow> homeRows(JSONArray chats, JSONArray groups, long now, Set<String> collapsed) {
        List<HomeRow> rows=new ArrayList<>();
        List<JSONObject> all=sorted(chats);
        if(groups==null || groups.length()==0) {
            addBuckets(rows,all,now);
            return applyCollapse(rows,collapsed);
        }
        Set<String> known=new HashSet<>();
        for(int i=0;i<groups.length();i++) {
            JSONObject group=groups.optJSONObject(i);
            if(group==null) continue;
            String id=Json.str(group,"id");
            known.add(id);
            List<JSONObject> members=new ArrayList<>();
            for(JSONObject chat:all) {
                String owner=Json.str(chat,"group_id");
                if(owner.isEmpty()) owner="default";
                if(id.equals(owner)) members.add(chat);
            }
            if(members.isEmpty()) {
                if("custom".equals(Json.str(group,"kind"))) {
                    rows.add(new HomeRow(groupName(group),groupIcon(group),"group:"+id));
                    rows.add(HomeRow.hint("这个分组还没有对话"));
                }
                continue;
            }
            if("default".equals(id) || "default".equals(Json.str(group,"kind"))) {
                addBuckets(rows,members,now);
            } else {
                rows.add(new HomeRow(groupName(group),groupIcon(group),"group:"+id));
                for(JSONObject chat:members) rows.add(new HomeRow(chat));
            }
        }
        List<JSONObject> ungrouped=new ArrayList<>();
        for(JSONObject chat:all) {
            String owner=Json.str(chat,"group_id");
            if(owner.isEmpty()) owner="default";
            if(!known.contains(owner)) ungrouped.add(chat);
        }
        if(!ungrouped.isEmpty()) addBuckets(rows,ungrouped,now);
        return applyCollapse(rows,collapsed);
    }
    /** Keeps only the header of a folded section, hiding its chats and empty-group hint. */
    private static List<HomeRow> applyCollapse(List<HomeRow> rows,Set<String> collapsed){
        if(collapsed==null||collapsed.isEmpty())return rows;
        List<HomeRow> visible=new ArrayList<>();
        boolean skip=false;
        for(HomeRow row:rows){
            if(row.isHeader()){
                skip=collapsed.contains(row.sectionKey);
                visible.add(row);
                continue;
            }
            if(!skip)visible.add(row);
        }
        return visible;
    }

    private static void addBuckets(List<HomeRow> rows,List<JSONObject> chats,long now) {
        if(chats.isEmpty()) return;
        List<JSONObject> pinned=new ArrayList<>(),today=new ArrayList<>(),week=new ArrayList<>(),month=new ArrayList<>(),older=new ArrayList<>();
        java.time.LocalDate todayDate=Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate();
        for(JSONObject chat:chats) {
            if(chat.optBoolean("pinned")) { pinned.add(chat); continue; }
            long at=time(chat);
            if(at==Long.MIN_VALUE) { older.add(chat); continue; }
            long days=Math.max(0,(now-at)/86400000L);
            java.time.LocalDate day=Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate();
            if(day.equals(todayDate)) today.add(chat);
            else if(days<=7) week.add(chat);
            else if(days<=30) month.add(chat);
            else older.add(chat);
        }
        addBucket(rows,BUCKET_PINNED,pinned);
        addBucket(rows,BUCKET_TODAY,today);
        addBucket(rows,BUCKET_WEEK,week);
        addBucket(rows,BUCKET_MONTH,month);
        addBucket(rows,BUCKET_OLDER,older);
    }

    private static void addBucket(List<HomeRow> rows,String label,List<JSONObject> chats) {
        if(chats.isEmpty()) return;
        rows.add(new HomeRow(label,"clock","bucket:"+label));
        for(JSONObject chat:chats) rows.add(new HomeRow(chat));
    }
    private static Long parse(String value) {
        try{return OffsetDateTime.parse(value).toInstant().toEpochMilli();}catch(Exception ignored){}
        try{return LocalDateTime.parse(value).toInstant(ZoneOffset.UTC).toEpochMilli();}catch(Exception ignored){}
        try{return LocalDate.parse(value).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli();}catch(Exception ignored){}
        return null;
    }
    /**
     * ISO-8601 timestamp to local wall clock: 今天 09:05 / 明天 00:30 / 12月6日 00:32.
     * Unparseable values fall through as-is so a bad field never hides a row.
     */
    static String moment(String iso){
        if(iso==null||iso.isBlank()) return "—";
        java.time.ZonedDateTime at=null;
        try{ at=java.time.OffsetDateTime.parse(iso).atZoneSameInstant(java.time.ZoneId.systemDefault()); }
        catch(Exception ignored){
            try{ at=java.time.Instant.parse(iso).atZone(java.time.ZoneId.systemDefault()); }catch(Exception alsoIgnored){}
        }
        if(at==null) return iso;
        java.time.ZonedDateTime now=java.time.ZonedDateTime.now();
        String clock=at.format(CLOCK);
        if(at.toLocalDate().equals(now.toLocalDate())) return "今天 "+clock;
        if(at.toLocalDate().equals(now.toLocalDate().plusDays(1))) return "明天 "+clock;
        if(at.getYear()==now.getYear()) return at.getMonthValue()+"月"+at.getDayOfMonth()+"日 "+clock;
        return at.getYear()+"年"+at.getMonthValue()+"月"+at.getDayOfMonth()+"日 "+clock;
    }
    /** Compact relative time for list rows: 刚刚 / 12:30 / 昨天 12:30 / 11月5日 / 2025年11月5日. */
    static String displayTime(JSONObject chat) {
        Long millis=time(chat);if(millis==null||millis==Long.MIN_VALUE)return "";
        ZonedDateTime now=ZonedDateTime.now(), at=Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault());
        long minutes=Math.max(0,java.time.Duration.between(at,now).toMinutes());
        if(minutes<1)return "刚刚";
        if(minutes<60)return minutes+" 分钟前";
        if(at.toLocalDate().equals(now.toLocalDate()))return at.format(CLOCK);
        if(at.toLocalDate().equals(now.toLocalDate().minusDays(1)))return "昨天 "+at.format(CLOCK);
        if(at.getYear()==now.getYear())return (at.getMonthValue())+"月"+(at.getDayOfMonth())+"日";
        return at.getYear()+"年"+(at.getMonthValue())+"月"+(at.getDayOfMonth())+"日";
    }
}
