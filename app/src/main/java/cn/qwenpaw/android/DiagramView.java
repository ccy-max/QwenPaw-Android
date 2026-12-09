package cn.qwenpaw.android;

import android.content.Context;
import android.webkit.*;
import androidx.webkit.WebViewAssetLoader;
import org.json.JSONObject;
import java.io.ByteArrayInputStream;

/** Only local diagram assets run here; the application and chat UI are native Android views. */
public final class DiagramView extends WebView {
    public DiagramView(Context context,String source) {
        super(context);
        getSettings().setJavaScriptEnabled(true);
        getSettings().setAllowFileAccess(false);getSettings().setAllowContentAccess(false);
        getSettings().setDomStorageEnabled(false);getSettings().setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        getSettings().setSupportZoom(true);getSettings().setBuiltInZoomControls(true);getSettings().setDisplayZoomControls(false);
        WebViewAssetLoader loader=new WebViewAssetLoader.Builder().addPathHandler("/assets/",new WebViewAssetLoader.AssetsPathHandler(context)).build();
        setWebViewClient(new WebViewClient(){
            @Override public WebResourceResponse shouldInterceptRequest(WebView view,WebResourceRequest request) {
                WebResourceResponse local=loader.shouldInterceptRequest(request.getUrl());
                return local!=null?local:new WebResourceResponse("text/plain","UTF-8",403,"Blocked",java.util.Collections.emptyMap(),new ByteArrayInputStream(new byte[0]));
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest request){return true;}
            @Override public void onPageFinished(WebView view,String url){
                if(url.equals("https://appassets.androidplatform.net/assets/diagram.html")){
                    // The asset ships light colours; repaint it from the live tokens so diagrams
                    // never show a white page inside the dark theme.
                    java.util.function.IntFunction<String> hex=v->String.format("#%06X",0xFFFFFF&v);
                    String bg=hex.apply(Ui.BG),fg=hex.apply(Ui.INK);
                    evaluateJavascript("document.body.style.background='"+bg+"';document.body.style.color='"+fg+"';",null);
                    // Mermaid's palette is baked into the asset; pass the live tokens in so nodes
                    // are legible in dark mode and text scales with the app font setting.
                    int font=Math.round(Ui.ramp(14)*getResources().getDisplayMetrics().density*0.65f);
                    String theme="{primary:'"+hex.apply(Ui.TINT)+"',text:'"+hex.apply(Ui.INK)+"',border:'"+hex.apply(Ui.LINE)
                        +"',line:'"+hex.apply(Ui.MUTED)+"',secondary:'"+hex.apply(Ui.SOFT)+"',tertiary:'"+hex.apply(Ui.BG)
                        +"',fontSize:"+Math.max(10,font)+"}";
                    evaluateJavascript("renderDiagram("+JSONObject.quote(source).replace("\u2028","\\u2028").replace("\u2029","\\u2029")+","+theme+")",null);
                }
            }
        });
        loadUrl("https://appassets.androidplatform.net/assets/diagram.html");
    }
}
