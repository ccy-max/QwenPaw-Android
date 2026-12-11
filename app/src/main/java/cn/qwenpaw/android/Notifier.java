package cn.qwenpaw.android;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Local notifications for things that happen while the app is in the background.
 *
 * <p>QwenPaw is self-hosted and has no push transport, so this polls
 * {@code /console/push-messages} while no Activity is visible and posts what changed. The
 * endpoint is non-consuming: it returns recent conversation/cron/mail events plus every pending
 * approval. The first poll only records what is already there, so returning to the app never
 * replays old notifications.
 *
 * <p>Reliability is best-effort: without a foreground service Android eventually freezes a cached
 * process, so notifications stop arriving once the process is killed. Polling is therefore
 * cheap while idle (30s) and faster (5s) while a turn is running, and it stops after 45 minutes
 * of idle background time instead of draining the battery forever.
 */
final class Notifier {
    /** Chat the notification wants to open; MainActivity consumes it on create/new intent. */
    static final String EXTRA_CHAT="cn.qwenpaw.android.CHAT_ID";
    private static final String CHANNEL="qwenpaw_activity";
    private static final int CHANNEL_NAME=R.string.notification_channel_name;
    private static final long IDLE_INTERVAL=30_000L;
    private static final long RUNNING_INTERVAL=5_000L;
    private static final long IDLE_BUDGET=45L*60_000L;

    private final PawApplication app;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ScheduledExecutorService worker=Executors.newSingleThreadScheduledExecutor(r->{
        Thread t=new Thread(r,"qwenpaw-notify");t.setDaemon(true);return t;
    });
    private final Set<String> seen=new HashSet<>();
    private volatile boolean active;
    private boolean primed;
    private long backgroundAt;

    Notifier(PawApplication app){
        this.app=app;
        createChannel();
    }

    private void createChannel(){
        NotificationManager manager=(NotificationManager)app.getSystemService(Context.NOTIFICATION_SERVICE);
        if(manager==null)return;
        NotificationChannel channel=new NotificationChannel(CHANNEL,app.getString(CHANNEL_NAME),NotificationManager.IMPORTANCE_DEFAULT);
        channel.setDescription(app.getString(R.string.notification_channel_desc));
        channel.enableVibration(true);
        manager.createNotificationChannel(channel);
    }

    /** Called when the last Activity stopped: start watching for things the user will miss. */
    void onBackground(){
        ChatController chat=app.chat;
        if(chat==null||!chat.loggedIn||chat.token.isEmpty())return;
        if(active)return;
        active=true;primed=false;backgroundAt=SystemClock.elapsedRealtime();
        seen.clear();
        schedule(0);
    }

    /** Any Activity became visible again; the user can see the state themselves. */
    void onForeground(){
        active=false;
    }

    private void schedule(long delay){
        if(!active)return;
        try{worker.schedule(this::poll,delay,TimeUnit.MILLISECONDS);}catch(java.util.concurrent.RejectedExecutionException ignored){}
    }

    private void poll(){
        if(!active)return;
        ChatController chat=app.chat;
        if(chat==null||!chat.loggedIn||chat.token.isEmpty()){active=false;return;}
        AppPrefs prefs=app.appPrefs;
        if(!prefs.notifyAny()){schedule(IDLE_INTERVAL);return;}
        boolean running=chat.running;
        if(!running&&SystemClock.elapsedRealtime()-backgroundAt>IDLE_BUDGET){active=false;return;}
        JSONObject state=null;
        try{
            Object result=chat.api().call("GET","/console/push-messages",null);
            if(result instanceof JSONObject)state=(JSONObject)result;
        }catch(Exception e){
            // A dropped poll is routine (sleep, weak Wi-Fi); the next tick retries.
            android.util.Log.i("QPNOTIFY","poll failed: "+e);
        }
        if(state!=null)handle(state,prefs);
        schedule(running?RUNNING_INTERVAL:IDLE_INTERVAL);
    }

    private void handle(JSONObject state,AppPrefs prefs){
        JSONArray events=Json.array(state.opt("notification_events"));
        for(int i=0;i<events.length();i++){
            JSONObject event=events.optJSONObject(i);
            if(event==null)continue;
            String id=Json.str(event,"id");
            if(id.isEmpty()||!seen.add(id))continue;
            // The first poll after backgrounding is a baseline: everything here happened while the
            // user was still looking at the screen.
            if(!primed)continue;
            String category=Json.str(event,"category");
            boolean wanted;
            if("conversation".equals(category))wanted=prefs.notifyChat();
            else if("mail".equals(category))wanted=prefs.notifyMail();
            else if("cron".equals(category)||"heartbeat".equals(category))wanted=prefs.notifyTask();
            else wanted=false;
            if(!wanted)continue;
            String chatId=Json.str(event,"session_id");
            String title=Json.str(event,"title","QwenPaw");
            String body=Json.str(event,"body");
            if("conversation".equals(category)){
                // The server sends an empty body for replies; the notification carries the meaning.
                post(chatId,body.isEmpty()?"对话已有一轮新回复":"对话已有一轮新回复 · "+body,id.hashCode());
            }else{
                post(chatId,body.isEmpty()?title:title+" · "+body,id.hashCode());
            }
        }
        JSONArray approvals=Json.array(state.opt("pending_approvals"));
        for(int i=0;i<approvals.length();i++){
            JSONObject approval=approvals.optJSONObject(i);
            if(approval==null)continue;
            String requestId=Json.str(approval,"request_id");
            if(requestId.isEmpty()||!seen.add("approval:"+requestId))continue;
            if(!primed||!prefs.notifyApproval())continue;
            String tool=Json.str(approval,"tool_name");
            String summary=Json.str(approval,"title","一个操作");
            String text=tool.isEmpty()?"等待你的授权："+summary:"等待你的授权："+summary+"（"+tool+"）";
            post(Json.str(approval,"session_id"),text,requestId.hashCode());
        }
        primed=true;
        if(seen.size()>1200)seen.clear(); // bound memory on very long background sessions
    }

    private String chatName(String chatId){
        ChatController chat=app.chat;
        if(chat==null||chatId==null||chatId.isEmpty())return null;
        JSONArray list=chat.chats;
        for(int i=0;i<list.length();i++){
            JSONObject item=list.optJSONObject(i);
            if(item==null)continue;
            if(chatId.equals(Json.str(item,"id"))||chatId.equals(Json.str(item,"session_id")))
                return Json.str(item,"name");
        }
        return null;
    }
    private void post(String chatId,String text,int notificationId){
        if(!NotificationManagerCompat.from(app).areNotificationsEnabled())return;
        // Two different chats must not replace each other's notification.
        int id=notificationId^(chatId==null?0:chatId.hashCode());
        main.post(()->{
            // Look the chat up on the main thread: the controller's list is only safe there.
            String shown=text;
            if(shown.startsWith("对话已有一轮新回复")){
                String name=chatName(chatId);
                if(name!=null&&!name.isEmpty())shown="「"+name+"」已有一轮新回复";
            }
            Intent intent=new Intent(app,MainActivity.class);
            if(chatId!=null&&!chatId.isEmpty())intent.putExtra(EXTRA_CHAT,chatId);
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent pending=PendingIntent.getActivity(app,id,intent,
                PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
            Notification notification=new NotificationCompat.Builder(app,CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(app.getString(R.string.app_name))
                .setContentText(shown)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(shown))
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setContentIntent(pending)
                .build();
            try{NotificationManagerCompat.from(app).notify(id,notification);}catch(SecurityException ignored){}
        });
    }
}
