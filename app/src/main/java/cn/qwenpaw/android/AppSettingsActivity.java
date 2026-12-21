package cn.qwenpaw.android;

import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.switchmaterial.SwitchMaterial;
import java.io.File;

/**
 * App-only preferences: appearance, interaction and local data. Deliberately separate from
 * SettingsActivity, which edits the server/workspace running config. Nothing here touches the
 * network, so changes apply immediately and survive account switches.
 */
public final class AppSettingsActivity extends AppCompatActivity {
    private Ui ui;
    private PawApplication app;
    private AppPrefs prefs;
    private AppUpdater updater;
    private LinearLayout body;
    /** True for the row currently being filled, so only interior rows get a hairline. */
    private boolean cardHasRows;
    /** Plugin-specific settings are only listed when the matching server plugin is installed. */
    private boolean promptOptimizerAvailable=false;
    private boolean questionModalAvailable=false;
    private int pluginCheckSeq;

    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);
        ui=new Ui(this);app=(PawApplication)getApplication();prefs=app.appPrefs;updater=new AppUpdater(this);
        // restart() recreates this Activity after a preference change; refresh the in-memory
        // tokens here too, otherwise Ui.ACCENT keeps the previous accent until full process death.
        prefs.reload();Ui.applyTheme();
        LinearLayout root=ui.column();root.setBackgroundColor(Ui.BG);
        root.setPadding(ui.dp(16),0,ui.dp(16),ui.dp(8));
        root.setOnApplyWindowInsetsListener((v,insets)->{
            v.setPadding(ui.dp(16),insets.getSystemWindowInsetTop(),ui.dp(16),Math.max(ui.dp(8),insets.getSystemWindowInsetBottom()));
            return insets;
        });
        root.requestApplyInsets();
        // Header mirrors the conversation screen exactly: 48dp circular back button, 20sp title
        // with an 11sp muted caption underneath, and the same 58dp bar height.
        LinearLayout head=ui.row();head.setPadding(0,ui.dp(4),0,ui.dp(2));
        head.addView(ui.backButton("返回",v->finish()));
        LinearLayout words=ui.column();words.setGravity(Gravity.CENTER);words.setPadding(0,0,0,0);
        TextView headTitle=ui.heading("应用设置",20);headTitle.setGravity(Gravity.CENTER);words.addView(headTitle,new LinearLayout.LayoutParams(-1,-2));
        TextView headSub=ui.text("本机偏好与插件配置",11,Ui.MUTED);headSub.setGravity(Gravity.CENTER);words.addView(headSub,new LinearLayout.LayoutParams(-1,-2));
        head.addView(words,new LinearLayout.LayoutParams(0,ui.dp(52),1));
        head.addView(new View(this),new LinearLayout.LayoutParams(ui.dp(40),ui.dp(40)));
        root.addView(head,new LinearLayout.LayoutParams(-1,ui.dp(58)));
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setClipToPadding(false);
        // No scrollbar on the settings sheet: the hairline competed with the card borders.
        scroll.setVerticalScrollBarEnabled(false);scroll.setHorizontalScrollBarEnabled(false);
        body=ui.column();body.setPadding(0,ui.dp(4),0,ui.dp(24));scroll.addView(body);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(root);
        render();
    }

    @Override protected void onResume(){
        super.onResume();
        checkPlugins();
    }
    @Override protected void onDestroy(){
        pluginCheckSeq++;
        if(updater!=null)updater.close();
        super.onDestroy();
    }
    private void checkPlugins(){
        ChatController chat=app.chat;
        if(chat==null||!chat.loggedIn){promptOptimizerAvailable=false;questionModalAvailable=false;return;}
        final int seq=++pluginCheckSeq;
        final ApiClient api=chat.api();
        new Thread(()->{
            boolean available=false,qmAvailable=false;
            try{Object plugins=api.call("GET","/plugins",null);available=PromptOptimizerClient.isAvailable(plugins);qmAvailable=QuestionModalClient.isAvailable(plugins);}catch(Exception ignored){}
            final boolean value=available,qmValue=qmAvailable;
            runOnUiThread(()->{
                if(seq!=pluginCheckSeq||isFinishing()||isDestroyed())return;
                if(value!=promptOptimizerAvailable||qmValue!=questionModalAvailable){promptOptimizerAvailable=value;questionModalAvailable=qmValue;render();}
            });
        },"plugin-availability").start();
    }

    private void render(){
        body.removeAllViews();
        section("外观",()->{
            choice("主题模式","界面配色来源",new String[]{"跟随系统","浅色","深色"},prefs.theme(),v->{
                prefs.theme(v);app.applyThemeMode();restart();
            });
            choice("字体大小",null,AppPrefs.FONT_LABELS,prefs.fontIndex(),v->{prefs.fontIndex(v);restart();});
            sample("示例文字：QwenPaw 会话列表 · 最终回复");
            nextRow();LinearLayout accentRow=rowBox(0);LinearLayout accentWords=ui.column();
            accentWords.addView(ui.text("强调色",13,Ui.INK));accentRow.addView(accentWords,new LinearLayout.LayoutParams(0,-2,1));
            accentRow.addView(picker(AppPrefs.ACCENT_LABELS[prefs.accentIndex()],v->showAccentPicker()));card.addView(accentRow);
            choice("界面密度",null,new String[]{"紧凑","标准"},prefs.density(),v->{prefs.density(v);restart();});
        });
        section("交互",()->{
            toggle("自动跟随最新消息","运行时自动滚动到最新回复",prefs.autoFollow(),prefs::autoFollow);
            toggle("发送前确认","避免误触，发送时先弹确认",prefs.sendConfirm(),prefs::sendConfirm);
            toggle("回车发送消息","关闭后回车换行、点按钮发送",prefs.enterSend(),prefs::enterSend);
            toggle("显示回到底部按钮","关闭后仅靠手动滚动查看历史",prefs.followButton(),v->{prefs.followButton(v);restart();});
            toggle("会话页面保持屏幕常亮","聊天时不自动熄屏，退出会话后恢复系统设置",prefs.keepAwake(),prefs::keepAwake);
            toggle("启动时恢复上次会话","开启后直接打开上次停留的会话；关闭则每次都停在新会话页面",prefs.launchLastChat(),prefs::launchLastChat);
        });
        section("通知",()->{
            action("通知设置","系统通知、操作授权、问答、邮件与任务提醒",false,
                v->startActivity(new Intent(this,NotificationsActivity.class)));
        });
        section("数据与隐私",()->{
            choice("本地消息保留","按最后同步时间保留，超期自动清理；关闭则不落本地库",
                AppPrefs.CACHE_DAYS_LABELS,AppPrefs.cacheDaysIndex(prefs.cacheDays()),v->{
                    prefs.cacheDays(AppPrefs.CACHE_DAYS_VALUES[v]);
                    if(AppPrefs.CACHE_DAYS_VALUES[v]==0)app.chat.clearHistoryCache();
                    render();
                });
            long chatBytes=ChatStore.bytes(this);
            action("清除本地消息",chatBytes<=0?"当前没有本地消息":String.format("占用 %.1f MB",chatBytes/1048576f),false,v->{
                app.chat.clearHistoryCache();
                new MaterialAlertDialogBuilder(this).setTitle("已清除").setMessage("本地消息库已清理。").setPositiveButton("好",null).show();
                render();
            });
            long bytes=cacheSize();
            action("清除预览缓存",bytes<=0?"当前没有缓存":String.format("占用 %.1f MB",bytes/1048576f),false,v->{
                deleteContents(new File(getCacheDir(),"previews"));
                new MaterialAlertDialogBuilder(this).setTitle("已清除").setMessage("预览缓存已清理。").setPositiveButton("好",null).show();
                render();
            });
            action("清除图片与临时文件","清理工具图与上传过程中的临时副本",false,v->{
                deleteContents(new File(getCacheDir(),"tools"));
                File cache=getCacheDir();File[] temp=cache.listFiles();
                if(temp!=null)for(File f:temp)if(f.isFile()&&f.getName().startsWith("upload-"))f.delete();
                new MaterialAlertDialogBuilder(this).setTitle("已清除").setMessage("临时文件已清理。").setPositiveButton("好",null).show();
                render();
            });
            action("退出登录","清除本机令牌，需要重新输入密码",true,v->new MaterialAlertDialogBuilder(this)
                .setTitle("退出登录？").setMessage("将清除本机登录令牌，需要重新输入密码才能登录。")
                .setNegativeButton("取消",null).setPositiveButton("退出登录",(d,w)->{
                    app.chat.logout();
                    // Rebuild the main screen: its onCreate routes to login when loggedIn=false.
                    // Simply finishing here would leave a stale home screen with empty data.
                    Intent intent=new Intent(this,MainActivity.class);
                    intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(intent);finish();
                }).show());
        });
        section("插件",()->{
            if(promptOptimizerAvailable) action("提示词优化","提示词增强 · 默认模板、模板/变量管理与优化设置",false,
                v->startActivity(new Intent(this,PromptOptimizerSettingsActivity.class)));
            if(questionModalAvailable) action("问卷工具","Question Modal · 作答模式、时间策略、通知与问卷清理",false,
                v->startActivity(new Intent(this,QuestionModalSettingsActivity.class)));
            action("插件管理","安装、启用、禁用服务器插件",false,
                v->startActivity(new Intent(this,PluginsActivity.class)));
        });
        section("关于",()->{
            String version="";try{version=getPackageManager().getPackageInfo(getPackageName(),0).versionName;}catch(Exception ignored){}
            action("检查更新","从 GitHub Releases 获取正式版",false,v->updater.check(true));
            info("版本","QwenPaw Android · v"+version);
            info("服务器",app.chat==null?"—":Accounts.host(app.chat.base));
            info("开源项目","github.com/ccy-max/QwenPaw-Android");
        });
    }

    private LinearLayout card;
    private void section(String title,Runnable fill){
        TextView label=ui.heading(title,16);
        label.setGravity(Gravity.CENTER);
        label.setPadding(0,ui.dp(18),0,ui.dp(8));body.addView(label,new LinearLayout.LayoutParams(-1,-2));
        card=ui.column();card.setBackground(ui.shape(Ui.SURFACE,16,Ui.LINE));
        cardHasRows=false;
        body.addView(card);
        fill.run();
    }

    /** Interior hairline: keeps rows apart without the floating look of separate cards. */
    private void nextRow(){
        if(cardHasRows){
            View line=new View(this);line.setBackgroundColor(Ui.LINE);
            LinearLayout holder=ui.column();holder.setPadding(ui.dp(14),0,0,0);
            holder.addView(line,new LinearLayout.LayoutParams(-1,Math.max(1,ui.dp(0.7f))));
            card.addView(holder);
        }
        cardHasRows=true;
    }

    private LinearLayout rowBox(int vertical){
        LinearLayout row=ui.row();row.setPadding(ui.dp(14),ui.dp(vertical),ui.dp(14),ui.dp(vertical));return row;
    }

    private void choice(String label,String sub,String[] names,int selected,java.util.function.IntConsumer onPick){
        nextRow();
        LinearLayout row=rowBox(sub==null?12:10);
        LinearLayout words=ui.column();
        words.addView(ui.text(label,13,Ui.INK));
        if(sub!=null)words.addView(ui.text(sub,11,Ui.MUTED));
        row.addView(words,new LinearLayout.LayoutParams(0,-2,1));
        row.addView(picker(names[selected],v->new MaterialAlertDialogBuilder(this).setTitle(label)
            .setSingleChoiceItems(names,selected,(d,which)->{d.dismiss();onPick.accept(which);})
            .setNegativeButton("取消",null).show()));
        card.addView(row);
    }

    private void showAccentPicker(){
        BaseAdapter adapter=new BaseAdapter(){
            public int getCount(){return AppPrefs.ACCENT_COLORS.length;}public Object getItem(int p){return AppPrefs.ACCENT_LABELS[p];}public long getItemId(int p){return p;}
            public View getView(int pos,View convert,ViewGroup parent){
                LinearLayout row=ui.row();row.setPadding(ui.dp(16),ui.dp(12),ui.dp(16),ui.dp(12));
                View dot=new View(AppSettingsActivity.this);GradientDrawable shape=new GradientDrawable();shape.setShape(GradientDrawable.OVAL);shape.setColor(AppPrefs.ACCENT_COLORS[pos]);dot.setBackground(shape);
                row.addView(dot,new LinearLayout.LayoutParams(ui.dp(22),ui.dp(22)));ui.gapRow(row,ui.dp(12));
                row.addView(ui.text(AppPrefs.ACCENT_LABELS[pos],14,Ui.INK),new LinearLayout.LayoutParams(0,-2,1));
                if(pos==prefs.accentIndex())row.addView(ui.icon("check",Ui.ACCENT,18));
                return row;
            }
        };
        new MaterialAlertDialogBuilder(this).setTitle("主题色").setSingleChoiceItems(adapter,prefs.accentIndex(),(d,which)->{
            d.dismiss();prefs.accentIndex(which);Ui.applyTheme();restart();
        }).setNegativeButton("取消",null).show();
    }

    /** Compact value chip: 12sp label plus a chevron, 34dp tall instead of the 56dp stock button. */
    private MaterialButton picker(String value,View.OnClickListener click){
        MaterialButton b=ui.button(value,"chevronDown",false,click);
        b.setTextSize(12);b.setMinHeight(ui.dp(34));b.setMinimumHeight(ui.dp(34));
        b.setInsetTop(0);b.setInsetBottom(0);b.setCornerRadius(ui.dp(14));b.setPadding(ui.dp(12),0,ui.dp(10),0);
        b.setIconSize(ui.dp(16));b.setIconPadding(ui.dp(4));
        ui.tone(b,Ui.SOFT,Ui.INK);
        return b;
    }

    private void toggle(String label,String sub,boolean on,java.util.function.Consumer<Boolean> setter){
        nextRow();
        LinearLayout row=rowBox(11);
        LinearLayout words=ui.column();
        words.addView(ui.text(label,13,Ui.INK));
        if(!sub.isEmpty())words.addView(ui.text(sub,11,Ui.MUTED));
        row.addView(words,new LinearLayout.LayoutParams(0,-2,1));
        SwitchMaterial sw=new SwitchMaterial(this);
        // Stock M3 tinting left a dark thumb over a pale track; pin both to our tokens so the
        // control reads as one piece in light and dark mode.
        // Checked: white thumb on the accent track. Unchecked: a muted thumb on the hairline
        // track, otherwise a white thumb on a near-white track is invisible.
        sw.setThumbTintList(new android.content.res.ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},
            new int[]{0xffffffff,Ui.MUTED}));
        sw.setTrackTintList(new android.content.res.ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},
            new int[]{Ui.ACCENT,Ui.LINE}));
        sw.setChecked(on);
        sw.setOnCheckedChangeListener((v,b)->setter.accept(b));
        row.addView(sw);
        card.addView(row);
    }

    private void action(String label,String sub,boolean danger,View.OnClickListener click){
        nextRow();
        LinearLayout row=rowBox(12);
        LinearLayout words=ui.column();
        words.addView(ui.text(label,13,danger?Ui.DANGER:Ui.INK));
        if(!sub.isEmpty())words.addView(ui.text(sub,11,Ui.MUTED));
        row.addView(words,new LinearLayout.LayoutParams(0,-2,1));
        row.addView(ui.icon("right",danger?Ui.DANGER:Ui.MUTED,16));
        row.setOnClickListener(click);row.setBackground(ui.ripple(Ui.SURFACE,12));
        card.addView(row);
    }

    private void info(String label,String value){
        nextRow();
        LinearLayout row=rowBox(12);
        row.addView(ui.text(label,12,Ui.MUTED));
        TextView v=ui.text(value,12,Ui.INK);
        v.setGravity(Gravity.END);v.setMaxLines(2);v.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(0,-2,1);params.leftMargin=ui.dp(12);
        row.addView(v,params);
        card.addView(row);
    }

    private void sample(String text){
        nextRow();
        LinearLayout row=rowBox(10);
        TextView t=ui.text(text,13,Ui.MUTED);
        row.addView(t,new LinearLayout.LayoutParams(-1,-2));
        card.addView(row);
    }

    /**
     * Appearance changes must repaint screens already on the back stack. Clearing the task and
     * relaunching MainActivity rebuilds its views with the fresh Ui tokens, then re-enters here.
     */
    private void restart(){
        app.applyThemeMode();Ui.applyTheme();
        Intent intent=new Intent(this,MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(intent);
        Intent again=new Intent(this,AppSettingsActivity.class);
        again.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
        startActivity(again);
        overridePendingTransition(android.R.anim.fade_in,android.R.anim.fade_out);
        finish();
    }

    private long cacheSize(){
        long total=size(new File(getCacheDir(),"previews"));
        File[] temp=getCacheDir().listFiles();
        if(temp!=null)for(File f:temp)if(f.isFile()&&f.getName().startsWith("upload-"))total+=f.length();
        return total;
    }
    private static long size(File f){if(f==null||!f.exists())return 0;if(f.isFile())return f.length();long sum=0;File[] kids=f.listFiles();if(kids!=null)for(File k:kids)sum+=size(k);return sum;}
    private static void deleteContents(File dir){if(dir==null||!dir.exists())return;File[] kids=dir.listFiles();if(kids==null)return;for(File f:kids){if(f.isDirectory())deleteContents(f);else f.delete();f.delete();}}
}
