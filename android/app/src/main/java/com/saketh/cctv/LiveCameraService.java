package com.saketh.cctv;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.os.*;
import org.json.*;
import org.webrtc.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

public class LiveCameraService extends Service {
    public static final String START="com.saketh.cctv.START_LIVE",STOP="com.saketh.cctv.STOP_LIVE";
    public static volatile boolean running=false;
    public static volatile String status="Camera stopped";
    private static final String CHANNEL="live_camera";
    private static final String BASE="https://cctv-delta-lac.vercel.app/api/live";
    private static final int NOTIFICATION=109;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private volatile boolean stopping;
    private volatile boolean userStopped;
    private PowerManager.WakeLock wakeLock;
    private EglBase egl;
    private PeerConnectionFactory factory;
    private VideoCapturer capturer;
    private SurfaceTextureHelper texture;
    private VideoSource source;
    private VideoTrack track;
    private PeerConnection pc;
    private boolean captureStarted;
    private String cameraId,token;
    private String lastSession="";
    private long initialServerTime;
    private volatile String captureFailure;
    private boolean useCamera1;
    private static final long PAIRING_MS=120000;

    @Override public IBinder onBind(Intent intent){return null;}
    @Override public void onCreate(){
        super.onCreate();
    }
    private void ensureChannel(){
        if(Build.VERSION.SDK_INT>=26){
          NotificationChannel c=new NotificationChannel(CHANNEL,"Live CCTV camera",NotificationManager.IMPORTANCE_LOW);
          c.setDescription("Visible while CCTV camera is capturing");
          getSystemService(NotificationManager.class).createNotificationChannel(c);
        }
    }
    @Override public int onStartCommand(Intent i,int flags,int id){
        if(i==null||STOP.equals(i.getAction())){userStopped=true;stopping=true;stopSelf();return START_NOT_STICKY;}
        if(!START.equals(i.getAction())||running)return START_NOT_STICKY;
        cameraId=i.getStringExtra("camera");token=i.getStringExtra("token");
        if(!("camera1".equals(cameraId)||"camera2".equals(cameraId))||token==null||token.isEmpty()){stopSelf();return START_NOT_STICKY;}
        running=true;status="Starting visible background camera…";CctvApplication.stage(this,"Starting foreground service");
        try{
            CctvApplication.stage(this,"Creating visible camera notification");
            ensureChannel();
            if(Build.VERSION.SDK_INT>=30)startForeground(NOTIFICATION,note(status),ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA);
            else startForeground(NOTIFICATION,note(status));
            CctvApplication.stage(this,"Foreground camera service active");
            worker.execute(this::runCamera);
        }catch(Exception e){CctvApplication.failure(this,e);running=false;status="Camera startup failed: "+e.getClass().getSimpleName()+". Copy diagnostics.";stopSelf();return START_NOT_STICKY;}
        return START_NOT_STICKY;
    }
    private Notification note(String message){
        Intent open=new Intent(this,MainActivity.class);
        PendingIntent pOpen=PendingIntent.getActivity(this,0,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        Intent stop=new Intent(this,LiveCameraService.class).setAction(STOP);
        PendingIntent pStop=PendingIntent.getService(this,1,stop,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b=Build.VERSION.SDK_INT>=26?new Notification.Builder(this,CHANNEL):new Notification.Builder(this);
        b.setContentTitle("Saketh CCTV • "+("camera1".equals(cameraId)?"Entrance":"Counter"))
         .setContentText(message).setSmallIcon(android.R.drawable.ic_menu_camera)
         .setOngoing(true).setOnlyAlertOnce(true).setContentIntent(pOpen)
         .addAction(android.R.drawable.ic_menu_close_clear_cancel,"Stop camera",pStop);
        return b.build();
    }
    private void update(String s){
        status=s;
        // The explicit stage is saved without credentials or raw server data.
        if(!stopping)try{getSystemService(NotificationManager.class).notify(NOTIFICATION,note(s));}catch(Exception ignored){}
    }
    private JSONObject call(String op,JSONObject body)throws Exception{
        if(stopping)throw new InterruptedException();
        URL url=new URL(BASE+"?op="+op+"&camera="+cameraId+"&role=camera");
        HttpURLConnection c=(HttpURLConnection)url.openConnection();
        try{
          c.setInstanceFollowRedirects(false);c.setConnectTimeout(10000);c.setReadTimeout(10000);c.setRequestProperty("X-Camera-Token",token);
          if(body!=null){
            byte[] bytes=body.toString().getBytes(StandardCharsets.UTF_8);c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");c.setFixedLengthStreamingMode(bytes.length);try(OutputStream out=c.getOutputStream()){out.write(bytes);}
          }
          int code=c.getResponseCode();InputStream in=code>=400?c.getErrorStream():c.getInputStream();
          ByteArrayOutputStream out=new ByteArrayOutputStream();
          if(in!=null)try(InputStream input=in){byte[] b=new byte[4096];int n;while((n=input.read(b))!=-1){out.write(b,0,n);if(out.size()>256*1024)throw new IOException("Signaling response too large");}}
          JSONObject response=new JSONObject(new String(out.toByteArray(),StandardCharsets.UTF_8));
          if(code<200||code>=300)throw new IOException(response.optString("error","Signaling HTTP "+code));
          return response;
        }finally{c.disconnect();}
    }
    private List<PeerConnection.IceServer> iceServers(JSONObject config)throws JSONException{
        List<PeerConnection.IceServer> servers=new ArrayList<>();
        JSONArray items=config.optJSONArray("iceServers");if(items==null)return servers;
        for(int i=0;i<items.length();i++){
            JSONObject item=items.getJSONObject(i);Object urls=item.opt("urls");List<String> list=new ArrayList<>();
            if(urls instanceof JSONArray){JSONArray a=(JSONArray)urls;for(int j=0;j<a.length();j++)list.add(a.getString(j));}
            else if(urls instanceof String)list.add((String)urls);
            if(!list.isEmpty()){
              PeerConnection.IceServer.Builder b=PeerConnection.IceServer.builder(list);
              if(item.has("username"))b.setUsername(item.getString("username"));
              if(item.has("credential"))b.setPassword(item.getString("credential"));
              servers.add(b.createIceServer());
            }
        }
        return servers;
    }
    private void prepareCapture()throws Exception{
        CctvApplication.stage(this,"Initializing WebRTC");
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(getApplicationContext()).createInitializationOptions());
        egl=EglBase.create();
        factory=PeerConnectionFactory.builder()
          .setVideoEncoderFactory(new SoftwareVideoEncoderFactory())
          .setVideoDecoderFactory(new SoftwareVideoDecoderFactory()).createPeerConnectionFactory();
        texture=SurfaceTextureHelper.create("CCTV-Capture",egl.getEglBaseContext());
        source=factory.createVideoSource(false);
        // Camera1 is the compatibility mode for older phones. Camera2 is the fallback.
        useCamera1=true;
        try{startCaptureWith(new Camera1Enumerator(true));}
        catch(Exception e){
            disposeCapturer();
            if(!Camera2Enumerator.isSupported(this))throw e;
            useCamera1=false;startCaptureWith(new Camera2Enumerator(this));
        }
        track=factory.createVideoTrack("cctv-video",source);track.setEnabled(true);
    }
    private void startCaptureWith(CameraEnumerator enumerator)throws Exception{
        CctvApplication.stage(this,useCamera1?"Opening compatibility camera":"Opening Camera2");
        captureFailure=null;
        CountDownLatch opened=new CountDownLatch(1);
        CameraVideoCapturer.CameraEventsHandler events=new CameraVideoCapturer.CameraEventsHandler(){
            public void onCameraError(String error){captureFailure="Camera unavailable";opened.countDown();}
            public void onCameraDisconnected(){captureFailure="Camera disconnected";opened.countDown();}
            public void onCameraFreezed(String error){captureFailure="Camera froze";opened.countDown();}
            public void onCameraOpening(String name){}
            public void onFirstFrameAvailable(){opened.countDown();}
            public void onCameraClosed(){}
        };
        for(String name:enumerator.getDeviceNames())if(enumerator.isBackFacing(name)){capturer=enumerator.createCapturer(name,events);if(capturer!=null)break;}
        if(capturer==null)for(String name:enumerator.getDeviceNames()){capturer=enumerator.createCapturer(name,events);if(capturer!=null)break;}
        if(capturer==null)throw new IOException("No camera available");
        capturer.initialize(texture,getApplicationContext(),source.getCapturerObserver());
        capturer.startCapture(640,480,15);captureStarted=true;
        if(!opened.await(10,TimeUnit.SECONDS))throw new IOException("No camera frame received");
        if(captureFailure!=null)throw new IOException(captureFailure);
    }
    private void disposeCapturer(){
        if(capturer!=null){if(captureStarted)try{capturer.stopCapture();}catch(Exception ignored){}try{capturer.dispose();}catch(Exception ignored){}}
        capturer=null;captureStarted=false;
    }
    private void runCamera(){
        try{
            CctvApplication.stage(this,"Authenticating camera token");
            JSONObject config=call("config",null);initialServerTime=config.optLong("serverTime",0);
            PowerManager pm=(PowerManager)getSystemService(POWER_SERVICE);
            wakeLock=pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"SakethCCTV:LiveCamera");
            wakeLock.setReferenceCounted(false);wakeLock.acquire();
            CctvApplication.stage(this,"Camera authenticated; waiting for viewer");
            boolean first=true;
            while(!stopping){
                update(first?"Ready • waiting for live viewer":"Ready • waiting for viewer to reconnect");
                JSONObject offer=waitOffer();
                if(offer==null)break;
                lastSession=offer.getString("session");
                // Refresh temporary relay credentials before each new connection.
                CctvApplication.stage(this,"Viewer offer received");
                if(factory==null)prepareCapture();
                else if(!captureStarted){disposeCapturer();startCaptureWith(useCamera1?new Camera1Enumerator(true):new Camera2Enumerator(this));}
                if(!first)config=call("config",null);
                try{connect(offer,config);}catch(IOException e){if(!stopping)update("Connection interrupted • waiting for a new viewer");}
                first=false;
                closePeer();
                disposeCapturer();
            }
        }catch(InterruptedException e){Thread.currentThread().interrupt();}
        catch(Throwable e){CctvApplication.failure(this,e);if(!stopping)update(e instanceof LinkageError?"WebRTC native library unavailable for this phone":"Camera stopped: "+(e.getMessage()==null?e.getClass().getSimpleName():e.getMessage()));}
        finally{
            Thread.interrupted();
            closePeer();
            disposeCapturer();
            if(track!=null)try{track.dispose();}catch(Exception ignored){}
            if(source!=null)try{source.dispose();}catch(Exception ignored){}
            if(texture!=null)try{texture.dispose();}catch(Exception ignored){}
            if(factory!=null)try{factory.dispose();}catch(Exception ignored){}
            if(egl!=null)try{egl.release();}catch(Exception ignored){}
            if(wakeLock!=null&&wakeLock.isHeld())wakeLock.release();
            token=null;running=false;if(userStopped)status="Camera stopped";
            stopSelf();
        }
    }
    private JSONObject waitOffer()throws Exception{
        long start=SystemClock.elapsedRealtime();
        while(!stopping){
            try{
                JSONObject offer=call("offer",null).optJSONObject("signal");
                if(offer!=null&&!lastSession.equals(offer.optString("session"))&&(initialServerTime==0||offer.optLong("createdAt")>=initialServerTime-30000))return offer;
            }catch(IOException e){
                if(e.getMessage()!=null&&e.getMessage().contains("Invalid camera token"))throw e;
                update("Network interrupted • will retry");
                Thread.sleep(30000);continue;
            }
            long delay=SystemClock.elapsedRealtime()-start<PAIRING_MS?3000:60000;
            if(delay==60000)update("Standby • camera off; checking for viewer every minute");
            Thread.sleep(delay);
        }
        return null;
    }
    private void connect(JSONObject offer,JSONObject cfg)throws Exception{
        AtomicReference<PeerConnection.IceConnectionState> ice=new AtomicReference<>(PeerConnection.IceConnectionState.NEW);
        CountDownLatch gathering=new CountDownLatch(1);
        PeerConnection.RTCConfiguration rtc=new PeerConnection.RTCConfiguration(iceServers(cfg));
        rtc.sdpSemantics=PeerConnection.SdpSemantics.UNIFIED_PLAN;
        pc=factory.createPeerConnection(rtc,new PeerConnection.Observer(){
            public void onSignalingChange(PeerConnection.SignalingState s){}
            public void onIceConnectionChange(PeerConnection.IceConnectionState s){ice.set(s);}
            public void onIceConnectionReceivingChange(boolean b){}
            public void onIceGatheringChange(PeerConnection.IceGatheringState s){if(s==PeerConnection.IceGatheringState.COMPLETE)gathering.countDown();}
            public void onIceCandidate(IceCandidate c){}
            public void onIceCandidatesRemoved(IceCandidate[] c){}
            public void onAddStream(MediaStream s){}
            public void onRemoveStream(MediaStream s){}
            public void onDataChannel(DataChannel c){}
            public void onRenegotiationNeeded(){}
            public void onAddTrack(RtpReceiver receiver,MediaStream[] streams){}
        });
        if(pc==null)throw new IOException("Could not create WebRTC connection");
        CctvApplication.stage(this,"Negotiating WebRTC session");
        update("Pairing with viewer…");
        JSONObject remote=offer.getJSONObject("description");
        SdpWait setRemote=new SdpWait();pc.setRemoteDescription(setRemote,new SessionDescription(SessionDescription.Type.OFFER,remote.getString("sdp")));setRemote.await();
        pc.addTrack(track,Collections.singletonList("cctv"));
        SdpWait created=new SdpWait();pc.createAnswer(created,new MediaConstraints());created.await();
        SdpWait local=new SdpWait();pc.setLocalDescription(local,created.description);local.await();
        if(pc.iceGatheringState()!=PeerConnection.IceGatheringState.COMPLETE)gathering.await(18,TimeUnit.SECONDS);
        if(stopping)return;
        SessionDescription desc=pc.getLocalDescription();if(desc==null)throw new IOException("Missing SDP answer");
        JSONObject payload=new JSONObject().put("session",offer.getString("session")).put("description",new JSONObject().put("type","answer").put("sdp",desc.description));
        call("answer",payload);
        update("Connecting • encrypted WebRTC video");
        long start=SystemClock.elapsedRealtime(),lost=0;
        boolean connected=false;
        while(!stopping){
            if(captureFailure!=null)throw new IOException(captureFailure);
            PeerConnection.IceConnectionState s=ice.get();
            if(s==PeerConnection.IceConnectionState.CONNECTED||s==PeerConnection.IceConnectionState.COMPLETED){
                if(!connected||lost!=0){CctvApplication.stage(this,"WebRTC connected");update("Live • streaming with screen off supported");}
                connected=true;lost=0;
            }else if(s==PeerConnection.IceConnectionState.FAILED||s==PeerConnection.IceConnectionState.CLOSED){break;}
            else if(s==PeerConnection.IceConnectionState.DISCONNECTED){
                if(lost==0)lost=SystemClock.elapsedRealtime();
                if(SystemClock.elapsedRealtime()-lost>12000)break;
            }
            if(!connected&&SystemClock.elapsedRealtime()-start>45000)break;
            Thread.sleep(1000);
        }
    }
    private void closePeer(){if(pc!=null){try{pc.close();pc.dispose();}catch(Exception ignored){}pc=null;}}
    @Override public void onDestroy(){stopping=true;worker.shutdownNow();if(running){userStopped=true;status="Stopping camera…";}if(Build.VERSION.SDK_INT>=24)stopForeground(STOP_FOREGROUND_REMOVE);else stopForeground(true);super.onDestroy();}
    private static class SdpWait implements SdpObserver{
        final CountDownLatch latch=new CountDownLatch(1);volatile String error;volatile SessionDescription description;
        @Override public void onCreateSuccess(SessionDescription s){description=s;latch.countDown();}
        @Override public void onSetSuccess(){latch.countDown();}
        @Override public void onCreateFailure(String s){error=s;latch.countDown();}
        @Override public void onSetFailure(String s){error=s;latch.countDown();}
        void await()throws Exception{if(!latch.await(15,TimeUnit.SECONDS))throw new IOException("WebRTC negotiation timed out");if(error!=null)throw new IOException(error);}
    }
}
