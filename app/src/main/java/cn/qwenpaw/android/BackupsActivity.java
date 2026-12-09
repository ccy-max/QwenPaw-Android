package cn.qwenpaw.android;

import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;

/**
 * Backups: list what exists, create one, inspect it, delete it.
 *
 * <p>Restore replaces files on disk and stops running agents, and export/import are file transfers;
 * both stay in the embedded console where the server's own confirmations and progress UI apply.
 * What is native here is the part you actually do from a phone: see what you have, take one, drop a
 * stale one.
 */
public final class BackupsActivity extends ManagementActivity {
    private JSONArray backups=new JSONArray();
    private LinearLayout list;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if(account==null) return;
        screen("备份",false,()->load());
        showList();load();
    }

    @Override protected void onAgentChanged(){showList();load();}

    private void load(){
        task("正在读取备份…",api->array(api.call("GET","/backups",null)),data->{backups=data;showList();});
    }

    private void showList(){
        body.removeAllViews();
        list=null;
        LinearLayout intro=card(body);
        intro.addView(ui.heading("备份与恢复",20));ui.gap(intro,8);
        text(intro,"备份会把智能体的工作区、全局配置和技能池打包保存。手机上可以查看、创建和删除；"
            +"恢复到某个时间点会覆盖现有文件，请在完整控制台里操作。");
        LinearLayout row=ui.row();
        row.addView(ui.button("新建备份","plus",true,v->create()),new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);p.leftMargin=ui.dp(8);
        row.addView(ui.button("恢复 / 导入导出","right",false,v->openWeb("/backups")),p);
        intro.addView(row);

        if(backups.length()==0){
            LinearLayout empty=ui.column();empty.setGravity(android.view.Gravity.CENTER);ui.padding(empty,16,28);
            TextView title=ui.heading("还没有备份",18);title.setGravity(android.view.Gravity.CENTER);empty.addView(title);ui.gap(empty,8);
            TextView hint=ui.text("建议在升级或大改动前先备一份。备份会保存在服务器的备份目录里。",12,Ui.MUTED);
            hint.setGravity(android.view.Gravity.CENTER);empty.addView(hint);
            body.addView(empty);
            return;
        }

        TextView count=ui.heading("共 "+backups.length()+" 个备份",13);
        count.setTextColor(Ui.MUTED);ui.padding(count,4,10);body.addView(count);

        list=ui.column();body.addView(list);
        for(int i=0;i<backups.length();i++) render(Json.object(backups.opt(i)));
    }

    private void render(JSONObject meta){
        String id=Json.str(meta,"id");
        LinearLayout c=card(list);

        TextView title=ui.heading(Json.str(meta,"name","未命名备份"),17);
        title.setMaxLines(2);title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        c.addView(title);ui.gap(c,6);

        String desc=Json.str(meta,"description");
        if(!desc.isBlank()){summary(c,desc);}

        TextView when=ui.text(ChatHistory.moment(Json.str(meta,"created_at"))
            +" · "+meta.optInt("agent_count",0)+" 个智能体",12,Ui.MUTED);
        c.addView(when);ui.gap(c,4);

        TextView facts=ui.text(facts(meta),11,Ui.MUTED);facts.setLineSpacing(ui.dp(3),1);c.addView(facts);ui.gap(c,10);

        LinearLayout actions=ui.row();
        actions.addView(ui.button("详情",null,false,v->detail(id)),new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);p.leftMargin=ui.dp(8);
        com.google.android.material.button.MaterialButton remove=ui.button("删除",null,false,
            v->confirmDelete(id,Json.str(meta,"name","这个备份")));
        ui.tone(remove,Ui.DANGER_BG,Ui.DANGER);
        remove.setStrokeWidth(ui.dp(1));
        remove.setStrokeColor(android.content.res.ColorStateList.valueOf(Ui.DANGER_LINE));
        actions.addView(remove,p);
        c.addView(actions);
    }

    /** What the archive contains, in the server's own scope terms. */
    private String facts(JSONObject meta){
        JSONObject scope=Json.object(meta.opt("scope"));
        StringBuilder b=new StringBuilder();
        b.append("版本 ").append(Json.str(meta,"qwenpaw_version","未知"));
        b.append(" · 格式 v").append(Json.str(meta,"version","1"));
        if(scope.optBoolean("include_global_config",true)) b.append(" · 含全局配置");
        if(scope.optBoolean("include_skill_pool",true)) b.append(" · 含技能池");
        if(scope.optBoolean("include_secrets",false)) b.append(" · 含密钥");
        if(meta.optBoolean("accepted_via_trust",false)) b.append(" · 外部导入");
        return b.toString();
    }

    private void detail(String id){
        task("正在读取备份详情…",api->object(api.call("GET","/backups/"+ApiClient.enc(id),null)),
            data->showDetail(id,data));
    }

    private void showDetail(String id,JSONObject detail){
        LinearLayout box=ui.column();box.setPadding(ui.dp(20),ui.dp(8),ui.dp(20),ui.dp(8));
        box.addView(ui.heading(Json.str(detail,"name","备份"),17));ui.gap(box,6);
        TextView desc=ui.text(Json.str(detail,"description",""),13,Ui.MUTED);
        if(!Json.str(detail,"description").isBlank()){box.addView(desc);ui.gap(box,8);}
        line(box,"备份 ID",Json.str(detail,"id"));
        line(box,"创建时间",ChatHistory.moment(Json.str(detail,"created_at")));
        line(box,"智能体数量",String.valueOf(detail.optInt("agent_count",0)));
        line(box,"QwenPaw 版本",Json.str(detail,"qwenpaw_version","未知"));

        JSONObject stats=Json.object(detail.opt("workspace_stats"));
        if(stats.length()>0){
            ui.gap(box,8);
            TextView head=ui.heading("工作区占用",13);head.setTextColor(Ui.MUTED);box.addView(head);ui.gap(box,6);
            java.util.Iterator<String> keys=stats.keys();
            while(keys.hasNext()){
                String key=keys.next();JSONObject s=Json.object(stats.opt(key));
                TextView t=ui.text(key+" · "+s.optInt("files",0)+" 个文件 · "+bytes(s.optLong("size",0)),12,Ui.MUTED);
                box.addView(t);
            }
        }
        android.widget.ScrollView sc=new android.widget.ScrollView(this);sc.addView(box);
        new MaterialAlertDialogBuilder(this)
            .setTitle("备份详情")
            .setView(sc)
            .setNegativeButton("关闭",null)
            .setPositiveButton("在控制台中恢复",(d,w)->openWeb("/backups"))
            .show();
    }

    private void line(LinearLayout parent,String label,String value){
        LinearLayout row=ui.row();ui.padding(row,0,4);
        row.addView(ui.text(label,12,Ui.MUTED),new LinearLayout.LayoutParams(0,-2,1));
        row.addView(ui.text(value,12,Ui.INK));
        parent.addView(row);
    }

    static String bytes(long size){
        if(size<1024) return size+" B";
        if(size<1024*1024) return String.format(java.util.Locale.ROOT,"%.1f KB",size/1024.0);
        if(size<1024L*1024*1024) return String.format(java.util.Locale.ROOT,"%.1f MB",size/(1024.0*1024));
        return String.format(java.util.Locale.ROOT,"%.2f GB",size/(1024.0*1024*1024));
    }

    private void create(){
        LinearLayout form=ui.column();ui.padding(form,20,8);
        form.addView(ui.text("名称",12,Ui.MUTED));ui.gap(form,6);
        EditText name=new EditText(this);name.setSingleLine(true);
        name.setText("手动备份 "+java.time.LocalDate.now());name.setContentDescription("备份名称");
        ui.padding(name,12,10);name.setBackground(ui.shape(Ui.BG,10,Ui.LINE));form.addView(name);
        ui.gap(form,12);
        form.addView(ui.text("说明（可选）",12,Ui.MUTED));ui.gap(form,6);
        EditText note=new EditText(this);note.setSingleLine(true);note.setHint("例如：升级前快照");note.setContentDescription("备份说明");
        ui.padding(note,12,10);note.setBackground(ui.shape(Ui.BG,10,Ui.LINE));form.addView(note);

        AlertDialog dialog=new MaterialAlertDialogBuilder(this)
            .setTitle("新建备份")
            .setView(form)
            .setNegativeButton("取消",null)
            .setPositiveButton("开始备份",(d,w)->startCreate(name.getText().toString().trim(),note.getText().toString().trim()))
            .show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(Ui.ACCENT);
    }

    private void startCreate(String name,String note){
        ArrayList<String> agents=new ArrayList<>();
        for(int i=0;i<chat.agents.length();i++){
            JSONObject a=chat.agents.optJSONObject(i);
            if(a!=null&&!a.optString("id").isBlank())agents.add(a.optString("id"));
        }
        JSONObject scope=Json.obj("include_agents",true,"include_global_config",true,
            "include_secrets",false,"include_skill_pool",true);
        JSONObject body=Json.obj("name",name.isEmpty()?"手动备份":name,"description",note,
            "scope",scope,"agents",Json.arr(agents.toArray()));
        task("正在创建备份…",api->waitForJob(api,body),snapshot->{
            if(snapshot==null){toast("备份仍在后台进行，稍后刷新查看");load();return;}
            String status=Json.str(snapshot,"status");
            if("completed".equals(status)){toast("备份已创建");}
            else notice("备份未完成",Json.str(snapshot,"error","任务被取消或失败"));
            load();
        });
    }

    /**
     * Starts the job then polls its snapshot. Runs on the io thread under one task(), so the screen
     * stays on one "creating" state instead of flickering between callbacks.
     *
     * @return the final snapshot, or null when it is still running after the wait budget.
     */
    private JSONObject waitForJob(ApiClient api,JSONObject body)throws Exception{
        JSONObject started=object(api.call("POST","/backups/jobs",body));
        String jobId=Json.str(started,"job_id");
        if(jobId.isEmpty()) return started;
        long deadline=System.currentTimeMillis()+8*60*1000L;
        while(System.currentTimeMillis()<deadline){
            Thread.sleep(800);
            JSONObject snap=object(api.call("GET","/backups/jobs/"+ApiClient.enc(jobId),null));
            String status=Json.str(snap,"status");
            if("completed".equals(status)||"failed".equals(status)||"cancelled".equals(status)) return snap;
        }
        return null;
    }

    private void confirmDelete(String id,String name){
        confirm("删除备份？","「"+name+"」将从服务器上删除，无法恢复。",()->delete(id));
    }

    private void delete(String id){
        task("正在删除备份…",api->api.call("POST","/backups/delete",Json.obj("ids",Json.arr(id))),
            r->{toast("已删除");load();});
    }

    private void openWeb(String path){
        startActivity(new android.content.Intent(this,PluginWebActivity.class).putExtra("path",path));
    }
}
