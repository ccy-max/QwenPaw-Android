package cn.qwenpaw.android;

import okhttp3.HttpUrl;

public final class ServerAddress {
    private ServerAddress() {}

    private static final String FORMAT_HINT = "地址格式不正确，可填写 10.0.0.5:19091 或 https://example.com";

    public static String create(String scheme, String host, String port, String path) {
        if (!scheme.equals("http") && !scheme.equals("https")) throw new IllegalArgumentException("请选择 HTTP 或 HTTPS");
        String cleanHost = host.trim();
        if (cleanHost.startsWith("[") && cleanHost.endsWith("]") && cleanHost.length() > 2)
            cleanHost = cleanHost.substring(1, cleanHost.length() - 1);
        if (cleanHost.isEmpty() || cleanHost.contains("/") || cleanHost.contains("@") || cleanHost.contains("?") || cleanHost.contains("#"))
            throw new IllegalArgumentException("主机只填写 IP 或域名");
        HttpUrl.Builder b;
        try {
            b = new HttpUrl.Builder().scheme(scheme).host(cleanHost);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(FORMAT_HINT);
        }
        if (!port.trim().isEmpty()) {
            int p; try { p=Integer.parseInt(port.trim()); } catch (NumberFormatException e) { throw new IllegalArgumentException("端口须为 1–65535"); }
            if(p<1 || p>65535) throw new IllegalArgumentException("端口须为 1–65535"); b.port(p);
        }
        String prefix = path.trim().replaceAll("^/+|/+$", "");
        if (prefix.contains("?") || prefix.contains("#") || prefix.contains("..")) throw new IllegalArgumentException("路径前缀不能包含查询参数或 ..");
        if (!prefix.isEmpty()) b.addPathSegments(prefix);
        return b.build().toString().replaceAll("/+$", "");
    }

    /**
     * Accepts a full URL, host:port, [ipv6]:port or a bare host and returns a base address.
     * Bare hosts use fallbackScheme so the protocol spinner still decides http/https.
     */
    public static String parse(String raw, String fallbackScheme) {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty()) throw new IllegalArgumentException("请填写服务器地址");
        String scheme = "https".equals(fallbackScheme) ? "https" : "http";
        if (value.contains("://")) {
            HttpUrl url;
            try { url = HttpUrl.get(value); } catch (Exception e) { throw new IllegalArgumentException(FORMAT_HINT); }
            if (!"http".equals(url.scheme()) && !"https".equals(url.scheme()))
                throw new IllegalArgumentException(FORMAT_HINT);
            String path = url.encodedPath().replaceAll("/+$", "");
            return create(url.scheme(), url.host(), String.valueOf(url.port()), path);
        }
        if (value.startsWith("[")) {
            int end = value.indexOf(']');
            if (end < 0) throw new IllegalArgumentException(FORMAT_HINT);
            String host = value.substring(1, end);
            String rest = value.substring(end + 1);
            String port = rest.startsWith(":") ? rest.substring(1) : "";
            if (!rest.isEmpty() && !rest.startsWith(":")) throw new IllegalArgumentException(FORMAT_HINT);
            return create(scheme, host, port, "");
        }
        int first = value.indexOf(':'), last = value.lastIndexOf(':');
        if (first > 0 && first == last) {
            String host = value.substring(0, first), port = value.substring(first + 1);
            if (!port.isEmpty() && port.chars().allMatch(Character::isDigit))
                return create(scheme, host, port, "");
        }
        return create(scheme, value, "", "");
    }
}
