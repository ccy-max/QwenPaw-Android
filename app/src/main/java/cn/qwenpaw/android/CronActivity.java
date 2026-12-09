package cn.qwenpaw.android;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import org.json.JSONArray;
import org.json.JSONObject;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Cron jobs: what is scheduled, and the controls you actually reach for on a phone.
 *
 * <p>{@code GET /cron/jobs} returns bare specs without runtime state, so next/last run is fetched
 * per job only when the detail sheet is opened. Creating a job needs a schedule expression plus a
 * dispatch target, which does not fit a phone form, so that stays in the embedded console.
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
        text(intro,"到点自动运行的任务会列在下面。手机上可以暂停、立即执行或删除；新建任务和调整复杂计划请用完整控制台。");
        intro.addView(ui.button("在控制台中新建或编辑","right",false,v->openWeb("/cron-jobs")),new LinearLayout.LayoutParams(-1,-2));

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
        addSecondaryActions(id,actions);
        c.addView(actions);
    }

    private void addSecondaryActions(String id,LinearLayout actions){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);p.leftMargin=ui.dp(8);
        actions.addView(ui.button("立即执行",null,false,v->run(id)),p);
        LinearLayout.LayoutParams q=new LinearLayout.LayoutParams(0,-2,1);q.leftMargin=ui.dp(8);
        actions.addView(ui.button("详情",null,false,v->detail(id)),q);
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

    /** ISO timestamp to local wall clock; falls back to the raw string when unparseable. */
    static String when(String iso){
        if(iso==null||iso.isBlank()) return "—";
        ZonedDateTime at=null;
        try{ at=OffsetDateTime.parse(iso).atZoneSameInstant(ZoneId.systemDefault()); }
        catch(Exception ignored){
            try{ at=Instant.parse(iso).atZone(ZoneId.systemDefault()); }catch(Exception alsoIgnored){}
        }
        if(at==null) return iso;
        ZonedDateTime now=ZonedDateTime.now();
        String clock=at.format(DateTimeFormatter.ofPattern("HH:mm"));
        if(at.toLocalDate().equals(now.toLocalDate())) return "今天 "+clock;
        if(at.toLocalDate().equals(now.toLocalDate().plusDays(1))) return "明天 "+clock;
        if(at.getYear()==now.getYear()) return at.getMonthValue()+"月"+at.getDayOfMonth()+"日 "+clock;
        return at.getYear()+"年"+at.getMonthValue()+"月"+at.getDayOfMonth()+"日 "+clock;
    }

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

    private void openWeb(String path){
        startActivity(new Intent(this,PluginWebActivity.class).putExtra("path",path));
    }
}
