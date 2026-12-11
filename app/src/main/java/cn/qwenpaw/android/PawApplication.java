package cn.qwenpaw.android;
import android.app.Application;
import android.app.Activity;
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
    volatile UpdateRelease requiredUpdate;
    @Override public void onCreate() {
        super.onCreate();
        appPrefs=new AppPrefs(this);
        notifier=new Notifier(this);
        Ui.bind(appPrefs);
        applyThemeMode();
        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks(){
            public void onActivityCreated(Activity activity,Bundle state){
                // The framework may resolve FOLLOW mode to dark after a system theme change;
                // refresh code-drawn tokens here so they match the XML resources on this screen.
                Ui.applyTheme();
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
            public void onActivityResumed(Activity a){}
            public void onActivityPaused(Activity a){}
            public void onActivityStopped(Activity a){
                if(--startedActivities<=0){startedActivities=0;if(notifier!=null)notifier.onBackground();}
            }
            public void onActivitySaveInstanceState(Activity a,Bundle b){}
            public void onActivityDestroyed(Activity a){}
        });
        Thread.UncaughtExceptionHandler previous=Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread,error)->{
            if(chat!=null)try{markCrash();}catch(Throwable ignored){}
            if(previous!=null)previous.uncaughtException(thread,error);
        });
    }
    synchronized ChatController ensureChat() { if(chat==null)chat=new ChatController(this);return chat; }
    private File crashMarker(){return new File(getFilesDir(),"chat-crashed.flag");}
    boolean needsRecovery(){return crashMarker().exists();}
    void markCrash(){try{crashMarker().createNewFile();}catch(IOException ignored){}}
    void clearCrash(){crashMarker().delete();}
}
