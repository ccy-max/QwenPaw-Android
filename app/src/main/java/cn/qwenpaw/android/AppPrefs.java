package cn.qwenpaw.android;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * App-wide settings. Unlike {@code Accounts.settingPrefix} these keys never follow an account:
 * changing theme or type size stays put when the user switches accounts or servers.
 *
 * <p>Values are read often (every text view, every drawable) and written rarely, so a small
 * in-memory cache fronts the SharedPreferences file. {@link #reload()} is called once at process
 * start and after any settings write.
 */
final class AppPrefs {
    static final String FILE="app-settings";
    static final String THEME="app.theme", FONT="app.fontScale", ACCENT="app.accent",
        DENSITY="app.density", AUTO_FOLLOW="app.autoFollow", SEND_CONFIRM="app.sendConfirm",
        ENTER_SEND="app.enterSend", FOLLOW_BUTTON="app.followButton",
        KEEP_AWAKE="app.keepAwake", LAUNCH_LAST="app.launchLast", LAST_SCREEN="app.lastScreen",
        NOTIFY_APPROVAL="app.notifyApproval", NOTIFY_CHAT="app.notifyChat",
        NOTIFY_MAIL="app.notifyMail", NOTIFY_TASK="app.notifyTask", CACHE_DAYS="app.cacheDays",
        PROMPT_OPT_TEMPLATE="prompt_optimizer.default_template_id";

    /** Theme modes match AppCompatDelegate values plus FOLLOW=0 used as "follow system". */
    static final int THEME_FOLLOW=0, THEME_LIGHT=1, THEME_DARK=2;
    static final String[] FONT_LABELS={"跟随系统","小","标准","大","特大"};
    static final float[] FONT_SCALES={1f,0.9f,1f,1.1f,1.2f};
    static final String[] ACCENT_LABELS={"蓝","青","紫","橙","绿","红","粉","天蓝","靛蓝","棕","灰","白","黑","纯黑"};
    static final int[] ACCENT_COLORS={
        0xff2563eb,0xff0891b2,0xff7c3aed,0xffea580c,
        0xff00a15c,0xffdc2f23,0xffff5c93,0xff1e9eff,0xff343fc3,
        0xff7a4b35,0xff6b7b86,0xff7d8793,0xff0f1419,0xff000000};
    /** Conversation cache retention; 0 disables the disk copy (the in-memory LRU still works). */
    static final String[] CACHE_DAYS_LABELS={"关闭","7 天","30 天","90 天","180 天"};
    static final int[] CACHE_DAYS_VALUES={0,7,30,90,180};

    private final Context context;
    private final SharedPreferences prefs;
    private int theme,fontIndex,accentIndex,density,cacheDays=30;
    private boolean autoFollow=true,sendConfirm,enterSend,followButton=true,keepAwake=true,launchLast=true;
    private boolean notifyApproval=true,notifyChat=true,notifyMail=true,notifyTask=true;
    private String lastScreen="home";

    AppPrefs(Context context){
        this.context=context.getApplicationContext();
        prefs=context.getSharedPreferences(FILE,Context.MODE_PRIVATE);
        reload();
    }

    void reload(){
        theme=prefs.getInt(THEME,THEME_FOLLOW);
        fontIndex=clamp(prefs.getInt(FONT,2),0,FONT_LABELS.length-1);
        accentIndex=clamp(prefs.getInt(ACCENT,0),0,ACCENT_COLORS.length-1);
        density=clamp(prefs.getInt(DENSITY,1),0,1);
        cacheDays=clamp(prefs.getInt(CACHE_DAYS,30),0,3650);
        autoFollow=prefs.getBoolean(AUTO_FOLLOW,true);
        sendConfirm=prefs.getBoolean(SEND_CONFIRM,false);
        enterSend=prefs.getBoolean(ENTER_SEND,true);
        followButton=prefs.getBoolean(FOLLOW_BUTTON,true);
        keepAwake=prefs.getBoolean(KEEP_AWAKE,true);
        launchLast=prefs.getBoolean(LAUNCH_LAST,true);
        lastScreen=prefs.getString(LAST_SCREEN,"home");
        notifyApproval=prefs.getBoolean(NOTIFY_APPROVAL,true);
        notifyChat=prefs.getBoolean(NOTIFY_CHAT,true);
        notifyMail=prefs.getBoolean(NOTIFY_MAIL,true);
        notifyTask=prefs.getBoolean(NOTIFY_TASK,true);
    }
    private static int clamp(int value,int lo,int hi){return value<lo?lo:value>hi?hi:value;}

    /** Pure resolution of light/dark from the explicit setting and the system night flag. */
    static boolean resolveDark(int explicit, boolean systemNight){
        if(explicit==THEME_DARK)return true;
        if(explicit==THEME_LIGHT)return false;
        return systemNight; // THEME_FOLLOW
    }

    Context context(){return context;}
    /** Free-form key/value storage (e.g. per-chat "seen" timestamps). */
    String string(String key,String fallback){return prefs.getString(key,fallback);}
    void putString(String key,String value){prefs.edit().putString(key,value).apply();}
    int theme(){return theme;}
    int fontIndex(){return fontIndex;}
    float fontScale(){return FONT_SCALES[fontIndex];}
    int accentIndex(){return accentIndex;}
    int accentColor(){return ACCENT_COLORS[accentIndex];}
    int density(){return density;}
    int cacheDays(){return cacheDays;}
    boolean dense(){return density==0;}
    boolean autoFollow(){return autoFollow;}
    boolean sendConfirm(){return sendConfirm;}
    boolean enterSend(){return enterSend;}
    boolean followButton(){return followButton;}
    boolean keepAwake(){return keepAwake;}
    boolean launchLastChat(){return launchLast;}
    String lastScreen(){return lastScreen;}
    boolean notifyApproval(){return notifyApproval;}
    boolean notifyChat(){return notifyChat;}
    boolean notifyMail(){return notifyMail;}
    boolean notifyTask(){return notifyTask;}
    boolean notifyAny(){return notifyApproval||notifyChat||notifyMail||notifyTask;}
    String promptOptimizerTemplate(){return prefs.getString(PROMPT_OPT_TEMPLATE,"");}
    void promptOptimizerTemplate(String value){prefs.edit().putString(PROMPT_OPT_TEMPLATE,value==null?"":value).apply();}

    void theme(int value){theme=clamp(value,0,2);prefs.edit().putInt(THEME,theme).apply();}
    void fontIndex(int value){fontIndex=clamp(value,0,FONT_LABELS.length-1);prefs.edit().putInt(FONT,fontIndex).apply();}
    void accentIndex(int value){accentIndex=clamp(value,0,ACCENT_COLORS.length-1);prefs.edit().putInt(ACCENT,accentIndex).apply();}
    void density(int value){density=clamp(value,0,1);prefs.edit().putInt(DENSITY,density).apply();}
    void cacheDays(int value){cacheDays=clamp(value,0,3650);prefs.edit().putInt(CACHE_DAYS,cacheDays).apply();}
    static int cacheDaysIndex(int days){for(int i=0;i<CACHE_DAYS_VALUES.length;i++)if(CACHE_DAYS_VALUES[i]==days)return i;return 2;}
    void autoFollow(boolean value){autoFollow=value;prefs.edit().putBoolean(AUTO_FOLLOW,value).apply();}
    void sendConfirm(boolean value){sendConfirm=value;prefs.edit().putBoolean(SEND_CONFIRM,value).apply();}
    void enterSend(boolean value){enterSend=value;prefs.edit().putBoolean(ENTER_SEND,value).apply();}
    void followButton(boolean value){followButton=value;prefs.edit().putBoolean(FOLLOW_BUTTON,value).apply();}
    void keepAwake(boolean value){keepAwake=value;prefs.edit().putBoolean(KEEP_AWAKE,value).apply();}
    void launchLastChat(boolean value){launchLast=value;prefs.edit().putBoolean(LAUNCH_LAST,value).apply();}
    /** Remembers whether the user left the app on the conversation or on the chat list. */
    void lastScreen(String value){if(value==null||value.isEmpty())return;lastScreen=value;prefs.edit().putString(LAST_SCREEN,value).apply();}
    void notifyApproval(boolean value){notifyApproval=value;prefs.edit().putBoolean(NOTIFY_APPROVAL,value).apply();}
    void notifyChat(boolean value){notifyChat=value;prefs.edit().putBoolean(NOTIFY_CHAT,value).apply();}
    void notifyMail(boolean value){notifyMail=value;prefs.edit().putBoolean(NOTIFY_MAIL,value).apply();}
    void notifyTask(boolean value){notifyTask=value;prefs.edit().putBoolean(NOTIFY_TASK,value).apply();}
}
