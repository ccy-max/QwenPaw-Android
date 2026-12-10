package cn.qwenpaw.android;

/**
 * Decides which surface a cold start lands on.
 *
 * <p>Two user-visible behaviours: "恢复上次会话" opens the conversation that was on screen when the
 * app was last closed, while turning it off opens a blank composer. Rotation is not a cold start,
 * so it always restores whatever surface was showing.
 */
final class LaunchRoute {
    enum Screen { LOGIN, HOME, CHAT }

    private LaunchRoute(){}

    static Screen of(boolean loggedIn,boolean loginForm,boolean coldStart,boolean resumeLast,
                     String lastScreen,String savedScreen){
        if(!loggedIn||loginForm)return Screen.LOGIN;
        if(!coldStart)return "chat".equals(savedScreen)?Screen.CHAT:Screen.HOME;
        if(resumeLast)return "chat".equals(lastScreen)?Screen.CHAT:Screen.HOME;
        return Screen.CHAT; // last-chat restore disabled: start on a new conversation
    }

    /** True when a cold start should re-open the account's last conversation. */
    static boolean restoresChat(boolean loggedIn,boolean loginForm,boolean coldStart,boolean resumeLast,String lastScreen){
        return of(loggedIn,loginForm,coldStart,resumeLast,lastScreen,"")==Screen.CHAT&&coldStart&&resumeLast;
    }

    /** True when a cold start should present an empty conversation instead of the list. */
    static boolean startsNewChat(boolean loggedIn,boolean loginForm,boolean coldStart,boolean resumeLast){
        return loggedIn&&!loginForm&&coldStart&&!resumeLast;
    }
}
