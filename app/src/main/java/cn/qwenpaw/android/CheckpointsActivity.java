package cn.qwenpaw.android;

import android.os.Bundle;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import org.json.JSONArray;
import org.json.JSONObject;
import java.time.Instant;

/**
 * Workspace checkpoints: what the working tree looked like, and what a rewind would touch.
 *
 * <p>The graph can hold hundreds of nodes, so only the most recent ones are rendered; the server's
 * own summary shows the full count. Rewinds run through the dry-run preview first, then apply with
 * the same scope that was previewed.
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
        text(intro,"每次对话推进都会留下一个检查点。回滚会先预览改动，确认后再执行。");

        LinearLayout facts=ui.row();
        facts.addView(fact("自动检查点",status.optBoolean("auto_enabled",false)?"已开启":"已关闭"),
            new LinearLayout.LayoutParams(0,-2,1));
        facts.addView(fact("节点总数",String.valueOf(Json.object(graph.opt("summary")).optInt("total",0))),
            new LinearLayout.LayoutParams(0,-2,1));
        intro.addView(facts);
        CheckBox auto=new CheckBox(this);auto.setText("自动记录检查点");auto.setTextColor(Ui.INK);
        auto.setChecked(status.optBoolean("auto_enabled",false));
        auto.setOnCheckedChangeListener((b,checked)->setAuto(checked));
        intro.addView(auto);
        intro.addView(ui.outlineButton("清理与保留设置","tool",v->settings()),
            new LinearLayout.LayoutParams(-1,-2));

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
    }

    private void emptyState(){
        LinearLayout empty=ui.column();empty.setGravity(android.view.Gravity.CENTER);ui.padding(empty,16,24);
        TextView title=ui.heading("还没有检查点",18);title.setGravity(android.view.Gravity.CENTER);empty.addView(title);ui.gap(empty,8);
        TextView hint=ui.text("开启自动检查点后，每次对话推进都会记录一份工作区状态。",12,Ui.MUTED);
        hint.setGravity(android.view.Gravity.CENTER);empty.addView(hint);
        body.addView(empty);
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
            "include_memory",true,"include_files",true);
        task("正在预览回滚…",api->object(api.call("POST","/workspace/checkpoints/restore/preview",body)),
            data->showPreview(node,body,data));
    }

    /** Renders whatever shape the server returns instead of assuming a schema we never read. */
    private void showPreview(JSONObject node,JSONObject request,JSONObject data){
        LinearLayout box=ui.column();box.setPadding(ui.dp(20),ui.dp(8),ui.dp(20),ui.dp(8));
        box.addView(ui.heading(nodeTitle(node),15));ui.gap(box,4);
        TextView when=ui.text(at(node.optLong("timestamp_ms",0))+" · 仅预览，确认前不会改动任何文件",11,Ui.MUTED);
        box.addView(when);ui.gap(box,10);
        CheckBox memory=new CheckBox(this);memory.setText("恢复 MEMORY.md 与 memory/");memory.setTextColor(Ui.INK);
        memory.setChecked(true);box.addView(memory);
        CheckBox files=new CheckBox(this);files.setText("恢复工作区文件（"+Json.array(data.opt("file_paths")).length()+" 个）");files.setTextColor(Ui.INK);
        files.setChecked(Json.array(data.opt("file_paths")).length()>0);box.addView(files);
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
            .setPositiveButton("回滚",(d,w)->confirm("确认回滚？",
                "工作区与会话会恢复到这条检查点。服务器会先自动生成一份回滚前快照。",
                ()->apply(node,request,memory.isChecked(),files.isChecked(),
                    Json.array(data.opt("file_paths")))))
            .show();
    }

    private void apply(JSONObject node,JSONObject preview,boolean includeMemory,boolean includeFiles,JSONArray filePaths){
        JSONObject body=Json.obj("commit",Json.str(preview,"commit"),
            "session_id",Json.str(preview,"session_id"),"channel",Json.str(preview,"channel","console"),
            "user_id",Json.str(preview,"user_id"),"include_memory",includeMemory,"include_files",includeFiles);
        if(includeFiles){
            JSONArray files=new JSONArray();for(int i=0;i<filePaths.length();i++)files.put(filePaths.optString(i));
            if(files.length()==0){toast("预览里没有可恢复的文件");return;}
            Json.put(body,"files",files);
        }
        task("正在回滚…",api->object(api.call("POST","/workspace/checkpoints/restore",body)),data->{
            int n=Json.array(data.opt("restored_paths")).length();
            toast("已回滚"+(n>0?"，恢复了 "+n+" 项":""));
            load();
        });
    }

    private void setAuto(boolean enabled){
        task(enabled?"正在开启…":"正在关闭…",
            api->object(api.call("PATCH","/workspace/checkpoints/auto",Json.obj("enabled",enabled))),
            data->{status=Json.obj("auto_enabled",data.optBoolean("auto_enabled",enabled),
                "has_checkpoints",status.optBoolean("has_checkpoints",false),
                "workspace_dir",Json.str(status,"workspace_dir"));show();});
    }

    private void settings(){
        task("正在读取设置…",api->object(api.call("GET","/workspace/checkpoints/gc/settings",null)),
            data->showSettings(data));
    }

    private void showSettings(JSONObject data){
        LinearLayout form=ui.column();ui.padding(form,20,8);
        EditText keepCount=numberField(form,"保留最近多少个检查点（0 表示不按数量清理）",String.valueOf(data.optInt("gc_keep_count",0)));
        EditText keepDays=numberField(form,"保留多少天（0 表示不按天数清理）",String.valueOf(data.optInt("gc_keep_days",0)));
        EditText preDays=numberField(form,"回滚前快照保留天数",String.valueOf(data.optInt("pre_restore_retention_days",0)));
        ScrollView sc=new ScrollView(this);sc.addView(form);
        new MaterialAlertDialogBuilder(this)
            .setTitle("清理与保留设置")
            .setView(sc)
            .setNegativeButton("取消",null)
            .setPositiveButton("保存",(d,w)->saveSettings(keepCount.getText().toString(),keepDays.getText().toString(),preDays.getText().toString()))
            .show();
    }

    private EditText numberField(LinearLayout form,String label,String value){
        form.addView(ui.text(label,12,Ui.MUTED));ui.gap(form,4);
        EditText e=new EditText(this);e.setSingleLine(true);e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        e.setText(value);e.setContentDescription(label);form.addView(e);ui.gap(form,12);return e;
    }

    private void saveSettings(String keepCount,String keepDays,String preDays){
        JSONObject body=Json.obj("gc_keep_count",parse(keepCount),"gc_keep_days",parse(keepDays),
            "pre_restore_retention_days",parse(preDays));
        task("正在保存…",api->object(api.call("PATCH","/workspace/checkpoints/gc/settings",body)),
            data->{toast("设置已保存");});
    }

    private static int parse(String text){try{return Math.max(0,Integer.parseInt(text.trim()));}catch(Exception e){return 0;}}
}
