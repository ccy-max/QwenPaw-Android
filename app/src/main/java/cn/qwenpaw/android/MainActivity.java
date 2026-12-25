package cn.qwenpaw.android;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import android.text.*;
import android.text.method.PasswordTransformationMethod;
import android.view.*;
import android.widget.*;
import androidx.recyclerview.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.FileProvider;
import androidx.core.view.GravityCompat;
import android.text.style.ForegroundColorSpan;
import androidx.drawerlayout.widget.DrawerLayout;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import org.json.*;
import java.io.*;
import java.util.*;
import java.util.function.Consumer;
import java.util.concurrent.Executors;

public final class MainActivity extends AppCompatActivity implements ChatController.Listener {
    // Mirrors of Ui tokens kept for readability at call sites. NOT final: a theme/accent switch
    // refreshes them through syncTokens(), otherwise javac would inline the light values forever.
    public static int INK=Ui.INK,MUTED=Ui.MUTED,ACCENT=Ui.ACCENT,BG=Ui.BG;
    static void syncTokens(){INK=Ui.INK;MUTED=Ui.MUTED;ACCENT=Ui.ACCENT;BG=Ui.BG;}
    Ui design;
    private static final int PICK=10,SAVE=11,PICK_SURVEY=12;
    private java.util.function.Consumer<android.net.Uri> surveyAttachmentPicker;
    private ChatController c;
    private AppUpdater updater;
    private LinearLayout root,approvalBox,attachmentBox,queueBox;
    private String queueSignature="";
    private RecyclerView list;
    /** Mirrors the floating button's visibility so scroll callbacks only pay for real changes. */
    private boolean followShown;
    /** Pull-to-refresh host on the home screen; null outside it. */
    private PullToRefreshLayout homeRefresh;
    private MessageAdapter adapter;
    private boolean loadingEarlier;
    /** Scope that owns the in-flight earlier-page load; a chat switch releases the latch. */
    private long pagingScope=-1;
    private int lastRowsKey;
    private TextView status,title,accountLine;
    private LinearLayout titleBox;
    /** Direction of the next screen change: +1 forward (home→chat), -1 back, 0 none. Consumed by setRoot. */
    private int nextTransition;
    // Bumped on every screen swap. ViewPropertyAnimator.cancel() still fires the previous
    // runnable passed to withEndAction(), so a transition that was superseded must not touch
    // contentHost any more — otherwise it removes the page the newer transition just installed.
    private int transitionSeq;
    // A cold chat used to insert its history while the 420 ms push was running: the adapter
    // relaid the list out and the "正在读取对话…" strip collapsed, so the animation visibly
    // hitched. The page's first painted state (warm cache or welcome) is allowed through; later
    // detail updates are held until the transition settles.
    private boolean transitionRunning,deferFirstChatPaint,chatFirstPaintDone,pendingChatPaint;
    private boolean prefetchScheduled;

