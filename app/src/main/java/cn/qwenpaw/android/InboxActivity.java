package cn.qwenpaw.android;

import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import com.google.android.material.button.MaterialButton;
import org.json.JSONArray;
import org.json.JSONObject;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * The inbox the console shows on the PC: cron/heartbeat/mail/memory results that arrived while
 * nobody was watching a chat. Rows mark themselves read when opened; the header can clear the
 * whole list at once, and an event can be deleted from its detail sheet.
 *
 * <p>Filtering is client-side on the fetched page (the server caps a page at 500 events), which
 * keeps chip switching instant and lets the unread count stay consistent with what is on screen.
 */
public final class InboxActivity extends AppCompatActivity {
    private static final int PAGE=500;
    private Ui ui;
    private ChatController c;
    private ListView list;
    private TextView empty,summary;
    private MaterialButton markAll;
    private final List<JSONObject> all=new ArrayList<>();
    private final List<JSONObject> shown=new ArrayList<>();
    private Adapter adapter;
    private String source="all";
    private boolean unreadOnly;
    private boolean loading;

    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);
        ui=new Ui(this);c=((PawApplication)getApplication()).chat;
        LinearLayout root=ui.column();root.setBackgroundColor(Ui.BG);
        root.setOnApplyWindowInsetsListener((v,insets)->{
            v.setPadding(ui.dp(16),insets.getSystemWindowInsetTop(),ui.dp(16),Math.max(ui.dp(8),insets.getSystemWindowInsetBottom()));
            return insets;
        });
        root.requestApplyInsets();
        LinearLayout head=ui.row();head.setPadding(0,ui.dp(4),0,ui.dp(2));
        head.addView(ui.backButton("返回",v->finish()));
        LinearLayout words=ui.column();words.setGravity(Gravity.CENTER_VERTICAL);words.setPadding(ui.dp(12),0,ui.dp(8),0);
        words.addView(ui.heading("收件箱",20));
        summary=ui.text("",11,Ui.MUTED);
        words.addView(summary);
        head.addView(words,new LinearLayout.LayoutParams(0,ui.dp(52),1));
        markAll=ui.compactPill("全部已读",Ui.SOFT,Ui.INK,v->markEverythingRead());
        head.addView(markAll);
        root.addView(head,new LinearLayout.LayoutParams(-1,ui.dp(58)));

        android.widget.HorizontalScrollView chips=new android.widget.HorizontalScrollView(this);
        chips.setHorizontalScrollBarEnabled(false);chips.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout chipRow=ui.row();chips.addView(chipRow);
        chipRow.addView(chip("全部","all"),new LinearLayout.LayoutParams(-2,ui.dp(44)));
        chipRow.addView(chip("未读","unread"),new LinearLayout.LayoutParams(-2,ui.dp(44)));
        chipRow.addView(chip("定时任务","cron"),new LinearLayout.LayoutParams(-2,ui.dp(44)));
        chipRow.addView(chip("心跳","heartbeat"),new LinearLayout.LayoutParams(-2,ui.dp(44)));
        chipRow.addView(chip("邮件","mail"),new LinearLayout.LayoutParams(-2,ui.dp(44)));
        chipRow.addView(chip("记忆","memory"),new LinearLayout.LayoutParams(-2,ui.dp(44)));
        root.addView(chips,new LinearLayout.LayoutParams(-1,ui.dp(46)));

        list=new ListView(this);list.setDivider(null);list.setDividerHeight(0);
        list.setPadding(0,ui.dp(4),0,ui.dp(24));list.setClipToPadding(false);
        list.setSelector(ui.ripple(Ui.SOFT,12));
        adapter=new Adapter();list.setAdapter(adapter);
        list.setOnItemClickListener((p,v,i,id)->openEvent(shown.get(i)));
        list.setOnItemLongClickListener((p,v,i,id)->{confirmDelete(shown.get(i));return true;});
        android.widget.FrameLayout center=new android.widget.FrameLayout(this);
        center.addView(list,new android.widget.FrameLayout.LayoutParams(-1,-1));
        empty=ui.text("收件箱是空的",13,Ui.MUTED);empty.setGravity(Gravity.CENTER);
        empty.setOnClickListener(v->load());
        center.addView(empty,new android.widget.FrameLayout.LayoutParams(-1,-1));
        root.addView(center,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(root);
        load();
    }

    private MaterialButton chip(String label,String value){
        boolean on=value.equals(source)||("unread".equals(value)&&unreadOnly);
        MaterialButton b=ui.compactPill(label,on?Ui.TINT:Ui.SURFACE,on?Ui.ACCENT:Ui.MUTED,null);
        b.setStrokeWidth(ui.dp(1));
        b.setStrokeColor(android.content.res.ColorStateList.valueOf(on?Ui.ACCENT:Ui.LINE));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-2,ui.dp(34));
        p.rightMargin=ui.dp(8);b.setLayoutParams(p);
        b.setOnClickListener(v->{
            if("unread".equals(value)){unreadOnly=!unreadOnly;}
            else{source=value;if(!value.equals("all"))unreadOnly=false;}
            renderChips(v);
            applyFilter();
        });
        return b;
    }

    /** Re-tints every chip; the row is small enough that rebuilding is unnecessary. */
    private void renderChips(View any){
        ViewGroup row=(ViewGroup)any.getParent();
        for(int i=0;i<row.getChildCount();i++){
            MaterialButton b=(MaterialButton)row.getChildAt(i);
            boolean on=false;
            if(i==0)on="all".equals(source)&&!unreadOnly;
            else if(i==1)on=unreadOnly;
            else{
                String[] values={"all","unread","cron","heartbeat","mail","memory"};
                on=values[i].equals(source);
            }
            ui.tone(b,on?Ui.TINT:Ui.SURFACE,on?Ui.ACCENT:Ui.MUTED);
            b.setStrokeColor(android.content.res.ColorStateList.valueOf(on?Ui.ACCENT:Ui.LINE));
        }
    }

    private void load(){
        if(c==null){finish();return;}
        loading=true;summary.setText("正在加载…");
        c.task(a->Json.object(a.call("GET","/console/inbox/events?limit="+PAGE,null)),r->{
            loading=false;
            all.clear();
            JSONArray events=Json.array(r.opt("events"));
            for(int i=0;i<events.length();i++){
                JSONObject e=events.optJSONObject(i);if(e!=null)all.add(e);
            }
            applyFilter();
        },e->{
            loading=false;
            summary.setText("加载失败");
            shown.clear();adapter.notifyDataSetChanged();
            empty.setVisibility(View.VISIBLE);
            empty.setText("加载失败 · 点击重试");
        });
    }

    private void applyFilter(){
        shown.clear();
        for(JSONObject e:all){
            if(unreadOnly&&e.optBoolean("read",false))continue;
            if(!"all".equals(source)&&!source.equals(Json.str(e,"source_type")))continue;
            shown.add(e);
        }
        int unread=0;for(JSONObject e:all)if(!e.optBoolean("read",false))unread++;
        summary.setText(unread==0?all.size()+" 条 · 全部已读":unread+" 条未读 · 共 "+all.size()+" 条");
        markAll.setVisibility(unread>0?View.VISIBLE:View.GONE);
        adapter.notifyDataSetChanged();
        boolean blank=shown.isEmpty();
        empty.setVisibility(blank?View.VISIBLE:View.GONE);
        if(blank)empty.setText(loading?"正在加载…":"没有符合条件的消息");
    }

    private void openEvent(JSONObject event){
        if(!event.optBoolean("read",false)){
            Json.put(event,"read",true);
            postRead(Json.arr(Json.str(event,"id")));
            applyFilter();
        }
        LinearLayout card=ui.column();
        card.setBackground(ui.shape(Ui.SURFACE,20,0));
        card.setPadding(ui.dp(18),ui.dp(18),ui.dp(18),ui.dp(14));
        TextView title=ui.heading(Json.str(event,"title","消息"),17);
        card.addView(title);
        TextView meta=ui.text(sourceLabel(Json.str(event,"source_type"))+" · "+when(event.optDouble("created_at",0)),11,Ui.MUTED);
        meta.setPadding(0,ui.dp(6),0,0);card.addView(meta);
        View line=new View(this);line.setBackgroundColor(Ui.LINE);
        LinearLayout.LayoutParams lineParams=new LinearLayout.LayoutParams(-1,Math.max(1,ui.dp(0.8f)));
        lineParams.topMargin=ui.dp(14);lineParams.bottomMargin=ui.dp(14);
        card.addView(line,lineParams);
        TextView body=ui.text(Json.str(event,"body","（无内容）"),13,Ui.INK);
        body.setTextIsSelectable(true);body.setLineSpacing(ui.dp(4),1f);
        // Measure first so short messages do not float in a fixed-height sheet.
        int width=Math.max(1,(int)(getResources().getDisplayMetrics().widthPixels*0.9f)-ui.dp(36));
        body.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.AT_MOST),View.MeasureSpec.UNSPECIFIED);
        int height=Math.min(body.getMeasuredHeight(),ui.dp(340));
        android.widget.ScrollView scroll=new android.widget.ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);scroll.addView(body);
        card.addView(scroll,new LinearLayout.LayoutParams(-1,Math.max(ui.dp(40),height)));
        LinearLayout actions=ui.row();actions.setGravity(Gravity.END);actions.setPadding(0,ui.dp(16),0,0);
        MaterialButton delete=ui.outlineButton("删除",null,v->{});
        delete.setTextColor(Ui.DANGER);
        actions.addView(delete);
        MaterialButton close=ui.button("关闭",null,true,v->{});
        LinearLayout.LayoutParams closeParams=new LinearLayout.LayoutParams(-2,ui.dp(48));
        closeParams.leftMargin=ui.dp(10);
        actions.addView(close,closeParams);
        card.addView(actions);
        Dialog dialog=new Dialog(this);
        dialog.setContentView(card);
        dialog.setOnShowListener(d->{
            Window window=dialog.getWindow();
            if(window!=null){
                window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                window.setLayout((int)(getResources().getDisplayMetrics().widthPixels*0.9f),ViewGroup.LayoutParams.WRAP_CONTENT);
            }
        });
        delete.setOnClickListener(v->{dialog.dismiss();confirmDelete(event);});
        close.setOnClickListener(v->dialog.dismiss());
        dialog.show();
    }

    private void postRead(JSONArray ids){
        JSONObject payload=new JSONObject();Json.put(payload,"event_ids",ids);
        c.task(a->a.call("POST","/console/inbox/read",payload),r->{},e->{});
    }

    private void markEverythingRead(){
        JSONObject payload=new JSONObject();Json.put(payload,"all",true);
        c.task(a->a.call("POST","/console/inbox/read",payload),r->{
            for(JSONObject e:all)Json.put(e,"read",true);
            applyFilter();
        },e->android.widget.Toast.makeText(this,"操作失败 · "+StatusText.friendly(e),android.widget.Toast.LENGTH_SHORT).show());
    }

    private void confirmDelete(JSONObject event){
        LinearLayout card=ui.column();
        card.setBackground(ui.shape(Ui.SURFACE,20,0));
        card.setPadding(ui.dp(18),ui.dp(18),ui.dp(18),ui.dp(14));
        card.addView(ui.heading("删除这条消息？",16));
        TextView name=ui.text(Json.str(event,"title",""),12,Ui.MUTED);
        name.setPadding(0,ui.dp(8),0,0);card.addView(name);
        LinearLayout actions=ui.row();actions.setGravity(Gravity.END);actions.setPadding(0,ui.dp(18),0,0);
        MaterialButton cancel=ui.outlineButton("取消",null,v->{});
        actions.addView(cancel);
        MaterialButton remove=ui.button("删除",null,true,v->{});
        ui.tone(remove,Ui.DANGER,Ui.WHITE);
        LinearLayout.LayoutParams removeParams=new LinearLayout.LayoutParams(-2,ui.dp(48));
        removeParams.leftMargin=ui.dp(10);
        actions.addView(remove,removeParams);
        card.addView(actions);
        Dialog dialog=new Dialog(this);
        dialog.setContentView(card);
        dialog.setOnShowListener(d->{
            Window window=dialog.getWindow();
            if(window!=null){
                window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                window.setLayout((int)(getResources().getDisplayMetrics().widthPixels*0.9f),ViewGroup.LayoutParams.WRAP_CONTENT);
            }
        });
        cancel.setOnClickListener(v->dialog.dismiss());
        remove.setOnClickListener(v->{dialog.dismiss();deleteEvent(event);});
        dialog.show();
    }

    private void deleteEvent(JSONObject event){
        String id=Json.str(event,"id");
        c.task(a->a.call("DELETE","/console/inbox/events/"+id,null),r->{
            all.remove(event);applyFilter();
        },e->android.widget.Toast.makeText(this,"删除失败 · "+StatusText.friendly(e),android.widget.Toast.LENGTH_SHORT).show());
    }

    private static String sourceLabel(String type){
        switch(type){
            case "cron":return "定时任务";
            case "heartbeat":return "心跳";
            case "mail":return "邮件";
            case "memory":return "记忆";
            case "community":return "社区";
            case "skills":return "技能";
            default:return "消息";
        }
    }

    private static String when(double seconds){
        if(seconds<=0)return "";
        ZonedDateTime at=Instant.ofEpochMilli((long)(seconds*1000)).atZone(ZoneId.systemDefault());
        ZonedDateTime now=ZonedDateTime.now();
        long minutes=Math.max(0,java.time.Duration.between(at,now).toMinutes());
        if(minutes<1)return "刚刚";
        if(minutes<60)return minutes+" 分钟前";
        DateTimeFormatter clock=DateTimeFormatter.ofPattern("HH:mm");
        if(at.toLocalDate().equals(now.toLocalDate()))return at.format(clock);
        if(at.toLocalDate().equals(now.toLocalDate().minusDays(1)))return "昨天 "+at.format(clock);
        if(at.getYear()==now.getYear())return at.getMonthValue()+"月"+at.getDayOfMonth()+"日";
        return at.getYear()+"年"+at.getMonthValue()+"月"+at.getDayOfMonth()+"日";
    }

    private final class Adapter extends BaseAdapter {
        @Override public int getCount(){return shown.size();}
        @Override public Object getItem(int i){return shown.get(i);}
        @Override public long getItemId(int i){return i;}
        @Override public View getView(int index,View reused,ViewGroup parent){
            LinearLayout row=ui.column();row.setPadding(ui.dp(6),ui.dp(10),ui.dp(6),ui.dp(10));
            JSONObject e=shown.get(index);
            LinearLayout head=ui.row();
            View dot=new View(InboxActivity.this);
            dot.setBackground(ui.shape(e.optBoolean("read",false)?Ui.BG:Ui.ACCENT,99,0));
            LinearLayout.LayoutParams dotParams=new LinearLayout.LayoutParams(ui.dp(7),ui.dp(7));
            dotParams.rightMargin=ui.dp(8);dotParams.gravity=Gravity.CENTER_VERTICAL;
            head.addView(dot,dotParams);
            TextView title=ui.text(Json.str(e,"title","消息"),13,Ui.INK);
            title.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
            title.setMaxLines(1);title.setEllipsize(TextUtils.TruncateAt.END);
            head.addView(title,new LinearLayout.LayoutParams(0,-2,1));
            TextView time=ui.text(when(e.optDouble("created_at",0)),11,Ui.MUTED);
            head.addView(time);
            row.addView(head);
            String body=Json.str(e,"body","").replace('\n',' ').trim();
            if(!body.isEmpty()){
                TextView preview=ui.text(body,12,Ui.MUTED);
                preview.setMaxLines(2);preview.setEllipsize(TextUtils.TruncateAt.END);
                preview.setPadding(ui.dp(15),ui.dp(4),0,0);
                row.addView(preview);
            }
            TextView meta=ui.text(sourceLabel(Json.str(e,"source_type")),10,Ui.MUTED);
            meta.setPadding(ui.dp(15),ui.dp(5),0,0);
            row.addView(meta);
            return row;
        }
    }
}
