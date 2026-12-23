package cn.qwenpaw.android;

import org.json.*;
import java.util.*;

/** Reduces runtime snapshots/deltas by message id + content index; tool pairing uses call_id. */
public final class Transcript {
    private final LinkedHashMap<String,JSONObject> messages=new LinkedHashMap<>();
    private final Set<Long> sequences=new HashSet<>();
    private final Set<Integer> endedTurns=new HashSet<>(), stoppedTurns=new HashSet<>();
    // rows() runs on every streaming render; unchanged tool outputs keep their String instance, so parse each once.
    private final Map<String,String> toolTexts=new LinkedHashMap<>(64,0.75f,true){
        @Override protected boolean removeEldestEntry(Map.Entry<String,String> eldest){return size()>256;}
    };
    /**
     * Live deltas append to a per-block builder instead of rebuilding Json.str(block)+delta on
     * every token (O(n²) for a long answer). The JSON block keeps its first value; rows() and the
     * tool parsers read the builder while the stream is running, and a full server snapshot drops it.
     */
    private final Map<String,StringBuilder> liveTexts=new HashMap<>();
    private static String liveKey(String messageId,int index,String field){return messageId+'\u0000'+index+'\u0000'+field;}
    private String liveText(JSONObject block,String field,String messageId,int index,String prefix){
        StringBuilder buffer=liveTexts.get(liveKey(messageId,index,(prefix.isEmpty()?"":prefix+".")+field));
        return buffer==null?Json.str(block,field):buffer.toString();
    }
    private void dropLive(String messageId){
        if(liveTexts.isEmpty()||messageId==null||messageId.isEmpty())return;
        String prefix=messageId+'\u0000';
        liveTexts.keySet().removeIf(key->key.startsWith(prefix));
    }
    public String error="", usage="";
    /** Server asked for a history resync because its live replay buffer overflowed. */
    public boolean resyncRequired=false;
    public UsageSnapshot metrics;
    public boolean liveMetrics;
    public boolean terminal, cancelled;
    /**
     * Set only when the stream itself is over. {@link #terminal} flips true after every completed
     * model response, which happens between tool rounds — treating that as "the turn ended" made
     * still-running tools render as 已中断. Only this flag may close out unfinished rows.
     */
    public boolean closed;
    /**
     * rows() walks every message, which is ~80 ms on a long chat and used to run on each stream
     * tick (multiple times per frame). Cache it and bump this counter on every mutation.
     */
    private int revision;
    private List<Row> rowsCache;
    private int rowsRevision=-1;
    private String rowsError=null;
    /** True when a previously opened chat still has its messages in memory. */
    public boolean hasHistory() {return !messages.isEmpty();}
    public void clear() {revision++;messages.clear(); sequences.clear();endedTurns.clear();stoppedTurns.clear();toolTexts.clear();liveTexts.clear();deliveries.clear();steerStates.clear();steerReasons.clear();error="";resyncRequired=false;usage="";metrics=null;liveMetrics=false;terminal=false;cancelled=false;closed=false; }
    private int lastTurn() {int turn=-1;for(JSONObject message:messages.values())if(Json.str(message,"role").equals("user"))turn++;return turn;}
    public void beginTurn() {revision++;if(!messages.isEmpty())endedTurns.add(lastTurn());sequences.clear();error="";resyncRequired=false;terminal=false;cancelled=false;closed=false;liveMetrics=false; }
    /**
     * Re-attaches to a turn that is still running on the server.
     *
     * <p>{@link #beginTurn()} retires the previous turn, which is wrong here: the new turn has not
     * started, the current one never finished. Retiring it marked every in-flight tool as 已中断
     * while the PC console still showed 执行中.
     */
    public void resumeTurn() {
        revision++;endedTurns.remove(lastTurn());
        sequences.clear();error="";resyncRequired=false;terminal=false;cancelled=false;closed=false;liveMetrics=false;
    }
    /** Reads and clears the server's resync request once it has been handled. */
    public boolean consumeResyncRequired() {boolean value=resyncRequired;resyncRequired=false;return value;}
    public void finish(boolean stopped) {revision++;terminal=true;closed=true;endedTurns.add(lastTurn());if(stopped){cancelled=true;stoppedTurns.add(lastTurn());}}
    public int revision(){return revision;}
    /** Builds rows off the main thread; the result is handed back through history(items, rows). */
    static java.util.List<Row> buildRows(JSONArray items){
        Transcript t=new Transcript();t.history(items);return t.rows();
    }
    /** Re-arms the row cache after a state change that does not alter the rendered rows. */
    public void keepRows(List<Row> rows){if(rows!=null){rowsCache=rows;rowsRevision=revision;rowsError=error;}}
    public void history(JSONArray items) {history(items,null);}
    /**
     * Reinstalls a previously built row list when the history is byte-for-byte the same chat.
     * rows() is ~80 ms on a long conversation and was rebuilt on every re-entry.
     */
    public void history(JSONArray items,List<Row> cachedRows) {
        clear(); for(int i=0;i<items.length();i++) snapshot(Json.object(items.opt(i)),"history-"+i);
        terminal=true;closed=true;
        if(cachedRows!=null){rowsCache=cachedRows;rowsRevision=revision;rowsError=error;}
    }
    /**
     * Prepends one older history page. Ids already present are ignored; a page boundary can repeat
     * the first existing message, and some servers regenerate ids on every read, so an equal
     * timestamp+role at the boundary is treated as the same message too.
     */
    public void prepend(JSONArray older) {
        if(older==null||older.length()==0)return;
        LinkedHashMap<String,JSONObject> merged=new LinkedHashMap<>();
        for(int i=0;i<older.length();i++){
            JSONObject message=Json.object(older.opt(i));
            String key=id(message,"older-"+i);
            if(!merged.containsKey(key))merged.put(key,message);
        }
        if(!messages.isEmpty()&&older.length()>0){
            JSONObject first=messages.values().iterator().next();
            JSONObject last=Json.object(older.opt(older.length()-1));
            String lastId=id(last,"");
            if(sameHistoryMessage(first,last))merged.remove(lastId.isEmpty()?id(last,"older-"+(older.length()-1)):lastId);
        }
        for(Map.Entry<String,JSONObject> entry:messages.entrySet())if(!merged.containsKey(entry.getKey()))merged.put(entry.getKey(),entry.getValue());
        messages.clear();messages.putAll(merged);
        // Turn numbers shift when older user messages are inserted; the old indices no longer refer
        // to the same turns. closed/row.done still describe completed history correctly.
        endedTurns.clear();stoppedTurns.clear();
        revision++;rowsCache=null;rowsRevision=-1;
    }
    /**
     * Merges the latest page into the existing transcript. A settle request only carries the last
     * few messages now; replacing the whole transcript with it would throw away pages the user
     * already loaded. Incoming messages update matching ids in place and append new ones.
     */
    public void merge(JSONArray latest) {
        if(latest==null||latest.length()==0)return;
        // Locate what is already in the transcript BEFORE writing anything:
        //  - the client receipt keys the optimistic bubble the user just sent;
        //  - timestamp+role survives servers that regenerate top-level ids on every read, and is
        //    queued per key because one turn can hold several messages with the same timestamp.
        // Both let an incoming message update its entry IN PLACE. Re-keying it (remove + put) moved
        // it to the tail of the Transcript map — past the reply that streamed in while the message
        // was being sent, so the user's bubble surfaced below that reply once the turn settled.
        Map<String,String> byReceipt=new HashMap<>();
        Map<String,Deque<String>> byStable=new HashMap<>();
        for(Map.Entry<String,JSONObject> entry:messages.entrySet()){
            JSONObject message=entry.getValue();
            String receipt=clientReceipt(message);
            if(!receipt.isEmpty())byReceipt.putIfAbsent(receipt,entry.getKey());
            String stable=stableKey(message);
            if(!stable.isEmpty())byStable.computeIfAbsent(stable,k->new ArrayDeque<>()).add(entry.getKey());
        }
        for(int i=0;i<latest.length();i++){
            JSONObject message=Json.object(latest.opt(i));
            String key=null;
            String receipt=clientReceipt(message);
            if(!receipt.isEmpty()){
                if(messages.containsKey(receipt))key=receipt;
                else key=byReceipt.get(receipt);
                if(key!=null)deliveries.remove(receipt);
            }
            if(key==null){
                String stable=stableKey(message);
                Deque<String> queue=stable.isEmpty()?null:byStable.get(stable);
                while(queue!=null&&!queue.isEmpty()){
                    String candidate=queue.pollFirst();
                    if(messages.containsKey(candidate)){key=candidate;break;}
                }
            }
            if(key==null){
                String incomingId=id(message,"");
                if(!incomingId.isEmpty()&&messages.containsKey(incomingId))key=incomingId;
            }
            snapshot(message,"merge-"+i,key);
        }
        rowsCache=null;rowsRevision=-1;
    }
    private static String stableKey(JSONObject message){
        String timestamp=ChatStore.timestampRaw(message);
        return timestamp.isEmpty()?"":timestamp+"\u0000"+Json.str(message,"role");
    }
    /**
     * Whether two history messages at a page boundary are the same record. The old check treated
     * any equal timestamp+role as a duplicate, but every assistant message in one turn shares the
     * turn timestamp, so prepending dropped a legitimate step at each boundary. Prefer the stable
     * transcript position/original id and fall back to identical content, not just the timestamp.
     */
    private boolean sameHistoryMessage(JSONObject a,JSONObject b){
        String aid=id(a,""),bid=id(b,"");
        if(!aid.isEmpty()&&aid.equals(bid))return true;
        JSONObject am=Json.object(a.opt("metadata")),bm=Json.object(b.opt("metadata"));
        String ao=Json.str(am,"original_id"),bo=Json.str(bm,"original_id");
        if(!ao.isEmpty()&&ao.equals(bo))return true;
        JSONObject ap=Json.object(am.opt("qwenpaw_transcript_position")),bp=Json.object(bm.opt("qwenpaw_transcript_position"));
        String at=Json.str(ap,"turn_id"),bt=Json.str(bp,"turn_id");
        if(!at.isEmpty()&&at.equals(bt)&&Json.str(ap,"ordinal").equals(Json.str(bp,"ordinal")))return true;
        String timestamp=ChatStore.timestampRaw(a);
        if(timestamp.isEmpty()||!timestamp.equals(ChatStore.timestampRaw(b))||!Json.str(a,"role").equals(Json.str(b,"role")))return false;
        Object ac=a.opt("content"),bc=b.opt("content");
        return ac!=null&&bc!=null&&ac.toString().equals(bc.toString());
    }
    /**
     * The console hides the retrieval headline appended by the runtime, and horizontal rules
     * between sections read as random lines on a phone. Apply both only to assistant prose so a
     * user's own message is never rewritten.
     */
    static String cleanReply(String text,String role){
        if(text==null||text.isEmpty()||!"assistant".equals(role))return text;
        String out=stripHeadline(text);
        return stripHorizontalRules(out);
    }
    private static String stripHeadline(String text){
        String out=text;
        while(true){
            int end=out.length();
            while(end>0&&Character.isWhitespace(out.charAt(end-1)))end--;
            if(end==0||out.charAt(end-1)!='⟧')return out;
            int start=out.lastIndexOf('⟦',end-1);
            if(start<0)return out;
            String block=out.substring(start,end);
            if(!block.contains("|")&&!block.contains("｜"))return out;
            out=out.substring(0,start).stripTrailing();
        }
    }
    private static String stripHorizontalRules(String text){
        StringBuilder out=new StringBuilder(text.length());boolean fence=false;
        String[] lines=text.split("\n",-1);
        for(String line:lines){
            String trimmed=line.trim();
            if(trimmed.startsWith("```")||trimmed.startsWith("~~~"))fence=!fence;
            if(!fence&&isHorizontalRule(trimmed))continue;
            if(out.length()>0)out.append('\n');
            out.append(line);
        }
        // Removing a rule leaves two blank lines behind; keep the visual gap at one blank line.
        String result=out.toString();
        while(result.contains("\n\n\n"))result=result.replace("\n\n\n","\n\n");
        return result.stripTrailing();
    }
    private static boolean isHorizontalRule(String line){
        if(line.length()<3)return false;
        char mark=line.charAt(0);
        if(mark!='-'&&mark!='*'&&mark!='_')return false;
        int count=0;
        for(int i=0;i<line.length();i++){
            char c=line.charAt(i);
            if(c==mark)count++;
            else if(c!=' '&&c!='\t')return false;
        }
        return count>=3;
    }
    /**
     * Routes an incoming message snapshot to the transcript entry that already represents it.
     *
     * <p>The server publishes a steer (追发) message back on the SSE stream under its own server id
     * (msg_…) while its metadata still carries the {@code client_message_id} of the optimistic
     * bubble we added before posting. Keying by the server id appended a second copy after the
     * reply — the duplicated "哈喽" bubble. If the receipt names an entry we already have, update
     * that entry in place instead of adding another one.
     */
    private void snapshotIncoming(JSONObject message,String fallback) {
        String receipt=clientReceipt(message);
        if(!receipt.isEmpty()&&messages.containsKey(receipt)){snapshot(message,fallback,receipt);return;}
        snapshot(message,fallback);
    }
    private static String clientReceipt(JSONObject message){
        JSONObject meta=Json.object(message.opt("metadata"));
        JSONObject inner=Json.object(meta.opt("metadata"));
        // Steer messages carry the same receipt under metadata.client_message_id in history.
        return Json.str(inner,"qwenpaw_client_message_id",
            Json.str(meta,"qwenpaw_client_message_id",Json.str(meta,"client_message_id")));
    }
    /** Local delivery state for optimistic messages: pending → sent, or failed when the server rejects/never confirms. */
    public enum Delivery { SENT, PENDING, FAILED }
    private final Map<String,Delivery> deliveries=new LinkedHashMap<>();
    public void addUser(String id,JSONArray content) { addUser(id,content,Delivery.PENDING); }
    public void addUser(String id,JSONArray content,Delivery delivery) {
        deliveries.put(id,delivery);
        snapshot(Json.obj("id",id,"role","user","content",content),id);
    }
    public Delivery delivery(String messageId) {return deliveries.getOrDefault(messageId,Delivery.SENT);}
    /** 追发（steer）回执状态，独立于普通投递：submitting/accepted/failed/unknown；空表示普通消息。 */
    private final Map<String,String> steerStates=new LinkedHashMap<>();
    private final Map<String,String> steerReasons=new HashMap<>();
    public void setSteer(String messageId,String status) {setSteer(messageId,status,"");}
    public void setSteer(String messageId,String status,String reason) {
        if(messageId==null||messageId.isEmpty())return;
        String previous=steerStates.get(messageId);
        String before=reason==null?"":reason;
        if(java.util.Objects.equals(previous,status)&&before.equals(steerReasons.getOrDefault(messageId,"")))return;
        if(status==null||status.isEmpty()){steerStates.remove(messageId);steerReasons.remove(messageId);}
        else{steerStates.put(messageId,status);if(!before.isEmpty())steerReasons.put(messageId,before);else steerReasons.remove(messageId);}
        revision++;
    }
    public String steer(String messageId) {return steerStates.getOrDefault(messageId,"");}
    /** Drops transient steer states once the turn is over; a failed steer stays visible so it can be retried. */
    public void settleSteer() {
        boolean changed=false;
        for(Iterator<Map.Entry<String,String>> it=steerStates.entrySet().iterator();it.hasNext();){
            if(!"failed".equals(it.next().getValue())){it.remove();changed=true;}
        }
        if(changed){steerReasons.keySet().retainAll(steerStates.keySet());revision++;}
    }
    /** Removes a still-optimistic message (used when a steer degrades into the local queue). */
    public boolean removeMessage(String key) {
        if(messages.remove(key)==null)return false;
        steerStates.remove(key);steerReasons.remove(key);deliveries.remove(key);
        revision++;rowsCache=null;rowsRevision=-1;return true;
    }
    /** Replaces one message with the server's copy of it (a steer receipt carrying its applied message). */
    public void updateMessage(String key,JSONObject message) {
        if(key==null||key.isEmpty()||message==null)return;
        snapshot(message,key,key);rowsCache=null;rowsRevision=-1;
    }
    /** Original content of a user message, so a failed send can be retried without retyping. */
    public JSONArray userContent(String messageId) {
        JSONObject m=messages.get(messageId);
        return m==null?null:m.optJSONArray("content");
    }
    public void markDelivery(String messageId,Delivery delivery) {
        if(messageId==null || messageId.isEmpty())return;
        Delivery previous=deliveries.get(messageId);
        // startStream calls this on every SSE event. Bumping the revision each time invalidated
        // rows() for a delivery state that had not changed since the first event.
        if(delivery==Delivery.SENT){
            if(previous==null)return;
            deliveries.remove(messageId);
        }else{
            if(previous==delivery)return;
            deliveries.put(messageId,delivery);
        }
        revision++;
    }
    /** Marks every still-pending user message as sent once the server has echoed it. */
    public void confirmDelivery(Set<String> receipts) {
        if(receipts==null || deliveries.isEmpty())return;
        boolean changed=false;
        for(String id:new ArrayList<>(deliveries.keySet())) if(receipts.contains(id) && deliveries.get(id)==Delivery.PENDING){deliveries.remove(id);changed=true;}
        if(changed)revision++;
    }
    private String id(JSONObject m,String fallback) { String id=Json.str(m,"id"); if(id.isEmpty()) id=Json.str(m,"msg_id",fallback); return id; }
    private void snapshot(JSONObject message,String fallback) { snapshot(message,fallback,null); }
    /**
     * @param keepKey existing entry to update in place; null derives the key from the message id.
     *                An existing key keeps its LinkedHashMap slot, so the transcript order holds.
     */
    private void snapshot(JSONObject message,String fallback,String keepKey) {
        revision++;String key=keepKey!=null?keepKey:id(message,fallback); dropLive(key); JSONObject existing=messages.get(key);
        JSONObject next=existing==null?new JSONObject():Json.copy(existing);
        for(Iterator<String> it=message.keys();it.hasNext();) { String k=it.next(); if(!message.isNull(k)) Json.put(next,k,message.opt(k)); }
        Json.put(next,"id",key);
        if(existing==null){messages.put(key,next);placeByTranscriptPosition(key,next);}else messages.put(key,next);
        UsageSnapshot found=UsageSnapshot.metadata(next);if(found!=null&&!liveMetrics){metrics=UsageSnapshot.merge(metrics,found);usage=metrics.usage.toString();}
    }
    /**
     * Reinserts a newly arrived message at its persisted transcript ordinal.
     *
     * <p>While a turn runs, the history endpoint only returns its user messages (including steers),
     * and the missing assistant/tool messages arrive later through SSE replay or a settled history
     * merge. Appending them would put every assistant step after the last steer; ordering by
     * qwenpaw_transcript_position keeps each reply between the user messages that produced it.
     */
    private void placeByTranscriptPosition(String key,JSONObject message) {
        String[] pos=transcriptPosition(message);if(pos==null)return;
        String turnId=pos[0];int ordinal;
        try{ordinal=Integer.parseInt(pos[1]);}catch(NumberFormatException e){return;}
        String beforeKey=null;
        for(Map.Entry<String,JSONObject> entry:messages.entrySet()){
            if(entry.getKey().equals(key))continue;
            String[] other=transcriptPosition(entry.getValue());
            if(other==null||!turnId.equals(other[0]))continue;
            int otherOrdinal;
            try{otherOrdinal=Integer.parseInt(other[1]);}catch(NumberFormatException e){continue;}
            if(otherOrdinal>ordinal){beforeKey=entry.getKey();break;}
        }
        if(beforeKey==null)return;
        LinkedHashMap<String,JSONObject> reordered=new LinkedHashMap<>(messages.size()+1);
        for(Map.Entry<String,JSONObject> entry:messages.entrySet()){
            if(entry.getKey().equals(key))continue;
            if(entry.getKey().equals(beforeKey))reordered.put(key,message);
            reordered.put(entry.getKey(),entry.getValue());
        }
        if(!reordered.containsKey(key))reordered.put(key,message);
        messages.clear();messages.putAll(reordered);
    }
    private static String[] transcriptPosition(JSONObject message){
        JSONObject meta=Json.object(message.opt("metadata"));
        JSONObject pos=Json.object(meta.opt("qwenpaw_transcript_position"));
        String turn=Json.str(pos,"turn_id"),ordinal=Json.str(pos,"ordinal");
        return turn.isEmpty()||ordinal.isEmpty()?null:new String[]{turn,ordinal};
    }
    public void accept(JSONObject e) {
        String object=Json.str(e,"object"), type=Json.str(e,"type"), status=Json.str(e,"status");
        // Live events carry only the current turn's cache counters (no session aggregate), so fold them
        // onto what is already shown instead of replacing it. A context-only event must not claim live
        // ownership, otherwise it blocks the authoritative history snapshot from filling the cache rate.
        if(type.equals("turn_usage")) { UsageSnapshot found=UsageSnapshot.parse(e);if(found!=null){metrics=UsageSnapshot.merge(metrics,found);usage=metrics.usage.toString();if(found.hasUsage())liveMetrics=true;}return; }
        if(type.equals("reconnect_required")){resyncRequired=true;return;}
        if(type.equals("error") || (!e.isNull("error") && e.has("error"))){
            String message=Json.text(e.opt("error"));
            // The server's live replay copy overflowed; retrying the stream cannot recover this
            // turn, so wait for it to finish and resync the persisted history instead.
            if(message.contains("Live replay exceeded") || message.contains("replay exceeded")){resyncRequired=true;return;}
            error=message;
        }
        if(type.equals("replay_end") || type.equals("heartbeat")) return;
        if(e.has("sequence_number") && !sequences.add(e.optLong("sequence_number"))) return;
        if(object.equals("response")) {
            JSONArray out=e.optJSONArray("output");
            if(out!=null) for(int i=0;i<out.length();i++) snapshotIncoming(Json.object(out.opt(i)),"output-"+i);
            terminal=Arrays.asList("completed","failed","canceled","cancelled").contains(status);
            // "completed" only ends one model step: the agent keeps calling tools afterwards, so
            // closing here would mark live tools as interrupted. A cancellation genuinely ends the
            // turn, and its running tools must report 已中断 immediately.
            boolean stopped=status.equals("canceled") || status.equals("cancelled");
            if(stopped)finish(true);
            return;
        }
        if(object.equals("message")) { snapshotIncoming(e,"message-"+messages.size()); return; }
        if(!object.equals("content")) return;
        String key=Json.str(e,"msg_id"); if(key.isEmpty()) return;
        JSONObject m=messages.get(key);
        if(m==null) { m=Json.obj("id",key,"role","assistant","content",new JSONArray()); messages.put(key,m); }
        JSONArray content=m.optJSONArray("content"); if(content==null) {content=new JSONArray();Json.put(m,"content",content);}
        int index=e.optInt("index",0); if(index<0 || index>10000) { error="内容索引超出限制"; return; }
        while(content.length()<=index) content.put(new JSONObject());
        JSONObject block=Json.object(content.opt(index)); boolean delta=e.optBoolean("delta",false);
        String patchedField=null,patchedText=null;
        for(Iterator<String> it=e.keys();it.hasNext();) {
            String k=it.next(); if(Arrays.asList("object","msg_id","index","delta","sequence_number").contains(k) || e.isNull(k)) continue;
            Object value=e.opt(k);
            if(delta && k.equals("data") && value instanceof JSONObject incoming) {
                JSONObject merged=Json.copy(Json.object(block.opt("data")));
                for(Iterator<String> fields=incoming.keys();fields.hasNext();) {
                    String field=fields.next();Object v=incoming.opt(field);if(v==JSONObject.NULL)continue;
                    if(v instanceof String && Arrays.asList("arguments","output").contains(field)){
                        String bufferKey=liveKey(key,index,"data."+field);
                        StringBuilder buffer=liveTexts.get(bufferKey);
                        if(buffer==null){buffer=new StringBuilder(Json.str(merged,field));liveTexts.put(bufferKey,buffer);}
                        buffer.append(v);
                        continue;
                    }
                    Json.put(merged,field,v);
                }
                value=merged;
            } else if(delta && value instanceof String && Arrays.asList("text","thinking","arguments","partial_json","output").contains(k)) {
                String bufferKey=liveKey(key,index,k);
                StringBuilder buffer=liveTexts.get(bufferKey);
                if(buffer==null){buffer=new StringBuilder(Json.str(block,k));liveTexts.put(bufferKey,buffer);}
                buffer.append(value);
                if(Arrays.asList("text","thinking","reasoning").contains(k)){patchedField=k;patchedText=buffer.toString();}
                value=null;
            }
            if(value!=null)Json.put(block,k,value);
        }
        try { content.put(index,block); } catch(JSONException ex) { throw new IllegalArgumentException(ex); }
        // A content delta mutates a message in place. Without bumping the revision the cached
        // rows() kept serving the pre-delta text, so long reasoning looked frozen until the next
        // whole-message snapshot arrived.
        revision++;
        // The common streaming case is one growing text/thinking block. Patch that Row in the
        // cached list instead of re-parsing every message; otherwise every token rebuilt the whole
        // transcript (48–90 ms on a long chat).
        if(patchedField!=null && patchStreamRow(key,index,patchedText))return;
    }
    /** Updates one already-built row in place; returns false when the shape changed and rows() must rebuild. */
    private boolean patchStreamRow(String messageId,int index,String text){
        if(rowsCache==null)return false;
        String id=messageId+":"+index;
        for(int i=0;i<rowsCache.size();i++){
            Row row=rowsCache.get(i);
            if(row.id.equals(id)){
                // Replace the Row instead of mutating it: the adapter still holds the previous
                // object and compares text to decide whether the bound TextView needs a patch.
                Row next=row.copy();next.text=cleanReply(text,row.role);rowsCache.set(i,next);
                rowsRevision=revision;rowsError=error;return true;
            }
        }
        return false;
    }
    public List<Row> rows() {
        if(rowsCache!=null&&rowsRevision==revision&&java.util.Objects.equals(rowsError,error))return rowsCache;
        ArrayList<Row> result=new ArrayList<>(); Map<String,Row> calls=new HashMap<>();int turn=-1;
        for(Map.Entry<String,JSONObject> entry:messages.entrySet()) {
            JSONObject m=entry.getValue(); String role=Json.str(m,"role","assistant"); Object raw=m.opt("content");
            if(role.equals("user"))turn++;int first=result.size();
            JSONArray blocks=raw instanceof JSONArray?(JSONArray)raw:Json.arr(Json.obj("type","text","text",Json.text(raw)));
            String messageStatus=Json.str(m,"status");
            org.json.JSONObject meta=Json.object(m.opt("metadata"));
            String turnId=Json.str(Json.object(meta.opt("qwenpaw_transcript_position")),"turn_id");
            long sentAt=clock(Json.str(meta,"timestamp",Json.str(m,"created_at")));
            long finishedAt=clock(Json.str(meta,"finished_at"));
            for(int i=0;i<blocks.length();i++) {
                JSONObject b=Json.object(blocks.opt(i)); String type=Json.str(b,"type","text"); String key=entry.getKey()+":"+i;
                String envelope=Json.str(m,"type");
                String deliveryStatus=Json.str(b,"status",messageStatus);
                String blockPrefix="";
                if(type.equals("data") && b.optJSONObject("data")!=null && envelope.contains("call")) {b=b.optJSONObject("data");type=envelope;blockPrefix="data";}
                String callId=Json.str(b,"call_id",Json.str(b,"id",Json.str(m,"call_id")));
                if(type.equals("tool_call") || type.equals("tool_use") || type.equals("function_call") || type.equals("plugin_call") || type.equals("component_call") || type.equals("mcp_tool_call") || type.equals("mcp_call")) {
                    JSONObject f=b.optJSONObject("function"); if(f==null) f=b;
                    String kind=type.equals("plugin_call")?"plugin":type.equals("component_call")?"component":"tool";
                    Row r=calls.get(callId);
                    if(r==null) {r=new Row(callId.isEmpty()?key:"call:"+callId,kind,"assistant");result.add(r);if(!callId.isEmpty()) calls.put(callId,r);}
                    r.title=Json.str(f,"name",Json.str(b,"name","工具"));r.params=liveText(f,"arguments",entry.getKey(),i,blockPrefix);
                    if(r.params.isEmpty()) r.params=Json.text(b.opt("input"));
                    if(!kind.equals("tool"))r.raw=b.toString();
                    // A completed call message only means its arguments arrived, not that the tool finished.
                    if(Arrays.asList("canceled","cancelled").contains(deliveryStatus)){r.interrupted=true;r.done=true;}
                    if(Arrays.asList("failed","rejected").contains(deliveryStatus)){r.failed=true;r.done=true;}
                    continue;
                }
                if(type.equals("tool_result") || type.equals("function_call_output") || type.equals("plugin_call_output") || type.equals("component_call_output") || type.equals("mcp_tool_call_output") || type.equals("mcp_call_output") || (role.equals("tool") && !callId.isEmpty())) {
                    Object output=b.has("output")?liveText(b,"output",entry.getKey(),i,blockPrefix):b.has("content")?b.opt("content"):b.opt("text");
                    Row r=calls.get(callId);
                    String kind=type.equals("plugin_call_output")?"plugin":type.equals("component_call_output")?"component":"tool";
                    if(r==null) {r=new Row("call:"+callId,kind,"assistant");result.add(r);if(!callId.isEmpty())calls.put(callId,r);}
                    if(!r.kind.equals("tool")||!kind.equals("tool"))r.raw=b.toString();
                    r.title=Json.str(b,"name",r.title);r.text=toolText(output);
                    String state=Json.str(b,"state"), resultStatus=Json.str(b,"status",deliveryStatus);
                    r.interrupted=state.equals("interrupted") || resultStatus.equals("canceled") || resultStatus.equals("cancelled");
                    r.failed=state.equals("error") || state.equals("denied") || resultStatus.equals("failed") || resultStatus.equals("rejected");
                    r.done=r.interrupted || r.failed || (!Arrays.asList("created","in_progress","running").contains(resultStatus) && !Arrays.asList("pending","running","queued").contains(state));
                    // view_image / view_video / view_audio render their media through the
                    // collapsible tool row. Extracting the same embedded picture again produced a
                    // second, always-visible image card underneath the expanded row.
                    if(!inlineMediaTool(r.title))extractFiles(output,key,result,0);
                    continue;
                }
                if(Arrays.asList("file","image","video","audio","data").contains(type)) { extractFiles(b,key,result,0,role); continue; }
                Row r=new Row(key,type.equals("thinking") || type.equals("reasoning") || envelope.equals("reasoning")?"thinking":"text",role);
                r.messageId=entry.getKey();
                r.time=role.equals("user")?sentAt:(finishedAt>0?finishedAt:sentAt);
                r.text=liveText(b,"text",entry.getKey(),i,blockPrefix);
                if(r.text.isEmpty())r.text=liveText(b,"thinking",entry.getKey(),i,blockPrefix);
                if(r.text.isEmpty())r.text=liveText(b,"reasoning",entry.getKey(),i,blockPrefix);
                if(role.equals("assistant")&&r.kind.equals("text"))r.text=cleanReply(r.text,role);
                // A reasoning block reports its own finished_at, so "still reasoning" is known even
                // while the enclosing assistant message is only partially streamed.
                boolean reasoning=type.equals("thinking")||type.equals("reasoning")||envelope.equals("reasoning");
                r.done="completed".equals(messageStatus)
                    ||(reasoning&&b.has("finished_at")&&!b.isNull("finished_at"));
                r.interrupted=Arrays.asList("canceled","cancelled").contains(messageStatus);
                r.done|=r.interrupted;
                if(!r.text.isEmpty()) result.add(r);
            }
            if(role.equals("user")&&result.size()==first){Row placeholder=new Row(entry.getKey()+":question","text","user");placeholder.text="[无文字提问]";placeholder.time=sentAt;result.add(placeholder);}
            for(int i=first;i<result.size();i++){result.get(i).turn=turn;result.get(i).turnId=turnId;result.get(i).messageId=entry.getKey();if(role.equals("user")){result.get(i).delivery=delivery(entry.getKey());result.get(i).steer=steerStates.getOrDefault(entry.getKey(),"");result.get(i).steerReason=steerReasons.getOrDefault(entry.getKey(),"");}}
        }
        for(Row row:result) {
            // Later turns are finished by definition; the live turn only when the stream closed.
            boolean ended=row.turn<turn || endedTurns.contains(row.turn) || closed;
            if(!row.done && ended){row.done=true;row.interrupted=row.kind.equals("tool")||row.kind.equals("plugin")||row.kind.equals("component") || (row.kind.equals("thinking") && stoppedTurns.contains(row.turn));}
        }
        // A turn-level error marks the current turn, not individual tool failures.
        if(!error.isEmpty()) for(Row row:result) if(row.turn==turn) row.turnFailed=true;
        // Attachments stay outside collapsible process rows, including send_file_to_user outputs.
        if(!error.isEmpty()){Row warning=new Row("stream-error","text","system");warning.text=(cancelled?"**执行已中断**":"**生成失败**")+"\n\n"+error;warning.done=true;result.add(warning);}
        rowsCache=result;rowsRevision=revision;rowsError=error;
        return result;
    }
    /** Accepts the ISO timestamps the server stores; anything unparseable simply has no clock. */
    private static long clock(String iso){
        if(iso==null||iso.isBlank())return 0;
        long fast=fastClock(iso);
        if(fast!=Long.MIN_VALUE)return fast;
        try{return java.time.OffsetDateTime.parse(iso).toInstant().toEpochMilli();}catch(Exception ignored){}
        try{return java.time.LocalDateTime.parse(iso).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();}catch(Exception ignored){}
        return 0;
    }
    /**
     * Fast path for the ISO-8601 shape the server emits. rows() parses two timestamps per message,
     * and OffsetDateTime.parse alone was a measurable slice of the ~80 ms build on long chats.
     */
    private static long fastClock(String s){
        int n=s.length();
        if(n<19)return Long.MIN_VALUE;
        try{
            int y=digits4(s,0),mo=digits2(s,5),d=digits2(s,8),h=digits2(s,11),mi=digits2(s,14),se=digits2(s,17);
            long epoch=java.time.LocalDate.of(y,mo,d).toEpochDay()*86400L+h*3600L+mi*60L+se;
            int t=19;long millis=0;
            if(t<n&&s.charAt(t)=='.'){
                t++;int seen=0;long frac=0;
                while(t<n&&s.charAt(t)>='0'&&s.charAt(t)<='9'){if(seen<3){frac=frac*10+(s.charAt(t)-'0');seen++;}t++;}
                while(seen<3){frac*=10;seen++;}
                millis=frac;
            }
            int offset=0;
            if(t<n){
                char c=s.charAt(t);
                if(c=='+'||c=='-'){
                    if(t+5>=n)return Long.MIN_VALUE;
                    int oh=digits2(s,t+1),om=digits2(s,t+4);
                    offset=(oh*3600+om*60)*(c=='+'?1:-1);
                }else if(c!='Z')return Long.MIN_VALUE;
            }
            return (epoch-offset)*1000L+millis;
        }catch(Exception e){return Long.MIN_VALUE;}
    }
    private static int digits4(String s,int at){
        return (s.charAt(at)-'0')*1000+(s.charAt(at+1)-'0')*100+(s.charAt(at+2)-'0')*10+(s.charAt(at+3)-'0');
    }
    private static int digits2(String s,int at){
        return (s.charAt(at)-'0')*10+(s.charAt(at+1)-'0');
    }

