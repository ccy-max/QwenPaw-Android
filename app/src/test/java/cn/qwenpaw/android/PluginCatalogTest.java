package cn.qwenpaw.android;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.*;

public class PluginCatalogTest {
    @Test public void normalizesInstalledList() {
        JSONObject installed = Json.obj("id", "demo", "name", "Demo", "version", "1.2.0",
            "plugin_type", "frontend", "enabled", true, "loaded", true);
        assertEquals("demo", PluginCatalog.id(installed));
        assertEquals("Demo", PluginCatalog.name(installed));
        assertEquals("1.2.0", PluginCatalog.version(installed));
        assertEquals("frontend", PluginCatalog.type(installed));
        assertTrue(PluginCatalog.installed(installed));
    }

    @Test public void normalizesCatalogAndMarketEnvelopes() {
        JSONObject response = Json.obj("plugins", Json.arr(Json.obj(
            "plugin_id", "catalog-demo", "name", "Catalog Demo", "version", "2.0.0",
            "description", "A plugin", "author", "Tester", "kind", "tool",
            "install_url", "https://example.com/demo.zip")));
        assertEquals(1, PluginCatalog.list(response).length());
        JSONObject entry = PluginCatalog.list(response).optJSONObject(0);
        assertEquals("catalog-demo", PluginCatalog.id(entry));
        assertEquals("A plugin", PluginCatalog.description(entry));
        assertEquals("https://example.com/demo.zip", PluginCatalog.installSource(entry));
    }

    @Test public void keepsOnlyLatestVersionPerPlugin() {
        JSONArray entries = Json.arr(
            Json.obj("plugin_id", "demo", "version", "0.1.0"),
            Json.obj("plugin_id", "demo", "version", "0.1.2"),
            Json.obj("plugin_id", "demo", "version", "0.1.1"));
        assertEquals(1, PluginCatalog.latest(entries).length());
        assertEquals("0.1.2", PluginCatalog.version(PluginCatalog.latest(entries).optJSONObject(0)));
    }

    @Test public void comparesVersionsNumerically() {
        assertTrue(PluginCatalog.compareVersion("0.1.10", "0.1.2") > 0);
        assertTrue(PluginCatalog.compareVersion("v2.0.0", "1.9.9") > 0);
        assertEquals(0, PluginCatalog.compareVersion("1.0", "1.0.0"));
    }

    @Test public void acceptsPlainArrayAndFallsBackForMissingSource() {
        assertEquals(1, PluginCatalog.list(Json.arr(Json.obj("id", "x"))).length());
        assertEquals("", PluginCatalog.installSource(Json.obj("id", "x")));
    }
}
