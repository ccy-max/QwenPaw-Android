package cn.qwenpaw.android;
import android.app.Application;
import androidx.appcompat.app.AppCompatDelegate;
import java.io.File;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;
public final class PawApplication extends Application {
    public volatile ChatController chat;
    public volatile AppPrefs appPrefs;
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
        Ui.bind(appPrefs);
        applyThemeMode();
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
