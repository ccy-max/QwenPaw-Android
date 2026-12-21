package cn.qwenpaw.android;

import org.json.*;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Thin client for the server-side question-modal plugin (v3.x).
 *
 * <p>The plugin owns the authoritative survey state machine; this class only wraps its REST
 * surface: the card endpoints ({@code survey-state}, {@code survey-stream}, {@code survey-action},
 * analysis, model override) and the settings endpoints (prefs, libraries, templates, backups,
 * stale cleanup, notification tests).
 */
final class QuestionModalClient {
    static final String PLUGIN_ID = "question-modal";
    static final String PREFIX = "/question-modal";
    private final ApiClient api;

    QuestionModalClient(ApiClient api) { this.api = api; }

    // ─────────────────────────────── card ───────────────────────────────

    /** Authoritative snapshot: {found, rev, state}. */
    JSONObject state(String toolCallId) throws IOException {
        return Json.object(api.call("GET", PREFIX + "/survey-state?tool_call_id=" + ApiClient.enc(toolCallId), null));
    }

    /** One card action (set_answer / goto / set_mode / skip / set_analysis / cancel_analysis / release). */
    JSONObject action(String toolCallId, String action, JSONObject payload) throws IOException {
        return Json.object(api.call("POST", PREFIX + "/survey-action",
            Json.obj("tool_call_id", toolCallId, "action", action, "payload", payload == null ? new JSONObject() : payload)));
    }

    /** Ends the whole survey as skipped and wakes the parked tool call. */
    JSONObject skip(String requestId, String sessionId) throws IOException {
        return Json.object(api.call("POST", PREFIX + "/skip", Json.obj("request_id", requestId, "session_id", sessionId)));
    }

    JSONObject gateBlock(JSONObject body) throws IOException {
        return Json.object(api.call("POST", PREFIX + "/gate-block", body));
    }

    JSONObject modelOverride(String toolCallId, String modelId) throws IOException {
        return Json.object(api.call("POST", PREFIX + "/survey-model-override",
            Json.obj("tool_call_id", toolCallId, "model_id", modelId == null ? "" : modelId)));
    }

    JSONObject analyze(JSONObject body) throws IOException {
        // A six-step chain can run for a while; analysis is single-question so keep the default timeout.
        return Json.object(api.call("POST", PREFIX + "/analyze", body));
    }

    JSONObject analysis(String toolCallId, int questionIndex) throws IOException {
        return Json.object(api.call("GET", PREFIX + "/analysis?tool_call_id=" + ApiClient.enc(toolCallId)
            + "&question_index=" + questionIndex, null));
    }

    JSONObject cancelAnalysis(String toolCallId, String requestId, int questionIndex) throws IOException {
        return Json.object(api.call("POST", PREFIX + "/analyze/cancel",
            Json.obj("tool_call_id", toolCallId, "request_id", requestId == null ? "" : requestId, "question_index", questionIndex)));
    }

    // ─────────────────────────────── settings ───────────────────────────────

    JSONObject effectiveConfig(String agentId) throws IOException {
        String query = "?agent_id=" + ApiClient.enc(agentId == null ? "" : agentId);
        return Json.object(api.call("GET", PREFIX + "/effective-config" + query, null));
    }

    JSONObject prefs() throws IOException {
        JSONObject response = Json.object(api.call("GET", PREFIX + "/prefs", null));
        JSONObject prefs = response.optJSONObject("prefs");
        return prefs == null ? new JSONObject() : prefs;
    }

    /** Merge-patch; response {ok, prefs, rejected[]}. */
    JSONObject savePrefs(JSONObject patch) throws IOException {
        return Json.object(api.call("POST", PREFIX + "/prefs", patch));
    }

    JSONObject libs() throws IOException {
        return Json.object(api.call("GET", PREFIX + "/libs", null));
    }

    JSONObject paramSets() throws IOException {
        return Json.object(api.call("GET", PREFIX + "/param-sets", null));
    }

