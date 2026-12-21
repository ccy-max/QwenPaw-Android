package cn.qwenpaw.android;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.*;

/** Static helpers of the question-modal client: availability gating, model list flattening. */
public class QuestionModalClientTest {
    @Test public void availabilityNeedsInstalledAndEnabledPlugin() {
        String plugins = "{\"plugins\":["
            + "{\"id\":\"prompt-optimizer-plus\",\"enabled\":true},"
            + "{\"id\":\"question-modal\",\"enabled\":true}]}";
        assertTrue(QuestionModalClient.isAvailable(Json.parse(plugins)));

        String disabled = "{\"plugins\":[{\"id\":\"question-modal\",\"enabled\":false}]}";
        assertFalse(QuestionModalClient.isAvailable(Json.parse(disabled)));

        assertFalse(QuestionModalClient.isAvailable(Json.parse("{\"plugins\":[]}")));
        assertFalse(QuestionModalClient.isAvailable(null));
    }

    @Test public void modelOptionsFlattenProvidersAsProviderColonModel() {
        String providers = "[{\"id\":\"deepseek\",\"name\":\"DeepSeek\",\"enabled\":true,"
            + "\"models\":[{\"id\":\"chat\",\"name\":\"DeepSeek Chat\"}],"
            + "\"extra_models\":[{\"id\":\"reasoner\",\"name\":\"DeepSeek Reasoner\"}],"
            + "\"hidden_model_ids\":[\"reasoner\"]},"
            + "{\"id\":\"off\",\"name\":\"Off\",\"enabled\":false,\"models\":[{\"id\":\"x\"}]}]";
        JSONArray options = QuestionModalClient.modelOptions(Json.parse(providers));
        assertEquals(1, options.length());
        assertEquals("deepseek:chat", options.optJSONObject(0).optString("id"));
        assertEquals("DeepSeek Chat", options.optJSONObject(0).optString("label"));
        assertEquals("DeepSeek", options.optJSONObject(0).optString("provider"));
    }

    @Test public void modelLabelPrefersFriendlyNameAndFallsBackToRawId() {
        JSONArray options = QuestionModalClient.modelOptions(Json.parse(
            "[{\"id\":\"deepseek\",\"name\":\"DeepSeek\",\"enabled\":true,\"models\":[{\"id\":\"chat\",\"name\":\"DeepSeek Chat\"}]}]"));
        assertEquals("DeepSeek Chat · DeepSeek", QuestionModalClient.modelLabel(options, "deepseek:chat"));
        assertEquals("custom:model", QuestionModalClient.modelLabel(options, "custom:model"));
        assertEquals("跟随默认", QuestionModalClient.modelLabel(options, ""));
    }

    @Test public void rejectedTextJoinsEntries() {
        JSONObject response = Json.obj("ok", false, "rejected", Json.arr(
            Json.obj("key", "release_after_sec", "reason", "取值不合法"),
            Json.obj("key", "mode", "reason", "只接受 ai/recommend/manual")));
        String text = QuestionModalClient.rejectedText(response);
        assertTrue(text.contains("release_after_sec"));
        assertTrue(text.contains("mode"));
        assertEquals("", QuestionModalClient.rejectedText(Json.obj("ok", true, "rejected", new JSONArray())));
    }

    @Test public void friendlyErrorMapsMissingPluginToInstallHint() {
        ApiClient.ApiException notFound = new ApiClient.ApiException(404, "Not Found");
        assertTrue(QuestionModalClient.friendlyError(notFound).contains("插件"));
        ApiClient.ApiException conflict = new ApiClient.ApiException(409, "该参数组正被 1 条时间策略引用");
        assertTrue(QuestionModalClient.friendlyError(conflict).contains("引用"));
    }
}
