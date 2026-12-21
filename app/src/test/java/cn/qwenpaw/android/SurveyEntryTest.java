package cn.qwenpaw.android;

import org.junit.Test;

import static org.junit.Assert.*;

/**
 * A survey is an event on the conversation, not a block at its tail: these are the rules that decide
 * whether the banner is up and what the single transcript line says.
 */
public class SurveyEntryTest {
    private static final String PARAMS =
        "{\"title\":\"简单单选测试问卷\",\"questions\":[{\"title\":\"请选择一个选项\",\"type\":\"single\","
            + "\"options\":[\"选项 A\",\"选项 B\"],\"recommended\":\"选项 A\"}]}";

    private static Transcript.Row survey(boolean done) {
        Transcript.Row row = new Transcript.Row("call:call_abc", "tool", "assistant");
        row.title = "question_modal";
        row.params = PARAMS;
        row.done = done;
        return row;
    }

    @Test public void bannerStaysUpOnlyWhileTheCallIsParked() {
        assertTrue(SurveySheet.pending(survey(false)));
        assertFalse("answered surveys must not keep asking", SurveySheet.pending(survey(true)));
    }

    @Test public void failureAndInterruptionAreNotPending() {
        Transcript.Row failed = survey(false);
        failed.failed = true;
        assertFalse(SurveySheet.pending(failed));

        Transcript.Row interrupted = survey(false);
        interrupted.interrupted = true;
        assertFalse(SurveySheet.pending(interrupted));
    }

    @Test public void halfStreamedArgumentsAreNotReady() {
        Transcript.Row partial = survey(false);
        partial.params = "{\"title\":\"问卷\",\"questions\":[{\"title\":\"半截";
        assertFalse(SurveySheet.ready(partial));
        assertTrue(SurveySheet.ready(survey(false)));
        Transcript.Row empty = survey(false);
        empty.params = "{}";
        assertFalse(SurveySheet.ready(empty));
    }

    @Test public void otherToolsNeverBecomeSurveys() {
        Transcript.Row shell = new Transcript.Row("call:x", "tool", "assistant");
        shell.title = "execute_shell_command";
        shell.params = "{\"command\":\"ls\"}";
        assertFalse(SurveySheet.survey(shell));
        assertFalse(SurveySheet.pending(shell));
    }

    @Test public void titleIsReadFromTheToolArguments() {
        assertEquals("简单单选测试问卷", SurveySheet.title(survey(false)));
    }

    @Test public void transcriptLineCarriesTheStateNotTheForm() {
        assertEquals("问卷 · 简单单选测试问卷", SurveySheet.label(survey(false)));
        assertEquals("问卷 · 简单单选测试问卷", SurveySheet.label(survey(true)));
        Transcript.Row failed = survey(true);
        failed.failed = true;
        assertEquals("问卷 · 简单单选测试问卷 · 失败", SurveySheet.label(failed));
    }

    @Test public void callPrefixIsStrippedForTheHttpApi() {
        assertEquals("call_abc", SurveySheet.idOf(survey(false)));
        assertEquals("plain", SurveySheet.idOf(new Transcript.Row("plain", "tool", "assistant")));
    }
}
