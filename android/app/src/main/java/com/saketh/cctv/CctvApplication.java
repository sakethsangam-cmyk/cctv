package com.saketh.cctv;

import android.app.Application;
import android.content.Context;
import android.os.Build;
import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import java.util.List;

public class CctvApplication extends Application {
    private static final String PREF="cctv_diagnostics";
    public static void stage(Context context,String stage){
        try{context.getSharedPreferences(PREF,MODE_PRIVATE).edit().putString("stage",stage).apply();}catch(Exception ignored){}
    }
    public static void failure(Context context,Throwable error){
        StringBuilder details=new StringBuilder(error.getClass().getName());
        for(StackTraceElement e:error.getStackTrace()){
            if(e.getClassName().startsWith("com.saketh.cctv")||e.getClassName().startsWith("org.webrtc"))details.append("\n").append(e.getClassName()).append(".").append(e.getMethodName()).append(":").append(e.getLineNumber());
            if(details.length()>1500)break;
        }
        try{context.getSharedPreferences(PREF,MODE_PRIVATE).edit().putString("error",details.toString()).putString("errorStage",context.getSharedPreferences(PREF,MODE_PRIVATE).getString("stage","none")).commit();}catch(Exception ignored){}
    }
    public static String diagnostics(Context context){
        android.content.SharedPreferences p=context.getSharedPreferences(PREF,MODE_PRIVATE);
        String out="Saketh CCTV 2.2\nDevice: "+Build.MANUFACTURER+" "+Build.MODEL+"\nAndroid: "+Build.VERSION.RELEASE+" (API "+Build.VERSION.SDK_INT+")\nLast stage: "+p.getString("stage","none")+"\nError stage: "+p.getString("errorStage","none")+"\nLast Java error: "+p.getString("error","none");
        if(Build.VERSION.SDK_INT>=30)try{
            ActivityManager am=(ActivityManager)context.getSystemService(Context.ACTIVITY_SERVICE);
            List<ApplicationExitInfo> exits=am.getHistoricalProcessExitReasons(context.getPackageName(),0,3);
            for(ApplicationExitInfo e:exits)if(e.getReason()==ApplicationExitInfo.REASON_CRASH||e.getReason()==ApplicationExitInfo.REASON_CRASH_NATIVE||e.getReason()==ApplicationExitInfo.REASON_ANR){
                out+="\nMost recent OS crash reason: "+e.getReason()+" (status "+e.getStatus()+")";break;
            }
        }catch(Exception ignored){}
        return out;
    }
    @Override public void onCreate(){
        super.onCreate();
        Thread.UncaughtExceptionHandler previous=Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread,err)->{
            failure(this,err);
            if(previous!=null)previous.uncaughtException(thread,err);
            else android.os.Process.killProcess(android.os.Process.myPid());
        });
    }
}
