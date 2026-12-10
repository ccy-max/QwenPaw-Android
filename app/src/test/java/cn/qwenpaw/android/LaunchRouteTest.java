package cn.qwenpaw.android;

import org.junit.Test;

import static org.junit.Assert.*;

public class LaunchRouteTest {
    @Test public void loggedOutAlwaysGoesToLogin(){
        assertEquals(LaunchRoute.Screen.LOGIN,LaunchRoute.of(false,false,true,true,"chat",""));
        assertEquals(LaunchRoute.Screen.LOGIN,LaunchRoute.of(true,true,true,true,"chat",""));
    }

    @Test public void coldStartResumesTheChatWhenLastSurfaceWasConversation(){
        assertEquals(LaunchRoute.Screen.CHAT,LaunchRoute.of(true,false,true,true,"chat",""));
        assertTrue(LaunchRoute.restoresChat(true,false,true,true,"chat"));
        assertFalse(LaunchRoute.startsNewChat(true,false,true,true));
    }

    @Test public void coldStartAtTheListStaysAtTheListWhenResumeIsOn(){
        assertEquals(LaunchRoute.Screen.HOME,LaunchRoute.of(true,false,true,true,"home",""));
        assertFalse(LaunchRoute.restoresChat(true,false,true,true,"home"));
    }

    @Test public void disabledResumeOpensABlankConversation(){
        assertEquals(LaunchRoute.Screen.CHAT,LaunchRoute.of(true,false,true,false,"chat",""));
        assertTrue(LaunchRoute.startsNewChat(true,false,true,false));
        assertFalse(LaunchRoute.restoresChat(true,false,true,false,"chat"));
    }

    @Test public void rotationIgnoresTheLaunchSettingAndKeepsTheSavedSurface(){
        assertEquals(LaunchRoute.Screen.CHAT,LaunchRoute.of(true,false,false,false,"home","chat"));
        assertEquals(LaunchRoute.Screen.HOME,LaunchRoute.of(true,false,false,true,"chat","home"));
        assertFalse(LaunchRoute.restoresChat(true,false,false,true,"chat"));
        assertFalse(LaunchRoute.startsNewChat(true,false,false,false));
    }
}
