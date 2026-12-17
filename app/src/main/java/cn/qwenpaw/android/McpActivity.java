package cn.qwenpaw.android;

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
import java.util.ArrayList;
import java.util.List;

/**
 * MCP servers attached to the current agent.
 *
 * <p>The editor covers the three transports the server accepts (stdio, streamable HTTP, SSE),
 * including environment variables and headers, so adding a server no longer needs the console.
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
        text(intro,"MCP 让智能体连接外部工具服务。这里的每一项都归属于当前智能体。"
            +"stdio 填启动命令，HTTP/SSE 填服务地址。");
        intro.addView(ui.button("添加 MCP 服务器","plus",true,v->editor(null)),new LinearLayout.LayoutParams(-1,-2));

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
        ui.gap(c,8);
        c.addView(ui.outlineButton("编辑配置","edit",v->editor(client)),new LinearLayout.LayoutParams(-1,-2));
    }

    private void editor(JSONObject existing){
        boolean editing=existing!=null;
        String oldKey=Json.str(existing,"key");
        LinearLayout form=ui.column();ui.padding(form,20,8);
        EditText key=new EditText(this);key.setSingleLine(true);key.setHint("例如 weather");
        key.setText(oldKey);key.setEnabled(!editing);key.setContentDescription("服务器标识");
        form.addView(fieldRow("标识（唯一，创建后不可改）",key));
        EditText name=new EditText(this);name.setSingleLine(true);name.setHint("显示名称");
        name.setText(Json.str(existing,"name"));name.setContentDescription("显示名称");
        form.addView(fieldRow("名称",name));
        EditText description=new EditText(this);description.setSingleLine(true);description.setHint("可选说明");
        description.setText(Json.str(existing,"description"));description.setContentDescription("说明");
        form.addView(fieldRow("说明",description));
        Spinner transport=new Spinner(this);
        transport.setAdapter(ui.menuAdapter(List.of("stdio（本地命令）","streamable HTTP","SSE")));
        String oldTransport=Json.str(existing,"transport","stdio");
        transport.setSelection("streamable_http".equals(oldTransport)?1:"sse".equals(oldTransport)?2:0);
        transport.setContentDescription("传输方式");form.addView(fieldRow("传输方式",transport));
        EditText url=new EditText(this);url.setSingleLine(true);url.setHint("https://example.com/mcp");
        url.setText(Json.str(existing,"url"));url.setContentDescription("服务地址");form.addView(fieldRow("HTTP/SSE 地址",url));
        EditText command=new EditText(this);command.setSingleLine(true);command.setHint("npx");
        command.setText(Json.str(existing,"command"));command.setContentDescription("启动命令");form.addView(fieldRow("stdio 启动命令",command));
        EditText args=new EditText(this);args.setSingleLine(true);args.setHint("-y @modelcontextprotocol/server-filesystem /path");
        StringBuilder argText=new StringBuilder();JSONArray oldArgs=Json.array(existing==null?null:existing.opt("args"));
        for(int i=0;i<oldArgs.length();i++){if(i>0)argText.append(' ');argText.append(oldArgs.optString(i));}
        args.setText(argText.toString());args.setContentDescription("命令参数");form.addView(fieldRow("stdio 参数（空格分隔）",args));
        EditText cwd=new EditText(this);cwd.setSingleLine(true);cwd.setHint("可选工作目录");
        cwd.setText(Json.str(existing,"cwd"));cwd.setContentDescription("工作目录");form.addView(fieldRow("stdio 工作目录",cwd));
        EditText env=new EditText(this);env.setMinLines(2);env.setMaxLines(6);env.setHint("KEY=VALUE，每行一个");
        env.setText(pairs(Json.object(existing==null?null:existing.opt("env"))));env.setContentDescription("环境变量");
        form.addView(fieldRow("环境变量",env));
        EditText headers=new EditText(this);headers.setMinLines(2);headers.setMaxLines(6);headers.setHint("Header=Value，每行一个");
        headers.setText(pairs(Json.object(existing==null?null:existing.opt("headers"))));headers.setContentDescription("HTTP 头");
        form.addView(fieldRow("HTTP 头",headers));
        CheckBox enabled=new CheckBox(this);enabled.setText("启用");enabled.setTextColor(Ui.INK);
        enabled.setChecked(existing==null||existing.optBoolean("enabled",true));form.addView(enabled);
        ScrollView sc=new ScrollView(this);sc.addView(form);
        new MaterialAlertDialogBuilder(this)
            .setTitle(editing?"编辑 MCP 服务器":"添加 MCP 服务器")
            .setView(sc)
            .setNegativeButton("取消",null)
            .setPositiveButton("保存",(d,w)->save(existing,oldKey,key.getText().toString().trim(),
                name.getText().toString().trim(),description.getText().toString().trim(),
                transport.getSelectedItemPosition(),url.getText().toString().trim(),
                command.getText().toString().trim(),args.getText().toString().trim(),cwd.getText().toString().trim(),
                env.getText().toString(),headers.getText().toString(),enabled.isChecked()))
            .show();
    }

    private LinearLayout fieldRow(String label,android.view.View input){
        LinearLayout box=ui.column();ui.gap(box,4);box.addView(ui.text(label,12,Ui.MUTED));box.addView(input);ui.gap(box,10);return box;
    }

    private static String pairs(JSONObject object){
        StringBuilder b=new StringBuilder();java.util.Iterator<String> keys=object.keys();
        while(keys.hasNext()){String k=keys.next();if(b.length()>0)b.append('\n');b.append(k).append('=').append(Json.str(object,k));}
        return b.toString();
    }

    private static JSONObject parsePairs(String text){
        JSONObject out=new JSONObject();for(String line:text.split("\n")){
            String t=line.trim();if(t.isEmpty()||t.startsWith("#"))continue;int at=t.indexOf('=');
            if(at<=0)continue;Json.put(out,t.substring(0,at).trim(),t.substring(at+1).trim());
        }return out;
    }

    private void save(JSONObject existing,String oldKey,String keyText,String name,String description,int transport,
                      String url,String command,String args,String cwd,String env,String headers,boolean enabled){
        String transportValue=transport==1?"streamable_http":transport==2?"sse":"stdio";
        if(name.isEmpty()){toast("名称不能为空");return;}
        if("stdio".equals(transportValue)&&command.isEmpty()){toast("stdio 需要填写启动命令");return;}
        if(!"stdio".equals(transportValue)&&url.isEmpty()){toast("HTTP/SSE 需要填写地址");return;}
        String key=existing!=null?oldKey:slug(keyText.isEmpty()?name:keyText);
        if(key.isEmpty()){toast("标识不能为空");return;}
        JSONObject client=Json.obj("name",name,"description",description,"enabled",enabled,
            "transport",transportValue,"url","stdio".equals(transportValue)?"":url,
            "command","stdio".equals(transportValue)?command:"",
            "args",Json.arr(args.isEmpty()?new Object[0]:args.split("\s+")),
            "cwd","stdio".equals(transportValue)?cwd:"",
            "env",parsePairs(env),"headers","stdio".equals(transportValue)?new JSONObject():parsePairs(headers));
        JSONObject body=existing==null?Json.obj("client_key",key,"client",client):client;
        String method=existing==null?"POST":"PUT";
        String path=existing==null?"/mcp":"/mcp/"+ApiClient.enc(oldKey);
        task(existing==null?"正在添加…":"正在保存…",api->api.call(method,path,body),
            r->{toast(existing==null?"已添加":"已保存");load();});
    }

    static String slug(String text){
        String s=text.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9._-]+","-").replaceAll("^-+|-+$","");
        return s.length()>48?s.substring(0,48):s;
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

}
