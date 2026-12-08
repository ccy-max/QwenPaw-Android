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

    @Test public void emptyPayloadDoesNotCrash(){
        QuestionCard.Survey s=QuestionCard.parse(new JSONObject());
        assertTrue(s.questions.isEmpty());
        assertEquals(0,QuestionCard.visiblePages(s).size());
    }
}
