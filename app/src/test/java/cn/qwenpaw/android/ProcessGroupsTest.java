package cn.qwenpaw.android;

import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

public class ProcessGroupsTest {
    private List<String> ids(List<Transcript.Row> rows){return rows.stream().map(r->r.id).toList();}
    private List<String> visibleNonProcess(List<Transcript.Row> rows){return rows.stream().filter(r->!ProcessGroups.ui(r)).map(r->r.id).toList();}
    private List<Transcript.Row> loopTurn(){return List.of(row("think1","thinking",0),row("explain1","text",0),row("call1","tool",0),row("think2","thinking",0),row("explain2","text",0),row("call2","tool",0),row("file","file",0),row("think3","thinking",0),row("answer","text",0));}
    /** Same turn with the last tool still running; the earlier runs are done. */
    private List<Transcript.Row> liveLoopTurn(){
        List<Transcript.Row> rows=new ArrayList<>(loopTurn());
        rows.get(5).done=false;
        return rows;
    }
    private static Transcript.Row row(String id,String kind,int turn){Transcript.Row r=new Transcript.Row(id,kind,"assistant");r.turn=turn;r.text=id;r.done=true;return r;}
    private List<Transcript.Row> turn(){return List.of(row("thought","thinking",0),row("tool1","tool",0),row("file","file",0),row("thought2","thinking",0),row("tool2","tool",0),row("answer","text",0));}

    @Test public void surveyRowsStayStandaloneOutsideAnyStepGroup(){
        Transcript.Row survey=new Transcript.Row("survey1","tool","assistant");
        survey.turn=0;survey.done=true;survey.title="question_modal";
        survey.params="{\"title\":\"测试问卷\",\"questions\":[{\"title\":\"题\",\"type\":\"single\",\"options\":[\"A\"]}]}";
        List<Transcript.Row> source=new ArrayList<>(List.of(row("think1","thinking",0),survey,row("think2","thinking",0),row("answer","text",0)));
        List<Transcript.Row> out=ProcessGroups.project(source,false,new HashMap<>());
        assertEquals(List.of("process:0:think1","survey1","process:0:think2","answer"),ids(out));
        assertTrue(ids(out).contains("survey1"));
        assertFalse(ProcessGroups.process(survey));
        assertFalse(ProcessGroups.ui(survey));
    }

    @Test public void completedTurnKeepsProseAndFoldsEachRunSeparately(){
        List<Transcript.Row> out=ProcessGroups.project(loopTurn(),false,new HashMap<>());
        assertEquals(List.of("process:0:think1","explain1","process:0:call1","explain2","process:0:call2","process:0:think3","answer","file"),ids(out));
        assertEquals(4,out.stream().filter(r->r.kind.equals("process")).count());
        assertTrue(out.stream().noneMatch(r->ProcessGroups.turnGroup(r.id)));
        assertEquals("已完成 1 个步骤",out.get(0).title);
    }

    @Test public void eachContiguousRunGetsItsOwnDisclosureWhileRunning(){
        List<Transcript.Row> out=ProcessGroups.project(liveLoopTurn(),true,new HashMap<>());
        assertEquals(List.of("已完成 1 个步骤","已完成 2 个步骤",
            "正在执行中… · 1 个步骤","已完成 1 个步骤"),
            out.stream().filter(r->r.kind.equals("process")).map(r->r.title).toList());
        assertEquals(4,out.stream().filter(r->r.kind.equals("process")).count());
    }

    @Test public void finishedRunsInsideARunningTurnAreCheckedAndCollapsed(){
        List<Transcript.Row> out=ProcessGroups.project(loopTurn(),true,new HashMap<>());
        assertEquals(4,out.stream().filter(r->r.kind.equals("process")).count());
        assertTrue(out.stream().filter(r->r.kind.equals("process")).allMatch(r->r.params.equals("false")&&r.title.startsWith("已完成")));
        assertEquals(0,out.stream().filter(r->r.kind.equals("tool")||r.kind.equals("thinking")||r.kind.equals("processMore")).count());
    }

