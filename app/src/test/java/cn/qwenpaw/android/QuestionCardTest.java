package cn.qwenpaw.android;

import org.json.JSONObject;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

/** Survey paging, conditions and the answer payload must match the question-modal plugin's contract. */
public class QuestionCardTest {
    private static String payload(){
        return "{\"title\":\"随便问几个\",\"questions\":["
            + "{\"title\":\"你更想优先干啥？\",\"type\":\"single\","
            + "  \"options\":[\"写代码\",\"文档\",\"先聊天\"],\"recommended\":\"写代码\"},"
            + "{\"title\":\"常用技术栈？\",\"type\":\"multi\","
            + "  \"options\":[\"Java\",\"Vue\",\"Python\"],\"recommended\":[\"Java\",\"Vue\"]},"
            + "{\"title\":\"补充说明\",\"type\":\"text\",\"optional\":true},"
            + "{\"title\":\"要不要继续？\",\"type\":\"single\",\"options\":[\"要\",\"不要\"],"
            + "  \"showIf\":{\"q0\":[\"写代码\"]}}"
            + "]}";
    }

    private static QuestionCard.Survey survey(){
        return QuestionCard.parse(Json.object(Json.parse(payload())));
    }

    @Test public void parsesStemsOptionsAndRecommended(){
        QuestionCard.Survey s=survey();
        assertEquals("随便问几个",s.title);
        assertEquals(4,s.questions.size());
        assertEquals("你更想优先干啥？",s.questions.get(0).title);
        assertEquals(3,s.questions.get(0).options.size());
        assertEquals(List.of("写代码"),s.questions.get(0).recommended);
        assertEquals(List.of("Java","Vue"),s.questions.get(1).recommended);
        assertTrue(s.questions.get(2).optional);
    }

    @Test public void conditionalQuestionHidesUntilParentMatches(){
        QuestionCard.Survey s=survey();
        assertEquals(3,QuestionCard.visiblePages(s).size());
        s.selected.get(0).add("写代码");
        assertEquals(4,QuestionCard.visiblePages(s).size());
        s.selected.get(0).clear();
        s.selected.get(0).add("文档");
        assertEquals(3,QuestionCard.visiblePages(s).size());
    }

    @Test public void typingAShowIfParentAlsoRevealsTheChild(){
        QuestionCard.Survey s=survey();
        s.freeText.put(0,"我选写代码吧");
        assertEquals(4,QuestionCard.visiblePages(s).size());
    }

    @Test public void answerPayloadUsesArraysForMultiAndStringsForSingle(){
        QuestionCard.Survey s=survey();
        s.selected.get(0).add("写代码");
        s.selected.get(1).add("Java");
        s.selected.get(1).add("Vue");
        s.freeText.put(2,"随便聊聊");
        JSONObject answers=QuestionCard.answers(s);
        assertEquals("写代码",answers.optString("q0"));
        assertEquals(2,answers.optJSONArray("q1").length());
        assertEquals("随便聊聊",answers.optString("q2"));
    }

    @Test public void hiddenQuestionsAreNotSubmitted(){
        QuestionCard.Survey s=survey();
        s.selected.get(3).add("要");
        assertFalse(QuestionCard.answers(s).has("q3"));
    }

    @Test public void unansweredOptionalQuestionIsOmitted(){
        QuestionCard.Survey s=survey();
        assertEquals(0,QuestionCard.answeredCount(s));
        assertFalse(QuestionCard.answers(s).has("q2"));
    }

    @Test public void summaryReportsProgress(){
        QuestionCard.Survey s=survey();
        // Answering with 文档 keeps q3 hidden, so the denominator stays at the three visible pages.
        s.selected.get(0).add("文档");
        assertTrue(QuestionCard.summary(s).contains("已回答 1/3"));
        s.answered=true;
        assertTrue(QuestionCard.summary(s).contains("已作答"));
    }

    /** Choosing the branch that reveals q3 must raise the denominator too, not just the numerator. */
    @Test public void summaryCountsPagesRevealedByConditions(){
        QuestionCard.Survey s=survey();
        s.selected.get(0).add("写代码");
        assertTrue(QuestionCard.summary(s).contains("已回答 1/4"));
    }

