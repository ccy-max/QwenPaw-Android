package cn.qwenpaw.android;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.io.IOException;

import static org.junit.Assert.*;

public class UpdateReleaseTest {
    private static final String BASE="https://github.com/ccy-max/QwenPaw-Android/releases/download/";
    private static final String SHA="a".repeat(64);

    private JSONObject asset(String name,long size)throws Exception{
        return new JSONObject().put("name",name).put("size",size)
            .put("browser_download_url",BASE+"v1.2.3/"+name);
    }
    private JSONObject release(String tag,boolean prerelease,JSONArray assets)throws Exception{
        return new JSONObject().put("tag_name",tag).put("draft",false).put("prerelease",prerelease)
            .put("body","Fixed things\n- item").put("html_url","https://github.com/ccy-max/QwenPaw-Android/releases/tag/"+tag)
            .put("assets",assets);
    }
    private JSONArray assets(String version)throws Exception{
        return new JSONArray().put(asset(UpdateRelease.apkName(version),12345))
            .put(asset(UpdateRelease.shaName(version),100));
    }

    @Test public void parsesStrictGithubTag(){
        UpdateVersion version=UpdateVersion.parseTag("v1.2.3");
        assertEquals("1.2.3",version.name);
        assertEquals(1_010_203L,version.code);
    }
    @Test public void rejectsNonReleaseTags(){
        for(String tag:new String[]{"1.2.3","v1.2","v1.2.3-beta","v1.100.0",""})
            assertThrows(IllegalArgumentException.class,()->UpdateVersion.parseTag(tag));
    }
    @Test public void versionCodeMappingIsMonotonic(){
        assertTrue(UpdateVersion.code(1,1,0)<UpdateVersion.code(1,1,1));
        assertTrue(UpdateVersion.code(1,1,1)<UpdateVersion.code(1,2,0));
        assertTrue(UpdateVersion.code(1,2,0)<UpdateVersion.code(2,0,0));
        // Above the legacy debug timestamp range, so release upgrades debug installs.
        assertTrue(UpdateVersion.code(1,0,0)>899_999L);
    }
    @Test public void comparesVersionsNumerically(){
        assertTrue(UpdateVersion.parseTag("v1.10.0").compareTo(UpdateVersion.parseTag("v1.9.9"))>0);
        assertTrue(UpdateVersion.parseTag("v2.0.0").compareTo(UpdateVersion.parseTag("v1.99.99"))>0);
        assertEquals(0,UpdateVersion.parseTag("v1.2.3").compareTo(UpdateVersion.parseTag("v1.2.3")));
    }

    @Test public void acceptsWorkflowAssets()throws Exception{
        UpdateRelease release=UpdateRelease.fromApi(release("v1.2.3",false,assets("1.2.3")));
        assertEquals("1.2.3",release.version.name);
        assertEquals(12345,release.size);
        assertTrue(release.apkUrl.endsWith("QwenPaw-Android-1.2.3.apk"));
        assertTrue(release.sha256Url.endsWith(".apk.sha256"));
        assertEquals("Fixed things\n- item",release.notes);
    }
    @Test public void ignoresPrerelease(){
        assertThrows(UpdateRelease.NotEligible.class,
            ()->UpdateRelease.fromApi(release("v1.2.3",true,assets("1.2.3"))));
    }
    @Test public void requiresApkAsset(){
        assertThrows(UpdateRelease.MissingAsset.class,
            ()->UpdateRelease.fromApi(release("v1.2.3",false,new JSONArray())));
    }
    @Test public void requiresShaAsset()throws Exception{
        JSONArray onlyApk=new JSONArray().put(asset(UpdateRelease.apkName("1.2.3"),12345));
        assertThrows(UpdateRelease.MissingAsset.class,
            ()->UpdateRelease.fromApi(release("v1.2.3",false,onlyApk)));
    }
    @Test public void doesNotGuessAlternateAssetNames()throws Exception{
        JSONArray publicNames=new JSONArray().put(asset("QwenPaw-Android-Public-1.2.3.apk",12345))
            .put(asset("QwenPaw-Android-Public-1.2.3.sha256",100));
        assertThrows(UpdateRelease.MissingAsset.class,
            ()->UpdateRelease.fromApi(release("v1.2.3",false,publicNames)));
    }
    @Test public void rejectsOversizePackage()throws Exception{
        JSONArray oversized=new JSONArray().put(asset(UpdateRelease.apkName("1.2.3"),UpdateRelease.MAX_APK_BYTES+1))
            .put(asset(UpdateRelease.shaName("1.2.3"),100));
        assertThrows(UpdateRelease.MissingAsset.class,
            ()->UpdateRelease.fromApi(release("v1.2.3",false,oversized)));
    }
    @Test public void rejectsUntrustedAssetHost()throws Exception{
        JSONArray bad=new JSONArray().put(new JSONObject().put("name",UpdateRelease.apkName("1.2.3"))
                .put("size",12345).put("browser_download_url","https://evil.test/a.apk"))
            .put(asset(UpdateRelease.shaName("1.2.3"),100));
        assertThrows(IOException.class,()->UpdateRelease.fromApi(release("v1.2.3",false,bad)));
    }

