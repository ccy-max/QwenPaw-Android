package cn.qwenpaw.android;

import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;

/**
 * Update screen in a separate process, reachable from the app shortcut or crash recovery.
 *
 * <p>When the chat UI crashed, reopening the chat is the only thing the user actually needs; the
 * update check is optional and, in builds without a configured update service, did nothing but
 * show "此版本未配置升级服务". So the recovering case puts "尝试打开聊天" first and drops the
 * update button entirely when there is no service to reach.
 */
public final class UpdateRecoveryActivity extends AppCompatActivity {
    private AppUpdater updater;
    private boolean checked;

    /** Mirrors AppUpdater's own guard: without a channel or origin there is nothing to check. */
    private static boolean updateServiceConfigured() {
        return !BuildConfig.UPDATE_CHANNEL.isEmpty() && !UpdateRelease.ORIGIN.isEmpty();
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        updater=new AppUpdater(this);
        boolean recovering=((PawApplication)getApplication()).needsRecovery();
        boolean canUpdate=updateServiceConfigured();
        Ui ui=new Ui(this);
        LinearLayout page=ui.column();page.setGravity(Gravity.CENTER);page.setPadding(ui.dp(24),ui.dp(24),ui.dp(24),ui.dp(24));
        page.setBackgroundColor(Ui.BG);

        String titleText=recovering?"聊天界面上次意外退出":canUpdate?"QwenPaw 检查更新":"QwenPaw";
        TextView title=ui.heading(titleText,22);
        title.setGravity(Gravity.CENTER);page.addView(title);
        ui.gap(page,12);
        String body;
        if(recovering) body="应用在退出对话时发生了异常，已被安全兜住。重新打开聊天即可继续，之前的对话不会丢失。";
        else body=canUpdate?"在这里检查、下载并安装最新版本。":"此版本未配置升级服务，请通过其他方式获取新版本。";
        TextView hint=ui.text(body,14,Ui.MUTED);
        hint.setGravity(Gravity.CENTER);page.addView(hint);
        ui.gap(page,24);

        Runnable openChat=()->{
            ((PawApplication)getApplication()).clearCrash();
            startActivity(new Intent(this,MainActivity.class));finish();
        };
        // Primary action follows the reason this screen was reached.
        if(recovering||!canUpdate){
            Button open=ui.button("重新打开聊天","right",true,v->openChat.run());
            page.addView(open,new LinearLayout.LayoutParams(-1,ui.dp(56)));
            if(canUpdate){
                ui.gap(page,12);
                Button check=ui.button("检查更新 · "+updater.version(),"down",false,v->updater.check(true));
                page.addView(check,new LinearLayout.LayoutParams(-1,ui.dp(56)));
            }
        } else {
            Button check=ui.button("检查更新 · "+updater.version(),"down",true,v->updater.check(true));
            page.addView(check,new LinearLayout.LayoutParams(-1,ui.dp(56)));
            ui.gap(page,12);
            Button open=ui.button("直接打开聊天","right",false,v->openChat.run());
            page.addView(open,new LinearLayout.LayoutParams(-1,ui.dp(56)));
        }
        setContentView(page);
    }

    @Override protected void onResume() {
        super.onResume();updater.resume();
        // Only probe automatically when there is a service to probe.
        if(!checked&&updateServiceConfigured()){checked=true;getWindow().getDecorView().post(()->updater.check(true));}
    }

    @Override protected void onDestroy(){updater.close();super.onDestroy();}
}