    @Test public void decisionsFromTheServerRestoreAnsweredState(){
        QuestionCard.Survey s=survey();
        JSONObject decisions=Json.obj(
            "per_question",Json.arr(
                Json.obj("index",0,"title","你更想优先干啥？","answer","写代码"),
                Json.obj("index",1,"title","常用技术栈？","answer","Java、Vue")
            ));
        QuestionCard.applyDecisions(s,decisions);
        assertTrue(s.selected.get(0).contains("写代码"));
        assertTrue(s.selected.get(1).contains("Java"));
        assertTrue(s.selected.get(1).contains("Vue"));
    }

    @Test public void reviewAnswersResolutionOtherAndAttachments(){
        QuestionCard.Survey s=survey();
        s.selected.get(0).add(QuestionCard.OTHER);
        s.freeText.put(0,"全都想要");
        s.attachments.get(0).add(Json.obj("url","/media/a.png","file_name","a.png","size",12));
        s.selected.get(1).add("Java");
        s.selected.get(1).add("Vue");
        s.skipped.add(2);
        s.freeText.put(3,"要");
        assertEquals(List.of("全都想要","附件：a.png"),QuestionCard.reviewAnswers(s,0));
        assertEquals(List.of("Java","Vue"),QuestionCard.reviewAnswers(s,1));
        assertEquals(List.of("要"),QuestionCard.reviewAnswers(s,3));
    }

    @Test public void emptyPayloadDoesNotCrash(){
        QuestionCard.Survey s=QuestionCard.parse(new JSONObject());
        assertTrue(s.questions.isEmpty());
        assertEquals(0,QuestionCard.visiblePages(s).size());
    }

    // ───────────── full contract (plugin 3.x) ─────────────

    @Test public void wireAnswersCarriesTypeValueOtherSkippedAndAttachments(){
        QuestionCard.Survey s=survey();
        s.selected.get(0).add(QuestionCard.OTHER);
        s.freeText.put(0,"都要");
        s.attachments.get(0).add(Json.obj("url","/media/a.png","file_name","a.png","size",12));
        s.selected.get(1).add("Java");
        s.selected.get(1).add(QuestionCard.OTHER);
        s.freeText.put(1,"Rust");
        s.freeText.put(2,"补充内容");
        JSONObject wire=QuestionCard.wireAnswers(s);
        JSONObject q0=wire.optJSONObject("q0");
        assertEquals("single",q0.optString("type"));
        assertEquals(QuestionCard.OTHER,q0.optString("value"));
        assertEquals("都要",q0.optString("other"));
        assertEquals(1,q0.optJSONArray("attachments").length());
        JSONObject q1=wire.optJSONObject("q1");
        assertEquals("multi",q1.optString("type"));
        assertEquals(2,q1.optJSONArray("value").length());
        assertEquals("Rust",q1.optString("other"));
        JSONObject q2=wire.optJSONObject("q2");
        assertEquals("text",q2.optString("type"));
        assertEquals("补充内容",q2.optString("value"));
        // hidden showIf child must not travel
        assertFalse(wire.has("q3"));
    }

    @Test public void textQuestionCarriesAttachmentsThroughWireAndStateRoundTrip(){
        QuestionCard.Survey s=survey();
        s.freeText.put(2,"看附件");
        s.attachments.get(2).add(Json.obj("url","/vol1/media/a.png","file_name","a.png","size",12));
        JSONObject wire=QuestionCard.wireAnswers(s);
        JSONObject q2=wire.optJSONObject("q2");
        assertEquals("text",q2.optString("type"));
        assertEquals(1,q2.optJSONArray("attachments").length());
        // Server echoes the same answer object as state; the attachment must survive.
        QuestionCard.Survey restored=survey();
        QuestionCard.applyState(restored, Json.obj("answers",Json.obj("q2",q2)), null);
        assertEquals(1,restored.attachments.get(2).size());
        assertEquals(List.of("看附件","附件：a.png"),QuestionCard.reviewAnswers(restored,2));
        // Removing the attachment must send an explicit empty list so the server clears it.
        s.attachments.get(2).clear();
        assertEquals(0,QuestionCard.wireAnswers(s).optJSONObject("q2").optJSONArray("attachments").length());
    }

    @Test public void skippedQuestionIsMarkedAndAuthoredOptionalGetsSkippedByOptional(){
        String payload="{\"title\":\"t\",\"questions\":["
            +"{\"title\":\"必答\",\"type\":\"single\",\"options\":[\"A\",\"B\"]},"
            +"{\"title\":\"补充说明\",\"type\":\"text\",\"optional\":true}]}";
        QuestionCard.Survey s=QuestionCard.parse(Json.object(Json.parse(payload)));
        s.skipped.add(0);
        JSONObject wire=QuestionCard.wireAnswers(s);
        assertTrue(wire.optJSONObject("q0").optBoolean("skipped"));
        JSONObject q1=wire.optJSONObject("q1");
        assertTrue(q1.optBoolean("skipped"));
        assertEquals("optional",q1.optString("skipped_by"));
    }

