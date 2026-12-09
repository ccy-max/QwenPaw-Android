package cn.qwenpaw.android;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/** The type scale: five body stops plus three display stops, and nothing in between. */
public class TypeScaleTest {

    @Test public void everySizeLandsOnAStop() {
        assertEquals(11f, Ui.ramp(11), 0f);
        assertEquals(12f, Ui.ramp(13), 0f);
        assertEquals(14f, Ui.ramp(15), 0f);
        assertEquals(16f, Ui.ramp(18), 0f);
        assertEquals(20f, Ui.ramp(22), 0f);
        assertEquals(24f, Ui.ramp(27), 0f);
        assertEquals(28f, Ui.ramp(32), 0f);
    }

    @Test public void scaleIsMonotonic() {
        float previous = 0f;
        for (int size = 8; size <= 40; size++) {
            float current = Ui.ramp(size);
            org.junit.Assert.assertTrue("size " + size + " went backwards", current >= previous);
            previous = current;
        }
    }

    @Test public void oldDesignSizesMoveByAtMostTwoPoints() {
        // Rendered size before the change was size * 0.9f; the new ramp may not jump much further.
        int[] used = {11, 12, 13, 14, 15, 16, 17, 18, 20, 22};
        for (int size : used) {
            float before = size * 0.9f;
            float after = Ui.ramp(size);
            org.junit.Assert.assertTrue(
                "size " + size + " jumped from " + before + " to " + after,
                Math.abs(after - before) <= 2.05f);
        }
    }
}
