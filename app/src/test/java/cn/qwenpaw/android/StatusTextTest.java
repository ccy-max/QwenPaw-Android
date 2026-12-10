package cn.qwenpaw.android;

import org.junit.Test;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import javax.net.ssl.SSLHandshakeException;

import static org.junit.Assert.assertEquals;

public class StatusTextTest {
    @Test public void mapsUnknownHost() {
        assertEquals("无法解析服务器地址，请检查地址或网络", StatusText.friendly(new UnknownHostException("bad")));
    }

    @Test public void mapsConnectionRefused() {
        assertEquals("无法连接服务器，请检查网络后重试", StatusText.friendly(new ConnectException("refused")));
    }

    @Test public void mapsTimeout() {
        assertEquals("连接服务器超时，请重试", StatusText.friendly(new SocketTimeoutException("timeout")));
    }

    @Test public void mapsSslFailure() {
        assertEquals("安全连接失败，请检查服务器证书", StatusText.friendly(new SSLHandshakeException("cert")));
    }

    @Test public void mapsStreamBreak() {
        assertEquals("连接已中断，请重试",
            StatusText.friendly(new IOException("unexpected end of stream on http://10.0.0.5:19091/...")));
    }

    @Test public void keepsChineseApplicationMessage() {
        assertEquals("文件超过预览大小限制", StatusText.friendly(new IOException("文件超过预览大小限制")));
    }

    @Test public void keepsApiMessageFirstLine() {
        ApiClient.ApiException error = new ApiClient.ApiException(500, "请求失败 (500)\n<html>");
        assertEquals("请求失败 (500)", StatusText.friendly(error));
    }

    @Test public void levelsSeparateLinkTroubleProgressAndQuietInfo() {
        assertEquals(StatusText.LEVEL_LINK, StatusText.level("网络中断，正在重连…",false,0));
        assertEquals(StatusText.LEVEL_LINK, StatusText.level("连接中断，每 30 秒自动重试；也可点击停止或手动重连",false,0));
        assertEquals(StatusText.LEVEL_LINK, StatusText.level("正在恢复连接…",false,0));
        assertEquals(StatusText.LEVEL_ERROR, StatusText.level("发送失败，请检查网络后重试",true,0));
        assertEquals(StatusText.LEVEL_PROGRESS, StatusText.level("正在读取对话…",false,0));
        assertEquals(StatusText.LEVEL_PROGRESS, StatusText.level("已连接",false,2));
        assertEquals(StatusText.LEVEL_INFO, StatusText.level("已连接",false,0));
    }
    @Test public void flagsErrorStatuses() {
        assertEquals(true, StatusText.isError("停止未确认，可再次点击停止"));
        assertEquals(true, StatusText.isError("生成失败，请查看错误信息"));
        assertEquals(false, StatusText.isError("正在读取对话…"));
        assertEquals(false, StatusText.isError("已连接"));
    }
}
