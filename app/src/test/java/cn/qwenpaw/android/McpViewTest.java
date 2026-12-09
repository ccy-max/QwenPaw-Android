package cn.qwenpaw.android;

import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** How MCP rows describe a server, without talking to one. */
public class McpViewTest {

    @Test public void stdioServersShowTheirCommandLine() {
        JSONObject client=Json.obj("transport","stdio","command","npx","args",Json.arr("-y","tavily-mcp@latest"));
        assertEquals("stdio · npx -y tavily-mcp@latest", McpActivity.route(client));
    }

    @Test public void missingCommandsAndUrlsAreCalledOut() {
        assertEquals("未配置启动命令", McpActivity.route(Json.obj("transport","stdio")));
        assertEquals("streamable_http · 未配置地址", McpActivity.route(Json.obj("transport","streamable_http")));
        assertEquals("streamable_http · https://example.com/mcp",
            McpActivity.route(Json.obj("transport","streamable_http","url","https://example.com/mcp")));
    }

    @Test public void onlyBlankVariableNamesAreReported() {
        assertEquals("", McpActivity.missingEnv(Json.obj()));
        assertEquals("TAVILY_API_KEY", McpActivity.missingEnv(Json.obj("env", Json.obj("TAVILY_API_KEY",""))));
        assertEquals("", McpActivity.missingEnv(Json.obj("env", Json.obj("TAVILY_API_KEY","secret"))));
        // org.json iterates a HashMap, so compare the set of names rather than their order.
        String both=McpActivity.missingEnv(Json.obj("env", Json.obj("A","","B"," ")));
        assertTrue(both.contains("A") && both.contains("B") && both.contains("、"));
    }

    @Test public void whitelistIsSummarised() {
        assertEquals("全部工具可用", McpActivity.toolSummary(Json.obj("tools", JSONObject.NULL)));
        assertEquals("已禁用全部工具", McpActivity.toolSummary(Json.obj("tools", Json.arr())));
        assertEquals("仅启用 2 个工具", McpActivity.toolSummary(Json.obj("tools", Json.arr("a","b"))));
    }
}
