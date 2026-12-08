package cn.qwenpaw.android;

import org.junit.Test;

import static org.junit.Assert.*;

public class ServerAddressTest {
    @Test public void createsAddressWithPort() {
        assertEquals("http://10.0.0.5:19091", ServerAddress.create("http","10.0.0.5","19091",""));
    }

    @Test public void parsesIpAndPort() {
        assertEquals("http://10.0.0.5:19091", ServerAddress.parse("10.0.0.5:19091","http"));
    }

    @Test public void parsesFullUrlAndPath() {
        assertEquals("https://example.com:8443/base", ServerAddress.parse("https://example.com:8443/base/","http"));
    }

    @Test public void bareHostUsesFallbackScheme() {
        assertEquals("https://example.com", ServerAddress.parse("example.com","https"));
        assertEquals("http://example.com", ServerAddress.parse("example.com","http"));
    }

    @Test public void parsesIpv6WithPort() {
        String value = ServerAddress.parse("[::1]:8080","http");
        assertTrue(value.startsWith("http://[::1]:8080"));
    }

    @Test public void rejectsPortInHostWithFriendlyMessage() {
        try {
            ServerAddress.create("http","10.0.0.5:19091","","");
            fail("expected failure");
        } catch (IllegalArgumentException e) {
            assertEquals("地址格式不正确，可填写 10.0.0.5:19091 或 https://example.com", e.getMessage());
        }
    }

    @Test public void rejectsInvalidPort() {
        try {
            ServerAddress.parse("example.com:70000","http");
            fail("expected failure");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("地址格式不正确") || e.getMessage().contains("端口"));
        }
    }
}
