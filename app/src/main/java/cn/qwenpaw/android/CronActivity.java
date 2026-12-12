package cn.qwenpaw.android;

import android.content.Intent;
import android.os.Bundle;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.Locale;

/**
 * Cron jobs: what is scheduled, and the controls you actually reach for on a phone.
 *
 * <p>{@code GET /cron/jobs} returns bare specs without runtime state, so next/last run is fetched
 * per job only when the detail sheet is opened. The editor writes the same {@code CronJobSpec}
 * the console posts, so a job created here shows up there unchanged.
 */
public final class CronActivity extends ManagementActivity {
    private JSONArray jobs=new JSONArray();
    private LinearLayout list;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if(account==null) return;
        screen("定时任务",true,()->load());
        showList();load();
    }

    @Override protected void onAgentChanged(){jobs=new JSONArray();showList();load();}

    private String jobPath(String id,String suffix){return "/cron/jobs/"+ApiClient.enc(id)+suffix;}

    private void load(){
        task("正在读取定时任务…",api->array(api.call("GET","/cron/jobs",null)),data->{jobs=data;showList();});
    }

    private void showList(){
        body.removeAllViews();
        list=null;
        LinearLayout intro=card(body);
        intro.addView(ui.heading("按计划自动执行",20));ui.gap(intro,8);
        text(intro,"到点自动运行的任务会列在下面。可以新建、编辑、暂停、立即执行或删除。"
            +"新建的任务投递到当前对话所在的 console 会话。");
        intro.addView(ui.button("新建定时任务","plus",true,v->editor(null)),new LinearLayout.LayoutParams(-1,-2));

        if(jobs.length()==0){
            LinearLayout empty=ui.column();empty.setGravity(android.view.Gravity.CENTER);ui.padding(empty,16,28);
            TextView title=ui.heading("还没有定时任务",18);title.setGravity(android.view.Gravity.CENTER);empty.addView(title);ui.gap(empty,8);
            TextView hint=ui.text("定时任务会让智能体按计划自动执行，例如每天早上整理一次待办。",12,Ui.MUTED);
            hint.setGravity(android.view.Gravity.CENTER);empty.addView(hint);
            body.addView(empty);
            return;
        }

        int enabled=0;
        for(int i=0;i<jobs.length();i++) if(Json.object(jobs.opt(i)).optBoolean("enabled",true)) enabled++;
        TextView count=ui.heading("共 "+jobs.length()+" 个 · 启用 "+enabled,13);
        count.setTextColor(Ui.MUTED);ui.padding(count,4,10);body.addView(count);

        list=ui.column();body.addView(list);
        for(int i=0;i<jobs.length();i++) render(Json.object(jobs.opt(i)));
    }

    private void render(JSONObject job){
        String id=Json.str(job,"id"),name=Json.str(job,"name");
        boolean on=job.optBoolean("enabled",true);
        LinearLayout c=card(list);

        LinearLayout head=ui.row();
        TextView title=ui.heading(name.isEmpty()?"未命名任务":name,17);
        title.setMaxLines(2);title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        head.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        head.addView(badge(on?"启用":"已暂停",on?Ui.SUCCESS:Ui.MUTED,on?Ui.SUCCESS_BG:Ui.SOFT));
        c.addView(head);ui.gap(c,8);

        TextView plan=ui.text(scheduleText(job),13,Ui.INK);plan.setLineSpacing(ui.dp(3),1);c.addView(plan);ui.gap(c,6);
        TextView meta=ui.text(metaText(job),12,Ui.MUTED);c.addView(meta);ui.gap(c,10);

        LinearLayout actions=ui.row();
        actions.addView(ui.button(on?"暂停":"恢复",null,false,v->setEnabled(id,!on)),
            new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);p.leftMargin=ui.dp(8);
        actions.addView(ui.button("立即执行",null,false,v->run(id)),p);
        c.addView(actions);
        ui.gap(c,8);
        LinearLayout secondary=ui.row();
        secondary.addView(ui.outlineButton("编辑","edit",v->editor(job)),
            new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout.LayoutParams q=new LinearLayout.LayoutParams(0,-2,1);q.leftMargin=ui.dp(8);
        secondary.addView(ui.outlineButton("详情","right",v->detail(id)),q);
        c.addView(secondary);
    }

    /**
     * One editor for both create and edit. It only writes the fields the phone surface actually
     * exposes; an existing job is copied first so server-side advanced options survive an edit.
     */
    private void editor(JSONObject existing){
        boolean editing=existing!=null;
        LinearLayout form=ui.column();ui.padding(form,20,8);
        EditText name=new EditText(this);name.setSingleLine(true);name.setHint("例如：每日待办整理");
        name.setText(editing?Json.str(existing,"name"):"");name.setContentDescription("任务名称");
        form.addView(fieldRow("名称",name));
        Spinner taskType=new Spinner(this);
        taskType.setAdapter(ui.menuAdapter(java.util.List.of("智能体执行","固定文本")));
        taskType.setSelection(editing&&"text".equals(Json.str(existing,"task_type"))?1:0);
        taskType.setContentDescription("任务类型");form.addView(fieldRow("任务类型",taskType));
        Spinner scheduleType=new Spinner(this);
        scheduleType.setAdapter(ui.menuAdapter(java.util.List.of("按 Cron 周期","单次执行")));
        JSONObject oldSchedule=Json.object(editing?existing.opt("schedule"):null);
        boolean once="once".equals(Json.str(oldSchedule,"type"));
        scheduleType.setSelection(once?1:0);scheduleType.setContentDescription("计划类型");
        form.addView(fieldRow("计划类型",scheduleType));
        EditText cron=new EditText(this);cron.setSingleLine(true);cron.setHint("0 9 * * *");
        String oldCron=Json.str(oldSchedule,"cron");
        cron.setText(oldCron.isEmpty()&&!editing?"0 9 * * *":oldCron);
        cron.setContentDescription("Cron 表达式");form.addView(fieldRow("Cron 表达式（分 时 日 月 周）",cron));
        EditText runAt=new EditText(this);runAt.setSingleLine(true);runAt.setHint("2026-12-13T09:00:00+08:00");
        runAt.setText(Json.str(oldSchedule,"run_at"));runAt.setContentDescription("执行时间");
        form.addView(fieldRow("单次执行时间（ISO 8601）",runAt));
        EditText timezone=new EditText(this);timezone.setSingleLine(true);
        String tz=Json.str(oldSchedule,"timezone");timezone.setText(tz.isEmpty()?java.util.TimeZone.getDefault().getID():tz);
        timezone.setContentDescription("时区");form.addView(fieldRow("时区",timezone));
        EditText prompt=new EditText(this);prompt.setMinLines(3);prompt.setMaxLines(8);
        prompt.setText(editing?promptOf(existing):"");prompt.setHint("给智能体的指令，或要发送的固定文本");
        prompt.setContentDescription("任务内容");form.addView(fieldRow("任务内容",prompt));
        EditText timeoutField=new EditText(this);timeoutField.setSingleLine(true);timeoutField.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        JSONObject oldRuntime=Json.object(editing?existing.opt("runtime"):null);
        timeoutField.setText(String.valueOf(oldRuntime.optInt("timeout_seconds",120)));
        timeoutField.setContentDescription("超时秒数");form.addView(fieldRow("超时（秒）",timeoutField));
        CheckBox enabled=new CheckBox(this);enabled.setText("启用");enabled.setTextColor(Ui.INK);
        enabled.setChecked(!editing||existing.optBoolean("enabled",true));form.addView(enabled);
        CheckBox finalOnly=new CheckBox(this);finalOnly.setText("只发送最终结果");finalOnly.setTextColor(Ui.INK);
        finalOnly.setChecked("final".equals(Json.str(Json.object(editing?existing.opt("dispatch"):null),"mode")));
        form.addView(finalOnly);
        CheckBox silent=new CheckBox(this);silent.setText("静默执行（不投递回复）");silent.setTextColor(Ui.INK);
        silent.setChecked(editing&&Json.object(existing.opt("dispatch")).optBoolean("silent"));
        form.addView(silent);
        ScrollView sc=new ScrollView(this);sc.addView(form);
        androidx.appcompat.app.AlertDialog dialog=new MaterialAlertDialogBuilder(this)
            .setTitle(editing?"编辑定时任务":"新建定时任务")
            .setView(sc)
            .setNegativeButton("取消",null)
            .setPositiveButton("保存",null)
            .create();
        dialog.setOnShowListener(ignored->dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)
            .setOnClickListener(v->{
                boolean ok=save(existing,name.getText().toString().trim(),
                    taskType.getSelectedItemPosition()==1,scheduleType.getSelectedItemPosition()==1,
                    cron.getText().toString().trim(),runAt.getText().toString().trim(),timezone.getText().toString().trim(),
                    prompt.getText().toString().trim(),timeoutField.getText().toString().trim(),enabled.isChecked(),
                    finalOnly.isChecked(),silent.isChecked());
                if(ok)dialog.dismiss();
            }));
        dialog.show();
    }

    private LinearLayout fieldRow(String label,android.view.View input){
        LinearLayout box=ui.column();ui.gap(box,4);
        TextView l=ui.text(label,12,Ui.MUTED);box.addView(l);box.addView(input);
        ui.gap(box,10);return box;
    }

    private static String promptOf(JSONObject job){
        if("text".equals(Json.str(job,"task_type")))return Json.str(job,"text");
        JSONArray input=Json.array(Json.object(job.opt("request")).opt("input"));
        if(input.length()==0)return "";
        JSONArray content=Json.array(Json.object(input.opt(0)).opt("content"));
        return content.length()==0?"":Json.str(Json.object(content.opt(0)),"text");
    }

    private boolean save(JSONObject existing,String nameText,boolean textTask,boolean once,String cron,String runAt,String timezone,
                      String prompt,String timeoutText,boolean enabled,boolean finalOnly,boolean silent){
        if(prompt.isEmpty()){toast("任务内容不能为空");return false;}
        if(once&&runAt.isEmpty()){toast("单次执行需要填写时间");return false;}
        if(!once&&cron.isEmpty()){toast("按 Cron 周期执行需要填写表达式");return false;}
        int timeout;try{timeout=Math.max(1,Integer.parseInt(timeoutText));}catch(Exception e){timeout=120;}
        JSONObject payload;
        try{payload=existing!=null?new JSONObject(existing.toString()):new JSONObject();}catch(org.json.JSONException e){payload=new JSONObject();}
        // Name is required; fall back to the prompt's first line so a quick job still has a label.
        Json.put(payload,"name",nameText.isEmpty()?firstLine(prompt):nameText);
        Json.put(payload,"enabled",enabled);
        Json.put(payload,"task_type",textTask?"text":"agent");
        JSONObject schedule=Json.obj("type",once?"once":"cron","timezone",timezone.isEmpty()?"UTC":timezone);
        if(once){Json.put(schedule,"run_at",runAt);if(Json.str(Json.object(payload.opt("schedule")),"type").equals("once")){
            JSONObject old=Json.object(payload.opt("schedule"));
            for(String key:new String[]{"repeat_every_days","repeat_end_type","repeat_until","repeat_count"})
                if(old.has(key))Json.put(schedule,key,old.opt(key));
        }}else Json.put(schedule,"cron",cron);
        Json.put(payload,"schedule",schedule);
        JSONObject dispatch=existing!=null?Json.object(payload.opt("dispatch")):Json.obj();
        Json.put(dispatch,"type","channel");
        if(!dispatch.has("channel"))Json.put(dispatch,"channel","console");
        if(!(dispatch.opt("target") instanceof JSONObject))Json.put(dispatch,"target",Json.obj("user_id","default","session_id",""));
        Json.put(dispatch,"mode",finalOnly?"final":"stream");
        Json.put(dispatch,"silent",silent&&!textTask);
        if(!dispatch.has("meta"))Json.put(dispatch,"meta",new JSONObject());
        // Default dispatch target to the conversation the user is looking at.
        JSONObject live=chat.chat;
        if(live!=null){
            JSONObject target=Json.object(dispatch.opt("target"));
            if(Json.str(target,"session_id").isEmpty()){
                Json.put(target,"user_id",Json.str(live,"user_id","default"));
                Json.put(target,"session_id",Json.str(live,"session_id"));
                Json.put(dispatch,"target",target);
            }
        }
        Json.put(payload,"dispatch",dispatch);
        JSONObject runtime=existing!=null?Json.object(payload.opt("runtime")):Json.obj();
        if(!runtime.has("max_concurrency"))Json.put(runtime,"max_concurrency",1);
        if(!runtime.has("misfire_grace_seconds"))Json.put(runtime,"misfire_grace_seconds",600);
        if(!runtime.has("share_session"))Json.put(runtime,"share_session",false);
        if(!runtime.has("tool_safety"))Json.put(runtime,"tool_safety",false);
        Json.put(runtime,"timeout_seconds",timeout);
        Json.put(payload,"runtime",runtime);
        if(textTask){Json.put(payload,"text",prompt);payload.remove("request");}
        else{
            payload.remove("text");
            JSONObject request=existing!=null?Json.object(payload.opt("request")):Json.obj();
            Json.put(request,"input",Json.arr(Json.obj("role","user","type","message",
                "content",Json.arr(Json.obj("type","text","text",prompt)))));
            Json.put(payload,"request",request);
        }
        if(existing==null)payload.remove("id");
        String method=existing==null?"POST":"PUT";
        String path=existing==null?"/cron/jobs":jobPath(Json.str(existing,"id"),"");
        JSONObject body=payload;
        task(existing==null?"正在创建…":"正在保存…",api->api.call(method,path,body),r->{toast(existing==null?"任务已创建":"任务已保存");load();});
        return true;
    }

    private static String firstLine(String text){
        String line=text.trim().split("\\R",2)[0];
        return line.length()>40?line.substring(0,40)+"…":line;
    }

    /** Small state pill; deliberately quieter than the action buttons. */
    private TextView badge(String label,int color,int background){
        TextView v=ui.text(label,11,color);v.setTypeface(android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL));
        ui.padding(v,8,3);v.setBackground(ui.shape(background,9,0));return v;
    }

    private String scheduleText(JSONObject job){
        JSONObject s=Json.object(job.opt("schedule"));
        String type=Json.str(s,"type"),tz=Json.str(s,"timezone");
        if("once".equals(type)) return "单次 · "+when(Json.str(s,"run_at"))+(zoneSuffix(tz));
        String cron=Json.str(s,"cron");
        String human=describe(cron);
        return (human.isEmpty()?cron:human+"（"+cron+"）")+zoneSuffix(tz);
    }

    private String zoneSuffix(String tz){
        return tz.isEmpty()||"UTC".equalsIgnoreCase(tz)?"":" · "+tz;
    }

    /** Turns the common five-field forms into something readable; anything else stays raw. */
    static String describe(String cron){
        if(cron==null) return "";
        String[] f=cron.trim().split("\\s+");
        if(f.length!=5) return "";
        String min=f[0],hour=f[1],dom=f[2],mon=f[3],dow=f[4];
        boolean anyDay="*".equals(dom)&&"*".equals(mon);
        if("*/1".equals(min)&&"*".equals(hour)&&anyDay&&"*".equals(dow)) return "每分钟";
        if(min.startsWith("*/")&&"*".equals(hour)&&anyDay&&"*".equals(dow)) return "每 "+min.substring(2)+" 分钟";
        if(isNum(min)&&"*".equals(hour)&&anyDay&&"*".equals(dow)) return "每小时第 "+min+" 分";
        if(isNum(min)&&isNum(hour)&&anyDay&&"*".equals(dow)) return "每天 "+two(hour)+":"+two(min);
        if(isNum(min)&&isNum(hour)&&"*".equals(mon)&&!"*".equals(dow)) return "每周"+weekday(dow)+" "+two(hour)+":"+two(min);
        return "";
    }

    private static boolean isNum(String v){return v.matches("\\d{1,2}");}
    private static String two(String v){return v.length()<2?"0"+v:v;}
    private static String weekday(String dow){
        return switch(dow.toLowerCase(Locale.ROOT)){
            case "mon","1"->"一";case "tue","2"->"二";case "wed","3"->"三";case "thu","4"->"四";
            case "fri","5"->"五";case "sat","6"->"六";case "sun","0","7"->"日";default->" "+dow;
        };
    }

    private String metaText(JSONObject job){
        String task="text".equals(Json.str(job,"task_type"))?"文本输出":"智能体执行";
        JSONObject dispatch=Json.object(job.opt("dispatch"));
        String channel=Json.str(dispatch,"channel");
        JSONObject target=Json.object(dispatch.opt("target"));
        String session=Json.str(target,"session_id");
        StringBuilder b=new StringBuilder(task);
        if(!channel.isEmpty()) b.append(" · 投递到 ").append(channel);
        if(!session.isEmpty()) b.append(" · ").append(session.length()>18?session.substring(0,18)+"…":session);
        if(dispatch.optBoolean("silent")) b.append(" · 静默");
        return b.toString();
    }

    static String when(String iso){ return ChatHistory.moment(iso); }

    private void setEnabled(String id,boolean enable){
        task(enable?"正在恢复…":"正在暂停…",
            api->api.call("POST",jobPath(id,enable?"/resume":"/pause"),null),
            r->{toast(enable?"已恢复":"已暂停");load();});
    }

    private void run(String id){
        task("正在触发执行…",api->api.call("POST",jobPath(id,"/run"),null),
            r->{toast("已开始执行");load();});
    }

    private void detail(String id){
        task("正在读取任务状态…",api->{
            JSONObject state=object(api.call("GET",jobPath(id,"/state"),null));
            JSONArray history=array(api.call("GET",jobPath(id,"/history"),null));
            return Json.obj("state",state,"history",history);
        },data->showDetail(id,data));
    }

    private void showDetail(String id,JSONObject data){
        JSONObject job=null;
        for(int i=0;i<jobs.length();i++){JSONObject j=Json.object(jobs.opt(i));if(id.equals(Json.str(j,"id"))){job=j;break;}}
        JSONObject st=Json.object(data.opt("state"));
        JSONArray history=Json.array(data.opt("history"));

        LinearLayout box=ui.column();box.setPadding(ui.dp(20),ui.dp(8),ui.dp(20),ui.dp(8));
        if(job!=null){
            box.addView(ui.heading(Json.str(job,"name"),17));ui.gap(box,6);
            TextView plan=ui.text(scheduleText(job),13,Ui.INK);box.addView(plan);ui.gap(box,10);
        }
        row(box,"下次运行",when(Json.str(st,"next_run_at")));
        row(box,"上次运行",when(Json.str(st,"last_run_at")));
        row(box,"上次结果",statusLabel(Json.str(st,"last_status")));
        String error=Json.str(st,"last_error");
        if(!error.isBlank()){TextView e=ui.text(error,12,Ui.DANGER);e.setLineSpacing(ui.dp(3),1);box.addView(e);ui.gap(box,8);}
        if(history.length()>0){
            ui.gap(box,6);
            TextView head=ui.heading("最近执行",13);head.setTextColor(Ui.MUTED);box.addView(head);ui.gap(box,6);
            int shown=Math.min(history.length(),5);
            for(int i=0;i<shown;i++){
                JSONObject h=Json.object(history.opt(i));
                String line=when(Json.str(h,"run_at"))+" · "+statusLabel(Json.str(h,"status"))
                    +("manual".equals(Json.str(h,"trigger"))?" · 手动":"");
                TextView t=ui.text(line,12,Ui.MUTED);box.addView(t);
            }
        }
        android.widget.ScrollView sc=new android.widget.ScrollView(this);sc.addView(box);
        androidx.appcompat.app.AlertDialog dialog=new MaterialAlertDialogBuilder(this)
            .setTitle("任务详情")
            .setView(sc)
            .setNegativeButton("关闭",null)
            .setNeutralButton("删除任务",(d,w)->confirm("删除定时任务？","删除后不再按计划执行，且无法恢复。",()->delete(id)))
            .setPositiveButton("立即执行",(d,w)->run(id))
            .show();
        // Deleting is irreversible; it should not look like the other two actions.
        dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEUTRAL).setTextColor(Ui.DANGER);
    }

    private void row(LinearLayout parent,String label,String value){
        LinearLayout line=ui.row();ui.padding(line,0,4);
        TextView k=ui.text(label,12,Ui.MUTED);line.addView(k,new LinearLayout.LayoutParams(0,-2,1));
        TextView v=ui.text(value,12,Ui.INK);line.addView(v);
        parent.addView(line);
    }

    static String statusLabel(String status){
        return switch(status==null?"":status){
            case "success"->"成功";case "error"->"失败";case "running"->"执行中";
            case "skipped"->"已跳过";case "cancelled"->"已取消";default->"—";
        };
    }

    private void delete(String id){
        task("正在删除…",api->api.call("DELETE",jobPath(id,""),null),
            r->{toast("已删除");load();});
    }

    /** Opens the detail sheet; editing the spec is native too now. */
}
