package cn.qwenpaw.android;

import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.ProgressBar;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.FileProvider;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import okhttp3.*;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;

/**
 * User-confirmed updates from this repository's GitHub Releases only.
 *
 * <p>No update SDK is involved and nothing is downloaded without a tap. Startup performs one
 * anonymized metadata probe; failures are silent. The APK is downloaded only after the user
 * taps download, then its SHA-256 asset and package identity/signature are checked before the
 * system installer is opened. The installer still requires its own confirmation.
 */
final class AppUpdater {
    /** The certificate baked into release.yml's signing secret. */
    private static final String RELEASE_CERT_SHA256="951f79104ea6d42cfd788f8128923282667e98797440ed0055f2fecba268117f";
    private static final String USER_AGENT="QwenPaw-Android";
    private static final int MAX_METADATA_BYTES=2*1024*1024;

    private final AppCompatActivity activity;
    private final SharedPreferences prefs;
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final OkHttpClient http=new OkHttpClient.Builder().connectTimeout(15,TimeUnit.SECONDS)
        .readTimeout(30,TimeUnit.SECONDS).callTimeout(10,TimeUnit.MINUTES)
        .followRedirects(false).followSslRedirects(false).build();
    private volatile Call call;
    private volatile boolean closed,busy,cancelled;
    private AlertDialog dialog;
    private final File apk;
    private boolean awaitingPermission;
    private UpdateRelease pendingRelease;

    AppUpdater(AppCompatActivity activity){
        this.activity=activity;prefs=activity.getSharedPreferences("app_updates",0);
        File directory=new File(activity.getCacheDir(),"updates");directory.mkdirs();
        apk=new File(directory,"update.apk");
        awaitingPermission=prefs.getBoolean("awaiting_install_permission",false);
    }

    private PackageInfo installed()throws Exception{return activity.getPackageManager().getPackageInfo(activity.getPackageName(),0);}
    static long code(PackageInfo info){return Build.VERSION.SDK_INT>=28?info.getLongVersionCode():info.versionCode;}
    String version(){try{return installed().versionName;}catch(Exception e){return "";}}
    private boolean alive(){return !closed&&!activity.isFinishing()&&!activity.isDestroyed();}
    private void ui(Runnable action){activity.runOnUiThread(()->{if(alive())action.run();});}
    private void toast(String text){Toast.makeText(activity,text,Toast.LENGTH_LONG).show();}

