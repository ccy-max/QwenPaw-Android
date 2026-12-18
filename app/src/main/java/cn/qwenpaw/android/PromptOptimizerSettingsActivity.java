package cn.qwenpaw.android;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.*;
import android.widget.*;
import androidx.appcompat.widget.AppCompatEditText;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.switchmaterial.SwitchMaterial;
import org.json.*;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Prompt optimizer configuration: default template, templates, variables and optimizer settings. */
public final class PromptOptimizerSettingsActivity extends ManagementActivity {
    private static final int REQ_EXPORT=2101,REQ_IMPORT=2102;
    private static final String[] BUILTIN_VARS={"originalPrompt","userQuestion","currentPrompt","iterateInput","lastOptimizedPrompt","conversationContext","toolsContext","projectContext"};
    private static final String[] BUILTIN_LABELS={"原始提示词","用户问题","当前提示词","本轮迭代输入","上次优化结果","会话上下文","可用工具","项目信息"};
    private static final String[] CATEGORIES={"全部","通用","编程","写作","数据分析","翻译"};

    private AppPrefs prefs;
    private JSONArray templates=new JSONArray(),variables=new JSONArray(),models=new JSONArray();
    private JSONObject settings=new JSONObject(),pluginInfo=new JSONObject();
    private String query="",category="全部",defaultTemplateId="",selectedModelId="";

