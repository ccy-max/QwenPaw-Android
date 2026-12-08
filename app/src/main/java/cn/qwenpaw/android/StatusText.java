package cn.qwenpaw.android;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import javax.net.ssl.SSLException;

/** Maps low-level network failures to short Chinese messages for the status banner. */
final class StatusText {
    private StatusText() {}

    static String friendly(Throwable error) {
        if (error == null) return "连接失败，请重试";
        if (error instanceof ApiClient.ApiException api) {
            String message = api.getMessage();
            if (message == null || message.isBlank()) return "请求失败，请重试";
            int line = message.indexOf('\n');
            return line > 0 ? message.substring(0, line) : message;
        }
        String raw = error.getMessage();
        if (raw != null && containsChinese(raw)) return raw;
        if (error instanceof UnknownHostException) return "无法解析服务器地址，请检查地址或网络";
        if (error instanceof ConnectException) return "无法连接服务器，请检查网络后重试";
        if (error instanceof SocketTimeoutException) return "连接服务器超时，请重试";
        if (error instanceof SSLException) return "安全连接失败，请检查服务器证书";
        String message = error.getMessage();
        if (message != null) {
            String lower = message.toLowerCase(java.util.Locale.ROOT);
            if (lower.contains("unexpected end of stream") || lower.contains("stream was reset")
                || lower.contains("connection reset") || lower.contains("broken pipe")
                || lower.contains("connection closed") || lower.contains("closed"))
                return "连接已中断，请重试";
        }
        return "连接失败，请重试";
    }

    private static boolean containsChinese(String text) {
        for (int i = 0; i < text.length(); i++) {
            char value = text.charAt(i);
            if (value >= 0x4e00 && value <= 0x9fff) return true;
        }
        return false;
    }

    /** True when a status reports a problem rather than progress or success. */
    static boolean isError(String status) {
        return status != null && (status.contains("未确认") || status.contains("生成失败")
            || status.contains("无法") || status.contains("失败"));
    }
}
