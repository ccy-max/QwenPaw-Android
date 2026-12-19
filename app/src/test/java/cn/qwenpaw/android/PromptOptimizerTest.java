package cn.qwenpaw.android;

import org.json.*;
import org.junit.Test;
import java.io.*;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.Assert.*;

public class PromptOptimizerTest {
    private static JSONArray templates(){
        return Json.arr(
            Json.obj("id","custom-a","name","自定义 A"),
            Json.obj("id","builtin-general","name","通用提示词优化"),
            Json.obj("id","custom-b","name","自定义 B")
        );
    }

    @Test public void detectsPluginAvailabilityOnlyWhenInstalledAndEnabled(){
        assertTrue(PromptOptimizerClient.isAvailable(Json.arr(
            Json.obj("id","other","enabled",true),
            Json.obj("plugin_id","prompt-optimizer-plus","enabled",true))));
        assertFalse("disabled plugin hides plugin UI",PromptOptimizerClient.isAvailable(Json.arr(
            Json.obj("id","prompt-optimizer-plus","enabled",false))));
        assertFalse("missing plugin hides plugin UI",PromptOptimizerClient.isAvailable(Json.arr(
            Json.obj("id","other","enabled",true))));
        assertFalse("empty list hides plugin UI",PromptOptimizerClient.isAvailable(new JSONArray()));
        assertTrue("enveloped /plugins response is normalized",PromptOptimizerClient.isAvailable(Json.obj(
            "plugins",Json.arr(Json.obj("id","prompt-optimizer-plus")))));
    }

    @Test public void resolvesPreferredTemplateAndFallsBackToBuiltinGeneral(){
        JSONArray all=templates();
        assertEquals("custom-a",PromptOptimizerClient.resolveDefaultTemplateId(all,"custom-a"));
        assertEquals("builtin-general",PromptOptimizerClient.resolveDefaultTemplateId(all,"deleted-id"));
        assertEquals("builtin-general",PromptOptimizerClient.resolveDefaultTemplateId(all,""));
    }

    @Test public void resolvesFirstTemplateWhenNoBuiltinExists(){
        JSONArray all=Json.arr(Json.obj("id","x","name","X"),Json.obj("id","y","name","Y"));
        assertEquals("x",PromptOptimizerClient.resolveDefaultTemplateId(all,""));
        assertEquals("",PromptOptimizerClient.resolveDefaultTemplateId(new JSONArray(),"x"));
    }

    @Test public void findsTemplateName(){
        JSONObject t=PromptOptimizerClient.findTemplate(templates(),"custom-b");
        assertNotNull(t);
        assertEquals("自定义 B",Json.str(t,"name"));
        assertNull(PromptOptimizerClient.findTemplate(templates(),"missing"));
    }

    @Test public void buildsOptimizeBodyForFirstRoundAndIteration(){
        JSONObject settings=Json.obj("model_id","ds-v4","include_context",true,"context_rounds",7,"settings_priority",false);
        JSONObject body=PromptOptimizerClient.optimizeBody(settings,"custom-a","第一轮","原始","","");
        assertEquals("第一轮",Json.str(body,"user_input"));
        assertEquals("custom-a",Json.str(body,"template_id"));
        assertEquals("ds-v4",Json.str(body,"model_id"));
        assertTrue(body.optBoolean("include_context"));
        assertEquals(7,body.optInt("context_rounds"));
        assertFalse(body.optBoolean("settings_priority"));
        assertEquals("原始",Json.str(body,"original_prompt"));
        assertEquals("第一轮",Json.str(body,"current_prompt"));

        JSONObject iterate=PromptOptimizerClient.optimizeBody(settings,"custom-a","第二轮","原始","第一轮","上一轮输入");
        assertEquals("第二轮",Json.str(iterate,"user_input"));
        assertEquals("第一轮",Json.str(iterate,"last_optimized_prompt"));
        assertEquals("上一轮输入",Json.str(iterate,"iterate_input"));
        assertEquals("原始",Json.str(iterate,"original_prompt"));
    }

    @Test public void clientUsesSessionHeaderAndParsesOptimizeResponse() throws Exception {
        AtomicReference<String> auth=new AtomicReference<>(),agent=new AtomicReference<>(),session=new AtomicReference<>(),path=new AtomicReference<>();
        ServerSocket server=new ServerSocket(0);
        Thread worker=new Thread(()->{
            try(Socket socket=server.accept()){
                BufferedReader in=new BufferedReader(new InputStreamReader(socket.getInputStream(),StandardCharsets.UTF_8));
                String requestLine=in.readLine();
                if(requestLine!=null){String[] parts=requestLine.split(" ");if(parts.length>1)path.set(parts[1]);}
                String line;
                while((line=in.readLine())!=null&&!line.isEmpty()){
                    int colon=line.indexOf(':');if(colon<=0)continue;
                    String key=line.substring(0,colon).trim().toLowerCase(java.util.Locale.ROOT),value=line.substring(colon+1).trim();
                    if(key.equals("authorization"))auth.set(value);
                    else if(key.equals("x-agent-id"))agent.set(value);
                    else if(key.equals("x-session-id"))session.set(value);
                }
                byte[] response=("{\"ok\":true,\"result\":{\"optimized_text\":\"优化后的提示词\",\"template_name\":\"通用\",\"model_used\":\"ds\"},\"debug\":{\"rendered_system_prompt\":\"sys\"}}").getBytes(StandardCharsets.UTF_8);
                OutputStream out=socket.getOutputStream();
                out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: "+response.length+"\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8));
                out.write(response);out.flush();
            }catch(Exception ignored){}
        });
        worker.start();
        try{
            ApiClient api=new ApiClient("http://127.0.0.1:"+server.getLocalPort(),"token-1","agent-1").withSession("sess-1");
            PromptOptimizerClient client=new PromptOptimizerClient(api);
            JSONObject body=PromptOptimizerClient.optimizeBody(Json.obj("model_id","ds"),"builtin-general","原始提示词","原始提示词","","");
            JSONObject response=client.executeOptimize(client.optimizeCall(body));
            assertEquals("Bearer token-1",auth.get());
            assertEquals("agent-1",agent.get());
            assertEquals("sess-1",session.get());
            assertEquals("/api/prompt-optimizer-plus/optimize",path.get());
            assertEquals("优化后的提示词",Json.str(response.optJSONObject("result"),"optimized_text"));
        }finally{server.close();worker.join(2000);}
    }

    @Test public void pluginErrorsAreMappedToFriendlyMessages(){
        ApiClient.ApiException missingPlugin=new ApiClient.ApiException(404,"请求失败 (404)");
        assertTrue(PromptOptimizerClient.friendlyError(missingPlugin).contains("未安装或未启用"));
        ApiClient.ApiException missingTemplate=new ApiClient.ApiException(404,"请求失败 (404)\nTemplate 'x' not found");
        assertTrue(PromptOptimizerClient.friendlyError(missingTemplate).contains("模板不存在"));
    }
}