    // Settings widgets
    private MaterialButton modelButton,unitButton;
    private SwitchMaterial includeContextSwitch,prioritySwitch,projectSwitch,markerSwitch;
    private EditText roundsField,headBField,middleBField,tailBField;
    private CheckBox headCheck,middleCheck,tailCheck;
    private String truncUnit="char";
    // Template list
    private LinearLayout templateListBox;
    private final List<MaterialButton> categoryButtons=new ArrayList<>();
    private String pendingExport="";

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        if(account==null)return;
        prefs=((PawApplication)getApplication()).appPrefs;
        defaultTemplateId=prefs.promptOptimizerTemplate();
        screen("提示词优化",false,()->load());
        load();
    }
    @Override protected void onAgentChanged(){load();}

    private void load(){
        body.removeAllViews();body.addView(ui.text("正在加载提示词优化配置…",13,Ui.MUTED));
        task("正在读取提示词优化配置…",api->{
            PromptOptimizerClient client=new PromptOptimizerClient(api);
            JSONArray t=client.templates();
            JSONObject s=client.settings();
            JSONArray v=client.variables();
            JSONArray m=new JSONArray();
            try{m=client.models();}catch(Exception ignored){}
            JSONObject info=new JSONObject();
            try{info=client.pluginInfo();}catch(Exception ignored){}
            return Json.obj("templates",t,"settings",s,"variables",v,"models",m,"plugin",info);
        },r->{
            templates=r.optJSONArray("templates");if(templates==null)templates=new JSONArray();
            variables=r.optJSONArray("variables");if(variables==null)variables=new JSONArray();
            models=r.optJSONArray("models");if(models==null)models=new JSONArray();
            settings=r.optJSONObject("settings");if(settings==null)settings=new JSONObject();
            pluginInfo=r.optJSONObject("plugin");if(pluginInfo==null)pluginInfo=new JSONObject();
            selectedModelId=Json.str(settings,"model_id","");
            render();
        },e->{
            status.setVisibility(View.GONE);
            body.removeAllViews();
            TextView err=ui.text(PromptOptimizerClient.friendlyError(e),13,Ui.DANGER);err.setLineSpacing(ui.dp(3),1);body.addView(err);ui.gap(body,12);
            MaterialButton retry=ui.outlineButton("重试","loop",v->load());body.addView(retry,new LinearLayout.LayoutParams(-1,ui.dp(44)));
        });
    }

    private void render(){
        body.removeAllViews();
        renderIntro();
        renderDefaultTemplate();
        renderSettings();
        renderTemplates();
        renderVariables();
    }

    private void renderIntro(){
        LinearLayout c=card(body);
        String version=PluginCatalog.version(pluginInfo);
        boolean found=pluginInfo.length()>0;
        boolean enabled=found&&pluginInfo.optBoolean("enabled",true);
        LinearLayout head=ui.row();head.addView(ui.heading("提示词增强",16),new LinearLayout.LayoutParams(0,-2,1));
        TextView badge=ui.text(!found?"未检测到插件":enabled?"已启用":"已禁用",11,enabled?Ui.ACCENT:Ui.MUTED);
        badge.setBackground(ui.shape(enabled?Ui.TINT:Ui.SOFT,9,0));badge.setPadding(ui.dp(7),ui.dp(2),ui.dp(7),ui.dp(2));head.addView(badge);c.addView(head);
        ui.gap(c,5);
        if(found&&!version.isEmpty())
            c.addView(ui.text("v"+version+" · 配置保存在服务端，与 PC 端实时共享",11,Ui.MUTED));
        else c.addView(ui.text("模板、变量与设置保存在服务端；PC 端与 Android 共用同一份配置。",11,Ui.MUTED));
        if(!found){
            ui.gap(c,8);
            MaterialButton manage=ui.outlineButton("打开插件管理","plug",v->startActivity(new Intent(this,PluginsActivity.class)));
            c.addView(manage,new LinearLayout.LayoutParams(-1,ui.dp(40)));
        }
    }

    private String resolvedDefaultId(){return PromptOptimizerClient.resolveDefaultTemplateId(templates,defaultTemplateId);}
    private String templateName(String id){
        JSONObject t=PromptOptimizerClient.findTemplate(templates,id);
        return t==null?"":Json.str(t,"name",id);
    }

    private void renderDefaultTemplate(){
        LinearLayout c=card(body);
        c.addView(ui.heading("聊天页默认优化模板",16));
        ui.gap(c,4);
        c.addView(ui.text("聊天页只有一个「优化」按钮，点击时使用这里选择的模板。未指定时自动使用模板列表第一个。",11,Ui.MUTED));
        ui.gap(c,10);
        String id=resolvedDefaultId(),name=templateName(id);
        MaterialButton pick=ui.outlineButton(name.isEmpty()?"暂无可用模板":name+"","chevronDown",v->pickDefaultTemplate());
        pick.setCornerRadius(ui.dp(14));c.addView(pick,new LinearLayout.LayoutParams(-1,ui.dp(42)));
        if(name.isEmpty())c.addView(ui.text("模板列表为空，请先在下方新建模板。",11,Ui.MUTED));
    }

    private void pickDefaultTemplate(){
        if(templates.length()==0){toast("暂无可用模板");return;}
        List<String> labels=new ArrayList<>();labels.add("自动（模板列表第一个）");
        for(int i=0;i<templates.length();i++){
            JSONObject t=templates.optJSONObject(i);if(t==null)continue;
            String id=Json.str(t,"id");labels.add(Json.str(t,"name",id)+" · "+categoryLabel(Json.str(t,"category","general")));
        }
        new MaterialAlertDialogBuilder(this).setTitle("聊天页默认优化模板")
            .setSingleChoiceItems(labels.toArray(new String[0]),-1,(d,which)->{
                d.dismiss();
                if(which==0){prefs.promptOptimizerTemplate("");defaultTemplateId="";}
                else{
                    int idx=which-1,turn=-1;String chosen="";
                    for(int i=0;i<templates.length();i++){JSONObject t=templates.optJSONObject(i);if(t==null)continue;turn++;if(turn==idx){chosen=Json.str(t,"id");break;}}
                    prefs.promptOptimizerTemplate(chosen);defaultTemplateId=chosen;
                }
                render();
            }).setNegativeButton("取消",null).show();
    }

    private static String categoryLabel(String code){
        return switch(code){
            case "general" -> "通用";case "coding" -> "编程";case "writing" -> "写作";
            case "analysis","data" -> "数据分析";case "translation" -> "翻译";default -> code.isEmpty()?"通用":code;
        };
    }
    private static String categoryCode(String label){
        return switch(label){
            case "编程" -> "coding";case "写作" -> "writing";case "数据分析" -> "analysis";case "翻译" -> "translation";default -> "general";
        };
    }

    private SwitchMaterial switchRow(LinearLayout parent,String label,String sub,boolean checked){
        LinearLayout row=ui.row();row.setPadding(0,ui.dp(7),0,ui.dp(7));
        LinearLayout words=ui.column();words.addView(ui.text(label,13,Ui.INK));if(sub!=null&&!sub.isEmpty())words.addView(ui.text(sub,11,Ui.MUTED));
        row.addView(words,new LinearLayout.LayoutParams(0,-2,1));
        SwitchMaterial sw=new SwitchMaterial(this);
        sw.setThumbTintList(new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},new int[]{0xffffffff,Ui.MUTED}));
        sw.setTrackTintList(new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},new int[]{Ui.ACCENT,Ui.LINE}));
        sw.setChecked(checked);row.addView(sw);parent.addView(row);return sw;
    }
    private EditText numberField(LinearLayout parent,String label,int value){
        LinearLayout row=ui.row();row.setPadding(0,ui.dp(6),0,ui.dp(6));
        row.addView(ui.text(label,13,Ui.INK),new LinearLayout.LayoutParams(0,-2,1));
        EditText e=new AppCompatEditText(this);e.setTextSize(13);e.setTextColor(Ui.INK);e.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);e.setInputType(InputType.TYPE_CLASS_NUMBER);e.setText(String.valueOf(value));e.setSingleLine(true);e.setSaveEnabled(false);
        e.setBackground(ui.shape(Ui.SURFACE,12,Ui.LINE));ui.padding(e,10,8);row.addView(e,new LinearLayout.LayoutParams(ui.dp(86),ui.dp(38)));ui.gap(row,8);
        parent.addView(row);return e;
    }
    private int intValue(EditText e,int fallback){try{return Integer.parseInt(e.getText().toString().trim());}catch(Exception ignored){return fallback;}}

    private void renderSettings(){
        LinearLayout c=card(body);
        c.addView(ui.heading("优化设置",16));ui.gap(c,6);
        c.addView(ui.text("聊天页点击优化按钮时读取的模型、上下文与设置优先级。",11,Ui.MUTED));
        ui.gap(c,8);
        LinearLayout modelRow=ui.row();modelRow.setPadding(0,ui.dp(4),0,ui.dp(4));
        modelRow.addView(ui.text("默认模型",13,Ui.INK),new LinearLayout.LayoutParams(0,-2,1));
        modelButton=ui.outlineButton(modelLabel(selectedModelId),"chevronDown",v->pickModel(selectedModelId(),id->{selectedModelId=id;modelButton.setText(modelLabel(id));}));
        modelButton.setCornerRadius(ui.dp(14));modelButton.setTextSize(12);modelRow.addView(modelButton,new LinearLayout.LayoutParams(-2,ui.dp(38)));
        c.addView(modelRow);
        includeContextSwitch=switchRow(c,"注入会话上下文","把最近的对话消息加入优化请求",settings.optBoolean("include_context",false));
        LinearLayout roundsRow=ui.row();roundsRow.setPadding(0,ui.dp(2),0,ui.dp(6));
        roundsRow.addView(ui.text("上下文轮数",13,Ui.INK),new LinearLayout.LayoutParams(0,-2,1));
        roundsField=new AppCompatEditText(this);roundsField.setTextSize(13);roundsField.setTextColor(Ui.INK);roundsField.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);roundsField.setInputType(InputType.TYPE_CLASS_NUMBER);roundsField.setText(String.valueOf(settings.optInt("context_rounds",5)));roundsField.setSingleLine(true);roundsField.setSaveEnabled(false);roundsField.setBackground(ui.shape(Ui.SURFACE,12,Ui.LINE));ui.padding(roundsField,10,8);
        roundsRow.addView(roundsField,new LinearLayout.LayoutParams(ui.dp(86),ui.dp(38)));c.addView(roundsRow);
        projectSwitch=switchRow(c,"注入项目信息","把当前工作区项目结构加入优化上下文",settings.optBoolean("include_project",true));
        prioritySwitch=switchRow(c,"设置优先于模板","用本页设置覆盖模板内的模型/上下文参数",settings.optBoolean("settings_priority",true));
        ui.gap(c,6);
        c.addView(ui.text("上下文截取",12,Ui.MUTED));
        LinearLayout truncRow=ui.row();truncRow.setGravity(Gravity.CENTER_VERTICAL);
        headCheck=new CheckBox(this);headCheck.setText("头部");headCheck.setTextSize(12);headCheck.setTextColor(Ui.INK);headCheck.setChecked(settings.optBoolean("ctx_trunc_head",true));truncRow.addView(headCheck);
        middleCheck=new CheckBox(this);middleCheck.setText("中部");middleCheck.setTextSize(12);middleCheck.setTextColor(Ui.INK);middleCheck.setChecked(settings.optBoolean("ctx_trunc_middle",false));truncRow.addView(middleCheck);
        tailCheck=new CheckBox(this);tailCheck.setText("尾部");tailCheck.setTextSize(12);tailCheck.setTextColor(Ui.INK);tailCheck.setChecked(settings.optBoolean("ctx_trunc_tail",true));truncRow.addView(tailCheck);
        c.addView(truncRow);
        headBField=numberField(c,"头部预算",settings.optInt("ctx_trunc_head_b",500));
        middleBField=numberField(c,"中部预算",settings.optInt("ctx_trunc_middle_b",1000));
        tailBField=numberField(c,"尾部预算",settings.optInt("ctx_trunc_tail_b",500));
        truncUnit=Json.str(settings,"ctx_trunc_unit","char");
        LinearLayout unitRow=ui.row();unitRow.setPadding(0,ui.dp(4),0,ui.dp(4));
        unitRow.addView(ui.text("预算单位",13,Ui.INK),new LinearLayout.LayoutParams(0,-2,1));
        unitButton=ui.outlineButton(unitLabel(truncUnit),"chevronDown",v->pickUnit());unitButton.setCornerRadius(ui.dp(14));unitButton.setTextSize(12);unitRow.addView(unitButton,new LinearLayout.LayoutParams(-2,ui.dp(38)));c.addView(unitRow);
        markerSwitch=switchRow(c,"截断提示标记","截取上下文时插入提示标记",settings.optBoolean("ctx_trunc_marker",true));
        ui.gap(c,10);
        MaterialButton save=ui.button("保存优化设置",null,true,v->saveSettings());
        c.addView(save,new LinearLayout.LayoutParams(-1,ui.dp(44)));
    }
    private String selectedModelId(){return selectedModelId==null?"":selectedModelId;}
    private String unitLabel(String u){return "token".equals(u)?"Token":"字符";}
    private void pickUnit(){
        String[] labels={"字符","Token"};
        new MaterialAlertDialogBuilder(this).setTitle("预算单位").setSingleChoiceItems(labels,"token".equals(truncUnit)?1:0,(d,w)->{d.dismiss();truncUnit=w==1?"token":"char";unitButton.setText(unitLabel(truncUnit));}).setNegativeButton("取消",null).show();
    }
    private String modelLabel(String id){
        if(id==null||id.isEmpty())return "默认（当前会话模型）";
        for(int i=0;i<models.length();i++){
            JSONObject m=models.optJSONObject(i);if(m==null)continue;
            if(id.equals(Json.str(m,"id"))){
                String name=Json.str(m,"name",id),provider=Json.str(m,"provider_name",Json.str(m,"provider",Json.str(m,"provider_id","")));
                return provider.isEmpty()?name:name+" · "+provider;
            }
        }
        return id;
    }
    private void pickModel(String current,java.util.function.Consumer<String> selected){
        ArrayList<String> ids=new ArrayList<>(),labels=new ArrayList<>();
        ids.add("");labels.add("默认（当前会话模型）");
        for(int i=0;i<models.length();i++){
            JSONObject m=models.optJSONObject(i);if(m==null)continue;
            String id=Json.str(m,"id");if(id.isEmpty())continue;
            String name=Json.str(m,"name",id),provider=Json.str(m,"provider_name",Json.str(m,"provider",Json.str(m,"provider_id","")));
            ids.add(id);labels.add(provider.isEmpty()?name:name+"\n"+provider);
        }
        LinearLayout box=ui.column();box.setPadding(ui.dp(16),ui.dp(4),ui.dp(16),0);
        EditText search=searchField(box,"搜索模型","");
        ListView list=new ListView(this);list.setDivider(null);list.setDividerHeight(ui.dp(2));list.setVerticalScrollBarEnabled(true);
        ArrayList<String> shownLabels=new ArrayList<>(labels);ArrayList<Integer> shownIdx=new ArrayList<>();for(int i=0;i<labels.size();i++)shownIdx.add(i);
        BaseAdapter adapter=new BaseAdapter(){
            public int getCount(){return shownLabels.size();}public Object getItem(int p){return shownLabels.get(p);}public long getItemId(int p){return p;}
            public View getView(int p,View convert,ViewGroup parent){
                String[] parts=shownLabels.get(p).split("\n",2);LinearLayout item=ui.column();item.setPadding(ui.dp(10),ui.dp(11),ui.dp(10),ui.dp(11));item.setBackground(ui.ripple(Ui.SURFACE,12));
                item.addView(ui.text(parts[0],13,Ui.INK));if(parts.length>1)item.addView(ui.text(parts[1],11,Ui.MUTED));return item;
            }
        };
        list.setAdapter(adapter);box.addView(list,new LinearLayout.LayoutParams(-1,ui.dp(360)));
        MaterialAlertDialogBuilder builder=new MaterialAlertDialogBuilder(this).setTitle("选择模型").setView(box).setNegativeButton("取消",null);
        androidx.appcompat.app.AlertDialog dialog=builder.create();
        search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int b,int c){}public void afterTextChanged(Editable e){}public void onTextChanged(CharSequence s,int a,int b,int c){
            shownLabels.clear();shownIdx.clear();String q=s.toString().toLowerCase(Locale.ROOT);
            for(int i=0;i<labels.size();i++)if(labels.get(i).toLowerCase(Locale.ROOT).contains(q)){shownLabels.add(labels.get(i));shownIdx.add(i);}
            adapter.notifyDataSetChanged();
        }});
        list.setOnItemClickListener((p,v,pos,id)->{dialog.dismiss();selected.accept(ids.get(shownIdx.get(pos)));});
        dialog.show();
    }

    private JSONObject buildSettings() throws Exception{
        return Json.obj(
            "model_id",selectedModelId(),
            "include_context",includeContextSwitch.isChecked(),
            "context_rounds",Math.max(1,Math.min(20,intValue(roundsField,5))),
            "include_project",projectSwitch.isChecked(),
            "settings_priority",prioritySwitch.isChecked(),
            "ctx_trunc_head",headCheck.isChecked(),"ctx_trunc_middle",middleCheck.isChecked(),"ctx_trunc_tail",tailCheck.isChecked(),
            "ctx_trunc_head_b",Math.max(0,intValue(headBField,500)),
            "ctx_trunc_middle_b",Math.max(0,intValue(middleBField,1000)),
            "ctx_trunc_tail_b",Math.max(0,intValue(tailBField,500)),
            "ctx_trunc_unit",truncUnit,"ctx_trunc_marker",markerSwitch.isChecked()
        );
    }
    private void saveSettings(){
        JSONObject body;
        try{body=buildSettings();}catch(Exception e){toast("设置数据无效");return;}
        task("正在保存优化设置…",api->new PromptOptimizerClient(api).saveSettings(body),r->{
            settings=r;toast("优化设置已保存");render();
        },e->{status.setVisibility(View.GONE);toast(PromptOptimizerClient.friendlyError(e));});
    }

    private void renderTemplates(){
        LinearLayout c=card(body);
        LinearLayout head=ui.row();
        head.addView(ui.heading("模板管理",16),new LinearLayout.LayoutParams(0,-2,1));
        head.addView(ui.text(templates.length()+" 个",11,Ui.MUTED));c.addView(head);ui.gap(c,8);
        LinearLayout actions=ui.row();
        MaterialButton add=ui.outlineButton("新建","plus",v->editTemplate(null));add.setCornerRadius(ui.dp(14));add.setTextSize(12);actions.addView(add,new LinearLayout.LayoutParams(0,ui.dp(40),1));
        ui.gapRow(actions,8);
        MaterialButton imp=ui.outlineButton("导入",null,v->pickImport());imp.setCornerRadius(ui.dp(14));imp.setTextSize(12);actions.addView(imp,new LinearLayout.LayoutParams(0,ui.dp(40),1));
        ui.gapRow(actions,8);
        MaterialButton exp=ui.outlineButton("导出",null,v->exportConfig());exp.setCornerRadius(ui.dp(14));exp.setTextSize(12);actions.addView(exp,new LinearLayout.LayoutParams(0,ui.dp(40),1));
        c.addView(actions);ui.gap(c,8);
        if(templates.length()>0){
            EditText search=searchField(c,"搜索模板名称…",query);
            search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int b,int d){}public void afterTextChanged(Editable e){}public void onTextChanged(CharSequence s,int a,int b,int d){query=s.toString();renderTemplateList();}});
            HorizontalScrollView hs=new HorizontalScrollView(this);hs.setHorizontalScrollBarEnabled(false);hs.setClipToPadding(false);
            LinearLayout cats=ui.row();categoryButtons.clear();
            for(String cat:CATEGORIES){
                MaterialButton pill=ui.pill(cat,null,cat.equals(category),v->{category=cat;updateCategoryTones();renderTemplateList();});
                cats.addView(pill);ui.gapRow(cats,6);categoryButtons.add(pill);
            }
            hs.addView(cats);c.addView(hs);ui.gap(c,4);
        }
        templateListBox=ui.column();c.addView(templateListBox);
        renderTemplateList();
    }
    private void updateCategoryTones(){
        for(int i=0;i<categoryButtons.size();i++){
            boolean sel=CATEGORIES[i].equals(category);
            MaterialButton b=categoryButtons.get(i);
            if(sel){ui.tone(b,Ui.TINT,Ui.ACCENT);b.setStrokeWidth(ui.dp(1));b.setStrokeColor(ColorStateList.valueOf(Ui.ACCENT));}
            else{ui.tone(b,Ui.SURFACE,Ui.INK);b.setStrokeWidth(ui.dp(1));b.setStrokeColor(ColorStateList.valueOf(Ui.LINE));}
        }
    }
    private void renderTemplateList(){
        if(templateListBox==null)return;
        templateListBox.removeAllViews();
        String q=query==null?"":query.trim().toLowerCase(Locale.ROOT);
        int shown=0;
        for(int i=0;i<templates.length();i++){
            JSONObject t=templates.optJSONObject(i);if(t==null)continue;
            String cat=Json.str(t,"category","general"),label=categoryLabel(cat);
            if(!"全部".equals(category)&&!category.equals(label))continue;
            String name=Json.str(t,"name",""),id=Json.str(t,"id");
            if(!q.isEmpty()&&!name.toLowerCase(Locale.ROOT).contains(q))continue;
            shown++;
            templateListBox.addView(templateCard(t,i,id,name,label),new LinearLayout.LayoutParams(-1,-2));
            ui.gap(templateListBox,8);
        }
        if(shown==0)templateListBox.addView(ui.text(templates.length()==0?"还没有模板，点击「新建」创建第一个。":"没有匹配的模板",12,Ui.MUTED));
    }
    private LinearLayout templateCard(JSONObject t,int index,String id,String name,String catLabel){
        LinearLayout c=ui.column();ui.padding(c,12,12);c.setBackground(ui.shape(Ui.SURFACE,14,Ui.LINE));
        LinearLayout head=ui.row();head.addView(ui.text(name,14,Ui.INK),new LinearLayout.LayoutParams(0,-2,1));
        if(id.equals(resolvedDefaultId())){TextView badge=ui.text("默认",10,Ui.ACCENT);badge.setBackground(ui.shape(Ui.TINT,8,0));badge.setPadding(ui.dp(6),ui.dp(2),ui.dp(6),ui.dp(2));head.addView(badge);}
        c.addView(head);
        String model=Json.str(t,"model_id","");
        String meta=catLabel+" · "+(t.optBoolean("include_context",false)?("上下文 "+t.optInt("context_rounds",5)+" 轮"):"不注入上下文")+" · 模型："+(model.isEmpty()?"默认":modelLabel(model));
        TextView metaView=ui.text(meta,11,Ui.MUTED);metaView.setMaxLines(2);metaView.setEllipsize(android.text.TextUtils.TruncateAt.END);c.addView(metaView);ui.gap(c,8);
        LinearLayout row1=ui.row();
        MaterialButton up=smallButton("上移",index>0,v->moveTemplate(index,-1));row1.addView(up,new LinearLayout.LayoutParams(0,ui.dp(34),1));ui.gapRow(row1,6);
        MaterialButton down=smallButton("下移",index<templates.length()-1,v->moveTemplate(index,1));row1.addView(down,new LinearLayout.LayoutParams(0,ui.dp(34),1));ui.gapRow(row1,6);
        MaterialButton setDefault=smallButton("设为默认",!id.equals(resolvedDefaultId()),v->{defaultTemplateId=id;prefs.promptOptimizerTemplate(id);render();});
        row1.addView(setDefault,new LinearLayout.LayoutParams(0,ui.dp(34),1));c.addView(row1);ui.gap(c,6);
        LinearLayout row2=ui.row();
        MaterialButton edit=smallButton("编辑",true,v->editTemplate(t));row2.addView(edit,new LinearLayout.LayoutParams(0,ui.dp(34),1));ui.gapRow(row2,6);
        MaterialButton del=smallButton("删除",true,v->confirmDeleteTemplate(t));row2.addView(del,new LinearLayout.LayoutParams(0,ui.dp(34),1));c.addView(row2);
        return c;
    }
    private MaterialButton smallButton(String label,boolean enabled,View.OnClickListener click){
        MaterialButton b=ui.outlineButton(label,null,click);
        b.setTextSize(11);b.setMinHeight(ui.dp(34));b.setMinimumHeight(ui.dp(34));b.setInsetTop(0);b.setInsetBottom(0);b.setCornerRadius(ui.dp(13));b.setPadding(ui.dp(8),0,ui.dp(8),0);b.setIconSize(ui.dp(14));b.setIconPadding(ui.dp(4));
        b.setEnabled(enabled);return b;
    }
    private void moveTemplate(int index,int delta){
        int next=index+delta;if(next<0||next>=templates.length())return;
        JSONArray copy=new JSONArray();
        for(int i=0;i<templates.length();i++){JSONObject t=templates.optJSONObject(i);if(t!=null)copy.put(t);}
        try{Object moved=copy.opt(index);copy.put(index,copy.opt(next));copy.put(next,moved);}catch(Exception e){toast("排序失败");return;}
        List<String> ids=new ArrayList<>();for(int i=0;i<copy.length();i++)ids.add(Json.str(copy.optJSONObject(i),"id"));
        task("正在调整模板顺序…",api->{new PromptOptimizerClient(api).reorderTemplates(ids);return true;},r->{templates=copy;render();},e->{status.setVisibility(View.GONE);toast(PromptOptimizerClient.friendlyError(e));});
    }
    private void confirmDeleteTemplate(JSONObject t){
        String id=Json.str(t,"id"),name=Json.str(t,"name","模板");
        new MaterialAlertDialogBuilder(this).setTitle("删除模板？").setMessage("「"+name+"」将从服务端删除，PC 端也会同步消失。")
            .setNegativeButton("取消",null).setPositiveButton("删除",(d,w)->task("正在删除模板…",api->{new PromptOptimizerClient(api).deleteTemplate(id);return true;},r->{if(id.equals(defaultTemplateId)){defaultTemplateId="";prefs.promptOptimizerTemplate("");}toast("模板已删除");load();},e->{status.setVisibility(View.GONE);toast(PromptOptimizerClient.friendlyError(e));})).show();
    }

    private void editTemplate(JSONObject existing){
        boolean creating=existing==null;
        final String id=creating?"":Json.str(existing,"id");
        LinearLayout content=ui.column();ui.padding(content,2,8);
        EditText name=field(content,"模板名称",creating?"":Json.str(existing,"name",""),false);
        EditText cat=field(content,"分类标识","general",false);
        cat.setText(creating?"general":Json.str(existing,"category","general"));
        cat.setHint("general / coding / writing / analysis / translation");
        final String[] templateModel={creating?"":Json.str(existing,"model_id","")};
        content.addView(ui.text("模型",11,Ui.MUTED));ui.gap(content,4);
        final MaterialButton[] modelPick={null};
        modelPick[0]=ui.outlineButton(modelLabel(templateModel[0]),"chevronDown",v->pickModel(templateModel[0],sel->{templateModel[0]=sel;modelPick[0].setText(modelLabel(sel));}));
        modelPick[0].setCornerRadius(ui.dp(14));content.addView(modelPick[0],new LinearLayout.LayoutParams(-1,ui.dp(40)));ui.gap(content,8);
        final SwitchMaterial inc=switchRow(content,"注入会话上下文",null,existing!=null&&existing.optBoolean("include_context",false));
        LinearLayout roundsRow=ui.row();roundsRow.setPadding(0,ui.dp(4),0,ui.dp(8));
        roundsRow.addView(ui.text("上下文轮数",13,Ui.INK),new LinearLayout.LayoutParams(0,-2,1));
        EditText rounds=new AppCompatEditText(this);rounds.setTextSize(13);rounds.setTextColor(Ui.INK);rounds.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);rounds.setInputType(InputType.TYPE_CLASS_NUMBER);rounds.setText(String.valueOf(existing==null?5:existing.optInt("context_rounds",5)));rounds.setSingleLine(true);rounds.setBackground(ui.shape(Ui.SURFACE,12,Ui.LINE));ui.padding(rounds,10,8);roundsRow.addView(rounds,new LinearLayout.LayoutParams(ui.dp(86),ui.dp(38)));content.addView(roundsRow);
        EditText sys=field(content,"System Prompt",creating?"":Json.str(existing,"system_prompt",""),true);
        MaterialButton sysVar=ui.outlineButton("插入变量到 System Prompt","spark",v->insertVariable(sys));sysVar.setCornerRadius(ui.dp(14));content.addView(sysVar,new LinearLayout.LayoutParams(-1,ui.dp(38)));ui.gap(content,8);
        EditText user=field(content,"User Prompt（用 {input} 表示输入）",creating?"{input}":Json.str(existing,"user_prompt","{input}"),true);
        MaterialButton userVar=ui.outlineButton("插入变量到 User Prompt","spark",v->insertVariable(user));userVar.setCornerRadius(ui.dp(14));content.addView(userVar,new LinearLayout.LayoutParams(-1,ui.dp(38)));ui.gap(content,8);
        final BottomSheetDialog[] holder=new BottomSheetDialog[1];
        holder[0]=editorSheet(creating?"新建模板":"编辑模板",content,"保存模板",()->{
            String n=name.getText().toString().trim();if(n.isEmpty()){toast("请填写模板名称");return;}
            JSONObject body=Json.obj("name",n,"category",cat.getText().toString().trim().isEmpty()?"general":cat.getText().toString().trim(),
                "system_prompt",sys.getText().toString(),"user_prompt",user.getText().toString(),"include_context",inc.isChecked(),
                "context_rounds",Math.max(1,Math.min(20,intValue(rounds,5))),"model_id",templateModel[0]);
            task(creating?"正在创建模板…":"正在保存模板…",api->{PromptOptimizerClient client=new PromptOptimizerClient(api);return creating?client.createTemplate(body):client.updateTemplate(id,body);},r->{
                if(holder[0]!=null)holder[0].dismiss();toast(creating?"模板已创建":"模板已保存");load();
            },e->{status.setVisibility(View.GONE);toast(PromptOptimizerClient.friendlyError(e));});
        });
    }
    private void insertVariable(EditText target){
        List<String> labels=new ArrayList<>();
        for(int i=0;i<BUILTIN_VARS.length;i++)labels.add(BUILTIN_LABELS[i]+"  {{"+BUILTIN_VARS[i]+"}}");
        List<String> tokens=new ArrayList<>();
        for(String v:BUILTIN_VARS)tokens.add("{{"+v+"}}");
        for(int i=0;i<variables.length();i++){
            JSONObject v=variables.optJSONObject(i);if(v==null)continue;
            String n=Json.str(v,"name");if(n.isEmpty())continue;
            String l=Json.str(v,"label","");labels.add((l.isEmpty()?n:l+"  ")+"{{"+n+"}}");tokens.add("{{"+n+"}}");
        }
        new MaterialAlertDialogBuilder(this).setTitle("插入变量").setItems(labels.toArray(new String[0]),(d,which)->{
            int start=Math.max(0,target.getSelectionStart()),end=Math.max(0,target.getSelectionEnd());
            String cur=target.getText().toString();if(start>cur.length())start=cur.length();if(end>cur.length())end=cur.length();
            if(end<start)end=start;
            String token=tokens.get(which);
            target.setText(cur.substring(0,start)+token+cur.substring(end));target.setSelection(start+token.length());
        }).setNegativeButton("取消",null).show();
    }

    private void renderVariables(){
        LinearLayout c=card(body);
        LinearLayout head=ui.row();head.addView(ui.heading("自定义变量",16),new LinearLayout.LayoutParams(0,-2,1));
        MaterialButton add=ui.outlineButton("新建变量","plus",v->editVariable(null));add.setCornerRadius(ui.dp(14));add.setTextSize(12);head.addView(add,new LinearLayout.LayoutParams(-2,ui.dp(38)));c.addView(head);ui.gap(c,4);
        c.addView(ui.text("在模板中用 {{变量名}} 引用；自定义变量会随优化请求一起发给模型。",11,Ui.MUTED));ui.gap(c,6);
        if(variables.length()==0){c.addView(ui.text("还没有自定义变量。",12,Ui.MUTED));return;}
        for(int i=0;i<variables.length();i++){
            JSONObject v=variables.optJSONObject(i);if(v==null)continue;
            String id=Json.str(v,"id"),name=Json.str(v,"name"),label=Json.str(v,"label",""),value=Json.str(v,"value","");
            LinearLayout row=ui.column();row.setPadding(0,ui.dp(8),0,ui.dp(8));
            LinearLayout top=ui.row();top.addView(ui.text((label.isEmpty()?name:label+" · "+name),13,Ui.INK),new LinearLayout.LayoutParams(0,-2,1));
            MaterialButton edit=smallButton("编辑",true,v2->editVariable(v));top.addView(edit,new LinearLayout.LayoutParams(-2,ui.dp(32)));ui.gapRow(top,4);
            MaterialButton del=smallButton("删除",true,v2->confirmDeleteVariable(v));top.addView(del,new LinearLayout.LayoutParams(-2,ui.dp(32)));row.addView(top);
            if(!value.isEmpty()){TextView val=ui.text(value,11,Ui.MUTED);val.setMaxLines(2);val.setEllipsize(android.text.TextUtils.TruncateAt.END);row.addView(val);}
            c.addView(row);
        }
    }
    private void editVariable(JSONObject existing){
        boolean creating=existing==null;String id=creating?"":Json.str(existing,"id");
        LinearLayout content=ui.column();ui.padding(content,2,8);
        EditText name=field(content,"变量名（英文/数字/下划线）",creating?"":Json.str(existing,"name",""),false);
        EditText label=field(content,"显示名称（可选）",creating?"":Json.str(existing,"label",""),false);
        EditText value=field(content,"变量值",creating?"":Json.str(existing,"value",""),true);
        EditText desc=field(content,"说明（可选）",creating?"":Json.str(existing,"description",""),false);
        final BottomSheetDialog[] holder=new BottomSheetDialog[1];
        holder[0]=editorSheet(creating?"新建变量":"编辑变量",content,"保存变量",()->{
            String n=name.getText().toString().trim();if(n.isEmpty()){toast("请填写变量名");return;}
            JSONObject body=Json.obj("name",n,"label",label.getText().toString().trim(),"value",value.getText().toString(),"description",desc.getText().toString().trim());
            task(creating?"正在创建变量…":"正在保存变量…",api->{PromptOptimizerClient client=new PromptOptimizerClient(api);return creating?client.createVariable(body):client.updateVariable(id,body);},r->{
                if(holder[0]!=null)holder[0].dismiss();toast(creating?"变量已创建":"变量已保存");load();
            },e->{status.setVisibility(View.GONE);toast(PromptOptimizerClient.friendlyError(e));});
        });
    }
    private void confirmDeleteVariable(JSONObject v){
        String id=Json.str(v,"id"),name=Json.str(v,"name");
        new MaterialAlertDialogBuilder(this).setTitle("删除变量？").setMessage("删除变量「"+name+"」后，模板里对它的引用将变为空。")
            .setNegativeButton("取消",null).setPositiveButton("删除",(d,w)->task("正在删除变量…",api->{new PromptOptimizerClient(api).deleteVariable(id);return true;},r->{toast("变量已删除");load();},e->{status.setVisibility(View.GONE);toast(PromptOptimizerClient.friendlyError(e));})).show();
    }

    private BottomSheetDialog editorSheet(String title,LinearLayout content,String saveLabel,Runnable onSave){
        BottomSheetDialog dialog=new BottomSheetDialog(this);
        LinearLayout box=ui.column();box.setPadding(ui.dp(20),ui.dp(10),ui.dp(20),ui.dp(16));box.setBackground(ui.shapeTop(Ui.BG,28));
        View handle=new View(this);handle.setBackground(ui.shape(Ui.LINE,3,0));LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(ui.dp(32),ui.dp(4));hp.gravity=Gravity.CENTER_HORIZONTAL;box.addView(handle,hp);ui.gap(box,10);
        LinearLayout head=ui.row();head.addView(ui.heading(title,18),new LinearLayout.LayoutParams(0,-2,1));head.addView(ui.iconButton("关闭","close",v->dialog.dismiss()));box.addView(head);ui.gap(box,6);
        ScrollView scroll=new ScrollView(this);scroll.setVerticalScrollBarEnabled(false);scroll.addView(content);box.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));ui.gap(box,6);
        LinearLayout footer=ui.row();
        MaterialButton cancel=ui.outlineButton("取消",null,v->dialog.dismiss());cancel.setCornerRadius(ui.dp(14));footer.addView(cancel,new LinearLayout.LayoutParams(0,ui.dp(44),1));ui.gapRow(footer,8);
        MaterialButton save=ui.button(saveLabel,null,true,v->{if(!busy)onSave.run();});save.setCornerRadius(ui.dp(14));footer.addView(save,new LinearLayout.LayoutParams(0,ui.dp(44),1));box.addView(footer);
        dialog.setContentView(box,new ViewGroup.LayoutParams(-1,-1));
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        View frame=dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
        if(frame!=null){frame.setBackground(ui.shapeTop(Ui.BG,28));frame.getLayoutParams().height=ViewGroup.LayoutParams.MATCH_PARENT;frame.requestLayout();}
        BottomSheetBehavior<?> behavior=dialog.getBehavior();behavior.setFitToContents(false);behavior.setSkipCollapsed(true);behavior.setDraggable(false);behavior.setExpandedOffset(ui.dp(44));behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
        dialog.getWindow().setDimAmount(0.4f);dialog.show();
        if(frame!=null){frame.post(()->{View container=dialog.findViewById(com.google.android.material.R.id.container);if(container==null||container.getHeight()==0)return;int usable=container.getHeight()-ui.dp(44);if(usable>0&&frame.getLayoutParams().height!=usable){frame.getLayoutParams().height=usable;frame.requestLayout();}});}
        return dialog;
    }

    private void exportConfig(){
        task("正在生成导出配置…",api->new PromptOptimizerClient(api).exportConfig(),r->{
            pendingExport=r.toString();
            Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT);intent.addCategory(Intent.CATEGORY_OPENABLE);intent.setType("application/json");intent.putExtra(Intent.EXTRA_TITLE,"prompt-optimizer-plus-config.json");
            try{startActivityForResult(intent,REQ_EXPORT);}catch(Exception e){toast("无法打开文件保存界面");}
        },e->{status.setVisibility(View.GONE);toast(PromptOptimizerClient.friendlyError(e));});
    }
    private void pickImport(){
        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT);intent.addCategory(Intent.CATEGORY_OPENABLE);intent.setType("*/*");intent.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"application/json","text/json","text/plain"});
        try{startActivityForResult(intent,REQ_IMPORT);}catch(Exception e){toast("无法打开文件选择界面");}
    }
    @Override protected void onActivityResult(int requestCode,int resultCode,Intent data){
        super.onActivityResult(requestCode,resultCode,data);
        if(resultCode!=RESULT_OK||data==null||data.getData()==null)return;
        Uri uri=data.getData();
        if(requestCode==REQ_EXPORT){
            final String text=pendingExport;if(text==null||text.isEmpty()){toast("没有可导出的配置");return;}
            new Thread(()->{try(OutputStream out=getContentResolver().openOutputStream(uri)){if(out==null)throw new java.io.IOException("无法写入文件");out.write(text.getBytes(StandardCharsets.UTF_8));runOnUiThread(()->toast("配置已导出"));}catch(Exception e){runOnUiThread(()->toast("导出失败："+e.getMessage()));}}).start();
        }else if(requestCode==REQ_IMPORT){
            new Thread(()->{
                try(InputStream in=getContentResolver().openInputStream(uri)){
                    if(in==null)throw new java.io.IOException("无法读取文件");
                    java.io.ByteArrayOutputStream buffer=new java.io.ByteArrayOutputStream();byte[] chunk=new byte[4096];int n;while((n=in.read(chunk))!=-1)buffer.write(chunk,0,n);
                    String raw=new String(buffer.toByteArray(),StandardCharsets.UTF_8);
                    Object parsed=Json.parse(raw);if(!(parsed instanceof JSONObject))throw new java.io.IOException("文件不是有效的 JSON 配置");
                    JSONObject body=(JSONObject)parsed;
                    runOnUiThread(()->task("正在导入配置…",api->new PromptOptimizerClient(api).importConfig(body),r->{toast("导入成功：模板 "+r.optInt("imported",0)+" 个，变量 "+r.optInt("imported_variables",0)+" 个");load();},e->{status.setVisibility(View.GONE);toast(PromptOptimizerClient.friendlyError(e));}));
                }catch(Exception e){runOnUiThread(()->toast("导入失败："+e.getMessage()));}
            }).start();
        }
    }
}