    @Test public void missingQuestionsRespectOptionalAndSkipped(){
        QuestionCard.Survey s=survey();
        assertEquals(List.of(1,2),QuestionCard.missingQuestions(s));
        s.skipped.add(0);
        assertEquals(List.of(2),QuestionCard.missingQuestions(s));
        s.selected.get(1).add("Java");
        assertEquals(List.of(),QuestionCard.missingQuestions(s));
    }

    @Test public void optionalInferenceUsesExplicitFlagThenTitleKeywords(){
        assertEquals(true,Boolean.TRUE.equals(QuestionCard.parse(Json.object(Json.parse(
            "{\"questions\":[{\"title\":\"随便\",\"type\":\"text\",\"optional\":true}]}")))
            .questions.get(0).optional));
        QuestionCard.Question required=new QuestionCard.Question();required.title="必填项，必须回答";
        assertFalse(QuestionCard.optionalLike(required));
        QuestionCard.Question optional=new QuestionCard.Question();optional.title="补充说明（可选）";
        assertTrue(QuestionCard.optionalLike(optional));
    }

    @Test public void applyStateMirrorsAnswersCursorModeAndAnalysis(){
        QuestionCard.Survey s=survey();
        s.toolCallId="call_1";
        JSONObject state=Json.obj("tool_call_id","call_1","request_id","req_1","session_id","sess","agent_id","a1",
            "title","服务端标题","cursor",2,"mode","ai","status","pending","rev",7,
            "answers",Json.obj(
                "q0",Json.obj("type","single","value","写代码","other","","skipped",false),
                "q1",Json.obj("type","multi","value",Json.arr("Java","__other__"),"other","Rust",
                    "attachments",Json.arr(Json.obj("url","/media/x","file_name","x","size",5)))),
            "per_question",Json.obj("0",Json.obj("choice","写代码","reasoning","...")),
            "model_override","deepseek:chat","source","subagent");
        QuestionCard.applyState(s,state,null);
        assertEquals("服务端标题",s.title);
        assertEquals(2,s.cursor);
        assertEquals("ai",s.mode);
        assertEquals(7,s.rev);
        assertTrue(s.selected.get(0).contains("写代码"));
        assertTrue(s.selected.get(1).contains("Java"));
        assertTrue(s.selected.get(1).contains(QuestionCard.OTHER));
        assertEquals("Rust",s.freeText.get(1));
        assertEquals(1,s.attachments.get(1).size());
        assertEquals("deepseek:chat",s.modelOverride);
        assertEquals("subagent",s.source);
        assertEquals("写代码",s.perQuestion.optJSONObject("0").optString("choice"));
    }

    @Test public void applyStateLeavesProtectedKeysAlone(){
        QuestionCard.Survey s=survey();
        s.selected.get(0).add("文档");
        s.freeText.put(0,"正在输入");
        JSONObject state=Json.obj("answers",Json.obj("q0",Json.obj("type","single","value","写代码")));
        QuestionCard.applyState(s,state,java.util.Set.of("q0"));
        assertTrue(s.selected.get(0).contains("文档"));
        assertEquals("正在输入",s.freeText.get(0));
    }

    @Test public void applyStateMarksSubmittedAsAnswered(){
        QuestionCard.Survey s=survey();
        QuestionCard.applyState(s,Json.obj("status","submitted","skip_reason","用户跳过"),null);
        assertTrue(s.answered);
        assertEquals("用户跳过",s.skipReason);
    }

    @Test public void applyChoiceMatchesOptionOrFallsBackToOther(){
        QuestionCard.Survey s=survey();
        QuestionCard.applyChoice(s,0,"推荐：写代码");
        assertTrue(s.selected.get(0).contains("写代码"));
        QuestionCard.applyChoice(s,1,"Java、Vue");
        assertTrue(s.selected.get(1).contains("Java") && s.selected.get(1).contains("Vue"));
        QuestionCard.applyChoice(s,0,"完全自定义答案");
        assertTrue(s.selected.get(0).contains(QuestionCard.OTHER));
        assertEquals("完全自定义答案",s.freeText.get(0));
    }
}
