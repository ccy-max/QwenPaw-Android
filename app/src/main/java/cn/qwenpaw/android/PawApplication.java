package cn.qwenpaw.android;
import android.app.Application;
import android.app.Activity;
import android.content.res.Configuration;
import android.os.Bundle;
import androidx.appcompat.app.AppCompatDelegate;
import java.io.File;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;
public final class PawApplication extends Application {
    public volatile ChatController chat;
    public volatile AppPrefs appPrefs;
    /** Posts local notifications for events that land while no Activity is visible. */
    volatile Notifier notifier;
    private int startedActivities;
    /** Palette each Activity instance was drawn with, so a live config switch can rebuild it. */
    private final java.util.WeakHashMap<Activity,Boolean> activityDark=new java.util.WeakHashMap<>();
    /** Applies the saved theme mode before any Activity is inflated. */
    public void applyThemeMode(){
        int mode=appPrefs.theme()==AppPrefs.THEME_DARK?AppCompatDelegate.MODE_NIGHT_YES
            :appPrefs.theme()==AppPrefs.THEME_LIGHT?AppCompatDelegate.MODE_NIGHT_NO
            :AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
        AppCompatDelegate.setDefaultNightMode(mode);
        Ui.applyTheme();
    }
    // In-memory only: a new process must check even if the previous one just checked.
    final AtomicBoolean startupUpdateCheckStarted=new AtomicBoolean();
    @Override public void onCreate() {
        super.onCreate();
        appPrefs=new AppPrefs(this);
        notifier=new Notifier(this);
        Ui.bind(appPrefs);
        applyThemeMode();
        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks(){
            public void onActivityCreated(Activity activity,Bundle state){
                // onCreate already drew its views with the tokens in effect at that moment. Record
                // that palette before refreshing against this Activity's resolved configuration:
                // if the refresh flips it, onActivityResumed rebuilds the screen once.
                boolean renderedDark=Ui.dark();
                Ui.applyTheme(activity.getResources().getConfiguration());
                activityDark.put(activity,renderedDark);
                // Manifest fixes @style/AppTheme before onCreate; override with the accent-flavoured
                // theme here so switches, dialogs and Material buttons follow the chosen colour.
                int accent=appPrefs.accentIndex();
                int theme=accent==1?R.style.AppTheme_AccentCyan:accent==2?R.style.AppTheme_AccentPurple
                    :accent==3?R.style.AppTheme_AccentOrange:0;
                if(theme!=0)activity.setTheme(theme);
            }
            public void onActivityStarted(Activity a){
                if(++startedActivities==1 && notifier!=null)notifier.onForeground();
            }
            public void onActivityResumed(Activity a){
                // A system light/dark switch normally recreates Activities, but some devices/process
                // states only deliver the new configuration to the live instance. Refresh tokens
                // and rebuild once when this instance was drawn with the previous palette; otherwise
                // the old colours stayed until the process was killed.
                Ui.applyTheme(a.getResources().getConfiguration());
                Boolean rendered=activityDark.get(a);
                if(rendered!=null&&rendered!=Ui.dark()&&!a.isFinishing()&&!a.isDestroyed()){
                    activityDark.put(a,Ui.dark());
                    a.recreate();
                }
            }
            public void onActivityPaused(Activity a){}
            public void onActivityStopped(Activity a){
                if(--startedActivities<=0){startedActivities=0;if(notifier!=null)notifier.onBackground();}
            }
            public void onActivitySaveInstanceState(Activity a,Bundle b){}
            public void onActivityDestroyed(Activity a){activityDark.remove(a);}
        });
        Thread.UncaughtExceptionHandler previous=Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread,error)->{
            if(chat!=null)try{markCrash();}catch(Throwable ignored){}
            if(previous!=null)previous.uncaughtException(thread,error);
        });
    }
    @Override public void onConfigurationChanged(Configuration newConfig){
        super.onConfigurationChanged(newConfig);
        // Runs before recreated Activities reach onCreate; without this the first frame used the
        // previous token palette and survived until the process was restarted.
        Ui.applyTheme(newConfig);
    }
    synchronized ChatController ensureChat() { if(chat==null)chat=new ChatController(this);return chat; }
    private File crashMarker(){return new File(getFilesDir(),"chat-crashed.flag");}
    boolean needsRecovery(){return crashMarker().exists();}
    void markCrash(){try{crashMarker().createNewFile();}catch(IOException ignored){}}
    void clearCrash(){crashMarker().delete();}
}
