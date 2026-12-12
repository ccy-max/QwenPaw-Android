package cn.qwenpaw.android;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.NotificationManagerCompat;
import com.google.android.material.switchmaterial.SwitchMaterial;

/**
 * Notification preferences: whether the app may notify at all (a system permission, so the top
 * card only reports it and links to Android settings) and which event types are worth a banner.
 *
 * <p>The toggles gate {@link Notifier}; changing one takes effect on the next background poll, no
 * restart needed. Everything here is device-local like the rest of AppSettingsActivity.
 */
public final class NotificationsActivity extends AppCompatActivity {
    private Ui ui;
    private AppPrefs prefs;
    private TextView status;
    private LinearLayout body;

    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);
        ui=new Ui(this);prefs=((PawApplication)getApplication()).appPrefs;prefs.reload();Ui.applyTheme();
        LinearLayout root=ui.column();root.setBackgroundColor(Ui.BG);
        root.setPadding(ui.dp(16),0,ui.dp(16),ui.dp(8));
        root.setOnApplyWindowInsetsListener((v,insets)->{
            v.setPadding(ui.dp(16),insets.getSystemWindowInsetTop(),ui.dp(16),Math.max(ui.dp(8),insets.getSystemWindowInsetBottom()));
            return insets;
        });
        root.requestApplyInsets();
        LinearLayout head=ui.row();head.setPadding(0,ui.dp(4),0,ui.dp(2));
        head.addView(ui.backButton("返回",v->finish()));
        LinearLayout words=ui.column();words.setGravity(Gravity.CENTER_VERTICAL);words.setPadding(ui.dp(12),0,ui.dp(8),0);
        words.addView(ui.heading("通知",20));
        words.addView(ui.text("系统通知与提醒类型",11,Ui.MUTED));
        head.addView(words,new LinearLayout.LayoutParams(0,ui.dp(52),1));
        root.addView(head,new LinearLayout.LayoutParams(-1,ui.dp(58)));
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        body=ui.column();body.setPadding(0,ui.dp(4),0,ui.dp(24));scroll.addView(body);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(root);
        render();
    }

    private void render(){
        body.removeAllViews();
        systemCard();
        LinearLayout card=ui.column();card.setBackground(ui.shape(Ui.SURFACE,16,Ui.LINE));
        body.addView(card,new LinearLayout.LayoutParams(-1,-2));
        cardHasRows=false;this.card=card;
        toggle("操作授权","在执行操作前进行授权",prefs.notifyApproval(),prefs::notifyApproval);
        toggle("问答","回复实时查询",prefs.notifyChat(),prefs::notifyChat);
        toggle("邮件通知","收到新邮件时提醒",prefs.notifyMail(),prefs::notifyMail);
        toggle("任务完成","任务完成时收到通知",prefs.notifyTask(),prefs::notifyTask);
        TextView note=ui.text("系统省电策略可能延迟或暂停后台提醒；收不到时请在系统设置中允许 QwenPaw 后台运行。",11,Ui.MUTED);
        note.setPadding(ui.dp(4),ui.dp(12),ui.dp(4),0);
        body.addView(note);
    }

    /** Top card mirrors the system state; only Android can grant or revoke notifications. */
    private void systemCard(){
        LinearLayout card=ui.row();card.setPadding(ui.dp(14),ui.dp(14),ui.dp(10),ui.dp(14));
        card.setBackground(ui.ripple(Ui.SURFACE,16));card.setContentDescription("打开系统通知设置");
        LinearLayout art=ui.column();art.setGravity(Gravity.CENTER);art.setBackground(ui.shape(Ui.SOFT,12,0));
        art.addView(ui.icon("bell",Ui.ACCENT,22));
        LinearLayout.LayoutParams artParams=new LinearLayout.LayoutParams(ui.dp(46),ui.dp(46));
        card.addView(art,artParams);
        LinearLayout words=ui.column();words.setPadding(ui.dp(12),0,ui.dp(8),0);
        words.addView(ui.text("系统通知",13,Ui.INK));
        TextView desc=ui.text("当有新消息到达时，您将在主屏幕收到通知",11,Ui.MUTED);
        desc.setMaxLines(2);desc.setEllipsize(TextUtils.TruncateAt.END);
        words.addView(desc);
        card.addView(words,new LinearLayout.LayoutParams(0,-2,1));
        status=ui.text("",12,Ui.MUTED);
        status.setSingleLine(true);
        card.addView(status);
        card.addView(ui.icon("right",Ui.MUTED,16));
        card.setOnClickListener(v->openSystemSettings());
        LinearLayout holder=ui.column();holder.setPadding(0,ui.dp(4),0,ui.dp(4));holder.addView(card);
        body.addView(holder,new LinearLayout.LayoutParams(-1,-2));
        updateStatus();
    }

    private void openSystemSettings(){
        Intent intent;
        if(Build.VERSION.SDK_INT>=26){
            intent=new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName());
        }else{
            intent=new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName()));
        }
        try{startActivity(intent);}
        catch(Exception ignored){
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())));
        }
    }

    private void updateStatus(){
        if(status==null)return;
        boolean on=NotificationManagerCompat.from(this).areNotificationsEnabled();
        int wanted=on?Ui.ACCENT:Ui.MUTED;
        if(status.getCurrentTextColor()!=wanted)status.setTextColor(wanted);
        status.setText(on?"已开启":"未开启");
    }

    @Override protected void onResume(){super.onResume();updateStatus();}

    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results){
        super.onRequestPermissionsResult(code,permissions,results);
        updateStatus();
    }

    private void requestNotificationPermission(){
        if(Build.VERSION.SDK_INT<33)return;
        if(checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},7);
    }

    private LinearLayout card;
    private boolean cardHasRows;

    private void nextRow(){
        if(cardHasRows){
            View line=new View(this);line.setBackgroundColor(Ui.LINE);
            LinearLayout holder=ui.column();holder.setPadding(ui.dp(14),0,0,0);
            holder.addView(line,new LinearLayout.LayoutParams(-1,Math.max(1,ui.dp(0.7f))));
            card.addView(holder);
        }
        cardHasRows=true;
    }

    private void toggle(String label,String sub,boolean on,java.util.function.Consumer<Boolean> setter){
        nextRow();
        LinearLayout row=ui.row();row.setPadding(ui.dp(14),ui.dp(11),ui.dp(14),ui.dp(11));
        LinearLayout words=ui.column();
        words.addView(ui.text(label,13,Ui.INK));
        if(!sub.isEmpty())words.addView(ui.text(sub,11,Ui.MUTED));
        row.addView(words,new LinearLayout.LayoutParams(0,-2,1));
        SwitchMaterial sw=new SwitchMaterial(this);
        sw.setThumbTintList(new android.content.res.ColorStateList(
            new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},
            new int[]{0xffffffff,Ui.MUTED}));
        sw.setTrackTintList(new android.content.res.ColorStateList(
            new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},
            new int[]{Ui.ACCENT,Ui.LINE}));
        sw.setChecked(on);
        sw.setOnCheckedChangeListener((v,value)->{
            setter.accept(value);
            // Turning anything on is only useful if Android lets us post; ask once, inline.
            if(value)requestNotificationPermission();
        });
        row.addView(sw);
        card.addView(row);
    }
}