    JSONObject saveParamSet(JSONObject body) throws IOException {
        return Json.object(api.call("POST", PREFIX + "/param-sets", body));
    }

    JSONObject deleteParamSet(String id, boolean force) throws IOException {
        return Json.object(api.call("DELETE", PREFIX + "/param-sets?id=" + ApiClient.enc(id) + "&force=" + force, null));
    }

    JSONObject notifyProfiles() throws IOException {
        return Json.object(api.call("GET", PREFIX + "/notify-profiles", null));
    }

    JSONObject saveNotifyProfile(JSONObject body) throws IOException {
        return Json.object(api.call("POST", PREFIX + "/notify-profiles", body));
    }

    JSONObject deleteNotifyProfile(String id, boolean force) throws IOException {
        return Json.object(api.call("DELETE", PREFIX + "/notify-profiles?id=" + ApiClient.enc(id) + "&force=" + force, null));
    }

    JSONObject schedules() throws IOException {
        return Json.object(api.call("GET", PREFIX + "/schedules", null));
    }

    JSONObject saveSchedule(JSONObject body) throws IOException {
        return Json.object(api.call("POST", PREFIX + "/schedules", body));
    }

    JSONObject deleteSchedule(String id) throws IOException {
        return Json.object(api.call("DELETE", PREFIX + "/schedules?id=" + ApiClient.enc(id), null));
    }

    /** action = "pause" (minutes required) or "resume". */
    JSONObject pauseSchedule(String id, String action, int minutes) throws IOException {
        JSONObject body = Json.obj("id", id, "action", action);
        if ("pause".equals(action)) Json.put(body, "minutes", minutes);
        return Json.object(api.call("POST", PREFIX + "/schedules/pause", body));
    }

    JSONObject templates() throws IOException {
        return Json.object(api.call("GET", PREFIX + "/templates", null));
    }

    JSONObject saveTemplate(JSONObject body) throws IOException {
        return Json.object(api.call("POST", PREFIX + "/templates", body));
    }

    JSONObject deleteTemplate(String id) throws IOException {
        return Json.object(api.call("DELETE", PREFIX + "/templates/" + ApiClient.enc(id), null));
    }

    JSONObject backups() throws IOException {
        return Json.object(api.call("GET", PREFIX + "/config/backups", null));
    }

    JSONObject backup(String label) throws IOException {
        return Json.object(api.call("POST", PREFIX + "/config/backup", Json.obj("label", label == null ? "" : label)));
    }

    JSONObject restore(String name) throws IOException {
        return Json.object(api.call("POST", PREFIX + "/config/restore", Json.obj("name", name)));
    }

    JSONObject deleteBackup(String name) throws IOException {
        return Json.object(api.call("DELETE", PREFIX + "/config/backup", Json.obj("name", name)));
    }

    JSONObject exportConfig() throws IOException {
        return Json.object(api.call("GET", PREFIX + "/config/export", null));
    }

    JSONObject importConfig(JSONObject payload) throws IOException {
        return Json.object(api.call("POST", PREFIX + "/config/import", Json.obj("payload", payload)));
    }

    JSONObject staleSurveys() throws IOException {
        return Json.object(api.call("GET", PREFIX + "/stale-surveys", null));
    }

    JSONObject staleRelease(JSONObject body) throws IOException {
        return Json.object(api.call("POST", PREFIX + "/stale-surveys/release", body));
    }

    JSONObject staleTerminate(JSONObject body) throws IOException {
        return Json.object(api.call("POST", PREFIX + "/stale-surveys/terminate", body));
    }

    JSONObject notifyChannels() throws IOException {
        return Json.object(api.call("GET", PREFIX + "/notify/channels", null));
    }

    JSONObject notifyTest(String channel) throws IOException {
        return Json.object(api.call("POST", PREFIX + "/notify/test", Json.obj("channel", channel)));
    }

