package cn.qwenpaw.android;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import android.content.res.ColorStateList;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import org.json.JSONObject;

/** Full-page reader for one inbox message; replacing the old popup dialog so long content scrolls naturally. */
public final class InboxDetailActivity extends AppCompatActivity {
    static final String EXTRA_EVENT="inbox_event",EXTRA_DELETED_ID="deleted_id";
    private Ui ui;
    private ChatController c;
    private JSONObject event;
    private String eventId="";
    private MaterialButton deleteButton;
    private boolean deleting;

    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);
        ui=new Ui(this);c=((PawApplication)getApplication()).chat;
        String raw=getIntent().getStringExtra(EXTRA_EVENT);
        if(raw==null||raw.isBlank()){finish();return;}
        event=Json.object(Json.parse(raw));
        if(event.length()==0){finish();return;}
        eventId=Json.str(event,"id");
        LinearLayout root=ui.column();root.setBackgroundColor(Ui.BG);
        root.setOnApplyWindowInsetsListener((v,insets)->{
            v.setPadding(ui.dp(16),insets.getSystemWindowInsetTop(),ui.dp(16),Math.max(ui.dp(8),insets.getSystemWindowInsetBottom()));
            return insets;
        });
        root.requestApplyInsets();

        LinearLayout head=ui.row();head.setPadding(0,ui.dp(4),0,ui.dp(2));
        head.addView(ui.backButton("返回收件箱",v->finish()));
        LinearLayout words=ui.column();words.setGravity(Gravity.CENTER_VERTICAL);words.setPadding(ui.dp(12),0,ui.dp(8),0);
        words.addView(ui.heading("消息详情",20));
        String type=InboxActivity.sourceLabel(Json.str(event,"source_type"));
        String time=InboxActivity.when(event.optDouble("created_at",0));
        TextView summary=ui.text(type+(time.isEmpty()?"":" · "+time),11,Ui.MUTED);
        words.addView(summary);
        head.addView(words,new LinearLayout.LayoutParams(0,ui.dp(52),1));
        head.addView(new View(this),new LinearLayout.LayoutParams(ui.dp(40),ui.dp(40)));
        root.addView(head,new LinearLayout.LayoutParams(-1,ui.dp(58)));

        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setVerticalScrollBarEnabled(false);scroll.setClipToPadding(false);
        LinearLayout content=ui.column();content.setPadding(0,ui.dp(4),0,ui.dp(24));scroll.addView(content);

        LinearLayout card=ui.column();ui.padding(card,18,18);
        card.setBackground(ui.shape(Ui.SURFACE,18,Ui.LINE));
        LinearLayout meta=ui.row();
        TextView badge=ui.text(type,11,Ui.ACCENT);
        badge.setBackground(ui.shape(Ui.TINT,9,0));badge.setPadding(ui.dp(8),ui.dp(2),ui.dp(8),ui.dp(2));
        meta.addView(badge);
        if(!time.isEmpty()){
            TextView stamp=ui.text(time,11,Ui.MUTED);stamp.setPadding(ui.dp(10),0,0,0);meta.addView(stamp);
        }
        card.addView(meta);
        ui.gap(card,12);
        TextView title=ui.heading(Json.str(event,"title","消息"),20);
        title.setLineSpacing(ui.dp(3),1f);title.setTextIsSelectable(true);card.addView(title);
        ui.gap(card,14);
        View line=new View(this);line.setBackgroundColor(Ui.LINE);
        card.addView(line,new LinearLayout.LayoutParams(-1,Math.max(1,ui.dp(0.8f))));
        ui.gap(card,14);
        String bodyText=Json.str(event,"body","");
        if(bodyText.trim().isEmpty()){
            card.addView(ui.text("（无内容）",14,Ui.MUTED));
        }else{
            TextView body=ui.text(bodyText,14,Ui.INK);
            body.setTextIsSelectable(true);body.setLineSpacing(ui.dp(5),1.15f);
            card.addView(body,new LinearLayout.LayoutParams(-1,-2));
        }
        content.addView(card,new LinearLayout.LayoutParams(-1,-2));

        LinearLayout actions=ui.row();actions.setPadding(0,ui.dp(4),0,0);
        MaterialButton copy=ui.outlineButton("复制正文","copy",v->copyBody(bodyText));
        actions.addView(copy,new LinearLayout.LayoutParams(0,ui.dp(46),1));
        if(c!=null&&!eventId.isEmpty()){
            designGap(actions,10);
            deleteButton=ui.outlineButton("删除消息",null,v->confirmDelete());
            deleteButton.setTextColor(Ui.DANGER);
            deleteButton.setStrokeColor(ColorStateList.valueOf(Ui.DANGER_LINE));
            deleteButton.setBackgroundTintList(ColorStateList.valueOf(Ui.SURFACE));
            actions.addView(deleteButton,new LinearLayout.LayoutParams(0,ui.dp(46),1));
        }
        content.addView(actions,new LinearLayout.LayoutParams(-1,ui.dp(46)));
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(root);
    }

    private void designGap(LinearLayout row,int dp){
        View gap=new View(this);row.addView(gap,new LinearLayout.LayoutParams(ui.dp(dp),1));
    }

    private void copyBody(String bodyText){
        if(bodyText==null||bodyText.isEmpty()){Toast.makeText(this,"没有可复制的内容",Toast.LENGTH_SHORT).show();return;}
        ClipboardManager clipboard=(ClipboardManager)getSystemService(Context.CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(ClipData.newPlainText("收件箱消息",bodyText));
        Toast.makeText(this,"已复制正文",Toast.LENGTH_SHORT).show();
    }

    private void confirmDelete(){
        new MaterialAlertDialogBuilder(this).setTitle("删除这条消息？")
            .setMessage("删除后无法在 App 中撤销。")
            .setNegativeButton("取消",null)
            .setPositiveButton("删除",(d,w)->deleteEvent()).show();
    }

    private void deleteEvent(){
        if(deleting||c==null||eventId.isEmpty())return;
        deleting=true;
        if(deleteButton!=null){deleteButton.setEnabled(false);deleteButton.setText("正在删除…");}
        c.task(a->a.call("DELETE","/console/inbox/events/"+ApiClient.enc(eventId),null),r->{
            if(isFinishing()||isDestroyed())return;
            Intent data=new Intent();data.putExtra(EXTRA_DELETED_ID,eventId);
            setResult(RESULT_OK,data);finish();
        },e->{
            deleting=false;
            if(isFinishing()||isDestroyed())return;
            if(deleteButton!=null){deleteButton.setEnabled(true);deleteButton.setText("删除消息");}
            Toast.makeText(this,"删除失败 · "+StatusText.friendly(e),Toast.LENGTH_SHORT).show();
        });
    }
}
