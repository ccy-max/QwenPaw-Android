package cn.qwenpaw.android;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.Map;

/** Normalizes installed/catalog/market plugin payloads for the management screens. */
final class PluginCatalog {
    private PluginCatalog() {}

    static JSONArray list(Object response) {
        if (response instanceof JSONArray array) return array;
        if (response instanceof JSONObject object) {
            for (String key : new String[]{"plugins", "items", "results", "data"}) {
                JSONArray array = object.optJSONArray(key);
                if (array != null) return array;
            }
        }
        return new JSONArray();
    }

    static String id(JSONObject entry) {
        return first(entry, "plugin_id", "id", "name");
    }

    static String name(JSONObject entry) {
        return first(entry, "name", "display_name", "title", "plugin_id", "id");
    }

    static String version(JSONObject entry) {
        return first(entry, "version", "latest_version");
    }

    static String description(JSONObject entry) {
        return first(entry, "description", "summary");
    }

    static String author(JSONObject entry) {
        return first(entry, "author", "publisher", "owner");
    }

    static String type(JSONObject entry) {
        return first(entry, "plugin_type", "kind", "type");
    }

    static boolean installed(JSONObject entry) {
        return entry.optBoolean("installed") || entry.optBoolean("loaded");
    }

    static JSONArray latest(JSONArray entries) {
        Map<String, JSONObject> best = new LinkedHashMap<>();
        for (int i = 0; i < entries.length(); i++) {
            JSONObject entry = entries.optJSONObject(i);
            if (entry == null) continue;
            String key = id(entry);
            if (key.isBlank()) key = name(entry);
            JSONObject previous = best.get(key);
            if (previous == null || compareVersion(version(entry), version(previous)) > 0) best.put(key, entry);
        }
        JSONArray result = new JSONArray();
        for (JSONObject entry : best.values()) result.put(entry);
        return result;
    }

    static int compareVersion(String left, String right) {
        String[] a = left.replaceFirst("^[vV]", "").split("\\.");
        String[] b = right.replaceFirst("^[vV]", "").split("\\.");
        int length = Math.max(a.length, b.length);
        for (int i = 0; i < length; i++) {
            int x = i < a.length ? number(a[i]) : 0;
            int y = i < b.length ? number(b[i]) : 0;
            if (x != y) return Integer.compare(x, y);
        }
        return 0;
    }

    private static int number(String value) {
        try { return Integer.parseInt(value.replaceAll("\\D.*$", "")); }
        catch (Exception ignored) { return 0; }
    }

    static String installSource(JSONObject entry) {
        return first(entry, "install_url", "download_url", "source", "url", "zip_url");
    }

    private static String first(JSONObject object, String... keys) {
        for (String key : keys) {
            String value = Json.str(object, key);
            if (!value.isEmpty()) return value;
        }
        return "";
    }
}
