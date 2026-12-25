package cn.qwenpaw.android;

import android.content.*;
import android.os.*;
import okhttp3.Call;
import org.json.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** All visible state is confined to the main thread. Background work captures an immutable scope. */
public final class ChatController {
    public interface Listener { void changed(); void notice(String message); }
    public interface Work<T> { T run(ApiClient api) throws Exception; }
    public final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newFixedThreadPool(4);
    private final Context context;
    private final android.content.SharedPreferences prefs;
    private final TokenVault vault;
    private volatile AppPrefs appPrefs;
    private Listener listener;
    private Call stream;
    private final ChatTurn turn=new ChatTurn();
    private Runnable reconnectTask, stopCheckTask, overflowTask;
    private boolean overflowWaiting;
    private long settleRevision, stopDrainUntil;
    private int stopChecks;
    private long generation=0;
    private int thinkingRevision;
    private int chatsRevision;
    public boolean chatsLoading=false;
    /** Extra metadata for the home list; missing on older servers and then ignored. */
    public JSONArray chatGroups=new JSONArray();
    /** Bumped whenever the chat list or the groups actually change; the home screen uses it to
     *  skip re-projecting (sorting/grouping) the list on every stream tick. */
    public int chatsVersion,groupsVersion;
    public boolean chatGroupsLoading=false;
    /** Server plugin availability; plugin-only UI (prompt optimizer) stays hidden until detected. */
    public boolean promptOptimizerInstalled=false;
    /** question-modal plugin availability; gates the survey presence heartbeat. */
    public boolean questionModalInstalled=false;
    private long lastPresenceHeartbeat=0;
    private boolean pluginsLoading=false;
    /** True when the current status should render as an error banner rather than progress. */
    public boolean statusError=false;
    /**
     * Wall-clock point (elapsedRealtime) before which a "正在恢复连接…" status must stay hidden.
     * Reconnects usually succeed in a few hundred milliseconds; showing the banner immediately
     * made every entry into a running chat flash an alarming strip. The UI also schedules an emit
     * for this deadline so a genuinely long reconnect still surfaces after five seconds.
     */
    public long reconnectVisibleAt=0;
    private ChatListRequest activeChatList;
    private static final class ChatListRequest {
        final boolean archived;
        final List<Runnable[]> callbacks=new ArrayList<>();
        ChatListRequest(boolean archived){this.archived=archived;}
        void add(Runnable completed,Runnable failed){if(completed!=null||failed!=null)callbacks.add(new Runnable[]{completed,failed});}
        void finish(boolean success){for(Runnable[] pair:callbacks){Runnable callback=pair[success?0:1];if(callback!=null)callback.run();}callbacks.clear();}
    }
    public boolean thinkingLoading=false;
    private boolean approvalBusy=false, foreground=false;
    private final StreamRecovery recovery=new StreamRecovery();
    private Runnable watchdogTask;
    private int pollTick;
    private long renderCostMs;
    private String pendingReceipt="";
    private final java.util.concurrent.atomic.AtomicBoolean sending=new java.util.concurrent.atomic.AtomicBoolean(false);
    /** False until the current turn's stream delivers its first event; a turn that never does failed to send. */
    private boolean streamReachedServer;
    /** Last stream died on a permanent 4xx; retrying would loop forever (bad spec/route). */
    private boolean streamHardReject;
    private boolean compacting=false;
    public long activeContextLimit=0;
    public int commandsLoading=0;
    public String commandsError="";
    public String base,agent="default",username="",status="未连接",draft="",approvalLevel="AUTO";
    public volatile String token="";
    /** Keystore AES decryption runs on IO; the first frame paints from the local snapshot. */
    private volatile boolean tokenReady=false;
    private int tokenRevision;
    private final Object tokenLock=new Object();
    /** Saved accounts; only the current one has live state, the others keep their token and workspace choice. */
    public String accountId="";
    public JSONArray accounts=new JSONArray();
    private boolean reauthing=false;
    private long reauthAt=-1,loginAttempt;
    /** Sign-in form state, separate from the current account's status; signIns counts completed sign-ins. */
    public boolean signingIn=false;
    public String loginStatus="";
    public int signIns;
    public JSONObject chat,thinking=new JSONObject(),selectedLoop=new JSONObject();
    /** turn_id -> server-verified fork boundary readiness for the open chat. */
    private final Map<String,Boolean> forkableTurns=new HashMap<>();
    /** Bumped when forkability changes so the message adapter rebinds action rows. */
    public int forkRevision=0;
    private boolean forking=false;
    public JSONArray agents=new JSONArray(),chats=new JSONArray(),loops=new JSONArray(),skills=new JSONArray(),providers=new JSONArray(),approvals=new JSONArray();
    public final ArrayList<JSONObject> attachments=new ArrayList<>();
    public final Transcript transcript=new Transcript();
    /**
     * Last server history per chat (LRU, 8 chats). Re-entering a conversation renders from here
     * immediately and refreshes in the background; without it every tap waited on the network and
     * showed "正在读取对话…" even for a chat the user had just left. Backed by {@link ChatCache}.
     */
    /** Cheap fingerprint per chat so a refresh does not stringify megabytes just to compare. */
    private final java.util.HashMap<String,String> historyStamp=new java.util.HashMap<>();
    /** When each memory entry was fetched, so the same retention window applies before disk. */
    private final java.util.HashMap<String,Long> historySavedAt=new java.util.HashMap<>();
    /** Guards the store preload: a slow read must not overwrite the live network answer. */
    private long detailGen,detailLoaded;
    private boolean detailLoading;
    /** Cursor for the next older page; empty when the server has no more history. */
    /** Server-side hard upper bound for /chats/{id}/messages; 8 MiB returns 422. */
    private static final int HISTORY_PAGE_MAX_BYTES=4*1024*1024;
    private String historyNextBefore="";
    private boolean historyHasMore=false,historyLoadingEarlier=false,historyEarlierFailed=false;
    /** Background home warm-up: one chat at a time, and never for a chat the user has opened. */
    private String prefetchingChat="";
    /** Chats whose disk cache is being deleted; cold open must not resurrect it mid-clear. */
    private final Set<String> clearingChats=new HashSet<>();
    /** True while the transcript came from the local page and no server detail has landed yet. */
    private boolean localOnly;
    /** True when only the short local page is on screen; the full history still has to land. */
    private boolean coldPage;
    private ChatStore store;
    private String openChatId="";
    /** Built rows survive a re-entry; they are pure data and dominate open latency. */
    private final java.util.LinkedHashMap<String,RowCache> rowsByChat=new java.util.LinkedHashMap<>(4,0.75f,true){
        @Override protected boolean removeEldestEntry(java.util.Map.Entry<String,RowCache> eldest){return size()>4;}
    };
    private static final class Detail{final JSONObject json;final JSONArray history;final java.util.List<Transcript.Row> rows;final String nextBefore;final boolean hasMore;
        Detail(JSONObject j,JSONArray h,java.util.List<Transcript.Row> r,String n,boolean m){json=j;history=h;rows=r;nextBefore=n;hasMore=m;}}
    private static final class Prefetch{final JSONArray history;final java.util.List<Transcript.Row> rows;final long at;final String stamp;
        Prefetch(JSONArray h,java.util.List<Transcript.Row> r,long t,String s){history=h;rows=r;at=t;stamp=s;}}
    private static final class RowCache{final String stamp;final int count;final java.util.List<Transcript.Row> rows;
        RowCache(String s,int c,java.util.List<Transcript.Row> r){stamp=s;count=c;rows=r;}}
    private final java.util.LinkedHashMap<String,JSONArray> historyCache=
        new java.util.LinkedHashMap<String,JSONArray>(8,0.75f,true){
            @Override protected boolean removeEldestEntry(java.util.Map.Entry<String,JSONArray> eldest){return size()>5;}
        };
    /** 本地消息队列：追发不可用时暂存，回合结束后自动发送。 */
    public static final class Queued {
        public final String id; public JSONArray content; public String text;
        public String status="queued";
        Queued(String id,JSONArray content,String text){this.id=id;this.content=content;this.text=text;}
    }
    public final ArrayList<Queued> queue=new ArrayList<>();
    /** 等待服务端确认注入的追发：client_message_id → turn_id；只由主线程读写。 */
    private final LinkedHashMap<String,String> steering=new LinkedHashMap<>();
    private String steerChat="";
    private Runnable steerPoll;
    public boolean loggedIn=false,busy=false,running=false,autoFollow=true,archived=false,loopActive=false,sessionModels=true;
    public int uploads=0;
    public final Map<String,Boolean> expanded=new HashMap<>();
    private boolean renderQueued=false;
    /** Coalesces the five catalog requests that open() starts into one visible render. */
    private final Runnable catalogEmit=()->emit();
    private void scheduleCatalogEmit(){main.removeCallbacks(catalogEmit);main.postDelayed(catalogEmit,70);}
    /** Model/Loop/Skill catalogs change rarely; a quick chat re-entry should not refetch all five. */
    private static final long CATALOG_TTL_MS=30_000;
    private long modelsLoadedAt,commandsLoadedAt;
    final List<WelcomePrompts.Prompt> promptCatalog=new ArrayList<>();
    List<WelcomePrompts.Prompt> welcomePrompts=new ArrayList<>();
    private final Random promptRandom=new Random();
    public ChatController(Context context) {
        this.context=context; prefs=context.getSharedPreferences("connection",0); vault=new TokenVault(context);
        PawApplication app=(PawApplication)context.getApplicationContext();
        appPrefs=app==null?null:app.appPrefs;
        autoFollow=followPrefEnabled();
        accounts=Accounts.parse(prefs.getString("accounts","[]"));
        if(accounts.length()==0)migrateLegacy();
        JSONObject current=Accounts.find(accounts,prefs.getString("currentAccount",""));
        if(current==null)current=accounts.optJSONObject(0);
        if(current!=null)load(current);else base=BuildConfig.DEFAULT_SERVER;
        try(InputStream in=context.getAssets().open("welcome-prompts.json");java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream()) {
            byte[] buffer=new byte[4096];int n;while((n=in.read(buffer))!=-1)out.write(buffer,0,n);
            promptCatalog.addAll(WelcomePrompts.parse(out.toString("UTF-8")));
        }catch(IOException ignored){}
        refreshWelcomePrompts();
    }
    void refreshWelcomePrompts(){welcomePrompts=WelcomePrompts.choose(promptCatalog,welcomePrompts,promptRandom);}
    void usePrompt(WelcomePrompts.Prompt prompt){draft+=(draft.isEmpty()?"":"\n")+prompt.text();saveDraft();emit();}
    public ApiClient api() {return new ApiClient(base,token,agent);}
    public long scope() {return generation;}
    /** Single-account installs kept one connection in flat keys; move it into the first saved account. */
    private void migrateLegacy() {
        String legacyBase=prefs.getString("base","");if(legacyBase.isEmpty())return;
        String id=UUID.randomUUID().toString(),user=prefs.getString("username","");
        JSONObject account=Accounts.create(id,"",legacyBase,user);
        Json.put(account,"agent",prefs.getString("agent","default"));Json.put(account,"lastChat",prefs.getString("lastChat",""));Json.put(account,"anonymous",prefs.getBoolean("anonymous",false));
        vault.migrateLegacy(id);
        Map<String,?> saved=prefs.getAll();SharedPreferences.Editor edit=prefs.edit();
        for(Map.Entry<String,String> key:Accounts.legacyKeys(saved.keySet(),legacyBase,user,id).entrySet()){if(saved.get(key.getKey()) instanceof String value)edit.putString(key.getValue(),value);edit.remove(key.getKey());}
        accounts=Json.arr(account);
        edit.remove("base").remove("username").remove("anonymous").remove("agent").remove("lastChat").putString("accounts",accounts.toString()).putString("currentAccount",id).apply();
    }
    private void load(JSONObject account) {
        accountId=Json.str(account,"id");base=Json.str(account,"base");username=Json.str(account,"username");agent=Json.str(account,"agent","default");
        token="";tokenReady=false;loggedIn=account.optBoolean("anonymous") || vault.hasToken(accountId);chat=null;draft=setting("draft","");
        final int revision=++tokenRevision;final String id=accountId;final boolean anonymous=account.optBoolean("anonymous");
        io.execute(()->{
            String decrypted=vault.readToken(id);
            main.post(()->{
                if(revision!=tokenRevision)return;
                token=decrypted;tokenReady=true;loggedIn=!decrypted.isEmpty()||anonymous;
                synchronized(tokenLock){tokenLock.notifyAll();}
                emit();
            });
        });
        restoreHomeSnapshot();
    }
    private void saveAccounts() {prefs.edit().putString("accounts",accounts.toString()).putString("currentAccount",accountId).apply();}
    private String homeSnapshotKey(){return "homeSnapshot:"+accountId+":"+archived;}
    /** Paints the last known list before the network answers; refreshChats replaces it when it lands. */
    private void restoreHomeSnapshot(){
        if(accountId==null||accountId.isEmpty())return;
        String raw=prefs.getString(homeSnapshotKey(),"");
        if(raw.isEmpty())return;
        try{JSONArray saved=Json.array(Json.parse(raw));if(saved.length()>0){chats=saved;chatsVersion++;}}catch(Exception ignored){}
    }
    private void saveHomeSnapshot(JSONArray list,boolean requestedArchived){
        if(accountId==null||accountId.isEmpty()||requestedArchived!=archived)return;
        final String key=homeSnapshotKey();
        // Serialising ~50 chats is small but still main-thread work; the snapshot is only read
        // after a restart, so it can hit disk from IO.
        io.execute(()->{try{prefs.edit().putString(key,list.toString()).apply();}catch(Exception ignored){}});
    }
    private void remember(String key,Object value) {JSONObject account=Accounts.find(accounts,accountId);if(account!=null){Json.put(account,key,value);saveAccounts();}}
    private void forgetSettings(String id) {
        String prefix=Accounts.settingPrefix(id);SharedPreferences.Editor edit=prefs.edit();
        for(String key:prefs.getAll().keySet())if(key.startsWith(prefix))edit.remove(key);edit.apply();
    }
    private void resetWorkspace() {
        chat=null;draft="";attachments.clear();approvals=new JSONArray();transcript.clear();expanded.clear();agents=new JSONArray();chats=new JSONArray();chatsVersion++;groupsVersion++;prefetchingChat="";openChatId="";
        loops=new JSONArray();skills=new JSONArray();providers=new JSONArray();modelsLoadedAt=0;commandsLoadedAt=0;chatGroups=new JSONArray();chatGroupsLoading=false;selectedLoop=new JSONObject();loopActive=false;archived=false;autoFollow=followPrefEnabled();
    }
    public String accountLabel() {return Accounts.label(Accounts.find(accounts,accountId));}
    public boolean signedIn(JSONObject account) {return account.optBoolean("anonymous") || vault.hasToken(Json.str(account,"id"));}
    public void switchAccount(String id) {
        JSONObject account=Accounts.find(accounts,id);if(account==null || id.equals(accountId) && loggedIn)return;
        saveDraft();invalidate();historyCache.clear();historyStamp.clear();historySavedAt.clear();resetWorkspace();load(account);saveAccounts();reauthAt=-1;loginAttempt++;signingIn=false;loginStatus="";
        statusError=false;status=loggedIn?"正在加载工作区…":"未连接";emit();if(loggedIn)start();
    }
    public void renameAccount(String id,String name) {JSONObject account=Accounts.find(accounts,id);if(account==null)return;Json.put(account,"name",name.trim());saveAccounts();emit();}
    public void removeAccount(String id) {
        if(Accounts.find(accounts,id)==null)return;
        vault.forget(id);forgetSettings(id);accounts=Accounts.without(accounts,id);
        if(!id.equals(accountId)){saveAccounts();emit();return;}
        invalidate();resetWorkspace();JSONObject next=accounts.optJSONObject(0);
        if(next!=null)load(next);else{accountId="";base=BuildConfig.DEFAULT_SERVER;username="";token="";tokenReady=true;agent="default";loggedIn=false;}
        saveAccounts();statusError=false;status=loggedIn?"正在加载工作区…":"未连接";emit();if(loggedIn)start();
    }
    public void attach(Listener l) {listener=l;foreground=true;emit(); main.removeCallbacks(poll);main.post(poll);}
    public void detach(Listener l) {if(listener==l) {listener=null;foreground=false;main.removeCallbacks(poll);}}
    public void emit() {if(listener!=null){long started=SystemClock.uptimeMillis();listener.changed();renderCostMs=SystemClock.uptimeMillis()-started;}}
    public void notice(String text) {if(listener!=null)listener.notice(text);else status=text;}
    /** Keeps per-turn disclosure state bounded on very long conversations. */
    public void setExpanded(String id,boolean open){
        if(!expanded.containsKey(id)&&expanded.size()>512){
            Iterator<String> it=expanded.keySet().iterator();
            for(int i=0;i<128&&it.hasNext();i++){it.next();it.remove();}
        }
        expanded.put(id,open);
    }
    // Long transcripts cost more per render; back off so streaming never saturates the main thread.
    /**
     * Coalesces stream ticks into frame-sized renders.
     *
     * <p>The floor used to be 100 ms with a 3x cost multiplier, so a mid-size transcript repainted
     * only every 300 ms and the answer visibly arrived in lumps. A bound row now updates its text
     * in place, which makes a repaint cheap, so the window can follow the display instead of the
     * other way round: ~4 frames of headroom, still backing off if a render turns out expensive.
     */
    private void throttledEmit() {if(!renderQueued){renderQueued=true;main.postDelayed(()->{renderQueued=false;emit();},Math.max(50,Math.min(240,renderCostMs*2)));}}
    private void awaitToken(){
        synchronized(tokenLock){
            long deadline=System.currentTimeMillis()+3000;
            while(!tokenReady && System.currentTimeMillis()<deadline){try{tokenLock.wait(100);}catch(InterruptedException e){Thread.currentThread().interrupt();break;}}
        }
    }
    public <T> void task(Work<T> work,Consumer<T> success) {task(work,success,this::failure);}
    public <T> void task(Work<T> work,Consumer<T> success,Consumer<Exception> failed) {
        long target=generation;
        io.execute(()->{
            awaitToken();
            ApiClient client=api();
            try {T result=work.run(client);main.post(()->{if(target==generation)success.accept(result);});}
            catch(Exception e){main.post(()->{if(target==generation)failed.accept(e);});}});
    }
    public void failure(Exception e) {
        if(e instanceof ApiClient.ApiException a && a.status==401) {expired(a);return;}
        statusError=true;
        status=StatusText.friendly(e); notice(status);emit();
    }
    /** Re-signs in the current account to its server; kept for callers that predate saved accounts. */
    public void login(String address,String user,String password,String manualToken) {
        login(accountId,Json.str(Accounts.find(accounts,accountId),"name"),address,user,password,manualToken,false);
    }
    /**
     * Signs in to target (a new account when empty). The current account keeps working until the
     * attempt succeeds, so a wrong password or unreachable server never interrupts it.
     */
    public void login(String target,String name,String address,String user,String password,String manualToken,boolean rememberPassword) {
        long attempt=++loginAttempt;signingIn=true;loginStatus="正在连接…";emit();
        ApiClient client=new ApiClient(address,"","default");
        io.execute(()->{JSONObject result=null;Exception failure=null;
            try {
                JSONObject s=Json.object(client.call("GET","/auth/status",null));
                if(!manualToken.isEmpty()) {
                    JSONObject verified=Json.object(new ApiClient(address,manualToken,"default").call("GET","/auth/verify",null));
                    result=Json.obj("token",manualToken,"username",user.isEmpty()?Json.str(verified,"username"):user);
                } else if(!s.optBoolean("enabled",true)) result=Json.obj("token","","username","default","anonymous",true);
                else {
                    JSONObject r=Json.object(client.call("POST","/auth/login",Json.obj("username",user,"password",password)));
                    result=Json.obj("token",Json.str(r,"token"),"username",Json.str(r,"username",user));
                }
            }catch(Exception e){failure=e;}
            JSONObject value=result;Exception error=failure;
            main.post(()->{if(attempt!=loginAttempt)return;if(error!=null)loginFailed(error);else saveLogin(target,name,address,value,rememberPassword && manualToken.isEmpty()?password:"");});
        });
    }
    /** Drops a pending sign-in, e.g. when the user leaves the form; its result is ignored. */
    public void cancelLogin() {if(!signingIn)return;loginAttempt++;signingIn=false;loginStatus="";emit();}
    private void saveLogin(String target,String name,String address,JSONObject r,String password) {
        String user=Json.str(r,"username"),fresh=Json.str(r,"token");boolean anonymous=r.optBoolean("anonymous",false),keep=!anonymous && !password.isEmpty();
        JSONObject account=Accounts.match(accounts,address,user),edited=account==null?Accounts.find(accounts,target):null;
        if(account==null)account=edited;
        String id=account==null?UUID.randomUUID().toString():Json.str(account,"id");
        try {if(!fresh.isEmpty())vault.saveToken(id,fresh);else vault.clearToken(id);if(keep)vault.savePassword(id,password);else vault.clearPassword(id);}
        catch(Exception e){loginFailed(new IOException("无法安全保存登录状态",e));return;}
        saveDraft();invalidate();
        if(account==null){account=Accounts.create(id,name,address,user);accounts.put(account);}
        else if(edited!=null && !(address.equals(Json.str(edited,"base")) && user.equals(Json.str(edited,"username")))) {
            // Another server or user is another identity; its workspace choice and local drafts must not carry over.
            forgetSettings(id);Json.put(account,"agent","default");Json.put(account,"lastChat","");
        }
        if(!name.isBlank() || id.equals(target))Json.put(account,"name",name.trim());
        Json.put(account,"base",address);Json.put(account,"username",user);Json.put(account,"anonymous",anonymous);Json.put(account,"remember",keep);
        resetWorkspace();load(account);saveAccounts();reauthAt=-1;signingIn=false;loginStatus="";signIns++;start();
    }
    private void loginFailed(Exception e) {
        signingIn=false;statusError=true;
        loginStatus=e instanceof ApiClient.ApiException a && a.status==401?"用户名、密码或访问令牌不正确":StatusText.friendly(e);
        notice(loginStatus);emit();
    }
    private void expired(ApiClient.ApiException e) {
        if(reauthing)return;
        long now=SystemClock.elapsedRealtime();String password=accountId.isEmpty() || username.isEmpty()?"":vault.readPassword(accountId);
        // At most one automatic sign-in per minute, so a server rejecting fresh tokens cannot loop.
        if(!password.isEmpty() && (reauthAt<0 || now-reauthAt>60000)){reauthAt=now;reauth(password);return;}
        signOut(false);notice(e.getMessage());
    }
    private void reauth(String password) {
        String id=accountId,user=username;ApiClient signIn=new ApiClient(base,"",agent);
        saveDraft();invalidate();reauthing=true;busy=true;statusError=false;status="登录已过期，正在自动重新登录…";emit();
        task(a->Json.object(signIn.call("POST","/auth/login",Json.obj("username",user,"password",password))),r->{
            reauthing=false;busy=false;String fresh=Json.str(r,"token");
            try{if(fresh.isEmpty())throw new IOException("服务器未返回登录令牌");vault.saveToken(id,fresh);}
            catch(Exception e){signOut(false);notice("自动重新登录失败，请手动登录");return;}
            // Requests sent with the old token while signing in may still fail; drop their results.
            token=fresh;tokenReady=true;synchronized(tokenLock){tokenLock.notifyAll();}invalidate();start();
        },e->{
            reauthing=false;busy=false;boolean rejected=e instanceof ApiClient.ApiException a && (a.status==401 || a.status==403);
            signOut(rejected);notice(rejected?"保存的密码已失效，请重新登录":"登录已过期，自动重新登录失败，请检查网络后重新登录");
        });
    }
    public void start() {start(false);}
    /**
     * @param restore when true the chat list reload re-opens the account's last conversation, which is
     *                how the "启动时恢复上次会话" setting bypasses the list.
     */
    public void start(boolean restore) {
        if(!loggedIn)return;statusError=false;status="正在加载工作区…";emit();
        task(a->Json.object(a.call("GET","/agents",null)),r->{
            agents=Json.array(r.opt("agents"));String chosen="";
            for(int i=0;i<agents.length();i++) {JSONObject x=agents.optJSONObject(i); if(x==null || !x.optBoolean("enabled",true) || !x.optBoolean("available_in_chat",true))continue;
                if(chosen.isEmpty() || x.optString("id").equals(agent))chosen=x.optString("id"); }
            if(chosen.isEmpty()){statusError=true;status="没有可用于聊天的智能体";emit();return;}
            // The home list stays the default; only the launch setting asks for the last chat.
            selectAgent(chosen,restore);
        });
    }
    /**
     * Reloads only the agent list after it changed elsewhere (create/edit/delete in the console).
     * Unlike {@link #start(boolean)} this must not reset the open chat or the draft, so it updates
     * the array in place and repaints.
     */
    public void reloadAgents(Runnable completed) {
        if(!loggedIn)return;
        task(a->Json.object(a.call("GET","/agents",null)),r->{
            agents=Json.array(r.opt("agents"));emit();if(completed!=null)completed.run();
        });
    }
    /** Cold-start restore: reuse the loaded agent list when possible, otherwise start from scratch. */
    public void restoreLastChat() {
        if(!loggedIn)return;
        if(agents.length()==0)start(true);
        else selectAgent(agent,true);
    }
    private void invalidate() {generation++;reauthing=false;turn.reset();prefetchingChat="";overflowWaiting=false;cancelRecovery();settleRevision++;chatsRevision++;chatsLoading=false;chatGroupsLoading=false;pluginsLoading=false;promptOptimizerInstalled=false;questionModalInstalled=false;lastPresenceHeartbeat=0;statusError=false;activeChatList=null;thinkingRevision++;thinkingLoading=false;thinking=new JSONObject();stopWatchdog();if(stream!=null)stream.cancel();stream=null;running=false;busy=false;approvalBusy=false;uploads=0;recovery.reset();pendingReceipt="";compacting=false;activeContextLimit=0;commandsLoading=0;commandsError="";historyNextBefore="";historyHasMore=false;historyLoadingEarlier=false;historyEarlierFailed=false;detailLoading=false;forking=false;forkableTurns.clear();forkRevision++;queue.clear();steering.clear();if(steerPoll!=null)main.removeCallbacks(steerPoll);}
    /** Signs out the current account and forgets its remembered password; the account entry stays saved. */
    public void logout() {signOut(true);}
    public void logout(String id) {
        if(id.equals(accountId)){logout();return;}
        JSONObject account=Accounts.find(accounts,id);if(account==null)return;
        vault.forget(id);Json.put(account,"anonymous",false);Json.put(account,"remember",false);saveAccounts();emit();
    }
    private void signOut(boolean forgetPassword) {
        invalidate();
        if(!accountId.isEmpty()){vault.clearToken(accountId);if(forgetPassword){vault.clearPassword(accountId);remember("remember",false);}remember("anonymous",false);}
        token="";tokenReady=true;synchronized(tokenLock){tokenLock.notifyAll();}loggedIn=false;historyCache.clear();historyStamp.clear();historySavedAt.clear();resetWorkspace();statusError=false;status="未连接";emit();
    }
    public void selectAgent(String id,boolean restore) {
        saveDraft();invalidate();agent=id;remember("agent",id);chat=null;openChatId="";draft=setting("draft","");attachments.clear();transcript.clear();approvals=new JSONArray();expanded.clear();
        thinking=new JSONObject();selectedLoop=new JSONObject();loopActive=false;autoFollow=followPrefEnabled();skills=new JSONArray();loops=new JSONArray();providers=new JSONArray();chats=new JSONArray();chatGroups=new JSONArray();chatsVersion++;groupsVersion++;
        refreshCatalog();refreshChats(restore);refreshChatGroups();emit();
    }
    public void refreshChats(boolean restore) {
        refreshChats(restore,false,null,null);
    }
    public void refreshChats(Runnable completed) {refreshChats(completed,null);}
    public void refreshChats(Runnable completed,Runnable failed) {
        // Opening history can share an existing request for the same agent/filter.
        // Mutation-triggered refreshes still start a fresh request to get new data.
        if(chatsLoading && activeChatList!=null && activeChatList.archived==archived){activeChatList.add(completed,failed);return;}
        refreshChats(false,false,completed,failed);
    }
    private void refreshChats(boolean restore,boolean quiet,Runnable completed,Runnable failed) {
        if(quiet && chatsLoading)return;
        int revision=++chatsRevision;boolean requestedArchived=archived;chatsLoading=true;
        ChatListRequest request=new ChatListRequest(requestedArchived);request.add(completed,failed);activeChatList=request;
        String path=ChatHistory.listPath(requestedArchived);
        task(a->{Object result=quiet?a.optionalStatus(path):a.call("GET",path,null);
            if(!(result instanceof JSONArray))throw new IOException("服务器返回了无效的对话列表");return (JSONArray)result;
        },r->{
            if(revision!=chatsRevision){request.finish(false);return;}chatsLoading=false;activeChatList=null;
            if(requestedArchived!=archived){request.finish(false);return;}
            saveHomeSnapshot(r,requestedArchived);
            boolean changed=!chats.toString().equals(r.toString());if(changed){chats=r;chatsVersion++;}
            changed=ChatHistory.syncName(chat,r)||changed;
            // Metadata refresh must not replace stream/error status or reset the active conversation.
            if(!running && (status.equals("正在加载工作区…")||status.equals("正在重新连接…"))){statusError=false;status="已连接";}
            if(changed || !quiet)emit();
            if(restore) {String last=Json.str(Accounts.find(accounts,accountId),"lastChat");for(int i=0;i<r.length();i++){JSONObject item=r.optJSONObject(i);if(item!=null && item.optString("id").equals(last)){open(item);break;}}}
            request.finish(true);
        },e->{
            if(revision!=chatsRevision){request.finish(false);return;}chatsLoading=false;activeChatList=null;
            if(!quiet || !request.callbacks.isEmpty() || e instanceof ApiClient.ApiException a && a.status==401)failure(e);
            request.finish(false);
        });
    }
    /** Chat groups are optional metadata; an old server or a failure falls back to time buckets. */
    public void refreshChatGroups() {
        if(chatGroupsLoading)return;
        chatGroupsLoading=true;
        task(a->Json.array(a.call("GET","/chats/groups",null)),r->{
            chatGroupsLoading=false;
            if(!chatGroups.toString().equals(r.toString())){chatGroups=r;groupsVersion++;emit();}
        },e->{
            chatGroupsLoading=false;
            if(e instanceof ApiClient.ApiException a && a.status==401){failure(e);return;}
            if(chatGroups.length()>0){chatGroups=new JSONArray();emit();}
        });
    }
    public void refreshCatalog() {
        long now=SystemClock.elapsedRealtime();
        if(providers.length()==0||now-modelsLoadedAt>CATALOG_TTL_MS){
            task(a->Json.object(a.call("GET","/workspace/running-config",null)),r->{approvalLevel=setting("level",r.optString("approval_level","AUTO"));scheduleCatalogEmit();});
            task(a->Json.array(a.call("GET","/models",null)),r->{providers=r;modelsLoadedAt=SystemClock.elapsedRealtime();scheduleCatalogEmit();});
        }else approvalLevel=setting("level",approvalLevel);
        refreshCommands();
        refreshThinking();
        refreshPlugins();
    }
    /** Detects the prompt-optimizer-plus plugin; failures leave the plugin UI hidden. */
    public void refreshPlugins() {
        if(!loggedIn||pluginsLoading)return;
        pluginsLoading=true;
        task(a->PluginCatalog.list(a.call("GET","/plugins",null)),list->{
            pluginsLoading=false;
            boolean available=PromptOptimizerClient.isAvailable(list);
            boolean questionModal=QuestionModalClient.isAvailable(list);
            if(available!=promptOptimizerInstalled||questionModal!=questionModalInstalled){
                promptOptimizerInstalled=available;questionModalInstalled=questionModal;emit();
            }
        },e->{
            pluginsLoading=false;
            if(e instanceof ApiClient.ApiException a&&a.status==401)failure(e);
        });
    }
    public void refreshCommands() {
        if(commandsLoading>0)return;
        long now=SystemClock.elapsedRealtime();
        if(loops.length()>0&&skills.length()>0&&now-commandsLoadedAt<CATALOG_TTL_MS)return;
        commandsLoading=2;commandsError="";scheduleCatalogEmit();
        task(a->Json.array(a.call("GET","/loops",null)),r->{loops=r;commandsLoading--;if(commandsLoading==0)commandsLoadedAt=SystemClock.elapsedRealtime();scheduleCatalogEmit();},e->commandLoadFailed("Loop / 插件",e));
        task(a->Json.array(a.call("GET","/skills",null)),r->{skills=r;commandsLoading--;if(commandsLoading==0)commandsLoadedAt=SystemClock.elapsedRealtime();scheduleCatalogEmit();},e->commandLoadFailed("技能",e));
    }
    private void commandLoadFailed(String name,Exception e){commandsLoading=Math.max(0,commandsLoading-1);commandsError+=(commandsError.isEmpty()?"":"、")+name;if(e instanceof ApiClient.ApiException a&&a.status==401){failure(e);return;}scheduleCatalogEmit();}
    private String settingKey(String kind) {return Accounts.settingPrefix(accountId)+agent+"|"+(chat==null?"draft":chat.optString("id"))+"|"+kind;}
    /** Per-account collapsed home sections, keyed by group id or bucket name. */
    private String homeCollapseKey(){return Accounts.settingPrefix(accountId)+"home|collapsedSections";}
    public Set<String> collapsedHomeSections(){
        String raw=prefs.getString(homeCollapseKey(),"");
        Set<String> result=new HashSet<>();
        for(String part:raw.split(";",-1))if(!part.isBlank())result.add(part);
        return result;
    }
    public void toggleHomeSection(String key,boolean collapsed){
        if(key==null||key.isBlank())return;
        Set<String> next=collapsedHomeSections();
        if(collapsed)next.add(key);else next.remove(key);
        StringBuilder out=new StringBuilder();
        for(String item:next)out.append(item).append(';');
        prefs.edit().putString(homeCollapseKey(),out.toString()).apply();
    }
    private String setting(String kind,String fallback) {return prefs.getString(settingKey(kind),fallback);}
    public void setApprovalLevel(String level) {approvalLevel=level;prefs.edit().putString(settingKey("level"),level).apply();emit();}
    public void saveDraft() {if(!accountId.isEmpty())prefs.edit().putString(settingKey("draft"),draft).apply();}
    private void savePending(String id,JSONArray content) {prefs.edit().putString(settingKey("pending"),ChatHistory.pending(id,content,System.currentTimeMillis()).toString()).apply();}
    private void clearPending() {if(chat!=null)prefs.edit().remove(settingKey("pending")).apply();}
    /**
     * Server-computed boundary readiness map shipped with detail/history pages. Detail replaces
     * the map (it is a new chat); older pages merge theirs.
     */
    private void applyForkCapabilities(JSONObject response,boolean merge){
        JSONObject caps=Json.object(response==null?null:response.opt("turn_fork_capabilities"));
        boolean changed=false;
        if(!merge&&!forkableTurns.isEmpty()){forkableTurns.clear();changed=true;}
        if(caps!=null){
            Iterator<String> keys=caps.keys();
            while(keys.hasNext()){
                String turn=keys.next();boolean can=caps.optBoolean(turn,false);
                Boolean old=forkableTurns.put(turn,can);
                if(old==null||old!=can)changed=true;
            }
        }
        if(changed)forkRevision++;
    }
    /** Whether this row can open the fork at its completed turn boundary. */
    public boolean canFork(Transcript.Row row){
        return row!=null&&!row.turnId.isEmpty()&&Boolean.TRUE.equals(forkableTurns.get(row.turnId));
    }
    /** Creates an independent conversation at the selected turn and switches to it. */
    public void forkAtTurn(String turnId){
        if(chat==null||forking)return;
        String chatId=Json.str(chat,"id");
        if(chatId.isEmpty()||turnId==null||turnId.isEmpty())return;
        forking=true;notice("正在创建分支…");
        task(a->Json.object(a.call("POST","/chats/"+ApiClient.enc(chatId)+"/fork",Json.obj("turn_id",turnId))),r->{
            forking=false;
            if(r==null||Json.str(r,"id").isEmpty()){notice("创建分支失败：服务器未返回新会话");return;}
            open(r);
            refreshChats(false);
            notice("已创建分支");
        },e->{forking=false;failure(e);});
    }
    public void newChat() {
        refreshWelcomePrompts();
        saveDraft();invalidate();chat=null;openChatId="";transcript.clear();attachments.clear();approvals=new JSONArray();expanded.clear();autoFollow=followPrefEnabled();loopActive=false;selectedLoop=new JSONObject();
        draft=setting("draft","");remember("lastChat","");statusError=false;status="新建任务";refreshCatalog();emit();
    }
    public void open(JSONObject spec) {
        saveDraft();invalidate();chat=Json.copy(spec);attachments.clear();approvals=new JSONArray();expanded.clear();autoFollow=followPrefEnabled();loopActive=false;selectedLoop=new JSONObject();
        draft=setting("draft","");remember("lastChat",chat.optString("id"));
        String chatId=chat.optString("id");
        historyNextBefore="";historyHasMore=false;historyLoadingEarlier=false;historyEarlierFailed=false;
        int days=appPrefs().cacheDays();
        JSONArray cached=chatId.isEmpty()?null:historyCache.get(chatId);
        Long savedAt=historySavedAt.get(chatId);
        if(cached!=null&&days>0&&savedAt!=null&&System.currentTimeMillis()-savedAt>days*86400000L){
            historyCache.remove(chatId);historyStamp.remove(chatId);historySavedAt.remove(chatId);cached=null;
        }
        RowCache cachedRows=chatId.isEmpty()?null:rowsByChat.get(chatId);
        java.util.List<Transcript.Row> known=cachedRows!=null&&cachedRows.count==(cached==null?-1:cached.length())
            &&cachedRows.stamp.equals(historyStamp.get(chatId))?cachedRows.rows:null;
        final boolean prebuild=known==null&&!chatId.isEmpty();
        final String knownStamp=chatId.isEmpty()?null:historyStamp.get(chatId);
        // Coming back to the chat that is already in memory: keep its transcript, do not re-parse.
        boolean reuse=!chatId.isEmpty()&&chatId.equals(openChatId)&&transcript.hasHistory();
        if(!reuse){
            transcript.clear();
            if(cached!=null)transcript.history(cached,known);
        }
        openChatId=chatId;localOnly=false;coldPage=false;
        // A cached chat paints right away; only a cold chat shows the loading banner.
        boolean paint=cached!=null||reuse;
        detailLoading=!paint&&!chatId.isEmpty();
        busy=!paint;statusError=false;status=paint?"已连接":"正在读取对话…";
        emit();
        final long req=++detailGen;
        final boolean cold=cached==null;
        if(cold&&!chatId.isEmpty()&&days>0&&!clearingChats.contains(chatId))loadFromStore(chatId,days,req);
        String path=ChatHistory.detailPath(chatId);
        task(a->{
            JSONObject json=Json.object(a.call("GET",path,null));
            // Building ~1000 rows takes 48-90 ms; do it here instead of blocking the first frame.
            // A prefetched row cache is only reused when the server stamp still matches; otherwise
            // the new history is projected here too, so the main thread never has to rebuild it.
            JSONArray messages=Json.array(json.opt("messages"));
            boolean needRows=prebuild||knownStamp==null||!historyStamp(messages).equals(knownStamp);
            List<Transcript.Row> rows=null;
            if(needRows)try{rows=Transcript.buildRows(messages);}catch(Exception ignored){}
            JSONObject meta=Json.object(json.opt("history"));
            String nextBefore=Json.str(meta,"next_before");
            return new Detail(json,null,rows,nextBefore,meta.optBoolean("has_more",false)&&!nextBefore.isEmpty());
        },d->{
            JSONObject r=d.json;
            busy=false;
            // Notifications open a chat by id, without its list row; take the real title from the
            // detail so the header is not stuck on "New Chat".
            if(Json.str(chat,"name").isEmpty()||"New Chat".equals(Json.str(chat,"name"))){
                String fresh=Json.str(r,"name");if(!fresh.isEmpty())Json.put(chat,"name",fresh);
            }
            // Prefer the fresh detail status; the list entry may be stale if the run just ended.
            boolean active="running".equals(Json.str(r,"status",Json.str(spec,"status")));
            historyNextBefore=d.nextBefore;historyHasMore=d.hasMore;
            JSONArray history=d.history!=null?d.history:Json.array(r.opt("messages"));
            // Only rebuild the list when the server actually has something new, otherwise the
            // cached transcript would flash and re-layout for nothing. Compare a cheap stamp
            // (count + last id) instead of serialising the whole history on the main thread.
            String stamp=historyStamp(history);
            boolean identical=stamp.equals(historyStamp.get(chatId));
            // A cold page only holds ~60 rows, so it must be replaced even when the stamp agrees.
            boolean unchanged=!coldPage&&transcript.hasHistory()&&identical;
            if(!unchanged){
                // The detail JSONArray is treated as read-only: Transcript copies every block it
                // installs, and the disk writer only reads. Serialising it here cost a full
                // stringify of up to 1.4 MB on the main thread.
                historyCache.put(chatId,history);
                historyStamp.put(chatId,stamp);
                // The detail is now only the latest page. Merge it into rows already loaded from
                // the local cold page or an older network page instead of replacing them.
                if(transcript.hasHistory())transcript.merge(history);
                else transcript.history(history,d.rows);
            }
            detailLoaded=req;localOnly=false;detailLoading=false;
            historySavedAt.put(chatId,System.currentTimeMillis());
            // Refresh the disk copy off the main thread; an unchanged chat only bumps its mtime.
            if(days>0&&!chatId.isEmpty()){
                JSONArray snapshot=history;
                if(identical)io.execute(()->{store().touch(chatId,System.currentTimeMillis());store().prune(days);});
                else io.execute(()->{store().save(chatId,snapshot,System.currentTimeMillis());store().prune(days);});
            }
            if(active){
                // The chat is still running server-side: keep its last turn open instead of retiring it.
                transcript.resumeTurn();
                JSONObject pending=ChatHistory.pendingToRestore(setting("pending",""),history,System.currentTimeMillis());
                if(pending!=null){pendingReceipt=Json.str(pending,"id");transcript.addUser(pendingReceipt,Json.array(pending.opt("content")),Transcript.Delivery.PENDING);}
            } else {
                transcript.finish(false);clearPending();
                // finish() bumps the revision; re-arm the cached rows so re-entry does not rebuild
                // ~1000 rows for an untouched history.
                RowCache cachedRows2=rowsByChat.get(chatId);
                if(cachedRows2!=null&&cachedRows2.stamp.equals(stamp))transcript.keepRows(cachedRows2.rows);
            }
            applyForkCapabilities(r,false);
            statusError=false;status="已连接";emit();
            // Detail first; catalog is useful chrome but must not compete with the transcript paint.
            refreshCatalog();refreshLoop();pollApprovals();
            if(active)reconnect();else preloadEarlier(chatId,req,4);
        },e->{
            busy=false;detailLoading=false;
            // With cache on screen an offline blip should not blank the conversation.
            if(transcript.hasHistory()){
                statusError=true;status="离线 · 正在显示本地消息";emit();
                // The cold page is short on purpose; offline is when the full local copy matters.
                if(localOnly)expandLocal(chatId,req);
            }else{failure(e);refreshCatalog();refreshLoop();pollApprovals();}
        });
    }
    public boolean loadingDetail(){return detailLoading;}
    public boolean earlierFailed(){return historyEarlierFailed;}
    /** Clears the banner state before the UI retries the failed older-page request. */
    public void retryEarlier(){historyEarlierFailed=false;statusError=false;if(!running)status="已连接";emit();}
    /** Whether the server has an older page beyond the rows currently in memory. */
    public boolean hasEarlier(){return chat!=null&&historyHasMore&&!historyNextBefore.isEmpty()&&!historyLoadingEarlier;}
    /**
     * A history page only holds a few turns / blocks. Opening a long conversation used to show
     * just the tail of its last turn (often a single final reply), with earlier pages hidden
     * behind a scroll-up load. Pull four bounded older pages in the background so recent
     * intermediate outputs are already present; further pages still load on scroll.
     */
    private void preloadEarlier(String chatId,long req,int remaining){
        if(remaining<=0||req!=detailGen||running||chatId==null||!chatId.equals(openChatId)
                ||historyLoadingEarlier||!historyHasMore||historyNextBefore.isEmpty())return;
        loadEarlier(()->preloadEarlier(chatId,req,remaining-1));
    }
    /**
     * Loads one older page from /chats/{id}/messages. The server's limit counts turns, not
     * messages, so three turns keeps one swipe from dumping dozens of step chips at once. The
     * server's max_bytes upper bound is 4 MiB; asking for 8 MiB gets a 422 before the page is read.
     * The 2.3+ detail endpoint only returns the
     * latest page; 2.2.x ignores full_history and has no history metadata, so hasEarlier() stays
     * false and the old full-history behaviour is unchanged.
     */
    public void loadEarlier(Runnable done){
        if(chat==null||historyLoadingEarlier||!historyHasMore||historyNextBefore.isEmpty()){
            if(done!=null)done.run();return;
        }
        final String chatId=Json.str(chat,"id"),cursor=historyNextBefore;
        final long req=detailGen;
        historyLoadingEarlier=true;
        String path="/chats/"+ApiClient.enc(chatId)+"/messages?before="+ApiClient.enc(cursor)+"&limit=3&max_bytes="+HISTORY_PAGE_MAX_BYTES+"&include_app_owned=false";
        task(a->Json.object(a.call("GET",path,null)),page->{
            if(req!=detailGen||!chatId.equals(openChatId)){
                if(done!=null)done.run();return;
            }
            JSONArray older=Json.array(page.opt("messages"));
            String next=Json.str(page,"next_before");
            transcript.prepend(older);
            historyNextBefore=next;
            historyHasMore=page.optBoolean("has_more",false)&&!next.isEmpty()&&older.length()>0;
            cacheOlder(chatId,older);
            historyLoadingEarlier=false;historyEarlierFailed=false;
            applyForkCapabilities(page,true);
            if(!running){statusError=false;status="已连接";}
            emit();
            if(done!=null)done.run();
        },e->{
            if(req==detailGen&&chatId.equals(openChatId)){
                historyLoadingEarlier=false;historyEarlierFailed=true;
                if(e instanceof ApiClient.ApiException a&&a.status==401){failure(e);}
                else if(running)notice("更早的消息加载失败，请重试");
                else{statusError=true;status="更早的消息加载失败，请重试";notice(status);emit();}
            }
            if(done!=null)done.run();
        });
    }
    private void cacheOlder(String chatId,JSONArray older){
        if(older==null||older.length()==0)return;
        JSONArray existing=historyCache.get(chatId);
        JSONArray combined=new JSONArray();
        HashSet<String> seen=new HashSet<>();
        for(int i=0;i<older.length();i++){
            JSONObject message=Json.object(older.opt(i));String key=Json.str(message,"id",String.valueOf(i));
            if(seen.add(key))combined.put(message);
        }
        if(existing!=null)for(int i=0;i<existing.length();i++){
            JSONObject message=Json.object(existing.opt(i));String key=Json.str(message,"id",String.valueOf(i));
            if(seen.add(key))combined.put(message);
        }
        historyCache.put(chatId,combined);
        historyStamp.put(chatId,historyStamp(combined));
        historySavedAt.put(chatId,System.currentTimeMillis());
        rowsByChat.remove(chatId);
    }
    /**
     * Signature of a history that survives the server regenerating message ids on every read.
     * Count plus both ends' timestamps plus the last payload length is enough to notice edits,
     * appends and compaction without hashing a megabyte on the main thread.
     */
    private static String historyStamp(JSONArray history){
        int n=history.length();
        if(n==0)return "0";
        JSONObject first=history.optJSONObject(0),last=history.optJSONObject(n-1);
        Object content=last==null?null:last.opt("content");
        return n+":"+ChatStore.timestampRaw(first)+":"+ChatStore.timestampRaw(last)+":"+(content==null?0:content.toString().length());
    }
    private synchronized ChatStore store(){
        if(store==null)store=new ChatStore(context);
        return store;
    }
    /** Deleted on the server: drop the local copy too, or it would reappear offline. */
    public void clearLocalChat(String chatId){
        dropLocalCache(chatId);
        if(chatId!=null&&!chatId.isEmpty())io.execute(()->store().clearChat(chatId));
    }
    private void dropLocalCache(String chatId){
        if(chatId==null||chatId.isEmpty())return;
        historyCache.remove(chatId);historyStamp.remove(chatId);historySavedAt.remove(chatId);rowsByChat.remove(chatId);
    }
    /**
     * Drops the local message cache for one conversation (memory + disk) without touching the
     * server copy. Used when the local history conflicts with the remote transcript; the caller
     * can reopen the fresh remote history once the disk delete completes.
     */
    public void clearChatCache(String chatId,Runnable cleared){
        dropLocalCache(chatId);
        if(chatId==null||chatId.isEmpty()){if(cleared!=null)cleared.run();return;}
        clearingChats.add(chatId);
        io.execute(()->{
            try{store().clearChat(chatId);}catch(Exception ignored){}
            main.post(()->{clearingChats.remove(chatId);if(cleared!=null)cleared.run();});
        });
    }
    /** Cold open: paint the latest local page if the network has not answered yet. */
    private void loadFromStore(String chatId,int days,long req){
        long target=generation;
        io.execute(()->{
            store().prune(days);
            JSONArray cached=store().load(chatId,ChatStore.COLD_PAGE);
            if(cached==null)return;
            main.post(()->{
                if(target!=generation||req!=detailGen||detailLoaded==req||!chatId.equals(openChatId))return;
                if(transcript.hasHistory())return;
                historyCache.put(chatId,cached);
                historySavedAt.put(chatId,System.currentTimeMillis());
                coldPage=true;
                transcript.history(cached);
                localOnly=true;busy=false;statusError=false;status="已连接";emit();
            });
        });
    }
    /** Offline: replace the short cold page with everything the local store holds. */
    private void expandLocal(String chatId,long req){
        long target=generation;
        io.execute(()->{
            JSONArray all=store().load(chatId,Integer.MAX_VALUE/2);
            if(all==null)return;
            main.post(()->{
                if(target!=generation||req!=detailGen||chatId==null||!chatId.equals(openChatId))return;
                if(running||detailLoaded==req)return;
                transcript.history(all);
                historyCache.put(chatId,all);
                historyStamp.put(chatId,historyStamp(all));
                emit();
            });
        });
    }
    /** Kept from the screen: reusing these rows makes a re-entry instant. */
    public void rememberRows(java.util.List<Transcript.Row> rows){
        if(rows==null||rows.isEmpty()||chat==null||running||!transcript.terminal)return;
        String id=Json.str(chat,"id");
        if(id.isEmpty())return;
        String stamp=historyStamp.get(id);
        if(stamp!=null){
            int colon=stamp.indexOf(':');
            int count=colon>0?Integer.parseInt(stamp.substring(0,colon)):0;
            rowsByChat.put(id,new RowCache(stamp,count,rows));
        }
    }
    /** Drops both cache layers (settings: clear cache, or retention turned off). */
    public void clearHistoryCache(){
        historyCache.clear();historyStamp.clear();historySavedAt.clear();rowsByChat.clear();
        io.execute(()->store().clear());
    }
    private AppPrefs appPrefs(){
        return ((PawApplication)context.getApplicationContext()).appPrefs;
    }
    /**
     * Opens a chat from an id (notification tap, deep link) using the cached row when available.
     *
     * <p>A cold start from a notification has no chat list yet, and the detail endpoint returns
     * messages only, not the spec. Opening an id-only spec left {@code session_id} empty, so a
     * running chat could be read but never reconnected: every retry was rejected and the banner
     * looped forever. Resolve the persisted spec first, then open it.
     */
    public void openById(String id){
        if(id==null||id.isEmpty())return;
        for(int i=0;i<chats.length();i++){
            JSONObject item=chats.optJSONObject(i);
            if(item==null)continue;
            if(id.equals(Json.str(item,"id"))||id.equals(Json.str(item,"session_id"))){open(item);return;}
        }
        String path="/chats/resolve?chat_id="+ApiClient.enc(id)+"&current_agent_id="+ApiClient.enc(agent);
        task(a->Json.object(a.call("GET",path,null)),r->{
            JSONObject spec=Json.object(r.opt("chat"));
            if(Json.str(spec,"id").isEmpty())Json.put(spec,"id",id);
            open(spec);
        },e->{
            // Older servers lack /resolve: fall back to the id-only spec, which still reads history.
            JSONObject spec=new JSONObject();Json.put(spec,"id",id);open(spec);
        });
    }
    /**
     * Warms the in-memory history cache for the conversation the user is most likely to tap next.
     * Runs while the home list is idle, never touches {@link #chat}/{@link #transcript}, and only
     * writes caches. A normal open then paints from memory with {@code busy=false}, so the push
     * transition has no cold page, no detail install, and no "正在读取对话…" banner to hide.
     */
    public void prefetchRecent() {
        if(!loggedIn||chats.length()==0)return;
        String last=Json.str(Accounts.find(accounts,accountId),"lastChat","");
        JSONObject target=prefetchTarget(chats,last);
        if(target==null)return;
        String id=Json.str(target,"id");
        // The open chat already has its transcript in memory. While sitting on home, warm the
        // next idle conversation instead of spending the request on a no-op.
        if(id.equals(openChatId)){
            target=null;
            for(int i=0;i<chats.length();i++){
                JSONObject item=chats.optJSONObject(i);
                if(item==null)continue;
                String other=Json.str(item,"id");
                if(!other.isEmpty()&&!other.equals(openChatId)&&!"running".equals(Json.str(item,"status"))){target=item;break;}
            }
            if(target==null)return;
            id=Json.str(target,"id");
        }
        Long at=historySavedAt.get(id);
        boolean warm=at!=null&&System.currentTimeMillis()-at<60_000L
            &&historyCache.containsKey(id)&&rowsByChat.containsKey(id);
        if(warm)return;
        if(id.equals(prefetchingChat))return;
        prefetchChat(target);
    }

