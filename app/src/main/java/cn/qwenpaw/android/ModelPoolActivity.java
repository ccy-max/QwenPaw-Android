package cn.qwenpaw.android;

import android.graphics.Typeface;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * The model pool for one provider: which of its models the agent may use.
 *
 * <p>Some providers expose hundreds of models, so the list is paged and the "selected" set is
 * fetched separately ({@code tab=selected}) because the paged cards do not carry a selection flag.
 */
public final class ModelPoolActivity extends ManagementActivity {
    private static final int PAGE=100;
    private String provider="";
    private JSONArray models=new JSONArray();
    private java.util.Set<String> selected=new java.util.HashSet<>();
    private int total=0;
    private int selectedCount=0;
    /** Which model the agent is actually using; shown so the row can say "当前正在使用". */
    private String activeProvider="",activeModel="";
    /** Deployment templates the provider publishes; empty when it has none. */
    private JSONArray templates=new JSONArray();
    private boolean hasMore=false;
    private String query="";
    private LinearLayout list;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if(account==null) return;
        provider=getIntent().getStringExtra("provider");
        String name=getIntent().getStringExtra("name");
        screen("模型池 · "+(name==null||name.isEmpty()?provider:name),false,()->load(0));
        if(provider==null||provider.isEmpty()){notice("缺少服务商","返回上一页重新进入。");return;}
        show();load(0);
    }

    @Override protected void onAgentChanged(){show();load(0);}

    private void load(int offset){
        // 池子可能有几百个模型，本地只拿到一页；搜索必须交给服务端，否则搜不到后面的模型。
        String base="/models/"+ApiClient.enc(provider)+"/pool";
        String search=query.isEmpty()?"":"&search="+ApiClient.enc(query);
        task(offset==0?"正在读取模型池…":"正在加载更多…",api->{
            JSONObject page=object(api.call("GET",base+"?tab=all&limit="+PAGE+"&offset="+offset+search,null));
            // The paged cards carry no selection flag, and the server caps limit at 100,
            // so the enabled set is collected page by page.
            JSONArray enabled=new JSONArray();
            for(int start=0;start<1000;start+=PAGE){
                JSONObject chosen=object(api.call("GET",base+"?tab=selected&limit="+PAGE+"&offset="+start,null));
                append(enabled,Json.array(chosen.opt("models")));
                if(Json.array(chosen.opt("models")).length()<PAGE) break;
            }
            JSONArray all=array(api.call("GET","/models/model-templates",null));
            JSONArray mine=new JSONArray();
            for(int i=0;i<all.length();i++){
                JSONObject t=Json.object(all.opt(i));
                if(!provider.equals(Json.str(t,"provider_id"))) continue;
                mine.put(t);
            }
            JSONObject slot=object(api.call("GET","/models/active?scope=effective&agent_id="+ApiClient.enc(api.agent),null));
            JSONObject live=Json.object(slot.opt("active_llm"));
            return Json.obj("page",page,"selected",enabled,"live",live,"templates",mine);
        },data->{
            JSONObject page=Json.object(data.opt("page"));
            JSONArray rows=Json.array(page.opt("models"));
            if(offset==0){models=new JSONArray();selected=new java.util.HashSet<>();}
            append(models,rows);
            JSONArray chosen=Json.array(data.opt("selected"));
            for(int i=0;i<chosen.length();i++){JSONObject m=Json.object(chosen.opt(i));selected.add(Json.str(m,"id"));}
            total=page.optInt("total",models.length());
            selectedCount=page.optInt("selected_count",selected.size());
            templates=Json.array(data.opt("templates"));
            JSONObject live=Json.object(data.opt("live"));
            activeProvider=Json.str(live,"provider_id");activeModel=Json.str(live,"model");
            hasMore=models.length()<total;
            show();
        });
    }

    /** org.json throws checked exceptions on every accessor, so copying stays in one guarded place. */
    private static void append(JSONArray target,JSONArray rows){
        for(int i=0;i<rows.length();i++){
            try{target.put(rows.get(i));}catch(org.json.JSONException ignored){}
        }
    }

    private void show(){
        body.removeAllViews();
        LinearLayout card=ui.column();ui.padding(card,0,2);body.addView(card);
        TextView counts=ui.heading("已启用 "+selectedCount+" / 共 "+total,16);
        card.addView(counts);ui.gap(card,4);
        summary(card,"勾选的模型才会出现在对话的模型选择里。未启用的模型仍可保留在池中。");

        LinearLayout bulk=ui.row();
        bulk.addView(ui.link("+ 添加模型",Ui.ACCENT,v->addModel()));
        bulk.addView(new android.view.View(this),new LinearLayout.LayoutParams(0,1,1));
        bulk.addView(ui.link("全部启用",Ui.ACCENT,v->confirm("启用全部模型？",
            "将把这个服务商的 "+total+" 个模型全部加入可用池。",()->selectAll(true))));
        bulk.addView(ui.link("全部停用",Ui.DANGER,v->confirm("停用全部模型？",
            "当前选中的 "+selected.size()+" 个模型都会从可用池移除。",()->selectAll(false))));
        card.addView(bulk);

        android.widget.EditText search=searchField(body,"搜索模型名称或 ID",query);
        android.os.Handler handler=new android.os.Handler(android.os.Looper.getMainLooper());
        Runnable[] pending={null};
        search.addTextChangedListener(new android.text.TextWatcher(){
            public void onTextChanged(CharSequence s,int a,int b,int c){
                query=s.toString().trim();
                if(pending[0]!=null) handler.removeCallbacks(pending[0]);
                pending[0]=()->{if(!busy)load(0);};
                handler.postDelayed(pending[0],350);
            }
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(android.text.Editable s){}
        });

        list=ui.column();body.addView(list);
        render();

        if(hasMore){
            body.addView(ui.outlineButton("加载更多（已显示 "+models.length()+" / "+total+"）","down",
                v->load(models.length())),new LinearLayout.LayoutParams(-1,-2));
        }
    }

    private void render(){
        if(list==null) return;
        list.removeAllViews();
        int shown=0;
        for(int i=0;i<models.length();i++){row(Json.object(models.opt(i)));shown++;}
        if(shown==0){
            TextView empty=ui.text(models.length()==0
                ?(query.isEmpty()?"这个服务商还没有模型，先「发现模型」同步一次。":"没有匹配的模型。")
                :"没有匹配的模型。",13,Ui.MUTED);
            ui.padding(empty,8,20);list.addView(empty);
        }
    }

    private void row(JSONObject m){
        String id=Json.str(m,"id");
        boolean on=selected.contains(id);
        LinearLayout box=ui.column();ui.padding(box,12,10);
        box.setBackground(ui.shape(Ui.WHITE,12,Ui.LINE));ui.gap(box,6);

        LinearLayout top=ui.row();
        TextView name=ui.text(Json.str(m,"name",id),13,Ui.INK);
        name.setMaxLines(2);name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        top.addView(name,new LinearLayout.LayoutParams(0,-2,1));
        top.addView(ui.compactPill(on?"已启用":"未启用",on?Ui.SUCCESS_BG:Ui.SOFT,on?Ui.SUCCESS:Ui.MUTED,
            v->setSelected(id,!on)),new LinearLayout.LayoutParams(-2,ui.dp(48)));
        box.addView(top);

        TextView sid=ui.text(id,11,Ui.MUTED);sid.setTypeface(Typeface.MONOSPACE);sid.setMaxLines(1);
        sid.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);box.addView(sid);ui.gap(box,2);

        // 「更多」与能力标签同排，避免每张卡片底部空出一整行。
        String caps=caps(m);
        LinearLayout foot=ui.row();
        TextView c=ui.text(caps,11,Ui.MUTED);
        foot.addView(c,new LinearLayout.LayoutParams(0,-2,1));
        foot.addView(ui.link("更多",Ui.ACCENT,v->more(m,on)));
        box.addView(foot);

        list.addView(box);ui.gap(list,6);
    }

    /** Capability + availability summary; only says what the server actually reports. */
    static String caps(JSONObject m){
        StringBuilder b=new StringBuilder();
        if(m.optBoolean("supports_image")) b.append("图像");
        if(m.optBoolean("supports_audio")) b.append(b.length()>0?" · 音频":"音频");
        if(m.optBoolean("supports_video")) b.append(b.length()>0?" · 视频":"视频");
        if(m.optBoolean("supports_tool_calling")) b.append(b.length()>0?" · 工具":"工具");
        if(m.optBoolean("is_free")) b.append(b.length()>0?" · 免费":"免费");
        String status=Json.str(m,"availability_status");
        if(!status.isEmpty()&&!"verified".equals(status)&&!"unverified".equals(status)){
            b.append(b.length()>0?" · ":"与").append(availability(status));
        }
        return b.toString();
    }

    static String availability(String status){
        return switch(status==null?"":status){
            case "unavailable"->"不可用";case "degraded"->"不稳定";
            case "available","verified"->"可用";case "unverified"->"未验证";
            case "permission_denied"->"无权限";case "not_found"->"不存在";
            case "unknown"->"未知";
            default->status;
        };
    }

    private void more(JSONObject m,boolean on){
        String id=Json.str(m,"id");
        LinearLayout box=ui.column();ui.padding(box,20,8);
        androidx.appcompat.app.AlertDialog sheet=new MaterialAlertDialogBuilder(this)
            .setTitle("模型操作").setView(box).setNegativeButton("关闭",null).create();

        TextView name=ui.text(Json.str(m,"name",id),14,Ui.INK);name.setTypeface(Typeface.MONOSPACE);
        box.addView(name);ui.gap(box,10);
        boolean active=id.equals(activeModel)&&provider.equals(activeProvider);
        box.addView(ui.outlineButton(active?"当前默认模型":"设为默认模型",null,v->{sheet.dismiss();useAsCurrent(id);}),
            new LinearLayout.LayoutParams(-1,-2));
        ui.gap(box,8);
        box.addView(ui.outlineButton("测试这个模型",null,v->testModel(id)),
            new LinearLayout.LayoutParams(-1,-2));
        ui.gap(box,8);
        box.addView(ui.outlineButton("高级参数（上下文长度、能力）",null,v->editConfig(m)),
            new LinearLayout.LayoutParams(-1,-2));
        ui.gap(box,8);
        box.addView(ui.outlineButton("思考强度（"+thinkingSummary(m)+"）",null,v->{sheet.dismiss();editThinking(m);}),
            new LinearLayout.LayoutParams(-1,-2));
        ui.gap(box,8);
        box.addView(ui.outlineButton("探测多模态能力",null,v->probe(id)),
            new LinearLayout.LayoutParams(-1,-2));
        ui.gap(box,8);
        box.addView(ui.outlineButton("隐藏（从列表移除，稍后可恢复）",null,v->{sheet.dismiss();setHidden(id,true);}),
            new LinearLayout.LayoutParams(-1,-2));
        ui.gap(box,8);
        box.addView(ui.outlineButton("删除这个模型部署",null,v->{sheet.dismiss();confirm("删除模型部署？",
            "「"+id+"」会从该服务商移除，可用池也会同步更新。",()->remove(id));}),
            new LinearLayout.LayoutParams(-1,-2));
        sheet.show();
    }

    /** Writes the agent-scoped selection the chat composer reads, so both entry points agree. */
    private void useAsCurrent(String modelId){
        JSONObject body=Json.obj("provider_id",provider,"model",modelId,"model_type","chat",
            "scope","agent","agent_id",agent);
        task("正在设置默认模型…",api->api.call("PUT","/models/active",body),
            r->{toast("已设为默认模型（已打开的对话仍用各自的模型）");load(0);});
    }

    private void testModel(String modelId){
        task("正在测试模型…",
            api->object(api.call("POST","/models/"+ApiClient.enc(provider)+"/models/test",Json.obj("model_id",modelId))),
            r->notice("模型测试",ModelsActivity.describeTest(r)));
    }

    /** Human summary used both in the model-operation row and as the selected state. */
    static String thinkingSummary(JSONObject m){
        JSONObject control=Json.object(m.opt("thinking_control"));
        String kind=control.optString("kind");
        if(kind.equals("effort")){
            if(m.optBoolean("thinking_enabled",true)==false&&control.optBoolean("supports_off"))return "已关闭";
            String effort=Json.str(m,"reasoning_effort");
            return effort.isEmpty()?"跟随默认":ThinkingOptions.label(effort);
        }
        if(kind.equals("budget")){
            if(m.optBoolean("thinking_enabled",true)==false&&control.optBoolean("supports_off"))return "已关闭";
            int budget=m.optInt("thinking_budget",0);
            return budget>0?budget+" tokens":"跟随默认";
        }
        // Models without a declared control still get a generic effort selector.
        if(m.optBoolean("thinking_enabled",true)==false)return "已关闭";
        String effort=Json.str(m,"reasoning_effort");
        return effort.isEmpty()?"跟随默认":ThinkingOptions.label(effort);
    }

    /** Generic effort declaration for models whose pool entry omits thinking_control. */
    private static JSONObject defaultEffortControl(){
        JSONObject c=Json.obj();Json.put(c,"kind","effort");
        Json.put(c,"efforts",Json.arr("minimal","low","medium","high","xhigh","max"));
        Json.put(c,"supports_off",true);return c;
    }

    /** Effort (low/high/max) or budget (tokens) selector, matching the model's declared control. */
    private void editThinking(JSONObject m){
        String id=Json.str(m,"id");
        JSONObject control=Json.object(m.opt("thinking_control"));
        String kind=control.optString("kind");
        if(!kind.equals("effort")&&!kind.equals("budget")){control=defaultEffortControl();kind="effort";}
        LinearLayout box=ui.column();ui.padding(box,20,8);
        TextView title=ui.text(Json.str(m,"name",id),13,Ui.INK);title.setTypeface(Typeface.MONOSPACE);box.addView(title);
        ui.gap(box,6);
        androidx.appcompat.app.AlertDialog[] dialog={null};
        if(kind.equals("effort")){
            box.addView(ui.text("选择这个模型每次调用时的推理强度。跟随默认表示不覆盖模型自身设置。",12,Ui.MUTED));
            ui.gap(box,8);
            java.util.List<String> levels=new java.util.ArrayList<>();levels.add("inherit");
            if(control.optBoolean("supports_off"))levels.add("off");
            JSONArray efforts=Json.array(control.opt("efforts"));
            for(int i=0;i<efforts.length();i++){String level=efforts.optString(i);if(!level.isEmpty()&&!levels.contains(level))levels.add(level);}
            String selected=m.optBoolean("thinking_enabled",true)==false&&control.optBoolean("supports_off")?"off":
                (Json.str(m,"reasoning_effort").isEmpty()?"inherit":Json.str(m,"reasoning_effort"));
            for(String level:levels){
                String label=level.equals("inherit")?"跟随默认":ThinkingOptions.label(level);
                boolean chosen=level.equals(selected);
                LinearLayout option=ui.row();option.setPadding(14,ui.dp(10),14,ui.dp(10));
                option.setBackground(ui.shape(chosen?Ui.TINT:Ui.WHITE,12,chosen?Ui.ACCENT:Ui.LINE));
                TextView text=ui.text(label,14,chosen?Ui.ACCENT:Ui.INK);
                option.addView(text,new LinearLayout.LayoutParams(0,-2,1));
                if(chosen){TextView check=ui.text("✓",15,Ui.ACCENT);option.addView(check);}
                option.setOnClickListener(v->{dialog[0].dismiss();saveThinking(m,level,null);});
                box.addView(option,new LinearLayout.LayoutParams(-1,-2));ui.gap(box,4);
            }
        }else{
            int min=control.optInt("budget_min",1),max=control.optInt("budget_max",81920);
            box.addView(ui.text("思考预算（tokens），范围 "+min+" – "+max+"。跟随默认表示不覆盖模型自身设置。",12,Ui.MUTED));
            ui.gap(box,8);
            android.widget.EditText tokens=new android.widget.EditText(this);
            tokens.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);tokens.setHint("例如 4096");
            int budget=m.optInt("thinking_budget",0);if(budget>0)tokens.setText(String.valueOf(budget));
            tokens.setTextSize(14);ui.padding(tokens,12,10);tokens.setBackground(ui.shape(Ui.BG,10,Ui.LINE));
            box.addView(tokens);ui.gap(box,8);
            MaterialButton save=ui.outlineButton("保存",null,v->{
                String raw=tokens.getText().toString().trim();
                if(raw.isEmpty()){notice("请输入预算","留空可点「跟随默认」。");return;}
                int value;
                try{value=Integer.parseInt(raw);}catch(Exception e){notice("预算格式不正确","请输入整数 tokens。");return;}
                if(value<min||value>max){notice("预算超出范围","请在 "+min+" – "+max+" 之间。");return;}
                dialog[0].dismiss();saveThinking(m,"inherit",value);
            });
            box.addView(save,new LinearLayout.LayoutParams(-1,-2));ui.gap(box,6);
            box.addView(ui.outlineButton("跟随默认",null,v->{dialog[0].dismiss();saveThinking(m,"inherit",null);}),new LinearLayout.LayoutParams(-1,-2));ui.gap(box,6);
            if(control.optBoolean("supports_off"))box.addView(ui.outlineButton("关闭思考",null,v->{dialog[0].dismiss();saveThinking(m,"off",null);}),new LinearLayout.LayoutParams(-1,-2));
        }
        android.widget.ScrollView scroll=new android.widget.ScrollView(this);scroll.setFillViewport(true);scroll.addView(box);
        android.widget.FrameLayout holder=new android.widget.FrameLayout(this);
        holder.addView(scroll,new android.widget.FrameLayout.LayoutParams(-1,ui.dp(360)));
        dialog[0]=new MaterialAlertDialogBuilder(this).setTitle("思考强度").setView(holder).setNegativeButton("取消",null).create();
        dialog[0].show();
    }

    private void saveThinking(JSONObject m,String level,Integer budget){
        JSONObject body=Json.obj();
        if("inherit".equals(level)){
            Json.put(body,"reasoning_effort",JSONObject.NULL);Json.put(body,"thinking_budget",JSONObject.NULL);Json.put(body,"thinking_enabled",JSONObject.NULL);
        }else if("off".equals(level)){
            Json.put(body,"reasoning_effort",JSONObject.NULL);Json.put(body,"thinking_budget",JSONObject.NULL);Json.put(body,"thinking_enabled",false);
        }else if(budget!=null){
            Json.put(body,"reasoning_effort",JSONObject.NULL);Json.put(body,"thinking_budget",budget);Json.put(body,"thinking_enabled",true);
        }else{
            Json.put(body,"reasoning_effort",level);Json.put(body,"thinking_budget",JSONObject.NULL);Json.put(body,"thinking_enabled",true);
        }
        String id=Json.str(m,"id");
        task("正在保存思考强度…",
            api->api.call("PUT","/models/"+ApiClient.enc(provider)+"/models/"+ApiClient.enc(id)+"/config",body),
            r->{toast("已更新思考强度");load(0);});
    }

    /**
     * Per-model overrides. Every field is optional server-side, so this sends only what this screen
     * can set and leaves generate kwargs to the desktop console.
     */
    private void editConfig(JSONObject m){
        String id=Json.str(m,"id");
        LinearLayout form=ui.column();ui.padding(form,20,8);

        form.addView(ui.text("上下文上限（tokens，留空表示自动）",12,Ui.MUTED));ui.gap(form,6);
        android.widget.EditText limit=new android.widget.EditText(this);
        limit.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        int configured=m.optInt("max_input_length_configured",0);
        if(configured>0) limit.setText(String.valueOf(configured));
        limit.setHint("自动");
        limit.setTextSize(14);ui.padding(limit,12,10);limit.setBackground(ui.shape(Ui.BG,10,Ui.LINE));
        form.addView(limit);ui.gap(form,10);

        String[] keys={"supports_image","supports_video","supports_audio","supports_tool_calling"};
        String[] names={"支持图像输入","支持视频输入","支持音频输入","支持工具调用"};
        android.widget.CheckBox[] boxes=new android.widget.CheckBox[keys.length];
        for(int i=0;i<keys.length;i++){
            android.widget.CheckBox c=new android.widget.CheckBox(this);
            c.setText(names[i]);c.setTextSize(13);c.setTextColor(Ui.INK);
            c.setChecked(m.optBoolean(keys[i],false));
            boxes[i]=c;form.addView(c);
        }

        new MaterialAlertDialogBuilder(this)
            .setTitle("高级参数")
            .setView(new android.widget.ScrollView(this){{setFillViewport(true);addView(form);}})
            .setNegativeButton("取消",null)
            .setPositiveButton("保存",(d,w)->{
                JSONObject body=Json.obj();
                String raw=limit.getText().toString().trim();
                if(!raw.isEmpty()) Json.put(body,"max_input_length",Integer.parseInt(raw));
                for(int i=0;i<keys.length;i++) Json.put(body,keys[i],boxes[i].isChecked());
                task("正在保存模型参数…",
                    api->api.call("PUT","/models/"+ApiClient.enc(provider)+"/models/"+ApiClient.enc(id)+"/config",body),
                    r->{toast("已保存");load(0);});
            })
            .show();
    }

    private interface TemplatePick{void accept(JSONObject template);}

    private void pickTemplate(TemplatePick pick){
        LinearLayout box=ui.column();ui.padding(box,20,8);
        android.widget.ScrollView scroll=new android.widget.ScrollView(this);
        LinearLayout rows=ui.column();scroll.addView(rows);
        box.addView(scroll,new LinearLayout.LayoutParams(-1,ui.dp(320)));
        androidx.appcompat.app.AlertDialog alert=new MaterialAlertDialogBuilder(this)
            .setTitle("从模板选择").setView(box).setNegativeButton("关闭",null).create();
        for(int i=0;i<templates.length();i++){
            JSONObject t=Json.object(templates.opt(i));
            String label=Json.str(t,"name",Json.str(t,"model_id"));
            rows.addView(ui.outlineButton(label,Json.str(t,"model_id"),v->{pick.accept(t);alert.dismiss();}),
                new LinearLayout.LayoutParams(-1,-2));
            ui.gap(rows,6);
        }
        alert.show();
    }

    private void probe(String id){
        task("正在探测多模态能力…",
            api->object(api.call("POST","/models/"+ApiClient.enc(provider)+"/models/"+ApiClient.enc(id)+"/probe-multimodal",null)),
            r->{notice("探测结果",ModelsActivity.describeTest(r));load(0);});
    }

    /** Register a model the provider's own discovery does not list. */
    private void addModel(){
        LinearLayout form=ui.column();ui.padding(form,20,8);
        android.widget.EditText id=new android.widget.EditText(this);
        id.setHint("模型 ID，例如 vendor/model-name");id.setSingleLine(true);
        android.widget.EditText name=new android.widget.EditText(this);
        name.setHint("显示名称");name.setSingleLine(true);
        for(android.widget.EditText e:new android.widget.EditText[]{id,name}){
            e.setTextSize(14);ui.padding(e,12,10);e.setBackground(ui.shape(Ui.BG,10,Ui.LINE));
            e.setContentDescription(e.getHint());form.addView(e);ui.gap(form,10);
        }
        JSONObject[] chosen={null};
        TextView tpl=ui.text(templates.length()==0?"该服务商没有模板，直接填 ID":"可选模板 "+templates.length()+" 个",11,Ui.MUTED);
        form.addView(tpl);
        if(templates.length()>0){
            form.addView(ui.link("从模板选择",Ui.ACCENT,v->pickTemplate(picked->{
                chosen[0]=picked;
                String mid=Json.str(picked,"model_id",Json.str(picked,"id"));
                id.setText(mid);name.setText(Json.str(picked,"name",mid));
                tpl.setText("模板："+Json.str(picked,"name",mid));
            })));
        }
        ui.gap(form,10);
        android.widget.CheckBox free=new android.widget.CheckBox(this);
        free.setText("免费模型");free.setTextSize(13);free.setTextColor(Ui.INK);form.addView(free);
        android.widget.CheckBox image=new android.widget.CheckBox(this);
        image.setText("支持图像");image.setTextSize(13);image.setTextColor(Ui.INK);form.addView(image);

        new MaterialAlertDialogBuilder(this)
            .setTitle("添加模型")
            .setView(new android.widget.ScrollView(this){{setFillViewport(true);addView(form);}})
            .setNegativeButton("取消",null)
            .setPositiveButton("添加",(d,w)->{
                String mid=id.getText().toString().trim();
                if(mid.isEmpty()){notice("缺少模型 ID","模型 ID 是该服务商实际调用的名称。");return;}
                String mname=name.getText().toString().trim();
                JSONObject body=Json.obj("id",mid,"name",mname.isEmpty()?mid:mname,
                    "model_type","chat","is_free",free.isChecked(),
                    "supports_image",image.isChecked());
                if(chosen[0]!=null) Json.put(body,"template_id",Json.str(chosen[0],"id"));
                task("正在添加模型…",
                    api->api.call("POST","/models/"+ApiClient.enc(provider)+"/models",body),
                    r->{toast("已添加");load(0);});
            })
            .show();
    }

    private void setSelected(String id,boolean selected){
        task(selected?"正在启用模型…":"正在停用模型…",
            api->api.call("PUT","/models/"+ApiClient.enc(provider)+"/models/"+ApiClient.enc(id)+"/pool",
                Json.obj("selected",selected)),
            r->load(0));
    }

    private void setHidden(String id,boolean hidden){
        task("正在更新可见性…",
            api->api.call("PUT","/models/"+ApiClient.enc(provider)+"/models/"+ApiClient.enc(id)+"/visibility",
                Json.obj("hidden",hidden)),
            r->{toast(hidden?"已隐藏":"已恢复");load(0);});
    }

    private void remove(String id){
        task("正在删除模型…",
            api->api.call("DELETE","/models/"+ApiClient.enc(provider)+"/models/"+ApiClient.enc(id),null),
            r->{toast("已删除");load(0);});
    }

    private void selectAll(boolean on){
        task(on?"正在启用全部…":"正在停用全部…",
            api->api.call("PUT","/models/"+ApiClient.enc(provider)+"/pool/selection",Json.obj("selected",on)),
            r->{toast(on?"已全部启用":"已全部停用");load(0);});
    }
}
