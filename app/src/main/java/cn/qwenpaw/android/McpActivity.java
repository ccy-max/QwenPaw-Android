package cn.qwenpaw.android;

import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

/**
 * MCP servers attached to the current agent.
 *
 * <p>Adding a server means picking a transport, a command or URL, and environment variables, which
 * is a desktop job; that stays in the embedded console. The phone surface is the one people reach
 * for daily: is it on, which tools does it expose, and how do I get rid of it.
 */
public final class McpActivity extends ManagementActivity {
    private JSONArray clients=new JSONArray();
    private LinearLayout list;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if(account==null) return;
        screen("MCP",true,()->load());
        showList();load();
    }

    @Override protected void onAgentChanged(){clients=new JSONArray();showList();load();}

    private void load(){
        task("正在读取 MCP 服务器…",api->array(api.call("GET","/mcp",null)),data->{clients=data;showList();});
    }

    private void showList(){
        body.removeAllViews();
        list=null;
        LinearLayout intro=card(body);
        intro.addView(ui.heading("MCP 服务器",20));ui.gap(intro,8);
        text(intro,"MCP 让智能体连接外部工具服务。这里的每一项都归属于当前智能体；"
            +"新增服务器需要填写启动命令或地址，请在完整控制台里添加。");
        intro.addView(ui.button("在控制台中添加或编辑","right",false,v->openWeb("/mcp")),new LinearLayout.LayoutParams(-1,-2));

        if(clients.length()==0){
            LinearLayout empty=ui.column();empty.setGravity(android.view.Gravity.CENTER);ui.padding(empty,16,28);
            TextView title=ui.heading("还没有连接 MCP",18);title.setGravity(android.view.Gravity.CENTER);empty.addView(title);ui.gap(empty,8);
            TextView hint=ui.text("连接后，智能体就能调用该服务器提供的工具，例如搜索或外部系统操作。",12,Ui.MUTED);
            hint.setGravity(android.view.Gravity.CENTER);empty.addView(hint);
            body.addView(empty);
            return;
        }

        list=ui.column();body.addView(list);
        for(int i=0;i<clients.length();i++) render(Json.object(clients.opt(i)));
    }

    private void render(JSONObject client){
        String key=Json.str(client,"key");
        boolean on=client.optBoolean("enabled",false);
        LinearLayout c=card(list);

        LinearLayout head=ui.row();
        TextView title=ui.heading(Json.str(client,"name",key),17);
        title.setMaxLines(1);title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        head.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        head.addView(badge(on?"启用":"已停用",on?Ui.SUCCESS:Ui.MUTED,on?Ui.SUCCESS_BG:Ui.SOFT));
        c.addView(head);ui.gap(c,6);

        String description=Json.str(client,"description");
        if(!description.isBlank()) summary(c,description);

        TextView transport=ui.text(route(client),11,Ui.MUTED);
        transport.setLineSpacing(ui.dp(3),1);transport.setTextIsSelectable(true);c.addView(transport);ui.gap(c,4);

        String missing=missingEnv(client);
        if(!missing.isEmpty()){
            TextView warn=ui.text("尚未填写 "+missing,12,Ui.WARNING);
            warn.setLineSpacing(ui.dp(3),1);c.addView(warn);
        }

        TextView tools=ui.text(toolSummary(client),11,Ui.MUTED);
        c.addView(tools);ui.gap(c,10);

        LinearLayout actions=ui.row();
        actions.addView(ui.button(on?"停用":"启用",null,false,v->toggle(key)),
            new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);p.leftMargin=ui.dp(8);
        actions.addView(ui.button("工具",null,false,v->tools(key)),p);
        LinearLayout.LayoutParams q=new LinearLayout.LayoutParams(0,-2,1);q.leftMargin=ui.dp(8);
        com.google.android.material.button.MaterialButton remove=ui.button("删除",null,false,
            v->confirm("删除 MCP 服务器？","「"+Json.str(client,"name",key)+"」将从此智能体移除，无法恢复。",()->delete(key)));
        ui.tone(remove,Ui.DANGER_BG,Ui.DANGER);
        remove.setStrokeWidth(ui.dp(1));
        remove.setStrokeColor(android.content.res.ColorStateList.valueOf(Ui.DANGER_LINE));
        actions.addView(remove,q);
        c.addView(actions);
    }

    private TextView badge(String label,int color,int background){
        TextView v=ui.text(label,11,color);v.setTypeface(android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL));
        ui.padding(v,8,3);v.setBackground(ui.shape(background,9,0));return v;
    }

    /** How the server is started: a command line for stdio, a URL otherwise. */
    static String route(JSONObject client){
        String transport=Json.str(client,"transport","stdio");
        if("stdio".equals(transport)){
            StringBuilder b=new StringBuilder(Json.str(client,"command",""));
            JSONArray args=Json.array(client.opt("args"));
            for(int i=0;i<args.length();i++) b.append(' ').append(args.optString(i));
            return b.length()==0?"未配置启动命令":"stdio · "+b;
        }
        String url=Json.str(client,"url");
        return transport+(url.isEmpty()?" · 未配置地址":" · "+url);
    }

    /** Only names of blank variables are shown; configured values are never rendered. */
    static String missingEnv(JSONObject client){
        JSONObject env=Json.object(client.opt("env"));
        if(env.length()==0) return "";
        ArrayList<String> blanks=new ArrayList<>();
        java.util.Iterator<String> keys=env.keys();
        while(keys.hasNext()){
            String name=keys.next();
            String value=env.optString(name,"").trim();
            if(value.isEmpty()) blanks.add(name);
        }
        return String.join("、",blanks);
    }

    static String toolSummary(JSONObject client){
        JSONArray whitelist=client.optJSONArray("tools");
        if(whitelist==null) return "全部工具可用";
        if(whitelist.length()==0) return "已禁用全部工具";
        return "仅启用 "+whitelist.length()+" 个工具";
    }

    private void toggle(String key){
        task("正在切换状态…",api->object(api.call("PATCH","/mcp/toggle/"+ApiClient.enc(key),null)),
            r->{toast(r.optBoolean("enabled",false)?"已启用":"已停用");load();});
    }

    private void delete(String key){
        task("正在删除…",api->api.call("DELETE","/mcp/"+ApiClient.enc(key),null),
            r->{toast("已删除");load();});
    }

    private void tools(String key){
        task("正在连接服务器读取工具…",api->array(api.call("GET","/mcp/tools/"+ApiClient.enc(key),null)),
            data->showTools(key,data));
    }

    private void showTools(String key,JSONArray tools){
        if(tools.length()==0){
            notice("没有可用工具","服务器已连接，但没有返回任何工具。");
            return;
        }
        boolean[] checked=new boolean[tools.length()];
        String[] names=new String[tools.length()];
        for(int i=0;i<tools.length();i++){
            JSONObject tool=Json.object(tools.opt(i));
            names[i]=Json.str(tool,"name");
            checked[i]=tool.optBoolean("enabled",true);
        }
        new MaterialAlertDialogBuilder(this)
            .setTitle("可用工具 · "+names.length)
            .setMultiChoiceItems(names,checked,(d,i,on)->checked[i]=on)
            .setNegativeButton("关闭",null)
            .setNeutralButton("全部启用",(d,w)->saveWhitelist(key,null))
            .setPositiveButton("保存",(d,w)->{
                List<String> enabled=new ArrayList<>();
                for(int i=0;i<names.length;i++) if(checked[i]) enabled.add(names[i]);
                saveWhitelist(key,enabled.size()==names.length?null:enabled);
            })
            .show();
    }

    /** null clears the whitelist (all tools); an explicit list restricts to those names. */
    private void saveWhitelist(String key,List<String> enabled){
        JSONObject body=Json.obj("tools",enabled==null?JSONObject.NULL:Json.arr(enabled.toArray()));
        task("正在保存工具设置…",api->api.call("PUT","/mcp/tools/"+ApiClient.enc(key),body),
            r->{toast(enabled==null?"已启用全部工具":"已保存");load();});
    }

    private void openWeb(String path){
        startActivity(new android.content.Intent(this,PluginWebActivity.class).putExtra("path",path));
    }
}
