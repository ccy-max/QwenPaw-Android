package cn.qwenpaw.android;

import android.app.Dialog;
import android.content.Intent;
import android.content.res.ColorStateList;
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
import android.widget.FrameLayout;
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
    private static final int PAGE=30,REQ_DETAIL=711;
    private Ui ui;
    private ChatController c;
    private ListView list;
    private TextView empty,summary;
    private View footer,loadingView;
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
        // Compact accent-tinted action with a check glyph, matching the home page filter pills.
        markAll=ui.pill("全部已读","check",true,v->markEverythingRead());
        markAll.setIcon(new Ui.Glyph("check",Ui.ACCENT));
        head.addView(markAll);
        root.addView(head,new LinearLayout.LayoutParams(-1,ui.dp(58)));

        FadeScrollView chips=new FadeScrollView(this,Ui.BG,ui.dp(24));
        chips.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout chipRow=ui.row();chipRow.setGravity(Gravity.CENTER_VERTICAL);chipRow.setPadding(0,ui.dp(5),0,ui.dp(5));chips.addView(chipRow);
        String[] values={"all","unread","cron","heartbeat","mail","memory"};
        String[] labels={"全部","未读","定时任务","心跳","邮件","记忆"};
        for(int i=0;i<values.length;i++)chipRow.addView(chip(labels[i],values[i]),new LinearLayout.LayoutParams(-2,ui.dp(32)));
        root.addView(chips,new LinearLayout.LayoutParams(-1,ui.dp(42)));

        list=new ListView(this);list.setDivider(null);list.setDividerHeight(0);
        list.setPadding(0,ui.dp(4),0,ui.dp(24));list.setClipToPadding(false);list.setVerticalScrollBarEnabled(false);
        list.setSelector(ui.ripple(Ui.SOFT,12));
        footer=ui.loadingOverlay(20);footer.setLayoutParams(new AbsListView.LayoutParams(-1,ui.dp(56)));
        footer.setVisibility(View.GONE);list.addFooterView(footer,null,false);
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
        FrameLayout center=new FrameLayout(this);
        center.addView(list,new FrameLayout.LayoutParams(-1,-1));
        empty=ui.text("收件箱是空的",13,Ui.MUTED);empty.setGravity(Gravity.CENTER);
        empty.setOnClickListener(v->{if(items.isEmpty())load(true);});
        center.addView(empty,new FrameLayout.LayoutParams(-1,-1));
        loadingView=ui.loadingOverlay(24);loadingView.setVisibility(View.GONE);
        center.addView(loadingView,new FrameLayout.LayoutParams(-1,-1));
        root.addView(center,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(root);
        load(true);
    }

    private MaterialButton chip(String label,String value){
        boolean on="unread".equals(value)?unreadOnly:(value.equals(source)&&!unreadOnly);
        MaterialButton b=ui.pill(label,null,on,null);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-2,ui.dp(32));
        p.rightMargin=ui.dp(8);b.setLayoutParams(p);
        styleChip(b,on);
        b.setOnClickListener(v->{
            boolean same="unread".equals(value)?unreadOnly:(!unreadOnly&&value.equals(source));
            if(same)return;
            if("unread".equals(value)){unreadOnly=true;source="all";}
            else{source=value;unreadOnly=false;}
            // A filter change invalidates the page window: drop in-flight work and start over.
            requestId++;loading=false;
            renderChips(v);
            load(true);
            list.setSelection(0);
        });
        return b;
    }

    private void styleChip(MaterialButton b,boolean on){
        ui.tone(b,on?Ui.TINT:Ui.SURFACE,on?Ui.ACCENT:Ui.INK);
        b.setStrokeWidth(ui.dp(1));
        b.setStrokeColor(ColorStateList.valueOf(on?Ui.ACCENT:Ui.LINE));
    }

    private void renderChips(View any){
        ViewGroup row=(ViewGroup)any.getParent();
        String[] values={"all","unread","cron","heartbeat","mail","memory"};
        for(int i=0;i<row.getChildCount();i++){
            MaterialButton b=(MaterialButton)row.getChildAt(i);
            boolean on=i==1?unreadOnly:(i==0?"all".equals(source)&&!unreadOnly:values[i].equals(source)&&!unreadOnly);
            styleChip(b,on);
        }
    }

    /** Fetches one page; reset clears the list first (first load and every filter change). */
    private void load(boolean reset){
        if(c==null){finish();return;}
        if(reset){items.clear();offset=0;more=true;unread=0;total=0;requestId++;loading=false;adapter.notifyDataSetChanged();}
        if(loading||!more)return;
        final int id=++requestId;
        loading=true;
        if(reset){empty.setVisibility(View.GONE);loadingView.setVisibility(View.VISIBLE);}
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
                loadingView.setVisibility(View.GONE);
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
        loadingView.setVisibility(blank&&loading?View.VISIBLE:View.GONE);
        empty.setVisibility(blank&&!loading?View.VISIBLE:View.GONE);
        if(blank&&!loading)empty.setText("没有符合条件的消息");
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
        Intent intent=new Intent(this,InboxDetailActivity.class);
        intent.putExtra(InboxDetailActivity.EXTRA_EVENT,event.toString());
        startActivityForResult(intent,REQ_DETAIL);
    }

    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=REQ_DETAIL||result!=RESULT_OK||data==null)return;
        String deleted=data.getStringExtra(InboxDetailActivity.EXTRA_DELETED_ID);
        if(deleted==null||deleted.isEmpty())return;
        JSONObject target=null;
        for(JSONObject e:items)if(deleted.equals(Json.str(e,"id"))){target=e;break;}
        if(target!=null){
            items.remove(target);total=Math.max(0,total-1);more=items.size()<total;
            applyState();
        }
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
        c.task(a->a.call("DELETE","/console/inbox/events/"+ApiClient.enc(id),null),r->{
            items.remove(event);total=Math.max(0,total-1);more=items.size()<total;
            if(!event.optBoolean("read",false))unread=Math.max(0,unread-1);
            applyState();
        },e->android.widget.Toast.makeText(this,"删除失败 · "+StatusText.friendly(e),android.widget.Toast.LENGTH_SHORT).show());
    }

    static String sourceLabel(String type){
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

    static String when(double seconds){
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