    /** Last-opened chat if idle, otherwise the first idle row; never warm a running session. */
    static JSONObject prefetchTarget(JSONArray chats,String last){
        JSONObject preferred=null,firstIdle=null;
        for(int i=0;i<chats.length();i++){
            JSONObject item=chats.optJSONObject(i);
            if(item==null)continue;
            String id=Json.str(item,"id");
            if(id.isEmpty())continue;
            boolean idle=!"running".equals(Json.str(item,"status"));
            if(idle&&firstIdle==null)firstIdle=item;
            if(!last.isEmpty()&&last.equals(id))preferred=item;
        }
        return preferred!=null&&!"running".equals(Json.str(preferred,"status"))?preferred:firstIdle;
    }

    private void prefetchChat(JSONObject spec) {
        final String chatId=Json.str(spec,"id");
        if(chatId.isEmpty())return;
        final String forAccount=accountId,forAgent=agent;
        final long at=System.currentTimeMillis();
        prefetchingChat=chatId;
        String path=ChatHistory.detailPath(chatId);
        task(a->{
            JSONObject json=Json.object(a.call("GET",path,null));
            JSONArray history=Json.array(json.opt("messages"));
            java.util.List<Transcript.Row> rows=null;
            try{rows=Transcript.buildRows(history);}catch(Exception ignored){}
            return new Prefetch(history,rows,at,historyStamp(history));
        },p->{
            if(chatId.equals(prefetchingChat))prefetchingChat="";
            // Account/agent switches and a real open both supersede a background warm-up.
            if(!forAccount.equals(accountId)||!forAgent.equals(agent)||chatId.equals(openChatId))return;
            Long newer=historySavedAt.get(chatId);
            if(newer!=null&&newer>p.at)return;
            String stamp=p.stamp;
            historyCache.put(chatId,p.history);
            historyStamp.put(chatId,stamp);
            historySavedAt.put(chatId,p.at);
            if(p.rows!=null)rowsByChat.put(chatId,new RowCache(stamp,p.history.length(),p.rows));
        },e->{if(chatId.equals(prefetchingChat))prefetchingChat="";});
    }

