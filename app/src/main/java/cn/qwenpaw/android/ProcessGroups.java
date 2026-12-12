package cn.qwenpaw.android;

import java.util.*;

/** One disclosure per turn; visible events always retain transcript order. */
final class ProcessGroups {
    static boolean process(Transcript.Row row){return row.kind.equals("thinking")||row.kind.equals("tool")||row.kind.equals("plugin")||row.kind.equals("component");}
    static String key(int turn){return "process:"+turn;}
    private static boolean assistantText(Transcript.Row row){return row.kind.equals("text")&&row.role.equals("assistant");}
    private static String messageKey(Transcript.Row row){return row.messageId.isEmpty()?row.id:row.messageId;}
    static List<Transcript.Row> project(List<Transcript.Row> source,boolean running,Map<String,Boolean> expanded){
        Map<Integer,List<Transcript.Row>> groups=new LinkedHashMap<>();int lastTurn=-1;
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
        Set<String> collapsed=new HashSet<>();
        for(Transcript.Row r:source){
            boolean finished=!(running&&r.turn==lastTurn);
            if(process(r)||(finished&&assistantText(r)&&!messageKey(r).equals(finalMessages.get(r.turn)))){
                groups.computeIfAbsent(r.turn,k->new ArrayList<>()).add(r);collapsed.add(r.id);
            }
        }
        ArrayList<Transcript.Row> output=new ArrayList<>();Set<Integer> inserted=new HashSet<>();
        for(Transcript.Row r:source){
            if(!collapsed.contains(r.id)){output.add(r);continue;}
            List<Transcript.Row> children=groups.get(r.turn);boolean done=!(running&&r.turn==lastTurn);
            boolean open=expanded.getOrDefault(key(r.turn),!done);
            if(inserted.add(r.turn)){
                Transcript.Row group=new Transcript.Row(key(r.turn),"process","assistant");group.turn=r.turn;group.done=done;
                long tools=children.stream().filter(x->x.kind.equals("tool")||x.kind.equals("plugin")||x.kind.equals("component")).count();
                long thoughts=children.stream().filter(x->x.kind.equals("thinking")).count();
                long texts=children.stream().filter(ProcessGroups::assistantText).count();
                long steps=children.size()-texts;
                group.interrupted=children.stream().anyMatch(x->x.interrupted);
                group.failed=children.stream().anyMatch(x->x.turnFailed);
                int count=(int)Math.max(1,steps);
                if(!done)group.title="正在执行中… · "+count+" 个步骤";
                else if(group.failed)group.title="执行失败 · "+count+" 个步骤";
                else if(group.interrupted)group.title="已取消 · "+count+" 个步骤";
                else group.title="已完成 "+count+" 个步骤";
                ArrayList<String> counts=new ArrayList<>();
                if(thoughts>0)counts.add(thoughts+" 段思考");if(tools>0)counts.add(tools+" 次插件/工具调用");if(texts>0)counts.add(texts+" 段中间输出");
                group.text=String.join(" · ",counts);
                group.params=Boolean.toString(open);output.add(group);
            }
            // The disclosure controls visibility, never the location of later Loop events.
            if(open)output.add(r);
        }
        output=attachFilesToReply(output);
        // While a turn is running but has produced nothing yet, keep a visible "thinking" row
        // so the wait never looks like a dead screen.
        if(running && !hasAssistantOutput(output,lastTurn)){
            Transcript.Row typing=new Transcript.Row("typing:"+lastTurn,"typing","assistant");typing.turn=lastTurn;
            output.add(typing);
        }
        return output;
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
    static void freeze(List<Transcript.Row> rows,boolean running,Map<String,Boolean> expanded){
        for(Transcript.Row r:project(rows,running,expanded))if(r.kind.equals("process")){
            if(!expanded.containsKey(r.id)&&expanded.size()>512){
                Iterator<String> it=expanded.keySet().iterator();
                for(int i=0;i<128&&it.hasNext();i++){it.next();it.remove();}
            }
            expanded.putIfAbsent(r.id,Boolean.parseBoolean(r.params));
        }
    }
}
