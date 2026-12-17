package cn.qwenpaw.android;

import android.graphics.Typeface;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Version control for the agent workspace.
 *
 * <p>Read, stage, unstage, commit, switch branches and discard changes. Discard and branch
 * checkout both confirm first because they can throw work away or move the workspace under a run.
 */
public final class GitActivity extends ManagementActivity {
    private JSONObject status=new JSONObject();
    private JSONArray log=new JSONArray();

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if(account==null) return;
        screen("Git",true,()->load());
        show();load();
    }

    @Override protected void onAgentChanged(){status=new JSONObject();log=new JSONArray();show();load();}

    private void load(){
        task("正在读取仓库状态…",api->Json.obj(
                "status",object(api.call("GET","/workspace/git/status",null)),
                "log",array(api.call("GET","/workspace/git/log?limit=12",null))),
            data->{status=Json.object(data.opt("status"));log=Json.array(data.opt("log"));show();});
    }

    private void show(){
        body.removeAllViews();
        String branch=Json.str(status,"branch");
        JSONArray changes=Json.array(status.opt("changes"));

        LinearLayout head=card(body);
        TextView title=ui.heading(branch.isEmpty()?"未初始化仓库":branch,20);
        title.setTextIsSelectable(true);head.addView(title);ui.gap(head,6);
        int ahead=status.optInt("ahead",0),behind=status.optInt("behind",0);
        StringBuilder line=new StringBuilder(changes.length()+" 个变更");
        if(ahead>0) line.append(" · 领先 ").append(ahead);
        if(behind>0) line.append(" · 落后 ").append(behind);
        TextView meta=ui.text(line.toString(),12,Ui.MUTED);head.addView(meta);
        ui.gap(head,8);
        head.addView(ui.outlineButton("切换或新建分支","right",v->branches()),
            new LinearLayout.LayoutParams(-1,-2));

        int stagedCount=countStaged(changes);
        if(stagedCount>0){
            ui.gap(head,10);
            head.addView(ui.button("提交已暂存 · "+stagedCount,"check",true,v->askCommit()),
                new LinearLayout.LayoutParams(-1,-2));
        }

        if(changes.length()==0){
            LinearLayout empty=ui.column();empty.setGravity(android.view.Gravity.CENTER);ui.padding(empty,16,26);
            TextView t=ui.heading("工作区是干净的",18);t.setGravity(android.view.Gravity.CENTER);empty.addView(t);ui.gap(empty,8);
            TextView h=ui.text("没有未提交的改动。",12,Ui.MUTED);
            h.setGravity(android.view.Gravity.CENTER);empty.addView(h);
            body.addView(empty);
        } else {
            section("已暂存",changes,true);
            section("未暂存",changes,false);
        }
        history();
    }

    static int countStaged(JSONArray changes){
        int count=0;
        for(int i=0;i<changes.length();i++) if(Json.object(changes.opt(i)).optBoolean("staged",false)) count++;
        return count;
    }

    private void section(String label,JSONArray changes,boolean staged){
        int count=0;
        for(int i=0;i<changes.length();i++) if(Json.object(changes.opt(i)).optBoolean("staged",false)==staged) count++;
        if(count==0) return;
        TextView head=ui.heading(label+" · "+count,13);
        head.setTextColor(Ui.MUTED);ui.padding(head,4,10);body.addView(head);
        LinearLayout stack=ui.column();ui.padding(stack,0,2);body.addView(stack);
        for(int i=0;i<changes.length();i++){
            JSONObject change=Json.object(changes.opt(i));
            if(change.optBoolean("staged",false)!=staged) continue;
            row(stack,change,staged);
        }
    }

    private void row(LinearLayout parent,JSONObject change,boolean staged){
        String path=Json.str(change,"path");
        LinearLayout box=ui.column();ui.padding(box,12,10);
        box.setBackground(ui.shape(Ui.WHITE,12,Ui.LINE));ui.gap(box,8);

        LinearLayout top=ui.row();
        TextView name=ui.text(path,12,Ui.INK);name.setTypeface(Typeface.MONOSPACE);
        name.setMaxLines(2);name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        top.addView(name,new LinearLayout.LayoutParams(0,-2,1));
        top.addView(statusBadge(Json.str(change,"status")));
        box.addView(top);

        LinearLayout actions=ui.row();
        actions.addView(ui.button("看差异",null,false,v->diff(change)),
            new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);p.leftMargin=ui.dp(8);
        actions.addView(ui.button(staged?"取消暂存":"暂存",null,false,v->stage(path,!staged)),p);
        if(!staged){
            LinearLayout.LayoutParams q=new LinearLayout.LayoutParams(0,-2,1);q.leftMargin=ui.dp(8);
            com.google.android.material.button.MaterialButton discard=ui.button("丢弃",null,false,
                v->confirm("丢弃这个文件的改动？","「"+path+"」的未暂存改动会被永久删除。",()->discard(path)));
            ui.tone(discard,Ui.DANGER_BG,Ui.DANGER);
            discard.setStrokeWidth(ui.dp(1));
            discard.setStrokeColor(android.content.res.ColorStateList.valueOf(Ui.DANGER_LINE));
            actions.addView(discard,q);
        }
        box.addView(actions);
        parent.addView(box);
    }

    /** M/A/D/? mapped to a short label; anything unexpected is shown verbatim. */
    static String statusLabel(String status){
        return switch(status==null?"":status){
            case "M"->"修改";case "A"->"新增";case "D"->"删除";
            case "R"->"重命名";case "?"->"未跟踪";case ""->"—";default->status;
        };
    }

    private TextView statusBadge(String status){
        boolean danger="D".equals(status);
        TextView v=ui.text(statusLabel(status),11,danger?Ui.DANGER:Ui.MUTED);
        v.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        ui.padding(v,7,3);
        v.setBackground(ui.shape(danger?Ui.DANGER_BG:Ui.SOFT,8,0));
        return v;
    }

    private void diff(JSONObject change){
        String path=Json.str(change,"path");
        boolean untracked="?".equals(Json.str(change,"status"));
        boolean staged=change.optBoolean("staged",false);
        String url="/workspace/git/diff?path="+ApiClient.enc(path)+"&staged="+staged+"&untracked="+untracked;
        task("正在读取差异…",api->object(api.call("GET",url,null)),data->showDiff(path,Json.str(data,"diff")));
    }

    private void showDiff(String path,String diff){
        if(diff.isBlank()){notice("没有差异","这个文件的内容和已提交版本一致。");return;}
        TextView code=new TextView(this);
        code.setTextSize(10);code.setTypeface(Typeface.MONOSPACE);
        code.setTextIsSelectable(true);code.setLineSpacing(ui.dp(2),1);
        ui.padding(code,14,12);
        code.setBackgroundColor(Ui.WHITE);
        code.setText(colour(diff));
        android.widget.ScrollView sc=new android.widget.ScrollView(this);
        sc.setBackgroundColor(Ui.WHITE);sc.addView(code);
        new MaterialAlertDialogBuilder(this)
            .setTitle(path)
            .setView(sc)
            .setNegativeButton("关闭",null)
            .show();
    }

    /**
     * Colour for one diff line. Kept separate from {@link #colour} because the classification is the
     * part that can be wrong, and it can be tested without an Android runtime.
     */
    static int lineColor(String line){
        if(line.startsWith("+++")||line.startsWith("---")) return Ui.MUTED;
        if(line.startsWith("+")) return Ui.SUCCESS;
        if(line.startsWith("-")) return Ui.DANGER;
        if(line.startsWith("@@")) return Ui.ACCENT;
        return Ui.MUTED;
    }

    /** Added lines green, removed red, hunk headers blue; everything else stays muted. */
    static CharSequence colour(String diff){
        SpannableStringBuilder out=new SpannableStringBuilder();
        int start=0;
        while(start<diff.length()){
            int end=diff.indexOf('\n',start);
            if(end<0) end=diff.length();
            String line=diff.substring(start,end);
            out.append(line).append('\n');
            out.setSpan(new ForegroundColorSpan(lineColor(line)),start,out.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            start=end+1;
        }
        return out;
    }

    private void stage(String path,boolean staged){
        String endpoint=staged?"/workspace/git/stage":"/workspace/git/unstage";
        task(staged?"正在暂存…":"正在取消暂存…",
            api->api.call("POST",endpoint,Json.obj("files",Json.arr(path))),
            r->{load();});
    }

    private void askCommit(){
        int staged=countStaged(Json.array(status.opt("changes")));
        LinearLayout form=ui.column();ui.padding(form,20,8);
        form.addView(ui.text("将提交 "+staged+" 个已暂存文件",12,Ui.MUTED));ui.gap(form,8);
        EditText message=new EditText(this);
        message.setHint("提交说明");message.setContentDescription("提交说明");
        message.setTextSize(14);ui.padding(message,12,10);
        message.setBackground(ui.shape(Ui.BG,10,Ui.LINE));
        form.addView(message);
        new MaterialAlertDialogBuilder(this)
            .setTitle("提交更改")
            .setView(form)
            .setNegativeButton("取消",null)
            .setPositiveButton("提交",(d,w)->commit(message.getText().toString().trim()))
            .show();
    }

    private void commit(String message){
        if(message.isEmpty()){notice("需要提交说明","写一句这次改动做了什么，方便以后回看。");return;}
        task("正在提交…",api->api.call("POST","/workspace/git/commit",Json.obj("message",message)),
            r->{toast("已提交");load();});
    }

    private void branches(){
        task("正在读取分支…",api->array(api.call("GET","/workspace/git/branches",null)),data->{
            java.util.List<String> names=new java.util.ArrayList<>();
            java.util.List<String> labels=new java.util.ArrayList<>();
            for(int i=0;i<data.length();i++){
                JSONObject b=Json.object(data.opt(i));String name=Json.str(b,"name");
                if(name.isEmpty())continue;
                names.add(name);
                labels.add(name+(b.optBoolean("current")?" · 当前":"")+(b.optBoolean("remote")?" · 远程":""));
            }
            if(names.isEmpty()){notice("没有分支","仓库里还没有可切换的分支。");return;}
            new MaterialAlertDialogBuilder(this)
                .setTitle("切换分支")
                .setItems(labels.toArray(new String[0]),(d,which)->checkout(names.get(which)))
                .setNeutralButton("新建分支",(d,w)->newBranch())
                .setNegativeButton("取消",null)
                .show();
        });
    }

    private void newBranch(){
        EditText name=new EditText(this);name.setSingleLine(true);name.setHint("新分支名称");
        name.setContentDescription("新分支名称");ui.padding(name,16,10);
        LinearLayout form=ui.column();ui.padding(form,20,8);form.addView(name);
        new MaterialAlertDialogBuilder(this)
            .setTitle("新建分支")
            .setView(form)
            .setNegativeButton("取消",null)
            .setPositiveButton("创建并切换",(d,w)->{
                String branch=name.getText().toString().trim();
                if(branch.isEmpty()){toast("分支名称不能为空");return;}
                checkoutCreate(branch);
            }).show();
    }

    private void checkout(String branch){
        confirm("切换到 "+branch+"？","工作区会切换到该分支；未提交的改动可能阻止切换。",
            ()->task("正在切换分支…",api->api.call("POST","/workspace/git/checkout",Json.obj("branch",branch,"create",false)),
                r->{toast("已切换到 "+branch);load();}));
    }

    private void checkoutCreate(String branch){
        task("正在创建分支…",api->api.call("POST","/workspace/git/checkout",Json.obj("branch",branch,"create",true)),
            r->{toast("已创建并切换到 "+branch);load();});
    }

    private void discard(String path){
        task("正在丢弃…",api->api.call("POST","/workspace/git/discard",Json.obj("paths",Json.arr(path))),
            r->{toast("已丢弃改动");load();});
    }

    private void history(){
        if(log.length()==0) return;
        TextView head=ui.heading("最近提交",13);head.setTextColor(Ui.MUTED);
        ui.padding(head,4,12);body.addView(head);
        for(int i=0;i<log.length();i++){
            JSONObject commit=Json.object(log.opt(i));
            LinearLayout box=ui.column();ui.padding(box,12,9);
            box.setBackground(ui.shape(Ui.WHITE,10,Ui.LINE));ui.gap(box,3);
            TextView msg=ui.text(Json.str(commit,"message"),12,Ui.INK);
            msg.setMaxLines(2);msg.setEllipsize(android.text.TextUtils.TruncateAt.END);
            box.addView(msg);
            TextView meta=ui.text(Json.str(commit,"hash")+" · "+Json.str(commit,"date")
                +" · "+Json.str(commit,"author"),11,Ui.MUTED);
            box.addView(meta);
            body.addView(box);ui.gap(body,6);
        }
    }
}