    @Test public void listPicksHighestFormalVersion()throws Exception{
        JSONArray list=new JSONArray()
            .put(release("v1.2.3",false,assets("1.2.3")))
            .put(release("v1.3.0",false,assets("1.3.0")))
            .put(release("v1.4.0",true,assets("1.4.0")));
        assertEquals("1.3.0",UpdateRelease.fromApiList(list).version.name);
    }
    @Test public void listDoesNotDowngradeWhenHighestLacksAssets()throws Exception{
        JSONArray list=new JSONArray()
            .put(release("v1.2.3",false,assets("1.2.3")))
            .put(release("v1.3.0",false,new JSONArray()));
        assertThrows(UpdateRelease.MissingAsset.class,()->UpdateRelease.fromApiList(list));
    }

    @Test public void parsesSha256FromWorkflowFile(){
        assertEquals(SHA,UpdateRelease.parseSha256(SHA+"  QwenPaw-Android-1.2.3.apk\n"));
        assertEquals(SHA,UpdateRelease.parseSha256("SHA256("+SHA+")"));
        assertNull(UpdateRelease.parseSha256("not a hash"));
        assertNull(UpdateRelease.parseSha256(SHA.substring(1)));
    }
    @Test public void streamingDigestIsHexEncodedNotRehashed()throws Exception{
        byte[] bytes="abc".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        java.security.MessageDigest digest=java.security.MessageDigest.getInstance("SHA-256");
        assertEquals(UpdateRelease.sha256(bytes),UpdateRelease.hex(digest.digest(bytes)));
    }
    @Test public void sha256UsesStandardVector(){
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            UpdateRelease.sha256("abc".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        assertTrue(UpdateRelease.sha256Matches(SHA,SHA.toUpperCase()));
        assertFalse(UpdateRelease.sha256Matches(SHA,"b".repeat(64)));
    }
    @Test public void promptOnceButManualCanReopen(){
        assertTrue(UpdateRelease.shouldPrompt(true,1010103,0,1010103));
        assertFalse(UpdateRelease.shouldPrompt(false,1010103,0,1010103));
        assertFalse(UpdateRelease.shouldPrompt(false,0,1010103,1010103));
        assertTrue(UpdateRelease.shouldPrompt(false,1010103,0,1010104));
    }
    @Test public void readsTagFromGithubRedirect(){
        assertEquals("v1.2.3",UpdateRelease.tagFromLocation("https://github.com/ccy-max/QwenPaw-Android/releases/tag/v1.2.3"));
        assertEquals("v1.2.3",UpdateRelease.tagFromLocation(".../releases/tag/v1.2.3\" class=\"x"));
        assertNull(UpdateRelease.tagFromLocation("https://github.com/ccy-max/QwenPaw-Android/releases/tag/v1.2.3-beta"));
    }
    @Test public void trustsOnlyGithubAssetHosts(){
        assertTrue(UpdateRelease.trustedAssetUrl(BASE+"v1.2.3/QwenPaw-Android-1.2.3.apk"));
        assertTrue(UpdateRelease.trustedAssetUrl("https://release-assets.githubusercontent.com/github-production-release-asset/x"));
        assertTrue(UpdateRelease.trustedAssetUrl("https://objects.githubusercontent.com/x"));
        assertFalse(UpdateRelease.trustedAssetUrl("https://github.com.evil.test/a.apk"));
        assertFalse(UpdateRelease.trustedAssetUrl("http://github.com/a.apk"));
        assertFalse(UpdateRelease.trustedAssetUrl("https://evil.test/a.apk"));
    }
    @Test public void directFallbackUsesExactWorkflowNames()throws Exception{
        UpdateRelease release=UpdateRelease.direct("v1.2.3",0);
        assertTrue(release.apkUrl.endsWith("/v1.2.3/QwenPaw-Android-1.2.3.apk"));
        assertTrue(release.sha256Url.endsWith("/v1.2.3/QwenPaw-Android-1.2.3.apk.sha256"));
        assertEquals("1.2.3",release.version.name);
    }
}
