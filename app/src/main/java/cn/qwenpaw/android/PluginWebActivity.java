package cn.qwenpaw.android;

import android.annotation.SuppressLint;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;

/**
 * A minimal WebView host for the official console/plugin routes.
 * The page is seeded on the server origin so plugin bundles can use the same localStorage token.
 */
public final class PluginWebActivity extends AppCompatActivity {
    private ChatController chat;
    private WebView web;
    private String host;

    @SuppressLint("SetJavaScriptEnabled")
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        chat = ((PawApplication) getApplication()).ensureChat();
        if (!chat.loggedIn) { finish(); return; }
        ApiClient api = chat.api();
        host = Uri.parse(api.base).getHost();
        String path = getIntent().getStringExtra("path");
        if (path == null || path.isBlank()) path = "/";
        web = new WebView(this);
        setContentView(web);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        settings.setSupportZoom(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        web.setBackgroundColor(Ui.BG);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (uri.getHost() != null && uri.getHost().equalsIgnoreCase(host)) return false;
                Toast.makeText(PluginWebActivity.this, "仅允许访问当前 QwenPaw 服务器", Toast.LENGTH_SHORT).show();
                return true;
            }
        });
        String html = PluginWebHost.bootstrapHtml(api.base, api.token, path);
        web.loadDataWithBaseURL(api.base.endsWith("/") ? api.base : api.base + "/", html,
            "text/html", "UTF-8", null);
    }

    @Override public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override protected void onDestroy() {
        if (web != null) {
            web.stopLoading();
            web.setWebViewClient(null);
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }
}
