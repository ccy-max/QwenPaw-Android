package cn.qwenpaw.android;

import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Model providers: keys, endpoints and which models each one offers.
 *
 * <p>Mirrors the desktop console's model configuration. The list is long (50+ providers, most of
 * them unused), so it is grouped by "configured / all" and searchable rather than rendered flat.
 * Secrets never reach this screen: the server already masks {@code api_key} (e.g. {@code sk-or-v1-***}),
 * and an edit only sends a key when the user types a new one.
 */
public final class ModelsActivity extends ManagementActivity {
    private JSONArray providers=new JSONArray();
    private JSONObject active=new JSONObject();
    private String filter="已配置";
    private String query="";
    private LinearLayout list;
    private LinearLayout head;
    /** Set while a browser OAuth flow is in flight, so returning to the app can finish it. */
    private String oauthProvider,oauthState;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if(account==null) return;
        screen("模型服务",false,()->load());
        show();load();
    }

    @Override protected void onAgentChanged(){show();load();}

    private void load(){
        task("正在读取模型服务…",api->Json.obj(
                "providers",array(api.call("GET","/models",null)),
                "active",object(api.call("GET","/models/active?scope=effective&agent_id="+ApiClient.enc(api.agent),null))),
            data->{providers=Json.array(data.opt("providers"));active=Json.object(data.opt("active"));show();});
    }

    private void show(){
        body.removeAllViews();
        list=null;
        currentModelCard();

        head=ui.row();
        // 服务商有几十个，把「新建」固定在筛选行左侧，否则要滚到列表末尾才能看到。
        head.addView(ui.link("+ 新建",Ui.ACCENT,v->createProvider()));
        head.addView(new android.view.View(this),new LinearLayout.LayoutParams(0,1,1));
        for(String name:new String[]{"已配置","已启用","全部"}){
            boolean on=name.equals(filter);
            head.addView(ui.link(name,on?Ui.ACCENT:Ui.MUTED,v->{filter=name;show();}));
        }
        body.addView(head);

        EditText search=searchField(body,"搜索服务商名称或 ID",query);
        search.addTextChangedListener(new android.text.TextWatcher(){
            public void onTextChanged(CharSequence s,int a,int b,int c){query=s.toString().trim();render();}
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(android.text.Editable s){}
        });

        list=ui.column();body.addView(list);
        render();
    }

    /** What the agent will actually use right now; changing it happens in the chat composer too. */
    private void currentModelCard(){
        JSONObject slot=Json.object(active.opt("active_llm"));
        String provider=Json.str(slot,"provider_id"),model=Json.str(slot,"model");
        LinearLayout card=card(body);
        card.addView(ui.heading("当前模型",20));ui.gap(card,8);
        if(provider.isEmpty()&&model.isEmpty()){
            summary(card,"尚未选择模型。选一个已启用的模型后才能开始对话。");
            return;
        }
        TextView name=ui.heading(model.isEmpty()?"未设置":model,16);
        name.setTypeface(Typeface.MONOSPACE);name.setTextIsSelectable(true);card.addView(name);ui.gap(card,4);
        summary(card,(provider.isEmpty()?"未知服务商":providerName(provider))
            +(active.optLong("effective_max_input_length",0)>0
                ?" · 上下文 "+active.optLong("effective_max_input_length")+" tokens":""));
    }

    private String providerName(String id){
        for(int i=0;i<providers.length();i++){
            JSONObject p=Json.object(providers.opt(i));
            if(id.equals(Json.str(p,"id"))) return Json.str(p,"name",id);
        }
        return id;
    }

    private boolean matches(JSONObject p){
        boolean configured=!Json.str(p,"api_key").isEmpty()||Json.array(p.opt("models")).length()>0;
        if("已配置".equals(filter)&&!configured) return false;
        if("已启用".equals(filter)&&!p.optBoolean("enabled",false)) return false;
        if(query.isEmpty()) return true;
        String hay=Json.str(p,"name")+" "+Json.str(p,"id");
        return hay.toLowerCase(java.util.Locale.ROOT).contains(query.toLowerCase(java.util.Locale.ROOT));
    }

    private void render(){
        if(list==null) return;
        list.removeAllViews();
        int shown=0;
        for(int i=0;i<providers.length();i++){
            JSONObject p=Json.object(providers.opt(i));
            if(!matches(p)) continue;
            render(p);shown++;
        }
        if(shown==0){
            LinearLayout empty=ui.column();empty.setGravity(android.view.Gravity.CENTER);ui.padding(empty,16,26);
            TextView t=ui.heading("没有匹配的服务商",16);t.setGravity(android.view.Gravity.CENTER);empty.addView(t);ui.gap(empty,6);
            TextView h=ui.text("换个关键词，或切到「全部」看看未配置的服务商。",12,Ui.MUTED);
            h.setGravity(android.view.Gravity.CENTER);empty.addView(h);
            list.addView(empty);
        } else if(shown<providers.length()){
            TextView count=ui.text("显示 "+shown+" / "+providers.length()+" 个",11,Ui.MUTED);
            ui.padding(count,4,2);list.addView(count,0);
        }
    }

    private void render(JSONObject provider){
        String id=Json.str(provider,"id");
        boolean on=provider.optBoolean("enabled",false);
        LinearLayout c=card(list);

        LinearLayout top=ui.row();
        TextView name=ui.heading(Json.str(provider,"name",id),16);
        name.setMaxLines(1);name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        top.addView(name,new LinearLayout.LayoutParams(0,-2,1));
        top.addView(ui.compactPill(on?"已启用":"已停用",on?Ui.SUCCESS_BG:Ui.SOFT,on?Ui.SUCCESS:Ui.MUTED,
            v->setEnabled(id,!on)),new LinearLayout.LayoutParams(-2,ui.dp(48)));
        c.addView(top);ui.gap(c,6);

        String base=Json.str(provider,"base_url");
        TextView url=ui.text(base.isEmpty()?"未配置地址":base,11,Ui.MUTED);
        url.setTypeface(Typeface.MONOSPACE);url.setMaxLines(1);
        url.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);c.addView(url);ui.gap(c,4);

        int models=Json.array(provider.opt("models")).length();
        int discovered=Json.array(provider.opt("discovered_models")).length();
        String key=Json.str(provider,"api_key");
        StringBuilder meta=new StringBuilder(key.isEmpty()?"未配置密钥":"密钥 "+key);
        if(models>0) meta.append(" · ").append(models).append(" 个模型");
        if(discovered>0) meta.append(" · 发现 ").append(discovered);
        if(provider.optBoolean("is_custom")) meta.append(" · 自定义");
        TextView info=ui.text(meta.toString(),11,Ui.MUTED);
        info.setLineSpacing(ui.dp(2),1);c.addView(info);ui.gap(c,10);

        LinearLayout actions=ui.row();
        actions.addView(ui.outlineButton("配置","settings",v->configure(provider)),new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);p.leftMargin=ui.dp(8);
        actions.addView(ui.outlineButton("模型池"+(models>0?" · "+models:""),"folder",v->pool(provider)),p);
        c.addView(actions);
    }

    private void setEnabled(String id,boolean enabled){
        task(enabled?"正在启用…":"正在停用…",
            api->api.call("PUT","/models/"+ApiClient.enc(id)+"/config",Json.obj("enabled",enabled)),
            r->{load();});
    }

    private void pool(JSONObject provider){
        startActivity(new Intent(this,ModelPoolActivity.class)
            .putExtra("provider",Json.str(provider,"id"))
            .putExtra("name",Json.str(provider,"name")));
    }

    private void configure(JSONObject provider){
        String id=Json.str(provider,"id");
        String masked=Json.str(provider,"api_key");
        LinearLayout form=ui.column();ui.padding(form,20,8);

        form.addView(ui.text("Base URL",12,Ui.MUTED));ui.gap(form,6);
        EditText base=new EditText(this);base.setSingleLine(true);
        base.setText(Json.str(provider,"base_url"));base.setContentDescription("Base URL");
        base.setInputType(InputType.TYPE_TEXT_VARIATION_URI);style(base);form.addView(base);ui.gap(form,12);

        form.addView(ui.text("API Key"+(masked.isEmpty()?"":"（当前 "+masked+"）"),12,Ui.MUTED));ui.gap(form,6);
        EditText key=new EditText(this);key.setSingleLine(true);
        key.setHint(masked.isEmpty()?"粘贴新的密钥":"留空则保持不变");
        key.setContentDescription("API Key");style(key);form.addView(key);ui.gap(form,12);

        LinearLayout tools=ui.row();
        tools.addView(ui.outlineButton("测试连接",null,v->test(id,key.getText().toString().trim(),base.getText().toString().trim())),
            new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);p.leftMargin=ui.dp(8);
        tools.addView(ui.outlineButton("发现模型",null,v->discover(id)),p);
        form.addView(tools);
        if(provider.optBoolean("supports_oauth")){
            ui.gap(form,10);
            boolean linked=provider.optBoolean("oauth_connected");
            form.addView(ui.outlineButton(linked?"账号已连接 · 重新授权":"用 "+Json.str(provider,"name",id)+" 账号登录",
                "key",v->connectOauth(id)),new LinearLayout.LayoutParams(-1,-2));
        }
        if(provider.optBoolean("is_custom")){
            ui.gap(form,10);
            form.addView(ui.link("删除这个自定义服务商",Ui.DANGER,v->confirm("删除服务商？",
                "「"+Json.str(provider,"name",id)+"」及其模型配置会被移除，无法恢复。",()->remove(id))),
                new LinearLayout.LayoutParams(-1,-2));
        }

        AlertDialog dialog=new MaterialAlertDialogBuilder(this)
            .setTitle(Json.str(provider,"name",id))
            .setView(new android.widget.ScrollView(this){{
                setFillViewport(true);addView(form);
            }})
            .setNegativeButton("关闭",null)
            .setPositiveButton("保存",(d,w)->save(id,base.getText().toString().trim(),key.getText().toString().trim()))
            .show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(Ui.ACCENT);
    }

    private void style(EditText field){
        field.setTextSize(14);ui.padding(field,12,10);
        field.setBackground(ui.shape(Ui.BG,10,Ui.LINE));
    }

    /** Opens the provider's authorize page; the browser takes over and we finish on return. */
    private void connectOauth(String id){
        task("正在获取授权链接…",
            api->object(api.call("POST","/providers/"+ApiClient.enc(id)+"/oauth/start",null)),
            r->{
                String url=Json.str(r,"authorize_url"),state=Json.str(r,"state");
                if(url.isEmpty()){notice("无法开始授权","服务端没有返回授权地址。");return;}
                oauthProvider=id;oauthState=state;
                try{startActivity(new Intent(Intent.ACTION_VIEW,android.net.Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));}
                catch(Exception e){notice("没有可用浏览器","请先在系统里安装一个浏览器再试。");}
            });
    }

    @Override protected void onResume(){
        super.onResume();
        if(oauthState==null||busy) return;
        // Returning from the browser: ask once whether the flow completed.
        String state=oauthState,provider=oauthProvider;
        task("正在确认授权结果…",
            api->object(api.call("GET","/providers/"+ApiClient.enc(provider)+"/oauth/status?state="+ApiClient.enc(state),null)),
            r->{
                String status=Json.str(r,"status");
                if("completed".equals(status)){oauthState=null;toast("授权完成");load();}
                else if("failed".equals(status)){oauthState=null;notice("授权失败",Json.str(r,"error","服务端未给出原因。"));}
                else notice("授权尚未完成","浏览器里的授权页还没走完，完成后回到这里会再次确认。");
            },e->oauthState=null);
    }

    private void save(String id,String baseUrl,String key){
        JSONObject body=Json.obj("base_url",baseUrl);
        // Only send a key when one was typed; otherwise the stored one stays untouched.
        if(!key.isEmpty()) Json.put(body,"api_key",key);
        task("正在保存…",api->api.call("PUT","/models/"+ApiClient.enc(id)+"/config",body),
            r->{toast("已保存");load();});
    }

    private void test(String id,String key,String baseUrl){
        JSONObject body=Json.obj();
        if(!key.isEmpty()) Json.put(body,"api_key",key);
        if(!baseUrl.isEmpty()) Json.put(body,"base_url",baseUrl);
        task("正在测试连接…",api->object(api.call("POST","/models/"+ApiClient.enc(id)+"/test",body)),
            r->notice("连接测试",describeTest(r)));
    }

    /** Response shape varies by provider; report whatever the server says rather than inventing it. */
    static String describeTest(JSONObject result){
        if(result==null||result.length()==0) return "服务端没有返回结果。";
        for(String k:new String[]{"message","detail","error"}){
            String v=Json.str(result,k);
            if(!v.isBlank()) return v;
        }
        boolean ok=result.optBoolean("ok",result.optBoolean("success",false));
        return ok?"连接成功。":"服务端未报告成功，请检查密钥与地址。";
    }

    private void discover(String id){
        task("正在发现模型…",api->object(api.call("POST","/models/"+ApiClient.enc(id)+"/discover?save=true",null)),
            r->{
                // 服务端即使连不上上游也返回 200，只有 success=false 才代表这次没同步到东西。
                if(!r.optBoolean("success",false)){
                    notice("发现模型失败",Json.str(r,"message","服务端没有说明原因。"));
                    return;
                }
                String done="已同步 "+r.optInt("discovered_count",0)+" 个模型";
                if(r.optBoolean("used_static_fallback",false)) done+="（用的是内置兜底清单）";
                toast(done);load();
            });
    }

    private void remove(String id){
        task("正在删除服务商…",api->api.call("DELETE","/models/custom-providers/"+ApiClient.enc(id),null),
            r->{toast("已删除");load();});
    }

    private void createProvider(){
        LinearLayout form=ui.column();ui.padding(form,20,8);
        EditText id=new EditText(this);id.setHint("ID（字母、数字、短横线）");id.setSingleLine(true);
        EditText name=new EditText(this);name.setHint("显示名称");name.setSingleLine(true);
        EditText base=new EditText(this);base.setHint("Base URL，例如 https://api.example.com/v1");base.setSingleLine(true);
        base.setInputType(InputType.TYPE_TEXT_VARIATION_URI);
        EditText key=new EditText(this);key.setHint("API Key");key.setSingleLine(true);
        for(EditText f:new EditText[]{id,name,base,key}){f.setContentDescription(f.getHint());style(f);form.addView(f);ui.gap(form,10);}

        AlertDialog dialog=new MaterialAlertDialogBuilder(this)
            .setTitle("新建自定义服务商")
            .setView(new android.widget.ScrollView(this){{setFillViewport(true);addView(form);}})
            .setNegativeButton("取消",null)
            .setPositiveButton("创建",(d,w)->create(
                id.getText().toString().trim(),name.getText().toString().trim(),
                base.getText().toString().trim(),key.getText().toString().trim()))
            .show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(Ui.ACCENT);
    }

    private void create(String id,String name,String baseUrl,String key){
        if(id.isEmpty()){notice("需要 ID","ID 用于生成配置文件，只能用字母、数字和短横线。");return;}
        if(!id.matches("[A-Za-z0-9_-]{2,40}")){notice("ID 不合法","只能用字母、数字、下划线和短横线，长度 2–40。");return;}
        if(name.isEmpty()) name=id;
        JSONObject body=Json.obj("id",id,"name",name,"default_base_url",baseUrl,"api_key",key,
            "api_key_prefix","","chat_model","OpenAIChatModel","models",Json.arr());
        task("正在创建服务商…",api->api.call("POST","/models/custom-providers",body),
            r->{toast("已创建");filter="全部";load();});
    }
}