    private String toolText(Object value) {
        if(value instanceof String s) {
            String cached=toolTexts.get(s);
            if(cached==null){cached=parseToolText(s);toolTexts.put(s,cached);}
            return cached;
        }
        return parseToolText(value);
    }
    private static String parseToolText(Object value) {
        Object parsed=value instanceof String?Json.parse((String)value):value;
        if(parsed instanceof JSONArray blocks) {
            ArrayList<String> texts=new ArrayList<>();for(int i=0;i<blocks.length();i++){JSONObject block=blocks.optJSONObject(i);if(block!=null&&Json.str(block,"type").equals("text"))texts.add(Json.str(block,"text"));}
            if(!texts.isEmpty())return String.join("\n",texts);
        }
        return Json.text(value);
    }
    private static boolean inlineMediaTool(String name){
        return "view_image".equals(name)||"view_video".equals(name)||"view_audio".equals(name);
    }
    private void extractFiles(Object raw,String key,List<Row> out,int depth) {
        extractFiles(raw,key,out,depth,"assistant");
    }
    /**
     * Some backends store attachment names as percent-encoded UTF-8 in the filename field.
     * Decode valid %XX runs while leaving literal '+' and malformed '%' sequences untouched;
     * URLDecoder would turn '+' into a space and fail the whole name on one stray percent sign.
     */
    static String decodeFileName(String value){
        if(value==null||value.indexOf('%')<0)return value;
        StringBuilder out=new StringBuilder(value.length());
        int i=0;
        while(i<value.length()){
            if(value.charAt(i)=='%'&&i+2<value.length()&&hex(value.charAt(i+1))>=0&&hex(value.charAt(i+2))>=0){
                java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream();
                while(i+2<value.length()&&value.charAt(i)=='%'&&hex(value.charAt(i+1))>=0&&hex(value.charAt(i+2))>=0){
                    bytes.write((hex(value.charAt(i+1))<<4)|hex(value.charAt(i+2)));i+=3;
                }
                out.append(new String(bytes.toByteArray(),java.nio.charset.StandardCharsets.UTF_8));
            }else out.append(value.charAt(i++));
        }
        return out.toString();
    }
    private static int hex(char c){
        if(c>='0'&&c<='9')return c-'0';
        if(c>='a'&&c<='f')return c-'a'+10;
        if(c>='A'&&c<='F')return c-'A'+10;
        return -1;
    }
    /** First non-blank string among {@code keys}; an empty value must not beat the fallback. */
    private static String firstText(org.json.JSONObject block,String fallback,String... keys){
        for(String k:keys){
            String v=Json.str(block,k);
            if(v!=null&&!v.isBlank()) return v;
        }
        return fallback.isBlank()?"文件":fallback;
    }

