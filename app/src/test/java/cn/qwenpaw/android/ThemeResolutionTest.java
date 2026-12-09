package cn.qwenpaw.android;

import static org.junit.Assert.*;
import org.junit.Test;

/** Regression: theme resolution in FOLLOW mode must track the system night flag. */
public class ThemeResolutionTest {
    @Test public void explicitDarkIgnoresSystem(){
        assertTrue(AppPrefs.resolveDark(AppPrefs.THEME_DARK,false));
        assertTrue(AppPrefs.resolveDark(AppPrefs.THEME_DARK,true));
    }
    @Test public void explicitLightIgnoresSystem(){
        assertFalse(AppPrefs.resolveDark(AppPrefs.THEME_LIGHT,false));
        assertFalse(AppPrefs.resolveDark(AppPrefs.THEME_LIGHT,true));
    }
    @Test public void followTracksSystem(){
        assertTrue(AppPrefs.resolveDark(AppPrefs.THEME_FOLLOW,true));
        assertFalse(AppPrefs.resolveDark(AppPrefs.THEME_FOLLOW,false));
    }
}
