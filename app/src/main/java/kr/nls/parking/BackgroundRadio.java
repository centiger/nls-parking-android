package kr.nls.parking;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.hardware.*;
import android.media.*;
import android.os.*;
import android.util.Base64;
import com.google.firebase.database.*;
import java.io.*;
import java.util.*;

/** Service-owned, opt-in background double-shake PTT. No microphone is
 * opened during standby. The same wire format and floor lease are used as
 * the existing foreground radio; Activity/WebView lifetime is irrelevant. */
final class BackgroundRadio implements SensorEventListener, VoiceCapture.Host {
    private static final long STANDBY_LIMIT=4*60*60*1000L;
    private static final long TX_LOCK_LIMIT=50_000L;
    private static final int IDLE=0,ACQUIRING=1,CUE=2,RECORDING=3,ENCODING=4,SENDING=5;
    private final RadioService service;
    private final DatabaseReference floor,clips;
    private final SharedPreferences prefs;
    private final Handler h=new Handler(Looper.getMainLooper());
    private final SensorManager sensors;
    private final ShakeDetector shake=new ShakeDetector();
    private Sensor sensor;
    private boolean registered,expired,disposed;
    private PowerManager.WakeLock standbyWake,txWake;
    private MediaPlayer cue;
    private VoiceCapture capture;
    private volatile int phase=IDLE,generation;
    private volatile String status="백그라운드 흔들기 OFF";
    private String lease;
    private Runnable acquireTimeout,cueTimeout,recordTimeout,sendTimeout;
    private final Runnable expire=()->{
        expired=true;stopSensor();message("흔들기 대기 시간 종료 · 앱을 열면 다시 준비됩니다");
    };

    BackgroundRadio(RadioService service,DatabaseReference root){
        this.service=service;floor=root.child("floor");clips=root.child("clips");
        prefs=service.getSharedPreferences("nls_voice",Context.MODE_PRIVATE);
        sensors=(SensorManager)service.getSystemService(Context.SENSOR_SERVICE);
    }
    boolean enabled(){return prefs.getBoolean("background_shake",false);}
    boolean busy(){return phase!=IDLE;}
    boolean stoppable(){return phase==ACQUIRING||phase==CUE||phase==RECORDING;}
    String status(){return status;}
    boolean allowed(){return !disposed&&enabled()&&RadioService.active&&RadioService.online&&service.micReady()&&
        service.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED;}
    private boolean canBegin(){return allowed()&&!RadioService.uiVisible()&&!RadioService.receiving&&service.player==null&&!RadioService.localBusy();}
    private boolean canContinue(){return allowed()&&!RadioService.receiving&&service.player==null;}

