package com.saketh.cctv;
import android.app.Activity;
import android.os.Bundle;
import android.os.Build;
import android.Manifest;
import android.content.pm.PackageManager;
import android.webkit.*;
import android.net.Uri;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.Button;
import android.widget.TextView;

public class ViewerActivity extends Activity {
    private WebView web;
    private LinearLayout root;
    private boolean cameraMode;
    private PermissionRequest pending;
    private static final String HOST="cctv-delta-lac.vercel.app";
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        cameraMode=getIntent().getBooleanExtra("compat_camera",false);
        CctvApplication.stage(this,cameraMode?"Opening compatibility camera":"Opening in-app viewer");
        if(cameraMode)getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        Button back=new Button(this);back.setText("Back to camera controls");root.addView(back);back.setOnClickListener(v->finish());setContentView(root);
        try{
            web=new WebView(this);root.addView(web,new LinearLayout.LayoutParams(-1,0,1));
            web.getSettings().setJavaScriptEnabled(true);web.getSettings().setDomStorageEnabled(true);
            web.getSettings().setAllowFileAccess(false);web.getSettings().setAllowContentAccess(false);
            web.getSettings().setMediaPlaybackRequiresUserGesture(false);
            web.setWebChromeClient(new WebChromeClient(){
                @Override public void onPermissionRequest(PermissionRequest request){
                    runOnUiThread(()->{
                        if(!cameraMode||!trusted(request.getOrigin())){request.deny();return;}
                        boolean video=false;for(String x:request.getResources())if(PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(x))video=true;
                        if(!video){request.deny();return;}
                        if(checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED)request.grant(new String[]{PermissionRequest.RESOURCE_VIDEO_CAPTURE});
                        else {if(pending!=null)pending.deny();pending=request;requestPermissions(new String[]{Manifest.permission.CAMERA},7);}
                    });
                }
                @Override public void onPermissionRequestCanceled(PermissionRequest request){if(pending==request)pending=null;}
            });
            web.setWebViewClient(new WebViewClient(){
                @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){return !allowed(r.getUrl());}
                @Override public boolean shouldOverrideUrlLoading(WebView v,String url){return !allowed(Uri.parse(url));}
                @Override public boolean onRenderProcessGone(WebView v,RenderProcessGoneDetail detail){
                    CctvApplication.stage(ViewerActivity.this,"WebView renderer stopped");
                    if(web==v){root.removeView(v);v.destroy();web=null;}
                    showError("Android System WebView stopped. Update it, then reopen live mode.");return true;
                }
                @Override public void onReceivedError(WebView v,WebResourceRequest r,WebResourceError error){
                    if(r.isForMainFrame())CctvApplication.stage(ViewerActivity.this,"Viewer page loading failed");
                }
            });
            web.loadUrl("https://"+HOST+(cameraMode?"/camera.html":"/live.html"));
        }catch(Throwable e){CctvApplication.failure(this,e);showError("Could not open Android WebView. Update Android System WebView and retry.");}
    }
    private void showError(String msg){TextView text=new TextView(this);text.setText(msg);text.setPadding(24,24,24,24);root.addView(text);}
    private boolean trusted(Uri uri){return "https".equals(uri.getScheme())&&HOST.equals(uri.getHost())&&(uri.getPort()==-1||uri.getPort()==443);}
    private boolean allowed(Uri uri){return trusted(uri)&&(cameraMode?"/camera.html":"/live.html").equals(uri.getPath());}
    @Override public void onRequestPermissionsResult(int code,String[] p,int[] grants){
        super.onRequestPermissionsResult(code,p,grants);
        if(code==7&&pending!=null){if(grants.length>0&&grants[0]==PackageManager.PERMISSION_GRANTED)pending.grant(new String[]{PermissionRequest.RESOURCE_VIDEO_CAPTURE});else pending.deny();pending=null;}
    }
    @Override protected void onDestroy(){if(pending!=null){pending.deny();pending=null;}if(web!=null){web.stopLoading();web.destroy();web=null;}super.onDestroy();}
}
