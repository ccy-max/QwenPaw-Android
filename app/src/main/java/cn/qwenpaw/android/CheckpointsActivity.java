package cn.qwenpaw.android;

import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import org.json.JSONArray;
import org.json.JSONObject;
import java.time.Instant;

/**
 * Workspace checkpoints: what the working tree looked like, and what a rewind would touch.
 *
 * <p>The graph can hold hundreds of nodes, so only the most recent ones are rendered; the server's
 * own summary shows the full count. Applying a restore rewrites workspace files, so the phone side
 * stops at the dry-run preview and hands the actual rewind to the embedded console.
 */
public final class CheckpointsActivity extends ManagementActivity {
    private static final int SHOWN=60;
    private JSONObject graph=new JSONObject();
    private JSONObject status=new JSONObject();

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if(account==null) return;
        screen("检查点",true,()->load());
        show();load();
    }

    @Override protected void onAgentChanged(){graph=new JSONObject();status=new JSONObject();show();load();}

    private void load(){
        task("正在读取检查点…",api->Json.obj(
                "status",object(api.call("GET","/workspace/checkpoints/status",null)),
                "graph",object(api.call("GET","/workspace/checkpoints/graph?limit=400",null))),
            data->{status=Json.object(data.opt("status"));graph=Json.object(data.opt("graph"));show();});
    }

    private void show(){
        body.removeAllViews();
        LinearLayout intro=card(body);
        intro.addView(ui.heading("工作区历史",20));ui.gap(intro,8);
        text(intro,"每次对话推进都会留下一个检查点。回滚会把工作区恢复到某个时间点，"
            +"手机上可以先预览会改动什么，真正执行请用完整控制台。");

        LinearLayout facts=ui.row();
        facts.addView(fact("自动检查点",status.optBoolean("auto_enabled",false)?"已开启":"已关闭"),
            new LinearLayout.LayoutParams(0,-2,1));
        facts.addView(fact("节点总数",String.valueOf(Json.object(graph.opt("summary")).optInt("total",0))),
            new LinearLayout.LayoutParams(0,-2,1));
        intro.addView(facts);

        if(!status.optBoolean("has_checkpoints",false)){
            emptyState();
            return;
        }
        JSONArray nodes=Json.array(graph.opt("nodes"));
        if(nodes.length()==0){emptyState();return;}

        JSONObject summary=Json.object(graph.opt("summary"));
        String head="自动 "+summary.optInt("auto",0)+" · 快照 "+summary.optInt("snapshots",0)
            +" · 回滚前 "+summary.optInt("safety",0);
        TextView stats=ui.text(head,12,Ui.MUTED);ui.padding(stats,4,8);body.addView(stats);

        int shown=Math.min(nodes.length(),SHOWN);
        if(nodes.length()>shown){
            TextView more=ui.text("只列出最近 "+shown+" 条，共 "+nodes.length()+" 条",11,Ui.MUTED);
            ui.padding(more,4,0);body.addView(more);ui.gap(body,6);
        }
        for(int i=0;i<shown;i++) render(Json.object(nodes.opt(i)));

        body.addView(ui.button("在控制台中回滚","right",false,v->openWeb("/checkpoints")),
            new LinearLayout.LayoutParams(-1,-2));
    }

    private void emptyState(){
        LinearLayout empty=ui.column();empty.setGravity(android.view.Gravity.CENTER);ui.padding(empty,16,24);
        TextView title=ui.heading("还没有检查点",18);title.setGravity(android.view.Gravity.CENTER);empty.addView(title);ui.gap(empty,8);
        TextView hint=ui.text("开启自动检查点后，每次对话推进都会记录一份工作区状态。",12,Ui.MUTED);
        hint.setGravity(android.view.Gravity.CENTER);empty.addView(hint);
        body.addView(empty);
        body.addView(ui.button("在控制台中设置","right",false,v->openWeb("/checkpoints")),
            new LinearLayout.LayoutParams(-1,-2));
    }

    private LinearLayout fact(String label,String value){
        LinearLayout box=ui.column();ui.padding(box,0,4);
        TextView v=ui.heading(value,17);box.addView(v);
        TextView l=ui.text(label,11,Ui.MUTED);box.addView(l);
        return box;
    }

    private void render(JSONObject node){
        LinearLayout c=card(body);
        LinearLayout head=ui.row();
        TextView title=ui.text(nodeTitle(node),14,Ui.INK);
        title.setMaxLines(2);title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        head.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        String kind=kindLabel(Json.str(node,"kind"));
        head.addView(badge(kind,"快照".equals(kind)?Ui.ACCENT:Ui.MUTED,"快照".equals(kind)?Ui.TINT:Ui.SOFT));
        c.addView(head);ui.gap(c,6);

        // Each session has its own head, so an "is_head" marker would show on several visible rows
        // at once and read as a contradiction. The list is already newest-first.
        StringBuilder meta=new StringBuilder(at(node.optLong("timestamp_ms",0)));
        String session=Json.str(node,"session_title");
        if(!session.isEmpty()&&!session.equals(title.getText().toString())) meta.append(" · ").append(session);
        TextView line=ui.text(meta.toString(),11,Ui.MUTED);
        line.setLineSpacing(ui.dp(3),1);c.addView(line);ui.gap(c,8);

        LinearLayout actions=ui.row();
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-2,-2);
        actions.addView(ui.button("预览回滚",null,false,v->preview(node)),p);
        c.addView(actions);
    }

    private TextView badge(String label,int color,int background){
        TextView v=ui.text(label,11,color);
        v.setTypeface(android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL));
        ui.padding(v,8,3);v.setBackground(ui.shape(background,9,0));return v;
    }

    static String kindLabel(String kind){
        return switch(kind==null?"":kind){
            case "auto"->"自动";case "snap"->"快照";case "pre-restore"->"回滚前";default->"其他";
        };
    }

    /**
     * Auto checkpoints carry a generated {@code subject} like "auto console-default-1796…-ca12…",
     * which is meaningless as a title. Anything that looks generated is skipped in favour of the
     * user's own words or the session title.
     */
    static String nodeTitle(JSONObject node){
        String subject=Json.str(node,"subject");
        if(!subject.isBlank()&&!generated(subject)) return subject;
        String query=Json.str(node,"query");
        if(!query.isBlank()) return query;
        String session=Json.str(node,"session_title");
        if(!session.isBlank()) return session;
        String name=Json.str(node,"name");
        if(!name.isBlank()&&!generated(name)) return name;
        String commit=Json.str(node,"commit");
        return commit.length()>7?commit.substring(0,7):"未命名检查点";
    }

    private static boolean generated(String text){
        return text.startsWith("auto ")||text.contains("console-")||text.matches("\\d{10,}");
    }

    /** Epoch millis through the same formatter the rest of the app uses. */
    static String at(long millis){
        if(millis<=0) return "—";
        return ChatHistory.moment(Instant.ofEpochMilli(millis).toString());
    }

    private void preview(JSONObject node){
        String commit=Json.str(node,"commit");
        String session=Json.str(node,"session_id");
        if(commit.isEmpty()||session.isEmpty()){notice("无法预览","这条记录缺少 commit 或会话标识。");return;}
        JSONObject body=Json.obj("commit",commit,"session_id",session,
            "channel",Json.str(node,"channel","console"),"user_id",Json.str(node,"user_id"),
            "include_memory",false,"include_files",false);
        task("正在预览回滚…",api->object(api.call("POST","/workspace/checkpoints/restore/preview",body)),
            data->showPreview(node,data));
    }

    /** Renders whatever shape the server returns instead of assuming a schema we never read. */
    private void showPreview(JSONObject node,JSONObject data){
        LinearLayout box=ui.column();box.setPadding(ui.dp(20),ui.dp(8),ui.dp(20),ui.dp(8));
        box.addView(ui.heading(nodeTitle(node),15));ui.gap(box,4);
        TextView when=ui.text(at(node.optLong("timestamp_ms",0))+" · 仅预览，不会改动任何文件",11,Ui.MUTED);
        box.addView(when);ui.gap(box,10);
        if(data.length()==0){box.addView(ui.text("服务端没有返回可预览的差异。",12,Ui.MUTED));}
        java.util.Iterator<String> keys=data.keys();
        while(keys.hasNext()){
            String key=keys.next();Object value=data.opt(key);
            String text=value instanceof JSONArray?((JSONArray)value).length()+" 项"
                :value instanceof JSONObject?((JSONObject)value).length()+" 个字段"
                :String.valueOf(value);
            LinearLayout line=ui.row();ui.padding(line,0,3);
            line.addView(ui.text(key,11,Ui.MUTED),new LinearLayout.LayoutParams(0,-2,1));
            TextView v=ui.text(text,11,Ui.INK);v.setGravity(android.view.Gravity.END);line.addView(v);
            box.addView(line);
        }
        android.widget.ScrollView sc=new android.widget.ScrollView(this);sc.addView(box);
        new MaterialAlertDialogBuilder(this)
            .setTitle("回滚预览")
            .setView(sc)
            .setNegativeButton("关闭",null)
            .setPositiveButton("在控制台中回滚",(d,w)->openWeb("/checkpoints"))
            .show();
    }

    private void openWeb(String path){
        startActivity(new android.content.Intent(this,PluginWebActivity.class).putExtra("path",path));
    }
}