    public void refreshThinking() {
        String path=chat==null?"/chats/thinking-default":"/chats/"+ApiClient.enc(chat.optString("id"))+"/thinking";
        int revision=++thinkingRevision;thinkingLoading=true;thinking=new JSONObject();activeContextLimit=0;emit();
        task(a->Json.object(a.call("GET",path,null)),r->{if(revision!=thinkingRevision)return;thinkingLoading=false;sessionModels=true;thinking=r;refreshContextLimit();emit();},e->{
            if(revision!=thinkingRevision)return;
            if(e instanceof ApiClient.ApiException x && (x.status==404 || x.status==405)) {
                sessionModels=false;String activePath="/models/active?scope=effective&agent_id="+ApiClient.enc(agent);
                task(a->Json.object(a.call("GET",activePath,null)),r->{if(revision!=thinkingRevision)return;thinkingLoading=false;thinking=Json.copy(Json.object(r.opt("active_llm")));activeContextLimit=Math.max(0,r.optLong("effective_max_input_length",0));emit();},error->{if(revision!=thinkingRevision)return;thinkingLoading=false;failure(error);});
            } else {thinkingLoading=false;failure(e);}
        });
    }
    private void refreshContextLimit(){
        int revision=thinkingRevision;
        activeContextLimit=Math.max(0,thinking.optLong("effective_max_input_length",0));
        if(activeContextLimit>0)return;
        task(a->Json.object(a.call("GET","/models/active?scope=effective&agent_id="+ApiClient.enc(a.agent),null)),r->{
            if(revision!=thinkingRevision)return;
            JSONObject slot=Json.object(r.opt("active_llm"));
            if(Json.str(slot,"model").equals(Json.str(thinking,"model"))&&(Json.str(thinking,"provider_id").isEmpty()||Json.str(slot,"provider_id").equals(Json.str(thinking,"provider_id"))))activeContextLimit=Math.max(0,r.optLong("effective_max_input_length",0));emit();
        },e->{if(e instanceof ApiClient.ApiException a&&a.status==401)failure(e);});
    }
    public void chooseModel(JSONObject model) {
        if(running || busy || thinkingLoading){notice("请等待当前任务或模型加载结束后切换模型");return;}
        // This write supersedes any in-flight thinking read; its stale callback will bail on the
        // revision check, so clear the loading latch here instead of leaving it stuck true.
        thinkingLoading=false;
        int revision=++thinkingRevision;
        if(!sessionModels) {
            JSONObject body=Json.copy(model);Json.put(body,"scope","agent");Json.put(body,"agent_id",agent);busy=true;emit();
            task(a->a.call("PUT","/models/active",body),r->{busy=false;refreshThinking();},e->{busy=false;failure(e);});return;
        }
        if(chat==null) {ensureChat(()->chooseModel(model));return;}
        String path="/chats/"+ApiClient.enc(chat.optString("id"))+"/model";busy=true;emit();
        task(a->Json.object(a.call("PUT",path,model)),r->{busy=false;if(revision!=thinkingRevision){refreshThinking();return;}thinking=r;refreshContextLimit();emit();},e->{busy=false;refreshThinking();failure(e);});
    }
    public void chooseThinking(JSONObject value) {
        if(running || busy || thinkingLoading)return;
        if(!ThinkingOptions.accepts(sessionModels,thinking,value)){notice("当前模型不支持此思考选项，请重新选择");return;}
        if(chat==null){ensureChat(()->chooseThinking(value));return;}
        thinkingLoading=false;
        int revision=++thinkingRevision;busy=true;emit();
        String path="/chats/"+ApiClient.enc(chat.optString("id"))+"/thinking?model_key="+ApiClient.enc(thinking.optString("model_key"));
        task(a->Json.object(a.call("PUT",path,value)),r->{busy=false;if(revision!=thinkingRevision){refreshThinking();return;}thinking=r;emit();},e->{busy=false;refreshThinking();failure(e);});
    }
    private void ensureChat(Runnable next) {
        if(chat!=null){next.run();return;}busy=true;emit();String sid="console:android-"+UUID.randomUUID();
        task(a->Json.object(a.call("POST","/chats",ChatHistory.newConsoleChat(sid))),r->{
            prefs.edit().remove(settingKey("draft")).apply();chat=r;busy=false;remember("lastChat",r.optString("id"));setApprovalLevel(approvalLevel);saveDraft();next.run();
        },e->{busy=false;failure(e);});
    }
    public void send() {
        if(busy || uploads>0)return;
        if(draft.trim().isEmpty() && attachments.isEmpty())return;
        // A second tap before the first request registers would send the same draft twice.
        if(!sending.compareAndSet(false,true))return;
        if(running){
            try{steerExisting();}finally{sending.set(false);}
            return;
        }
        ensureChat(()->{try{sendExisting();}finally{sending.set(false);}});
        if(chat==null)sending.set(false);
    }
    private JSONObject identity() {return Json.obj("session_id",chat.optString("session_id"),"user_id",chat.optString("user_id","default"),"channel",chat.optString("channel","console"),"stream",true);}
    /** Direct context actions do not consume the composer's draft or attachments. */
    public void contextCommand(String command){
        if(!List.of("/compact","/new","/clear","/skills").contains(command))return;
        if(running||busy){notice("请等待当前任务结束");return;}
        if(chat==null){if(command.equals("/skills")){ensureChat(()->contextCommand(command));}else notice("先开始一段对话，再管理上下文");return;}
        String id=UUID.randomUUID().toString();pendingReceipt=id;JSONObject body=identity();JSONArray content=Json.arr(Json.obj("type","text","text",command));
        Json.put(body,"input",Json.arr(Json.obj("role","user","type","message","content",content,"metadata",Json.obj("qwenpaw_client_message_id",id))));
        Json.put(body,"request_context",Json.obj("approval_level",approvalLevel));
        transcript.beginTurn();transcript.addUser(id,content,Transcript.Delivery.PENDING);savePending(id,content);autoFollow=followPrefEnabled();expanded.clear();recovery.reset();compacting=command.equals("/compact");startStream(body,false);
    }
    /** Resends a message whose delivery failed, reusing its stored content and client receipt id. */
    public void retry(String messageId) {
        if(running||busy||!pendingReceipt.isEmpty()){notice("请等待当前任务结束");return;}
        if(chat==null){notice("先开始一段对话，再重试发送");return;}
        JSONArray content=transcript.userContent(messageId);
        if(content==null){notice("这条消息无法重试，请重新输入");return;}
        transcript.markDelivery(messageId,Transcript.Delivery.PENDING);
        pendingReceipt=messageId;JSONObject body=identity();
        Json.put(body,"input",Json.arr(Json.obj("role","user","type","message","content",content,"metadata",Json.obj("qwenpaw_client_message_id",messageId))));
        Json.put(body,"request_context",Json.obj("approval_level",approvalLevel));
        savePending(messageId,content);autoFollow=followPrefEnabled();expanded.clear();recovery.reset();emit();
        startStream(body,false);
    }
    private void sendExisting() {
        String text=draft;String slash=selectedLoop.optString("slash_command","");
        if(!loopActive && !slash.isEmpty() && !text.stripLeading().startsWith("/"))text="/"+slash+" "+text;
        JSONArray content=new JSONArray();if(!text.isEmpty())content.put(Json.obj("type","text","text",text));
        for(JSONObject attachment:attachments)content.put(Json.copy(attachment));
        String id=UUID.randomUUID().toString();pendingReceipt=id;JSONObject body=identity();
        Json.put(body,"input",Json.arr(Json.obj("role","user","type","message","content",content,"metadata",Json.obj("qwenpaw_client_message_id",id))));
        Json.put(body,"request_context",Json.obj("approval_level",approvalLevel));
        transcript.beginTurn();transcript.addUser(id,content,Transcript.Delivery.PENDING);savePending(id,content);draft="";saveDraft();attachments.clear();autoFollow=followPrefEnabled();expanded.clear();recovery.reset();
        startStream(body,false);refreshChats(false);
    }

