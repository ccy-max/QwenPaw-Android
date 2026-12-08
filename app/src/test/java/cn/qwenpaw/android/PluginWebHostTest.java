package cn.qwenpaw.android;

import org.junit.Test;

import static org.junit.Assert.*;

public class PluginWebHostTest {
    @Test public void buildsPluginRoute() {
        assertEquals("/apps/agent-kanban", PluginWebHost.route("agent-kanban"));
    }

    @Test public void seedsTokenOnSameOriginBeforeRedirect() {
        String html = PluginWebHost.bootstrapHtml("http://10.0.0.5:19091", "tok'en\\x", "/apps/agent-kanban");
        assertTrue(html.contains("qwenpaw_auth_token"));
        assertTrue(html.contains("localStorage.setItem('qwenpaw_auth_token','tok\\'en\\\\x')"));
        assertTrue(html.contains("location.replace('http://10.0.0.5:19091/apps/agent-kanban')"));
    }

    @Test public void handlesTrailingSlashAndRelativePath() {
        String html = PluginWebHost.bootstrapHtml("https://example.com/", "t", "apps/demo");
        assertTrue(html.contains("location.replace('https://example.com/apps/demo')"));
    }
}