    private void extractFiles(Object raw,String key,List<Row> out,int depth,String role) {
        if(depth>8 || raw==null) return;
        if(raw instanceof String s) { if(s.startsWith("[") || s.startsWith("{")) { Object p=Json.parse(s); if(!(p instanceof String)) extractFiles(p,key,out,depth+1,role); } return; }
        if(raw instanceof JSONArray a) {for(int i=0;i<a.length();i++)extractFiles(a.opt(i),key+":"+i,out,depth+1,role);return;}
        if(!(raw instanceof JSONObject b)) return;
        JSONObject source=b.optJSONObject("source");
        String url=source==null?"":Json.str(source,"url");
        if(url.isEmpty()) for(String k:List.of("file_url","image_url","video_url","audio_url","file_id")) {
            Object value=b.opt(k); if(value instanceof String) url=(String)value; else if(value instanceof JSONObject o) url=Json.str(o,"url"); if(!url.isEmpty()) break;
        }
        // History re-serialises a stored picture as data:{mime};base64,... instead of a file path,
        // so a url-only check dropped every uploaded image on reopen.
        if(url.isEmpty() && source!=null && "base64".equals(Json.str(source,"type"))){
            String media=Json.str(source,"media_type");
            String data=Json.str(source,"data");
            if(!data.isEmpty() && media.startsWith("image/"))url="data:"+media+";base64,"+data;
        }
        if(!url.isEmpty()) {
            Row r=new Row(key+":file","file",role);r.url=url;
            String fallback=url.startsWith("data:")?"图片":url.substring(url.lastIndexOf('/')+1);
            // 服务端偶尔下发空字符串的 name，直接嵌套取值会把空串当成有效标题，卡片就成了空白。
            r.title=decodeFileName(firstText(b,fallback,"filename","file_name","name"));
            r.text=Json.str(b,"type","file"); r.done=true;
            // The block type is the only reliable signal: an uploaded picture is type=image with an
            // image_url, and the avatar bubble needs to know to draw a thumbnail instead of a file row.
            String media=Json.str(b,"type","");
            if(media.equals("image")||media.equals("video")||media.equals("audio"))r.mediaType=media;
            else if(url.startsWith("data:image/"))r.mediaType="image";
            else if(url.matches("(?i).*\\.(png|jpe?g|gif|webp|bmp)$"))r.mediaType="image";
            out.add(r);
        }
        for(String k:List.of("content","output","result")) if(b.has(k)) extractFiles(b.opt(k),key+":"+k,out,depth+1,role);
    }
    public static final class Row {
        public final String id,kind,role;
        public String text="",title="工具",params="",url="",messageId="",turnId="",outputPhase="",raw="";
        /** "image" / "video" / "audio" for attachment rows; empty for anything else. */
        public String mediaType="";
        /** 追发回执：空=普通消息；submitting/accepted/failed/unknown（applied 即清除）。 */
        public String steer="", steerReason="";
        public boolean done, interrupted, failed, turnFailed;
        /** Epoch millis for the bubble's clock: message time for users, finish time for replies. */
        public long time;
        public Delivery delivery=Delivery.SENT;
        public int turn=-1;
        public Row(String id,String kind,String role) {this.id=id;this.kind=kind;this.role=role;}
        Row copy(){
            Row r=new Row(id,kind,role);r.text=text;r.title=title;r.params=params;r.url=url;r.messageId=messageId;r.turnId=turnId;
            r.outputPhase=outputPhase;r.raw=raw;r.mediaType=mediaType;r.steer=steer;r.steerReason=steerReason;
            r.done=done;r.interrupted=interrupted;
            r.failed=failed;r.turnFailed=turnFailed;r.time=time;r.delivery=delivery;r.turn=turn;return r;
        }
        public String signature() {return kind+role+text+title+params+url+done+interrupted+failed+turn+turnId+messageId+outputPhase+delivery+mediaType+steer+steerReason+(time/60000);}
    }
}
