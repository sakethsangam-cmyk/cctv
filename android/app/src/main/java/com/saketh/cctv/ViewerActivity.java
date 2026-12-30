package com.saketh.cctv;
import android.app.Activity;
import android.os.Bundle;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebResourceRequest;
import android.net.Uri;
import android.widget.LinearLayout;
import android.widget.Button;

public class ViewerActivity extends Activity {
    private WebView web;
    private static final String HOST="cctv-delta-lac.vercel.app";
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        Button back=new Button(this);back.setText("Back to camera controls");root.addView(back);back.setOnClickListener(v->finish());
        web=new WebView(this);root.addView(web,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setAllowFileAccess(false);web.getSettings().setAllowContentAccess(false);
        web.getSettings().setMediaPlaybackRequiresUserGesture(false);
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){return !allowed(r.getUrl());}
            @Override public boolean shouldOverrideUrlLoading(WebView v,String url){return !allowed(Uri.parse(url));}
        });
        web.loadUrl("https://"+HOST+"/live.html");
    }
    private boolean allowed(Uri uri){return "https".equals(uri.getScheme())&&HOST.equals(uri.getHost())&&"/live.html".equals(uri.getPath());}
    @Override protected void onDestroy(){if(web!=null){web.stopLoading();web.destroy();web=null;}super.onDestroy();}
}
