package cn.qwenpaw.android;

import java.util.*;

/**
 * Collapses each <em>contiguous</em> run of process rows into one disclosure.
 *
 * <p>The desktop console keeps the assistant's narration visible between tool rounds: "let me look
 * this up" → steps → "here is what I found". Grouping a whole turn into a single block (the old
 * behaviour) swallowed that narration, so an expanded turn read as a wall of tool calls. Segments
 * now break on any non-process row, and assistant prose stays in the transcript.
 *
 * <p>Segment ids are derived from the first child row ({@code process:<turn>:<rowId>}), which is
 * stable while a tool streams and across history reloads, so an open segment keeps its state.
 */
final class ProcessGroups {
    static boolean process(Transcript.Row row){return row.kind.equals("thinking")||row.kind.equals("tool")||row.kind.equals("plugin")||row.kind.equals("component");}
    /** Rows the transcript renders as part of a process disclosure (segment + its footer link). */
    static boolean ui(Transcript.Row row){return process(row)||row.kind.equals("processMore");}
    static String key(int turn,String firstId){return "process:"+turn+":"+firstId;}
    static String moreId(String segmentId){return "processMore:"+segmentId;}
    private static boolean assistantText(Transcript.Row row){return row.kind.equals("text")&&row.role.equals("assistant");}
    private static String messageKey(Transcript.Row row){return row.messageId.isEmpty()?row.id:row.messageId;}

    static List<Transcript.Row> project(List<Transcript.Row> source,boolean running,Map<String,Boolean> expanded){
        int lastTurn=-1;
        Map<Integer,String> finalMessages=new HashMap<>();
        for(Transcript.Row r:source){lastTurn=Math.max(lastTurn,r.turn);if(assistantText(r))finalMessages.put(r.turn,messageKey(r));}
        Set<Integer> laterProcess=new HashSet<>();
        for(int i=source.size()-1;i>=0;i--){
            Transcript.Row r=source.get(i);r.outputPhase="";
            if(process(r))laterProcess.add(r.turn);
            else if(assistantText(r)){
                boolean latest=messageKey(r).equals(finalMessages.get(r.turn));
                boolean live=running&&r.turn==lastTurn;
                r.outputPhase=!latest||(live&&laterProcess.contains(r.turn))?"intermediate":live?"streaming":"final";
            }
        }
        ArrayList<Transcript.Row> output=new ArrayList<>();
        for(int i=0;i<source.size();i++){
            Transcript.Row r=source.get(i);
            if(!process(r)){output.add(r);continue;}
            int turn=r.turn,end=i;
            while(end+1<source.size()&&process(source.get(end+1))&&source.get(end+1).turn==turn)end++;
            List<Transcript.Row> children=source.subList(i,end+1);
            boolean done=!(running&&turn==lastTurn);
            String segmentId=key(turn,children.get(0).id);
            boolean open=expanded.containsKey(segmentId)?Boolean.TRUE.equals(expanded.get(segmentId)):!done;
            output.add(group(segmentId,turn,children,done,open));
            if(open){
                output.addAll(children);
                Transcript.Row more=new Transcript.Row(moreId(segmentId),"processMore","assistant");
                more.turn=turn;more.params=segmentId;more.title="查看全部步骤";more.done=true;
                output.add(more);
            }
            i=end;
        }
        output=new ArrayList<>(attachFilesToReply(output));
        // While a turn is running but has produced nothing yet, keep a visible "thinking" row
        // so the wait never looks like a dead screen.
        if(running&&!hasAssistantOutput(output,lastTurn)){
            Transcript.Row typing=new Transcript.Row("typing:"+lastTurn,"typing","assistant");typing.turn=lastTurn;
            output.add(typing);
        }
        return output;
    }

    /** Builds the disclosure row for one segment. Summary counts only what is actually inside. */
    private static Transcript.Row group(String segmentId,int turn,List<Transcript.Row> children,boolean done,boolean open){
        Transcript.Row group=new Transcript.Row(segmentId,"process","assistant");group.turn=turn;group.done=done;
        long tools=children.stream().filter(x->x.kind.equals("tool")||x.kind.equals("plugin")||x.kind.equals("component")).count();
        long thoughts=children.stream().filter(x->x.kind.equals("thinking")).count();
        int count=Math.max(1,children.size());
        group.interrupted=children.stream().anyMatch(x->x.interrupted);
        group.failed=children.stream().anyMatch(x->x.failed||x.turnFailed);
        if(!done)group.title="正在执行中… · "+count+" 个步骤";
        else if(group.failed)group.title="执行失败 · "+count+" 个步骤";
        else if(group.interrupted)group.title="已取消 · "+count+" 个步骤";
        else group.title="已完成 "+count+" 个步骤";
        ArrayList<String> counts=new ArrayList<>();
        if(thoughts>0)counts.add(thoughts+" 段思考");
        if(tools>0)counts.add(tools+" 次工具调用");
        group.text=String.join(" · ",counts);
        group.params=Boolean.toString(open);
        return group;
    }

