package cn.qwenpaw.android;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.net.URI;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Metadata for one GitHub Release produced by {@code .github/workflows/release.yml}.
 *
 * <p>There is deliberately no third-party update endpoint here. Only the two assets named
 * {@code QwenPaw-Android-<version>.apk} and {@code QwenPaw-Android-<version>.apk.sha256} are
 * accepted. A release without both assets is not an update.
 */
final class UpdateRelease {
    static final String REPOSITORY="ccy-max/QwenPaw-Android";
    static final String API_LATEST="https://api.github.com/repos/"+REPOSITORY+"/releases/latest";
    static final String API_RELEASES="https://api.github.com/repos/"+REPOSITORY+"/releases?per_page=30";
    static final String WEB_LATEST="https://github.com/"+REPOSITORY+"/releases/latest";
    static final String DOWNLOAD_BASE="https://github.com/"+REPOSITORY+"/releases/download/";
    static final long MAX_APK_BYTES=200L*1024*1024L;
    static final int MAX_NOTES=2000;

    private static final Pattern SHA256=Pattern.compile("(?i)(?<![0-9a-f])([0-9a-f]{64})(?![0-9a-f])");
    private static final Pattern TAG_IN_LOCATION=Pattern.compile("/releases/tag/(v\\d{1,2}\\.\\d{1,2}\\.\\d{1,2})(?![0-9A-Za-z._-])");

    final UpdateVersion version;
    final long size;
    final String apkUrl,sha256Url,notes,pageUrl;

    UpdateRelease(UpdateVersion version,long size,String apkUrl,String sha256Url,String notes,String pageUrl){
        this.version=version;this.size=size;this.apkUrl=apkUrl;this.sha256Url=sha256Url;
        this.notes=notes==null?"":notes;this.pageUrl=pageUrl==null?"":pageUrl;
    }

    static String apkName(String version){return "QwenPaw-Android-"+version+".apk";}
    static String shaName(String version){return apkName(version)+".sha256";}

    /** Parse one release object from {@code /releases/latest} or one element of {@code /releases}. */
    static UpdateRelease fromApi(JSONObject release)throws IOException{
        if(release==null)throw new NotEligible("GitHub Release 为空");
        if(release.optBoolean("draft")||release.optBoolean("prerelease"))throw new NotEligible("不是正式版");
        UpdateVersion version;
        try{version=UpdateVersion.parseTag(release.optString("tag_name"));}
        catch(IllegalArgumentException e){throw new NotEligible(e.getMessage());}
        JSONArray assets=release.optJSONArray("assets");
        JSONObject apk=asset(assets,apkName(version.name));
        JSONObject sha=asset(assets,shaName(version.name));
        if(apk==null||sha==null)throw new MissingAsset("该版本没有 "+apkName(version.name)+" 与 SHA-256 资产");
        long size=apk.optLong("size",0);
        if(size<=0||size>MAX_APK_BYTES)throw new MissingAsset("安装包大小不正确");
        String apkUrl=apk.optString("browser_download_url","");
        String shaUrl=sha.optString("browser_download_url","");
        if(!trustedAssetUrl(apkUrl)||!trustedAssetUrl(shaUrl))throw new IOException("GitHub 安装包地址不受信任");
        String body=release.optString("body","").trim();
        if(body.length()>MAX_NOTES)body=body.substring(0,MAX_NOTES)+"…";
        String page=release.optString("html_url","");
        if(!trustedPageUrl(page))page="https://github.com/"+REPOSITORY+"/releases/tag/"+version.tag;
        return new UpdateRelease(version,size,apkUrl,shaUrl,body,page);
    }

    /**
     * Pick the highest formal release from a list. If that release lacks the APK/SHA assets,
     * {@link MissingAsset} is thrown rather than silently selecting an older version.
     */
    static UpdateRelease fromApiList(JSONArray releases)throws IOException{
        if(releases==null)throw new NotEligible("GitHub Releases 为空");
        JSONObject best=null;
        UpdateVersion bestVersion=null;
        for(int i=0;i<releases.length();i++){
            JSONObject item=releases.optJSONObject(i);
            if(item==null||item.optBoolean("draft")||item.optBoolean("prerelease"))continue;
            UpdateVersion version;
            try{version=UpdateVersion.parseTag(item.optString("tag_name"));}
            catch(IllegalArgumentException ignored){continue;}
            if(bestVersion==null||version.compareTo(bestVersion)>0){best=item;bestVersion=version;}
        }
        if(best==null)throw new NotEligible("没有正式版");
        return fromApi(best);
    }