    void check(boolean manual){
        if(!alive()||!activity.getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))return;
        if(busy){if(manual)toast("正在检查或下载更新，请稍候");return;}
        PawApplication app=(PawApplication)activity.getApplication();
        if(!manual){
            if(!app.startupUpdateCheckStarted.compareAndSet(false,true))return;
            android.util.Log.i("AppUpdater","Checking GitHub Releases on process start");
        }
        busy=true;cancelled=false;
        if(manual)toast("正在检查新版本…");
        io.execute(()->{
            try{
                PackageInfo local=installed();
                UpdateRelease release=fetchLatest();
                if(release!=null&&release.version.code<=code(local))release=null;
                UpdateRelease result=release;
                String localVersion=local.versionName==null?"":local.versionName;
                if(!manual)android.util.Log.i("AppUpdater","Startup update check completed");
                ui(()->{
                    if(!activity.getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))return;
                    if(result==null){if(manual)toast("当前已是最新版本 "+localVersion);return;}
                    showUpdate(result,localVersion,manual);
                });
            }catch(UpdateRelease.MissingAsset e){
                if(manual)ui(()->toast("最新版本没有可用的 APK 安装包，暂时无法更新"));
            }catch(Exception e){
                android.util.Log.w("AppUpdater","Update check failed",e);
                if(manual)ui(()->toast(message(e,"检查更新失败，请检查网络后重试")));
            }finally{busy=false;}
        });
    }

    /** Latest formal release, with a fixed-URL fallback when anonymous GitHub API is limited. */
    private UpdateRelease fetchLatest()throws Exception{
        HttpText latest=api(UpdateRelease.API_LATEST);
        if(latest.code==403||latest.code==429)return directLatest();
        if(latest.code==200){
            try{
                return UpdateRelease.fromApi(new JSONObject(latest.body));
            }catch(UpdateRelease.MissingAsset e){
                // The latest release is "current" but incomplete. Do not silently offer an older APK.
                throw e;
            }catch(UpdateRelease.NotEligible|org.json.JSONException e){
                // Fall through to the list endpoint, then the web redirect.
            }
        }else if(latest.code!=404){
            throw new IOException("GitHub 更新服务暂时不可用（HTTP "+latest.code+"）");
        }

        HttpText list=api(UpdateRelease.API_RELEASES);
        if(list.code==403||list.code==429)return directLatest();
        if(list.code==200){
            try{return UpdateRelease.fromApiList(new JSONArray(list.body));}
            catch(UpdateRelease.NotEligible e){return null;}
        }
        if(list.code==404)return null;
        throw new IOException("GitHub 更新服务暂时不可用（HTTP "+list.code+"）");
    }

    /** Fixed download path used only after API rate limiting; tag comes from the latest redirect. */
    private UpdateRelease directLatest()throws IOException{
        android.util.Log.i("AppUpdater","GitHub API limited; falling back to release redirect");
        String tag=latestTagFromWeb();
        UpdateVersion parsed=UpdateVersion.parseTag(tag);
        String base=UpdateRelease.DOWNLOAD_BASE+parsed.tag+"/";
        long size=headSize(base+UpdateRelease.apkName(parsed.name));
        return UpdateRelease.direct(tag,size);
    }

    private String latestTagFromWeb()throws IOException{
        Request request=new Request.Builder().url(UpdateRelease.WEB_LATEST)
            .header("User-Agent",USER_AGENT).header("Accept","text/html").build();
        try(Response response=http.newCall(request).execute()){
            if(response.isRedirect()){
                String tag=UpdateRelease.tagFromLocation(response.header("Location"));
                if(tag!=null)return tag;
            }
            if(response.isSuccessful()&&response.body()!=null){
                String body=read(response.body().byteStream(),MAX_METADATA_BYTES);
                String tag=UpdateRelease.tagFromLocation(body);
                if(tag!=null)return tag;
            }
            throw new IOException("无法从 GitHub 获取最新版本");
        }
    }

    private HttpText api(String url)throws IOException{
        if(!UpdateRelease.trustedApiUrl(url))throw new IOException("GitHub API 地址不受信任");
        Request request=new Request.Builder().url(url)
            .header("User-Agent",USER_AGENT)
            .header("Accept","application/vnd.github+json")
            .header("X-GitHub-Api-Version","2022-11-28").build();
        call=http.newCall(request);
        try(Response response=call.execute()){
            String body=response.body()==null?"":read(response.body().byteStream(),MAX_METADATA_BYTES);
            return new HttpText(response.code(),body);
        }
    }

    private long headSize(String url)throws IOException{
        if(!UpdateRelease.trustedAssetUrl(url))return 0;
        OkHttpClient redirected=http.newBuilder().followRedirects(true).followSslRedirects(true).build();
        Request request=new Request.Builder().url(url).head().header("User-Agent",USER_AGENT).build();
        try(Response response=redirected.newCall(request).execute()){
            if(!response.isSuccessful()||!UpdateRelease.trustedAssetUrl(response.request().url().toString()))return 0;
            return response.body()==null?0:Math.max(0,response.body().contentLength());
        }catch(Exception e){return 0;}
    }

    private String fetchText(String url,long max)throws IOException{
        try(Response response=get(url)){
            if(!response.isSuccessful()||response.body()==null)throw new IOException("校验文件下载失败");
            return read(response.body().byteStream(),max);
        }
    }

    private Response get(String initial)throws IOException{
        String url=initial;
        for(int i=0;i<6;i++){
            if(cancelled||closed)throw new IOException("已取消");
            if(!UpdateRelease.trustedAssetUrl(url))throw new IOException("下载地址不受信任");
            call=http.newCall(new Request.Builder().url(url).header("User-Agent",USER_AGENT).header("Accept","*/*").build());
            Response response=call.execute();
            if(!response.isRedirect())return response;
            String location=response.header("Location");
            HttpUrl next=location==null?null:response.request().url().resolve(location);
            response.close();
            if(next==null)throw new IOException("下载链接无效");
            url=next.toString();
        }
        throw new IOException("下载重定向次数过多");
    }

    private void showUpdate(UpdateRelease release,String localVersion,boolean manual){
        if(!alive()||(dialog!=null&&dialog.isShowing()))return;
        long last=prefs.getLong("last_prompt_code",0),ignored=prefs.getLong("ignored_code",0);
        if(!UpdateRelease.shouldPrompt(manual,last,ignored,release.version.code))return;
        ChatController chat=((PawApplication)activity.getApplication()).chat;
        if(!manual&&chat!=null&&(chat.running||chat.busy||chat.uploads>0))return;
        if(!manual)prefs.edit().putLong("last_prompt_code",release.version.code).apply();
        String size=release.size>0?String.format(Locale.ROOT,"%.1f MB",release.size/1048576.0):"大小未知";
        String notes=release.notes==null||release.notes.isBlank()?"暂无更新说明":release.notes.trim();
        String message="当前版本 v"+localVersion+"\n新版本 v"+release.version.name+"\n安装包 "+size+
            "\n\n"+notes+"\n\n下载完成后会校验 SHA-256、包名与签名，再由系统安装器确认安装。";
        MaterialAlertDialogBuilder builder=new MaterialAlertDialogBuilder(activity)
            .setTitle("发现新版本 v"+release.version.name)
            .setMessage(message)
            .setPositiveButton("下载更新",(d,w)->download(release))
            .setNegativeButton("稍后",null)
            .setNeutralButton("跳过此版本",(d,w)->prefs.edit().putLong("ignored_code",release.version.code).apply());
        dialog=builder.show();
    }

    private void download(UpdateRelease release){
        if(busy)return;busy=true;cancelled=false;pendingRelease=release;
        ProgressBar progress=new ProgressBar(activity,null,android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);if(release.size<=0)progress.setIndeterminate(true);
        MaterialAlertDialogBuilder builder=new MaterialAlertDialogBuilder(activity)
            .setTitle("正在下载 "+release.version.name).setView(progress)
            .setMessage("下载完成后会校验 SHA-256 并交给系统安装器。").setCancelable(false)
            .setNegativeButton("取消",(d,w)->{cancelled=true;if(call!=null)call.cancel();});
        dialog=builder.show();
        io.execute(()->{
            File partial=new File(apk.getParentFile(),"update.part");
            try{
                String hashText=fetchText(release.sha256Url,4096);
                String expected=UpdateRelease.parseSha256(hashText);
                if(expected==null)throw new IOException("发布页 SHA-256 文件格式不正确");
                MessageDigest digest=MessageDigest.getInstance("SHA-256");
                long total=0;int last=-1;
                try(Response response=get(release.apkUrl)){
                    if(!response.isSuccessful()||response.body()==null)throw new IOException("安装包下载失败，请重试");
                    long length=response.body().contentLength();
                    if(length>UpdateRelease.MAX_APK_BYTES)throw new IOException("安装包过大");
                    try(InputStream in=response.body().byteStream();OutputStream out=new FileOutputStream(partial)){
                        byte[] bytes=new byte[32768];int n;
                        while((n=in.read(bytes))!=-1){
                            if(closed||cancelled)throw new IOException("已取消");
                            total+=n;
                            if(total>UpdateRelease.MAX_APK_BYTES||(release.size>0&&total>release.size))
                                throw new IOException("安装包大小与发布信息不一致");
                            out.write(bytes,0,n);digest.update(bytes,0,n);
                            if(release.size>0){
                                int percent=(int)(total*100/release.size);
                                if(percent!=last){last=percent;ui(()->progress.setProgress(percent));}
                            }
                        }
                    }
                }
                if(release.size>0&&total!=release.size)throw new IOException("安装包大小与发布信息不一致");
                String actual=UpdateRelease.sha256(digest.digest());
                if(!UpdateRelease.sha256Matches(expected,actual))throw new IOException("安装包 SHA-256 校验失败，请重新下载");
                validatePackage(partial,release.version.code);
                if(apk.exists()&&!apk.delete())throw new IOException("无法替换旧下载文件");
                if(!partial.renameTo(apk))throw new IOException("无法保存安装包");
                prefs.edit().putLong("pending_code",release.version.code)
                    .putString("pending_sha256",expected).apply();
                ui(()->{if(dialog!=null)dialog.dismiss();offerInstall();});
            }catch(Exception e){
                android.util.Log.w("AppUpdater","Update download or verification failed",e);
                ui(()->{if(dialog!=null)dialog.dismiss();if(!cancelled)showFailure(release,e);});
            }finally{partial.delete();busy=false;}
        });
    }

    private void showFailure(UpdateRelease release,Exception error){
        boolean signature=error instanceof SignatureMismatch;
        MaterialAlertDialogBuilder builder=new MaterialAlertDialogBuilder(activity)
            .setTitle(signature?"需要先卸载旧版本":"更新未完成")
            .setMessage(signature
                ?"安装包的签名与当前应用不一致。新版本使用正式发布证书，无法覆盖安装旧测试包。\n\n请先卸载当前应用，再从 GitHub Release 页面重新下载 APK 安装；卸载会清除本机登录状态与本地缓存。"
                :message(error,"下载失败，请检查网络后重试"));
        if(signature)builder.setPositiveButton("知道了",null);
        else builder.setPositiveButton("重试",(d,w)->download(release)).setNegativeButton("稍后",null);
        dialog=builder.show();
    }

    private void offerInstall(){
        if(!activity.getPackageManager().canRequestPackageInstalls()){
            MaterialAlertDialogBuilder builder=new MaterialAlertDialogBuilder(activity)
                .setTitle("允许安装更新")
                .setMessage("请在系统设置中允许 QwenPaw 安装应用，返回后会打开系统安装确认页。")
                .setPositiveButton("前往设置",(d,w)->{
                    awaitingPermission=true;prefs.edit().putBoolean("awaiting_install_permission",true).apply();
                    try{activity.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+activity.getPackageName())));}
                    catch(Exception e){awaitingPermission=false;prefs.edit().remove("awaiting_install_permission").apply();toast("请在系统设置中手动允许安装应用");}
                }).setNegativeButton("稍后",null);
            dialog=builder.show();
        }else install();
    }

    void resume(){
        if(awaitingPermission){
            awaitingPermission=false;prefs.edit().remove("awaiting_install_permission").apply();
            if(activity.getPackageManager().canRequestPackageInstalls())install();
            else toast("尚未允许安装更新，可稍后在系统设置中开启后再检查更新");
        }
    }

    private void install(){
        if(closed)return;
        io.execute(()->{
            try{
                String expected=prefs.getString("pending_sha256","");
                MessageDigest digest=MessageDigest.getInstance("SHA-256");
                try(InputStream in=new FileInputStream(apk)){byte[] bytes=new byte[32768];int n;while((n=in.read(bytes))!=-1)digest.update(bytes,0,n);}
                if(expected.isEmpty()||!UpdateRelease.sha256Matches(expected,UpdateRelease.sha256(digest.digest())))
                    throw new IOException("下载文件已变化，请重新下载");
                validatePackage(apk,prefs.getLong("pending_code",0));
                ui(()->{
                    try{
                        Uri uri=FileProvider.getUriForFile(activity,activity.getPackageName()+".updates",apk);
                        Intent intent=new Intent(Intent.ACTION_VIEW)
                            .setDataAndType(uri,"application/vnd.android.package-archive")
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        activity.startActivity(intent);
                    }catch(Exception e){toast("无法打开系统安装器，请稍后重试");}
                });
            }catch(Exception e){
                android.util.Log.w("AppUpdater","Install verification failed",e);
                ui(()->{
                    if(e instanceof SignatureMismatch)showFailure(pendingRelease,e);
                    else toast(message(e,"安装包无法验证，请重新下载"));
                });
            }
        });
    }

    private void validatePackage(File file,long expectedCode)throws Exception{
        PackageManager pm=activity.getPackageManager();
        int flags=PackageManager.GET_SIGNATURES;
        if(Build.VERSION.SDK_INT>=28)flags|=PackageManager.GET_SIGNING_CERTIFICATES;
        PackageInfo archive=pm.getPackageArchiveInfo(file.getAbsolutePath(),flags);
        PackageInfo local=pm.getPackageInfo(activity.getPackageName(),flags);
        if(archive==null||!activity.getPackageName().equals(archive.packageName)||
            code(archive)!=expectedCode||expectedCode<=code(local))
            throw new IOException("安装包名称或版本不匹配");
        Set<String> archiveSignatures=signatures(archive),localSignatures=signatures(local);
        if(!archiveSignatures.equals(localSignatures))throw new SignatureMismatch();
        if(!archiveSignatures.contains(RELEASE_CERT_SHA256))throw new SignatureMismatch();
    }

    private static Set<String> signatures(PackageInfo info)throws Exception{
        Signature[] signatures=Build.VERSION.SDK_INT>=28&&info.signingInfo!=null
            ?info.signingInfo.getApkContentsSigners():info.signatures;
        if(signatures==null||signatures.length==0)throw new IOException("无法读取安装包签名");
        Set<String> result=new HashSet<>();
        for(Signature signature:signatures)
            result.add(UpdateRelease.sha256(signature.toByteArray()));
        if(result.isEmpty())throw new IOException("安装包缺少签名");
        return result;
    }

    private static String read(InputStream in,long max)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] bytes=new byte[8192];int n;
        while((n=in.read(bytes))!=-1){
            if((long)out.size()+n>max)throw new IOException("响应内容过大");
            out.write(bytes,0,n);
        }
        return out.toString("UTF-8");
    }

    private static String message(Exception e,String fallback){
        return e instanceof IOException&&e.getMessage()!=null&&!e.getMessage().contains("http")
            ?e.getMessage():fallback;
    }

    void close(){closed=true;cancelled=true;if(call!=null)call.cancel();if(dialog!=null)dialog.dismiss();io.shutdownNow();}

    private static final class HttpText{
        final int code;final String body;
        HttpText(int code,String body){this.code=code;this.body=body;}
    }

    private static final class SignatureMismatch extends IOException{}
}
