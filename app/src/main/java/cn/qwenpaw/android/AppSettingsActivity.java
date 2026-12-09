package cn.qwenpaw.android;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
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
    private LinearLayout body;

    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);
        ui=new Ui(this);app=(PawApplication)getApplication();prefs=app.appPrefs;
        // restart() recreates this Activity after a preference change; refresh the in-memory
        // tokens here too, otherwise Ui.ACCENT keeps the previous accent until full process death.
        prefs.reload();Ui.applyTheme();
        LinearLayout root=ui.column();root.setBackgroundColor(Ui.BG);
        root.setOnApplyWindowInsetsListener((v,insets)->{v.setPadding(0,insets.getSystemWindowInsetTop(),0,insets.getSystemWindowInsetBottom());return insets;});
        root.requestApplyInsets();
        LinearLayout head=ui.row();head.setPadding(ui.dp(12),ui.dp(6),ui.dp(12),ui.dp(6));
        head.addView(ui.iconButton("返回","back",v->finish()));
        LinearLayout words=ui.column();words.setPadding(ui.dp(8),0,0,0);
        words.addView(ui.heading("应用设置",20));
        words.addView(ui.text("仅影响本机，与服务端无关",11,Ui.MUTED));
        head.addView(words,new LinearLayout.LayoutParams(0,-2,1));root.addView(head);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);
        body=ui.column();body.setPadding(ui.dp(16),ui.dp(8),ui.dp(16),ui.dp(24));scroll.addView(body);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(root);
        render();
    }

    private void render(){
        body.removeAllViews();
        section("外观",() -> {
            choice("主题模式",new String[]{"跟随系统","浅色","深色"},prefs.theme(),v->{
                prefs.theme(v);app.applyThemeMode();restart();
            });
            choice("字体大小",AppPrefs.FONT_LABELS,prefs.fontIndex(),v->{prefs.fontIndex(v);restart();});
            hint("示例文字：QwenPaw 会话列表 · 最终回复",13);
            choice("强调色",AppPrefs.ACCENT_LABELS,prefs.accentIndex(),v->{
                prefs.accentIndex(v);Ui.applyTheme();restart();
            });
            choice("界面密度",new String[]{"紧凑","标准"},prefs.density(),v->{prefs.density(v);restart();});
        });
        section("交互",() -> {
            toggle("自动跟随最新消息","运行时自动滚动到最新回复",prefs.autoFollow(),prefs::autoFollow);
            toggle("发送前确认","避免误触，发送时先弹确认",prefs.sendConfirm(),prefs::sendConfirm);
            toggle("回车发送消息","关闭后回车换行、点按钮发送",prefs.enterSend(),prefs::enterSend);
            toggle("显示回到底部按钮","关闭后仅靠手动滚动查看历史",prefs.followButton(),v->{prefs.followButton(v);restart();});
        });
        section("数据与隐私",() -> {
            long bytes=cacheSize();
            action("清除预览缓存",bytes<=0?"当前没有缓存":String.format("占用 %.1f MB",bytes/1048576f),v->{
                deleteContents(new File(getCacheDir(),"previews"));
                new MaterialAlertDialogBuilder(this).setTitle("已清除").setMessage("预览缓存已清理。").setPositiveButton("好",null).show();
                render();
            });
            action("清除图片与临时文件","清理工具图与上传过程中的临时副本",v->{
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
        section("关于",() -> {
            String version="";try{version=getPackageManager().getPackageInfo(getPackageName(),0).versionName;}catch(Exception ignored){}
            info("版本","QwenPaw Android · v"+version);
            info("服务器",app.chat==null?"—":Accounts.host(app.chat.base));
            info("开源项目","https://github.com/ccy-max/QwenPaw-Android");
        });
    }

    private LinearLayout card;
    private void section(String title,Runnable fill){
        TextView label=ui.heading(title,16);label.setPadding(0,ui.dp(12),0,ui.dp(6));body.addView(label);
        card=ui.column();card.setBackground(ui.shape(Ui.SURFACE,16,Ui.LINE));
        body.addView(card);
        fill.run();
    }

    private void choice(String label,String[] names,int selected,java.util.function.IntConsumer onPick){
        LinearLayout row=ui.row();row.setPadding(ui.dp(14),ui.dp(10),ui.dp(14),ui.dp(10));
        TextView name=ui.text(label,13,Ui.INK);row.addView(name,new LinearLayout.LayoutParams(0,-2,1));
        MaterialButton pick=ui.button(names[selected],"chevronDown",false,v->{
            new MaterialAlertDialogBuilder(this).setTitle(label).setSingleChoiceItems(names,selected,(d,which)->{
                onPick.accept(which);d.dismiss();
            }).setNegativeButton("取消",null).show();
        });
        pick.setPadding(ui.dp(10),0,ui.dp(10),0);pick.setMinimumHeight(ui.dp(40));
        row.addView(pick);card.addView(row);
    }

    private void toggle(String label,String sub,boolean on,java.util.function.Consumer<Boolean> setter){
        LinearLayout row=ui.row();row.setPadding(ui.dp(14),ui.dp(10),ui.dp(14),ui.dp(10));
        LinearLayout words=ui.column();words.addView(ui.text(label,13,Ui.INK));
        if(!sub.isEmpty())words.addView(ui.text(sub,11,Ui.MUTED));
        row.addView(words,new LinearLayout.LayoutParams(0,-2,1));
        SwitchMaterial sw=new SwitchMaterial(this);sw.setChecked(on);
        sw.setOnCheckedChangeListener((v,b)->setter.accept(b));row.addView(sw);
        card.addView(row);
    }

    private void action(String label,String sub,boolean danger,View.OnClickListener click){
        LinearLayout row=ui.row();row.setPadding(ui.dp(14),ui.dp(10),ui.dp(14),ui.dp(10));
        LinearLayout words=ui.column();words.addView(ui.text(label,13,danger?Ui.DANGER:Ui.INK));
        if(!sub.isEmpty())words.addView(ui.text(sub,11,Ui.MUTED));
        row.addView(words,new LinearLayout.LayoutParams(0,-2,1));
        row.addView(ui.icon("right",danger?Ui.DANGER:Ui.MUTED,16));
        row.setOnClickListener(click);row.setBackground(ui.ripple(Ui.SURFACE,12));
        card.addView(row);
    }
    private void action(String label,String sub,View.OnClickListener click){action(label,sub,false,click);}

    private void info(String label,String value){
        LinearLayout row=ui.row();row.setPadding(ui.dp(14),ui.dp(10),ui.dp(14),ui.dp(10));
        row.addView(ui.text(label,13,Ui.MUTED));
        TextView v=ui.text(value,12,Ui.INK);v.setMaxLines(2);v.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(v,new LinearLayout.LayoutParams(0,-2,1));
        card.addView(row);
    }
    private void hint(String text,int size){TextView t=ui.text(text,size,Ui.MUTED);t.setPadding(ui.dp(14),ui.dp(6),ui.dp(14),ui.dp(2));card.addView(t);}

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
