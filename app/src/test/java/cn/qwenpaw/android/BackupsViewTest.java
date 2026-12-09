package cn.qwenpaw.android;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/** Formatting used by the backup list; pure functions, no network. */
public class BackupsViewTest {

    @Test public void sizesStayReadableAtEveryScale() {
        assertEquals("0 B", BackupsActivity.bytes(0));
        assertEquals("1023 B", BackupsActivity.bytes(1023));
        assertEquals("1.0 KB", BackupsActivity.bytes(1024));
        assertEquals("1.5 KB", BackupsActivity.bytes(1536));
        assertEquals("1.0 MB", BackupsActivity.bytes(1024 * 1024));
        assertEquals("2.50 GB", BackupsActivity.bytes(5L * 1024 * 1024 * 1024 / 2));
    }

    @Test public void missingTimesDoNotRenderAsNull() {
        assertEquals("—", ChatHistory.moment(null));
        assertEquals("—", ChatHistory.moment(""));
        assertEquals("没有时间", ChatHistory.moment("没有时间"));
    }
}
