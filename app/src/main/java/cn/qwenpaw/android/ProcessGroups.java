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

        // A finished turn folds into one disclosure, like the desktop transcript: the whole loop
        // (steps plus its intermediate narration) collapses under a single "已完成 N 个步骤" chip,
        // leaving only the final reply outside. The live turn keeps per-run chips so progress is
        // visible while the agent is still working.
        Map<Integer,List<Transcript.Row>> collapsedTurns=new LinkedHashMap<>();
        Set<String> hidden=new HashSet<>();
        for(Transcript.Row r:source){
            boolean live=running&&r.turn==lastTurn;
            if(live)continue;
            boolean intermediate=assistantText(r)&&!"final".equals(r.outputPhase);
            if(process(r)||intermediate){
                collapsedTurns.computeIfAbsent(r.turn,k->new ArrayList<>()).add(r);
            }
        }
        for(Map.Entry<Integer,List<Transcript.Row>> entry:collapsedTurns.entrySet()){
            boolean hasStep=entry.getValue().stream().anyMatch(ProcessGroups::process);
            if(!hasStep)continue;
            for(Transcript.Row r:entry.getValue())hidden.add(r.id);
        }

        ArrayList<Transcript.Row> output=new ArrayList<>();
        Set<Integer> inserted=new HashSet<>();
        for(int i=0;i<source.size();i++){
            Transcript.Row r=source.get(i);
            boolean live=running&&r.turn==lastTurn;
            if(live&&process(r)){
                int turn=r.turn,end=i;
                while(end+1<source.size()&&process(source.get(end+1))&&source.get(end+1).turn==turn)end++;
                List<Transcript.Row> children=source.subList(i,end+1);
                String segmentId=key(turn,children.get(0).id);
                // A run counts as finished only once the agent has moved on to new narration after
                // it. Steps completing is not enough: the model often pauses between a tool result
                // and its next thought, and marking the chip green there made it flip back to
                // "正在执行中" as soon as the next step arrived. If the pause is real, the chip stays
                // spinning/open until the next assistant text lands (or the turn ends).
                boolean childrenDone=children.stream().allMatch(x->x.done||x.failed||x.interrupted);
                boolean segmentDone=childrenDone&&hasLaterNarration(source,end,turn);
                // Only a run that is still going can be opened inline. Once it is complete the
                // capsule itself opens the full-step sheet; keeping children in the transcript
                // made a finished 25-step block pour into the conversation.
                boolean open=!segmentDone&&(expanded.containsKey(segmentId)?Boolean.TRUE.equals(expanded.get(segmentId)):true);
                output.add(group(segmentId,turn,children,segmentDone,open));
                if(open)output.addAll(children);
                i=end;
                continue;
            }
            if(!live&&hidden.contains(r.id)){
                if(inserted.add(r.turn)){
                    List<Transcript.Row> children=collapsedTurns.get(r.turn);
                    String groupId=turnKey(r.turn);
                    // A finished turn is a two-level disclosure: opening it reveals the
                    // intermediate narration and one capsule per contiguous run, not the raw
                    // steps. Each of those capsules then opens its own full-step sheet.
                    boolean open=expanded.containsKey(groupId)&&Boolean.TRUE.equals(expanded.get(groupId));
                    output.add(group(groupId,r.turn,children,true,open));
                    if(open)output.addAll(expandedTurn(source,r.turn));
                }
                continue;
            }
            output.add(r);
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

    /** Contents of an opened finished turn: intermediate prose plus one closed capsule per run. */
    private static List<Transcript.Row> expandedTurn(List<Transcript.Row> source,int turn){
        ArrayList<Transcript.Row> output=new ArrayList<>();
        for(int i=0;i<source.size();i++){
            Transcript.Row child=source.get(i);
            if(child.turn!=turn)continue;
            if(assistantText(child)&&"intermediate".equals(child.outputPhase)){
                output.add(child);
                continue;
            }
            if(!process(child))continue;
            int end=i;
            while(end+1<source.size()&&source.get(end+1).turn==turn&&process(source.get(end+1)))end++;
            List<Transcript.Row> run=source.subList(i,end+1);
            output.add(group(key(turn,run.get(0).id),turn,run,true,false));
            i=end;
        }
        return output;
    }

    /** True when an assistant text block of the same turn appears after {@code end}. */
    private static boolean hasLaterNarration(List<Transcript.Row> source,int end,int turn){
        for(int j=end+1;j<source.size();j++){
            Transcript.Row r=source.get(j);
            if(r.turn!=turn)return false;
            if(assistantText(r))return true;
        }
        return false;
    }

    static String turnKey(int turn){return "process:"+turn;}
    /** The whole-turn disclosure id has no per-segment suffix: process:3 vs process:3:firstRow. */
    static boolean turnGroup(String id){return id!=null&&id.startsWith("process:")&&id.indexOf(':',8)<0;}

    private static Transcript.Row moreRow(int turn,String groupId){
        Transcript.Row more=new Transcript.Row(moreId(groupId),"processMore","assistant");
        more.turn=turn;more.params=groupId;more.title="查看全部步骤";more.done=true;
        return more;
    }

    /** Builds the disclosure row for one segment. Summary counts only what is actually inside. */
    private static Transcript.Row group(String segmentId,int turn,List<Transcript.Row> children,boolean done,boolean open){
        Transcript.Row group=new Transcript.Row(segmentId,"process","assistant");group.turn=turn;group.done=done;
        long tools=children.stream().filter(x->x.kind.equals("tool")||x.kind.equals("plugin")||x.kind.equals("component")).count();
        long thoughts=children.stream().filter(x->x.kind.equals("thinking")).count();
        long texts=children.stream().filter(ProcessGroups::assistantText).count();
        int count=(int)Math.max(1,children.stream().filter(ProcessGroups::process).count());
        group.interrupted=children.stream().anyMatch(x->x.interrupted);
        // A failed step is an event inside the run, not the run's own outcome. Keeping the red
        // warning on the row makes it findable when expanded; the capsule still reads as completed
        // instead of turning the whole 25-step block into "执行失败".
        group.failed=false;
        if(!done)group.title="正在执行中… · "+count+" 个步骤";
        else if(group.interrupted)group.title="已取消 · "+count+" 个步骤";
        else group.title="已完成 "+count+" 个步骤";
        ArrayList<String> counts=new ArrayList<>();
        if(thoughts>0)counts.add(thoughts+" 段思考");
        if(tools>0)counts.add(tools+" 次工具调用");
        if(texts>0)counts.add(texts+" 段中间输出");
        group.text=String.join(" · ",counts);
        group.params=Boolean.toString(open);
        return group;
    }

    /** All process rows behind a segment id, regardless of its current open state. */
    static List<Transcript.Row> segment(List<Transcript.Row> source,String segmentId){
        if(segmentId==null||!segmentId.startsWith("process:"))return List.of();
        int cut=segmentId.indexOf(':',8);
        int turn;
        try{turn=Integer.parseInt(cut<0?segmentId.substring(8):segmentId.substring(8,cut));}catch(NumberFormatException e){return List.of();}
        ArrayList<Transcript.Row> out=new ArrayList<>();
        if(cut<0){
            // Whole finished turn: every step, in transcript order.
            for(Transcript.Row r:source)if(process(r)&&r.turn==turn)out.add(r);
            return out;
        }
        String first=segmentId.substring(cut+1);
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

}
