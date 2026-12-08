package cn.qwenpaw.android;

import org.junit.Test;

import static org.junit.Assert.*;

public class ToolCardClassifierTest {
    private Transcript.Row row(String name, String params, String text) {
        Transcript.Row row = new Transcript.Row("id", "plugin", "assistant");
        row.title = name; row.params = params; row.text = text; row.done = true;
        return row;
    }

    @Test public void classifiesCommonPluginNames() {
        assertEquals(ToolCardClassifier.Kind.TERMINAL, ToolCardClassifier.kind("execute_shell_command"));
        assertEquals(ToolCardClassifier.Kind.TERMINAL, ToolCardClassifier.kind("terminal_run"));
        assertEquals(ToolCardClassifier.Kind.FILE, ToolCardClassifier.kind("read_file"));
        assertEquals(ToolCardClassifier.Kind.FILE, ToolCardClassifier.kind("write_file"));
        assertEquals(ToolCardClassifier.Kind.FILE, ToolCardClassifier.kind("apply_patch"));
        assertEquals(ToolCardClassifier.Kind.SEARCH, ToolCardClassifier.kind("web_search"));
        assertEquals(ToolCardClassifier.Kind.SEARCH, ToolCardClassifier.kind("grep_search"));
        assertEquals(ToolCardClassifier.Kind.GENERIC, ToolCardClassifier.kind("view_image"));
    }

    @Test public void buildsFileCardTitleAndSubtitle() {
        Transcript.Row row = row("read_file", "{\"path\":\"/tmp/project/README.md\"}", "content");
        assertEquals("README.md", ToolCardClassifier.title(row));
        assertEquals("/tmp/project/README.md · 已完成", ToolCardClassifier.subtitle(row));
    }

    @Test public void buildsTerminalCardTitleAndSubtitle() {
        Transcript.Row row = row("execute_shell_command", "{\"command\":\"ls -la\"}", "file1\nfile2");
        assertEquals("ls -la", ToolCardClassifier.title(row));
        assertEquals("已完成 · file1", ToolCardClassifier.subtitle(row));
        row.done = false;
        assertEquals("运行中 · file1", ToolCardClassifier.subtitle(row));
        row.done = true; row.failed = true;
        assertEquals("执行失败 · file1", ToolCardClassifier.subtitle(row));
    }

    @Test public void buildsSearchCardTitleAndResultCount() {
        Transcript.Row row = row("grep_search", "{\"query\":\"TODO\"}", "a\nb\n\nc");
        assertEquals("TODO", ToolCardClassifier.title(row));
        assertEquals("3 行结果", ToolCardClassifier.subtitle(row));
        row.interrupted = true;
        assertEquals("3 行结果 · 已中断", ToolCardClassifier.subtitle(row));
    }

    @Test public void fallsBackWhenArgumentsAreNotJson() {
        Transcript.Row row = row("read_file", "not-json", "");
        assertEquals("read_file", ToolCardClassifier.title(row));
        assertEquals("已完成", ToolCardClassifier.subtitle(row));
    }
}