    /** Only promote to microphone FGS while the Activity is visible. */
    void sync(boolean visible){
        if(disposed)return;
        if(!enabled()){
            stopSensor();cancel();service.releaseMicrophoneType();message("백그라운드 흔들기 OFF");return;
        }
        if(visible){
            expired=false;stopSensor();
            if(service.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)service.prepareMicrophoneType();
            if(!busy())message(service.micReady()?"백그라운드 흔들기 준비 완료":"마이크 권한 또는 서비스 시작 확인 필요");
            return;
        }
        if(!allowed()){stopSensor();if(busy())cancel();message(service.micReady()?"백그라운드 연결 대기":"앱을 열어 백그라운드 무전을 준비하세요");return;}
        if(expired){stopSensor();return;}
        if(!registered){
            if(sensors==null){message("흔들기 센서 없음");return;}
            sensor=sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER,true);
            if(sensor==null)sensor=sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            if(sensor==null){message("흔들기 센서 없음");return;}
            shake.reset();
            try{registered=sensors.registerListener(this,sensor,SensorManager.SENSOR_DELAY_GAME,h);}catch(Exception e){registered=false;}
            if(!registered){message("흔들기 센서를 시작하지 못했습니다");return;}
            // Wake-up sensors can deliver events with the screen off. On devices
            // without one, explicitly keep CPU awake during opted-in duty time.
            if(!sensor.isWakeUpSensor()){
                standbyWake=lock("NLS:background-shake",STANDBY_LIMIT);
                if(standbyWake==null){stopSensor();message("화면 꺼짐 상태의 흔들기 대기 시작 실패");return;}
                h.postDelayed(expire,STANDBY_LIMIT);
            }
        }
        if(!busy())message("백그라운드 흔들기 대기 · 휴대폰 두 번 흔들기");
    }
    private PowerManager.WakeLock lock(String tag,long time){
        try{
            PowerManager pm=(PowerManager)service.getSystemService(Context.POWER_SERVICE);
            if(pm==null)return null;
            PowerManager.WakeLock w=pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,tag);
            w.setReferenceCounted(false);w.acquire(time);return w;
        }catch(Exception e){return null;}
    }
    private static void unlock(PowerManager.WakeLock w){if(w!=null)try{if(w.isHeld())w.release();}catch(Exception ignored){}}
    private void stopSensor(){
        if(registered&&sensors!=null)sensors.unregisterListener(this);
        registered=false;sensor=null;shake.reset();h.removeCallbacks(expire);unlock(standbyWake);standbyWake=null;
    }
    @Override public void onSensorChanged(SensorEvent e){
        if(!registered||RadioService.uiVisible()||!allowed())return;
        float[] v=e.values;double g=Math.sqrt(v[0]*v[0]+v[1]*v[1]+v[2]*v[2])/SensorManager.GRAVITY_EARTH;
        if(shake.sample(g,e.timestamp/1_000_000L)){
            if(stoppable()){finishByGesture();return;}
            if(phase==IDLE)begin();
        }
    }
    @Override public void onAccuracyChanged(Sensor s,int a){}
    private void begin(){
        if(!canBegin()){message("무전 채널 사용 중 · 잠시 후 다시 흔드세요");return;}
        txWake=lock("NLS:background-radio",TX_LOCK_LIMIT);
        if(txWake==null){message("백그라운드 송신 준비 실패");return;}
        phase=ACQUIRING;int g=++generation;String token=UUID.randomUUID().toString();lease=token;
        final String id=service.id,name=RadioService.memberName;
        message("백그라운드 무전 채널 연결 중");
        acquireTimeout=()->{if(g==generation&&phase==ACQUIRING){cancel();message("무전 채널 연결 시간 초과");}};
        h.postDelayed(acquireTimeout,6500);
        try{floor.runTransaction(new Transaction.Handler(){
            @Override public Transaction.Result doTransaction(MutableData d){
                if(g!=generation||!RadioService.online)return Transaction.abort();
                Long until=d.child("until").getValue(Long.class);
                if(until!=null&&until>service.clock())return Transaction.abort();
                Map<String,Object> m=new HashMap<>();m.put("id",id);m.put("name",name);m.put("token",token);m.put("until",service.clock()+35000L);d.setValue(m);return Transaction.success(d);
            }
            @Override public void onComplete(DatabaseError e,boolean committed,DataSnapshot snapshot){
                if(g!=generation||phase!=ACQUIRING){if(committed)releaseFloor(token);return;}
                h.removeCallbacks(acquireTimeout);acquireTimeout=null;
                if(e!=null||!committed||!canContinue()){cancel();message("무전 채널 사용 중 또는 연결 실패");return;}
                phase=CUE;message("무전 송신 준비 · 효과음 뒤 말씀하세요");playCue(g);
            }
        },false);}catch(Exception e){cancel();message("무전 채널 연결 실패");}
    }
    private void playCue(int g){
        try{
            Vibrator v=(Vibrator)service.getSystemService(Context.VIBRATOR_SERVICE);
            if(v!=null&&v.hasVibrator())v.vibrate(VibrationEffect.createOneShot(170,VibrationEffect.DEFAULT_AMPLITUDE));
        }catch(Exception ignored){}
        try{
            cue=MediaPlayer.create(service,R.raw.radio_signal);
            if(cue==null){fallbackCue(g);return;}
            cue.setWakeMode(service,PowerManager.PARTIAL_WAKE_LOCK);
            final MediaPlayer p=cue;
            Runnable done=()->{if(cue==p){clearCue();startRecording(g);}};
            cue.setOnCompletionListener(m->done.run());
            cue.setOnErrorListener((m,w,e)->{if(cue==p){clearCue();fallbackCue(g);}return true;});
            cueTimeout=done;h.postDelayed(cueTimeout,2500);cue.start();
        }catch(Exception e){clearCue();fallbackCue(g);}
    }
    private void fallbackCue(int g){
        service.signal(ToneGenerator.TONE_PROP_ACK,120);
        cueTimeout=()->{cueTimeout=null;startRecording(g);};h.postDelayed(cueTimeout,180);
    }
    private void clearCue(){
        if(cueTimeout!=null){h.removeCallbacks(cueTimeout);cueTimeout=null;}
        if(cue!=null){try{cue.release();}catch(Exception ignored){}cue=null;}
    }
    private void startRecording(int g){
        if(g!=generation||phase!=CUE)return;
        if(!canContinue()){cancel();message("송신 중지 · 연결 또는 마이크 확인");return;}
        phase=RECORDING;
        capture=new VoiceCapture(service,h,this,false);message("백그라운드 송신 중 · 두 번 흔들기 또는 3초 무음으로 종료");capture.start();
        recordTimeout=()->{if(g==generation&&phase==RECORDING)finishByGesture();};
        h.postDelayed(recordTimeout,20000);
    }
    void finishByGesture(){
        if(phase==ACQUIRING||phase==CUE){cancel();message("무전 시작 취소");return;}
        if(phase==RECORDING&&capture!=null){phase=ENCODING;capture.finish(true);message("음성 전송 준비 중");}
    }
    @Override public void finishVoice(VoiceCapture c,boolean send){if(c!=capture)return;if(send)finishByGesture();else cancel();}
    @Override public void voiceCaptureEnded(VoiceCapture c){
        if(c!=capture)return;
        if(recordTimeout!=null){h.removeCallbacks(recordTimeout);recordTimeout=null;}
        phase=ENCODING;message("음성 전송 준비 중");
    }
    @Override public void voiceRecorded(VoiceCapture c,File f,String error){
        if(c!=capture){if(f!=null)f.delete();return;}
        capture=null;
        if(error!=null||f==null||!c.send||!canContinue()){
            if(f!=null)f.delete();cancel();message(error!=null?error:"수신 대기 · 전송할 음성 없음");return;
        }
        sendFile(f);
    }
    private void sendFile(File f){
        final int g=generation;final String token=lease;
        phase=SENDING;message("음성 전송 중");
        try{
            if(f.length()<=0||f.length()>1_000_000L)throw new IOException("음성 파일 크기 오류");
            byte[] bytes=new byte[(int)f.length()];
            try(DataInputStream in=new DataInputStream(new FileInputStream(f))){in.readFully(bytes);}
            Map<String,Object> clip=new HashMap<>();clip.put("from",service.id);clip.put("name",RadioService.memberName);
            // Freeze the server-adjusted creation time before upload. The existing
            // receiver ignores clips >5 s old, even after a delayed reconnection.
            clip.put("at",service.clock());clip.put("mime","audio/mp4");clip.put("data",Base64.encodeToString(bytes,Base64.NO_WRAP));
            DatabaseReference out=clips.push();
            sendTimeout=()->{if(g==generation&&phase==SENDING){cancel();message("음성 전송 시간 초과");}};
            h.postDelayed(sendTimeout,7000);
            out.setValue(clip).addOnCompleteListener(t->{
                if(t.isSuccessful())h.postDelayed(()->out.removeValue(),60000);
                if(g!=generation||phase!=SENDING){releaseFloor(token);return;}
                cancel();
                if(t.isSuccessful()){service.signal(ToneGenerator.TONE_PROP_BEEP,100);message("무전 전송 완료 · 수신 대기");}
                else message("음성 전송 실패");
            });
        }catch(Exception e){cancel();message("음성 전송 실패: "+e.getMessage());}
        finally{f.delete();}
    }
    private void releaseFloor(String token){
        if(token==null)return;
        try{floor.runTransaction(new Transaction.Handler(){
            @Override public Transaction.Result doTransaction(MutableData d){
                if(!token.equals(d.child("token").getValue(String.class)))return Transaction.abort();
                d.setValue(null);return Transaction.success(d);
            }
            @Override public void onComplete(DatabaseError e,boolean committed,DataSnapshot snapshot){}
        },false);}catch(Exception ignored){}
    }
    void cancel(){
        if(!busy()&&lease==null)return;
        ++generation;
        if(acquireTimeout!=null){h.removeCallbacks(acquireTimeout);acquireTimeout=null;}
        if(recordTimeout!=null){h.removeCallbacks(recordTimeout);recordTimeout=null;}
        if(sendTimeout!=null){h.removeCallbacks(sendTimeout);sendTimeout=null;}
        clearCue();
        VoiceCapture c=capture;capture=null;
        if(c!=null){c.finish(false);c.closeRecognition();}
        String token=lease;lease=null;phase=IDLE;releaseFloor(token);
        unlock(txWake);txWake=null;
        if(!disposed&&RadioService.active){service.quietForegroundAfterTx();service.drain();}
    }
    void shutdown(){disposed=true;stopSensor();cancel();}
    @Override public void message(String text){status=text;if(!disposed)service.backgroundChanged();}
}
