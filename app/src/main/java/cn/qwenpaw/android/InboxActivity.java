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
import android.widget.AbsListView;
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
 * <p>Paged like the console: each page asks the server for 30 events with the active filter, so a
 * 5000-event mailbox costs one page instead of a full download. The server also returns the
 * filtered total and unread count, which is what the header and the "load more" trigger use.
 */
public final class InboxActivity extends AppCompatActivity {
    private static final int PAGE=30;
    private Ui ui;
    private ChatController c;
    private ListView list;
    private TextView empty,summary,footer;
    private MaterialButton markAll;
    private final List<JSONObject> items=new ArrayList<>();
    private Adapter adapter;
    private String source="all";
    private boolean unreadOnly;
    private boolean loading,more=true;
    private int total,unread,offset,requestId;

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
        list.setPadding(0,ui.dp(4),0,ui.dp(24));list.setClipToPadding(false);list.setVerticalScrollBarEnabled(false);
        list.setSelector(ui.ripple(Ui.SOFT,12));
        footer=ui.text("正在加载…",11,Ui.MUTED);footer.setGravity(Gravity.CENTER);
        footer.setPadding(0,ui.dp(14),0,ui.dp(14));footer.setVisibility(View.GONE);
        list.addFooterView(footer,null,false);
        adapter=new Adapter();list.setAdapter(adapter);
        list.setOnItemClickListener((p,v,i,id)->{if(i>=0&&i<items.size())openEvent(items.get(i));});
        list.setOnItemLongClickListener((p,v,i,id)->{if(i>=0&&i<items.size())confirmDelete(items.get(i));return true;});
        list.setOnScrollListener(new AbsListView.OnScrollListener(){
            public void onScrollStateChanged(AbsListView v,int state){}
            public void onScroll(AbsListView v,int first,int visible,int count){
                // count includes the footer; a page is requested when the last real row is near.
                if(more&&!loading&&first+visible>=items.size())load(false);
            }
        });
        android.widget.FrameLayout center=new android.widget.FrameLayout(this);
        center.addView(list,new android.widget.FrameLayout.LayoutParams(-1,-1));
        empty=ui.text("收件箱是空的",13,Ui.MUTED);empty.setGravity(Gravity.CENTER);
        empty.setOnClickListener(v->{if(items.isEmpty())load(true);});
        center.addView(empty,new android.widget.FrameLayout.LayoutParams(-1,-1));
        root.addView(center,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(root);
        load(true);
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
            else{source=value;unreadOnly=false;}
            // A filter change invalidates the page window: drop in-flight work and start over.
            requestId++;loading=false;
            renderChips(v);
            load(true);
            list.setSelection(0);
        });
        return b;
    }

    private void renderChips(View any){
        ViewGroup row=(ViewGroup)any.getParent();
        String[] values={"all","unread","cron","heartbeat","mail","memory"};
        for(int i=0;i<row.getChildCount();i++){
            MaterialButton b=(MaterialButton)row.getChildAt(i);
            boolean on=i==1?unreadOnly:(i==0?"all".equals(source)&&!unreadOnly:values[i].equals(source)&&!unreadOnly);
            ui.tone(b,on?Ui.TINT:Ui.SURFACE,on?Ui.ACCENT:Ui.MUTED);
            b.setStrokeColor(android.content.res.ColorStateList.valueOf(on?Ui.ACCENT:Ui.LINE));
        }
    }

    /** Fetches one page; reset clears the list first (first load and every filter change). */
    private void load(boolean reset){
        if(c==null){finish();return;}
        if(reset){items.clear();offset=0;more=true;unread=0;total=0;requestId++;loading=false;adapter.notifyDataSetChanged();}
        if(loading||!more)return;
        final int id=++requestId;
        loading=true;
        if(reset){empty.setVisibility(View.VISIBLE);empty.setText("正在加载…");}
        updateFooter();
        String path="/console/inbox/events?limit="+PAGE+"&offset="+offset
            +("all".equals(source)?"":"&source_type="+source)
            +(unreadOnly?"&unread_only=true":"");
        c.task(a->Json.object(a.call("GET",path,null)),r->{
            if(id!=requestId)return;
            loading=false;
            JSONArray events=Json.array(r.opt("events"));
            for(int i=0;i<events.length();i++){
                JSONObject e=events.optJSONObject(i);if(e!=null)items.add(e);
            }
            offset=items.size();
            total=r.optInt("total",items.size());
            unread=r.optInt("unread_count",0);
            more=items.size()<total;
            applyState();
        },e->{
            if(id!=requestId)return;
            loading=false;updateFooter();
            if(items.isEmpty()){
                empty.setVisibility(View.VISIBLE);empty.setText("加载失败 · 点击重试");
                summary.setText("加载失败");
            }else{
                android.widget.Toast.makeText(this,"加载失败 · "+StatusText.friendly(e),android.widget.Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void applyState(){
        if(unreadOnly)summary.setText(unread+" 条未读");
        else summary.setText(unread>0?unread+" 条未读 · 共 "+total+" 条":total+" 条 · 全部已读");
        markAll.setVisibility(unread>0?View.VISIBLE:View.GONE);
        boolean blank=items.isEmpty();
        empty.setVisibility(blank?View.VISIBLE:View.GONE);
        if(blank)empty.setText(loading?"正在加载…":"没有符合条件的消息");
        adapter.notifyDataSetChanged();
        updateFooter();
    }

    private void updateFooter(){
        if(footer==null)return;
        footer.setVisibility(loading&&!items.isEmpty()?View.VISIBLE:View.GONE);
    }

    private void openEvent(JSONObject event){
        if(!event.optBoolean("read",false)){
            Json.put(event,"read",true);
            postRead(Json.arr(Json.str(event,"id")));
            unread=Math.max(0,unread-1);
            applyState();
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
        if(!"all".equals(source)){
            JSONArray sources=new JSONArray();sources.put(source);Json.put(payload,"source_types",sources);
        }
        c.task(a->a.call("POST","/console/inbox/read",payload),r->{
            for(JSONObject e:items)Json.put(e,"read",true);
            unread=0;
            if(unreadOnly)load(true);else applyState();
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
            items.remove(event);total=Math.max(0,total-1);more=items.size()<total;
            if(!event.optBoolean("read",false))unread=Math.max(0,unread-1);
            applyState();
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
        @Override public int getCount(){return items.size();}
        @Override public Object getItem(int i){return items.get(i);}
        @Override public long getItemId(int i){return i;}
        @Override public View getView(int index,View reused,ViewGroup parent){
            LinearLayout row=ui.column();row.setPadding(ui.dp(6),ui.dp(10),ui.dp(6),ui.dp(10));
            JSONObject e=items.get(index);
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
