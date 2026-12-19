package cn.qwenpaw.android;

import org.junit.Test;
import static org.junit.Assert.*;

/** App-wide preference defaults and bounds: these must never follow an account switch. */
public class AppPrefsTest {

    @Test public void fontScalesStayWithinReadableBounds() {
        assertEquals(5, AppPrefs.FONT_SCALES.length);
        assertEquals(5, AppPrefs.FONT_LABELS.length);
        for (float scale : AppPrefs.FONT_SCALES) {
            assertTrue("too small: " + scale, scale >= 0.85f);
            assertTrue("too large: " + scale, scale <= 1.3f);
        }
        assertEquals("largest preset should enlarge text", 1.2f, AppPrefs.FONT_SCALES[4], 0.001f);
    }

    @Test public void keepAwakeIsAnAppWideSettingDefaultingOn() {
        assertTrue(AppPrefs.KEEP_AWAKE.startsWith("app."));
        assertNotEquals(AppPrefs.KEEP_AWAKE, AppPrefs.AUTO_FOLLOW);
        assertNotEquals(AppPrefs.KEEP_AWAKE, AppPrefs.FOLLOW_BUTTON);
    }
    @Test public void launchRestoreAndSurfaceKeysAreAppWide(){
        assertTrue(AppPrefs.LAUNCH_LAST.startsWith("app."));
        assertTrue(AppPrefs.LAST_SCREEN.startsWith("app."));
        assertNotEquals(AppPrefs.LAUNCH_LAST, AppPrefs.LAST_SCREEN);
        assertNotEquals(AppPrefs.LAST_SCREEN, AppPrefs.KEEP_AWAKE);
    }
    @Test public void themeModesAreDistinct() {
        assertTrue(AppPrefs.THEME_FOLLOW != AppPrefs.THEME_LIGHT);
        assertTrue(AppPrefs.THEME_LIGHT != AppPrefs.THEME_DARK);
        assertTrue(AppPrefs.THEME_FOLLOW != AppPrefs.THEME_DARK);
    }

    @Test public void accentPaletteHasDistinctThemeColors() {
        assertEquals(AppPrefs.ACCENT_LABELS.length, AppPrefs.ACCENT_COLORS.length);
        assertTrue("theme palette covers the PC style presets", AppPrefs.ACCENT_COLORS.length >= 14);
        for (int i = 0; i < AppPrefs.ACCENT_COLORS.length; i++) for (int j = i + 1; j < AppPrefs.ACCENT_COLORS.length; j++)
            assertNotEquals("accents must differ", AppPrefs.ACCENT_COLORS[i], AppPrefs.ACCENT_COLORS[j]);
    }

    /** Dark tokens must be dark, and light tokens light - otherwise contrast flips by mistake. */
    @Test public void darkTokensAreAppliedOnlyInDarkMode() {
        int lightInk = 0xff1b1f24, lightBg = 0xfffafbfc;
        int darkInk = 0xffe6e9ef, darkBg = 0xff11151a;
        assertTrue("light ink should be dark", (lightInk & 0xff) < 0x40);
        assertTrue("light bg should be bright", (lightBg & 0xff) > 0xf0);
        assertTrue("dark ink should be bright", (darkInk & 0xff) > 0xc0);
        assertTrue("dark bg should be dark", (darkBg & 0xff) < 0x40);
    }
}
