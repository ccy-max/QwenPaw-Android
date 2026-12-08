package cn.qwenpaw.android;

/** Builds the same-origin bootstrap page that seeds the official console token before boot. */
final class PluginWebHost {
    private PluginWebHost() {}

    static String route(String pluginId) {
        return "/apps/" + ApiClient.enc(pluginId);
    }

    static String bootstrapHtml(String base, String token, String path) {
        String root = base.endsWith("/") ? base : base + "/";
        String target = path.startsWith("/") ? root + path.substring(1) : root + path;
        return "<!doctype html><html><head><meta charset=\"utf-8\">"
            + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
            + "</head><body><script>"
            + "try{localStorage.setItem('qwenpaw_auth_token'," + quote(token) + ");"
            + "localStorage.setItem('language','zh');}catch(e){}"
            + "location.replace(" + quote(target) + ");"
            + "</script></body></html>";
    }

    private static String quote(String value) {
        String safe = value == null ? "" : value;
        return "'" + safe.replace("\\", "\\\\").replace("'", "\\'")
            .replace("\n", "\\n").replace("\r", "") + "'";
    }
}
