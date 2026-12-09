package cn.qwenpaw.android;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/** Git row labels and diff line classification (no Android runtime needed). */
public class GitViewTest {

    @Test public void porcelainLettersAreSpelledOut() {
        assertEquals("修改", GitActivity.statusLabel("M"));
        assertEquals("新增", GitActivity.statusLabel("A"));
        assertEquals("删除", GitActivity.statusLabel("D"));
        assertEquals("重命名", GitActivity.statusLabel("R"));
        assertEquals("未跟踪", GitActivity.statusLabel("?"));
        assertEquals("—", GitActivity.statusLabel(""));
        // Unknown codes must survive rather than turn into "—".
        assertEquals("UU", GitActivity.statusLabel("UU"));
    }

    @Test public void diffLinesAreClassifiedByKind() {
        assertEquals(Ui.SUCCESS, GitActivity.lineColor("+added"));
        assertEquals(Ui.DANGER, GitActivity.lineColor("-removed"));
        assertEquals(Ui.ACCENT, GitActivity.lineColor("@@ -1,2 +1,3 @@"));
        assertEquals(Ui.MUTED, GitActivity.lineColor(" context"));
        assertEquals(Ui.MUTED, GitActivity.lineColor(""));
    }

    @Test public void fileHeadersAreNotMistakenForAdditions() {
        // "+++ b/file" starts with '+' but is a header, not an added line.
        assertEquals(Ui.MUTED, GitActivity.lineColor("+++ b/app/src/Main.java"));
        assertEquals(Ui.MUTED, GitActivity.lineColor("--- a/app/src/Main.java"));
    }
}
