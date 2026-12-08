package cn.qwenpaw.android;

import org.json.*;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

public class AccountAndThinkingTest {
    private JSONObject state(JSONObject control){return Json.obj("model_key","provider:model","control",control);}
    @Test public void legacyUnknownAndUnsupportedModelsHaveNoThinkingOptions(){
        JSONObject effort=state(Json.obj("kind","effort","efforts",Json.arr("low","high")));
        assertTrue(ThinkingOptions.levels(false,effort).isEmpty());
        for(String kind:List.of("unknown","unsupported","future-kind"))assertTrue(ThinkingOptions.levels(true,state(Json.obj("kind",kind,"supports_off",true,"efforts",Json.arr("high")))).isEmpty());
        assertTrue(ThinkingOptions.levels(true,new JSONObject()).isEmpty());
    }
    @Test public void onlyDeclaredEffortsAndOffAreSelectable(){
        JSONObject state=state(Json.obj("kind","effort","efforts",Json.arr("low","high","high","invalid")));
        assertEquals(List.of("inherit","low","high"),ThinkingOptions.levels(true,state));
        assertFalse(ThinkingOptions.accepts(true,state,Json.obj("level","off")));
        assertFalse(ThinkingOptions.accepts(true,state,Json.obj("level","medium")));
        Json.put(state.optJSONObject("control"),"supports_off",true);
        assertTrue(ThinkingOptions.accepts(true,state,Json.obj("level","off")));
        assertFalse(ThinkingOptions.accepts(true,state,Json.obj("level","low","budget_tokens",1024)));
    }
    @Test public void budgetsRequireValidModelRangeAndIntegerWithinBounds(){
        JSONObject state=state(Json.obj("kind","budget","budget_min",1024,"budget_max",8192));
        for(int tokens:new int[]{1024,8192})assertTrue(ThinkingOptions.accepts(true,state,Json.obj("level","budget","budget_tokens",tokens)));
        for(Object tokens:new Object[]{1023,8193,1024.5,"2048",JSONObject.NULL})assertFalse(ThinkingOptions.accepts(true,state,Json.obj("level","budget","budget_tokens",tokens)));
        assertTrue(ThinkingOptions.levels(true,state(Json.obj("kind","budget","budget_min",8192,"budget_max",1024))).isEmpty());
    }
    /** "跟随默认" must display the model's own resolved level, not the literal word 默认. */
    @Test public void inheritDisplaysTheModelsOwnDefaultLevel(){
        JSONObject inherited=Json.obj("model_key","prov:m","control",Json.obj("kind","effort","efforts",Json.arr("low","medium","high")),
            "value",Json.obj("level","inherit"),"effective",Json.obj("level","high"));
        assertEquals("high",ThinkingOptions.effectiveLevel(inherited));
        assertEquals(3,ThinkingOptions.indexOf(ThinkingOptions.levels(true,inherited),inherited));
        assertTrue(ThinkingOptions.inherits(inherited));

        JSONObject explicit=Json.obj("model_key","prov:m","control",Json.obj("kind","effort","efforts",Json.arr("low","medium","high")),
            "value",Json.obj("level","low"),"effective",Json.obj("level","low"));
        assertEquals("low",ThinkingOptions.effectiveLevel(explicit));
        assertEquals(1,ThinkingOptions.indexOf(ThinkingOptions.levels(true,explicit),explicit));
        assertFalse(ThinkingOptions.inherits(explicit));
    }
    /** An older server that omits "effective" must fall back to the stored preference. */
    @Test public void missingEffectiveFallsBackToStoredValue(){
        JSONObject legacy=Json.obj("model_key","prov:m","control",Json.obj("kind","effort","efforts",Json.arr("low")),
            "value",Json.obj("level","low"));
        assertEquals("low",ThinkingOptions.effectiveLevel(legacy));
        JSONObject inheritOnly=Json.obj("model_key","prov:m","control",Json.obj("kind","effort","efforts",Json.arr("low")),
            "value",Json.obj("level","inherit"));
        assertEquals("inherit",ThinkingOptions.effectiveLevel(inheritOnly));
        assertEquals(0,ThinkingOptions.indexOf(ThinkingOptions.levels(true,inheritOnly),inheritOnly));
    }
    @Test public void profileShowsAllowlistedFieldsWithoutLeakingMetadata(){
        AccountProfile p=new AccountProfile(Json.obj("enabled",true,"mode","hub"),Json.obj("username","alice","user_id","u1","role","user","disabled",false,"last_login_at",JSONObject.NULL,"profile",Json.obj("workspace_dir","/workspace","token","secret"),"metadata",Json.obj("secret","hidden")));
        assertEquals(Map.of("账号","alice","用户 ID","u1","角色","普通用户","账号状态","正常","个人工作目录","/workspace"),p.fields());
        assertTrue(p.passwordAllowed);assertTrue(p.hub);
    }
    @Test public void passwordRulesDifferForHubStandaloneAndAnonymous(){
        AccountProfile hub=new AccountProfile(Json.obj("enabled",true,"mode","hub"),new JSONObject());
        AccountProfile standalone=new AccountProfile(Json.obj("enabled",true,"has_users",true),new JSONObject());
        assertEquals("",hub.passwordError("","new-secret","new-secret"));
        assertFalse(standalone.passwordError("","new-secret","new-secret").isEmpty());
        assertEquals("",standalone.passwordError("old-secret","new-secret","new-secret"));
        assertFalse(standalone.passwordError("new-secret","new-secret","new-secret").isEmpty());
        assertFalse(hub.passwordError("","short","short").isEmpty());
        assertFalse(hub.passwordError("","new-secret","mismatch").isEmpty());
        assertFalse(hub.passwordError(""," ".repeat(8)," ".repeat(8)).isEmpty());
        assertFalse(hub.passwordError("","a".repeat(1025),"a".repeat(1025)).isEmpty());
        assertFalse(new AccountProfile(Json.obj("enabled",false,"has_users",true),new JSONObject()).passwordAllowed);
        assertFalse(new AccountProfile(Json.obj("enabled",true,"has_users",false),new JSONObject()).passwordAllowed);
    }
}