    @Test public void completedTurnStartsCollapsedAndOnlyRunningSegmentsStartOpen(){
        List<Transcript.Row> done=ProcessGroups.project(loopTurn(),false,new HashMap<>());
        assertTrue(done.stream().filter(r->r.kind.equals("process")).noneMatch(r->"true".equals(r.params)));
        List<Transcript.Row> live=ProcessGroups.project(liveLoopTurn(),true,new HashMap<>());
        assertEquals(1,live.stream().filter(r->r.kind.equals("process")&&r.params.equals("true")).count());
        assertEquals("正在执行中… · 1 个步骤",live.stream().filter(r->r.kind.equals("process")&&r.params.equals("true")).findFirst().orElseThrow().title);
    }

    @Test public void completedLiveRunsStayCollapsedEvenWithStoredExpansion(){
        Map<String,Boolean> state=new HashMap<>();
        state.put("process:0:think1",true);
        List<Transcript.Row> out=ProcessGroups.project(liveLoopTurn(),true,state);
        assertFalse(ids(out).contains("think1")); // completed: children go to the full-step sheet
        assertFalse(ids(out).contains("call1"));
        assertTrue(ids(out).contains("call2")); // the still-running segment is open by default
        assertEquals(0,out.stream().filter(r->r.kind.equals("processMore")).count());
    }

    @Test public void explicitCollapseSurvivesFurtherStreamUpdates(){
        Map<String,Boolean> state=new HashMap<>();
        state.put("process:0:think1",false);
        assertFalse(ProcessGroups.project(loopTurn(),true,state).stream().anyMatch(r->r.params.equals("true")&&r.id.equals("process:0:think1")));
    }

    @Test public void footerRowIsNeverGenerated(){
        Map<String,Boolean> state=new HashMap<>();
        state.put("process:0",true);
        List<Transcript.Row> finished=ProcessGroups.project(loopTurn(),false,state);
        assertEquals(0,finished.stream().filter(r->r.kind.equals("processMore")).count());
        assertFalse(ids(finished).contains("think1"));
        List<Transcript.Row> live=ProcessGroups.project(liveLoopTurn(),true,new HashMap<>());
        assertEquals(0,live.stream().filter(r->r.kind.equals("processMore")).count());
    }

    @Test public void segmentReturnsChildrenEvenWhenCollapsed(){
        List<Transcript.Row> source=loopTurn();
        assertEquals(List.of("call1","think2"),ids(ProcessGroups.segment(source,"process:0:call1")));
        assertEquals(List.of("think1","call1","think2","call2","think3"),ids(ProcessGroups.segment(source,"process:0")));
        assertTrue(ProcessGroups.segment(source,"process:0:nope").isEmpty());
    }

    @Test public void earlierTurnsFoldIntoOneChipWhileTheLastTurnRuns(){
        List<Transcript.Row> two=new ArrayList<>(turn());
        Transcript.Row next=row("next","thinking",1);next.done=false;two.add(next);
        List<Transcript.Row> out=ProcessGroups.project(two,true,new HashMap<>());
        assertEquals(3,out.stream().filter(r->r.kind.equals("process")).count());
        assertEquals("false",out.get(0).params);
        Transcript.Row lastChip=out.stream().filter(r->r.kind.equals("process")).reduce((a,b)->b).orElseThrow();
        assertEquals("true",lastChip.params); // the running turn's segment is open
    }

    @Test public void completedStepsWaitForNextNarrationBeforeTurningGreen(){
        Transcript.Row tool=row("slow","tool",0);tool.done=true;
        List<Transcript.Row> pending=ProcessGroups.project(List.of(tool),true,new HashMap<>());
        assertEquals("正在执行中… · 1 个步骤",pending.get(0).title);
        assertEquals("true",pending.get(0).params);
        List<Transcript.Row> withNarration=ProcessGroups.project(List.of(tool,row("narration","text",0)),true,new HashMap<>());
        assertEquals("已完成 1 个步骤",withNarration.get(0).title);
        assertEquals("false",withNarration.get(0).params);
    }