    JSONObject notifyTestLog() throws IOException {
        return Json.object(api.call("GET", PREFIX + "/notify/test-log", null));
    }

    void heartbeat(String sessionId) throws IOException {
        api.call("POST", PREFIX + "/heartbeat", Json.obj("session_id", sessionId == null ? "" : sessionId));
    }

    // ─────────────────────────────── helpers ───────────────────────────────

    static boolean isAvailable(Object pluginsResponse) {
        JSONArray list = PluginCatalog.list(pluginsResponse);
        for (int i = 0; i < list.length(); i++) {
            JSONObject entry = list.optJSONObject(i);
            if (entry != null && PLUGIN_ID.equals(PluginCatalog.id(entry))) return entry.optBoolean("enabled", true);
        }
        return false;
    }

    /** Flattens the host's /models payload into [{id:"provider:model", label, provider}] rows. */
    static JSONArray modelOptions(Object providersResponse) {
        JSONArray out = new JSONArray();
        JSONArray providers = providersResponse instanceof JSONArray a ? a : Json.array(providersResponse);
        for (int i = 0; i < providers.length(); i++) {
            JSONObject provider = providers.optJSONObject(i);
            if (provider == null || !provider.optBoolean("enabled", true)) continue;
            String pid = Json.str(provider, "id");
            if (pid.isEmpty()) continue;
            String providerName = Json.str(provider, "name", pid);
            JSONArray hidden = Json.array(provider.opt("hidden_model_ids"));
            java.util.Set<String> hiddenIds = new java.util.HashSet<>();
            for (int h = 0; h < hidden.length(); h++) hiddenIds.add(hidden.optString(h));
            for (String key : new String[]{"models", "extra_models"}) {
                JSONArray models = Json.array(provider.opt(key));
                for (int j = 0; j < models.length(); j++) {
                    JSONObject model = models.optJSONObject(j);
                    if (model == null) continue;
                    String mid = Json.str(model, "id");
                    if (mid.isEmpty() || hiddenIds.contains(mid)) continue;
                    String name = Json.str(model, "name", mid);
                    out.put(Json.obj("id", pid + ":" + mid, "label", name, "provider", providerName));
                }
            }
        }
        return out;
    }

    static String modelLabel(JSONArray options, String id) {
        if (id == null || id.isEmpty()) return "跟随默认";
        for (int i = 0; i < options.length(); i++) {
            JSONObject item = options.optJSONObject(i);
            if (item != null && id.equals(Json.str(item, "id"))) {
                String provider = Json.str(item, "provider");
                String label = Json.str(item, "label", id);
                return provider.isEmpty() ? label : label + " · " + provider;
            }
        }
        return id;
    }

    static String friendlyError(Exception e) {
        if (e instanceof ApiClient.ApiException a) {
            if (a.status == 404) {
                String message = a.getMessage() == null ? "" : a.getMessage().trim();
                return message.isEmpty() || message.equalsIgnoreCase("Not Found") || message.equalsIgnoreCase("HTTP 404")
                    ? "问卷工具插件未安装或未启用，请先在插件管理中启用" : message;
            }
            if (a.status == 401) return "登录已过期，请重新登录";
            if (a.status == 503) return "问卷工具插件尚未就绪，请稍后重试";
        }
        return StatusText.friendly(e);
    }

    /** Text of the rejected[] entries returned by POST /prefs. */
    static String rejectedText(JSONObject response) {
        JSONArray rejected = Json.array(response.opt("rejected"));
        if (rejected.length() == 0) return "";
        List<String> parts = new ArrayList<>();
        for (int i = 0; i < rejected.length(); i++) {
            Object item = rejected.opt(i);
            if (item instanceof JSONObject o) {
                String key = Json.str(o, "key");
                String reason = Json.str(o, "reason", Json.text(o.opt("message")));
                parts.add((key.isEmpty() ? "" : key + "：") + reason);
            } else {
                parts.add(Json.text(item));
            }
        }
        return String.join("；", parts);
    }
}
