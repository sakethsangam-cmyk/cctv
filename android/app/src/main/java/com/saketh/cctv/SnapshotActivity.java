package com.saketh.cctv;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.YuvImage;
import android.hardware.Camera;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.InputType;
import android.view.Gravity;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.WindowManager;
import android.widget.*;
import java.io.ByteArrayOutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

@SuppressWarnings("deprecation")
public class SnapshotActivity extends Activity implements SurfaceHolder.Callback {
    private SurfaceView preview;
    private EditText address, token;
    private Spinner selector;
    private TextView status;
    private Button start, stop;
    private Camera camera;
    private boolean surfaceReady;
    private volatile boolean streaming;
    private volatile int generation;
    private long nextFrame;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final AtomicBoolean sending=new AtomicBoolean(false);

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.HORIZONTAL);
        root.setBackgroundColor(0xff0c1420);
        preview=new SurfaceView(this);
        root.addView(preview,new LinearLayout.LayoutParams(0,-1,1.6f));
        ScrollView scroll=new ScrollView(this);
        LinearLayout panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);panel.setPadding(24,16,24,16);
        scroll.addView(panel);root.addView(scroll,new LinearLayout.LayoutParams(0,-1,1f));
        TextView title=new TextView(this);title.setText("Saketh CCTV");title.setTextSize(22);panel.addView(title);
        address=new EditText(this);address.setHint("http://192.168.1.10:8080");address.setSingleLine(true);address.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);panel.addView(address);
        selector=new Spinner(this);selector.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"Camera 1 — Entrance","Camera 2 — Counter"}));panel.addView(selector);
        token=new EditText(this);token.setHint("Camera token");token.setSingleLine(true);token.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);panel.addView(token);
        start=new Button(this);start.setText("Start camera");panel.addView(start);
        stop=new Button(this);stop.setText("Stop camera");stop.setEnabled(false);panel.addView(stop);
        status=new TextView(this);status.setText("Idle • camera is not recording");status.setGravity(Gravity.CENTER_VERTICAL);panel.addView(status);
        TextView help=new TextView(this);help.setText("Keep this app open. Local HTTP sends frequent frames; HTTPS sends remote snapshots every 30 seconds. Camera capture stops when the app leaves the foreground.");panel.addView(help);
        setContentView(root);
        preview.getHolder().addCallback(this);
        start.setOnClickListener(v->{
            if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){
                requestPermissions(new String[]{Manifest.permission.CAMERA},1);return;
            }
            begin();
        });
        stop.setOnClickListener(v->end());
    }
    @Override public void onRequestPermissionsResult(int request,String[] p,int[] result){
        super.onRequestPermissionsResult(request,p,result);
        if(request==1 && result.length>0 && result[0]==PackageManager.PERMISSION_GRANTED)begin();
    }
    private void begin(){
        if(streaming)return;
        if(!surfaceReady){status.setText("Preview is not ready");return;}
        String base=address.getText().toString().trim().replaceAll("/+$","");
        final String secret=token.getText().toString().trim();
        final String id=selector.getSelectedItemPosition()==0?"camera1":"camera2";
        final URL endpoint;
        try{
            URL url=new URL(base);
            if(!("http".equals(url.getProtocol()) || "https".equals(url.getProtocol())) || url.getHost().isEmpty() || url.getUserInfo()!=null || url.getQuery()!=null || url.getRef()!=null || !(url.getPath().isEmpty() || url.getPath().equals("/")) || secret.isEmpty())throw new Exception();
            endpoint=new URL(base+"/api/camera/"+id+"/frame");
        }catch(Exception e){status.setText("Enter the server address and camera token");return;}
        try{
            int rear=-1;Camera.CameraInfo info=new Camera.CameraInfo();
            for(int i=0;i<Camera.getNumberOfCameras();i++){Camera.getCameraInfo(i,info);if(info.facing==Camera.CameraInfo.CAMERA_FACING_BACK){rear=i;break;}}
            camera=Camera.open(rear>=0?rear:0);
            Camera.Parameters params=camera.getParameters();
            Camera.Size chosen=params.getPreviewSize();long best=Long.MAX_VALUE;
            for(Camera.Size s:params.getSupportedPreviewSizes()){
                long diff=Math.abs((long)s.width*s.height-640L*480L);
                if(diff<best){chosen=s;best=diff;}
            }
            params.setPreviewSize(chosen.width,chosen.height);
            params.setPreviewFormat(ImageFormat.NV21);camera.setParameters(params);
            camera.setPreviewDisplay(preview.getHolder());
            final int w=chosen.width,h=chosen.height, session=++generation;
            streaming=true;nextFrame=0;start.setEnabled(false);stop.setEnabled(true);
            address.setEnabled(false);token.setEnabled(false);selector.setEnabled(false);
            camera.setPreviewCallback((bytes,cam)->{
                long now=SystemClock.elapsedRealtime();
                if(!streaming || now<nextFrame || !sending.compareAndSet(false,true))return;
                nextFrame=now+("https".equals(endpoint.getProtocol())?30000:500);
                byte[] frame=bytes.clone();
                worker.execute(()->{
                    HttpURLConnection conn=null;
                    try{
                        if(!streaming || generation!=session)return;
                        ByteArrayOutputStream out=new ByteArrayOutputStream();
                        if(!new YuvImage(frame,ImageFormat.NV21,w,h,null).compressToJpeg(new Rect(0,0,w,h),65,out))throw new Exception("Encode failed");
                        byte[] jpeg=out.toByteArray();
                        conn=(HttpURLConnection)endpoint.openConnection();
                        conn.setInstanceFollowRedirects(false);conn.setConnectTimeout(2500);conn.setReadTimeout(2500);
                        conn.setRequestMethod("POST");conn.setDoOutput(true);
                        conn.setRequestProperty("Content-Type","image/jpeg");conn.setRequestProperty("X-Camera-Token",secret);
                        conn.setFixedLengthStreamingMode(jpeg.length);
                        try(java.io.OutputStream output=conn.getOutputStream()){output.write(jpeg);}
                        int code=conn.getResponseCode();
                        update(session,code==204?"● Streaming live":code==401?"Invalid camera token":"Server error: "+code);
                    }catch(Exception e){update(session,"Connection lost • retrying");}
                    finally{if(conn!=null)conn.disconnect();sending.set(false);}
                });
            });
            camera.startPreview();status.setText("Starting camera…");
        }catch(Exception e){end();status.setText("Could not start camera: "+e.getClass().getSimpleName());}
    }
    private void update(int session,String msg){runOnUiThread(()->{if(streaming&&session==generation)status.setText(msg);});}
    private void end(){
        streaming=false;generation++;
        if(camera!=null){try{camera.setPreviewCallback(null);camera.stopPreview();}catch(Exception ignored){} camera.release();camera=null;}
        start.setEnabled(true);stop.setEnabled(false);address.setEnabled(true);token.setEnabled(true);selector.setEnabled(true);status.setText("Stopped • camera is off");
    }
    @Override protected void onPause(){super.onPause();end();}
    @Override protected void onDestroy(){worker.shutdownNow();super.onDestroy();}
    @Override public void surfaceCreated(SurfaceHolder holder){surfaceReady=true;}
    @Override public void surfaceChanged(SurfaceHolder holder,int format,int width,int height){}
    @Override public void surfaceDestroyed(SurfaceHolder holder){surfaceReady=false;end();}
}