    @Test public void finishedTurnIgnoresLiveSegmentExpansionAndFoldsShut(){
        Map<String,Boolean> state=new HashMap<>();
        state.put("process:0:thought",true);
        List<Transcript.Row> out=ProcessGroups.project(turn(),false,state);
        assertEquals(2,out.stream().filter(r->r.kind.equals("process")).count());
        assertTrue(out.stream().filter(r->r.kind.equals("process")).noneMatch(r->"true".equals(r.params)));
    }

    @Test public void finishedTurnHasOnlyPerRunCapsules(){
        Map<String,Boolean> state=new HashMap<>();
        state.put("process:0",true);
        List<Transcript.Row> out=ProcessGroups.project(turn(),false,state);
        assertEquals(2,out.stream().filter(r->r.kind.equals("process")).count());
        assertTrue(out.stream().noneMatch(r->ProcessGroups.turnGroup(r.id)));
        assertFalse(ids(out).contains("tool1"));
        assertTrue(ids(out).contains("process:0:thought"));
        assertTrue(ids(out).contains("process:0:thought2"));
        assertTrue(out.stream().filter(r->r.kind.equals("process")).noneMatch(r->"true".equals(r.params)));
    }

    @Test public void filesTrailTheFinalReply(){
        List<Transcript.Row> out=ProcessGroups.project(loopTurn(),false,new HashMap<>());
        assertEquals("file",out.get(out.size()-1).id);
        assertEquals("answer",out.get(out.size()-2).id);
    }

    @Test public void officialStepTitlesAndCounts(){
        List<Transcript.Row> source=List.of(row("p","plugin",0),row("t","thinking",0),row("a","text",0));
        List<Transcript.Row> done=ProcessGroups.project(source,false,new HashMap<>());
        assertEquals("已完成 2 个步骤",done.get(0).title);
        assertEquals("1 段思考 · 1 次工具调用",done.get(0).text);
        source.get(0).done=false;
        List<Transcript.Row> running=ProcessGroups.project(source,true,new HashMap<>());
        assertEquals("正在执行中… · 2 个步骤",running.get(0).title);
        source.get(0).done=true;
        source.get(0).failed=true;
        Transcript.Row failedChip=ProcessGroups.project(source,false,new HashMap<>()).get(0);
        assertEquals("已完成 2 个步骤",failedChip.title);
        assertFalse(failedChip.failed);
        source.get(0).failed=false;source.get(0).interrupted=true;
        assertEquals("已取消 · 2 个步骤",ProcessGroups.project(source,false,new HashMap<>()).get(0).title);
        source.get(0).interrupted=false;source.get(0).turnFailed=true;
        assertEquals("已完成 2 个步骤",ProcessGroups.project(source,false,new HashMap<>()).get(0).title);
    }

    @Test public void failedStepStaysFailedButCapsuleStaysCompleted(){
        List<Transcript.Row> source=new ArrayList<>(turn());
        source.get(1).failed=true;
        Map<String,Boolean> state=new HashMap<>();
        state.put("process:0",true);
        List<Transcript.Row> out=ProcessGroups.project(source,false,state);
        Transcript.Row capsule=out.get(0);
        assertEquals("已完成 2 个步骤",capsule.title);
        assertFalse(capsule.failed);
        assertFalse(out.stream().anyMatch(r->r.id.equals("tool1"))); // sheet data, not inline
        assertTrue(ProcessGroups.segment(source,"process:0").stream().anyMatch(r->r.id.equals("tool1")&&r.failed));
    }

