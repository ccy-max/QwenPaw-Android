package cn.qwenpaw.android;

import org.json.*;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import okhttp3.Call;

/** Thin client for the server-side prompt-optimizer-plus plugin. */
final class PromptOptimizerClient {
    static final String PLUGIN_ID="prompt-optimizer-plus";
    static final String PREFIX="/prompt-optimizer-plus";
    private final ApiClient api;

    PromptOptimizerClient(ApiClient api){this.api=api;}

    JSONArray templates() throws IOException {
        JSONObject r=Json.object(api.call("GET",PREFIX+"/templates",null));
        return r.optJSONArray("templates")==null?new JSONArray():r.optJSONArray("templates");
    }
    JSONObject createTemplate(JSONObject body) throws IOException {
        JSONObject r=Json.object(api.call("POST",PREFIX+"/templates",body));
        return r.optJSONObject("template")==null?r:r.optJSONObject("template");
    }
    JSONObject updateTemplate(String id,JSONObject body) throws IOException {
        JSONObject r=Json.object(api.call("PUT",PREFIX+"/templates/"+ApiClient.enc(id),body));
        return r.optJSONObject("template")==null?r:r.optJSONObject("template");
    }
    void deleteTemplate(String id) throws IOException { api.call("DELETE",PREFIX+"/templates/"+ApiClient.enc(id),null); }
    void reorderTemplates(List<String> ids) throws IOException {
        api.call("POST",PREFIX+"/templates/reorder",Json.obj("template_ids",new JSONArray(ids)));
    }
    JSONObject exportConfig() throws IOException { return Json.object(api.call("GET",PREFIX+"/export",null)); }
    JSONObject importConfig(JSONObject body) throws IOException { return Json.object(api.call("POST",PREFIX+"/import",body)); }

    JSONArray variables() throws IOException {
        JSONObject r=Json.object(api.call("GET",PREFIX+"/variables",null));
        return r.optJSONArray("variables")==null?new JSONArray():r.optJSONArray("variables");
    }
    JSONObject createVariable(JSONObject body) throws IOException {
        JSONObject r=Json.object(api.call("POST",PREFIX+"/variables",body));
        return r.optJSONObject("variable")==null?r:r.optJSONObject("variable");
    }
    JSONObject updateVariable(String id,JSONObject body) throws IOException {
        JSONObject r=Json.object(api.call("PUT",PREFIX+"/variables/"+ApiClient.enc(id),body));
        return r.optJSONObject("variable")==null?r:r.optJSONObject("variable");
    }
    void deleteVariable(String id) throws IOException { api.call("DELETE",PREFIX+"/variables/"+ApiClient.enc(id),null); }

    JSONArray models() throws IOException {
        JSONObject r=Json.object(api.call("GET",PREFIX+"/models",null));
        return r.optJSONArray("models")==null?new JSONArray():r.optJSONArray("models");
    }
    JSONObject settings() throws IOException {
        JSONObject r=Json.object(api.call("GET",PREFIX+"/settings",null));
        JSONObject s=r.optJSONObject("settings");
        return s==null?new JSONObject():s;
    }
    JSONObject saveSettings(JSONObject body) throws IOException {
        JSONObject r=Json.object(api.call("PUT",PREFIX+"/settings",body));
        JSONObject s=r.optJSONObject("settings");
        return s==null?body:s;
    }
    JSONObject pluginInfo() throws IOException {
        JSONArray list=PluginCatalog.list(api.call("GET","/plugins",null));
        for(int i=0;i<list.length();i++){
            JSONObject p=list.optJSONObject(i);
            if(p!=null&&PLUGIN_ID.equals(PluginCatalog.id(p)))return p;
        }
        return new JSONObject();
    }
    /** True only when the prompt-optimizer-plus plugin is installed and enabled on the server. */
    static boolean isAvailable(Object pluginsResponse){
        JSONArray list=PluginCatalog.list(pluginsResponse);
        for(int i=0;i<list.length();i++){
            JSONObject p=list.optJSONObject(i);
            if(p!=null&&PLUGIN_ID.equals(PluginCatalog.id(p)))return p.optBoolean("enabled",true);
        }
        return false;
    }

    Call optimizeCall(JSONObject body){ return api.apiCall("POST",PREFIX+"/optimize",body); }
    JSONObject executeOptimize(Call call) throws IOException { return Json.object(api.executeApiCall(call)); }

    static String resolveDefaultTemplateId(JSONArray templates,String preferred){
        if(templates==null||templates.length()==0)return "";
        if(preferred!=null&&!preferred.isEmpty())for(int i=0;i<templates.length();i++){
            JSONObject t=templates.optJSONObject(i);
            if(t!=null&&preferred.equals(Json.str(t,"id")))return preferred;
        }
        for(int i=0;i<templates.length();i++){
            JSONObject t=templates.optJSONObject(i);
            if(t!=null&&"builtin-general".equals(Json.str(t,"id")))return "builtin-general";
        }
        return Json.str(templates.optJSONObject(0),"id","");
    }
    static JSONObject findTemplate(JSONArray templates,String id){
        if(templates==null)return null;
        for(int i=0;i<templates.length();i++){
            JSONObject t=templates.optJSONObject(i);
            if(t!=null&&id.equals(Json.str(t,"id")))return t;
        }
        return null;
    }
    static JSONObject optimizeBody(JSONObject settings,String templateId,String userInput,String originalPrompt,String lastOptimized,String iterateInput){
        if(settings==null)settings=new JSONObject();
        return Json.obj(
            "user_input",userInput,
            "template_id",templateId,
            "model_id",Json.str(settings,"model_id",""),
            "include_context",settings.optBoolean("include_context",false),
            "context_rounds",settings.optInt("context_rounds",5),
            "settings_priority",settings.optBoolean("settings_priority",true),
            "original_prompt",originalPrompt,
            "current_prompt",userInput,
            "last_optimized_prompt",lastOptimized==null?"":lastOptimized,
            "iterate_input",iterateInput==null?"":iterateInput
        );
    }
    static String friendlyError(Exception e){
        if(e instanceof ApiClient.ApiException a){
            if(a.status==404){
                String msg=a.getMessage()==null?"":a.getMessage();
                if(msg.contains("Template"))return "所选模板不存在或已被删除，请重新选择默认模板";
                return "提示词优化插件未安装或未启用，请先在插件管理中启用";
            }
            if(a.status==401)return "登录已过期，请重新登录";
            if(a.status==503)return "提示词优化插件尚未就绪，请稍后重试";
        }
        return StatusText.friendly(e);
    }
}