    /** Fixed-URL path used only after the anonymous GitHub API is rate-limited. */
    static UpdateRelease direct(String tag,long size)throws IOException{
        UpdateVersion version;
        try{version=UpdateVersion.parseTag(tag);}
        catch(IllegalArgumentException e){throw new IOException("GitHub 最新 tag 不是 vX.Y.Z",e);}
        String base=DOWNLOAD_BASE+version.tag+"/";
        return new UpdateRelease(version,size,base+apkName(version.name),base+shaName(version.name),
            "更新说明请前往 GitHub Release 页面查看。","https://github.com/"+REPOSITORY+"/releases/tag/"+version.tag);
    }

    static boolean configured(){return true;}

    static JSONObject asset(JSONArray assets,String name){
        if(assets==null)return null;
        for(int i=0;i<assets.length();i++){
            JSONObject asset=assets.optJSONObject(i);
            if(asset!=null&&name.equals(asset.optString("name")))return asset;
        }
        return null;
    }

    static boolean trustedApiUrl(String value){
        return httpsHost(value,"api.github.com");
    }

    static boolean trustedPageUrl(String value){
        return httpsHost(value,"github.com");
    }

    static boolean trustedAssetUrl(String value){
        try{
            URI uri=new URI(value);
            if(!https(uri)||uri.getUserInfo()!=null)return false;
            String host=uri.getHost();
            return "github.com".equalsIgnoreCase(host)
                ||"objects.githubusercontent.com".equalsIgnoreCase(host)
                ||"release-assets.githubusercontent.com".equalsIgnoreCase(host);
        }catch(Exception e){return false;}
    }

    static boolean trustedWebLatestUrl(String value){
        return httpsHost(value,"github.com");
    }

    private static boolean httpsHost(String value,String host){
        try{
            URI uri=new URI(value);
            return https(uri)&&uri.getUserInfo()==null&&host.equalsIgnoreCase(uri.getHost());
        }catch(Exception e){return false;}
    }

    private static boolean https(URI uri){
        return "https".equalsIgnoreCase(uri.getScheme())
            &&(uri.getPort()==-1||uri.getPort()==443);
    }

    static String parseSha256(String text){
        if(text==null)return null;
        Matcher matcher=SHA256.matcher(text);
        return matcher.find()?matcher.group(1).toLowerCase(Locale.ROOT):null;
    }

    static String sha256(byte[] value){
        try{
            return hex(MessageDigest.getInstance("SHA-256").digest(value));
        }catch(Exception e){throw new IllegalStateException("SHA-256 unavailable",e);}
    }

    /** Hex-encode an already-computed digest; hashing the digest bytes again would be a double hash. */
    static String hex(byte[] hash){
        StringBuilder out=new StringBuilder(hash.length*2);
        for(byte b:hash)out.append(String.format(Locale.ROOT,"%02x",b&255));
        return out.toString();
    }

    static boolean sha256Matches(String expected,String actual){
        return expected!=null&&actual!=null&&expected.equalsIgnoreCase(actual);
    }

    /**
     * Automatic checks prompt at most once per release code. The manual "检查更新" action always
     * reopens the dialog, so a skipped release remains reachable if the user changes their mind.
     */
    static boolean shouldPrompt(boolean manual,long lastPromptCode,long ignoredCode,long candidateCode){
        if(manual)return true;
        return candidateCode!=lastPromptCode&&candidateCode!=ignoredCode;
    }

    static String tagFromLocation(String location){
        if(location==null)return null;
        Matcher matcher=TAG_IN_LOCATION.matcher(location);
        return matcher.find()?matcher.group(1):null;
    }

    static class NotEligible extends IOException{
        NotEligible(String message){super(message);}
    }

    static class MissingAsset extends IOException{
        MissingAsset(String message){super(message);}
    }
}