    @Test public void intermediateTextIsNotSwallowedByTheDisclosure(){
        Transcript transcript=new Transcript();org.json.JSONArray fixture=Json.arr();
        for(int loop=0;loop<3;loop++){
            fixture.put(Json.obj("object","message","id","think"+loop,"type","reasoning","content","思考"+loop));
            fixture.put(Json.obj("object","message","id","text"+loop,"content","中间说明"+loop));
            fixture.put(Json.obj("object","message","id","tool"+loop,"content",Json.arr(Json.obj("type","tool_call","call_id","call"+loop,"name","query","arguments","{}"))));
            fixture.put(Json.obj("object","message","id","result"+loop,"content",Json.arr(Json.obj("type","tool_result","call_id","call"+loop,"output","结果"+loop))));
        }
        fixture.put(Json.obj("object","message","id","final","content","最终回复"));
        for(int i=0;i<fixture.length();i++)transcript.accept(fixture.optJSONObject(i));
        List<Transcript.Row> projected=ProcessGroups.project(transcript.rows(),true,new HashMap<>());
        assertEquals(List.of("process:-1:think0:0","think0:0","text0:0",
            "process:-1:call:call0","call:call0","think1:0","text1:0",
            "process:-1:call:call1","call:call1","think2:0","text2:0",
            "process:-1:call:call2","final:0"),
            ids(projected.stream().filter(r->!r.kind.equals("processMore")).toList()));
        assertEquals("intermediate",projected.stream().filter(r->r.id.equals("text0:0")).findFirst().orElseThrow().outputPhase);
    }

    @Test public void finalMessageKeepsAllTextBlocksAndFiles(){
        Transcript t=new Transcript();t.history(Json.arr(
            Json.obj("id","u","role","user","content","报告"),
            Json.obj("id","progress","role","assistant","content","开始生成"),
            Json.obj("id","final","role","assistant","content",Json.arr(
                Json.obj("type","text","text","报告已完成"),
                Json.obj("type","file","filename","report.md","file_url","/files/report.md"),
                Json.obj("type","text","text","请查看附件")))));
        assertEquals(List.of("u:0","progress:0","final:0","final:2","final:1:file"),ids(ProcessGroups.project(t.rows(),false,new HashMap<>())));
    }

    @Test public void historyMessagesShareTurnAcrossThinkingToolAndResult(){
        Transcript t=new Transcript();t.history(Json.arr(Json.obj("id","u","role","user","content","hello"),Json.obj("id","a","type","reasoning","content","thinking"),Json.obj("id","b","content","answer"),Json.obj("id","u2","role","user","content","next"),Json.obj("id","a2","content","reply")));
        assertEquals(List.of(0,0,0,1,1),t.rows().stream().map(x->x.turn).toList());
    }

    @Test public void longFinishedTurnKeepsOnlyStepChips(){
        List<Transcript.Row> source=new ArrayList<>();
        for(int i=0;i<290;i++){
            source.add(row("step"+i,i%2==0?"tool":"thinking",0));
            if(i==100)source.add(row("narrative","text",0));
        }
        source.add(row("final","text",0));
        List<Transcript.Row> collapsed=ProcessGroups.project(source,false,new HashMap<>());
        assertEquals(4,collapsed.size());
        assertEquals("narrative",collapsed.get(1).id);
        assertTrue(collapsed.stream().noneMatch(r->r.id.equals("step0")));
        assertEquals(2,collapsed.stream().filter(r->r.kind.equals("process")).count());
        assertTrue(collapsed.stream().noneMatch(r->ProcessGroups.turnGroup(r.id)));
        assertTrue(collapsed.stream().filter(r->r.kind.equals("process")).allMatch(r->"false".equals(r.params)));
        assertEquals(0,collapsed.stream().filter(r->r.kind.equals("processMore")).count());
        assertEquals(290,ProcessGroups.segment(source,"process:0").size());
    }

    @Test public void emptyProcessNeverCreatesADisclosure(){
        List<Transcript.Row> out=ProcessGroups.project(List.of(row("u","text",0),row("a","text",0)),false,new HashMap<>());
        assertTrue(out.stream().noneMatch(r->r.kind.equals("process")));
    }
}
