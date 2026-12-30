package com.saketh.cctv;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.View;
import android.widget.*;
import java.util.ArrayList;

public class MainActivity extends Activity {
    private static final int PERMISSIONS=42;
    private EditText token;
    private Spinner camera;
    private TextView status;
    private Button start,stop;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable refresh=new Runnable(){public void run(){
        status.setText(LiveCameraService.status);
        boolean running=LiveCameraService.running;
        start.setEnabled(!running);stop.setEnabled(running);
        token.setEnabled(!running);camera.setEnabled(!running);
        handler.postDelayed(this,700);
    }};
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        CctvApplication.stage(this,"Main screen opened");
        ScrollView scroll=new ScrollView(this);
        LinearLayout panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);panel.setPadding(28,28,28,28);panel.setBackgroundColor(0xff111c2c);
        scroll.addView(panel);setContentView(scroll);
        TextView title=new TextView(this);title.setText("Saketh CCTV");title.setTextSize(29);panel.addView(title);
        TextView desc=new TextView(this);desc.setText("Live camera mode • Keep streaming when you lock the screen. A visible notification stays active while capturing.");panel.addView(desc);
        camera=new Spinner(this);camera.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"Camera 1 — Entrance","Camera 2 — Counter"}));panel.addView(camera);
        token=new EditText(this);token.setHint("Camera token");token.setSingleLine(true);token.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);panel.addView(token);
        start=new Button(this);start.setText("Start background camera");panel.addView(start);
        stop=new Button(this);stop.setText("Stop camera");panel.addView(stop);
        status=new TextView(this);status.setTextSize(16);status.setText(LiveCameraService.status);panel.addView(status);
        Button viewer=new Button(this);viewer.setText("Open live viewer");panel.addView(viewer);
        Button diagnostics=new Button(this);diagnostics.setText("Copy diagnostics");panel.addView(diagnostics);diagnostics.setOnClickListener(v->{android.content.ClipboardManager clipboard=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);clipboard.setPrimaryClip(android.content.ClipData.newPlainText("CCTV diagnostics",CctvApplication.diagnostics(this)));Toast.makeText(this,"Diagnostics copied without credentials",Toast.LENGTH_SHORT).show();});
        Button compat=new Button(this);compat.setText("Compatibility live camera (screen on)");panel.addView(compat);compat.setOnClickListener(v->{if(LiveCameraService.running){Toast.makeText(this,"Stop background camera before using compatibility mode",Toast.LENGTH_SHORT).show();return;}startActivity(new Intent(this,ViewerActivity.class).putExtra("compat_camera",true));});
        Button snapshot=new Button(this);snapshot.setText("Local / snapshot camera (legacy)");panel.addView(snapshot);
        TextView note=new TextView(this);note.setText("Start from this screen. The app stays ready in the background; after two minutes idle, standby checks for a viewer once per minute. Android may end capture if the app is force-stopped, the camera permission is withdrawn, or the device overheats. Reopen and start again after reboot. No microphone access.");panel.addView(note);
        start.setOnClickListener(v->{if(token.getText().toString().trim().isEmpty()){status.setText("Enter the matching camera token");return;}checkPermissionsThenStart();});
        stop.setOnClickListener(v->{stopService(new Intent(this,LiveCameraService.class));token.setText("");status.setText("Stopping camera…");});
        viewer.setOnClickListener(v->{CctvApplication.stage(this,"Live viewer requested");startActivity(new Intent(this,ViewerActivity.class));});
        snapshot.setOnClickListener(v->{if(LiveCameraService.running){Toast.makeText(this,"Stop live camera before using snapshot mode",Toast.LENGTH_SHORT).show();return;}startActivity(new Intent(this,SnapshotActivity.class));});
    }
    private void checkPermissionsThenStart(){
        ArrayList<String> needed=new ArrayList<>();
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)needed.add(Manifest.permission.CAMERA);
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)needed.add(Manifest.permission.POST_NOTIFICATIONS);
        if(!needed.isEmpty()){requestPermissions(needed.toArray(new String[0]),PERMISSIONS);return;}
        launchCamera();
    }
    @Override public void onRequestPermissionsResult(int request,String[] p,int[] results){
        super.onRequestPermissionsResult(request,p,results);
        if(request!=PERMISSIONS)return;
        for(int result:results)if(result!=PackageManager.PERMISSION_GRANTED){Toast.makeText(this,"Camera and visible notification permission are required",Toast.LENGTH_LONG).show();return;}
        if(results.length>0)launchCamera();
    }
    private void launchCamera(){
        if(Build.VERSION.SDK_INT>=24&&!((android.app.NotificationManager)getSystemService(NOTIFICATION_SERVICE)).areNotificationsEnabled()){Toast.makeText(this,"Enable app notifications to start visible monitoring",Toast.LENGTH_LONG).show();return;}
        Intent i=new Intent(this,LiveCameraService.class).setAction(LiveCameraService.START);
        i.putExtra("camera",camera.getSelectedItemPosition()==0?"camera1":"camera2");
        i.putExtra("token",token.getText().toString().trim());
        try{
            if(Build.VERSION.SDK_INT>=26)startForegroundService(i);else startService(i);
            token.setText("");start.setEnabled(false);CctvApplication.stage(this,"Foreground camera requested");
        }catch(Exception e){Toast.makeText(this,"Could not start camera from this screen",Toast.LENGTH_LONG).show();}
    }
    @Override protected void onResume(){super.onResume();handler.removeCallbacks(refresh);handler.post(refresh);}
    @Override protected void onPause(){handler.removeCallbacks(refresh);super.onPause();}
}