    // ---------------------------------------------------------------- 追发（steer）

    /** Draft with the active Loop's slash prefix applied, same rule as a normal send. */
    private String outboundText() {
        String text=draft;String slash=selectedLoop.optString("slash_command","");
        if(!loopActive && !slash.isEmpty() && !text.stripLeading().startsWith("/"))text="/"+slash+" "+text;
        return text;
    }
    /** Composer draft + attachments as message content blocks. */
    private JSONArray outboundContent(String text) {
        JSONArray content=new JSONArray();
        if(!text.isEmpty())content.put(Json.obj("type","text","text",text));
        for(JSONObject attachment:attachments)content.put(Json.copy(attachment));
        return content;
    }
    /**
     * Sends while a turn is running: the message is injected into that turn (steer) so the agent
     * reads it on its next step. When the server cannot steer it degrades to the local queue (sent
     * after the turn settles) or, if the turn already ended, to a normal send.
     */
    private void steerExisting() {
        if(chat==null)return;
        String chatId=Json.str(chat,"id");
        if(chatId.isEmpty())return;
        String text=outboundText();
        JSONArray content=outboundContent(text);
        if(content.length()==0)return;
        String id=UUID.randomUUID().toString();
        transcript.addUser(id,content,Transcript.Delivery.SENT);
        transcript.setSteer(id,"submitting");
        draft="";saveDraft();attachments.clear();
        emit();
        requestSteer(chatId,id,content,text);
    }
    /** Retries a steer bubble that the server did not apply. */
    public void retrySteer(String messageId) {
        if(chat==null||messageId==null||messageId.isEmpty())return;
        if(!running){notice("任务已结束，可直接重新发送");return;}
        JSONArray content=transcript.userContent(messageId);
        String chatId=Json.str(chat,"id");
        if(content==null||chatId.isEmpty())return;
        transcript.setSteer(messageId,"submitting");
        emit();
        requestSteer(chatId,messageId,content,firstText(content));
    }
    private void requestSteer(String chatId,String id,JSONArray content,String text) {
        final long target=generation;
        io.execute(()->{
            awaitToken();
            ApiClient client=api();
            JSONObject state=null;String error="";int code=0;
            try{state=client.steerState(chatId,"");}
            catch(ApiClient.ApiException e){code=e.status;error=e.getMessage()==null?"":e.getMessage();}
            catch(Exception e){error=e.getMessage()==null?"":e.getMessage();}
            JSONObject ready=state;String failure=error;int http=code;
            main.post(()->{if(target!=generation)return;handleSteerScope(chatId,id,content,text,ready,failure,http);});
        });
    }
    /** GET /chats/{id}/steer 的回应是否允许追发：必须同时给出 turn_id 和 can_steer。 */
    static boolean canSteer(JSONObject state) {
        return state!=null&&state.optBoolean("can_steer",false)&&!Json.str(state,"turn_id").isEmpty();
    }
    private void handleSteerScope(String chatId,String id,JSONArray content,String text,JSONObject state,String error,int http) {
        if(state!=null){
            if(canSteer(state)){submitSteer(chatId,Json.str(state,"turn_id"),id,content);return;}
            // can_steer false: the turn ended or this backend cannot take mid-run corrections.
            degradeSteer(chatId,id,content,text);return;
        }
        // 404/405/501: server predates steering; any other 4xx means the turn already moved on.
        if(http>=400&&http<500){degradeSteer(chatId,id,content,text);return;}
        transcript.setSteer(id,"unknown",error);
        emit();
    }
    private void submitSteer(String chatId,String turnId,String id,JSONArray content) {
        final long target=generation;
        io.execute(()->{
            awaitToken();
            ApiClient client=api();
            JSONObject receipt=null;String error="";int code=0;
            try{receipt=client.steerSubmit(chatId,turnId,id,content);}
            catch(ApiClient.ApiException e){code=e.status;error=e.getMessage()==null?"":e.getMessage();}
            catch(Exception e){error=e.getMessage()==null?"":e.getMessage();}
            JSONObject ready=receipt;String failure=error;int http=code;
            main.post(()->{if(target!=generation)return;applySteerReceipt(chatId,turnId,id,content,ready,failure,http);});
        });
    }
    private void applySteerReceipt(String chatId,String turnId,String id,JSONArray content,JSONObject receipt,String error,int http) {
        if(receipt==null){
            if(http>=400&&http<500){degradeSteer(chatId,id,content,firstText(content));return;}
            transcript.setSteer(id,"unknown",error);
            emit();
            return;
        }
        String status=Json.str(receipt,"status","accepted");
        if("applied".equals(status)){
            JSONObject message=receipt.optJSONObject("message");
            if(message!=null)transcript.updateMessage(id,message);
            transcript.setSteer(id,"");steering.remove(id);
        }else if("failed".equals(status)||"sync_failed".equals(status)){
            transcript.setSteer(id,"failed",Json.str(receipt,"reason"));steering.remove(id);
        }else{
            // accepted / submitting: wait for the injection point, then poll the receipt.
            transcript.setSteer(id,"accepted".equals(status)?"accepted":"unknown",Json.str(receipt,"reason"));
            steering.put(id,turnId);steerChat=chatId;
            scheduleSteerPoll();
        }
        emit();
    }
    /** 追发不可用：回合已结束就直接当新消息发；仍在运行就进本地队列，settle 后自动发。 */
    private void degradeSteer(String chatId,String id,JSONArray content,String text) {
        transcript.removeMessage(id);steering.remove(id);
        boolean sameChat=chat!=null&&chatId.equals(Json.str(chat,"id"));
        if(!running&&sameChat){sendNormalContent(content);notice("任务已结束，已作为新消息发送");return;}
        queue.add(new Queued(id,content,text==null||text.isEmpty()?"[附件]":text));
        notice("当前任务不支持追发，已加入队列，结束后自动发送");
        emit();
    }
    private void scheduleSteerPoll() {
        if(steerPoll==null)steerPoll=this::pollSteer;
        main.removeCallbacks(steerPoll);
        main.postDelayed(steerPoll,1500);
    }
    private void pollSteer() {
        if(steering.isEmpty()||chat==null||!running)return;
        String chatId=Json.str(chat,"id");
        if(!chatId.equals(steerChat)){steering.clear();return;}
        String turnId=steering.values().iterator().next();
        final long target=generation;
        io.execute(()->{
            awaitToken();
            JSONObject state=null;
            try{state=api().steerState(chatId,turnId);}catch(Exception ignored){}
            JSONObject ready=state;
            main.post(()->{if(target!=generation||ready==null)return;applySteerState(ready);});
        });
    }
    private void applySteerState(JSONObject state) {
        JSONArray receipts=Json.array(state.opt("receipts"));
        boolean pending=false;
        for(int i=0;i<receipts.length();i++){
            JSONObject receipt=Json.object(receipts.opt(i));
            String id=Json.str(receipt,"client_message_id");
            if(id.isEmpty()||!steering.containsKey(id))continue;
            String status=Json.str(receipt,"status");
            if("applied".equals(status)){
                JSONObject message=receipt.optJSONObject("message");
                if(message!=null)transcript.updateMessage(id,message);
                transcript.setSteer(id,"");steering.remove(id);
            }else if("failed".equals(status)||"sync_failed".equals(status)){
                transcript.setSteer(id,"failed",Json.str(receipt,"reason"));steering.remove(id);
            }else{
                transcript.setSteer(id,"accepted".equals(status)?"accepted":"unknown",Json.str(receipt,"reason"));
                pending=true;
            }
        }
        emit();
        if(pending&&running)scheduleSteerPoll();
    }
    /** Sends already-assembled content as the next user turn (queue flush / steer fallback). */
    private void sendNormalContent(JSONArray content) {
        if(chat==null||running||busy||content==null||content.length()==0)return;
        String id=UUID.randomUUID().toString();pendingReceipt=id;JSONObject body=identity();
        Json.put(body,"input",Json.arr(Json.obj("role","user","type","message","content",content,"metadata",Json.obj("qwenpaw_client_message_id",id))));
        Json.put(body,"request_context",Json.obj("approval_level",approvalLevel));
        transcript.beginTurn();transcript.addUser(id,content,Transcript.Delivery.PENDING);savePending(id,content);
        autoFollow=followPrefEnabled();expanded.clear();recovery.reset();
        startStream(body,false);refreshChats(false);
    }
    private void endSteer() {
        steering.clear();
        transcript.settleSteer();
    }
    /** 回合结束后发送队列首条；其余等下一个回合结束再发。 */
    private void flushQueue() {
        if(running||busy||queue.isEmpty()||chat==null)return;
        Queued item=queue.remove(0);
        sendNormalContent(item.content);
    }
    public void removeQueued(String id) {
        for(int i=0;i<queue.size();i++){if(queue.get(i).id.equals(id)){queue.remove(i);emit();return;}}
    }
    public void editQueued(String id,String text) {
        for(Queued item:queue){
            if(!item.id.equals(id))continue;
            String trimmed=text==null?"":text.trim();
            item.text=trimmed.isEmpty()?"[附件]":trimmed;
            item.content=replaceText(item.content,trimmed);
            emit();return;
        }
    }
    static JSONArray replaceText(JSONArray content,String text) {
        String clean=text==null?"":text.trim();
        JSONArray fresh=new JSONArray();
        if(!clean.isEmpty())fresh.put(Json.obj("type","text","text",clean));
        for(int i=0;i<content.length();i++){JSONObject block=Json.object(content.opt(i));if(!"text".equals(Json.str(block,"type")))fresh.put(block);}
        return fresh;
    }
    static String firstText(JSONArray content) {
        for(int i=0;i<content.length();i++){JSONObject block=Json.object(content.opt(i));if("text".equals(Json.str(block,"type")))return Json.str(block,"text");}
        return "";
    }
    private void startStream(JSONObject body,boolean reconnecting) {
        // The token is decrypted on IO during cold start. Sending in that tiny window used to
        // create an ApiClient with an empty token; wait for the ready flag instead.
        if(!tokenReady){main.postDelayed(()->startStream(body,reconnecting),80);return;}
        cancelRecovery();settleRevision++;overflowWaiting=false;
        if(!reconnecting || !turn.active())turn.begin();
        long turnId=turn.id();
        long target=generation;ApiClient client=api();Call call=client.stream(body,reconnecting);stream=call;running=true;streamHardReject=false;if(!reconnecting)streamReachedServer=false;statusError=false;status=reconnecting?"正在恢复连接…":compacting?"正在压缩上下文…":"正在回复…";
        if(reconnecting){reconnectVisibleAt=SystemClock.elapsedRealtime()+5000;main.postDelayed(this::emit,5150);}else reconnectVisibleAt=0;
        emit();
        recovery.streamStarted(reconnecting,SystemClock.elapsedRealtime());startWatchdog(turnId,call);
        final boolean[] received={false};
        io.execute(()->{
            Exception error=null;
            // OkHttp delivers every SSE token on its own thread. Posting each one individually
            // flooded the main looper; keep a worker-side queue and drain at most once per frame.
            final java.util.ArrayDeque<JSONObject> queue=new java.util.ArrayDeque<>();
            final boolean[] scheduled={false};
            final Runnable[] drain={null};
            drain[0]=()->{
                if(target!=generation || !turn.current(turnId) || stream!=call)return;
                ArrayList<JSONObject> batch;
                synchronized(queue){batch=new ArrayList<>(queue);queue.clear();scheduled[0]=false;}
                for(JSONObject event:batch){
                    // Any accepted stream event proves the server took the message, so the bubble can stop saying "发送中".
                    received[0]=true;streamReachedServer=true;
                    if(!pendingReceipt.isEmpty())transcript.markDelivery(pendingReceipt,Transcript.Delivery.SENT);
                    recovery.event(Json.str(event,"type"),SystemClock.elapsedRealtime());transcript.accept(event);
                    if(!turn.stopRequested())status=compacting?"正在压缩上下文…":"正在回复…";
                }
                if(!batch.isEmpty())throttledEmit();
                synchronized(queue){
                    if(!queue.isEmpty()&&!scheduled[0]){scheduled[0]=true;main.postDelayed(drain[0],16);}
                }
            };
            try{
                client.consume(call,data->{
                    Object parsed=Json.parse(data);if(!(parsed instanceof JSONObject event))throw new IOException("无法解析服务器流事件");
                    synchronized(queue){
                        queue.add(event);
                        if(!scheduled[0]){scheduled[0]=true;main.postDelayed(drain[0],16);}
                    }
                });
            }catch(Exception e){error=e;}
            Exception endError=error;
            main.post(()->{
                if(target!=generation || !turn.current(turnId) || stream!=call)return;
                // The end callback can beat the delayed drain; process the tail before settling so
                // the final token is never dropped.
                if(!queue.isEmpty()){
                    ArrayList<JSONObject> batch;
                    synchronized(queue){batch=new ArrayList<>(queue);queue.clear();scheduled[0]=false;}
                    for(JSONObject event:batch){
                        received[0]=true;streamReachedServer=true;
                        if(!pendingReceipt.isEmpty())transcript.markDelivery(pendingReceipt,Transcript.Delivery.SENT);
                        recovery.event(Json.str(event,"type"),SystemClock.elapsedRealtime());transcript.accept(event);
                    }
                    throttledEmit();
                }
                stream=null;stopWatchdog();
                if(endError instanceof ApiClient.ApiException a && (a.status==401 || a.status==403)){transcript.markDelivery(pendingReceipt,Transcript.Delivery.FAILED);running=false;failure(endError);return;}
                if(endError instanceof ApiClient.ApiException a && a.status>=400 && a.status<500 && a.status!=408 && a.status!=429)streamHardReject=true;
                // No event at all means the request never reached the model, so the message is not delivered.
                if(!reconnecting && !received[0])transcript.markDelivery(pendingReceipt,Transcript.Delivery.FAILED);
                settle(turnId,endError);
            });
        });
    }
    /** Lightweight run status; servers without /status fall back to the chat detail's status field. */
    private static String remoteStatus(ApiClient a,String chatId,boolean quick) throws IOException {
        try{return Json.str(Json.object(quick?a.optionalStatus(ChatHistory.statusPath(chatId)):a.call("GET",ChatHistory.statusPath(chatId),null)),"status");}
        catch(ApiClient.ApiException e){if(e.status!=404 && e.status!=405)throw e;}
        return Json.str(Json.object(quick?a.optionalStatus(ChatHistory.detailPath(chatId)):a.call("GET",ChatHistory.detailPath(chatId),null)),"status");
    }
    /**
     * The stream has no read timeout. While it is silent, verify the run periodically: an idle run means the
     * socket stalled after completion; repeated status failures mean the network is gone. Either way the
     * stream is cancelled and the normal settle/reconnect path takes over.
     */
    private void startWatchdog(long turnId,Call call) {
        stopWatchdog();long target=generation;
        watchdogTask=new Runnable(){public void run(){
            if(target!=generation || !turn.current(turnId) || stream!=call || chat==null){if(watchdogTask==this)watchdogTask=null;return;}
            if(recovery.idleCheckDue(SystemClock.elapsedRealtime())){
                String chatId=chat.optString("id");
                task(a->remoteStatus(a,chatId,true),s->{
                    if(stream!=call)return;recovery.statusOk();
                    if(s.equals("idle"))call.cancel();
                },e->{
                    if(stream!=call)return;
                    if(e instanceof ApiClient.ApiException x && x.status==401){failure(e);return;}
                    if(recovery.statusFailed())call.cancel();
                });
            }
            main.postDelayed(this,StreamRecovery.CHECK_INTERVAL_MS);
        }};
        main.postDelayed(watchdogTask,StreamRecovery.CHECK_INTERVAL_MS);
    }
    private void stopWatchdog() {if(watchdogTask!=null)main.removeCallbacks(watchdogTask);watchdogTask=null;}
    private void settle(long turnId,Exception error) {
        if(chat==null || !turn.current(turnId) || turn.stopPending())return;
        String chatId=chat.optString("id");
        long revision=++settleRevision;boolean stopping=turn.stopRequested();
        task(a->remoteStatus(a,chatId,stopping),remoteStatus->{
            if(!turn.current(turnId) || revision!=settleRevision)return;
            if(turn.stopRequested()) {
                if(turn.canFinishStop(turnId,remoteStatus,stream!=null && !transcript.cancelled,SystemClock.elapsedRealtime()>=stopDrainUntil))finishStopped(turnId);
                else scheduleStopCheck(turnId);
                return;
            }
            if(!remoteStatus.equals("idle")) {
                if(transcript.consumeResyncRequired())waitReplayOverflow(turnId,chatId);
                else scheduleReconnect(turnId);
                return;
            }
            if(transcript.cancelled){finishStopped(turnId);return;}
            // Only an idle run needs the full history; running checks stay on the lightweight endpoint.
            task(a->Json.object(a.call("GET",ChatHistory.detailPath(chatId),null)),r->{
                if(!turn.current(turnId) || revision!=settleRevision)return;
                settleIdle(turnId,error,r);
            },e->settleFailed(turnId,revision,e));
        },e->settleFailed(turnId,revision,e));
    }
    private void settleFailed(long turnId,long revision,Exception e) {
        if(!turn.current(turnId) || revision!=settleRevision)return;
        if(e instanceof ApiClient.ApiException a && a.status==401){running=false;failure(e);}
        else if(turn.stopRequested())scheduleStopCheck(turnId);else scheduleReconnect(turnId);
    }
    private void settleIdle(long turnId,Exception error,JSONObject r) {
            JSONObject meta=Json.object(r.opt("history"));
            historyNextBefore=Json.str(meta,"next_before");
            historyHasMore=meta.optBoolean("has_more",false)&&!historyNextBefore.isEmpty();
            JSONArray history=Json.array(r.opt("messages"));
            boolean receiptFound=pendingReceipt.isEmpty() || ChatHistory.hasReceipt(history,pendingReceipt);
            if(error!=null&&!receiptFound)transcript.markDelivery(pendingReceipt,Transcript.Delivery.FAILED);
            else if(receiptFound && !pendingReceipt.isEmpty())transcript.markDelivery(pendingReceipt,Transcript.Delivery.SENT);
            clearPending();
            if(error!=null&&!receiptFound){turn.finish(turnId);cancelRecovery();running=false;transcript.finish(false);statusError=true;status="发送状态未确认；已保留本地消息。请重连核对，避免重复发送";emit();return;}
            String streamError=transcript.error;
            // Preserve optimistic content if persistence has not caught up; never auto-resubmit a prompt.
            // System-command replies may never be persisted by older servers. A history
            // lacking this request's receipt must not erase its streamed result or prompt.
            applyForkCapabilities(r,true);
            if(history.length()>0 && receiptFound) {
                UsageSnapshot liveUsage=transcript.metrics;boolean live=transcript.liveMetrics;
                transcript.merge(history);
                // Prefer the server history when it reports the session cache rate: a live snapshot from
                // the stream only knows this turn's counters, and restoring it over the fresh history is
                // exactly what left the badge on "—" after every turn finished.
                UsageSnapshot fresh=transcript.metrics;
                if(liveUsage!=null&&(live||fresh==null)){
                    boolean keepFresh=fresh!=null&&fresh.hasUsage()&&(fresh.hasCache()||!liveUsage.hasUsage());
                    if(!keepFresh)transcript.metrics=liveUsage;
                    transcript.usage=transcript.metrics==null?"":transcript.metrics.usage.toString();
                }
            }
            turn.finish(turnId);cancelRecovery();pendingReceipt="";compacting=false;transcript.error=streamError;transcript.finish(false);running=false;endSteer();statusError=!streamError.isEmpty();status=!streamError.isEmpty()?"生成失败，请查看错误信息":error==null?"已完成":"连接中断，已读取服务器历史；请核对发送结果";
            if(error!=null)notice(status);emit();refreshLoop();refreshChats(false);pollApprovals();flushQueue();
    }
    private void cancelRecovery() {
        if(reconnectTask!=null)main.removeCallbacks(reconnectTask);reconnectTask=null;
        if(stopCheckTask!=null)main.removeCallbacks(stopCheckTask);stopCheckTask=null;
        if(overflowTask!=null)main.removeCallbacks(overflowTask);overflowTask=null;
    }
    /**
     * The server's bounded live replay overflowed, so reconnecting can never recover this turn.
     * Wait for the run to end and then load the complete persisted history; retrying the stream
     * only produced the silent reconnect loop that left the chat stuck on loading dots.
     */
    private void waitReplayOverflow(long turnId,String chatId) {
        if(!turn.canReconnect(turnId))return;
        overflowWaiting=true;statusError=false;
        status="实时过程过长，服务器已停止回放；本轮结束后将自动加载完整内容";emit();
        scheduleOverflowCheck(turnId,chatId);
    }
    private void scheduleOverflowCheck(long turnId,String chatId) {
        if(overflowTask!=null)main.removeCallbacks(overflowTask);
        long target=generation;
        overflowTask=()->{
            overflowTask=null;
            if(target!=generation || !turn.current(turnId) || chat==null || !chatId.equals(chat.optString("id")))return;
            task(a->remoteStatus(a,chatId,true),s->{
                if(target!=generation || !turn.current(turnId) || chat==null || !chatId.equals(chat.optString("id")))return;
                if(s.equals("idle")){long revision=++settleRevision;loadOverflowHistory(turnId,chatId,revision);}
                else scheduleOverflowCheck(turnId,chatId);
            },e->{
                if(target!=generation || !turn.current(turnId))return;
                if(e instanceof ApiClient.ApiException x && (x.status==401 || x.status==403)){failure(e);return;}
                scheduleOverflowCheck(turnId,chatId);
            });
        };
        main.postDelayed(overflowTask,3000);
    }
    private void loadOverflowHistory(long turnId,String chatId,long revision) {
        long target=generation;
        task(a->Json.object(a.call("GET",ChatHistory.detailPath(chatId),null)),r->{
            if(target!=generation || !turn.current(turnId) || revision!=settleRevision)return;
            overflowWaiting=false;settleIdle(turnId,null,r);
        },e->{
            if(target!=generation || !turn.current(turnId) || revision!=settleRevision)return;
            if(e instanceof ApiClient.ApiException x && (x.status==401 || x.status==403)){failure(e);return;}
            scheduleOverflowCheck(turnId,chatId);
        });
    }
    private void scheduleReconnect(long turnId) {
        if(!turn.canReconnect(turnId))return;
        // The stream never delivered a single event: the prompt never reached the model, so
        // surface a real failure instead of an endless "发送中" spinner.
        if(!streamReachedServer && recovery.slow()){
            String failedReceipt=pendingReceipt;
            transcript.markDelivery(failedReceipt,Transcript.Delivery.FAILED);
            turn.finish(turnId);cancelRecovery();pendingReceipt="";clearPending();
            running=false;statusError=true;status="发送失败，请检查网络后重试";transcript.finish(false);emit();
            return;
        }
        if(streamHardReject){
            turn.finish(turnId);cancelRecovery();pendingReceipt="";clearPending();
            running=false;statusError=true;status="无法恢复连接：会话信息不完整或被服务器拒绝";transcript.finish(false);emit();
            return;
        }
        // After the fast attempts, keep retrying slowly: long runs outlive short network outages.
        boolean slow=recovery.slow();long delay=recovery.nextDelay();long target=generation;
        statusError=false;status=slow?"连接中断，每 30 秒自动重试；也可点击停止或手动重连":"网络中断，正在重连…";emit();
        if(reconnectTask!=null)main.removeCallbacks(reconnectTask);
        reconnectTask=()->{reconnectTask=null;if(target==generation && turn.canReconnect(turnId))reconnect();};main.postDelayed(reconnectTask,delay);
    }
    public void reconnect() {
        if(chat==null)return;
        if(turn.stopRequested()){if(!turn.stopPending()){stopChecks=0;settle(turn.id(),null);}return;}
        if(stream!=null)return;JSONObject body=identity();Json.put(body,"reconnect",true);Json.put(body,"input",new JSONArray());startStream(body,true);
    }
    public boolean stopping() {return turn.stopping();}
    public void stop() {
        if(chat==null || !running || !turn.requestStop())return;
        long turnId=turn.id();String chatId=chat.optString("id");cancelRecovery();settleRevision++;stopChecks=0;
        statusError=false;status="正在停止…";emit();
        task(a->a.stopChat(chatId),r->{
            if(!turn.current(turnId))return;
            turn.acceptStop(turnId,r.optBoolean("stopped"));stopDrainUntil=SystemClock.elapsedRealtime()+5000;
            // Keep the original SSE alive to consume its final tool outputs/terminal event.
            if(stream==null)settle(turnId,null);else scheduleStopCheck(turnId);
        },e->{
            if(!turn.current(turnId))return;turn.failStop(turnId);
            if(e instanceof ApiClient.ApiException a && a.status==401){failure(e);return;}
            statusError=true;status="停止未确认，可再次点击停止；正在核对服务端状态";notice(status);emit();
            settle(turnId,null);
        });
    }
    private void scheduleStopCheck(long turnId) {
        if(!turn.current(turnId) || !turn.stopRequested() || turn.stopPending())return;
        if(stopCheckTask!=null)main.removeCallbacks(stopCheckTask);
        if(++stopChecks>10){turn.failStop(turnId);statusError=true;status="停止未确认，可再次点击停止或手动重连核对";emit();return;}
        long target=generation;
        stopCheckTask=()->{stopCheckTask=null;if(target==generation && turn.current(turnId))settle(turnId,null);};
        main.postDelayed(stopCheckTask,1000);
    }
    private void finishStopped(long turnId) {
        if(!turn.current(turnId) || turn.stopPending())return;
        boolean confirmed=turn.serverStopped() || transcript.cancelled;
        turn.finish(turnId);cancelRecovery();settleRevision++;
        // Only detach a stalled subscription after idle was confirmed and the drain grace elapsed.
        Call old=stream;stream=null;if(old!=null)old.cancel();
        overflowWaiting=false;transcript.finish(true);running=false;pendingReceipt="";clearPending();compacting=false;endSteer();
        statusError=false;status=confirmed?"已停止":"任务已结束";emit();refreshLoop();refreshChats(false);pollApprovals();flushQueue();
        // The SSE may have ended (or never replayed) before the final tool outputs; reload the
        // persisted turn so the work done before Stop is visible instead of just the user bubbles.
        resyncHistoryAfterStop(Json.str(chat,"id"));
    }
    private void resyncHistoryAfterStop(String chatId) {
        if(chatId==null || chatId.isEmpty())return;
        long target=generation;
        task(a->Json.object(a.call("GET",ChatHistory.detailPath(chatId),null)),r->{
            if(target!=generation || chat==null || !chatId.equals(chat.optString("id")) || running)return;
            JSONArray history=Json.array(r.opt("messages"));if(history.length()==0)return;
            JSONObject meta=Json.object(r.opt("history"));
            historyNextBefore=Json.str(meta,"next_before");
            historyHasMore=meta.optBoolean("has_more",false)&&!historyNextBefore.isEmpty();
            historyCache.put(chatId,history);historyStamp.put(chatId,historyStamp(history));historySavedAt.put(chatId,System.currentTimeMillis());
            applyForkCapabilities(r,true);
            transcript.merge(history);emit();
        },e->{});
    }
    public void refreshLoop() {
        if(chat==null)return;String path="/loops/status?chat_id="+ApiClient.enc(chat.optString("id"));
        task(a->Json.object(a.call("GET",path,null)),r->{
            boolean wasActive=loopActive;
            loopActive=!r.optString("state","idle").equals("idle");
            // While a loop actually runs, the server's mode wins. Once it finishes, fall back to the default.
            // An idle poll must NOT wipe the mode the user just picked, or the chip snaps back to "Loop".
            if(loopActive)selectedLoop=Json.object(r.opt("mode"));
            else if(wasActive)selectedLoop=new JSONObject();
            emit();},e->{});
    }
    // While a turn is live approvals matter; a foreground but idle chat only needs a slow list
    // refresh, and a backgrounded app should not keep a 3s timer running at all.
    private final Runnable poll=new Runnable(){public void run(){
        boolean active=running||chatListedRunning();
        if(foreground && loggedIn){
            if(active)pollApprovals();
            if(active?pollTick++%5==0:pollTick++%2==0)refreshChats(false,true,null,null);
            heartbeatPresence();
        }
        if(foreground)main.postDelayed(this,active?3000:30000);
    }};
    /**
     * The question-modal plugin decides 「PC 端打开 vs 后台运行」 from a 120s presence window;
     * while the app is in front it beats every ~45s so reminders pick the front-end channel.
     */
    private void heartbeatPresence() {
        if(!questionModalInstalled||chat==null)return;
        long now=SystemClock.elapsedRealtime();
        if(now-lastPresenceHeartbeat<45000)return;
        lastPresenceHeartbeat=now;
        final String sessionId=Json.str(chat,"session_id");
        if(sessionId.isEmpty())return;
        final ApiClient client=api();
        io.execute(()->{try{new QuestionModalClient(client).heartbeat(sessionId);}catch(Exception ignored){}});
    }
    private boolean chatListedRunning() {
        if(chat==null)return false;String id=chat.optString("id");
        for(int i=0;i<chats.length();i++){JSONObject item=chats.optJSONObject(i);if(item!=null && id.equals(Json.str(item,"id")))return "running".equals(Json.str(item,"status"));}
        return false;
    }
    public void pollApprovals() {
        if(chat==null || approvalBusy || !loggedIn)return;approvalBusy=true;
        String session=chat.optString("session_id"),owner=agent;
        task(a->Json.object(a.call("GET","/approval/list?session_id="+ApiClient.enc(session),null)),r->{
            approvalBusy=false;JSONArray filtered=new JSONArray(),all=Json.array(r.opt("pending_approvals"));
            for(int i=0;i<all.length();i++){JSONObject item=all.optJSONObject(i);if(item!=null && approvalOwner(item).equals(owner) && Json.str(item,"root_session_id").equals(session))filtered.put(item);}
            if(!filtered.toString().equals(approvals.toString())){approvals=filtered;emit();}
        },e->{approvalBusy=false;if(e instanceof ApiClient.ApiException a && a.status==401)failure(e);});
    }
    static String approvalOwner(JSONObject approval) {return Json.str(approval,"owner_agent_id",Json.str(approval,"agent_id"));}
    public void decide(JSONObject approval,boolean allow,String reason,String scope) {
        if(chat==null || !Json.str(approval,"root_session_id").equals(chat.optString("session_id")))return;
        String owner=approvalOwner(approval);if(!owner.equals(agent))return;
        JSONObject payload=Json.obj("request_id",Json.str(approval,"request_id"),"session_id",Json.str(approval,"root_session_id"),"reason",reason);
        if(allow)Json.put(payload,"scope",scope);
        task(a->Json.object(a.call("POST","/approval/"+(allow?"approve":"deny"),payload)),r->{notice(r.optString("message",allow?"已批准":"已拒绝"));pollApprovals();});
    }
    public void upload(File file,String name,String mime) {
        uploads++;emit();long target=generation;ApiClient client=api();
        io.execute(()->{JSONObject result=null;Exception failure=null;try{result=client.upload("/console/upload",file,name,mime);}catch(Exception e){failure=e;}finally{file.delete();}
            JSONObject value=result;Exception error=failure;main.post(()->{if(target!=generation)return;uploads=Math.max(0,uploads-1);
                if(error!=null){failure(error);return;}
                String type=mime!=null && mime.startsWith("image/")?"image":"file";JSONObject item=Json.obj("type",type,"file_name",value.optString("file_name",name));Json.put(item,type.equals("image")?"image_url":"file_url",value.optString("url"));attachments.add(item);emit();});
        });
    }
    public List<String> slashCommands() {
        ArrayList<String> result=new ArrayList<>();for(CommandCatalog.Entry item:CommandCatalog.build(loops,skills))result.add(item.command());return result;
    }

    /** Whether the user allows automatic scrolling to the newest message. */
    private boolean followPrefEnabled(){return appPrefs==null||appPrefs.autoFollow();}

    public void pauseFollow() {
        // A finished turn always folds into one chip (desktop behaviour), so there is no per-segment
        // state to pin here anymore; details live in a bottom sheet.
        autoFollow=false;
    }
}