    // Prompt optimizer (server plugin) state
    private MaterialButton optimizeButton;
    private okhttp3.Call promptOptimizeCall;
    private boolean promptOptimizeBusy;
    private int promptOptimizeSeq;
    private final Handler promptOptimizeHandler=new Handler(Looper.getMainLooper());
    private Runnable promptOptimizeTicker;
    private BottomSheetDialog promptOptimizeSheet;
    private TextView promptOptimizeElapsed;
    private long promptOptimizeStartedAt;
    private JSONObject promptOptimizeParams;
    private String promptOptimizeTemplate="",promptOptimizeOriginal="",promptOptimizeLastResult="",promptOptimizeModel="";
    private int promptOptimizeIterations;
    private long promptOptimizeScope;
    private JSONObject promptOptimizeDebug=new JSONObject();
    /** Account the sign-in form edits; empty adds a new one. connectFrom detects a sign-in completed while the form is shown. */
    private String loginTarget="";
    private int connectFrom;
    private View empty;
    private LinearLayout chatLoading;
    private View welcomeView;
    private boolean welcomeBuilt;
    private EditText input;
    private Button send,follow;
    private View followHolder;
    private LinearLayout earlierLoading,earlierMore;
    private View topFade;
    private MaterialButton modelButton,loopButton,levelButton;
    private ImageView usageBadge;
    /** Floating "/" autocomplete: a popup above the input, so the composer never reflows. */
    private android.widget.PopupWindow slashPopup;
    private ScrollView slashScroll;
    private LinearLayout slashList;
    private boolean slashCatalogRequested;
    private Runnable panelRefresh;
    private BottomSheetDialog activePanel;
    /** Nested process-sheet back action; non-null only on a detail opened from 查看全部步骤. */
    private Runnable processPanelBack;
    /** While a thinking detail sheet is open, keep its paragraph following the stream. */
    private String liveProcessId;
    private TextView liveProcessView;
    private String liveProcessSource="";
    private ScrollView liveProcessScroll;
    /** The sheet's own follow state; chat auto-follow must not decide whether reasoning scrolls. */
    private boolean liveProcessFollow=true;
    /** Set on a delta; the next pre-draw (after layout) consumes it and scrolls to the new bottom. */
    private boolean liveProcessPendingScroll;
    /** Tool-produced images, keyed by preview URL, so scrolling never re-downloads them. */
    private final java.util.LinkedHashMap<String,Bitmap> imageCache=new java.util.LinkedHashMap<>(16,0.75f,true);
    /** Byte budget, not a picture count: one 1600px photo can be ~10 MB. */
    private static final long IMAGE_CACHE_BUDGET=36L*1024*1024;
    private long imageCacheBytes;
    /** Shared pool + one in-flight decode per URL; a thread per image used to stampede on scroll. */
    private final java.util.concurrent.ExecutorService imagePool=java.util.concurrent.Executors.newFixedThreadPool(3);
    private final Map<String,List<Consumer<Bitmap>>> imageWaiters=new HashMap<>();
    private android.widget.PopupWindow activePopup;
    private long panelScope;
    private String screen="",approvalSignature="",attachmentSignature="";
    /** Orientation the chat layout was built for, so config changes only rebuild on real rotation. */
    private int builtOrientation=0;
    private DrawerLayout drawer;
    private FrameLayout contentHost;
    private String drawerSignature="";
    private LinearLayout drawerPanel;
    private boolean syncing=false;
    private String downloadUrl="",downloadName="";
    private long pickerScope=-1,downloadScope=-1;
    private LinearLayout promptCards;
    private List<WelcomePrompts.Prompt> displayedPrompts;
    private boolean tailScrollQueued,rowsPending;
    private long lastChatPaint;
    private boolean userScrolling;
    private long lastFollowDetailAt=0;
    private final Map<String,Long> lastNavigation=new HashMap<>();
    private final Handler ui=new Handler(Looper.getMainLooper());
    private Parcelable listState;
    private ListView homeList;
    private HomeAdapter homeAdapter;
    /** The home screen is kept alive across chat visits: its adapter, scroll and search survive. */
    private LinearLayout homePage;
    private String homePageAccount="";
    /** Re-entering the same conversation reuses its transcript view and scroll position. */
    private LinearLayout chatPage;
    private String chatPageId="",chatPageAccount="";
    private EditText homeSearch;
    private View homeEmpty;
    private TextView emptyHeadline, emptyIntro;
    private MaterialButton emptyAction;
    private TextView homeWorkspacePill;
    private MaterialButton homeAllPill,homeArchivedPill;
    private LinearLayout statusBanner;
    private TextView statusText,statusRetry;
    private ImageView statusIcon;
    private SpinRing statusSpinner;
    /** Survey waiting for an answer: a banner above the transcript instead of a form at its tail. */
    private LinearLayout surveyBanner;
    private TextView surveyBannerSub;
    private String surveyBannerKey="";
    /** Tool calls this session already submitted; the banner hides before the stream catches up. */
    private final Set<String> answeredSurveys=new HashSet<>();
    /** Pending surveys already popped open in this visit; dismissing the sheet must not reopen it. */
    private final Set<String> autoOpenedSurveys=new HashSet<>();
    private String homeSignature="";
    private String statusSignature="";
    private String usageSignature="";
    private Ui.UsageBadge usageDrawable;
    private int homeScrollIndex=-1,homeScrollTop=0;
    private String homeScrollAnchor=null;
    private boolean homeScrollPending=false;
    private View inboxDot;
    private boolean homeError=false;
    private String homeMessage="";
    private long homeRefreshedAt=0,homeGroupsRefreshedAt=0;
    private final MessageActions.Registry messageActions=new MessageActions.Registry();
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);design=new Ui(this);updater=new AppUpdater(this);
        PawApplication app=(PawApplication)getApplication();
        if(app.needsRecovery()){openRecovery();return;}
        try {
            c=app.ensureChat();
            if(state!=null){downloadUrl=state.getString("downloadUrl","");downloadName=state.getString("downloadName","");pickerScope=state.getLong("pickerScope",-1);downloadScope=state.getLong("downloadScope",-1);listState=state.getParcelable("listState");loginTarget=state.getString("loginTarget","");}
            String savedScreen=state==null?"":state.getString("screen","");
            boolean form="login".equals(savedScreen);
            boolean cold=state==null;
            // Cold start honours the launch setting: resume the conversation the user left, or open a
            // blank composer. Rotation keeps restoring whatever surface was on screen.
            boolean resumePref=appPrefs().launchLastChat();
            boolean resumeLast=LaunchRoute.restoresChat(c.loggedIn,form,cold,resumePref,appPrefs().lastScreen());
            boolean startNew=LaunchRoute.startsNewChat(c.loggedIn,form,cold,resumePref);
            LaunchRoute.Screen target=LaunchRoute.of(c.loggedIn,form,cold,resumePref,appPrefs().lastScreen(),savedScreen);
            // A notification tap names the conversation it is about; it outranks the launch setting.
            String notified=getIntent().getStringExtra(Notifier.EXTRA_CHAT);
            if(notified!=null&&!notified.isEmpty())getIntent().removeExtra(Notifier.EXTRA_CHAT);
            boolean openingNotified=c.loggedIn&&notified!=null&&!notified.isEmpty();
            if(openingNotified){
                nextTransition=1;c.openById(notified);showChat();
            }else if(target==LaunchRoute.Screen.CHAT){
                if(startNew)c.newChat();
                showChat();
            }else if(target==LaunchRoute.Screen.HOME)showHome();else showLogin(form?loginTarget:c.accountId);
            if(c.loggedIn&&!openingNotified){
                if(resumeLast)c.restoreLastChat();
                else if(c.agents.length()==0)c.start();
            }
        }catch(RuntimeException e){app.markCrash();openRecovery();}
    }
    private void openRecovery(){screen="recovery";startActivity(new Intent(this,UpdateRecoveryActivity.class));finish();}
    @Override protected void onStart(){super.onStart();if(c!=null&&!isFinishing())c.attach(this);ui.postDelayed(()->{if(!isFinishing()&&!isDestroyed())updater.check(false);},1500);}
    @Override protected void onResume(){super.onResume();lastNavigation.clear();applyKeepScreenOn();if(updater!=null&&!isFinishing())updater.resume();if("home".equals(screen))refreshInboxUnread();if(c!=null&&c.loggedIn)c.refreshPlugins();}
    @Override protected void onStop(){if(c!=null){c.saveDraft();c.detach(this);}super.onStop();}
    @Override protected void onDestroy(){releasePromptOptimize();if(updater!=null)updater.close();if(activePopup!=null)activePopup.dismiss();if(activePanel!=null)activePanel.dismiss();ui.removeCallbacksAndMessages(null);if(list!=null)list.setAdapter(null);if(homeList!=null)homeList.setAdapter(null);super.onDestroy();}
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);setIntent(intent);
        String chatId=intent.getStringExtra(Notifier.EXTRA_CHAT);
        if(chatId==null||chatId.isEmpty()||c==null||!c.loggedIn)return;
        intent.removeExtra(Notifier.EXTRA_CHAT);
        // Already reading that conversation: do not rebuild it underneath the user.
        if("chat".equals(screen)&&c.chat!=null&&chatId.equals(Json.str(c.chat,"id")))return;
        nextTransition=1;c.openById(chatId);showChat();
    }
    @Override public void onBackPressed(){
        if(drawer!=null&&drawerPanel!=null&&drawer.isDrawerOpen(drawerPanel)){closeDrawer();return;}
        if(activePopup!=null&&activePopup.isShowing()){activePopup.dismiss();return;}
        if(activePanel!=null&&activePanel.isShowing()){
            Runnable back=processPanelBack;
            if(back!=null){processPanelBack=null;back.run();}else activePanel.dismiss();
            return;
        }
        if("login".equals(screen)){
            if(c.loggedIn){c.cancelLogin();showHome();}
            else super.onBackPressed();
            return;
        }
        // Leaving a running turn is allowed without a dialog: the server keeps executing,
        // and reopening the chat reattaches to the live stream.
        if("chat".equals(screen)){nextTransition=-1;showHome();return;}
        if("home".equals(screen)){moveTaskToBack(true);return;}
        super.onBackPressed();
    }
    /** Destructive or stream-interrupting actions are confirmed before they run. */
    private void confirm(String title,String message,String positive,Runnable action){
        new MaterialAlertDialogBuilder(this).setTitle(title).setMessage(message)
            .setNegativeButton("取消",null).setPositiveButton(positive,(d,w)->action.run()).show();
    }
    @Override public void onSaveInstanceState(Bundle state){
        state.putString("downloadUrl",downloadUrl);state.putString("downloadName",downloadName);state.putLong("pickerScope",pickerScope);state.putLong("downloadScope",downloadScope);state.putString("screen",screen);state.putString("loginTarget",loginTarget);
        if(list!=null)state.putParcelable("listState",list.getLayoutManager().onSaveInstanceState());super.onSaveInstanceState(state);
    }
    public int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
    public LinearLayout column(){LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.VERTICAL);return v;}
    private LinearLayout row(){LinearLayout v=new LinearLayout(this);v.setGravity(Gravity.CENTER_VERTICAL);return v;}
    public GradientDrawable round(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    public TextView text(String value,int size,int color){return design.text(value,size,color);}
    public Button button(String label,View.OnClickListener action){return design.button(label,null,false,action);}
    /** Shared field factory: the survey card needs a text box styled like the composer. */
    public EditText field(String hint,String value){EditText e=new androidx.appcompat.widget.AppCompatEditText(this);e.setHint(hint);e.setText(value);e.setTextSize(14);e.setTextColor(INK);e.setHintTextColor(MUTED);e.setSingleLine(true);e.setPadding(dp(16),dp(14),dp(16),dp(14));e.setBackground(design.shape(Ui.SURFACE,14,Ui.LINE));e.setMinHeight(dp(52));return e;}
    private void label(LinearLayout parent,String label){TextView t=text(label,11,MUTED);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.setMargins(dp(2),dp(10),0,dp(6));parent.addView(t,p);}
    private void setRoot(LinearLayout content){
        // Capture the page currently on screen before `root` is replaced. contentHost is cleared
        // a few lines below, so this reference is the only way to keep the outgoing page alive
        // for the two-layer push. Null on cold start (no previous page to animate out).
        boolean cold=(drawer==null);
        // The outgoing page is the previous `root` reference, even though its view may have been
        // detached at the end of the last transition — cached pages (homePage/chatPage) are reused.
        // Only a real screen change (nextTransition set) should animate it.
        int transitionDir=nextTransition;
        View outgoing=(transitionDir!=0 && !cold && root!=null && root!=content)?root:null;
        // Cached pages (homePage/chatPage) are reused across visits. A page that took part in an
        // earlier push was left translated/dimmed when its animation ended, and a plain reattach
        // (nextTransition==0, e.g. showHome() from the chat menu) does not run an animation to
        // reset it — the page would reappear shifted by 25% of the width. Always clear the
        // transform on attach; the transition below re-applies it explicitly when it should slide.
        root=content;root.setTranslationX(0f);root.setAlpha(1f);root.setLayerType(View.LAYER_TYPE_NONE,null);
        root.setBackgroundColor(BG);root.setPadding(dp(16),0,dp(16),dp(8));
        // The drawer and its navigation panel are part of the Activity, not of each screen. They
        // used to be recreated (and the whole content view replaced) on every home/chat switch.
        if(drawer==null){
            drawer=new DrawerLayout(this);drawer.setScrimColor(0x66000000);
            contentHost=new FrameLayout(this);
            drawer.addView(contentHost,new DrawerLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT));
            drawer.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED);
            // Chat screens lock the drawer to keep edge swipes away from message gestures, but the
            // menu button still has to open it. Unlocking happens on open; re-lock as soon as the
            // panel closes so swipe behaviour in chat stays unchanged.
            drawer.addDrawerListener(new DrawerLayout.SimpleDrawerListener(){
                @Override public void onDrawerClosed(View panel){
                    if("chat".equals(screen)&&drawer!=null)drawer.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED);
                }
            });
            setContentView(drawer);
            configureHomeDrawerEdge();
            contentHost.setOnApplyWindowInsetsListener((v,insets)->{
                v.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());return insets;
            });contentHost.requestApplyInsets();
        }else{
            contentHost.removeAllViews();
        }
        // Keep the outgoing screen as a second layer during the push so both pages move —
        // otherwise only the new page animates and the switch reads as a plain slide.
        if(outgoing!=null){
            contentHost.removeView(outgoing);
            // Forward: incoming page sits on top and slides in over the old one.
            // Back: the old chat page must stay on top and slide away, exposing the home page
            // underneath. Putting the cached home page (dimmed 0.86) on top made the two pages
            // blend into each other during the return transition.
            if(transitionDir<0){
                contentHost.addView(root,new FrameLayout.LayoutParams(-1,-1));
                contentHost.addView(outgoing,new FrameLayout.LayoutParams(-1,-1));
            }else{
                contentHost.addView(outgoing,new FrameLayout.LayoutParams(-1,-1));
                contentHost.addView(root,new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT));
            }
        }else{
            contentHost.addView(root,new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT));
        }
        String sideSignature=c.accountLabel()+"|"+c.loggedIn+"|"+updater.version();
        if(drawerPanel==null||!sideSignature.equals(drawerSignature)){
            if(drawerPanel!=null)drawer.removeView(drawerPanel);
            drawerPanel=sidePanel();
            DrawerLayout.LayoutParams panelParams=new DrawerLayout.LayoutParams(dp(304),ViewGroup.LayoutParams.MATCH_PARENT);panelParams.gravity=GravityCompat.START;
            drawer.addView(drawerPanel,panelParams);
            drawerPanel.setOnApplyWindowInsetsListener((v,insets)->{
                v.setPadding(dp(16),dp(16)+insets.getSystemWindowInsetTop(),dp(16),dp(16));return insets;
            });drawerPanel.requestApplyInsets();
            drawerSignature=sideSignature;
        }
        // Screens swap in place inside one Activity. Animate only the content host; the old
        // startAnimation(drawer) repainted the drawer, its scrim and the whole list underneath.
        if(nextTransition!=0){
            int direction=nextTransition;nextTransition=0;
            final int seq=++transitionSeq;
            final View old=outgoing;
            final boolean forward=direction>0;
            int w=contentHost.getWidth()>0?contentHost.getWidth():getResources().getDisplayMetrics().widthPixels;
            final float fullWidth=w;
            android.view.animation.Interpolator ease=new android.view.animation.DecelerateInterpolator(1.6f);
            contentHost.setLayerType(View.LAYER_TYPE_HARDWARE,null);
            if(old!=null){
                transitionRunning=true;pendingChatPaint=false;
                // Two-layer iOS push: incoming slides in from the right while the old page
                // retreats left and dims. Going back reverses both directions.
                old.setLayerType(View.LAYER_TYPE_HARDWARE,null);
                if(forward){
                    root.setTranslationX(fullWidth);
                    root.setAlpha(1f);
                    old.setTranslationX(0f);old.setAlpha(1f);
                    old.animate().translationX(-fullWidth*0.25f).alpha(0.86f)
                        .setDuration(420).setInterpolator(ease).start();
                }else{
                    // Pop: home is the opaque layer underneath; the chat page stays on top and
                    // slides off to the right. Never fade the home layer over the chat.
                    root.setTranslationX(-fullWidth*0.25f);
                    root.setAlpha(1f);
                    old.setTranslationX(0f);old.setAlpha(1f);
                    old.animate().translationX(fullWidth).setDuration(420)
                        .setInterpolator(ease).start();
                }
                root.animate().translationX(0f).alpha(1f).setDuration(420).setInterpolator(ease)
                    .withEndAction(()->{
                        // Superseded by a newer swap: this callback fired from cancel(), not
                        // because the animation actually finished. Leave everything to the
                        // latest transition; touching contentHost here is what caused the blank.
                        if(seq!=transitionSeq)return;
                        if(old!=root&&old.getParent()==contentHost)contentHost.removeView(old);
                        old.setLayerType(View.LAYER_TYPE_NONE,null);
                        root.setLayerType(View.LAYER_TYPE_NONE,null);
                        contentHost.setLayerType(View.LAYER_TYPE_NONE,null);
                        transitionRunning=false;deferFirstChatPaint=false;
                        if(pendingChatPaint&&"chat".equals(screen)){pendingChatPaint=false;changed();}
                    }).start();
            }else{
                // Cold start / no previous page: just fade the new page in.
                root.setAlpha(0.86f);
                root.animate().alpha(1f).setDuration(300).setInterpolator(ease)
                    .withEndAction(()->{if(seq==transitionSeq){contentHost.setLayerType(View.LAYER_TYPE_NONE,null);transitionRunning=false;deferFirstChatPaint=false;if(pendingChatPaint&&"chat".equals(screen)){pendingChatPaint=false;changed();}}}).start();
            }
        }
    }
    private LinearLayout sidePanel(){
        LinearLayout panel=column();panel.setBackgroundColor(Ui.SURFACE);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setVerticalScrollBarEnabled(false);
        LinearLayout content=column();content.setBackgroundColor(Ui.SURFACE);scroll.addView(content);
        panel.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout brand=row();brand.setPadding(0,dp(4),0,dp(14));brand.addView(design.icon("paw",ACCENT,28));TextView word=design.heading("QwenPaw",20);word.setPadding(dp(10),0,0,0);brand.addView(word);content.addView(brand);
        design.gap(content,16);
        content.addView(sideItem("对话","chat",true,()->showHome()));
        content.addView(sideItem("智能体","agent",false,()->openPage("agents",new Intent(this,AgentsActivity.class))));
        content.addView(sideItem("模型服务","server",false,()->openPage("models",new Intent(this,ModelsActivity.class))));
        content.addView(sideItem("技能","spark",false,()->openPage("skills",new Intent(this,SkillsActivity.class))));
        content.addView(sideItem("工具","tool",false,()->openPage("tools",new Intent(this,ToolsActivity.class))));
        content.addView(sideItem("插件管理","plug",false,()->openPage("plugins",new Intent(this,PluginsActivity.class))));
        content.addView(sideItem("定时任务","clock",false,()->openPage("cron",new Intent(this,CronActivity.class))));
        content.addView(sideItem("备份","archive",false,()->openPage("backups",new Intent(this,BackupsActivity.class))));
        content.addView(sideItem("MCP","link",false,()->openPage("mcp",new Intent(this,McpActivity.class))));
        content.addView(sideItem("检查点","history",false,()->openPage("checkpoints",new Intent(this,CheckpointsActivity.class))));
        content.addView(sideItem("Git","branch",false,()->openPage("git",new Intent(this,GitActivity.class))));
        content.addView(sideItem("运行配置","settings",false,()->openPage("settings-1",new Intent(this,SettingsActivity.class).putExtra("page",0))));
        design.gap(content,8);

        // Fixed account footer: avatar + name/version badge on the left, app-settings gear on
        // the right. Kept outside the ScrollView so it stays put however long the nav list is.
        panel.addView(accountFooter());
        return panel;
    }
    /** The pinned bottom block of the drawer, modelled on the desktop account switcher. */
    private View accountFooter(){
        LinearLayout foot=row();foot.setPadding(dp(8),dp(12),dp(8),dp(12));
        foot.setBackground(design.shape(Ui.SURFACE_ALT,18,0));
        String label=c.accountLabel();boolean blank=label.isBlank();String shown=blank?"未登录":label;
        TextView avatar=text(blank?"?":shown.substring(0,1).toUpperCase(Locale.ROOT),20,INK);
        avatar.setGravity(Gravity.CENTER);avatar.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        avatar.setBackground(design.shape(Ui.LINE,24,0));
        avatar.setLayoutParams(new LinearLayout.LayoutParams(dp(48),dp(48)));foot.addView(avatar);

        LinearLayout words=column();words.setPadding(dp(12),0,0,0);
        TextView name=design.heading(shown,14);name.setMaxLines(1);name.setEllipsize(TextUtils.TruncateAt.END);words.addView(name);
        TextView badge=text("正式版 · v"+updater.version(),11,MUTED);
        badge.setBackground(design.shape(Ui.SOFT,8,0));badge.setPadding(dp(7),dp(2),dp(7),dp(2));
        words.addView(badge,new LinearLayout.LayoutParams(-2,-2));
        foot.addView(words,new LinearLayout.LayoutParams(0,-2,1));

        View gear=design.topCircleButton("应用设置","gear",v->{closeDrawer();openPage("app-settings",new Intent(this,AppSettingsActivity.class));});
        foot.addView(gear);

        View body=foot;body.setOnClickListener(v->{closeDrawer();accounts();});
        body.setContentDescription("当前账户："+shown+"，点击切换账户");
        return body;
    }
    private View sideItem(String label,String icon,boolean active,Runnable action){
        LinearLayout item=row();int hpad=Math.round(design.spacing(10)*getResources().getDisplayMetrics().density);item.setPadding(hpad,0,hpad,0);item.setBackground(design.ripple(active?Ui.TINT:Color.TRANSPARENT,14));item.setMinimumHeight(dp(48));
        item.addView(design.icon(icon,active?ACCENT:MUTED,19));TextView text=design.heading(label,14);text.setTextColor(active?ACCENT:INK);text.setPadding(dp(12),0,0,0);item.addView(text,new LinearLayout.LayoutParams(0,-2,1));

        item.setOnClickListener(v->{closeDrawer();action.run();});item.setContentDescription(label);return item;
    }
    private AppPrefs appPrefs(){return ((PawApplication)getApplication()).appPrefs;}

    /**
     * Let DrawerLayout handle the whole gesture natively (follow-finger drag, scrim, velocity and
     * snap) from the left 40% of the home screen instead of only opening after a threshold.
     * DrawerLayout resets its dragger edge to the system default in onLayout on API 29+, so disable
     * that override once and re-apply the wider edge after every layout.
     */
    private void configureHomeDrawerEdge(){
        if(drawer==null)return;
        try{
            java.lang.reflect.Field flag=DrawerLayout.class.getDeclaredField("sEdgeSizeUsingSystemGestureInsets");
            flag.setAccessible(true);flag.setBoolean(null,false);
        }catch(Exception ignored){}
        drawer.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->applyDrawerEdgeSize());
        applyDrawerEdgeSize();
    }
    private void applyDrawerEdgeSize(){
        if(drawer==null)return;
        try{
            java.lang.reflect.Field field=DrawerLayout.class.getDeclaredField("mLeftDragger");
            field.setAccessible(true);
            Object helper=field.get(drawer);
            java.lang.reflect.Method setEdge=helper.getClass().getMethod("setEdgeSize",int.class);
            int edge=Math.max(dp(80),(int)(getResources().getDisplayMetrics().widthPixels*0.30f));
            setEdge.invoke(helper,edge);
        }catch(Exception ignored){}
    }
    private void openDrawer(){
        if(drawer==null||drawerPanel==null)return;
        drawer.setDrawerLockMode(DrawerLayout.LOCK_MODE_UNLOCKED);
        drawer.openDrawer(drawerPanel);
    }
    private void closeDrawer(){if(drawer!=null&&drawerPanel!=null)drawer.closeDrawer(drawerPanel);}
    private Spinner spinner(String[] values,int selected){Spinner s=new Spinner(this);ArrayAdapter<String> a=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,values){
        @Override public View getView(int position,View convert,ViewGroup parent){TextView t=design.heading(getItem(position),14);t.setPadding(dp(10),0,0,0);t.setGravity(Gravity.CENTER_VERTICAL);return t;}
    };a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);s.setAdapter(a);s.setPopupBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Ui.WHITE));s.setSelection(selected);return s;}
    private String loginStatus(){return !c.loginStatus.isEmpty()?c.loginStatus:c.loggedIn?"":c.status;}
    /** target is the saved account to sign in again or edit; empty adds a new account. */
    private void showLogin(String target){
        JSONObject account=Accounts.find(c.accounts,target);if(account==null)target="";
        if(c.signingIn && !target.equals(loginTarget))c.cancelLogin();
        screen="login";applyKeepScreenOn();dismissSlash();slashPopup=null;slashScroll=null;slashList=null;slashCatalogRequested=false;loginTarget=target;connectFrom=c.signIns;accountLine=null;titleBox=null;if(!c.signingIn)c.loginStatus="";
        LinearLayout outer=column();setRoot(outer);ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setVerticalScrollBarEnabled(false);outer.addView(scroll,new LinearLayout.LayoutParams(-1,-1));LinearLayout form=column();form.setPadding(dp(8),dp(16),dp(8),dp(20));scroll.addView(form);
        if(c.loggedIn){LinearLayout nav=row();nav.addView(design.topCircleButton("返回会话列表","back",v->{c.cancelLogin();showHome();}));form.addView(nav,new LinearLayout.LayoutParams(-1,dp(52)));design.gap(form,8);}
        LinearLayout brand=row();ImageView logo=design.icon("paw",ACCENT,32);brand.addView(logo);TextView word=design.heading("QwenPaw",20);word.setPadding(dp(10),0,0,0);brand.addView(word);form.addView(brand);design.gap(form,18);
        form.addView(design.heading("连接你的智能体",27));design.gap(form,10);TextView subtitle=text(account!=null?"账户 · "+Accounts.label(account):c.accounts.length()>0?"添加新账户，已保存的账户不受影响。":"想法、问题和灵感，都从这里开始。",13,MUTED);subtitle.setLineSpacing(dp(3),1);form.addView(subtitle);design.gap(form,10);
        String server=account!=null?Json.str(account,"base"):c.accounts.length()==0?c.base:BuildConfig.DEFAULT_SERVER;
        okhttp3.HttpUrl current=null;try{current=okhttp3.HttpUrl.get(server);}catch(Exception ignored){}
        label(form,"服务器地址");LinearLayout address=row();address.setBackground(design.shape(Ui.SURFACE,14,Ui.LINE));
        Spinner protocol=spinner(new String[]{"https","http"},current!=null && current.scheme().equals("http")?1:0);address.addView(protocol,new LinearLayout.LayoutParams(dp(96),dp(54)));
        View divider=new View(this);divider.setBackgroundColor(Ui.LINE);address.addView(divider,new LinearLayout.LayoutParams(dp(1),dp(22)));
        EditText host=field("IP 或域名",current==null?"":current.host());host.setBackgroundColor(Color.TRANSPARENT);host.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_URI);address.addView(host,new LinearLayout.LayoutParams(0,dp(54),1));form.addView(address);
        label(form,"账号");EditText user=field("用户名",account==null || account.optBoolean("anonymous")?"":Json.str(account,"username"));form.addView(user);
        label(form,"密码");LinearLayout passwordRow=row();passwordRow.setBackground(design.shape(Ui.SURFACE,14,Ui.LINE));EditText password=field("密码","");password.setBackgroundColor(Color.TRANSPARENT);password.setInputType(129);password.setTransformationMethod(PasswordTransformationMethod.getInstance());passwordRow.addView(password,new LinearLayout.LayoutParams(0,dp(54),1));
        MaterialButton reveal=design.iconButton("显示密码","eye",v->{boolean hidden=password.getTransformationMethod()!=null;password.setTransformationMethod(hidden?null:PasswordTransformationMethod.getInstance());password.setSelection(password.length());v.setContentDescription(hidden?"隐藏密码":"显示密码");});passwordRow.addView(reveal);form.addView(passwordRow);
        com.google.android.material.checkbox.MaterialCheckBox remember=new com.google.android.material.checkbox.MaterialCheckBox(this);remember.setText("记住密码，登录过期后自动重新登录");remember.setTextSize(12);remember.setTextColor(INK);remember.setMinHeight(dp(48));remember.setChecked(account!=null && account.optBoolean("remember"));form.addView(remember);
        label(form,"账户名称（可选）");EditText name=field("例如：公司、家里、测试环境",account==null?"":Json.str(account,"name"));form.addView(name);
        LinearLayout advanced=column();advanced.setVisibility(View.GONE);MaterialButton advancedToggle=design.button("高级连接选项","settings",false,v->{advanced.setVisibility(advanced.getVisibility()==View.VISIBLE?View.GONE:View.VISIBLE);});design.tone(advancedToggle,Color.TRANSPARENT,MUTED);LinearLayout.LayoutParams toggleParams=new LinearLayout.LayoutParams(-2,dp(48));toggleParams.topMargin=dp(8);form.addView(advancedToggle,toggleParams);form.addView(advanced);
        label(advanced,"端口");EditText port=field("端口（留空使用默认值）",current==null || current.port()==80 || current.port()==443?"":String.valueOf(current.port()));port.setInputType(2);advanced.addView(port);
        label(advanced,"服务器路径");EditText prefix=field("路径前缀（可选，不包含 /api）",current==null?"":current.encodedPath().replaceAll("/+$",""));advanced.addView(prefix);
        host.setOnFocusChangeListener((v,hasFocus)->{if(!hasFocus)splitAddress(protocol,host,port,prefix);});
        label(advanced,"访问令牌");EditText token=field("访问令牌（可选，令牌认证服务器使用）","");token.setInputType(129);token.setTransformationMethod(PasswordTransformationMethod.getInstance());advanced.addView(token);design.gap(advanced,8);
        status=text(loginStatus(),11,c.statusError?Ui.DANGER:MUTED);status.setPadding(dp(2),dp(4),0,dp(12));form.addView(status);
        Button connect=design.button("连接服务器","right",true,v->{
            if(c.signingIn)return;
            try{String raw=host.getText().toString().trim();
                String baseAddress=looksLikeFullAddress(raw)?ServerAddress.parse(raw,protocol.getSelectedItem().toString())
                    :ServerAddress.create(protocol.getSelectedItem().toString(),raw,port.getText().toString(),prefix.getText().toString());
                c.login(loginTarget,name.getText().toString(),baseAddress,user.getText().toString().trim(),password.getText().toString(),token.getText().toString().trim(),remember.isChecked());password.setText("");token.setText("");
            }catch(Exception e){notice(e.getMessage());}
        });connect.setTextSize(14);form.addView(connect,new LinearLayout.LayoutParams(-1,dp(60)));design.gap(form,16);
        TextView privacy=text("默认不保存密码 · 登录令牌加密存储在本机",10,MUTED);privacy.setGravity(Gravity.CENTER);form.addView(privacy);
        TextView protocolNote=text("建议使用 HTTPS 保护连接",10,MUTED);protocolNote.setGravity(Gravity.CENTER);design.gap(form,6);form.addView(protocolNote);
        if(c.accounts.length()>0)form.addView(button("切换或添加账户（"+c.accounts.length()+"）",v->accounts()));
        form.addView(button("检查更新 · "+updater.version(),v->updater.check(true)));
        if(c.loggedIn)form.addView(button("返回会话列表",v->{c.cancelLogin();showHome();}));
    }
    /** True for something that should bypass the separate scheme/port/path fields. */
    private boolean looksLikeFullAddress(String raw){
        if(raw.contains("://"))return true;
        if(raw.startsWith("[")&&raw.contains("]"))return true;
        int first=raw.indexOf(':'),last=raw.lastIndexOf(':');
        return first>0 && first==last && raw.substring(first+1).chars().allMatch(Character::isDigit);
    }
    /** Splits a pasted http://host:port/prefix into the visible fields. */
    private void splitAddress(Spinner protocol,EditText host,EditText port,EditText prefix){
        String raw=host.getText().toString().trim();
        if(!looksLikeFullAddress(raw))return;
        try{
            String base=ServerAddress.parse(raw,protocol.getSelectedItem().toString());
            okhttp3.HttpUrl url=okhttp3.HttpUrl.get(base);
            protocol.setSelection("http".equals(url.scheme())?1:0);
            host.setText(url.host());
            port.setText(url.port()==80 || url.port()==443?"":String.valueOf(url.port()));
            prefix.setText(url.encodedPath().replaceAll("/+$",""));
            notice("已识别为 "+base);
        }catch(IllegalArgumentException e){notice(e.getMessage());}
    }
    MessageActions.Registry messageActions(){return messageActions;}
    /**
     * Keeps the screen awake only while a conversation is open and the setting is on. The flag is
     * cleared elsewhere so leaving the chat restores the system timeout instead of holding the
     * display on across the whole app.
     */
    private void applyKeepScreenOn(){
        boolean on="chat".equals(screen)&&appPrefs().keepAwake();
        if(on)getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }
    /**
     * Full-screen editor for long drafts. The composer is capped at five lines, so composing a long
     * message in it is awkward; this gives the same draft a full page and writes it back unchanged.
     */
    /** Chat-page entry: optimize the current composer draft with the configured default template. */
    private void promptOptimize(){
        if(promptOptimizeBusy)return;
        if(c==null||c.running||c.stopping()||c.busy){notice("请等待当前任务结束");return;}
        String draft=c.draft==null?"":c.draft.trim();
        if(draft.isEmpty()){notice("请先输入要优化的提示词");return;}
        startPromptOptimize(draft,draft,"","",0,null);
    }

    private void startPromptOptimize(final String userInput,final String original,final String lastOptimized,final String iterateInput,final int iteration,final JSONObject fixedParams){
        if(c==null||!c.loggedIn)return;
        final int seq=++promptOptimizeSeq;
        promptOptimizeScope=c.scope();
        stopPromptOptimizeTicker();
        if(promptOptimizeCall!=null){promptOptimizeCall.cancel();promptOptimizeCall=null;}
        promptOptimizeBusy=true;updateSend();
        promptOptimizeTemplate=fixedParams==null?"":Json.str(fixedParams,"template_name","");
        showPromptOptimizeLoading(fixedParams==null?"正在读取默认模板与优化设置…":("使用「"+promptOptimizeTemplate+"」优化"));
        final String base=c.base,token=c.token,agent=c.agent;
        final String sessionId=c.chat==null?"":Json.str(c.chat,"session_id","");
        new Thread(()->{
            try{
                ApiClient api=new ApiClient(base,token,agent).withSession(sessionId);
                PromptOptimizerClient client=new PromptOptimizerClient(api);
                JSONObject params=fixedParams;
                if(params==null){
                    JSONArray templates=client.templates();
                    if(templates.length()==0)throw new IOException("暂无可用模板，请先在应用设置 → 插件 → 提示词优化中新建模板");
                    JSONObject settings=client.settings();
                    String tid=PromptOptimizerClient.resolveDefaultTemplateId(templates,appPrefs().promptOptimizerTemplate());
                    JSONObject tpl=PromptOptimizerClient.findTemplate(templates,tid);
                    params=Json.obj("template_id",tid,"template_name",Json.str(tpl,"name",tid),
                        "model_id",Json.str(settings,"model_id",""),"include_context",settings.optBoolean("include_context",false),
                        "context_rounds",settings.optInt("context_rounds",5),"settings_priority",settings.optBoolean("settings_priority",true));
                }
                final JSONObject useParams=params;
                JSONObject body=PromptOptimizerClient.optimizeBody(useParams,Json.str(useParams,"template_id"),userInput,original,lastOptimized,iterateInput);
                okhttp3.Call call=client.optimizeCall(body);
                if(seq!=promptOptimizeSeq){call.cancel();return;}
                promptOptimizeCall=call;
                JSONObject response=client.executeOptimize(call);
                if(seq!=promptOptimizeSeq)return;
                JSONObject result=response.optJSONObject("result");
                if(result==null)throw new IOException("服务器未返回有效优化结果");
                String text=Json.str(result,"optimized_text","").trim();
                if(text.isEmpty())throw new IOException("优化结果为空，请检查模型配置或稍后重试");
                final String finalText=text;
                final String templateName=Json.str(result,"template_name",Json.str(useParams,"template_name",""));
                final String modelUsed=Json.str(result,"model_used","");
                final JSONObject debug=response.optJSONObject("debug");
                runOnUiThread(()->{
                    if(seq!=promptOptimizeSeq||isFinishing()||isDestroyed())return;
                    promptOptimizeCall=null;promptOptimizeBusy=false;
                    stopPromptOptimizeTicker();
                    if(promptOptimizeSheet!=null){BottomSheetDialog d=promptOptimizeSheet;promptOptimizeSheet=null;d.dismiss();}
                    if(promptOptimizeScope!=c.scope()){updateSend();return;}
                    promptOptimizeParams=useParams;promptOptimizeTemplate=templateName;promptOptimizeOriginal=original;
                    promptOptimizeLastResult=finalText;promptOptimizeIterations=iteration;promptOptimizeModel=modelUsed;
                    promptOptimizeDebug=debug==null?new JSONObject():debug;
                    updateSend();showPromptOptimizeResult();
                });
            }catch(Exception e){
                if(seq!=promptOptimizeSeq)return;
                final String message=PromptOptimizerClient.friendlyError(e);
                runOnUiThread(()->{
                    if(seq!=promptOptimizeSeq||isFinishing()||isDestroyed())return;
                    promptOptimizeCall=null;promptOptimizeBusy=false;
                    stopPromptOptimizeTicker();
                    if(promptOptimizeSheet!=null){BottomSheetDialog d=promptOptimizeSheet;promptOptimizeSheet=null;d.dismiss();}
                    if(promptOptimizeScope!=c.scope()){updateSend();return;}
                    updateSend();new MaterialAlertDialogBuilder(this).setTitle("优化失败").setMessage(message).setPositiveButton("知道了",null).show();
                });
            }
        },"prompt-optimize").start();
    }

    private void showPromptOptimizeLoading(String subtitle){
        LinearLayout box=column();box.setGravity(Gravity.CENTER_HORIZONTAL);box.setPadding(0,dp(22),0,dp(8));
        SpinRing bar=new SpinRing(this,Ui.ACCENT);box.addView(bar,new LinearLayout.LayoutParams(dp(36),dp(36)));
        design.gap(box,14);
        box.addView(design.heading("正在优化提示词…",16));
        design.gap(box,6);
        promptOptimizeElapsed=text("已用时 0s",12,MUTED);box.addView(promptOptimizeElapsed);
        design.gap(box,18);
        MaterialButton cancel=design.outlineButton("取消优化",null,v->cancelPromptOptimize());
        cancel.setCornerRadius(dp(14));box.addView(cancel,new LinearLayout.LayoutParams(-1,dp(44)));
        promptOptimizeSheet=sheet("提示词优化",subtitle,box,true);
        final BottomSheetDialog dialog=promptOptimizeSheet;
        dialog.setOnDismissListener(d->{if(promptOptimizeBusy&&promptOptimizeSheet==dialog)cancelPromptOptimize();});
        promptOptimizeStartedAt=SystemClock.uptimeMillis();
        promptOptimizeTicker=new Runnable(){
            public void run(){
                if(!promptOptimizeBusy||promptOptimizeElapsed==null)return;
                long sec=Math.max(0,(SystemClock.uptimeMillis()-promptOptimizeStartedAt)/1000);
                promptOptimizeElapsed.setText("已用时 "+sec+"s");
                promptOptimizeHandler.postDelayed(this,500);
            }
        };
        promptOptimizeHandler.post(promptOptimizeTicker);
    }
    private void stopPromptOptimizeTicker(){
        if(promptOptimizeTicker!=null){promptOptimizeHandler.removeCallbacks(promptOptimizeTicker);promptOptimizeTicker=null;}
    }
    private void cancelPromptOptimize(){
        promptOptimizeSeq++;
        promptOptimizeBusy=false;stopPromptOptimizeTicker();
        if(promptOptimizeCall!=null){promptOptimizeCall.cancel();promptOptimizeCall=null;}
        if(promptOptimizeSheet!=null){BottomSheetDialog d=promptOptimizeSheet;promptOptimizeSheet=null;d.dismiss();}
        updateSend();notice("已取消优化");
    }
    private void releasePromptOptimize(){
        promptOptimizeSeq++;promptOptimizeBusy=false;stopPromptOptimizeTicker();
        if(promptOptimizeCall!=null){promptOptimizeCall.cancel();promptOptimizeCall=null;}
        if(promptOptimizeSheet!=null){BottomSheetDialog d=promptOptimizeSheet;promptOptimizeSheet=null;d.dismiss();}
    }

    private void showPromptOptimizeResult(){
        if(promptOptimizeLastResult==null||promptOptimizeLastResult.isEmpty())return;
        LinearLayout body=column();
        ScrollView scroll=new ScrollView(this);scroll.setVerticalScrollBarEnabled(false);
        LinearLayout content=column();
        content.addView(text("原始输入",11,MUTED));design.gap(content,4);
        TextView orig=text(promptOptimizeOriginal,13,INK);orig.setTextIsSelectable(true);orig.setLineSpacing(dp(2),1);
        orig.setBackground(design.shape(Ui.SOFT,12,0));orig.setPadding(dp(12),dp(10),dp(12),dp(10));content.addView(orig,new LinearLayout.LayoutParams(-1,-2));
        design.gap(content,14);
        content.addView(text("优化结果",11,MUTED));design.gap(content,4);
        TextView result=text(promptOptimizeLastResult,14,INK);result.setTextIsSelectable(true);result.setLineSpacing(dp(3),1);
        result.setBackground(design.shape(Ui.SURFACE,12,Ui.LINE));result.setPadding(dp(12),dp(12),dp(12),dp(12));content.addView(result,new LinearLayout.LayoutParams(-1,-2));
        design.gap(content,12);
        String meta=promptOptimizeTemplate+(promptOptimizeIterations>0?" · 已迭代 "+promptOptimizeIterations+" 次":"")+(promptOptimizeModel.isEmpty()?"":" · "+promptOptimizeModel);
        content.addView(text(meta,11,MUTED));
        scroll.addView(content);body.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));design.gap(body,12);
        final BottomSheetDialog[] dialogRef=new BottomSheetDialog[1];
        MaterialButton fill=design.button("填入输入框",null,true,v->{dialogRef[0].dismiss();applyPromptOptimizeResultToDraft();});
        fill.setCornerRadius(dp(14));body.addView(fill,new LinearLayout.LayoutParams(-1,dp(46)));design.gap(body,8);
        LinearLayout row1=row();
        MaterialButton copy=design.outlineButton("复制",null,v->copy(promptOptimizeLastResult));copy.setCornerRadius(dp(14));row1.addView(copy,new LinearLayout.LayoutParams(0,dp(42),1));design.gapRow(row1,8);
        MaterialButton iterate=design.outlineButton("迭代优化","spark",v->{dialogRef[0].dismiss();startPromptOptimize(promptOptimizeLastResult,promptOptimizeOriginal,promptOptimizeLastResult,promptOptimizeLastResult,promptOptimizeIterations+1,promptOptimizeParams);});
        iterate.setCornerRadius(dp(14));row1.addView(iterate,new LinearLayout.LayoutParams(0,dp(42),1));body.addView(row1);design.gap(body,8);
        LinearLayout row2=row();
        MaterialButton retry=design.outlineButton("重新优化","loop",v->{dialogRef[0].dismiss();startPromptOptimize(promptOptimizeOriginal,promptOptimizeOriginal,"","",0,promptOptimizeParams);});
        retry.setCornerRadius(dp(14));row2.addView(retry,new LinearLayout.LayoutParams(0,dp(42),1));design.gapRow(row2,8);
        MaterialButton detail=design.outlineButton("请求详情",null,v->showPromptOptimizeDetail());
        detail.setCornerRadius(dp(14));row2.addView(detail,new LinearLayout.LayoutParams(0,dp(42),1));body.addView(row2);
        String subtitle=promptOptimizeTemplate+(promptOptimizeIterations>0?" · 迭代 "+promptOptimizeIterations+" 次":"");
        dialogRef[0]=sheet("提示词优化",subtitle,body);
    }
    private void applyPromptOptimizeResultToDraft(){
        if(c==null||c.running)return;
        final String result=promptOptimizeLastResult;if(result==null||result.isEmpty())return;
        String current=c.draft==null?"":c.draft;
        if(!current.isBlank()&&!current.equals(promptOptimizeOriginal)&&!current.trim().equals(result.trim())){
            new MaterialAlertDialogBuilder(this).setTitle("填入优化结果？").setMessage("输入框内容已变化，填入会替换当前草稿。")
                .setNegativeButton("取消",null).setPositiveButton("填入",(d,w)->setComposerDraft(result)).show();
        }else setComposerDraft(result);
    }
    private void setComposerDraft(String value){
        c.draft=value;c.saveDraft();
        if(input!=null){syncing=true;input.setText(value);input.setSelection(value.length());syncing=false;}
        updateSend();updateSlashPanel(value);notice("已填入输入框");
    }
    private void showPromptOptimizeDetail(){
        JSONObject debug=promptOptimizeDebug==null?new JSONObject():promptOptimizeDebug;
        String system=Json.str(debug,"rendered_system_prompt",""),user=Json.str(debug,"rendered_user_prompt","");
        JSONObject custom=debug.optJSONObject("custom_variables");String vars=custom==null?"":Json.text(custom);
        String project=debug.has("project_info")&&!debug.isNull("project_info")?Json.text(debug.opt("project_info")):"";
        LinearLayout box=column();
        ScrollView scroll=new ScrollView(this);scroll.setVerticalScrollBarEnabled(false);
        LinearLayout content=column();
        addDetailBlock(content,"System Prompt",system);
        addDetailBlock(content,"User Prompt",user);
        addDetailBlock(content,"自定义变量",vars);
        if(!project.isEmpty())addDetailBlock(content,"项目信息",project);
        if(content.getChildCount()==0)content.addView(text("没有可展示的请求详情",13,MUTED));
        scroll.addView(content);box.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        new MaterialAlertDialogBuilder(this).setTitle("请求详情").setView(box).setPositiveButton("关闭",null).show();
    }
    private void addDetailBlock(LinearLayout parent,String title,String value){
        if(value==null||value.isEmpty())return;
        parent.addView(text(title,11,MUTED));design.gap(parent,4);
        TextView t=text(value,12,INK);t.setTextIsSelectable(true);t.setLineSpacing(dp(2),1);
        t.setBackground(design.shape(Ui.SURFACE,12,Ui.LINE));t.setPadding(dp(12),dp(10),dp(12),dp(10));
        parent.addView(t,new LinearLayout.LayoutParams(-1,-2));design.gap(parent,12);
    }

    private void fullscreenInput(){
        final android.app.Dialog dialog=new android.app.Dialog(this,android.R.style.Theme_DeviceDefault_Light_NoActionBar);
        LinearLayout page=column();page.setBackgroundColor(Ui.BG);page.setPadding(dp(16),dp(14),dp(16),dp(10));
        // The full-screen dialog draws under the status bar; pad by the system inset so the title
        // row is not glued to the clock. Same treatment as the drawer/MainActivity root.
        page.setOnApplyWindowInsetsListener((v,insets)->{v.setPadding(dp(16),dp(14)+insets.getSystemWindowInsetTop(),dp(16),dp(10)+insets.getSystemWindowInsetBottom());return insets;});
        page.requestApplyInsets();
        LinearLayout head=row();head.setGravity(Gravity.CENTER_VERTICAL);head.addView(design.heading("编辑消息",18),new LinearLayout.LayoutParams(0,-2,1));
        // Match the rest of the app's chrome: hairline circle instead of a bare glyph.
        MaterialButton close=design.circleButton("关闭全屏编辑","close",false,v->dialog.dismiss());head.addView(close,new LinearLayout.LayoutParams(dp(44),dp(44)));
        page.addView(head,new LinearLayout.LayoutParams(-1,-2));
        EditText edit=field("输入内容…",input==null?"":input.getText().toString());
        edit.setSingleLine(false);edit.setGravity(Gravity.TOP|Gravity.START);
        edit.setBackgroundColor(Color.TRANSPARENT);edit.setTextSize(15);
        edit.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE|android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        edit.setPadding(0,dp(10),0,0);
        page.addView(edit,new LinearLayout.LayoutParams(-1,0,1));
        MaterialButton done=design.button("完成",null,true,v->{
            String value=edit.getText().toString();
            syncing=true;input.setText(value);input.setSelection(value.length());syncing=false;
            c.draft=value;updateSend();updateSlashPanel(value);dialog.dismiss();
        });
        page.addView(done,new LinearLayout.LayoutParams(-1,dp(48)));
        dialog.setContentView(page);
        dialog.setOnShowListener(d->{
            android.view.Window window=dialog.getWindow();
            if(window!=null){
                window.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT,android.view.ViewGroup.LayoutParams.MATCH_PARENT);
                window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Ui.BG));
                window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            }
            edit.requestFocus();
            edit.post(()->((android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).showSoftInput(edit,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT));
        });
        dialog.show();
        android.view.Window window=dialog.getWindow();
        if(window!=null)window.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT,android.view.ViewGroup.LayoutParams.MATCH_PARENT);
    }
    @Override public void onConfigurationChanged(android.content.res.Configuration config){
        super.onConfigurationChanged(config);
        // The manifest consumes orientation changes, so the two-column chat layout has to be rebuilt
        // here. Keyboard show/hide also reaches this callback; only a real rotation triggers a rebuild.
        if("chat".equals(screen)&&config.orientation!=builtOrientation){
            if(list!=null&&list.getLayoutManager()!=null)listState=list.getLayoutManager().onSaveInstanceState();
            showChat();
        }
    }
    /** Remembers the first visible conversation (and its pixel offset) before the list is dropped. */
    private void captureHomeScroll(){
        if(homeList==null||homeAdapter==null||homeAdapter.getCount()==0)return;
        int first=homeList.getFirstVisiblePosition();
        if(first<0)return;
        // Anchor on a conversation, not whichever row happens to be first: the row above it can be
        // a group header. Using the header's pixel offset when re-selecting the chat row pulled the
        // list up by one header height on every return.
        int anchor=-1;View anchorChild=null;String anchorId=null;
        for(int i=0;i<homeList.getChildCount();i++){
            int position=first+i;
            if(position>=homeAdapter.getCount())break;
            ChatHistory.HomeRow row=homeAdapter.rows().get(position);
            if(row.chat!=null){anchor=position;anchorChild=homeList.getChildAt(i);anchorId=Json.str(row.chat,"id");break;}
        }
        if(anchor<0){
            anchor=first;anchorChild=homeList.getChildAt(0);
            for(int i=first;i<homeAdapter.getCount();i++){
                ChatHistory.HomeRow row=homeAdapter.rows().get(i);
                if(row.chat!=null){anchorId=Json.str(row.chat,"id");break;}
            }
        }
        homeScrollIndex=anchor;
        homeScrollTop=anchorChild==null?0:anchorChild.getTop()-homeList.getPaddingTop();
        homeScrollAnchor=anchorId;
        homeScrollPending=true;
    }
    /** Applies the saved position once the rebuilt list actually has rows. */
    private void restoreHomeScroll(){
        if(!homeScrollPending||homeList==null||homeAdapter==null||homeAdapter.getCount()==0)return;
        int index=homeScrollIndex<0?0:homeScrollIndex;
        if(homeScrollAnchor!=null){
            for(int i=0;i<homeAdapter.getCount();i++){
                ChatHistory.HomeRow row=homeAdapter.rows().get(i);
                if(row.chat!=null&&homeScrollAnchor.equals(Json.str(row.chat,"id"))){index=i;break;}
            }
        }
        index=Math.max(0,Math.min(index,homeAdapter.getCount()-1));
        homeList.setSelectionFromTop(index,homeScrollTop);
        homeScrollPending=false;
    }
    private void showChat(){
        // The home list is rebuilt from scratch on the way back, so remember where the user was
        // before tearing it down; showHome() re-applies it once rows exist again.
        if("home".equals(screen))captureHomeScroll();
        // Entering a conversation offers any unanswered survey again; a survey that arrives while
        // the user is already reading pops up once and stays closed after a manual dismiss.
        autoOpenedSurveys.clear();
        String openingChat=c.chat==null?"":Json.str(c.chat,"id");
        if(chatPage!=null&&!openingChat.isEmpty()&&c.accountId.equals(chatPageAccount)
                &&builtOrientation==getResources().getConfiguration().orientation){
            // The page skeleton is not chat-specific: the header, adapter and composer all read
            // the shared controller. Reusing it for a different conversation avoids rebuilding
            // Markwon and a dozen MaterialButtons on every first visit; the adapter resets its
            // window from the new scope in changed().
            boolean sameChat=openingChat.equals(chatPageId);
            if(!sameChat)answeredSurveys.clear();
            screen="chat";lastRowsKey=0;appPrefs().lastScreen("chat");applyKeepScreenOn();approvalSignature="";attachmentSignature="";
            // Let this first changed() install the new transcript/welcome; only the detail that
            // arrives while the push is still running is held back on a cold (non-prefetched) chat.
            chatFirstPaintDone=false;deferFirstChatPaint=true;
            chatPageId=openingChat;chatPageAccount=c.accountId;
            setRoot(chatPage);
            if(drawer!=null)drawer.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED);
            changed();
            chatFirstPaintDone=true;
            if(!transitionRunning){deferFirstChatPaint=false;updateStatus();}
            if(!sameChat&&!c.autoFollow&&adapter!=null&&adapter.getItemCount()>0)list.scrollToPosition(adapter.getItemCount()-1);
            return;
        }
        screen="chat";lastRowsKey=0;appPrefs().lastScreen("chat");applyKeepScreenOn();approvalSignature="";attachmentSignature="";
        chatFirstPaintDone=false;deferFirstChatPaint=true;
        LinearLayout page=column();setRoot(page);
        LinearLayout top=row();top.setClipChildren(false);top.setClipToPadding(false);top.setPadding(0,dp(4),0,dp(4));
        top.addView(design.topCircleButton("返回会话列表","back",v->onBackPressed()));
        // A brand-new chat has no document yet, so it has no actions to manage. Both the title and
        // the menu button used to fall back to showHome(), which made the menu look like "back".
        final boolean hasChat=c.chat!=null;
        titleBox=column();titleBox.setGravity(Gravity.CENTER_VERTICAL);titleBox.setPadding(dp(12),0,dp(8),0);titleBox.setBackground(design.ripple(BG,16));
        titleBox.setOnClickListener(v->{if(c.chat!=null)chatActions(c.chat);});
        title=design.heading("QwenPaw",20);title.setMaxLines(1);title.setEllipsize(TextUtils.TruncateAt.END);titleBox.addView(title);
        titleBox.setContentDescription(hasChat?"对话标题，点击打开对话操作":"对话标题");top.addView(titleBox,new LinearLayout.LayoutParams(0,dp(52),1));
        // The hamburger duplicated the title tap (对话操作) and, in an empty chat, had nothing to
        // act on; the header keeps only back / title / search now.
        LinearLayout.LayoutParams workspaceGap=new LinearLayout.LayoutParams(dp(40),dp(40));workspaceGap.leftMargin=dp(4);
        top.addView(design.topCircleButton("智能体工作区","folder",v->openWorkspaceSheet()),workspaceGap);
        LinearLayout.LayoutParams searchGap=new LinearLayout.LayoutParams(dp(40),dp(40));searchGap.leftMargin=dp(4);
        top.addView(design.topCircleButton("搜索当前对话","search",v->searchMessages()),searchGap);
        page.addView(top,new LinearLayout.LayoutParams(-1,dp(58)));
        accountLine=null;
        if(drawer!=null)drawer.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED);
        addStatusBanner(page);
        // Sits in the page flow above the transcript: a survey blocks the turn until answered, so
        // its affordance must stay visible no matter how far the user has scrolled.
        addSurveyBanner(page);
        FrameLayout center=new FrameLayout(this);
        // After every layout the geometry may have changed (content grew, item collapsed), so the
        // button state is recomputed rather than only when a scroll event happens to fire. When we
        // are still following, the scroll runs first and recomputes from the new position; checking
        // before it would flash the button for a frame on every incoming delta.
        list=new FollowRecyclerView(this);((FollowRecyclerView)list).afterLayout=()->{if(c.autoFollow)scrollBottom();else followChanged();syncTopFade();};((FollowRecyclerView)list).onTopPull=this::loadEarlierRows;list.setLayoutManager(new LinearLayoutManager(this));list.setItemAnimator(null);list.setHasFixedSize(false);list.setClipToPadding(false);list.setPadding(0,dp(8),0,dp(84));list.setOverScrollMode(View.OVER_SCROLL_NEVER);
        adapter=new MessageAdapter(this,c);list.setAdapter(adapter);center.addView(list,new FrameLayout.LayoutParams(-1,-1));
        earlierLoading=row();earlierLoading.setGravity(Gravity.CENTER);earlierLoading.setPadding(dp(10),dp(7),dp(10),dp(7));
        earlierLoading.setBackground(design.shape(Ui.SURFACE,18,Ui.LINE));
        earlierLoading.addView(new SpinRing(this,Ui.ACCENT),new LinearLayout.LayoutParams(dp(20),dp(20)));
        earlierLoading.setContentDescription("正在加载更早消息");
        earlierLoading.setVisibility(View.GONE);
        FrameLayout.LayoutParams earlierParams=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL);
        earlierParams.topMargin=dp(10);center.addView(earlierLoading,earlierParams);
        earlierMore=row();earlierMore.setGravity(Gravity.CENTER);
        earlierMore.setPadding(dp(14),dp(8),dp(14),dp(8));
        earlierMore.setBackground(design.shape(Ui.SURFACE,18,0));earlierMore.setElevation(dp(2));
        TextView moreLabel=text("加载更早消息",12,ACCENT);moreLabel.setTypeface(design.medium());earlierMore.addView(moreLabel);
        earlierMore.setContentDescription("加载更早消息");earlierMore.setClickable(true);earlierMore.setOnClickListener(v->loadEarlierRows());
        earlierMore.setVisibility(View.GONE);
        FrameLayout.LayoutParams moreParams=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL);
        moreParams.topMargin=dp(10);center.addView(earlierMore,moreParams);
        welcomeBuilt=false;welcomeView=null;chatLoading=null;empty=new FrameLayout(this);center.addView(empty,new FrameLayout.LayoutParams(-1,-1));
        // Scrolling to the newest message must not touch the process disclosures: clearing expanded
        // collapsed every step the user had opened, which read as the button "closing things".
        follow=design.iconButton("回到最新","down",v->{userScrolling=false;list.stopScroll();c.autoFollow=true;followChanged();scrollBottom();});
        design.tone((MaterialButton)follow,Ui.SURFACE,MUTED);
        ((MaterialButton)follow).setCornerRadius(dp(22));((MaterialButton)follow).setInsetTop(0);((MaterialButton)follow).setInsetBottom(0);((MaterialButton)follow).setPadding(0,0,0,0);
        ((MaterialButton)follow).setIconSize(dp(20));
        ((MaterialButton)follow).setStrokeWidth(dp(1));((MaterialButton)follow).setStrokeColor(android.content.res.ColorStateList.valueOf(Ui.LINE));follow.setElevation(dp(3));
        // Floating over the transcript, centered just above the composer like the reference app.
        // 44dp is what the circle should look like; 48dp is what a finger needs. The wrapper takes
        // the extra 2dp ring and forwards taps, so the button is unchanged visually.
        FrameLayout holder=new FrameLayout(this);
        holder.addView(follow,new FrameLayout.LayoutParams(dp(44),dp(44),Gravity.CENTER));
        holder.setContentDescription("回到最新");
        holder.setVisibility(View.GONE);
        holder.setOnClickListener(v->follow.performClick());
        followHolder=holder;followShown=false;
        FrameLayout.LayoutParams followParams=new FrameLayout.LayoutParams(dp(48),dp(48));
        followParams.gravity=Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL;followParams.bottomMargin=dp(14);
        center.addView(holder,followParams);
        // Soft fade behind the floating button so the transcript never shows through around it.
        View followFade=new View(this);
        final android.graphics.drawable.GradientDrawable fade=new android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.BOTTOM_TOP,
            new int[]{Ui.BG,0x00ffffff|(Ui.BG&0x00FFFFFF)});
        followFade.setBackground(fade);
        FrameLayout.LayoutParams fadeParams=new FrameLayout.LayoutParams(-1,dp(60));
        fadeParams.gravity=Gravity.BOTTOM;
        center.addView(followFade,fadeParams);
        // Mirror the same fade at the top edge: without it the transcript is sliced off at the
        // header's last pixel, so a line scrolling out of view looks chopped instead of dissolving.
        topFade=new View(this);
        topFade.setBackground(new android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{Ui.BG,0x00ffffff|(Ui.BG&0x00FFFFFF)}));
        topFade.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        center.addView(topFade,new FrameLayout.LayoutParams(-1,dp(40),Gravity.TOP));
        if(earlierLoading!=null)earlierLoading.bringToFront();
        if(earlierMore!=null)earlierMore.bringToFront();
        topFade.setVisibility(View.INVISIBLE);
        follow.bringToFront();
        list.addOnScrollListener(new RecyclerView.OnScrollListener(){
            @Override public void onScrollStateChanged(RecyclerView v,int state){
                if(state==RecyclerView.SCROLL_STATE_DRAGGING){userScrolling=true;followChanged();}
                else if(state==RecyclerView.SCROLL_STATE_IDLE&&userScrolling){userScrolling=false;followChanged();}
            }
            @Override public void onScrolled(RecyclerView v,int dx,int dy){
                // One rule for both directions, checked against real geometry: moving away from the
                // bottom stops auto-scroll, arriving at the bottom re-arms it. The old version keyed
                // off "did the user drag" and a follow flag, so a stale flag kept the button on
                // screen even when nothing was below the fold.
                syncTopFade();
                boolean below=v.canScrollVertically(1);
                if(below&&dy<0&&c.autoFollow)c.pauseFollow();
                // Re-arming at the bottom must respect the setting; otherwise turning the
                // "auto follow" toggle off would silently switch itself back on on scroll.
                else if(!below&&!c.autoFollow&&appPrefs().autoFollow()){c.autoFollow=true;adapter.followProcessDetails(v);}
                if(dy<0&&v.getLayoutManager() instanceof LinearLayoutManager lm&&lm.findFirstVisibleItemPosition()<=1)loadEarlierRows();
                followChanged();syncEarlierHint();
            }
        });
        approvalBox=column();ScrollView approvalScroll=new ScrollView(this);approvalScroll.addView(approvalBox);
        approvalScroll.setOnHierarchyChangeListener(null);
        attachmentBox=column();
        queueBox=column();
        LinearLayout composer=column();composer.setPadding(dp(8),dp(4),dp(8),dp(6));composer.setBackground(design.shape(Ui.SURFACE,26,Ui.LINE));
        input=field("发送消息…",c.draft);input.setSingleLine(false);input.setMinLines(1);input.setMaxLines(5);input.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE|android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);input.setBackgroundColor(Color.TRANSPARENT);input.setTextSize(14);input.setPadding(dp(12),dp(10),dp(12),dp(6));composer.addView(input);
        input.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int n,int f){}public void onTextChanged(CharSequence s,int st,int before,int count){if(!syncing){c.draft=s.toString();updateSend();updateSlashPanel(s.toString());}}public void afterTextChanged(Editable e){}});
        input.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,orr,ob)->{
            if(slashPopup!=null&&slashPopup.isShowing()&&(l!=ol||t!=ot||r!=orr||b!=ob))
                slashPopup.update(input,0,-(input.getHeight()+slashPopup.getHeight()+dp(8)),slashPopup.getWidth(),slashPopup.getHeight());
        });
        input.setOnKeyListener((v,keyCode,event)->{
            if(keyCode==android.view.KeyEvent.KEYCODE_ENTER && event.getAction()==android.view.KeyEvent.ACTION_DOWN && !event.isShiftPressed()){
                // Hardware keyboards deliver a KeyEvent; soft keyboards usually do not.
                if(appPrefs().enterSend()){requestSend();return true;}
            }
            return false;
        });
        input.setOnEditorActionListener((v,actionId,event)->{
            // Soft IMEs report the send/enter action here instead of through setOnKeyListener.
            boolean action=actionId==android.view.KeyEvent.KEYCODE_ENTER
                || actionId==android.view.inputmethod.EditorInfo.IME_ACTION_SEND
                || actionId==android.view.inputmethod.EditorInfo.IME_ACTION_DONE;
            if(action && appPrefs().enterSend()){requestSend();return true;}
            return false;
        });
        LinearLayout modes=row();
        HorizontalScrollView modeScroll=new HorizontalScrollView(this);modeScroll.setHorizontalScrollBarEnabled(false);modeScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout modeRow=row();modeScroll.addView(modeRow);
        // All four mode controls share one visual language: soft pill, 11sp, 26dp of painted
        // height inside a 48dp touch target (see Ui.modeChip).
        loopButton=design.modeChip("Loop","loop",v->loopModes());modeRow.addView(loopButton,new LinearLayout.LayoutParams(-2,dp(48)));design.gapRow(modeRow,6);
        modelButton=design.modeChip(currentModelLabel(),"chevron",v->thinking());modelButton.setContentDescription("思考强度与模型");modeRow.addView(modelButton,new LinearLayout.LayoutParams(-2,dp(48)));design.gapRow(modeRow,6);
        levelButton=design.modeChip("自动","shield",v->approvalModes());modeRow.addView(levelButton,new LinearLayout.LayoutParams(-2,dp(48)));
        modes.addView(modeScroll,new LinearLayout.LayoutParams(0,dp(48),1));
        usageBadge=new ImageView(this);usageBadge.setContentDescription("上下文用量");usageBadge.setImageDrawable(new Ui.UsageBadge(0,0,false));usageSignature="";usageDrawable=null;
        LinearLayout badgeTap=row();badgeTap.setPadding(dp(7),0,dp(7),0);badgeTap.addView(usageBadge,new LinearLayout.LayoutParams(dp(24),dp(24)));
        badgeTap.setOnClickListener(v->contextUsage());badgeTap.setContentDescription("上下文用量");modes.addView(badgeTap,new LinearLayout.LayoutParams(-2,dp(48)));
        LinearLayout tools=row();tools.addView(design.iconButton("添加附件","plus",v->pickFiles()));
        optimizeButton=design.iconButton("优化当前提示词","spark",v->promptOptimize());
        // Icon-only action: accent when there is a draft to optimize, muted gray and disabled when empty.
        // Ui.Glyph paints with its own color instead of honoring MaterialButton's icon tint, so
        // updateSend swaps the drawable color explicitly.
        optimizeButton.setText("");
        optimizeButton.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.TRANSPARENT));
        optimizeButton.setRippleColor(android.content.res.ColorStateList.valueOf(0x18326450));
        optimizeButton.setIconSize(dp(20));
        ((MaterialButton)optimizeButton).setIcon(new Ui.Glyph("spark",Ui.MUTED));
        optimizeButton.setVisibility(c!=null&&c.promptOptimizerInstalled?View.VISIBLE:View.GONE);
        tools.addView(optimizeButton,new LinearLayout.LayoutParams(dp(48),dp(48)));
        // 输入框旁的“展开”把草稿带到全屏编辑器，长消息不必在四行里挤着写。
        tools.addView(design.iconButton("全屏输入","expand",v->fullscreenInput()));
        tools.addView(new View(this),new LinearLayout.LayoutParams(0,1,1));
        send=design.iconButton("发送","arrow",v->{
            // While a turn runs the button doubles as stop: with a draft it steers, empty it stops.
            if(c.running && c.draft.isBlank() && c.attachments.isEmpty()){c.stop();return;}
            requestSend();
        });
        MaterialButton sendButton=(MaterialButton)send;
        // Composer palette: a soft CHIP_BG disc with a readable muted arrow when idle, flipping to
        // the filled accent disc only when there is something to send (or a run to stop).
        sendButton.setBackgroundTintList(new android.content.res.ColorStateList(
            new int[][]{new int[]{-android.R.attr.state_enabled},new int[]{}},
            new int[]{Ui.CHIP_BG,ACCENT}));
        android.content.res.ColorStateList sendFg=new android.content.res.ColorStateList(
            new int[][]{new int[]{-android.R.attr.state_enabled},new int[]{}},
            new int[]{Ui.MUTED,Ui.onAccent()});
        sendButton.setIconTint(sendFg);sendButton.setTextColor(sendFg);
        sendButton.setRippleColor(android.content.res.ColorStateList.valueOf(0x18326450));
        sendButton.setMinHeight(dp(40));sendButton.setMinimumHeight(dp(40));sendButton.setCornerRadius(dp(20));
        sendButton.setInsetTop(0);sendButton.setInsetBottom(0);sendButton.setPadding(0,0,0,0);sendButton.setIconSize(dp(16));sendButton.setElevation(dp(1));
        tools.addView(send,new LinearLayout.LayoutParams(dp(40),dp(40)));composer.addView(tools);
        // Landscape/tablet: the composer moves to a side column so the transcript gets the full
        // height. The side keeps approvals and attachments above a weight spacer, pinning the
        // composer to the bottom edge like a chat dock.
        android.util.DisplayMetrics metrics=getResources().getDisplayMetrics();
        boolean wide=metrics.widthPixels>metrics.heightPixels&&metrics.widthPixels>=dp(600);
        builtOrientation=getResources().getConfiguration().orientation;
        if(wide){
            LinearLayout body=row();
            body.addView(center,new LinearLayout.LayoutParams(0,-1,1));
            LinearLayout side=column();
            side.setPadding(dp(6),0,dp(6),0);
            side.addView(approvalScroll,new LinearLayout.LayoutParams(-1,-2));
            side.addView(attachmentBox,new LinearLayout.LayoutParams(-1,-2));
            side.addView(queueBox,new LinearLayout.LayoutParams(-1,-2));
            side.addView(new View(this),new LinearLayout.LayoutParams(0,1,1));
            side.addView(modes,new LinearLayout.LayoutParams(-1,-2));
            side.addView(composer,new LinearLayout.LayoutParams(-1,-2));
            int sideWidth=Math.min(dp(420),Math.round(metrics.widthPixels*0.42f));
            body.addView(side,new LinearLayout.LayoutParams(sideWidth,-1));
            page.addView(body,new LinearLayout.LayoutParams(-1,0,1));
        }else{
            page.addView(center,new LinearLayout.LayoutParams(-1,0,1));
            page.addView(approvalScroll,new LinearLayout.LayoutParams(-1,-2));
            page.addView(attachmentBox,new LinearLayout.LayoutParams(-1,-2));
            page.addView(queueBox,new LinearLayout.LayoutParams(-1,-2));
            page.addView(modes,new LinearLayout.LayoutParams(-1,-2));
            page.addView(composer,new LinearLayout.LayoutParams(-1,-2));
        }
        changed();
        chatFirstPaintDone=true;
        // No push (cold start / launch into chat): there is no end callback to release the gate.
        if(!transitionRunning){deferFirstChatPaint=false;updateStatus();}
        if(listState!=null){list.getLayoutManager().onRestoreInstanceState(listState);listState=null;}
        chatPage=page;chatPageId=openingChat;chatPageAccount=c.accountId;
    }
    /**
     * The top fade only matters when content is actually scrolled under the header; at the very top
     * of the transcript it would dim the first line for no reason.
     */
    private void syncTopFade(){
        if(topFade==null||list==null||!"chat".equals(screen))return;
        int want=list.canScrollVertically(-1)?View.VISIBLE:View.INVISIBLE;
        if(topFade.getVisibility()!=want)topFade.setVisibility(want);
    }
    private void showHome(){
        screen="home";lastRowsKey=0;
        // Leaving a conversation counts as reading it: remember its latest update so the list dot
        // clears on this very frame.
        if(c.chat!=null){markSeen(c.chat);homeSignature="";}appPrefs().lastScreen("home");applyKeepScreenOn();dismissSlash();slashPopup=null;slashScroll=null;slashList=null;slashCatalogRequested=false;homeError=false;homeMessage="";
        // The list is about to be dropped; take its queued work with it so nothing can run against
        // a half-torn-down chat view, and so the guard flag cannot stay latched for the next chat.
        if(list!=null)list.removeCallbacks(null);
        tailScrollQueued=false;
        ((android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(getWindow().getDecorView().getWindowToken(),0);
        // Reattach the existing home tree instead of rebuilding 48 rows, the search box and the
        // pills; adapter, scroll position and query survive a trip into a conversation.
        if(homePage!=null&&homePageAccount.equals(c.accountId)){
            setRoot(homePage);if(drawer!=null)drawer.setDrawerLockMode(DrawerLayout.LOCK_MODE_UNLOCKED);
            updateHomeHeader();updateStatus();refreshInboxUnread();
            // Rebuilding the list inside the pop transition made the cached home page hitch for
            // one frame. It already has the rows from the last visit; repaint after the slide.
            if(transitionRunning)ui.postDelayed(()->{if("home".equals(screen))renderHomeRows();},440);
            else renderHomeRows();
            long now=android.os.SystemClock.uptimeMillis();
            if(c.agents.length()>0&&now-homeRefreshedAt>5000){homeRefreshedAt=now;loadHomeChats();}
            if(now-homeGroupsRefreshedAt>5000){homeGroupsRefreshedAt=now;c.refreshChatGroups();}
            scheduleChatPrefetch();
            return;
        }
        homeSignature="";homeRowsKey="";
        LinearLayout page=column();setRoot(page);
        if(drawer!=null)drawer.setDrawerLockMode(DrawerLayout.LOCK_MODE_UNLOCKED);
        LinearLayout top=row();top.setClipChildren(false);top.setClipToPadding(false);top.setPadding(0,dp(4),0,dp(4));
        top.addView(design.topCircleButton("打开侧边栏","menu",false,44,20,v->openDrawer()));
        // The account name used to sit here; the agent picker is the thing worth one tap, so it
        // takes that slot and the account moves fully into the drawer.
        homeWorkspacePill=design.agentSwitcher(agentName(),v->agents(v));
        // Reserve room for menu/inbox/plus first; a long agent name must never push the composer
        // button off screen (it used to).
        int fixed=dp(180);
        homeWorkspacePill.setMaxWidth(Math.max(dp(88),getResources().getDisplayMetrics().widthPixels-fixed));
        homeWorkspacePill.setContentDescription("切换智能体");
        LinearLayout.LayoutParams agentParams=new LinearLayout.LayoutParams(-2,dp(44));agentParams.leftMargin=dp(4);
        top.addView(homeWorkspacePill,agentParams);
        top.addView(new View(this),new LinearLayout.LayoutParams(0,1,1));
        FrameLayout inboxBox=new FrameLayout(this);
        inboxBox.addView(design.topCircleButton("收件箱","inbox",false,44,20,v->openInbox()),new FrameLayout.LayoutParams(dp(44),dp(44)));
        inboxDot=new View(this);inboxDot.setBackground(design.shape(Ui.DANGER,99,0));
        FrameLayout.LayoutParams dotParams=new FrameLayout.LayoutParams(dp(8),dp(8),Gravity.TOP|Gravity.END);
        dotParams.topMargin=dp(8);dotParams.rightMargin=dp(8);
        inboxBox.addView(inboxDot,dotParams);inboxDot.setVisibility(View.GONE);
        top.addView(inboxBox,new LinearLayout.LayoutParams(dp(44),dp(44)));
        LinearLayout.LayoutParams plusParams=new LinearLayout.LayoutParams(dp(44),dp(44));plusParams.leftMargin=dp(6);
        top.addView(design.topCircleButton("新建对话","plus",false,44,20,v->confirmNewChat()),plusParams);page.addView(top,new LinearLayout.LayoutParams(-1,dp(64)));
        HorizontalScrollView pills=new FadeScrollView(this,Ui.BG,dp(30));pills.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout selectors=row();pills.addView(selectors);
        homeAllPill=design.pill("全部",null,!c.archived,v->setHomeArchived(false));selectors.addView(homeAllPill);
        homeArchivedPill=design.pill("已归档",null,c.archived,v->setHomeArchived(true));LinearLayout.LayoutParams archivedParams=new LinearLayout.LayoutParams(-2,dp(32));archivedParams.leftMargin=dp(8);selectors.addView(homeArchivedPill,archivedParams);
        // Search moved out of its own toggle button and into the empty space right of the tabs;
        // the button it used to live in now opens the inbox.
        homeSearch=field("","");homeSearch.setTextSize(12);homeSearch.setSingleLine(true);
        // Compact filters: 32dp pills and search share the same 16dp radius.
        homeSearch.setBackground(design.shape(Ui.SURFACE,16,Ui.LINE));
        // 52dp of vertical padding inside a 40dp row clipped the text; centre it instead.
        homeSearch.setPadding(dp(14),0,dp(14),0);homeSearch.setGravity(Gravity.CENTER_VERTICAL);
        homeSearch.setMinHeight(0);homeSearch.setMinimumHeight(0);
        homeSearch.setCompoundDrawablePadding(dp(8));
        Ui.Glyph searchIcon=new Ui.Glyph("search",Ui.MUTED);
        searchIcon.setBounds(0,0,dp(14),dp(14));
        homeSearch.setCompoundDrawables(searchIcon,null,null,null);
        // Hint is a sibling label because EditText draws the caret on top of its own hint, which
        // made the first character look shaved off the moment the field got focus.
        TextView searchHint=text("搜索会话",12,MUTED);
        searchHint.setGravity(Gravity.CENTER_VERTICAL);
        searchHint.setPadding(Math.max(homeSearch.getCompoundPaddingLeft(),dp(38)),0,dp(14),0);
        searchHint.setClickable(false);searchHint.setFocusable(false);
        homeSearch.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int f){}
            public void afterTextChanged(Editable e){}
            public void onTextChanged(CharSequence s,int a,int b,int n){searchHint.setVisibility(s.length()==0?View.VISIBLE:View.GONE);homeSignature="";renderHomeRows();}
        });
        FrameLayout searchBox=new FrameLayout(this);
        searchBox.addView(homeSearch,new FrameLayout.LayoutParams(-1,-1));
        searchBox.addView(searchHint,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout tabs=row();tabs.setGravity(Gravity.CENTER_VERTICAL);
        tabs.addView(pills,new LinearLayout.LayoutParams(-2,dp(36)));
        LinearLayout.LayoutParams searchParams=new LinearLayout.LayoutParams(0,dp(32),1);searchParams.leftMargin=dp(8);
        tabs.addView(searchBox,searchParams);
        LinearLayout.LayoutParams pillsParams=new LinearLayout.LayoutParams(-1,dp(36));pillsParams.topMargin=dp(2);page.addView(tabs,pillsParams);
        addStatusBanner(page);
        FrameLayout center=new FrameLayout(this);
        homeList=new ListView(this);homeList.setDivider(null);homeList.setDividerHeight(0);homeList.setVerticalScrollBarEnabled(false);homeList.setPadding(0,dp(2),0,dp(20));homeList.setClipToPadding(false);homeList.setSelector(design.ripple(Ui.SOFT,12));
        homeAdapter=new HomeAdapter();homeList.setAdapter(homeAdapter);
        homeEmpty=homeEmptyView();
        // 下拉刷新只包住会话列表：空态也一起下滑，手势在列表顶部时才会被接管。
        homeRefresh=new PullToRefreshLayout(this);
        homeRefresh.addView(homeList,new FrameLayout.LayoutParams(-1,-1));
        homeRefresh.addView(homeEmpty,new FrameLayout.LayoutParams(-1,-1));
        homeRefresh.setTarget(homeList);
        homeRefresh.setOnRefresh(()->{homeError=false;homeMessage="";updateStatus();c.refreshChatGroups();loadHomeChats();});
        center.addView(homeRefresh,new FrameLayout.LayoutParams(-1,-1));
        page.addView(center,new LinearLayout.LayoutParams(-1,0,1));
        homeList.setOnItemClickListener((p,v,i,id)->{if(i>=0&&i<homeAdapter.rows().size()){ChatHistory.HomeRow row=homeAdapter.rows().get(i);if(row.chat!=null)openChat(row.chat);}});
        homeList.setOnItemLongClickListener((p,v,i,id)->{if(i>=0&&i<homeAdapter.rows().size()){ChatHistory.HomeRow row=homeAdapter.rows().get(i);if(row.chat!=null)chatActions(row.chat);}return true;});
        updateHomeHeader();updateStatus();refreshInboxUnread();
        // Render before the screen is attached: posting this one frame later showed the empty
        // "还没有对话" state during the back transition and read as a flash.
        renderHomeRows();
        // A cold start has no agent list yet: start() loads the catalog and chats. Asking here too
        // would race it, wiping the list and firing a second identical request.
        // Returning from a chat within a few seconds is usually a no-op; the cached list is
        // already on screen and a second request only adds work after the transition.
        long now=android.os.SystemClock.uptimeMillis();
        if(c.agents.length()>0&&now-homeRefreshedAt>5000){homeRefreshedAt=now;loadHomeChats();}
        if(now-homeGroupsRefreshedAt>5000){homeGroupsRefreshedAt=now;c.refreshChatGroups();}
        homePage=page;homePageAccount=c.accountId;
        scheduleChatPrefetch();
    }
    /** Warms the likely next chat after the home screen has settled; a miss falls back to the gate. */
    private void scheduleChatPrefetch(){
        if(prefetchScheduled)return;
        prefetchScheduled=true;
        ui.postDelayed(()->{prefetchScheduled=false;if(c!=null&&c.loggedIn&&"home".equals(screen))c.prefetchRecent();},250);
    }
    private View homeEmptyView(){
        LinearLayout box=column();box.setGravity(Gravity.CENTER);box.setPadding(dp(16),dp(16),dp(16),dp(16));
        emptyHeadline=design.heading("还没有对话",20);emptyHeadline.setGravity(Gravity.CENTER);box.addView(emptyHeadline);design.gap(box,10);
        emptyIntro=text("新建一个对话，把想法变成下一步。",12,MUTED);emptyIntro.setGravity(Gravity.CENTER);box.addView(emptyIntro);design.gap(box,18);
        emptyAction=design.button("新建对话","plus",true,v->confirmNewChat());box.addView(emptyAction,new LinearLayout.LayoutParams(dp(180),dp(52)));
        return box;
    }
    /**
     * One empty view serves three situations. "No chats at all" used to be the only copy, so the
     * archived tab and a fruitless search both landed on a screen that just looked broken.
     */
    private void updateEmptyCopy(boolean searching){
        if(emptyHeadline==null)return;
        if(searching){
            emptyHeadline.setText("没有匹配的对话");emptyIntro.setText("换个关键词试试。");
            emptyAction.setVisibility(View.GONE);return;
        }
        if(c.archived){
            emptyHeadline.setText("还没有归档的对话");emptyIntro.setText("归档的对话会出现在这里，方便以后找回。");
            emptyAction.setVisibility(View.GONE);return;
        }
        emptyHeadline.setText("还没有对话");emptyIntro.setText("新建一个对话，把想法变成下一步。");
        emptyAction.setVisibility(View.VISIBLE);
    }
    private void updateHomeHeader(){
        // Home no longer has a title view, so guarding on it silently froze the agent pill at
        // whatever it said at first render (often the raw id, before the agent list arrived).
        if(!"home".equals(screen))return;
        if(homeWorkspacePill!=null)homeWorkspacePill.setText(agentName());
        stylePill(homeAllPill,!c.archived);stylePill(homeArchivedPill,c.archived);
    }
    private void stylePill(MaterialButton button,boolean selected){
        if(button==null)return;
        if(selected){design.tone(button,Ui.TINT,ACCENT);button.setStrokeWidth(dp(1));button.setStrokeColor(android.content.res.ColorStateList.valueOf(Ui.ACCENT));}
        else{design.tone(button,Ui.SURFACE,INK);button.setStrokeWidth(dp(1));button.setStrokeColor(android.content.res.ColorStateList.valueOf(Ui.LINE));}
    }
    private void setHomeArchived(boolean archived){
        if(c.archived==archived){updateHomeHeader();return;}
        c.archived=archived;updateHomeHeader();homeSignature="";
        loadHomeChats();
    }
    private void openInbox(){startActivity(new Intent(this,InboxActivity.class));}
    /** A dot is enough: the exact number lives on the inbox page. */
    private void refreshInboxUnread(){
        if(inboxDot==null||c==null||!c.loggedIn)return;
        c.task(a->Json.object(a.call("GET","/console/inbox/events?limit=1",null)),r->{
            if(inboxDot!=null)inboxDot.setVisibility(r!=null&&r.optInt("unread_count",0)>0?View.VISIBLE:View.GONE);
        },e->{});
    }
    private void openChat(JSONObject chat){
        if(chat==null)return;
        markSeen(chat);
        // No blocking dialog while a turn runs; the controller keeps the running stream alive.
        nextTransition=1;c.open(chat);showChat();
    }
    /** Records the chat's update time so the home list can tell read from unread. */
    private void markSeen(JSONObject chat){
        if(chat==null)return;
        String id=Json.str(chat,"id"),updated=Json.str(chat,"updated_at");
        if(!id.isEmpty()&&!updated.isEmpty())appPrefs().putString("seen."+id,updated);
    }
    private void confirmNewChat(){
        nextTransition=1;c.newChat();showChat();
    }
    private void addStatusBanner(LinearLayout parent){
        statusSignature="";statusBanner=row();statusBanner.setPadding(dp(10),dp(8),dp(10),dp(8));statusBanner.setBackground(design.shape(Ui.SOFT,12,0));statusBanner.setVisibility(View.GONE);
        statusIcon=design.icon("clock",MUTED,16);statusBanner.addView(statusIcon);
        statusText=text("",11,MUTED);statusText.setMaxLines(3);LinearLayout.LayoutParams textParams=new LinearLayout.LayoutParams(0,-2,1);textParams.leftMargin=dp(8);statusBanner.addView(statusText,textParams);
        statusRetry=text("重试",11,Ui.DANGER);statusRetry.setPadding(dp(10),dp(6),dp(2),dp(6));statusRetry.setClickable(true);statusRetry.setOnClickListener(v->retryConnection());statusBanner.addView(statusRetry);
        statusSpinner=new SpinRing(this,Ui.ACCENT);statusSpinner.setVisibility(View.GONE);
        statusBanner.addView(statusSpinner,new LinearLayout.LayoutParams(dp(18),dp(18)));
        parent.addView(statusBanner,new LinearLayout.LayoutParams(-1,-2));
    }
    /**
     * Survey banner above the transcript. The plugin parks the tool call until an answer arrives,
     * so the conversation is blocked: the affordance has to be reachable without scrolling, and it
     * must not be rebuilt as part of the message list.
     */
    private void addSurveyBanner(LinearLayout parent){
        surveyBanner=column();
        LinearLayout card=row();
        card.setPadding(dp(12),dp(10),dp(12),dp(10));
        card.setBackground(design.shape(Ui.TINT,16,ACCENT));
        card.setClickable(true);card.setFocusable(true);
        FrameLayout disc=new FrameLayout(this);
        disc.setBackground(design.shape(Ui.SURFACE,18,0));
        disc.addView(design.icon("question",ACCENT,20),new FrameLayout.LayoutParams(dp(20),dp(20),Gravity.CENTER));
        card.addView(disc,new LinearLayout.LayoutParams(dp(36),dp(36)));
        LinearLayout words=column();
        LinearLayout.LayoutParams wordsParams=new LinearLayout.LayoutParams(0,-2,1);wordsParams.leftMargin=dp(10);
        words.addView(design.heading("有问卷待回答",14));
        surveyBannerSub=text("",12,MUTED);
        surveyBannerSub.setSingleLine(true);surveyBannerSub.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams subParams=new LinearLayout.LayoutParams(-1,-2);subParams.topMargin=dp(2);
        words.addView(surveyBannerSub,subParams);
        card.addView(words,wordsParams);
        TextView action=text("去回答",13,ACCENT);
        action.setTypeface(design.medium());
        action.setPadding(dp(14),dp(7),dp(14),dp(7));
        action.setBackground(design.shape(Ui.SURFACE,16,0));
        card.addView(action);
        card.setContentDescription("有问卷待回答，点击作答");
        card.setOnClickListener(v->openSurveySheet(pendingSurveyRow()));
        surveyBanner.addView(card);
        surveyBanner.setVisibility(View.GONE);
        LinearLayout.LayoutParams outer=new LinearLayout.LayoutParams(-1,-2);
        outer.setMargins(dp(12),dp(6),dp(12),dp(2));
        parent.addView(surveyBanner,outer);
    }

    /** The newest survey whose tool call is still parked, or null. */
    private Transcript.Row pendingSurveyRow(){
        if(c==null||c.transcript==null)return null;
        List<Transcript.Row> rows=c.transcript.rows();
        // changed() runs on every stream tick, so only the tail is worth walking: a survey that is
        // still parked can only be near the end of the conversation.
        int floor=Math.max(0,rows.size()-300);
        for(int i=rows.size()-1;i>=floor;i--){
            Transcript.Row row=rows.get(i);
            if(!SurveySheet.ready(row))continue;
            if(answeredSurveys.contains(SurveySheet.idOf(row)))continue;
            return row;
        }
        return null;
    }

    /** Cheap enough for every stream tick: only the visibility flip and two labels change. */
    private void updateSurveyBanner(){
        if(surveyBanner==null)return;
        Transcript.Row row=pendingSurveyRow();
        // A pending survey opens itself: both when it is just initiated and when the conversation
        // page is entered with an unanswered one still parked.
        if(row!=null&&"chat".equals(screen)&&!autoOpenedSurveys.contains(SurveySheet.idOf(row))
                &&activePanel==null&&activePopup==null){
            if(transitionRunning)ui.postDelayed(()->{if("chat".equals(screen))updateSurveyBanner();},470);
            else openSurveySheet(row);
        }
        String key=row==null?"":row.id+"/"+SurveySheet.title(row);
        if(key.equals(surveyBannerKey))return;
        surveyBannerKey=key;
        if(row==null){surveyBanner.setVisibility(View.GONE);return;}
        String name=SurveySheet.title(row);
        surveyBannerSub.setText(name.isEmpty()?"有一份问卷等待你的回答":name);
        surveyBanner.setVisibility(View.VISIBLE);
    }

    /** Opens the survey form over the conversation; the row stays in the transcript as a link. */
    void openSurveySheet(Transcript.Row row){
        if(row==null||c==null)return;
        final String id=SurveySheet.idOf(row);
        autoOpenedSurveys.add(id);
        SurveySheet.open(this,c,row,answered->{
            if(answered)answeredSurveys.add(id);
            // No key reset here: updateSurveyBanner() compares the new key (empty once the survey is
            // no longer pending) with the previous one, and clearing it first made the two equal so
            // the banner stayed on screen after a submit.
            updateSurveyBanner();
            if(adapter!=null)adapter.update(c.transcript.rows());
        });
    }

    /** Shares the panel bookkeeping, so leaving the chat closes an open survey with the rest. */
    void trackSurveySheet(BottomSheetDialog dialog){trackPanel(dialog,null);}

    /** Clears the panel slot and re-checks for another pending survey after the sheet closes. */
    void onSurveySheetDismissed(BottomSheetDialog dialog){
        if(activePanel==dialog){activePanel=null;panelRefresh=null;}
        ui.post(this::updateSurveyBanner);
    }

    /** Opens the system document picker for a survey attachment; the uri comes back to the sheet. */
    void pickSurveyAttachment(java.util.function.Consumer<android.net.Uri> callback){
        surveyAttachmentPicker=callback;
        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(intent,PICK_SURVEY);
    }

    private void loadHomeChats(){
        c.refreshChats(
            ()->{if(homeRefresh!=null)homeRefresh.setRefreshing(false);
                if("home".equals(screen)){homeError=false;homeMessage="";renderHomeRows();updateStatus();scheduleChatPrefetch();}},
            ()->{if(homeRefresh!=null)homeRefresh.setRefreshing(false);
                if("home".equals(screen)){homeError=true;homeMessage=c.status;updateStatus();}});
    }
    private void updateStatus(){
        if(statusBanner==null)return;
        boolean error;String value;
        if("home".equals(screen)){
            error=homeError;
            value=homeError?homeMessage:(c.chatsLoading&&(homeAdapter==null||homeAdapter.getCount()==0)?"正在加载对话…":"");
        }else{
            value=c.status+(c.uploads>0?" · 正在上传 "+c.uploads+" 个文件":"");
            error=c.statusError;
            // Recovery is noisy: entering a running session reconnects the stream, usually within
            // a few hundred ms. Hold the banner back until five seconds have passed.
            if(!error&&(value.contains("恢复")||value.contains("重连"))
                    &&SystemClock.elapsedRealtime()<c.reconnectVisibleAt)value="";
            // A cold open paints an in-page welcome/loading surface. Showing the strip here would
            // add a layout row at the first frame and remove it when detail lands, which is the
            // vertical jump seen during the push; keep page geometry stable until the gate flushes.
        }
        // changed() runs on every stream tick; most of these values did not move.
        int statusLevel=StatusText.level(value,error,c.uploads);
        String statusKey=value+"|"+error+"|"+statusLevel+"|"+c.uploads+"|"+deferFirstChatPaint;
        if(statusKey.equals(statusSignature))return;
        statusSignature=statusKey;
        statusText.setText(value);
        // Three semantic levels, so a dropped connection no longer looks like a routine "正在加载…":
        // failure = red, link trouble = amber (with retry), progress = a centred spinner.
        int level=statusLevel;
        boolean link=level==StatusText.LEVEL_LINK;
        boolean progress=level==StatusText.LEVEL_PROGRESS;
        int tone=level==StatusText.LEVEL_ERROR?Ui.DANGER:link?Ui.WARNING
            :progress?Ui.ACCENT:Ui.MUTED;
        String glyph=level==StatusText.LEVEL_ERROR||link?"warning":"clock";
        int background=level==StatusText.LEVEL_ERROR?Ui.DANGER_BG:link?Ui.WARNING_BG:Ui.SOFT;
        statusBanner.setGravity(progress?Gravity.CENTER:Gravity.CENTER_VERTICAL);
        statusSpinner.setVisibility(progress?View.VISIBLE:View.GONE);
        statusIcon.setVisibility(progress?View.GONE:View.VISIBLE);
        statusText.setVisibility(progress?View.GONE:View.VISIBLE);
        statusRetry.setVisibility(!progress&&(level==StatusText.LEVEL_ERROR||link)?View.VISIBLE:View.GONE);
        if(progress){
            statusBanner.setBackground(design.shape(Ui.SOFT,12,0));
            statusBanner.setContentDescription(value);
        }else{
            statusText.setTextColor(tone);
            statusIcon.setImageDrawable(new Ui.Glyph(glyph,tone));
            statusBanner.setBackground(design.shape(background,12,link?Ui.WARNING_LINE:0));
            statusBanner.setContentDescription(null);
        }
        // Link trouble and progress are worth a banner even when the older keyword list missed them
        // (e.g. "正在恢复连接…"); quiet statuses ("已连接") still stay hidden.
        // Keep link/error/progress semantics, but never let the first cold paint grow the page
        // while the push is still moving; the transition-end flush re-evaluates this.
        boolean deferBanner="chat".equals(screen)&&deferFirstChatPaint;
        statusBanner.setVisibility((level==StatusText.LEVEL_ERROR||link||progress)
            &&!deferBanner?View.VISIBLE:View.GONE);
    }
    private void retryConnection(){
        if("home".equals(screen)){
            homeError=false;homeMessage="";updateStatus();loadHomeChats();c.refreshChatGroups();return;
        }
        if(c.earlierFailed()){
            c.retryEarlier();loadingEarlier=false;showEarlierLoading(false);loadEarlierRows();return;
        }
        c.statusError=false;c.status="正在重新连接…";c.emit();
        if(c.chat!=null&&c.loggedIn){c.refreshChats(false);c.reconnect();}
        else{c.refreshCatalog();c.refreshChats(false);c.refreshChatGroups();}
        updateStatus();
    }
    /** Inputs of the last projection; without this the list was re-sorted on every stream tick. */
    private String homeRowsKey="";
    private void renderHomeRows(){
        if(homeList==null||homeAdapter==null||!"home".equals(screen))return;
        String query=homeSearch==null?"":homeSearch.getText().toString().trim().toLowerCase(Locale.ROOT);
        String key=c.chatsVersion+"/"+c.groupsVersion+"/"+c.archived+"/"+c.chatsLoading+"/"+query
            +"/"+(c.chat==null?"":Json.str(c.chat,"id"))+"/"+c.collapsedHomeSections();
        if(key.equals(homeRowsKey))return;homeRowsKey=key;
        // While searching, ignore folding: a chat inside a collapsed group must still be findable.
        Set<String> collapsed=query.isEmpty()?c.collapsedHomeSections():java.util.Collections.emptySet();
        long nowMs=System.currentTimeMillis();
        // The empty state must reflect whether the account has any chats, not whether every
        // section happens to be folded: collapsing everything used to show "还没有对话".
        boolean hasChat=false;
        if(c.chats!=null)for(int i=0;i<c.chats.length();i++)if(c.chats.optJSONObject(i)!=null){hasChat=true;break;}
        List<ChatHistory.HomeRow> rows=ChatHistory.homeRows(c.chats,c.chatGroups,nowMs,collapsed);
        List<ChatHistory.HomeRow> filtered=new ArrayList<>();
        if(query.isEmpty())filtered.addAll(rows);
        else for(ChatHistory.HomeRow row:rows)if(!row.isHeader()&&!row.isHint()&&Json.str(row.chat,"name").toLowerCase(Locale.ROOT).contains(query))filtered.add(row);
        StringBuilder signature=new StringBuilder(query).append('|').append(c.archived).append('|').append(c.chatGroups.toString()).append('|').append(c.chatsLoading).append('|').append(c.chat==null?"":Json.str(c.chat,"id")).append('|');
        for(ChatHistory.HomeRow row:rows)signature.append(row.isHeader()?row.header:row.isHint()?"hint:"+row.hint:Json.str(row.chat,"id")+"#"+Json.str(row.chat,"name")+"#"+Json.str(row.chat,"status")+"#"+Json.str(row.chat,"updated_at")+"#"+row.chat.optBoolean("pinned")).append(';');
        String next=signature.toString();if(next.equals(homeSignature))return;homeSignature=next;
        homeAdapter.submit(filtered);
        restoreHomeScroll();
        // A search with no visible matches is still a distinct empty state.
        if(!query.isEmpty()){
            boolean anyMatch=false;
            for(ChatHistory.HomeRow row:filtered)if(row.chat!=null){anyMatch=true;break;}
            hasChat=anyMatch;
        }
        boolean showEmpty=!hasChat&&!c.chatsLoading;
        if(showEmpty)updateEmptyCopy(!query.isEmpty());
        homeEmpty.setVisibility(showEmpty?View.VISIBLE:View.GONE);
        homeList.setVisibility(showEmpty?View.GONE:View.VISIBLE);
    }
    private final class HomeAdapter extends BaseAdapter {
        private List<ChatHistory.HomeRow> rows=new ArrayList<>();
        List<ChatHistory.HomeRow> rows(){return rows;}
        void submit(List<ChatHistory.HomeRow> next){rows=next;notifyDataSetChanged();}
        @Override public int getCount(){return rows.size();}
        @Override public Object getItem(int position){return rows.get(position);}
        @Override public long getItemId(int position){return position;}
        @Override public int getViewTypeCount(){return 3;}
        @Override public int getItemViewType(int position){ChatHistory.HomeRow row=rows.get(position);return row.isHeader()?0:row.isHint()?2:1;}
        @Override public boolean isEnabled(int position){ChatHistory.HomeRow row=rows.get(position);return !row.isHeader()&&!row.isHint();}
        @Override public View getView(int position,View convert,ViewGroup parent){
            ChatHistory.HomeRow entry=rows.get(position);
            if(entry.isHeader()){
                LinearLayout header=row();header.setPadding(dp(4),dp(17),dp(4),dp(6));
                header.setMinimumHeight(dp(42));header.setBackground(design.ripple(BG,12));
                header.addView(design.icon(entry.icon==null?"chat":entry.icon,MUTED,18));
                TextView label=design.heading(entry.header,13);label.setPadding(dp(8),0,0,0);header.addView(label);
                boolean folded=c.collapsedHomeSections().contains(entry.sectionKey);
                ImageView chev=design.icon(folded?"right":"chevronDown",MUTED,16);
                chev.setPadding(dp(6),0,0,0);header.addView(chev);
                header.setContentDescription("分组："+entry.header+(folded?"，已收起，点击展开":"，点击收起"));
                final String key=entry.sectionKey;final boolean wasFolded=folded;
                header.setOnClickListener(v->{
                    c.toggleHomeSection(key,!wasFolded);
                    homeSignature="";
                    renderHomeRows();
                });
                return header;
            }
            if(entry.isHint()){TextView empty=text(entry.hint,11,MUTED);empty.setPadding(dp(30),dp(2),dp(4),dp(10));return empty;}
            JSONObject chat=entry.chat;boolean running=Json.str(chat,"status").equals("running");
            boolean current=c.chat!=null&&Json.str(c.chat,"id").equals(Json.str(chat,"id"));
            String chatId=Json.str(chat,"id"),chatUpdated=Json.str(chat,"updated_at");
            // Unread mirrors the desktop list's dot: green when the chat advanced past the last
            // time it was opened, grey otherwise. A chat we have never observed gets its baseline
            // recorded here, so installing this build does not light up every row at once.
            String seen=appPrefs().string("seen."+chatId,"");
            if(seen.isEmpty()&&!chatUpdated.isEmpty()){appPrefs().putString("seen."+chatId,chatUpdated);seen=chatUpdated;}
            boolean unread=!current&&!chatUpdated.isEmpty()&&!chatUpdated.equals(seen);
            // Scrolling a 48-row list used to allocate a whole view tree per pixel-row. Recycle
            // the row and only swap the text/visibility that actually changed.
            HomeHolder h=convert instanceof LinearLayout && convert.getTag() instanceof HomeHolder
                ?(HomeHolder)convert.getTag():null;
            if(h==null){
                LinearLayout item=column();item.setBackground(design.ripple(BG,12));
                int vpad=Math.round(design.spacing(10)*getResources().getDisplayMetrics().density);
                LinearLayout content=row();content.setPadding(dp(4),vpad,dp(4),vpad);
                LinearLayout words=column();LinearLayout first=row();first.setGravity(Gravity.CENTER_VERTICAL);
                // Dot leads the name, like the desktop session list.
                View dot=new View(MainActivity.this);dot.setBackground(design.shape(Ui.LINE,4,0));
                LinearLayout.LayoutParams dotParams=new LinearLayout.LayoutParams(dp(8),dp(8));dotParams.rightMargin=dp(8);first.addView(dot,dotParams);
                TextView name=design.heading("",14);name.setMaxLines(1);name.setEllipsize(TextUtils.TruncateAt.END);first.addView(name,new LinearLayout.LayoutParams(0,-2,1));
                LinearLayout pinChip=column();
                pinChip.addView(design.icon("pin",Ui.ACCENT,14));
                LinearLayout.LayoutParams pinParams=new LinearLayout.LayoutParams(dp(22),dp(22));pinParams.leftMargin=dp(6);first.addView(pinChip,pinParams);
                words.addView(first);design.gap(words,4);
                TextView detail=text("",11,MUTED);detail.setMaxLines(1);detail.setEllipsize(TextUtils.TruncateAt.END);words.addView(detail);
                content.addView(words,new LinearLayout.LayoutParams(0,-2,1));
                item.addView(content,new LinearLayout.LayoutParams(-1,-2));
                View divider=new FadeDivider(MainActivity.this);
                LinearLayout.LayoutParams dividerParams=new LinearLayout.LayoutParams(-1,dp(1));
                dividerParams.leftMargin=dp(16);dividerParams.rightMargin=dp(16);
                item.addView(divider,dividerParams);
                h=new HomeHolder(item,name,pinChip,dot,detail,divider);item.setTag(h);
            }
            h.name.setText(Json.str(chat,"name","New Chat"));
            h.pin.setVisibility(chat.optBoolean("pinned")?View.VISIBLE:View.GONE);
            h.pin.setContentDescription("已置顶");
            // Running wins over unread: a chat that is still generating must look active (accent)
            // even though its updated_at also makes it "unread"; green is reserved for finished
            // replies you have not opened yet.
            String dotState=running?"running":unread?"unread":"idle";
            if(!dotState.equals(h.dotState)){
                h.dotState=dotState;
                h.dot.setBackground(design.shape(running?ACCENT:unread?Ui.SUCCESS:Ui.LINE,4,0));
            }
            h.dot.setVisibility(View.VISIBLE);
            h.detail.setText(ChatHistory.displayTime(chat)+(running?" · 运行中":""));
            h.item.setOnClickListener(v->openChat(chat));
            h.item.setOnLongClickListener(v->{chatActions(chat);return true;});
            h.divider.setVisibility(position+1<rows.size()&&rows.get(position+1).chat!=null?View.VISIBLE:View.INVISIBLE);
            h.item.setClickable(true);h.item.setFocusable(true);
            h.item.setContentDescription(Json.str(chat,"name","New Chat")+(running?"，运行中":"")+(current?"，当前对话":"")+"，长按管理");
            return h.item;
        }
    }
    private static final class HomeHolder {
        final LinearLayout item;final TextView name,detail;final View pin,dot,divider;
        String dotState="";
        HomeHolder(LinearLayout item,TextView name,View pin,View dot,TextView detail,View divider){
            this.item=item;this.name=name;this.pin=pin;this.dot=dot;this.detail=detail;this.divider=divider;
        }
    }
    /** Soft conversation separator: symmetric margins and both ends dissolve into the page. */
    private static final class FadeDivider extends View {
        private final Paint paint=new Paint();
        FadeDivider(Context context){super(context);}
        @Override protected void onSizeChanged(int w,int h,int oldw,int oldh){
            int color=Ui.HAIRLINE,edge=color&0x00ffffff;
            paint.setShader(new LinearGradient(0,0,w,0,new int[]{edge,color,color,edge},
                new float[]{0f,0.14f,0.86f,1f},Shader.TileMode.CLAMP));
        }
        @Override protected void onDraw(Canvas canvas){
            canvas.drawRect(0,0,getWidth(),getHeight(),paint);
        }
    }
    /** Existing chats with a warm cache never show this, so do not pay for its cards up front. */
    private void ensureChatLoading(){
        if(chatLoading!=null||!(empty instanceof FrameLayout box))return;
        chatLoading=column();chatLoading.setGravity(Gravity.CENTER);
        chatLoading.addView(new SpinRing(this,Ui.ACCENT),new LinearLayout.LayoutParams(dp(32),dp(32)));
        chatLoading.setContentDescription("正在加载会话");
        box.addView(chatLoading,new FrameLayout.LayoutParams(-1,-1));chatLoading.bringToFront();
    }
    private void ensureWelcome(){
        if(welcomeBuilt||!(empty instanceof FrameLayout box))return;
        welcomeBuilt=true;welcomeView=welcome();box.addView(welcomeView,new FrameLayout.LayoutParams(-1,-1));
        if(chatLoading!=null)chatLoading.bringToFront();
    }
    private View welcome(){
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setVerticalScrollBarEnabled(false);LinearLayout content=column();content.setGravity(Gravity.TOP);content.setPadding(dp(4),dp(22),dp(4),dp(20));scroll.addView(content);
        TextView headline=design.heading("有什么想聊的？",24);content.addView(headline);design.gap(content,8);TextView intro=text("一起理清思路，把想法变成下一步。",13,MUTED);intro.setLineSpacing(dp(4),1);content.addView(intro);design.gap(content,24);
        LinearLayout recommendations=row();recommendations.addView(design.icon("spark",MUTED,17));TextView caption=text("试着问问",12,MUTED);LinearLayout.LayoutParams captionParams=new LinearLayout.LayoutParams(0,-2,1);captionParams.leftMargin=dp(8);recommendations.addView(caption,captionParams);recommendations.addView(design.iconButton("换一组提示词","loop",v->{c.refreshWelcomePrompts();renderPrompts();}));content.addView(recommendations);
        promptCards=column();content.addView(promptCards);displayedPrompts=null;renderPrompts();
        final int[] layoutMode={-1};scroll.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{int mode=b-t<dp(240)?2:b-t<dp(390)?1:0;if(layoutMode[0]==mode)return;layoutMode[0]=mode;
            content.getChildAt(0).setVisibility(mode==2?View.GONE:View.VISIBLE);content.getChildAt(1).setVisibility(mode==2?View.GONE:View.VISIBLE);
            content.setPadding(dp(4),dp(mode==0?28:16),dp(4),dp(mode==0?24:16));headline.setTextSize(mode==2?18:mode==1?22:24);
        });return scroll;
    }
    private void renderPrompts(){
        if(promptCards==null||displayedPrompts==c.welcomePrompts)return;displayedPrompts=c.welcomePrompts;promptCards.removeAllViews();
        for(int i=0;i<displayedPrompts.size();i++){
            WelcomePrompts.Prompt prompt=displayedPrompts.get(i);
            LinearLayout item=row();item.setPadding(dp(2),dp(11),dp(8),dp(11));item.setBackground(design.ripple(BG,12));
            LinearLayout words=column();words.addView(design.heading(prompt.title(),14));design.gap(words,4);
            TextView summary=text(prompt.text(),12,MUTED);summary.setMaxLines(2);summary.setEllipsize(TextUtils.TruncateAt.END);summary.setLineSpacing(dp(3),1);words.addView(summary);
            item.addView(words,new LinearLayout.LayoutParams(0,-2,1));item.addView(design.icon("right",MUTED,16));
            item.setContentDescription("推荐提问："+prompt.title()+"，点击填入输入框");item.setOnClickListener(v->{c.usePrompt(prompt);input.requestFocus();notice("已填入输入框");});item.setFocusable(true);
            promptCards.addView(item,new LinearLayout.LayoutParams(-1,-2));
            if(i<displayedPrompts.size()-1){View line=new View(this);line.setBackgroundColor(Ui.LINE);LinearLayout.LayoutParams lineParams=new LinearLayout.LayoutParams(-1,dp(1));lineParams.leftMargin=dp(2);lineParams.rightMargin=dp(2);promptCards.addView(line,lineParams);}
        }
    }
    @Override public void changed(){
        if(pagingScope!=c.scope()){pagingScope=c.scope();loadingEarlier=false;showEarlierLoading(false);}
        if(promptOptimizeBusy&&promptOptimizeScope!=c.scope()){releasePromptOptimize();promptOptimizeBusy=false;updateSend();}
        refreshProcessSheetLive();
        if((activePanel!=null||activePopup!=null)&&panelScope!=c.scope()){if(activePanel!=null)activePanel.dismiss();if(activePopup!=null)activePopup.dismiss();}
        else if(panelRefresh!=null)panelRefresh.run();
        if(screen.equals("login")){
            if(c.loggedIn && c.signIns!=connectFrom){showHome();return;}
            if(status!=null){status.setText(loginStatus());status.setTextColor(c.statusError?Ui.DANGER:MUTED);}return;
        }
        if(!c.loggedIn){showLogin(c.accountId);return;}
        if(screen.equals("home")){updateHomeHeader();updateStatus();renderHomeRows();return;}
        if(!screen.equals("chat"))return;
        if(transitionRunning&&deferFirstChatPaint&&chatFirstPaintDone){pendingChatPaint=true;return;}
        String header=c.chat==null?"QwenPaw":Json.str(c.chat,"name","新对话");
        if(!title.getText().toString().equals(header)){title.setText(header);titleBox.setContentDescription(header+"，点击打开对话操作");}
        updateStatus();updateSurveyBanner();String modelLabel=currentModelLabel();if(!modelButton.getText().toString().equals(modelLabel))modelButton.setText(modelLabel);
        boolean modelLocked=c.running||c.busy||c.thinkingLoading;modelButton.setEnabled(!modelLocked);
        // The chip icon mirrors the active Loop mode, matching what the Loop panel shows.
        String loopLabel=loopShortName(c.selectedLoop);
        if(!loopButton.getText().toString().equals(loopLabel)){loopButton.setText(loopLabel);loopButton.setIcon(new Ui.Glyph(loopGlyph(c.selectedLoop),INK));}
        loopButton.setContentDescription("Loop · "+loopName(c.selectedLoop));
        int levelTint=levelAccent(c.approvalLevel);String levelLabel=levelShort(c.approvalLevel);
        if(!levelButton.getText().toString().equals(levelLabel)){levelButton.setText(levelLabel);design.tone((MaterialButton)levelButton,Ui.CHIP_BG,INK);((MaterialButton)levelButton).setIcon(new Ui.Glyph(levelGlyph(c.approvalLevel),levelTint));}
        levelButton.setContentDescription("审批模式 · "+levelName(c.approvalLevel));
        updateUsage();updateSend();
        if(!input.getText().toString().equals(c.draft)){syncing=true;input.setText(c.draft);input.setSelection(input.length());syncing=false;}
        updateSlashPanel(input.getText().toString());
        int rowsKey=(c.transcript.revision()*31+(c.running?1:0))*31+c.expanded.hashCode();
        rowsKey=rowsKey*31+(c.loadingDetail()?1:0);
        rowsKey=rowsKey*31+c.transcript.error.hashCode();
        if(rowsKey!=lastRowsKey){
            // Streaming revisions arrive faster than a full rebuild; coalesce to ~11 fps so the
            // main thread has room to scroll and finish the entry transition.
            long now=android.os.SystemClock.uptimeMillis();
            if(lastRowsKey!=0&&now-lastChatPaint<90){
                if(!rowsPending){rowsPending=true;list.postDelayed(()->{rowsPending=false;if("chat".equals(screen))changed();},90);}
                return;
            }
            boolean firstPaint=lastRowsKey==0;
            lastRowsKey=rowsKey;
            List<Transcript.Row> rows=c.transcript.rows();
            adapter.update(rows);
            // Anchor the first layout at the tail: otherwise the list lays the top of its 80-row
            // window out, then scrollBottom() makes it do the tail a second time.
            if(firstPaint&&c.autoFollow&&adapter.getItemCount()>0)list.scrollToPosition(adapter.getItemCount()-1);
            boolean loadingChat=rows.isEmpty()&&c.loadingDetail();
            if(loadingChat){
                ensureChatLoading();chatLoading.setVisibility(View.VISIBLE);chatLoading.bringToFront();
                if(welcomeView!=null)welcomeView.setVisibility(View.GONE);
            }else{
                if(chatLoading!=null)chatLoading.setVisibility(View.GONE);
                if(rows.isEmpty()){ensureWelcome();if(welcomeView!=null)welcomeView.setVisibility(View.VISIBLE);}
            }
            empty.setVisibility(rows.isEmpty()?View.VISIBLE:View.GONE);
            c.rememberRows(rows);
            lastChatPaint=android.os.SystemClock.uptimeMillis();
        }
        renderPrompts();renderAttachments();renderQueue();renderApprovals();followChanged();syncEarlierHint();if(c.autoFollow)scrollBottom();
    }
    /** Single send entry point for button, hardware Enter and soft IME action. */
    private void requestSend(){
        if(c==null||c.stopping())return;
        boolean input=!c.draft.isBlank()||!c.attachments.isEmpty();
        if(c.running){
            if(!input)return;
            // 追发：消息进入当前运行中的回合，智能体下一步就能看到。
            if(appPrefs().sendConfirm()) confirm("追发到当前任务？","消息会追加到正在执行的回合，智能体下一步就能看到。","追发",()->c.send());
            else c.send();
            return;
        }
        if(appPrefs().sendConfirm() && !c.draft.trim().isEmpty())
            confirm("发送消息？","确认后发送给当前智能体。","发送",()->c.send());
        else c.send();
    }

    private void updateSend(){
        if(send==null)return;
        boolean input=!c.draft.isBlank()||!c.attachments.isEmpty();
        boolean stopMode=c.running&&!input;
        send.setContentDescription(c.stopping()?"正在停止":stopMode?"停止":c.running?"追发到当前任务":"发送");
        ((MaterialButton)send).setIcon(new Ui.Glyph(stopMode?"stop":"arrow",Ui.onAccent()));
        send.setEnabled(!c.stopping() && (stopMode || (!c.busy && c.uploads==0 && input)));
        if(optimizeButton!=null){
            boolean show=c!=null&&c.promptOptimizerInstalled;
            optimizeButton.setVisibility(show?View.VISIBLE:View.GONE);
            boolean canOptimize=show && !promptOptimizeBusy && !c.running && !c.stopping() && !c.busy && c.uploads==0 && !c.draft.isBlank();
            optimizeButton.setEnabled(canOptimize);
            ((MaterialButton)optimizeButton).setIcon(new Ui.Glyph("spark",canOptimize?ACCENT:Ui.MUTED));
        }
    }
    /** Retries a failed user message; the bubble flips back to "发送中" immediately. */
    public void retrySend(Transcript.Row row){
        if(row==null||row.messageId.isEmpty())return;
        if(c.running||c.busy){notice("请等待当前任务结束");return;}
        c.retry(row.messageId);
    }
    /**
     * The floating "jump to latest" button appears only while something is actually below the fold.
     *
     * <p>Deriving it from the follow flag alone was the bug behind a button that never went away:
     * the flag could disagree with the scroll position, and nothing ever recomputed the view. The
     * scroll position is now the sole authority, so the button hides the moment the list reaches
     * the bottom, however it got there.
     */
    public void followChanged(){
        if(follow==null||list==null)return;
        boolean show=list.canScrollVertically(1)&&!c.autoFollow&&appPrefs().followButton();
        // onScrolled fires for every pixel; rewriting visibility each time forced a full relayout of
        // the list container, and that pause was visible while the floating button appeared.
        if(followShown!=show){followShown=show;followHolder.setVisibility(show?View.VISIBLE:View.GONE);}
        long now=android.os.SystemClock.uptimeMillis();
        if(c.autoFollow&&adapter!=null&&now-lastFollowDetailAt>80){lastFollowDetailAt=now;adapter.followProcessDetails(list);}
    }
    /**
     * Reveals one more page when the user reaches the very top. RecyclerView is anchored to the
     * row that was visible, so the page appears above without moving the text being read.
     */
    private void showEarlierLoading(boolean show){
        if(earlierLoading!=null)earlierLoading.setVisibility(show?View.VISIBLE:View.GONE);
        if(show){if(earlierMore!=null)earlierMore.setVisibility(View.GONE);}
        else syncEarlierHint();
    }
    private void syncEarlierHint(){
        if(earlierMore==null||list==null||!"chat".equals(screen))return;
        boolean show=false;
        if(!loadingEarlier&&c.hasEarlier()){
            Object manager=list.getLayoutManager();int first=-1;
            if(manager instanceof LinearLayoutManager lm)first=lm.findFirstVisibleItemPosition();
            boolean shortPage=!list.canScrollVertically(1);
            show=(first>=0&&first<=1&&(!c.autoFollow||shortPage));
        }
        earlierMore.setVisibility(show?View.VISIBLE:View.GONE);
        if(show)earlierMore.bringToFront();
    }
    private void loadEarlierRows(){
        if(loadingEarlier||adapter==null||list==null||!screen.equals("chat"))return;
        Object manager=list.getLayoutManager();
        if(!(manager instanceof LinearLayoutManager layout))return;
        int firstVisible=layout.findFirstVisibleItemPosition();
        if(firstVisible>1)return;
        boolean shortPage=!list.canScrollVertically(1);
        if(c.autoFollow&&!shortPage)return;
        if(shortPage)c.pauseFollow();
        // Prefer the server page while it still has older turns. Expanding the local window first
        // revealed another 80 already-loaded rows on every swipe, which looked like a burst of new
        // step chips and made the user swipe several times before a real network page arrived.
        if(c.hasEarlier()){
            loadingEarlier=true;showEarlierLoading(true);
            boolean atTop=firstVisible==0;
            List<Transcript.Row> current=adapter.rows();
            Transcript.Row anchor=firstVisible>=0&&firstVisible<current.size()?current.get(firstVisible):null;
            View first=layout.findViewByPosition(firstVisible);
            int offset=first==null?0:first.getTop()-list.getPaddingTop();
            long scope=c.scope();
            c.loadEarlier(()->{
                loadingEarlier=false;showEarlierLoading(false);
                if(scope!=c.scope()||adapter==null||list==null||!screen.equals("chat"))return;
                adapter.showEarlier();
                adapter.update(c.transcript.rows());
                if(atTop){
                    // The swipe started at the very top, so the user's intent is to read the newly
                    // arrived older page, not to stay parked on the old first row.
                    list.scrollToPosition(0);
                }else{
                    int at=anchor==null||anchor.kind.equals("tail")?-1:adapter.visibleIndexById(anchor.id);
                    if(at>=0)layout.scrollToPositionWithOffset(at,offset);else list.scrollToPosition(0);
                }
                followChanged();
            });
            return;
        }
        if(!adapter.canLoadEarlier())return;
        loadingEarlier=true;showEarlierLoading(true);
        list.post(()->{
            try{
                if(adapter==null||list==null||layout.findFirstVisibleItemPosition()>1)return;
                int before=adapter.getItemCount();
                View first=layout.findViewByPosition(0);
                int offset=first==null?0:first.getTop()-list.getPaddingTop();
                if(!adapter.expandWindow(MessageAdapter.PAGE))return;
                adapter.update(c.transcript.rows());
                int added=adapter.getItemCount()-before;
                if(added>0)layout.scrollToPositionWithOffset(added,offset);
                followChanged();
            }finally{loadingEarlier=false;showEarlierLoading(false);}
        });
    }
    private void scrollBottom(){
        if(!c.autoFollow||list==null||tailScrollQueued)return;
        // Hold our own reference: showHome() clears the field, and the callback below runs later on
        // the Choreographer. Reading the field inside it dereferenced null and crashed the app.
        RecyclerView target=list;
        tailScrollQueued=true;target.postOnAnimation(()->{
            tailScrollQueued=false;
            if(!c.autoFollow||isDestroyed()||isFinishing()||target!=list||!target.isAttachedToWindow())return;
            if(adapter==null||target.getAdapter()==null||adapter.getItemCount()==0)return;
            if(target.isComputingLayout()||target.hasPendingAdapterUpdates()){scrollBottom();return;}
            LinearLayoutManager layout=(LinearLayoutManager)target.getLayoutManager();int last=adapter.getItemCount()-1;
            View tail=layout.findViewByPosition(last);
            if(tail==null){layout.scrollToPositionWithOffset(last,target.getHeight()-target.getPaddingTop()-target.getPaddingBottom()-1);followChanged();return;}
            int delta=layout.getDecoratedBottom(tail)-(target.getHeight()-target.getPaddingBottom());
            if(delta>0)target.scrollBy(0,delta);
            // Recompute from the position we just reached, not from the one before the scroll.
            followChanged();
        });
    }
    @Override public void notice(String message){if(message!=null)Toast.makeText(this,message,Toast.LENGTH_LONG).show();}
    private String agentName(){
        for(int i=0;i<c.agents.length();i++){
            JSONObject a=c.agents.optJSONObject(i);
            if(a==null||!Json.str(a,"id").equals(c.agent))continue;
            String name=Json.str(a,"name","");
            return name.isEmpty()?c.agent:name;
        }
        return c.agent;
    }
    private String currentModelLabel(){String id=Json.str(c.thinking,"model");if(id.isEmpty())return c.thinkingLoading?"加载中…":c.chat==null?"未选择":"跟随工作区";
        for(int i=0;i<c.providers.length();i++){JSONObject p=c.providers.optJSONObject(i);if(p==null||!Json.str(p,"id").equals(Json.str(c.thinking,"provider_id")))continue;for(String key:List.of("models","extra_models")){JSONArray models=Json.array(p.opt(key));for(int j=0;j<models.length();j++){JSONObject m=models.optJSONObject(j);if(m!=null&&Json.str(m,"id").equals(id))return Json.str(m,"name",id);}}}return Json.str(c.thinking,"model_name",id);}
    private String loopName(JSONObject mode){String id=Json.str(mode,"id","default");String name=Json.str(mode,"name",id);if(Json.str(mode,"source","builtin").equals("builtin"))return switch(id){case "default"->"默认";case "goal"->"目标";case "mission","task"->"任务";case "advisor"->"顾问";default->name;};JSONObject labels=mode.optJSONObject("name_i18n");return labels==null?name:Json.str(labels,"zh-CN",Json.str(labels,"zh",name));}
    private String levelName(String level){return switch(level){case "STRICT"->"全部审批";case "SMART"->"智能审批";case "OFF"->"免审批";default->"自动审批";};}
    private String levelShort(String level){return switch(level){case "STRICT"->"全审";case "SMART"->"智能";case "OFF"->"免审";default->"自动";};}
    private void agents(View anchor){
        ArrayList<JSONObject> data=new ArrayList<>();
        for(int i=0;i<c.agents.length();i++){JSONObject a=c.agents.optJSONObject(i);if(a!=null&&a.optBoolean("enabled",true)&&a.optBoolean("available_in_chat",true))data.add(a);}
        if(data.isEmpty()){notice("暂无可用智能体");return;}
        // Qoder-style dropdown anchored under the header trigger. A plain PopupMenu renders system
        // checkboxes, which clash with the app's rounded card language; a small PopupWindow keeps
        // the row styling (current row tinted + trailing check) consistent with the rest of the UI.
        LinearLayout box=column();box.setBackground(design.shape(Ui.SURFACE,14,Ui.LINE));box.setPadding(dp(6),dp(6),dp(6),dp(6));
        PopupWindow[] popRef=new PopupWindow[1];
        for(JSONObject a:data){
            String id=a.optString("id");boolean selected=id.equals(c.agent);
            LinearLayout row=row();row.setMinimumHeight(dp(44));row.setPadding(dp(12),0,dp(10),0);
            row.setBackground(selected?design.shape(Ui.TINT,10,0):design.ripple(Color.TRANSPARENT,10));
            TextView label=design.heading(a.optString("name",id),15);label.setTextColor(selected?ACCENT:INK);label.setSingleLine(true);
            label.setEllipsize(TextUtils.TruncateAt.END);row.addView(label,new LinearLayout.LayoutParams(0,-2,1));
            if(selected)row.addView(design.icon("check",ACCENT,16),new LinearLayout.LayoutParams(dp(16),dp(16)));
            row.setOnClickListener(v->{if(popRef[0]!=null)popRef[0].dismiss();if(!selected)c.selectAgent(id,false);});
            box.addView(row,new LinearLayout.LayoutParams(-1,dp(44)));
        }
        PopupWindow pop=new PopupWindow(box,ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT);
        popRef[0]=pop;pop.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        pop.setOutsideTouchable(true);pop.setFocusable(true);pop.setElevation(dp(8));
        box.measure(View.MeasureSpec.makeMeasureSpec(dp(280),View.MeasureSpec.AT_MOST),View.MeasureSpec.UNSPECIFIED);
        pop.setWidth(Math.max(anchor.getWidth(),box.getMeasuredWidth()));
        pop.showAsDropDown(anchor,0,dp(4));
    }
    /** Rows of the model picker: a provider heading, a selectable model, or a "show more" control. */
    private static final class ModelRow{
        static final int HEADER=0,MODEL=1,MORE=2;
        final int kind;final String provider,providerName;final JSONObject model;final int remaining;
        private ModelRow(int kind,String provider,String providerName,JSONObject model,int remaining){
            this.kind=kind;this.provider=provider;this.providerName=providerName;this.model=model;this.remaining=remaining;}
        static ModelRow header(String provider,String name){return new ModelRow(HEADER,provider,name,null,0);}
        static ModelRow model(String provider,String name,JSONObject model){return new ModelRow(MODEL,provider,name,model,0);}
        static ModelRow more(String provider,String name,int remaining){return new ModelRow(MORE,provider,name,null,remaining);}
    }
    /** Visible-model limit per provider, matching the web console (5 initially, +20 per "show more"). */
    private static final int MODEL_PAGE=5,MODEL_PAGE_STEP=20;

    /** Providers that can actually serve a request right now, mirroring the web console's eligibility rule. */
    private boolean providerEligible(JSONObject p){
        return p.optString("id").equals("hub-managed") || p.optBoolean("is_free_tier") || p.optBoolean("oauth_connected")
            || !p.optString("api_key").isEmpty()
            || (p.optBoolean("is_custom") || !p.optBoolean("require_api_key",true)) && !p.optString("base_url").isEmpty();
    }
    /**
     * Model picker modelled on the web console: one collapsible section per provider. On open every
     * provider is collapsed except the one holding the current model, and the list scrolls so that
     * model is visible.
     */
    private void models(){
        if(c.thinkingLoading||c.busy||c.running){notice("请等待当前任务或模型加载结束");return;}
        ArrayList<ModelRow> all=new ArrayList<>();Set<String> seen=new HashSet<>();
        String currentProvider=Json.str(c.thinking,"provider_id"),currentModel=Json.str(c.thinking,"model");
        // Provider order: the one in use first, then the rest in server order.
        ArrayList<String> order=new ArrayList<>();HashMap<String,String> names=new HashMap<>();HashMap<String,ArrayList<JSONObject>> groups=new HashMap<>();
        for(int i=0;i<c.providers.length();i++){JSONObject p=c.providers.optJSONObject(i);
            if(p==null||!p.optBoolean("enabled",true)||!providerEligible(p))continue;
            String provider=p.optString("id"),providerName=p.optString("name",provider);
            JSONArray hidden=Json.array(p.opt("hidden_model_ids"));
            ArrayList<JSONObject> group=new ArrayList<>();
            for(String key:List.of("models","extra_models")){JSONArray items=Json.array(p.opt(key));for(int j=0;j<items.length();j++){JSONObject m=items.optJSONObject(j);
                if(m==null)continue;String id=m.optString("id");if(id.isEmpty())continue;
                boolean invisible=false;for(int n=0;n<hidden.length();n++)if(id.equals(hidden.optString(n)))invisible=true;
                if(invisible||!seen.add(provider+":"+id))continue;
                group.add(m);}}
            if(group.isEmpty())continue;
            groups.put(provider,group);names.put(provider,providerName);order.add(provider);
        }
        if(order.isEmpty()){notice("尚未加载到可选模型，请刷新或先在服务端配置");c.refreshCatalog();return;}
        if(order.contains(currentProvider)){order.remove(currentProvider);order.add(0,currentProvider);}
        for(String provider:order)for(JSONObject m:groups.get(provider))all.add(ModelRow.model(provider,names.get(provider),m));

        LinearLayout box=column();
        Button thinkingButton=design.button("思考强度","spark",false,v->{});
        box.addView(thinkingButton,new LinearLayout.LayoutParams(-1,dp(46)));design.gap(box,8);
        EditText search=field("搜索模型","");box.addView(search);design.gap(box,10);
        ListView list=panelList();box.addView(list,new LinearLayout.LayoutParams(-1,0,1));

        HashMap<String,Integer> limit=new HashMap<>();
        ArrayList<ModelRow> shown=new ArrayList<>();
        // Collapsed providers, mirroring the console: everything starts collapsed except the active one.
        Set<String> collapsed=new HashSet<>();
        for(String provider:order)if(!provider.equals(currentProvider))collapsed.add(provider);
        boolean[] filtering={false};

        BaseAdapter adapter=new BaseAdapter(){
            public int getCount(){return shown.size();}
            public Object getItem(int p){return shown.get(p);}
            public long getItemId(int p){return p;}
            public boolean areAllItemsEnabled(){return false;}
            public boolean isEnabled(int p){return shown.get(p).kind!=ModelRow.MORE||true;}
            public View getView(int p,View convert,ViewGroup parent){
                ModelRow row=shown.get(p);
                if(row.kind==ModelRow.HEADER){
                    boolean closed=collapsed.contains(row.provider);
                    LinearLayout head=row();head.setPadding(dp(6),dp(8),dp(6),dp(8));
                    head.setBackground(design.ripple(BG,10));
                    head.addView(design.icon("server",MUTED,16),new LinearLayout.LayoutParams(dp(16),dp(16)));
                    TextView label=design.heading(row.providerName,12);label.setMaxLines(1);label.setEllipsize(TextUtils.TruncateAt.END);
                    LinearLayout.LayoutParams labelParams=new LinearLayout.LayoutParams(0,-2,1);labelParams.leftMargin=dp(8);head.addView(label,labelParams);
                    head.addView(design.icon(closed?"chevron":"chevronUp",MUTED,15),new LinearLayout.LayoutParams(dp(15),dp(15)));
                    head.setContentDescription(row.providerName+(closed?"，已收起":"，已展开"));
                    return head;
                }
                if(row.kind==ModelRow.MORE){
                    TextView more=text("显示更多 ("+row.remaining+")",12,ACCENT);more.setGravity(Gravity.CENTER);
                    more.setPadding(0,dp(12),0,dp(12));return more;
                }
                JSONObject m=row.model;String id=Json.str(m,"id");
                boolean active=row.provider.equals(currentProvider)&&id.equals(currentModel);
                LinearLayout item=row();item.setPadding(dp(12),dp(11),dp(12),dp(11));
                item.setBackground(design.shape(active?Ui.TINT:Ui.SURFACE,14,0));
                TextView name=design.heading(Json.str(m,"name",id),13);name.setMaxLines(1);name.setEllipsize(TextUtils.TruncateAt.END);
                if(active)name.setTextColor(ACCENT);
                item.addView(name,new LinearLayout.LayoutParams(0,-2,1));
                // Capability and billing chips on the right, matching the web console's icon-only tags.
                addCapabilityIcons(item,m);
                item.setContentDescription(Json.str(m,"name",id)+(active?"，当前使用":"")+capabilitySummary(m));
                return item;
            }
        };
        list.setAdapter(adapter);

        ArrayList<ModelRow> visible=new ArrayList<>();
        Runnable rebuild=()->{
            shown.clear();
            HashMap<String,Integer> used=new HashMap<>();
            ArrayList<ModelRow> out=new ArrayList<>();
            int i=0;
            while(i<all.size()){
                String provider=all.get(i).provider;
                String providerName=all.get(i).providerName;
                int start=i;while(i<all.size()&&all.get(i).provider.equals(provider))i++;
                List<ModelRow> group=all.subList(start,i);
                out.add(ModelRow.header(provider,providerName));
                if(collapsed.contains(provider))continue;
                int cap=limit.getOrDefault(provider,MODEL_PAGE);
                int count=0;
                for(ModelRow row:group){if(count<cap)out.add(row);count++;}
                if(count>cap&&!filtering[0])out.add(ModelRow.more(provider,providerName,count-cap));
            }
            shown.addAll(out);
            visible.clear();visible.addAll(out);
            adapter.notifyDataSetChanged();
        };
        rebuild.run();

        BottomSheetDialog dialog=sheet("模型设置","当前模型："+currentModelLabel(),box);
        Runnable refresh=()->{boolean supported=!c.thinkingLoading&&!ThinkingOptions.levels(c.sessionModels,c.thinking).isEmpty();
            thinkingButton.setVisibility(supported?View.VISIBLE:View.GONE);thinkingButton.setEnabled(!c.busy&&!c.running);
            thinkingButton.setText("思考强度 · "+effortLabel(ThinkingOptions.effectiveLevel(c.thinking)));
            thinkingButton.setContentDescription("当前模型思考强度");};
        thinkingButton.setOnClickListener(v->{dialog.dismiss();thinking();});trackPanel(dialog,refresh);refresh.run();

        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int f){}public void afterTextChanged(Editable e){}
            public void onTextChanged(CharSequence s,int a,int b,int n){
                String q=s.toString().trim().toLowerCase(Locale.ROOT);
                filtering[0]=!q.isEmpty();
                if(!filtering[0]){rebuild.run();return;}
                // Searching ignores the accordion so matches anywhere stay reachable.
                shown.clear();
                for(ModelRow row:all){
                    String name=Json.str(row.model,"name",Json.str(row.model,"id"));
                    if(name.toLowerCase(Locale.ROOT).contains(q)||row.providerName.toLowerCase(Locale.ROOT).contains(q))shown.add(row);
                }
                adapter.notifyDataSetChanged();
            }});

        list.setOnItemClickListener((p,v,pos,id)->{
            ModelRow row=shown.get(pos);
            if(row.kind==ModelRow.HEADER){
                if(!collapsed.remove(row.provider))collapsed.add(row.provider);
                rebuild.run();list.setSelection(pos);return;
            }
            if(row.kind==ModelRow.MORE){limit.merge(row.provider,MODEL_PAGE_STEP,Integer::sum);rebuild.run();return;}
            dialog.dismiss();c.chooseModel(Json.obj("provider_id",row.provider,"model",Json.str(row.model,"id")));
        });

        // Scroll the current model into view once the list has been laid out.
        list.post(()->{
            int target=-1;
            for(int i=0;i<shown.size();i++){ModelRow row=shown.get(i);
                if(row.kind==ModelRow.MODEL&&row.provider.equals(currentProvider)&&Json.str(row.model,"id").equals(currentModel)){target=i;break;}}
            if(target<0)return;
            // Keep one row of context above the highlighted model rather than pinning it to the edge.
            list.setSelection(Math.max(0,target-2));
        });
    }

    /** Right-aligned capability icons: what the model accepts, plus its billing state. */
    private void addCapabilityIcons(LinearLayout parent,JSONObject m){
        boolean image=m.optBoolean("supports_image");
        boolean video=m.optBoolean("supports_video");
        boolean audio=m.optBoolean("supports_audio");
        int modalities=(image?1:0)+(video?1:0)+(audio?1:0);
        String caps;
        if(modalities>1)caps="multimodal";
        else if(image)caps="vision";
        else if(video)caps="video";
        else if(audio)caps="audio";
        else if(m.opt("supports_multimodal")==Boolean.FALSE)caps="text";
        else caps="unknown";
        if(m.optBoolean("supports_audio"))parent.addView(capabilityChip("audio"));
        if(m.optBoolean("supports_video"))parent.addView(capabilityChip("video"));
        if(m.optBoolean("supports_image"))parent.addView(capabilityChip("vision"));
        if(!caps.equals("vision")&&!caps.equals("video")&&!caps.equals("audio")&&!caps.equals("multimodal"))parent.addView(capabilityChip(caps));
        String billing=m.has("billing")?Json.str(m,"billing"):(m.optBoolean("is_free")?"free":"unknown");
        parent.addView(billingChip(billing));
    }
    /** Square icon chip; the capability glyph sits in a soft tinted square. */
    private FrameLayout capabilityChip(String kind){
        FrameLayout chip=new FrameLayout(this);
        chip.setBackground(design.shape(kind.equals("unknown")||kind.equals("text")?Ui.SOFT:Ui.TINT,8,0));
        String glyph=switch(kind){case "vision"->"eye";case "video"->"video";case "audio"->"audio";case "text"->"text";case "multimodal"->"image";default->"unknown";};
        int tone=kind.equals("unknown")||kind.equals("text")?MUTED:ACCENT;
        ImageView icon=new ImageView(this);icon.setImageDrawable(new Ui.Glyph(glyph,tone));
        FrameLayout.LayoutParams params=new FrameLayout.LayoutParams(dp(16),dp(16));params.gravity=Gravity.CENTER;
        chip.addView(icon,params);
        LinearLayout.LayoutParams outer=new LinearLayout.LayoutParams(dp(28),dp(28));outer.leftMargin=dp(6);
        chip.setLayoutParams(outer);
        chip.setContentDescription(switch(kind){case "vision"->"支持图片";case "video"->"支持视频";case "audio"->"支持音频";case "text"->"仅文本";default->"能力未检测";});
        return chip;
    }
    /** Billing chip: gift for free, card for paid, question mark when the price is unknown. */
    private FrameLayout billingChip(String billing){
        FrameLayout chip=new FrameLayout(this);
        boolean free=billing.equals("free"),paid=billing.equals("paid");
        chip.setBackground(design.shape(free?Ui.SUCCESS_BG:Ui.SOFT,8,0));
        String glyph=free?"gift":paid?"card":"unknown";
        ImageView icon=new ImageView(this);icon.setImageDrawable(new Ui.Glyph(glyph,free?Ui.SUCCESS:MUTED));
        FrameLayout.LayoutParams params=new FrameLayout.LayoutParams(dp(16),dp(16));params.gravity=Gravity.CENTER;
        chip.addView(icon,params);
        LinearLayout.LayoutParams outer=new LinearLayout.LayoutParams(dp(28),dp(28));outer.leftMargin=dp(6);
        chip.setLayoutParams(outer);
        chip.setContentDescription(free?"免费":paid?"付费":"价格未知");
        return chip;
    }
    /** Spoken form of the model's capabilities, so the icons are not the only signal. */
    private String capabilitySummary(JSONObject m){
        StringBuilder text=new StringBuilder();
        if(m.optBoolean("supports_image"))text.append("，支持图片");
        if(m.optBoolean("supports_video"))text.append("，支持视频");
        if(m.optBoolean("supports_audio"))text.append("，支持音频");
        if(text.length()==0)text.append("，仅文本");
        return text.toString();
    }

    /** Small rounded tag used inside the model picker. */
    private TextView modelTag(String label,int ink,int fill){
        TextView tag=text(label,10,ink);tag.setBackground(design.shape(fill,9,0));
        tag.setPadding(dp(7),dp(2),dp(7),dp(3));
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-2,-2);params.rightMargin=dp(5);tag.setLayoutParams(params);
        return tag;
    }
    private void loopModes(){
        hideKeyboard();
        if(c.loopActive){notice("当前 Loop 正在运行，可在对话中继续或使用命令按钮控制");return;}
        ArrayList<JSONObject> values=new ArrayList<>();values.add(Json.obj("id","default","source","builtin","slash_command",""));
        for(int i=0;i<c.loops.length();i++){JSONObject m=c.loops.optJSONObject(i);if(!m.optString("id").equals("default"))values.add(m);}
        values.sort(Comparator.comparing(m->!m.optString("source","builtin").equals("builtin")));
        List<String> labels=new ArrayList<>();for(JSONObject mode:values)labels.add(loopName(mode)+"\n"+LoopDescriptions.description(mode));
        ListView choices=panelList();BaseAdapter base=choiceAdapter(labels);
        choices.setAdapter(new BaseAdapter(){public int getCount(){return values.size();}public Object getItem(int p){return values.get(p);}public long getItemId(int p){return p;}public View getView(int p,View convert,ViewGroup parent){
            JSONObject mode=values.get(p);boolean builtin=mode.optString("source","builtin").equals("builtin"),selected=mode.optString("id").equals(c.selectedLoop.optString("id","default"));
            LinearLayout item=(LinearLayout)base.getView(p,convert,parent);item.setBackground(design.shape(selected?Ui.TINT:Ui.SURFACE,16,0));item.setSelected(selected);
            ImageView icon=design.icon(builtin?loopGlyph(mode):"command",selected?ACCENT:MUTED,22);LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(dp(22),dp(22));ip.rightMargin=dp(12);item.addView(icon,0,ip);

            LinearLayout wrapper=column();boolean start=p==0||builtin!=values.get(p-1).optString("source","builtin").equals("builtin");if(start){TextView group=text(builtin?"内置模式":"扩展模式",11,MUTED);group.setPadding(dp(8),dp(8),0,dp(8));wrapper.addView(group);}wrapper.addView(item);return wrapper;
        }});
        LinearLayout box=column();box.setPadding(dp(16),dp(14),dp(16),dp(8));
        box.addView(design.heading("Loop 模式",16));
        TextView sub=text("为这次对话选择工作方式",11,MUTED);sub.setPadding(0,dp(4),0,dp(10));box.addView(sub);
        box.addView(choices,new LinearLayout.LayoutParams(-1,dp(300)));
        android.widget.PopupWindow dialog=anchoredPanel(box,loopButton);
        trackPanel(dialog,null);
        choices.setOnItemClickListener((p,v,i,id)->{dialog.dismiss();c.selectedLoop=values.get(i);c.emit();});
    }
    private void approvalModes(){
        String[] levels={"STRICT","SMART","AUTO","OFF"};String[] descriptions={"每次工具调用和外部文件访问前均需审批","低风险工具调用和外部文件访问操作自动执行，中高风险需审批","仅命中工具和文件审批规则的操作需审批（默认）","关闭工具和文件审批"};
        String[] labels=new String[4];for(int i=0;i<4;i++)labels[i]=levelName(levels[i])+"\n"+descriptions[i];
        hideKeyboard();ListView choices=panelList();BaseAdapter base=choiceAdapter(Arrays.asList(labels));
        choices.setAdapter(new BaseAdapter(){public int getCount(){return 4;}public Object getItem(int p){return levels[p];}public long getItemId(int p){return p;}public View getView(int p,View convert,ViewGroup parent){LinearLayout item=(LinearLayout)base.getView(p,convert,parent);item.setBackground(design.shape(levelBackground(levels[p]),16,0));ImageView icon=design.icon(levelGlyph(levels[p]),levelAccent(levels[p]),22);LinearLayout.LayoutParams iconParams=new LinearLayout.LayoutParams(dp(22),dp(22));iconParams.rightMargin=dp(12);item.addView(icon,0,iconParams);LinearLayout words=(LinearLayout)item.getChildAt(1);((TextView)words.getChildAt(0)).setTextColor(levelInk(levels[p]));return item;}});
        LinearLayout box=column();box.setPadding(dp(16),dp(14),dp(16),dp(8));
        box.addView(design.heading("工具审批模式",16));
        TextView sub=text("决定智能体何时需要你的确认",11,MUTED);sub.setPadding(0,dp(4),0,dp(10));box.addView(sub);
        box.addView(choices,new LinearLayout.LayoutParams(-1,dp(300)));
        android.widget.PopupWindow dialog=anchoredPanel(box,levelButton);
        trackPanel(dialog,null);
        choices.setOnItemClickListener((p,v,index,id)->{dialog.dismiss();c.setApprovalLevel(levels[index]);});
    }
    private int levelAccent(String level){return switch(level){case "STRICT"->Ui.DANGER;case "SMART"->Ui.WARNING;case "OFF"->MUTED;default->Ui.ACCENT;};}
    private int levelInk(String level){return INK;}
    private int levelBackground(String level){return Ui.SURFACE;}
    /** Chip label: "Loop" for the default mode, otherwise the mode's own name. */
    private String loopShortName(JSONObject mode){
        String id=Json.str(mode,"id","default");
        return "default".equals(id)?"Loop":loopName(mode);
    }
    /** Built-in Loop modes each get a distinct glyph; extension modes keep the generic command icon. */
    private String loopGlyph(JSONObject mode){
        return switch(Json.str(mode,"id","default")){
            case "default"->"loopDefault";case "mission","task"->"loopMission";case "goal"->"loopGoal";case "advisor"->"loopAdvisor";
            default->"loop";
        };
    }
    private String levelGlyph(String level){return switch(level){case "STRICT"->"ban";case "SMART"->"warning";case "OFF"->"ban";default->"shield";};}

    /** Chinese labels for the server's effort levels, matching the web console's wording. */
    private static String effortLabel(String level){return switch(level){
        case "inherit"->"默认";case "off"->"关闭思考";case "minimal"->"极低";case "low"->"低";
        case "medium"->"中";case "high"->"高";case "xhigh"->"极高";case "max"->"最高";
        default->ThinkingOptions.label(level);};}
    /** Text shown for a budget rail position, mirroring the console's four descriptive bands. */
    private static String budgetBand(double fraction){return fraction<0.25?"轻量思考":fraction<0.6?"均衡思考":fraction<0.85?"深入思考":"充分思考";}

    /**
     * Thinking strength sheet, following the web console: the level is the headline of a compact
     * floating card, a rail drags across the model's declared stops, and the model name below opens
     * the model picker as a second layer.
     */
    /** Minimal variant of the thinking sheet for models that expose no effort/budget control. */
    private void unsupportedThinking(){
        LinearLayout box=column();box.setPadding(dp(16),dp(16),dp(16),dp(18));
        TextView title=design.heading("思考强度",19);title.setTextColor(ACCENT);box.addView(title);
        design.gap(box,10);
        LinearLayout modelRow=row();
        TextView modelLine=text(currentModelLabel(),12,MUTED);
        modelLine.setMaxLines(1);modelLine.setEllipsize(TextUtils.TruncateAt.END);
        modelRow.addView(modelLine,new LinearLayout.LayoutParams(-2,-2));
        modelRow.addView(design.icon("chevron",MUTED,14));
        box.addView(modelRow);
        modelRow.setContentDescription("更换模型");
        design.gap(box,8);
        TextView note=text("当前模型没有提供思考档位，可在上方更换模型。",12,MUTED);
        note.setLineSpacing(dp(3),1);box.addView(note);
        design.gap(box,10);
        MaterialButton change=design.outlineButton("更换模型","right",v->models());
        box.addView(change,new LinearLayout.LayoutParams(-1,dp(48)));
        android.widget.PopupWindow dialog=anchoredPanel(box,modelButton);
        trackPanel(dialog,()->{});
        modelRow.setOnClickListener(v->{dialog.dismiss();models();});
        change.setOnClickListener(v->{dialog.dismiss();models();});
    }

    private void thinking(){
        if(c.thinkingLoading||c.busy||c.running)return;
        List<String> levels=ThinkingOptions.levels(c.sessionModels,c.thinking);
        // A model without a thinking control still gets the sheet: it shows the model row and a
        // "change model" action. Jumping straight to the model list made the thinking popup look
        // like it had disappeared.
        if(levels.isEmpty()){unsupportedThinking();return;}
        long scope=c.scope();String modelKey=c.thinking.optString("model_key");
        JSONObject control=Json.copy(Json.object(c.thinking.opt("control")));
        JSONObject value=Json.object(c.thinking.opt("value"));
        boolean budget="budget".equals(control.optString("kind"));
        int min=control.optInt("budget_min"),max=control.optInt("budget_max");
        final int steps=budget?5:levels.size();
        // "inherit" resolves to the model's own default, so the card opens on what actually runs.
        final int[] index={ThinkingOptions.indexOf(levels,c.thinking)};

        LinearLayout box=column();box.setPadding(dp(16),dp(16),dp(16),dp(18));

        LinearLayout titleRow=row();
        TextView levelText=design.heading(effortLabel(ThinkingOptions.effectiveLevel(c.thinking)),19);
        levelText.setTextColor(ACCENT);
        titleRow.addView(levelText,new LinearLayout.LayoutParams(0,-2,1));
        MaterialButton reset=design.iconButton("恢复默认","rotate",v->{});
        titleRow.addView(reset,new LinearLayout.LayoutParams(dp(30),dp(30)));
        box.addView(titleRow);

        // The model line doubles as the entry point to the model list, so it carries a trailing chevron.
        LinearLayout modelRow=row();
        TextView modelLine=text(currentModelLabel(),12,MUTED);
        modelLine.setMaxLines(1);modelLine.setEllipsize(TextUtils.TruncateAt.END);
        modelRow.addView(modelLine,new LinearLayout.LayoutParams(-2,-2));
        modelRow.addView(design.icon("chevron",MUTED,14));
        box.addView(modelRow);
        design.gap(box,16);

        Ui.StepRail rail=new Ui.StepRail(this);
        rail.setSteps(steps,index[0]);
        box.addView(rail,new LinearLayout.LayoutParams(-1,-2));
        design.gap(box,4);

        LinearLayout scaleRow=row();
        TextView leftHint=text(budget?"轻量":"跟随默认",10,MUTED);
        scaleRow.addView(leftHint,new LinearLayout.LayoutParams(0,-2,1));
        TextView rightHint=text(budget?"充分":"最高",10,MUTED);
        rightHint.setGravity(Gravity.END);scaleRow.addView(rightHint);
        box.addView(scaleRow);

        android.widget.PopupWindow dialog=anchoredPanel(box,modelButton);
        Runnable refresh=()->{
            int step=rail.stepIndex();
            String shown=budget?budgetBand(steps<=1?0:step/(double)(steps-1)):effortLabel(levels.get(step));
            levelText.setText(shown);
            // Reset only has meaning while an explicit override is stored; "inherit" already shows
            // the model default, which may well be a specific level such as 高.
            boolean inheriting=ThinkingOptions.inherits(c.thinking);
            reset.setEnabled(!inheriting);reset.setAlpha(inheriting?0.3f:1f);
            modelLine.setText(currentModelLabel()+(inheriting?" · 模型默认":""));
        };
        trackPanel(dialog,refresh);refresh.run();
        reset.setOnClickListener(v->{
            if(scope!=c.scope()||!modelKey.equals(c.thinking.optString("model_key"))){dialog.dismiss();return;}
            index[0]=Math.max(0,levels.indexOf("inherit"));rail.setSteps(steps,index[0]);refresh.run();
            c.chooseThinking(Json.obj("level","inherit"));
        });
        rail.setOnTouchListener((v,event)->{
            int action=event.getAction();
            if(action!=MotionEvent.ACTION_DOWN&&action!=MotionEvent.ACTION_MOVE)return false;
            float pad=dp(8)+dp(11),usable=Math.max(1,v.getWidth()-pad*2);
            float fraction=Math.max(0,Math.min(1,(event.getX()-pad)/usable));
            int step=Math.round(fraction*(steps-1));
            if(step==index[0])return true;
            index[0]=step;rail.setSteps(steps,step);refresh.run();
            if(scope!=c.scope()||!modelKey.equals(c.thinking.optString("model_key")))return true;
            if(budget){
                int tokens=min+(int)Math.round((max-min)*(step/(double)Math.max(1,steps-1)));
                c.chooseThinking(Json.obj("level","budget","budget_tokens",tokens));
            }else c.chooseThinking(Json.obj("level",levels.get(step)));
            return true;
        });
        modelRow.setContentDescription("更换模型");
        modelRow.setOnClickListener(v->{dialog.dismiss();models();});
    }

    /**
     * A card anchored above the composer's model row. A PopupWindow is used rather than a bottom
     * sheet because the sheet theme paints its own container background below the card.
     */
    private android.widget.PopupWindow anchoredPanel(View body,View anchor){
        if(activePopup!=null)activePopup.dismiss();
        if(activePanel!=null)activePanel.dismiss();
        // Hand-drawn card: Material surfaces get a tonal tint on this theme, which made the panel
        // lavender, and a raw elevation shadow blurred into smudges at the corners.
        float shadow=dp(10);
        FrameLayout card=new FrameLayout(this);
        card.setBackground(new Ui.CardBackground(dp(20),shadow,shadow));
        card.setLayerType(View.LAYER_TYPE_SOFTWARE,null);
        body.setBackgroundColor(Color.TRANSPARENT);
        FrameLayout.LayoutParams bodyParams=new FrameLayout.LayoutParams(-1,-2);
        int pad=Math.round(shadow);
        bodyParams.setMargins(pad,pad,pad,pad);
        card.addView(body,bodyParams);

        FrameLayout outer=new FrameLayout(this);
        int margin=dp(8);outer.setPadding(margin,margin,margin,margin);
        outer.addView(card,new FrameLayout.LayoutParams(-1,-2));

        android.widget.PopupWindow popup=new android.widget.PopupWindow(outer,
            ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT,true);
        popup.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        popup.setOutsideTouchable(true);
        popup.setFocusable(true);
        popup.setInputMethodMode(android.widget.PopupWindow.INPUT_METHOD_NOT_NEEDED);
        popup.setClippingEnabled(false);
        int width=getResources().getDisplayMetrics().widthPixels-dp(20);
        outer.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
        int height=outer.getMeasuredHeight();
        int[] location=new int[2];anchor.getLocationOnScreen(location);
        int x=Math.max(dp(10),(getResources().getDisplayMetrics().widthPixels-width)/2);
        // Sit just above the anchor; fall back below it if there is no room above. When the panel is
        // taller than either side (the context-usage card is ~480dp), the old fallback pushed it
        // past the screen edge, leaving only its header visible at the bottom. Shrink the inner
        // scroll region instead so the whole card fits above the anchor.
        int top=statusBarHeightPx()+dp(8);
        int y=location[1]-height+dp(6);
        if(y<top){
            int below=location[1]+anchor.getHeight()-dp(6);
            if(below+height<=getResources().getDisplayMetrics().heightPixels-dp(8)){
                y=below;
            }else{
                int avail=Math.max(dp(240),location[1]-top-dp(6));
                shrinkScroll(body,height-avail);
                height=avail;y=location[1]-height+dp(6);
            }
        }
        popup.setWidth(width);popup.setHeight(height);
        popup.showAtLocation(anchor,Gravity.NO_GRAVITY,x,y);
        return popup;
    }

    /** Removes {@code overflow} px from the first ScrollView in the panel so a tall card fits. */
    private void shrinkScroll(View body,int overflow){
        if(overflow<=0||!(body instanceof ViewGroup))return;
        ViewGroup group=(ViewGroup)body;
        for(int i=0;i<group.getChildCount();i++){
            View child=group.getChildAt(i);
            if(child instanceof ScrollView){
                ViewGroup.LayoutParams lp=child.getLayoutParams();
                if(lp.height>0)lp.height=Math.max(dp(140),lp.height-overflow);
                child.setLayoutParams(lp);return;
            }
        }
    }
    private void hideKeyboard(){
        ((android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(input.getWindowToken(),0);
        input.clearFocus();root.setFocusableInTouchMode(true);root.requestFocus();
    }
    private void trackPanel(BottomSheetDialog dialog,Runnable refresh){
        activePanel=dialog;panelScope=c.scope();panelRefresh=refresh;
        dialog.setOnDismissListener(d->{if(activePanel==dialog){activePanel=null;panelRefresh=null;}ui.post(this::updateSurveyBanner);});
    }
    private void trackPanel(android.widget.PopupWindow popup,Runnable refresh){
        activePopup=popup;panelScope=c.scope();panelRefresh=refresh;
        popup.setOnDismissListener(()->{if(activePopup==popup){activePopup=null;panelRefresh=null;}});
    }
    /** Lazily builds the floating card; nothing is added to the page, so the composer never reflows. */
    private void ensureSlashPopup(){
        if(slashPopup!=null&&slashList!=null)return;
        LinearLayout card=column();
        card.setBackground(design.shape(Ui.SURFACE,16,Ui.LINE));
        card.setPadding(dp(4),dp(4),dp(4),dp(4));
        slashScroll=new ScrollView(this);
        slashScroll.setVerticalScrollBarEnabled(false);
        slashScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        slashList=column();
        slashScroll.addView(slashList);
        card.addView(slashScroll,new LinearLayout.LayoutParams(-1,-2));
        slashPopup=new android.widget.PopupWindow(card,dp(280),ViewGroup.LayoutParams.WRAP_CONTENT,false);
        slashPopup.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        slashPopup.setOutsideTouchable(true);
        slashPopup.setElevation(dp(12));
    }
    private void dismissSlash(){if(slashPopup!=null&&slashPopup.isShowing())slashPopup.dismiss();}
    /**
     * Shows the command/skill list for a leading "/" token as a floating card above the input.
     * The card is a PopupWindow: it overlays the transcript instead of shrinking the composer,
     * and narrows while the user keeps typing. A space ends the token and closes it.
     */
    private void updateSlashPanel(String text){
        if(input==null)return;
        String query=SlashCommands.query(text);
        if(query==null){dismissSlash();return;}
        if(!slashCatalogRequested){slashCatalogRequested=true;c.refreshCommands();}
        List<CommandCatalog.Entry> shown=SlashCommands.filter(CommandCatalog.build(c.loops,c.skills),query);
        if(shown.isEmpty()){dismissSlash();return;}
        ensureSlashPopup();
        slashList.removeAllViews();
        for(CommandCatalog.Entry entry:shown){
            LinearLayout row=row();row.setBackground(design.ripple(Ui.SOFT,12));row.setFocusable(true);
            TextView command=design.heading(entry.command(),13);command.setTextColor(ACCENT);command.setSingleLine(true);command.setPadding(dp(10),0,0,0);
            row.addView(command,new LinearLayout.LayoutParams(-2,-2));
            TextView detail=text(entry.description().isEmpty()?entry.title():entry.description(),12,MUTED);
            detail.setSingleLine(true);detail.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams detailParams=new LinearLayout.LayoutParams(0,-2,1);detailParams.leftMargin=dp(14);detailParams.rightMargin=dp(10);
            row.addView(detail,detailParams);
            row.setContentDescription("插入命令 "+entry.command()+"，"+entry.title());
            row.setOnClickListener(v->{
                syncing=true;input.setText(entry.command()+" ");input.setSelection(input.length());syncing=false;
                c.draft=input.getText().toString();updateSend();dismissSlash();input.requestFocus();
            });
            slashList.addView(row,new LinearLayout.LayoutParams(-1,dp(48)));
        }
        int rows=Math.min(shown.size(),6);
        int height=rows*dp(48)+dp(8);
        ViewGroup.LayoutParams scrollParams=slashScroll.getLayoutParams();
        scrollParams.height=height-dp(8);slashScroll.setLayoutParams(scrollParams);
        int width=Math.max(dp(240),input.getWidth()>0?input.getWidth():getResources().getDisplayMetrics().widthPixels-dp(24));
        int offset=-(input.getHeight()+height+dp(8));
        if(slashPopup.isShowing())slashPopup.update(input,0,offset,width,height);
        else{slashPopup.setWidth(width);slashPopup.setHeight(height);slashPopup.showAsDropDown(input,0,offset);}
    }
    private void commands(){
        hideKeyboard();LinearLayout box=column();box.setFocusableInTouchMode(true);
        EditText search=field("搜索命令、技能或说明","");box.addView(search);design.gap(box,8);
        HorizontalScrollView tabs=new FadeScrollView(this,Ui.BG,dp(30));LinearLayout categories=row();tabs.addView(categories);box.addView(tabs);
        String[] filter={"全部"};ArrayList<MaterialButton> tabButtons=new ArrayList<>();
        TextView summary=text("",11,MUTED);summary.setPadding(dp(4),dp(8),0,dp(8));box.addView(summary);
        ListView view=panelList();view.setVerticalScrollBarEnabled(true);view.setContentDescription("命令列表");box.addView(view,new LinearLayout.LayoutParams(-1,0,1));
        ArrayList<CommandCatalog.Entry> shown=new ArrayList<>();
        BaseAdapter ad=new BaseAdapter(){public int getCount(){return shown.size();}public Object getItem(int p){return shown.get(p);}public long getItemId(int p){return p;}
            public View getView(int p,View reuse,ViewGroup parent){CommandCatalog.Entry entry=shown.get(p);LinearLayout item=row();item.setPadding(dp(14),dp(14),dp(14),dp(14));item.setBackground(design.ripple(Ui.SURFACE,16));
                // Rows used to sit edge to edge, so six rounded cards read as one solid block.
                LinearLayout wrap=column();wrap.setPadding(0,dp(2),0,dp(2));item.addView(design.icon(entry.category().equals("技能")?"spark":entry.category().equals("常用")?"command":"loop",ACCENT,22));LinearLayout words=column();words.setPadding(dp(12),0,dp(6),0);TextView heading=design.heading(entry.title(),13);words.addView(heading);design.gap(words,5);TextView code=text(entry.command()+" · "+entry.category(),11,ACCENT);words.addView(code);if(!entry.description().isEmpty()){design.gap(words,5);TextView description=text(entry.description(),11,MUTED);description.setMaxLines(2);description.setEllipsize(TextUtils.TruncateAt.END);words.addView(description);}item.addView(words,new LinearLayout.LayoutParams(0,-2,1));item.addView(design.icon("right",MUTED,16));
                wrap.addView(item,new LinearLayout.LayoutParams(-1,-2));return wrap;}};
        view.setAdapter(ad);
        Runnable populate=()->{shown.clear();List<CommandCatalog.Entry> all=CommandCatalog.build(c.loops,c.skills);for(CommandCatalog.Entry entry:all)if(entry.matches(search.getText().toString(),filter[0]))shown.add(entry);ad.notifyDataSetChanged();summary.setText(c.commandsLoading>0?"正在同步工作区命令…":!c.commandsError.isEmpty()?c.commandsError+"加载失败 · 点击此处重试":shown.isEmpty()?"没有匹配项 · 仅显示已启用且允许控制台使用的技能":"共 "+shown.size()+" 项 · 选择技能或模式后可补充任务内容");for(MaterialButton tab:tabButtons)design.tone(tab,tab.getText().toString().equals(filter[0])?Ui.TINT:Color.TRANSPARENT,tab.getText().toString().equals(filter[0])?ACCENT:MUTED);};
        for(String name:new String[]{"全部","常用","Loop / 插件","技能"}){MaterialButton tab=design.chip(name,null,v->{filter[0]=name;populate.run();view.setSelection(0);});tabButtons.add(tab);categories.addView(tab);}
        summary.setOnClickListener(v->c.refreshCommands());
        search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int b,int f){}public void afterTextChanged(Editable e){}public void onTextChanged(CharSequence s,int a,int b,int n){populate.run();view.setSelection(0);}});
        box.requestFocus();BottomSheetDialog dialog=sheet("快捷命令","按需选择，无需输入斜杠",box);dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN|WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);box.requestFocus();trackPanel(dialog,populate);populate.run();
        // Keep the list scrollable even while the user explicitly opens search's keyboard.
        LinearLayout panel=(LinearLayout)box.getParent();panel.getViewTreeObserver().addOnGlobalLayoutListener(()->{
            if(!dialog.isShowing())return;android.graphics.Rect frame=new android.graphics.Rect();panel.getWindowVisibleDisplayFrame(frame);boolean keyboard=frame.height()<getResources().getDisplayMetrics().heightPixels*72/100;
            for(int i:new int[]{0,1,3,4})panel.getChildAt(i).setVisibility(keyboard?View.GONE:View.VISIBLE);
            tabs.setVisibility(keyboard?View.GONE:View.VISIBLE);summary.setVisibility(keyboard?View.GONE:View.VISIBLE);
            // The list receives the remaining full-panel height through its layout weight.
        });
        view.setOnItemClickListener((p,v,index,id)->{CommandCatalog.Entry entry=shown.get(index);dialog.dismiss();if(entry.category().equals("常用")){runContextCommand(entry.command());return;}String previous=c.draft;c.draft=entry.command()+" "+previous;c.saveDraft();c.emit();notice("已填入命令，可补充内容后发送");});
        c.refreshCommands();
    }
    private void runContextCommand(String command){
        if(command.equals("/new")||command.equals("/clear"))new MaterialAlertDialogBuilder(this).setTitle(command.equals("/new")?"开始新上下文？":"清空当前上下文？").setMessage(command.equals("/new")?"按服务端配置保存记忆，并重置当前上下文。输入草稿和待发附件会保留。":"智能体将不再使用当前上下文、压缩摘要和计划。输入草稿和待发附件会保留。").setNegativeButton("取消",null).setPositiveButton("继续",(d,n)->c.contextCommand(command)).show();
        else c.contextCommand(command);
    }
    private void updateUsage(){
        UsageSnapshot snapshot=c.transcript.metrics;boolean known=snapshot!=null&&snapshot.hasContext()&&snapshot.limit(c.activeContextLimit)>0;double value=known?snapshot.percent(c.activeContextLimit):0;
        // Ring = context usage, number inside = cache hit rate, so the percentage text is redundant.
        // The cache rate is a separate server fact: gating it on "context known" hid it whenever the
        // context estimate was absent, so the same session showed a ring on PC and a dash on mobile.
        double cache=snapshot!=null&&snapshot.hasCache()?snapshot.cachePercent():Double.NaN;
        boolean cacheKnown=Double.isFinite(cache);
        String signature=known+"|"+Math.round(value*10)+"|"+cacheKnown+"|"+(cacheKnown?Math.round(cache):-1);
        if(signature.equals(usageSignature))return;usageSignature=signature;
        int percent=cacheKnown?(int)Math.round(cache):0;
        // Reuse one drawable: a fresh one allocated a Paint, RectF and FontMetrics on every emit.
        if(usageDrawable==null){usageDrawable=new Ui.UsageBadge(known?value:0,percent,cacheKnown);usageBadge.setImageDrawable(usageDrawable);}
        else usageDrawable.set(known?value:0,percent,cacheKnown);
        usageBadge.setContentDescription((known?"上下文用量 "+UsageSnapshot.ratio(value):"上下文用量未知")+(cacheKnown?"，缓存命中率 "+UsageSnapshot.ratio(cache):"，缓存命中率未知"));
    }
    private void contextUsage(){
        hideKeyboard();LinearLayout content=column();content.setPadding(0,dp(12),0,0);
        Runnable populate=()->{content.removeAllViews();UsageSnapshot data=c.transcript.metrics;long limit=data==null?c.activeContextLimit:data.limit(c.activeContextLimit);boolean known=data!=null&&data.hasContext();double ratio=known?data.percent(c.activeContextLimit):0;
            LinearLayout card=column();card.setPadding(dp(20),dp(20),dp(20),dp(20));card.setBackground(design.shape(Ui.SURFACE,20,Ui.LINE));LinearLayout headline=row();TextView big=design.heading(known&&limit>0?UsageSnapshot.ratio(ratio):"等待上报",30);headline.addView(big,new LinearLayout.LayoutParams(0,-2,1));ImageView ring=new ImageView(this);ring.setImageDrawable(new Ui.UsageRing(known&&limit>0?ratio:-1,ratio>=90?Ui.DANGER:ratio>=75?Ui.WARNING:ACCENT));headline.addView(ring,new LinearLayout.LayoutParams(dp(40),dp(40)));card.addView(headline);design.gap(card,10);
            card.addView(text((known?UsageSnapshot.count(data.tokens()):"—")+" / "+(limit>0?UsageSnapshot.count(limit):"—")+" Tokens",14,INK));design.gap(card,8);card.addView(text("当前上下文占用 · 服务端估算",11,MUTED));content.addView(card);design.gap(content,18);
            content.addView(design.heading("会话缓存命中率",13));design.gap(content,6);content.addView(text(data!=null&&data.hasCache()?UsageSnapshot.ratio(data.cachePercent())+"  ·  "+UsageSnapshot.count(UsageSnapshot.number(data.usage,"session_cache_read_tokens"))+" / "+UsageSnapshot.count(UsageSnapshot.number(data.usage,"session_cache_eligible_input_tokens"))+" Tokens":"模型未上报",14,MUTED));
            if(data!=null&&UsageSnapshot.number(data.usage,"total_tokens")>0){design.gap(content,14);content.addView(text("最近一轮"+(data.usage.optBoolean("estimated")?"（估算）":"")+" · 输入 "+UsageSnapshot.count(UsageSnapshot.number(data.usage,"prompt_tokens"))+" / 输出 "+UsageSnapshot.count(UsageSnapshot.number(data.usage,"completion_tokens")),12,MUTED));}
            design.gap(content,16);TextView note=text(c.running?"任务正在进行，用量会随服务端上报更新。":"压缩会整理上下文，保留继续对话所需的信息。结果以服务端回复为准。",12,MUTED);note.setLineSpacing(dp(3),1);content.addView(note);design.gap(content,12);
            MaterialButton compact=design.button(c.running?"任务执行中":"压缩上下文","compress",true,v->{if(activePopup!=null)activePopup.dismiss();c.contextCommand("/compact");});compact.setEnabled(c.chat!=null&&!c.running&&!c.busy);content.addView(compact,new LinearLayout.LayoutParams(-1,dp(52)));
            MaterialButton fresh=design.button("开始新上下文","new",false,v->{if(activePopup!=null)activePopup.dismiss();runContextCommand("/new");});fresh.setEnabled(c.chat!=null&&!c.running&&!c.busy);content.addView(fresh,new LinearLayout.LayoutParams(-1,dp(52)));};
        populate.run();
        LinearLayout box=column();box.setPadding(dp(16),dp(14),dp(16),dp(12));
        box.addView(design.heading("上下文用量",16));
        box.addView(text("随当前对话更新",11,MUTED));
        ScrollView scroll=new ScrollView(this);scroll.setVerticalScrollBarEnabled(false);scroll.addView(content);
        box.addView(scroll,new LinearLayout.LayoutParams(-1,dp(380)));
        android.widget.PopupWindow dialog=anchoredPanel(box,usageBadge);
        trackPanel(dialog,populate);
    }
    /** 本地消息队列：追发不可用时暂存，回合结束后自动按序发送；支持编辑与删除。 */
    private void renderQueue(){
        if(queueBox==null||c==null)return;
        StringBuilder key=new StringBuilder();
        for(ChatController.Queued item:c.queue)key.append(item.id).append(':').append(item.text).append('|');
        String signature=key.toString();
        if(signature.equals(queueSignature))return;
        queueSignature=signature;queueBox.removeAllViews();
        if(c.queue.isEmpty())return;
        LinearLayout panel=column();
        panel.setBackground(design.shape(Ui.SOFT,16,0));
        panel.setPadding(dp(12),dp(8),dp(6),dp(4));
        LinearLayout header=row();
        header.addView(design.icon("clock",Ui.MUTED,14));
        TextView title=text("消息队列 ("+c.queue.size()+") · 回合结束后自动发送",11,Ui.MUTED);
        title.setPadding(dp(6),0,0,0);header.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        panel.addView(header);
        for(ChatController.Queued item:c.queue){
            LinearLayout line=row();
            line.setPadding(0,dp(2),0,0);
            TextView label=text(item.text,12,Ui.INK);
            label.setSingleLine(true);label.setEllipsize(TextUtils.TruncateAt.END);
            line.addView(label,new LinearLayout.LayoutParams(0,-2,1));
            line.addView(design.iconButton("编辑排队消息","edit",v->editQueued(item)));
            line.addView(design.iconButton("删除排队消息","close",v->c.removeQueued(item.id)));
            panel.addView(line);
        }
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2);
        params.setMargins(dp(8),dp(4),dp(8),dp(2));
        queueBox.addView(panel,params);
    }
    private void editQueued(ChatController.Queued item){
        EditText field=field("排队消息",item.text);
        new MaterialAlertDialogBuilder(this).setTitle("编辑排队消息").setView(field)
            .setNegativeButton("取消",null)
            .setPositiveButton("保存",(d,w)->c.editQueued(item.id,field.getText().toString()))
            .show();
    }

    private void renderAttachments(){
        String signature=c.attachments.toString();if(signature.equals(attachmentSignature))return;attachmentSignature=signature;attachmentBox.removeAllViews();
        for(JSONObject item:c.attachments){
            boolean photo="image".equals(item.optString("type"))&&!item.optString("image_url").isEmpty();
            LinearLayout chip=row();chip.setPadding(dp(6),dp(4),dp(6),dp(4));chip.setBackground(design.shape(Ui.SOFT,14,Ui.LINE));
            if(photo){
                // Show what is about to be sent: a name-only chip gave no way to check the picture.
                ImageView thumb=new ImageView(this);
                thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
                thumb.setBackground(design.shape(Ui.SURFACE,10,Ui.LINE));
                chip.addView(thumb,new LinearLayout.LayoutParams(dp(44),dp(44)));
                loadToolImage(c.api(),item.optString("image_url"),thumb);
            }else chip.addView(design.icon("file",Ui.ACCENT,20));
            TextView name=text(item.optString("file_name"),12,INK);
            name.setSingleLine(true);name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            name.setPadding(dp(10),0,dp(6),0);
            chip.addView(name,new LinearLayout.LayoutParams(0,-2,1));
            chip.addView(design.iconButton("移除附件："+item.optString("file_name"),"close",v->{c.attachments.remove(item);c.emit();}),new LinearLayout.LayoutParams(dp(32),dp(32)));
            LinearLayout.LayoutParams chipParams=new LinearLayout.LayoutParams(-1,dp(56));
            chipParams.bottomMargin=dp(6);attachmentBox.addView(chip,chipParams);
        }
    }
    private void renderApprovals(){
        String signature=c.approvals.toString();if(signature.equals(approvalSignature))return;approvalSignature=signature;approvalBox.removeAllViews();
        ViewGroup.LayoutParams layout=approvalBox.getParent() instanceof View?((View)approvalBox.getParent()).getLayoutParams():null;
        if(layout!=null){layout.height=c.approvals.length()>0?dp(160):0;((View)approvalBox.getParent()).setLayoutParams(layout);}
        for(int i=0;i<c.approvals.length();i++){JSONObject a=c.approvals.optJSONObject(i);LinearLayout box=column();box.setBackground(design.shape(Ui.WARNING_BG,20,Ui.WARNING_LINE));box.setPadding(dp(16),dp(14),dp(16),dp(8));
            LinearLayout heading=row();heading.addView(design.icon("shield",Ui.WARNING,20));TextView title=design.heading("需要你的确认",13);title.setPadding(dp(8),0,0,0);heading.addView(title);box.addView(heading);design.gap(box,8);
            String summary=Json.text(a.opt("reasoning"));if(summary.isEmpty())summary=Json.text(a.opt("tool_params"));TextView brief=text(a.optString("tool_name")+" · "+summary,11,MUTED);brief.setMaxLines(2);brief.setEllipsize(TextUtils.TruncateAt.END);brief.setLineSpacing(dp(3),1);box.addView(brief);design.gap(box,6);
            LinearLayout actions=row();MaterialButton details=design.button("查看详情",null,false,v->approvalDetails(a));design.tone(details,Color.TRANSPARENT,MUTED);actions.addView(details);actions.addView(new View(this),new LinearLayout.LayoutParams(0,1,1));actions.addView(button("拒绝",v->{EditText reason=field("拒绝原因（可选）","");new MaterialAlertDialogBuilder(this).setTitle("拒绝工具调用").setView(reason).setPositiveButton("拒绝",(d,n)->c.decide(a,false,reason.getText().toString(),"exact")).setNegativeButton("取消",null).show();}));MaterialButton allow=design.button("批准","check",true,v->c.decide(a,true,"","exact"));LinearLayout.LayoutParams allowParams=new LinearLayout.LayoutParams(-2,dp(48));allowParams.leftMargin=dp(8);actions.addView(allow,allowParams);box.addView(actions);approvalBox.addView(box);}
    }
    private void approvalDetails(JSONObject a){
        ScrollView scroll=new ScrollView(this);TextView detail=text(Json.text(a),14,INK);detail.setTextIsSelectable(true);scroll.addView(detail);
        new MaterialAlertDialogBuilder(this).setTitle("审批详情").setView(scroll).setPositiveButton("批准本次",(d,n)->c.decide(a,true,"","exact")).setNeutralButton("批准同类",(d,n)->c.decide(a,true,"","similar")).setNegativeButton("返回",null).show();
    }
    private boolean allowNavigation(String key){
        long now=SystemClock.elapsedRealtime(),previous=lastNavigation.getOrDefault(key,0L);
        if(now-previous<2500)return false;
        lastNavigation.put(key,now);return true;
    }
    private void openPage(String key,Intent intent){if(allowNavigation(key)){startActivity(intent);overridePendingTransition(R.anim.push_enter,R.anim.push_exit);}}
    private static final class MoreItem {
        final String header,title,icon;final boolean chevron,danger;final Runnable action;
        MoreItem(String header){this.header=header;this.title=null;this.icon=null;this.chevron=false;this.danger=false;this.action=null;}
        MoreItem(String title,String icon,boolean chevron,boolean danger,Runnable action){this.header=null;this.title=title;this.icon=icon;this.chevron=chevron;this.danger=danger;this.action=action;}
        boolean isHeader(){return header!=null;}
    }
    private void more(){
        List<MoreItem> items=new ArrayList<>();
        items.add(new MoreItem("对话"));
        items.add(new MoreItem("搜索当前对话","search",true,false,this::searchMessages));
        items.add(new MoreItem("智能体工作区","folder",true,false,this::openWorkspaceSheet));
        items.add(new MoreItem("导出当前对话","download",false,false,this::exportChat));
        items.add(new MoreItem("刷新 / 重连","loop",false,false,()->{
            if(allowNavigation("reconnect")){notice("正在刷新…");if("home".equals(screen)){loadHomeChats();c.refreshChatGroups();}else{c.statusError=false;c.status="正在重新连接…";c.emit();c.refreshCatalog();c.refreshChats(false);c.refreshChatGroups();if(c.chat!=null)c.reconnect();}}
        }));
        items.add(new MoreItem("智能体","agent",true,false,()->openPage("agents",new Intent(this,AgentsActivity.class))));
        items.add(new MoreItem("技能","spark",true,false,()->openPage("skills",new Intent(this,SkillsActivity.class))));
        items.add(new MoreItem("工具","tool",true,false,()->openPage("tools",new Intent(this,ToolsActivity.class))));
        items.add(new MoreItem("技能池管理","folder",true,false,()->openPage("skill-pool",new Intent(this,SkillsActivity.class).putExtra("pool",true))));
        items.add(new MoreItem("插件管理","plug",true,false,()->openPage("plugins",new Intent(this,PluginsActivity.class))));
        items.add(new MoreItem("定时任务","clock",true,false,()->openPage("cron",new Intent(this,CronActivity.class))));
        items.add(new MoreItem("备份","archive",true,false,()->openPage("backups",new Intent(this,BackupsActivity.class))));
        items.add(new MoreItem("MCP 服务器","link",true,false,()->openPage("mcp",new Intent(this,McpActivity.class))));
        items.add(new MoreItem("检查点","history",true,false,()->openPage("checkpoints",new Intent(this,CheckpointsActivity.class))));
        items.add(new MoreItem("Git 状态","branch",true,false,()->openPage("git",new Intent(this,GitActivity.class))));
        items.add(new MoreItem("账号与连接"));
        items.add(new MoreItem("个人中心","paw",true,false,()->openPage("account",new Intent(this,AccountActivity.class))));
        items.add(new MoreItem("切换账户","server",true,false,this::accounts));
        items.add(new MoreItem("连接设置","settings",true,false,()->showLogin(c.accountId)));
        items.add(new MoreItem("退出登录","ban",false,true,()->confirm("退出登录？","将清除本机登录令牌，需要重新输入密码才能登录。","退出登录",()->c.logout())));
        items.add(new MoreItem("应用"));
        items.add(new MoreItem("运行配置","settings",true,false,()->openPage("settings-1",new Intent(this,SettingsActivity.class).putExtra("page",0))));
        items.add(new MoreItem("环境变量管理","settings",true,false,()->openPage("settings-2",new Intent(this,SettingsActivity.class).putExtra("page",1))));
        items.add(new MoreItem("Token 消耗分析","clock",true,false,()->openPage("settings-3",new Intent(this,SettingsActivity.class).putExtra("page",2))));
        items.add(new MoreItem("检查更新 · "+updater.version(),"download",false,false,()->updater.check(true)));
        BottomSheetDialog[] dialogRef={null};
        ListView view=panelList();view.setDividerHeight(0);view.setAdapter(new BaseAdapter(){
            public int getCount(){return items.size();}public Object getItem(int p){return items.get(p);}public long getItemId(int p){return p;}
            public int getViewTypeCount(){return 2;}public int getItemViewType(int p){return items.get(p).isHeader()?0:1;}public boolean isEnabled(int p){return !items.get(p).isHeader();}
            public View getView(int p,View reuse,ViewGroup parent){
                MoreItem item=items.get(p);
                if(item.isHeader()){TextView header=text(item.header,11,MUTED);header.setPadding(dp(4),dp(12),dp(4),dp(4));return header;}
                LinearLayout itemRow=row();itemRow.setPadding(dp(8),dp(12),dp(8),dp(12));itemRow.setBackground(design.ripple(BG,12));
                itemRow.addView(design.icon(item.icon,item.danger?Ui.DANGER:MUTED,20));LinearLayout.LayoutParams textParams=new LinearLayout.LayoutParams(0,-2,1);textParams.leftMargin=dp(12);
                TextView label=design.heading(item.title,14);if(item.danger)label.setTextColor(Ui.DANGER);itemRow.addView(label,textParams);
                if(item.chevron)itemRow.addView(design.icon("right",MUTED,16));
                itemRow.setContentDescription(item.title);return itemRow;
            }});
        LinearLayout box=column();box.addView(view,new LinearLayout.LayoutParams(-1,0,1));
        dialogRef[0]=sheet("更多","账号、智能体与应用设置",box);
        view.setOnItemClickListener((p,v,i,id)->{MoreItem item=items.get(i);if(item.isHeader()||item.action==null)return;dialogRef[0].dismiss();item.action.run();});
    }
    private void accounts(){
        if(screen.equals("chat"))hideKeyboard();
        ArrayList<JSONObject> items=new ArrayList<>();for(int i=0;i<c.accounts.length();i++){JSONObject a=c.accounts.optJSONObject(i);if(a!=null)items.add(a);}
        LinearLayout box=column();ListView view=panelList();view.setContentDescription("账户列表");
        // Size the list to its rows (up to three) instead of letting it take the whole panel: with
        // one account the old weight-1 layout left a blank area taller than the phone's keyboard.
        box.addView(view,new LinearLayout.LayoutParams(-1,dp(72)*Math.min(Math.max(1,items.size()),3)));design.gap(box,12);
        MaterialButton add=design.button("添加账户","plus",true,v->{});box.addView(add,new LinearLayout.LayoutParams(-1,dp(52)));
        view.setAdapter(new BaseAdapter(){public int getCount(){return items.size();}public Object getItem(int p){return items.get(p);}public long getItemId(int p){return p;}
            public View getView(int p,View convert,ViewGroup parent){
                JSONObject a=items.get(p);boolean current=Json.str(a,"id").equals(c.accountId);
                LinearLayout item=row();item.setPadding(dp(14),dp(12),dp(10),dp(12));item.setBackground(design.shape(current?Ui.TINT:Ui.SURFACE,16,0));
                ImageView icon=design.icon("server",current?ACCENT:MUTED,22);LinearLayout.LayoutParams iconParams=new LinearLayout.LayoutParams(dp(22),dp(22));iconParams.rightMargin=dp(12);item.addView(icon,iconParams);
                LinearLayout words=column();TextView name=design.heading(Accounts.label(a),13);name.setMaxLines(1);name.setEllipsize(TextUtils.TruncateAt.END);words.addView(name);design.gap(words,4);
                String user=Json.str(a,"username"),host=Accounts.host(Json.str(a,"base")),state=a.optBoolean("anonymous")?"免登录":c.signedIn(a)?"已登录":"未登录";
                String where=Json.str(a,"name").isBlank()?"":(user.isEmpty() || a.optBoolean("anonymous")?host:user+" @ "+host)+" · ";
                TextView detail=text(where+(current?"当前 · ":"")+state,11,MUTED);detail.setMaxLines(2);detail.setEllipsize(TextUtils.TruncateAt.END);words.addView(detail);
                item.addView(words,new LinearLayout.LayoutParams(0,-2,1));item.addView(design.icon(current?"check":"right",current?ACCENT:MUTED,current?18:16));return item;
            }});
        BottomSheetDialog dialog=sheet("账户","点击切换，长按管理。每个账户的服务器、登录状态和对话互不影响",box,true);
        add.setOnClickListener(v->{dialog.dismiss();showLogin("");});
        view.setOnItemClickListener((p,v,i,id)->{dialog.dismiss();switchTo(Json.str(items.get(i),"id"));});
        view.setOnItemLongClickListener((p,v,i,id)->{dialog.dismiss();accountActions(items.get(i));return true;});
    }
    private void switchTo(String id){
        doSwitchTo(id);
    }
    private void doSwitchTo(String id){
        c.cancelLogin();c.switchAccount(id);
        if(c.loggedIn){if(!screen.equals("home"))showHome();}
        else if(!screen.equals("login") || !loginTarget.equals(c.accountId))showLogin(c.accountId);
    }
    private void accountActions(JSONObject account){
        String id=Json.str(account,"id");List<String> items=new ArrayList<>(List.of("编辑连接","重命名"));if(c.signedIn(account))items.add("退出登录");items.add("删除账户");
        new MaterialAlertDialogBuilder(this).setTitle(Accounts.label(account)).setItems(items.toArray(new String[0]),(d,i)->{switch(items.get(i)){
            case "编辑连接"->showLogin(id);
            case "重命名"->{EditText name=field("账户名称（留空则显示服务器）",Json.str(account,"name"));new MaterialAlertDialogBuilder(this).setTitle("重命名账户").setView(name).setPositiveButton("保存",(x,n)->c.renameAccount(id,name.getText().toString())).setNegativeButton("取消",null).show();}
            case "退出登录"->new MaterialAlertDialogBuilder(this).setTitle("退出此账户？").setMessage("将清除该账户在本机的登录令牌和记住的密码，账户记录会保留。").setNegativeButton("取消",null).setPositiveButton("退出登录",(x,n)->c.logout(id)).show();
            default->new MaterialAlertDialogBuilder(this).setTitle("删除此账户？").setMessage("将从本机删除该账户的服务器地址、登录令牌、记住的密码和本地草稿。服务器上的对话不受影响。").setNegativeButton("取消",null).setPositiveButton("删除",(x,n)->{c.removeAccount(id);if(screen.equals("login") && loginTarget.equals(id))showLogin(c.accountId);}).show();
        }}).show();
    }
    private int statusBarHeightPx(){int id=getResources().getIdentifier("status_bar_height","dimen","android");return id>0?getResources().getDimensionPixelSize(id):0;}
    private BottomSheetDialog compactSheet(String title,String subtitle,View body){return sheet(title,subtitle,body,true);}
    // ---------------------------------------------------------------------------------------------
    // Process detail / timeline sheets
    // ---------------------------------------------------------------------------------------------

    /** Tool/thinking detail opened from the transcript; {@code overviewId} adds a back-to-list arrow. */
    void showProcessDetail(Transcript.Row row){showProcessDetail(row,null);}

    private void showProcessDetail(Transcript.Row row,String overviewId){
        if(row==null)return;
        // A survey step opens the answer review, never the raw question_modal argument JSON.
        if(SurveySheet.survey(row)){openSurveySheet(row);return;}
        clearLiveSheet();
        processSheet(processTitle(row),overviewId==null?null:()->showProcessOverview(overviewId),processBody(row));
    }

    /** "已处理" overview: every step of one segment, in call order, with a dashed timeline rail. */
    void showProcessOverview(String segmentId){
        List<Transcript.Row> steps=ProcessGroups.segment(c.transcript.rows(),segmentId);
        if(steps.isEmpty())return;
        clearLiveSheet();
        LinearLayout body=column();
        for(int i=0;i<steps.size();i++){
            final Transcript.Row step=steps.get(i);
            body.addView(processOverviewRow(step,i==0,i==steps.size()-1,()->showProcessDetail(step,segmentId)));
        }
        processSheet("查看全部步骤",null,body);
    }

    private String processTitle(Transcript.Row row){
        if(row.kind.equals("thinking"))return "深度思考";
        return switch(ToolCardClassifier.kind(row.title)){
            case TERMINAL -> "执行命令";
            case SEARCH -> "搜索";
            case FILE -> "文件操作";
            default -> "工具详情";
        };
    }

    private View processBody(Transcript.Row row){
        LinearLayout body=column();
        if(row.kind.equals("thinking")){
            String source=row.text.isBlank()?"没有记录到思考内容。":row.text;
            TextView thought=text(source,14,INK);
            thought.setLineSpacing(dp(5),1);thought.setTextIsSelectable(true);
            body.addView(thought);
            liveProcessId=row.id;liveProcessView=thought;liveProcessSource=source;
            return body;
        }
        String command=ToolCardClassifier.command(row);
        String path=ToolCardClassifier.path(row);
        String query=ToolCardClassifier.query(row);
        if(!command.isEmpty()){processSection(body,"命令");body.addView(processCode(command,true));}
        else if(!path.isEmpty()){processSection(body,"路径");body.addView(processCode(path,false));}
        else if(!query.isEmpty()){processSection(body,"查询");body.addView(processCode(query,false));}
        else if(!row.params.isBlank()){processSection(body,"参数");body.addView(processCode(row.params,false));}
        if(row.failed){
            // The red summary sits directly above the output it explains, matching the reference:
            // the section title stays neutral so the error reads as a state, not another heading.
            TextView failed=text("执行失败",13,Ui.DANGER);
            failed.setTypeface(Ui.medium());
            LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2);
            params.topMargin=dp(14);body.addView(failed,params);
        }
        processSection(body,"输出");
        body.addView(processCode(row.text.isBlank()?"无输出":row.text,true));
        return body;
    }

    private void processSection(LinearLayout body,String label){
        TextView title=text(label,12,MUTED);
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2);
        params.topMargin=dp(14);params.bottomMargin=dp(6);
        body.addView(title,params);
    }

    /** Monospace, selectable code/output box; long output starts collapsed and can be expanded. */
    private View processCode(String code,boolean colorize){
        LinearLayout wrap=column();
        TextView view=text("",12,INK);
        view.setTypeface(Typeface.MONOSPACE);view.setTextIsSelectable(true);
        view.setPadding(dp(12),dp(10),dp(12),dp(10));
        view.setBackground(design.shape(Ui.SOFT,14,Ui.LINE));view.setLineSpacing(dp(4),1);
        final int limit=4000;boolean longText=code.length()>limit;
        applyCode(view,longText?code.substring(0,2000)+"\n…":code,colorize);
        wrap.addView(view,new LinearLayout.LayoutParams(-1,-2));
        if(longText){
            MaterialButton[] expand={null};
            MaterialButton all=design.chip("展开全部 · "+code.length()+" 字符","down",v->{
                applyCode(view,code,colorize);
                if(expand[0]!=null)wrap.removeView(expand[0]);
            });
            expand[0]=all;
            LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-2,-2);
            params.topMargin=dp(6);wrap.addView(all,params);
        }
        return wrap;
    }

    private void applyCode(TextView view,String code,boolean colorize){
        if(!colorize){view.setText(code);return;}
        SpannableString colored=new SpannableString(code);
        for(SyntaxHighlight.Span span:SyntaxHighlight.spans(code)){
            int color=switch(span.kind){
                case KEYWORD -> ACCENT;
                case STRING -> Ui.SUCCESS;
                case COMMENT -> MUTED;
            };
            colored.setSpan(new ForegroundColorSpan(color),span.start,span.end,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        view.setText(colored);
    }

    private View processOverviewRow(Transcript.Row step,boolean first,boolean last,Runnable open){
        LinearLayout row=row();row.setMinimumHeight(dp(48));
        FrameLayout rail=new FrameLayout(this);
        rail.addView(new TimelineRail(this,first,last),new FrameLayout.LayoutParams(dp(24),-1));
        ImageView mark=new ImageView(this);
        boolean failed=step.failed,interrupted=step.interrupted,running=!step.done&&!failed&&!interrupted;
        String icon=failed?"warning":interrupted?"ban":step.kind.equals("thinking")?"spark":"check";
        int color=failed?Ui.DANGER:interrupted?Ui.MUTED:step.kind.equals("thinking")?Ui.MUTED:Ui.SUCCESS;
        mark.setImageDrawable(new Ui.Glyph(running?"spark":icon,running?Ui.ACCENT:color));
        mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        rail.addView(mark,new FrameLayout.LayoutParams(dp(18),dp(18),Gravity.CENTER));
        row.addView(rail,new LinearLayout.LayoutParams(dp(24),dp(48)));
        TextView label=text(MessageAdapter.processLabel(step),13,failed?Ui.DANGER:MUTED);
        label.setSingleLine(true);label.setEllipsize(TextUtils.TruncateAt.END);
        label.setPadding(dp(10),0,dp(6),0);
        row.addView(label,new LinearLayout.LayoutParams(0,-2,1));
        row.addView(design.icon("right",MUTED,15));
        row.setContentDescription(MessageAdapter.processLabel(step)+"，打开详情");
        row.setOnClickListener(v->open.run());
        return row;
    }

    /** Full-height sheet with a centred title, optional back arrow and a close button. */
    private BottomSheetDialog processSheet(String title,Runnable back,View content){
        if(activePanel!=null)activePanel.dismiss();
        BottomSheetDialog dialog=new BottomSheetDialog(this){
            @Override public void onBackPressed(){
                if(processPanelBack!=null){
                    Runnable action=processPanelBack;processPanelBack=null;action.run();
                }else super.onBackPressed();
            }
        };
        processPanelBack=back;
        LinearLayout box=column();box.setPadding(dp(20),dp(10),dp(20),dp(16));
        View handle=new View(this);handle.setBackground(design.shape(Ui.LINE,3,0));
        LinearLayout.LayoutParams handleParams=new LinearLayout.LayoutParams(dp(32),dp(4));handleParams.gravity=Gravity.CENTER_HORIZONTAL;
        box.addView(handle,handleParams);design.gap(box,16);

        LinearLayout heading=row();
        View left;
        if(back!=null){
            View backButton=design.topCircleButton("返回","back",null);
            backButton.setOnClickListener(v->{processPanelBack=null;dialog.dismiss();back.run();});
            left=backButton;
        }else{
            left=new View(this);
        }
        heading.addView(left,new LinearLayout.LayoutParams(dp(40),dp(40)));
        TextView name=design.heading(title,17);name.setGravity(Gravity.CENTER);
        heading.addView(name,new LinearLayout.LayoutParams(0,-2,1));
        View closeButton=design.topCircleButton("关闭面板","close",v->{processPanelBack=null;dialog.dismiss();});
        heading.addView(closeButton,new LinearLayout.LayoutParams(dp(40),dp(40)));
        box.addView(heading);design.gap(box,12);

        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(false);scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(content,new FrameLayout.LayoutParams(-1,-2));
        box.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        liveProcessScroll=scroll;
        // Follow the reasoning only while the sheet is at/near the bottom. Scrolling up to read an
        // earlier paragraph pauses the follow instead of fighting the user on every delta.
        scroll.setOnScrollChangeListener((v,x,y,oldX,oldY)->{
            if(liveProcessId!=null&&liveProcessScroll==v)liveProcessFollow=!v.canScrollVertically(1);
        });
        // Text is appended before this frame's layout pass. Scrolling in postOnAnimation used the
        // old height and snapped back to the top; pre-draw runs after layout and scrolls down.
        scroll.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener(){
            @Override public boolean onPreDraw(){
                if(liveProcessScroll==scroll&&liveProcessId!=null&&liveProcessFollow&&liveProcessPendingScroll){
                    View child=scroll.getChildAt(0);
                    if(child!=null&&child.getHeight()>0){
                        liveProcessPendingScroll=false;
                        scroll.scrollTo(0,child.getHeight());
                    }
                }
                return true;
            }
        });

        dialog.setContentView(box,new ViewGroup.LayoutParams(-1,-1));
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        box.setBackground(design.shapeTop(BG,28));
        View frame=dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
        if(frame!=null){
            frame.setBackground(design.shapeTop(BG,28));
            frame.getLayoutParams().height=ViewGroup.LayoutParams.MATCH_PARENT;frame.requestLayout();
        }
        BottomSheetBehavior<?> behavior=dialog.getBehavior();behavior.setFitToContents(false);behavior.setSkipCollapsed(true);behavior.setDraggable(false);behavior.setExpandedOffset(dp(44));behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
        dialog.getWindow().setDimAmount(0.4f);
        dialog.show();
        if(frame!=null)frame.post(()->{View container=dialog.findViewById(com.google.android.material.R.id.container);
            if(container==null||container.getHeight()==0)return;
            int usable=container.getHeight()-dp(44);
            if(usable>0&&frame.getLayoutParams().height!=usable){frame.getLayoutParams().height=usable;frame.requestLayout();}});
        // trackPanel installs its own dismiss listener, so clear the live view here instead of
        // overwriting it; a stale TextView would keep receiving text after the sheet is gone.
        activePanel=dialog;panelScope=c.scope();panelRefresh=null;
        // Opening a long, already-streaming reasoning chain should land on its newest text too.
        followProcessBottom();
        dialog.setOnDismissListener(d->{
            if(activePanel==dialog){activePanel=null;panelRefresh=null;processPanelBack=null;}
            clearLiveSheet();
        });
        return dialog;
    }

    /** Scrolls a live reasoning sheet after the next layout pass, never over a user's scroll-up. */
    private void followProcessBottom(){
        if(liveProcessScroll==null||liveProcessId==null||!liveProcessFollow)return;
        liveProcessPendingScroll=true;
        // Make sure a frame is scheduled even when the text setText did not change the hierarchy.
        liveProcessScroll.invalidate();
    }

    private void clearLiveSheet(){
        liveProcessId=null;liveProcessView=null;liveProcessSource="";liveProcessScroll=null;liveProcessFollow=true;liveProcessPendingScroll=false;
    }

    /** Applies stream deltas to an open thinking sheet without rebuilding the dialog. */
    private void refreshProcessSheetLive(){
        if(liveProcessId==null||liveProcessView==null)return;
        for(Transcript.Row row:c.transcript.rows()){
            if(!row.id.equals(liveProcessId))continue;
            String text=row.text.isBlank()?"（思考中…）":row.text;
            if(text.equals(liveProcessSource))return;
            liveProcessSource=text;liveProcessView.setText(text);
            followProcessBottom();
            return;
        }
    }

    BottomSheetDialog sheet(String title,String subtitle,View body){return sheet(title,subtitle,body,false);}
    BottomSheetDialog sheet(String title,String subtitle,View body,boolean compact){
        if(activePanel!=null)activePanel.dismiss();processPanelBack=null;
        BottomSheetDialog dialog=new BottomSheetDialog(this);LinearLayout box=column();box.setPadding(dp(20),dp(10),dp(20),dp(16));box.setBackground(design.shape(BG,28,0));
        View handle=new View(this);handle.setBackground(design.shape(Ui.LINE,3,0));LinearLayout.LayoutParams handleParams=new LinearLayout.LayoutParams(dp(32),dp(4));handleParams.gravity=Gravity.CENTER_HORIZONTAL;box.addView(handle,handleParams);design.gap(box,16);
        LinearLayout heading=row();TextView name=design.heading(title,20);
        // A chat's name can be the entire first prompt (the server falls back to it); unbounded
        // wrapping here pushed every action button off screen. Two lines is enough to identify it.
        name.setMaxLines(2);name.setEllipsize(TextUtils.TruncateAt.END);
        heading.addView(name,new LinearLayout.LayoutParams(0,-2,1));heading.addView(design.iconButton("关闭面板","close",v->dialog.dismiss()));box.addView(heading);if(!subtitle.isEmpty()){TextView sub=text(subtitle,11,MUTED);sub.setLineSpacing(dp(3),1);box.addView(sub);design.gap(box,12);}
        if(!compact && body instanceof LinearLayout content){for(int i=0;i<content.getChildCount();i++){View child=content.getChildAt(i);if(child instanceof ListView||child instanceof ScrollView)child.setLayoutParams(new LinearLayout.LayoutParams(-1,0,1));}}
        box.addView(body,compact?new LinearLayout.LayoutParams(-1,-2):new LinearLayout.LayoutParams(-1,0,1));
        dialog.setContentView(box,new ViewGroup.LayoutParams(-1,-1));
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        // A full-screen panel sits flush with the bottom edge, so only its top corners stay rounded;
        // rounding the bottom would let the dimmed backdrop show through as a grey band.
        box.setBackground(compact?design.shape(BG,28,0):design.shapeTop(BG,28));
        View frame=dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
        if(frame!=null){frame.setBackground(compact?design.shape(BG,28,0):design.shapeTop(BG,28));
            // BottomSheetBehavior positions the sheet at expandedOffset from the top, so a MATCH_PARENT sheet
            // overflows the bottom by exactly that offset. Size it to container height minus the offset.
            frame.getLayoutParams().height=compact?ViewGroup.LayoutParams.WRAP_CONTENT:ViewGroup.LayoutParams.MATCH_PARENT;frame.requestLayout();}
        BottomSheetBehavior<?> behavior=dialog.getBehavior();behavior.setFitToContents(compact);behavior.setSkipCollapsed(true);behavior.setDraggable(false);if(!compact)behavior.setExpandedOffset(dp(44));behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
        dialog.getWindow().setDimAmount(0.4f);
        dialog.show();
        if(!compact && frame!=null){frame.post(()->{View container=dialog.findViewById(com.google.android.material.R.id.container);
            if(container==null||container.getHeight()==0)return;
            int usable=container.getHeight()-dp(44);
            if(usable>0 && frame.getLayoutParams().height!=usable){frame.getLayoutParams().height=usable;frame.requestLayout();}});}
        trackPanel(dialog,null);return dialog;
    }
    private ListView panelList(){ListView list=new ListView(this);list.setDivider(null);list.setDividerHeight(dp(4));list.setSelector(design.ripple(Ui.SOFT,16));list.setVerticalScrollBarEnabled(false);return list;}
    private BaseAdapter choiceAdapter(List<String> labels){return new BaseAdapter(){
        public int getCount(){return labels.size();}public Object getItem(int p){return labels.get(p);}public long getItemId(int p){return p;}
        public View getView(int position,View convert,ViewGroup parent){String[] parts=labels.get(position).split("\n",2);LinearLayout item=row();item.setPadding(dp(14),dp(14),dp(10),dp(14));item.setBackground(design.shape(Ui.SURFACE,16,0));LinearLayout words=column();TextView label=design.heading(parts[0],13);label.setMaxLines(2);label.setEllipsize(TextUtils.TruncateAt.END);words.addView(label);if(parts.length>1){design.gap(words,5);TextView sub=text(parts[1],11,MUTED);sub.setLineSpacing(dp(3),1);words.addView(sub);}item.addView(words,new LinearLayout.LayoutParams(0,-2,1));item.addView(design.icon("right",MUTED,16));return item;}
    };}
    private void showChoices(String title,String subtitle,List<String> labels,java.util.function.IntConsumer selected){
        ListView choices=panelList();choices.setAdapter(choiceAdapter(labels));BottomSheetDialog dialog=sheet(title,subtitle,choices);choices.setOnItemClickListener((p,v,index,id)->{dialog.dismiss();selected.accept(index);});
    }
    private void showModelList(List<String> names,java.util.function.IntConsumer selected){
        showSearchList("模型设置",names,selected,true);
    }
    private void showSearchList(String title,List<String> names,java.util.function.IntConsumer selected){
        showSearchList(title,names,selected,false);
    }
    private void showSearchList(String title,List<String> names,java.util.function.IntConsumer selected,boolean modelSelection){
        LinearLayout box=column();Button thinkingButton=design.button("思考强度", "spark",false,v->{});box.addView(thinkingButton,new LinearLayout.LayoutParams(-1,dp(48)));
        EditText search=field(modelSelection?"搜索模型":"搜索","");box.addView(search);design.gap(box,12);ListView view=panelList();box.addView(view,new LinearLayout.LayoutParams(-1,0,1));
        ArrayList<String> labels=new ArrayList<>(names);ArrayList<Integer> indices=new ArrayList<>();for(int i=0;i<names.size();i++)indices.add(i);
        BaseAdapter listAdapter=choiceAdapter(labels);view.setAdapter(listAdapter);
        BottomSheetDialog dialog=sheet(title,modelSelection?("当前模型："+currentModelLabel()+"\n"+(c.sessionModels?"模型与思考选项作用于当前对话":"此服务器的模型选择作用于当前工作区")):"搜索并定位当前对话中的消息",box);
        Runnable refresh=()->{boolean supported=modelSelection&&!c.thinkingLoading&&!ThinkingOptions.levels(c.sessionModels,c.thinking).isEmpty();thinkingButton.setVisibility(supported?View.VISIBLE:View.GONE);thinkingButton.setEnabled(!c.busy&&!c.running);thinkingButton.setText("思考强度 · "+ThinkingOptions.label(ThinkingOptions.effectiveLevel(c.thinking)));thinkingButton.setContentDescription("当前模型思考强度");};
        thinkingButton.setOnClickListener(v->{dialog.dismiss();thinking();});trackPanel(dialog,refresh);refresh.run();
        search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int b,int f){}public void afterTextChanged(Editable e){}public void onTextChanged(CharSequence s,int a,int b,int n){labels.clear();indices.clear();String q=s.toString().toLowerCase(Locale.ROOT);for(int i=0;i<names.size();i++)if(names.get(i).toLowerCase(Locale.ROOT).contains(q)){labels.add(names.get(i));indices.add(i);}listAdapter.notifyDataSetChanged();}});
        view.setOnItemClickListener((p,v,pos,id)->{dialog.dismiss();selected.accept(indices.get(pos));});
    }
    private void chatActions(JSONObject chat){
        String path="/chats/"+ApiClient.enc(chat.optString("id"));
        String[] items={"刷新对话","重命名",chat.optBoolean("pinned")?"取消置顶":"置顶","移动分组",chat.optBoolean("archived")?"取消归档":"归档","清除会话缓存","删除"};
        ListView actions=panelList();actions.setAdapter(choiceAdapter(Arrays.asList(items)));actions.setLayoutParams(new LinearLayout.LayoutParams(-1,dp(7*64)));
        BottomSheetDialog dialog=compactSheet(chat.optString("name"),"对话操作",actions);
        actions.setOnItemClickListener((p,v,i,id)->{
            dialog.dismiss();
            if(i==0){notice("正在刷新对话…");c.open(chat);}
            else if(i==1){EditText name=field("对话名称",chat.optString("name"));new MaterialAlertDialogBuilder(this).setTitle("重命名").setView(name).setPositiveButton("保存",(x,n)->{String value=name.getText().toString().trim();if(!value.isEmpty())updateChat("PUT",path,Json.obj("name",value),chat);}).setNegativeButton("取消",null).show();}
            else if(i==2)updateChat("PUT",path,Json.obj("pinned",!chat.optBoolean("pinned")),chat);
            else if(i==3)moveChatGroup(chat);
            else if(i==4)updateChat("POST",path+(chat.optBoolean("archived")?"/unarchive":"/archive"),null,chat);
            else if(i==5)new MaterialAlertDialogBuilder(this).setTitle("清除会话缓存？").setMessage("将删除此对话在本机的消息缓存并重新从远端读取；不会删除服务器上的对话记录。").setNegativeButton("取消",null).setPositiveButton("清除",(x,n)->clearChatCache(chat)).show();
            else new MaterialAlertDialogBuilder(this).setTitle("删除此对话？").setMessage("服务端对话记录将被删除，无法在 App 中撤销。").setNegativeButton("取消",null).setPositiveButton("删除",(x,n)->updateChat("DELETE",path,null,chat)).show();
        });
    }
    private void clearChatCache(JSONObject chat){
        String chatId=chat.optString("id");
        boolean wasOpen="chat".equals(screen)&&c.chat!=null&&chatId.equals(Json.str(c.chat,"id"));
        c.clearChatCache(chatId,()->{
            notice("已清除会话缓存");
            if(wasOpen&&"chat".equals(screen)&&c.chat!=null&&chatId.equals(Json.str(c.chat,"id")))c.open(Json.copy(c.chat));
        });
    }
    private void moveChatGroup(JSONObject chat){
        c.task(a->Json.array(a.call("GET","/chats/groups",null)),groups->{
            if(!c.chatGroups.toString().equals(groups.toString())){c.chatGroups=groups;c.groupsVersion++;c.emit();}
            showMoveGroupSheet(chat,groups);
        },e->new MaterialAlertDialogBuilder(this).setTitle("加载分组失败").setMessage(StatusText.friendly(e)).setPositiveButton("知道了",null).show());
    }
    private void showMoveGroupSheet(JSONObject chat,JSONArray groups){
        List<String> ids=new ArrayList<>(),labels=new ArrayList<>();
        String defaultId="";for(int i=0;i<groups.length();i++){JSONObject g=groups.optJSONObject(i);if(g==null)continue;String kind=Json.str(g,"kind"),gid=Json.str(g,"id");if("default".equals(kind)||"default".equals(gid))defaultId=gid;}
        String chatGroup=Json.str(chat,"group_id","");final String current=chatGroup.isEmpty()?(defaultId.isEmpty()?"default":defaultId):chatGroup;
        boolean hasDefault=false;
        for(int i=0;i<groups.length();i++){
            JSONObject g=groups.optJSONObject(i);if(g==null)continue;
            String kind=Json.str(g,"kind"),gid=Json.str(g,"id");if(gid.isEmpty())continue;
            if("cron".equals(kind)||"subagents".equals(kind))continue;
            if("default".equals(kind)||"default".equals(gid))hasDefault=true;
            ids.add(gid);labels.add((gid.equals(current)?"✓ ":"")+ChatHistory.groupName(g)+(gid.equals(current)?"\n当前分组":""));
        }
        if(!hasDefault){ids.add(0,"default");labels.add(0,(current.equals("default")?"✓ ":"")+"未分组"+(current.equals("default")?"\n当前分组":""));}
        ids.add(null);labels.add("＋ 新建分组…\n创建后自动移动到此分组");
        ListView list=panelList();list.setAdapter(choiceAdapter(labels));list.setLayoutParams(new LinearLayout.LayoutParams(-1,dp(Math.min(6,labels.size())*64)));
        BottomSheetDialog dialog=compactSheet("移动分组","选择目标分组",list);
        list.setOnItemClickListener((p,v,index,id)->{
            dialog.dismiss();
            if(index==ids.size()-1){createGroupAndMove(chat);return;}
            String target=ids.get(index);if(target==null)return;
            if(target.equals(current)){notice("已经在该分组");return;}
            updateChatGroup(chat,target);
        });
    }
    private void createGroupAndMove(JSONObject chat){
        EditText name=field("分组名称","");
        new MaterialAlertDialogBuilder(this).setTitle("新建分组").setView(name).setNegativeButton("取消",null).setPositiveButton("创建",(d,w)->{
            String value=name.getText().toString().trim();if(value.isEmpty())return;
            c.task(a->Json.object(a.call("POST","/chats/groups",Json.obj("name",value))),r->{
                String gid=Json.str(r,"id");if(gid.isEmpty()){notice("创建分组失败");return;}
                c.refreshChatGroups();updateChatGroup(chat,gid);
            },e->new MaterialAlertDialogBuilder(this).setTitle("新建分组失败").setMessage(StatusText.friendly(e)).setPositiveButton("知道了",null).show());
        }).show();
    }
    private void updateChatGroup(JSONObject chat,String groupId){
        String path="/chats/"+ApiClient.enc(chat.optString("id"));
        c.task(a->a.call("PUT",path,Json.obj("group_id",groupId)),r->{
            Json.put(chat,"group_id",groupId);
            if(c.chat!=null&&chat.optString("id").equals(c.chat.optString("id"))&&r instanceof JSONObject o)c.chat=o;
            c.refreshChats(false);c.refreshChatGroups();c.emit();notice("已移动分组");
        },e->new MaterialAlertDialogBuilder(this).setTitle("移动分组失败").setMessage(StatusText.friendly(e)).setPositiveButton("知道了",null).show());
    }
    private void updateChat(String method,String path,Object body,JSONObject spec){c.task(a->a.call(method,path,body),r->{if(method.equals("DELETE"))c.clearLocalChat(spec.optString("id"));if(c.chat!=null && c.chat.optString("id").equals(spec.optString("id"))){if(method.equals("DELETE"))c.newChat();else if(r instanceof JSONObject o)c.chat=o;}c.refreshChats(false);c.emit();});}
    private void questionNavigation(){
        hideKeyboard();List<QuestionNavigator.Question> questions=QuestionNavigator.questions(c.transcript.rows());
        long scope=c.scope();ListView choices=panelList();choices.setVerticalScrollBarEnabled(true);choices.setContentDescription("本对话提问列表");
        BottomSheetDialog[] panel={null};AlertDialog[] full={null};
        choices.setAdapter(new BaseAdapter(){
            public int getCount(){return questions.size();}public Object getItem(int p){return questions.get(p);}public long getItemId(int p){return p;}
            public View getView(int p,View reuse,ViewGroup parent){
                QuestionNavigator.Question question=questions.get(p);LinearLayout item=row();item.setPadding(dp(12),dp(12),dp(4),dp(12));item.setBackground(design.ripple(Ui.SURFACE,16));
                TextView number=text(String.valueOf(p+1),12,ACCENT);number.setGravity(Gravity.CENTER);item.addView(number,new LinearLayout.LayoutParams(dp(28),-2));
                TextView summary=text(question.text(),14,INK);summary.setMaxLines(3);summary.setEllipsize(TextUtils.TruncateAt.END);summary.setLineSpacing(dp(3),1);summary.setPadding(dp(8),0,dp(8),0);item.addView(summary,new LinearLayout.LayoutParams(0,-2,1));
                MaterialButton details=design.button("全文",null,false,v->{
                    if(scope!=c.scope())return;
                    ScrollView scroll=new ScrollView(MainActivity.this);TextView body=text(question.text(),15,INK);body.setTextIsSelectable(true);body.setPadding(dp(20),dp(12),dp(20),dp(12));body.setLineSpacing(dp(4),1);scroll.addView(body);
                    full[0]=new MaterialAlertDialogBuilder(MainActivity.this).setTitle("第 "+(p+1)+" 次提问").setView(scroll).setPositiveButton("关闭",null).show();
                });details.setTextSize(12);details.setContentDescription("查看第 "+(p+1)+" 次提问全文");item.addView(details,new LinearLayout.LayoutParams(-2,dp(48)));
                item.setContentDescription("跳转到第 "+(p+1)+" 次提问");item.setFocusable(true);item.setOnClickListener(v->{panel[0].dismiss();jumpToQuestion(question,scope);});return item;
            }
        });
        LinearLayout content=column();if(questions.isEmpty()){TextView empty=text("当前对话还没有提问",14,MUTED);content.addView(empty);}content.addView(choices,new LinearLayout.LayoutParams(-1,0,1));
        panel[0]=sheet("对话导航","共 "+questions.size()+" 次提问 · 点击条目跳转，点击全文阅读",content);
        panel[0].setOnDismissListener(d->{if(full[0]!=null)full[0].dismiss();if(activePanel==panel[0]){activePanel=null;panelRefresh=null;}});
    }
    private void jumpToQuestion(QuestionNavigator.Question question,long scope){
        if(scope!=c.scope()||list==null||adapter==null)return;
        userScrolling=false;c.pauseFollow();list.stopScroll();
        // The target may sit above the rendered window; reveal it first or the jump would claim
        // the question no longer exists.
        adapter.revealMessageId(question.messageId());
        adapter.update(c.transcript.rows());
        int position=QuestionNavigator.position(adapter.rows(),question);
        if(position<0){notice("这次提问已不在当前对话中");return;}
        ((LinearLayoutManager)list.getLayoutManager()).scrollToPositionWithOffset(position,0);followChanged();
    }
    void openWorkspaceSheet(){
        if(c.chat==null){notice("发送第一条消息后可设置会话专属目录");return;}
        new ChatWorkspaceSheet(this,c).show();
    }
    private void searchMessages(){if(adapter==null){notice("先打开一个对话再搜索");return;}List<Transcript.Row> rows=adapter.allRows();ArrayList<String> texts=new ArrayList<>();ArrayList<String> ids=new ArrayList<>();for(Transcript.Row r:rows){if(r.kind.equals("text")){texts.add((r.role.equals("user")?"你：":"QwenPaw：")+r.text);ids.add(r.id);}}showSearchList("搜索当前对话",texts,index->{c.autoFollow=false;String id=ids.get(index);int row=adapter.visibleIndexById(id);if(row<0){adapter.revealRowId(id);adapter.update(c.transcript.rows());row=adapter.visibleIndexById(id);}if(row>=0)list.scrollToPosition(row);followChanged();});}
    public void copy(String text){((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("QwenPaw",text));notice("已复制");}
    public boolean canFork(Transcript.Row row){return c.canFork(row);}
    public void requestFork(Transcript.Row row){
        if(row==null||row.turnId==null||row.turnId.isEmpty()||c.chat==null)return;
        confirm("从此轮创建分支？","新建的独立会话将包含此轮及之前的全部对话。","分叉",()->c.forkAtTurn(row.turnId));
    }
    public void diagram(String source){
        LinearLayout box=column();DiagramView diagram=new DiagramView(this,source);box.addView(diagram,new LinearLayout.LayoutParams(-1,dp(380)));TextView code=text(source,13,MUTED);code.setTextIsSelectable(true);ScrollView scroll=new ScrollView(this);scroll.addView(code);box.addView(scroll,new LinearLayout.LayoutParams(-1,dp(120)));
        AlertDialog dialog=new MaterialAlertDialogBuilder(this).setTitle("Mermaid 图表").setView(box).setPositiveButton("复制源码",(d,n)->copy(source)).setNegativeButton("关闭",null).create();dialog.setOnDismissListener(d->diagram.destroy());dialog.show();
    }
    public void openLink(String link){
        if(link.startsWith("file://") || link.startsWith("/api/files/") || link.startsWith("/files/") || link.startsWith("/")){saveFile(link,Uri.parse(link).getLastPathSegment());return;}
        Uri uri=Uri.parse(link);if(!"https".equals(uri.getScheme()) && !"http".equals(uri.getScheme())){notice("不支持此链接类型");return;}
        if(link.startsWith(c.base+"/api/files/")){saveFile(link,uri.getLastPathSegment());return;}
        try{startActivity(new Intent(Intent.ACTION_VIEW,uri));}catch(ActivityNotFoundException e){notice("未安装可打开链接的应用");}
    }
    private void pickFiles(){if(c.uploads>=4){notice("请等待当前上传完成");return;}pickerScope=c.scope();Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);startActivityForResult(intent,PICK);}
    public void saveFile(String url,String name){
        downloadUrl=url;downloadName=safeName(name);downloadScope=c.scope();
        if(Build.VERSION.SDK_INT>=29){saveToDownloads();return;}
        // API 26-28 have no scoped Downloads collection, so the document picker is the only route.
        Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType(mimeFor(downloadName))
            .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,downloadName);
        startActivityForResult(intent,SAVE);
    }
    /**
     * Writes straight into the public Downloads collection, the way the desktop client does.
     *
     * <p>Going through ACTION_CREATE_DOCUMENT meant the system owned the file name: several OEM
     * pickers rewrote "app-debug.apk" (octet-stream became ".zip"), so the saved file no longer
     * matched what was sent. Writing the entry ourselves keeps the name byte-for-byte, and the
     * user gets one tap instead of a file browser.
     */
    @android.annotation.TargetApi(29)
    private void saveToDownloads(){
        String name=downloadName;String raw=downloadUrl;String export=exportText;long scope=downloadScope;
        c.task(a->{
            android.content.ContentValues values=new android.content.ContentValues();
            values.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME,name);
            values.put(android.provider.MediaStore.MediaColumns.MIME_TYPE,mimeFor(name));
            values.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH,android.os.Environment.DIRECTORY_DOWNLOADS);
            values.put(android.provider.MediaStore.MediaColumns.IS_PENDING,1);
            Uri target=getContentResolver().insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI,values);
            if(target==null)throw new IOException("无法在下载目录创建文件");
            try(OutputStream out=getContentResolver().openOutputStream(target)){
                if(out==null)throw new IOException("无法写入下载目录");
                if(raw.equals("export:markdown"))out.write(export.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                else a.download(raw,out);
            }catch(Exception e){
                getContentResolver().delete(target,null,null);throw e;
            }
            android.content.ContentValues done=new android.content.ContentValues();
            done.put(android.provider.MediaStore.MediaColumns.IS_PENDING,0);
            getContentResolver().update(target,done,null,null);
            return target;
        },uri->{if(scope!=c.scope())return;notice("已保存到「下载」："+name);},e->notice("保存失败："+StatusText.friendly(e)));
    }
    /** Best-effort MIME by extension; falls back to the binary type the picker used to always get. */
    static String mimeFor(String name){
        String ext=AttachmentPreview.extension(name);
        switch(ext){
            case "apk":return "application/vnd.android.package-archive";
            case "md","markdown":return "text/markdown";
            case "log","sh","bat","ps1","py","kt","java","c","cpp","h","sql","yml","yaml","toml","ini","conf","properties","gitignore":return "text/plain";
            case "json":return "application/json";
            case "csv":return "text/csv";
            case "txt":return "text/plain";
            default:
                String mime=android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
                return mime==null?"application/octet-stream":mime;
        }
    }
    public void previewFile(String url,String name){
        AttachmentPreview.Kind kind=AttachmentPreview.kind(name);if(kind==AttachmentPreview.Kind.UNSUPPORTED)return;
        long scope=c.scope();ApiClient api=c.api();String filename=safeName(name);
        // No "正在准备预览…" toast: the preview appears on its own, and a bottom-of-screen notice
        // read like a debug line. Long downloads already surface progress in the status banner.
        new Thread(()->{
            File file=null;
            try{
                File dir=new File(getCacheDir(),"previews");if(!dir.exists()&&!dir.mkdirs())throw new IOException("无法创建预览缓存");
                File[] stale=dir.listFiles();if(stale!=null)for(File old:stale)
                    if(old.isFile()&&System.currentTimeMillis()-old.lastModified()>24L*60*60*1000)old.delete();
                file=File.createTempFile("attachment-","."+AttachmentPreview.extension(filename),dir);
                long limit=kind==AttachmentPreview.Kind.TEXT?AttachmentPreview.TEXT_LIMIT:AttachmentPreview.EXTERNAL_LIMIT;
                try(OutputStream out=new FileOutputStream(file)){api.downloadBounded(url,out,limit);}
                File ready=file;
                c.main.post(()->{if(scope!=c.scope()||isFinishing()||isDestroyed()){ready.delete();return;}
                    if(kind==AttachmentPreview.Kind.TEXT)openDocumentViewer(ready,filename);
                    else if(kind==AttachmentPreview.Kind.IMAGE)showImagePreview(ready,filename);
                    else openExternalPreview(ready,filename);
                });
            }catch(ApiClient.FileTooLargeException e){if(file!=null)file.delete();
                c.main.post(()->{if(scope!=c.scope()||isFinishing()||isDestroyed())return;
                    if(kind==AttachmentPreview.Kind.TEXT)new MaterialAlertDialogBuilder(this).setTitle("文本超过 3 MB")
                        .setMessage("为避免卡顿，无法在应用内预览。是否下载后交给系统应用打开？")
                        .setNegativeButton("取消",null).setPositiveButton("使用系统应用打开",(d,w)->openLargeText(url,filename,scope,api)).show();
                    else notice("文件超过 512 MB，无法直接打开；可尝试保存文件");
                });
            }catch(Exception e){if(file!=null)file.delete();c.main.post(()->{if(scope==c.scope())c.failure(e);});}
        },"attachment-preview").start();
    }
    /**
     * Loads an image a tool produced. The console resolves such paths through the server's preview
     * endpoint, so the app does the same instead of dumping JSON into the transcript.
     */
    public void loadToolImage(ApiClient api,String path,ImageView target){
        long scope=c.scope();
        // Inline data URIs are already the picture; fileUrl() would ship them to the preview
        // endpoint as a path and the request died with "Connection reset".
        String url=path!=null&&path.startsWith("data:")?path:api.fileUrl(path);
        target.setTag(url);
        // Decode only what this row can show: a 400px bubble must not hold a 10 MB 1600px bitmap.
        int width=target.getWidth();
        int maxDimension=width>0?Math.max(320,Math.min(1600,width*2)):1280;
        cacheImage(scope,url,maxDimension,bitmap->{
            if(scope!=c.scope()||isFinishing()||isDestroyed())return;
            // The holder may have been recycled onto another row while this decode ran.
            if(!url.equals(target.getTag()))return;
            target.setImageBitmap(bitmap);
        });
    }
    /** Full-screen preview of a tool-produced image, downloaded through the same endpoint. */
    public void previewToolImage(ApiClient api,String path){
        if(path.startsWith("data:")){openInlineImage(path);return;}
        String name=path.substring(path.lastIndexOf('/')+1);
        previewFile(api.fileUrl(path),name.isEmpty()?"image.png":name);
    }
    /** Full-screen view of an image already in memory (inline data URI), no network round trip. */
    private void openInlineImage(String dataUri){
        new Thread(()->{
            try{
                int comma=dataUri.indexOf(',');
                if(comma<0)throw new IOException("图片数据格式无法识别");
                byte[] bytes=android.util.Base64.decode(dataUri.substring(comma+1),android.util.Base64.DEFAULT);
                BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;
                BitmapFactory.decodeByteArray(bytes,0,bytes.length,bounds);
                BitmapFactory.Options options=new BitmapFactory.Options();options.inSampleSize=1;
                while(bounds.outWidth/options.inSampleSize>2048||bounds.outHeight/options.inSampleSize>2048)options.inSampleSize*=2;
                Bitmap bitmap=BitmapFactory.decodeByteArray(bytes,0,bytes.length,options);
                if(bitmap==null)throw new IOException("无法打开图片");
                c.main.post(()->{if(isFinishing()||isDestroyed()){bitmap.recycle();return;}showBitmap(bitmap,"图片");});
            }catch(Exception e){c.main.post(()->notice("图片打开失败："+e.getMessage()));}
        },"inline-image").start();
    }
    /** Shared full-screen viewer: the picture, tappable to dismiss. */
    private void showBitmap(Bitmap bitmap,String name){
        PhotoViewer.open(this,bitmap,name,bitmap::recycle,null,null);
    }
    /** Decodes an image off the main thread, caching by URL so rebinding never refetches. */
    private void cacheImage(long scope,String url,int maxDimension,Consumer<Bitmap> ready){
        String cacheKey=url+"#"+maxDimension;
        Bitmap cached=imageCache.get(cacheKey);
        if(cached!=null&&!cached.isRecycled()){ready.accept(cached);return;}
        List<Consumer<Bitmap>> waiting;
        synchronized(imageWaiters){
            List<Consumer<Bitmap>> existing=imageWaiters.get(cacheKey);
            if(existing!=null){existing.add(ready);return;}
            waiting=new ArrayList<>();waiting.add(ready);imageWaiters.put(cacheKey,waiting);
        }
        imagePool.execute(()->{
            if(scope!=c.scope()){synchronized(imageWaiters){imageWaiters.remove(cacheKey);}return;}
            File file=null;
            try{
                File dir=new File(getCacheDir(),"tools");if(!dir.exists()&&!dir.mkdirs())throw new IOException("无法创建图片缓存");
                file=File.createTempFile("tool-",".png",dir);
                // History embeds pictures inline as a data URI; only real paths go through the server.
                if(url.startsWith("data:")){
                    int comma=url.indexOf(',');
                    if(comma<0)throw new IOException("图片数据格式无法识别");
                    try(OutputStream out=new FileOutputStream(file)){out.write(android.util.Base64.decode(url.substring(comma+1),android.util.Base64.DEFAULT));}
                }else{
                    try(OutputStream out=new FileOutputStream(file)){c.api().downloadBounded(url,out,AttachmentPreview.EXTERNAL_LIMIT);}
                }
                BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;
                BitmapFactory.decodeFile(file.getAbsolutePath(),bounds);
                if(bounds.outWidth<=0||bounds.outHeight<=0)throw new IOException("无法识别图片");
                BitmapFactory.Options options=new BitmapFactory.Options();
                options.inSampleSize=1;
                while(bounds.outWidth/options.inSampleSize>maxDimension||bounds.outHeight/options.inSampleSize>maxDimension)options.inSampleSize*=2;
                Bitmap bitmap=BitmapFactory.decodeFile(file.getAbsolutePath(),options);
                if(bitmap==null)throw new IOException("无法打开图片");
                final Bitmap decoded=bitmap;
                c.main.post(()->{
                    if(scope!=c.scope()){synchronized(imageWaiters){imageWaiters.remove(cacheKey);}return;}
                    rememberImage(cacheKey,decoded);
                    List<Consumer<Bitmap>> callbacks;
                    synchronized(imageWaiters){callbacks=imageWaiters.remove(cacheKey);}
                    if(callbacks!=null)for(Consumer<Bitmap> callback:callbacks)callback.accept(decoded);
                });
            }catch(Exception e){
                String logged=url.startsWith("data:")?"<inline image>":url;
                android.util.Log.w("qwenpaw-image","load failed for "+logged,e);
                c.main.post(()->{
                    synchronized(imageWaiters){imageWaiters.remove(cacheKey);}
                    if(scope==c.scope())notice("图片加载失败："+e.getMessage());
                });
            }finally{if(file!=null)file.delete();}
        });
    }
    /** Adds a decoded bitmap and evicts by bytes, without recycling a picture still on screen. */
    private void rememberImage(String url,Bitmap bitmap){
        Bitmap previous=imageCache.put(url,bitmap);
        if(previous!=null)imageCacheBytes-=previous.getByteCount();
        imageCacheBytes+=bitmap.getByteCount();
        Iterator<Map.Entry<String,Bitmap>> it=imageCache.entrySet().iterator();
        while(imageCacheBytes>IMAGE_CACHE_BUDGET&&it.hasNext()){
            Map.Entry<String,Bitmap> eldest=it.next();
            if(eldest.getKey().equals(url))continue;
            imageCacheBytes-=eldest.getValue().getByteCount();it.remove();
        }
    }
    @Override public void onTrimMemory(int level){
        super.onTrimMemory(level);
        if(level>=TRIM_MEMORY_RUNNING_LOW){
            imageCache.clear();imageCacheBytes=0;
            if(adapter!=null)adapter.trimMemory();
        }
    }
    private void openLargeText(String url,String name,long scope,ApiClient api){
        notice("正在下载："+name);
        new Thread(()->{File file=null;try{
            File dir=new File(getCacheDir(),"previews");file=File.createTempFile("attachment-","."+AttachmentPreview.extension(name),dir);
            try(OutputStream out=new FileOutputStream(file)){api.downloadBounded(url,out,AttachmentPreview.EXTERNAL_LIMIT);}
            File ready=file;c.main.post(()->{if(scope==c.scope()&&!isFinishing()&&!isDestroyed())openExternalPreview(ready,name);else ready.delete();});
        }catch(Exception e){if(file!=null)file.delete();c.main.post(()->{if(scope==c.scope())c.failure(e);});}},"large-text-open").start();
    }
    /** Open a text/markdown attachment in the full-screen reader (the old paging dialog is gone). */
    private void openDocumentViewer(File file,String name){
        Intent intent=new Intent(this,DocumentViewerActivity.class)
            .putExtra(DocumentViewerActivity.EXTRA_PATH,file.getAbsolutePath())
            .putExtra(DocumentViewerActivity.EXTRA_NAME,name);
        try{startActivity(intent);}catch(Exception e){file.delete();c.failure(e);}
    }
    private void showTextPreview(File file,String name){
        // Kept for compatibility with any caller still using the dialog path; prefer the reader.
        openDocumentViewer(file,name);
    }
    private void showImagePreview(File file,String name){
        // Decoding a 2048px JPEG on the main thread stalls the transition; keep the dialog itself
        // cheap and do the sampling on a worker.
        new Thread(()->{
            try{
                BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;BitmapFactory.decodeFile(file.getAbsolutePath(),bounds);
                if(bounds.outWidth<=0||bounds.outHeight<=0)throw new IOException("无法识别图片");
                BitmapFactory.Options options=new BitmapFactory.Options();options.inSampleSize=1;
                while(bounds.outWidth/options.inSampleSize>2048||bounds.outHeight/options.inSampleSize>2048)options.inSampleSize*=2;
                Bitmap bitmap=BitmapFactory.decodeFile(file.getAbsolutePath(),options);if(bitmap==null)throw new IOException("无法打开图片");
                runOnUiThread(()->{if(isFinishing()||isDestroyed()){bitmap.recycle();file.delete();return;}showImagePreviewBody(bitmap,file,name);});
            }catch(Exception e){file.delete();runOnUiThread(()->{if(!isFinishing()&&!isDestroyed())c.failure(e);});}
        },"image-preview").start();
    }
    private void showImagePreviewBody(Bitmap bitmap,File file,String name){
        final boolean[] external={false};
        PhotoViewer.open(this,bitmap,name,()->{bitmap.recycle();if(!external[0])file.delete();},"打开",()->{external[0]=true;openExternalPreview(file,name);});
    }
    private void openExternalPreview(File file,String name){
        try{
            Uri uri=FileProvider.getUriForFile(this,getPackageName()+".updates",file);
            Intent intent=new Intent(Intent.ACTION_VIEW).setDataAndType(uri,AttachmentPreview.mime(name))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(intent);
        }catch(ActivityNotFoundException e){file.delete();notice("没有可打开此文件的系统应用，请使用“保存文件”");}
        catch(Exception e){file.delete();c.failure(e);}
    }
    private String safeName(String name){if(name==null || name.isBlank())return "qwenpaw-file";return name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]","_");}
    private void exportChat(){if(c.chat==null){notice("先打开一个对话再导出");return;}StringBuilder out=new StringBuilder("# "+(c.chat==null?"QwenPaw":c.chat.optString("name"))+"\n\n");for(Transcript.Row r:c.transcript.rows()){out.append("## ").append(r.kind.equals("file")?"附件":r.kind.equals("tool")?r.title:r.role.equals("user")?"你":"QwenPaw").append("\n\n").append(r.params).append(r.text).append(r.url.isEmpty()?"":"\n"+r.url).append("\n\n");}exportText=out.toString();saveFile("export:markdown","QwenPaw-对话.md");}
    private String exportText="";
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);
        if(request==PICK_SURVEY){java.util.function.Consumer<android.net.Uri> picker=surveyAttachmentPicker;surveyAttachmentPicker=null;
            if(result==RESULT_OK&&data!=null&&data.getData()!=null&&picker!=null)picker.accept(data.getData());return;}
        if(result!=RESULT_OK || data==null)return;
        if(request==PICK){if(pickerScope!=c.scope()){notice("会话已切换，请重新选择文件");return;}ArrayList<Uri> uris=new ArrayList<>();if(data.getClipData()!=null){for(int i=0;i<Math.min(8,data.getClipData().getItemCount());i++)uris.add(data.getClipData().getItemAt(i).getUri());}else if(data.getData()!=null)uris.add(data.getData());for(Uri uri:uris)prepareUpload(uri,pickerScope);}
        if(request==SAVE && data.getData()!=null){if(downloadScope!=c.scope()){notice("连接或会话已切换，请重新保存");return;}Uri destination=data.getData();ApiClient api=c.api();String raw=downloadUrl;String exported=exportText;
            c.task(a->{try(OutputStream out=getContentResolver().openOutputStream(destination)){if(out==null)throw new IOException("无法写入所选位置");if(raw.equals("export:markdown"))out.write(exported.getBytes(java.nio.charset.StandardCharsets.UTF_8));else api.download(raw,out);}return true;},ok->notice("文件已保存"));}
    }
    private void prepareUpload(Uri uri,long scope){
        String name="attachment";try(Cursor cur=getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){if(cur!=null && cur.moveToFirst())name=cur.getString(0);}catch(Exception ignored){}
        String filename=safeName(name),mime=getContentResolver().getType(uri);
        // Upload progress lives in the status banner at the top; a toast here duplicated it.
        // Count the local copy stage too, so Send cannot race ahead of selected attachments.
        c.uploads++;c.emit();new Thread(()->{File tmp=null;try{tmp=File.createTempFile("upload-",".bin",getCacheDir());long count=0;try(InputStream in=getContentResolver().openInputStream(uri);OutputStream out=new FileOutputStream(tmp)){if(in==null)throw new IOException("无法读取文件");byte[] b=new byte[32768];int n;while((n=in.read(b))!=-1){count+=n;if(count>100L*1024*1024)throw new IOException("单个附件不能超过 100 MiB");out.write(b,0,n);}}
            File ready=tmp;c.main.post(()->{if(scope!=c.scope()){ready.delete();return;}c.uploads=Math.max(0,c.uploads-1);c.upload(ready,filename,mime);});
        }catch(Exception e){if(tmp!=null)tmp.delete();c.main.post(()->{if(scope==c.scope()){c.uploads=Math.max(0,c.uploads-1);c.failure(e);}});}},"attachment-copy").start();
    }
}