    /** All process rows behind a segment id, regardless of its current open state. */
    static List<Transcript.Row> segment(List<Transcript.Row> source,String segmentId){
        if(segmentId==null||!segmentId.startsWith("process:"))return List.of();
        int cut=segmentId.indexOf(':',8);
        if(cut<0)return List.of();
        int turn;
        try{turn=Integer.parseInt(segmentId.substring(8,cut));}catch(NumberFormatException e){return List.of();}
        String first=segmentId.substring(cut+1);
        ArrayList<Transcript.Row> out=new ArrayList<>();
        boolean collecting=false;
        for(Transcript.Row r:source){
            if(process(r)&&r.turn==turn){
                if(!collecting&&r.id.equals(first))collecting=true;
                if(collecting)out.add(r);
            }else if(collecting)break;
        }
        return out;
    }

    /**
     * Files the agent sends land under the turn's final reply instead of inside the process log.
     * The desktop transcript does the same, so a send_file_to_user result is read as part of the
     * answer rather than something to scroll back for.
     */
    private static ArrayList<Transcript.Row> attachFilesToReply(List<Transcript.Row> rows){
        Map<Integer,Integer> finals=new HashMap<>();
        for(int i=0;i<rows.size();i++){
            Transcript.Row r=rows.get(i);
            if(r.kind.equals("text")&&r.role.equals("assistant")&&"final".equals(r.outputPhase)) finals.put(r.turn,i);
        }
        if(finals.isEmpty()) return new ArrayList<>(rows);
        Map<Integer,List<Transcript.Row>> moved=new HashMap<>();
        ArrayList<Transcript.Row> out=new ArrayList<>(rows.size());
        for(int i=0;i<rows.size();i++){
            Transcript.Row r=rows.get(i);
            boolean file=r.kind.equals("file")&&r.role.equals("assistant");
            if(file&&finals.containsKey(r.turn)&&i<finals.get(r.turn)){
                moved.computeIfAbsent(r.turn,k->new ArrayList<>()).add(r);
                continue;
            }
            out.add(r);
            Integer end=finals.get(r.turn);
            if(end!=null&&i==end){
                List<Transcript.Row> queued=moved.remove(r.turn);
                if(queued!=null) out.addAll(queued);
            }
        }
        return out;
    }

    private static boolean hasAssistantOutput(List<Transcript.Row> rows,int turn){
        if(turn<0)return true;
        for(Transcript.Row row:rows) if(row.turn==turn && row.role.equals("assistant")) return true;
        return false;
    }

    /**
     * Pins the currently visible default into the explicit map when the reader pauses auto-follow.
     * Without this, a segment that was open because its turn was running collapsed at completion
     * and yanked the text the reader was looking at upward mid-screen.
     */
    static void freeze(List<Transcript.Row> rows,boolean running,Map<String,Boolean> expanded){
        int lastTurn=-1;for(Transcript.Row r:rows)lastTurn=Math.max(lastTurn,r.turn);
        for(int i=0;i<rows.size();i++){
            Transcript.Row r=rows.get(i);if(!process(r))continue;
            int turn=r.turn,end=i;
            while(end+1<rows.size()&&process(rows.get(end+1))&&rows.get(end+1).turn==turn)end++;
            boolean done=!(running&&turn==lastTurn);
            String id=key(turn,rows.get(i).id);
            // Only open segments need pinning: a completed segment is already collapsed by default,
            // and writing a false entry for every one of them bloated the map on long chats.
            if(!done&&!expanded.containsKey(id)){
                if(expanded.size()>=512){
                    Iterator<String> it=expanded.keySet().iterator();
                    for(int n=0;n<128&&it.hasNext();n++){it.next();it.remove();}
                }
                expanded.put(id,true);
            }
            i=end;
        }
    }
}
