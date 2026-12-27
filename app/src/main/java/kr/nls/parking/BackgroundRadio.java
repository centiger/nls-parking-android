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

/** Service-owned, opt-in background radio PTT. Shake standby never opens
 * the microphone; separately enabled voice standby uses the speech provider.
 * The wire format and floor lease remain compatible with previous releases. */
final class BackgroundRadio implements SensorEventListener, VoiceCapture.Host {
    private static final long STANDBY_LIMIT=4*60*60*1000L;
    private static final long TX_LOCK_LIMIT=50_000L;
    private static final int IDLE=0,ACQUIRING=1,CUE=2,RECORDING=3,ENCODING=4,SENDING=5;
    private final RadioService service;
    private final DatabaseReference floor,clips,parking;
    private final SharedPreferences prefs;
    private volatile boolean parkingBusy;
    private volatile int parkingGeneration;
    private Runnable parkingTimeout;
    private String parkingStatus="";
    private long parkingStatusUntil;
    private final Handler h=new Handler(Looper.getMainLooper());
    private final SensorManager sensors;
    private final BackgroundVoice voiceStandby;
    private final ShakeDetector shake=new ShakeDetector();
    private Sensor sensor;
    private boolean registered,expired,disposed,inBackground;
    private long sensorEvents,lastSensorAt;
    private volatile String diagnostic="아직 백그라운드 테스트 기록 없음";
    private String lastAttempt="아직 송신 시도 없음";
    private PowerManager.WakeLock standbyWake,txWake;
    private MediaPlayer cue;
    private VoiceCapture capture;
    private boolean useEndWords;
    private volatile int phase=IDLE,generation;
    private volatile String status="백그라운드 흔들기 OFF";
    private String lease;
    private Runnable acquireTimeout,cueTimeout,recordTimeout,sendTimeout;
    private final Runnable expire=this::expireStandby;
    private void expireStandby(){expired=true;voiceStandby.sync(false);stopSensor();message("백그라운드 대기 시간 종료 · 앱을 열면 다시 준비됩니다");}

    BackgroundRadio(RadioService service,DatabaseReference root){
        this.service=service;floor=root.child("floor");clips=root.child("clips");parking=FirebaseDatabase.getInstance().getReference("parking");
        prefs=service.getSharedPreferences("nls_voice",Context.MODE_PRIVATE);
        sensors=(SensorManager)service.getSystemService(Context.SENSOR_SERVICE);
        voiceStandby=new BackgroundVoice(service,this);
    }
    String shakeMode(){return ShakeDetector.validated(prefs.getString("shake_mode",ShakeDetector.DEFAULT));}
    String shakeInstruction(){return ShakeDetector.instruction(shakeMode());}
    boolean shakeEnabled(){return prefs.getBoolean("background_shake",false);}
    boolean voiceEnabled(){return prefs.getBoolean("background_voice",false);}
    boolean parkingEnabled(){return prefs.getBoolean("background_parking",false);}
    boolean speechEnabled(){return voiceEnabled()||parkingEnabled();}
    boolean enabled(){return shakeEnabled()||speechEnabled();}
    boolean voiceStandbyAllowed(){return speechEnabled()&&!parkingBusy&&allowed()&&inBackground&&isBackground()&&!expired&&standbyWake!=null&&standbyWake.isHeld()&&!busy()&&!RadioService.receiving&&service.player==null&&!RadioService.localBusy();}
    String voiceDiagnostic(){return voiceStandby.diagnostic();}
    String notificationStatus(){
        if(inBackground&&!busy()&&speechEnabled()&&!expired&&allowed()){
            if(parkingBusy)return "주차 명령 서버 반영 중";
            if(SystemClock.elapsedRealtime()<parkingStatusUntil)return parkingStatus;
            return voiceStandby.status()+(parkingEnabled()?" · 주차":"")+(voiceEnabled()?" · 무전":"")+(shakeEnabled()?" · 흔들기":"");
        }
        return status;
    }
    void voiceStatusChanged(){if(!disposed)service.backgroundChanged();}
    void beforeReceive(){voiceStandby.suspend(900);}
    void afterReceive(){voiceStandby.suspend(650);}

    boolean busy(){return phase!=IDLE;}
    boolean stoppable(){return phase==ACQUIRING||phase==CUE||phase==RECORDING;}
    String status(){return status;}
    String diagnostic(){return diagnostic;}
    private void updateDiagnostic(){
        diagnostic=String.format(Locale.US,"마이크 서비스: %s · 권한: %s · 서버: %s · 센서: %s · 백그라운드 신호 %,d회 · 최대 %.2fg / 움직임 %.2fg · %s · 유효 충격 %d회 · 제외 %d회 · 제스처 %d회 · %s",
            service.micReady()?"준비":"미준비",
            service.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED?"허용":"미허용",
            RadioService.online?"연결":"끊김",registered?"연결":"정지",sensorEvents,shake.maxRaw(),shake.maxMotion(),ShakeDetector.label(shakeMode()),shake.peaks(),shake.rejected(),shake.gestures(),lastAttempt);
    }
    private void resetTest(){
        sensorEvents=0;lastSensorAt=0;lastAttempt="아직 송신 시도 없음";shake.reset();updateDiagnostic();
    }
    private boolean isBackground(){return !RadioService.uiVisible()||!service.screenInteractive();}
    private void setAttempt(String text){lastAttempt=text;updateDiagnostic();}

    boolean allowed(){return !disposed&&enabled()&&RadioService.active&&RadioService.online&&service.micReady()&&
        service.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED;}
    private boolean canBegin(){return allowed()&&!RadioService.receiving&&service.player==null&&!RadioService.localBusy();}
    private boolean canContinue(){return allowed()&&!RadioService.receiving&&service.player==null;}

    /** Keep the accelerometer subscription from the proven shake version. */
    void sync(boolean visible){
        if(disposed)return;
        shake.setMode(shakeMode());
        if(!parkingEnabled()&&parkingBusy)cancelParking();
        if(!enabled()){
            voiceStandby.sync(false);stopSensor();cancel();service.releaseMicrophoneType();inBackground=false;message("백그라운드 무전 옵션 OFF");return;
        }
        boolean nextBackground=!visible||!service.screenInteractive();
        if(!nextBackground){
            voiceStandby.sync(false);
            expired=false;
            if(inBackground){updateDiagnostic();releaseStandbyWake();}
            inBackground=false;
            if(service.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)service.prepareMicrophoneType();
            if(service.micReady()&&shakeEnabled())registerSensor();else if(!shakeEnabled())unregisterSensor();
            if(!busy())message(!service.micReady()?"마이크 권한 또는 서비스 시작 확인 필요":shakeEnabled()&&!registered?"흔들기 센서를 시작하지 못했습니다":"백그라운드 무전 준비 완료");
            return;
        }
        if(!inBackground){inBackground=true;resetTest();}
        if(!allowed()){
            voiceStandby.sync(false);stopSensor();if(busy())cancel();message(service.micReady()?"백그라운드 연결 대기":"앱을 열어 백그라운드 무전을 준비하세요");return;
        }
        if(expired){voiceStandby.sync(false);stopSensor();return;}
        if(shakeEnabled()){
            if(!registerSensor()&&!speechEnabled()){voiceStandby.sync(false);message("흔들기 센서를 시작하지 못했습니다");return;}
        }else unregisterSensor();
        if(standbyWake==null){
            standbyWake=lock("NLS:background-standby",STANDBY_LIMIT);
            if(standbyWake==null){voiceStandby.sync(false);stopSensor();message("화면 꺼짐 상태의 무전 대기 시작 실패");return;}
            h.postDelayed(expire,STANDBY_LIMIT);
        }
        if(!busy())message(shakeEnabled()?"백그라운드 흔들기 대기 · "+shakeInstruction():"백그라운드 음성 대기 준비");
        voiceStandby.sync(speechEnabled());
        updateDiagnostic();
    }
    private boolean registerSensor(){
        if(registered)return true;
        if(sensors==null)return false;
        // Match the ordinary accelerometer used by the working foreground gesture.
        sensor=sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if(sensor==null)sensor=sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER,true);
        if(sensor==null)return false;
        try{registered=sensors.registerListener(this,sensor,SensorManager.SENSOR_DELAY_GAME,h);}catch(Exception e){registered=false;}
        updateDiagnostic();
        return registered;
    }
    private void releaseStandbyWake(){h.removeCallbacks(expire);unlock(standbyWake);standbyWake=null;}
    private PowerManager.WakeLock lock(String tag,long time){
        try{
            PowerManager pm=(PowerManager)service.getSystemService(Context.POWER_SERVICE);
            if(pm==null)return null;
            PowerManager.WakeLock w=pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,tag);
            w.setReferenceCounted(false);w.acquire(time);return w;
        }catch(Exception e){return null;}
    }
    private static void unlock(PowerManager.WakeLock w){if(w!=null)try{if(w.isHeld())w.release();}catch(Exception ignored){}}
    private void unregisterSensor(){
        if(registered&&sensors!=null)sensors.unregisterListener(this);
        registered=false;sensor=null;updateDiagnostic();
    }
    private void stopSensor(){unregisterSensor();releaseStandbyWake();}

    @Override public void onSensorChanged(SensorEvent e){
        if(!registered||!shakeEnabled())return;
        if(!isBackground())return;
        if(!inBackground)sync(false);
        if(!registered)return;
        if(!allowed()){
            sensorEvents++;long t=e.timestamp/1_000_000L;
            if(t-lastSensorAt>=1000){lastSensorAt=t;setAttempt("센서 신호 수신 · 송신 권한/연결 확인 필요");}
            return;
        }
        float[] v=e.values;double gravity=SensorManager.GRAVITY_EARTH;
        sensorEvents++;
        long now=e.timestamp/1_000_000L;
        boolean detected=shake.sample(v[0]/gravity,v[1]/gravity,v[2]/gravity,now);
        if(now-lastSensorAt>=1000){lastSensorAt=now;updateDiagnostic();}
        if(detected){
            setAttempt(shakeInstruction()+" 감지");
            if(stoppable()){finishByGesture();return;}
            if(phase==IDLE)begin(false);
        }
    }
    void startFromNotification(){
        if(!enabled()||disposed||!RadioService.active)return;
        if(busy())return;
        setAttempt("알림창 송신 시작");
        begin(false);
    }
    void startFromVoice(){
        if(!voiceEnabled()||!isBackground()||busy())return;
        setAttempt("음성명령으로 송신 시작");begin(true);
    }
    /** Native parking update: works without a running WebView, preserves blocked bays,
     * and acknowledges only a committed Firebase transaction. */
    void applyParking(BackgroundParkingWords.Command command){
        if(command==null||!parkingEnabled()||!voiceStandbyAllowed())return;
        parkingBusy=true;
        final int g=++parkingGeneration;
        final int[] counts=new int[2];
        voiceStandby.suspend(700);
        parkingStatus="주차 명령 서버 반영 중";parkingStatusUntil=SystemClock.elapsedRealtime()+8000;
        service.backgroundChanged();
        parkingTimeout=()->{
            if(g!=parkingGeneration||!parkingBusy)return;
            cancelParking();
            parkingFeedback("주차 반영 응답 지연 · 실제 상태 확인",false);
        };
        h.postDelayed(parkingTimeout,8000);
        try{
            parking.runTransaction(new Transaction.Handler(){
                @Override public Transaction.Result doTransaction(MutableData d){
                    if(g!=parkingGeneration||!parkingBusy||!parkingEnabled()||!RadioService.active||!RadioService.online)return Transaction.abort();
                    int changed=0,skipped=0;
                    for(String id:command.ids){
                        MutableData slot=d.child(id);Object raw=slot.getValue();
                        if(raw!=null&&!(raw instanceof Number))return Transaction.abort();
                        int old=raw==null?0:((Number)raw).intValue();
                        if(old==2){skipped++;continue;}
                        if(old!=0&&old!=1)return Transaction.abort();
                        if(old!=command.value){slot.setValue(command.value);changed++;}
                    }
                    counts[0]=changed;counts[1]=skipped;
                    return Transaction.success(d);
                }
                @Override public void onComplete(DatabaseError e,boolean committed,DataSnapshot result){
                    if(g!=parkingGeneration||!parkingBusy)return;
                    cancelParking();
                    if(e!=null||!committed){parkingFeedback("주차 반영 실패 · 연결 또는 상태 확인",false);return;}
                    String resultText=command.zone+"구역 "+(command.ids.size()-counts[1])+"면 "+(command.value==1?"주차 완료":"빈자리 처리")
                        +" · 변경 "+counts[0]+"면"+(counts[1]>0?" · 사용불가 "+counts[1]+"면 유지":"");
                    parkingFeedback(resultText,true);
                }
            },false);
        }catch(Exception e){cancelParking();parkingFeedback("주차 반영 실패 · 연결 확인",false);}
    }
    private void cancelParking(){
        ++parkingGeneration;parkingBusy=false;
        if(parkingTimeout!=null){h.removeCallbacks(parkingTimeout);parkingTimeout=null;}
    }
    void parkingRejected(String heard){
        if(!parkingEnabled()||!voiceStandbyAllowed())return;
        parkingFeedback("주차 명령 불명확 · 다시 말씀하세요: "+heard,false);
    }
    private void parkingFeedback(String text,boolean ok){
        if(disposed||!RadioService.active||!parkingEnabled())return;
        parkingStatus=text;parkingStatusUntil=SystemClock.elapsedRealtime()+8000;
        voiceStandby.parkingResult(text);voiceStandby.suspend(850);
        try{
            Vibrator v=(Vibrator)service.getSystemService(Context.VIBRATOR_SERVICE);
            if(v!=null&&v.hasVibrator())v.vibrate(ok?VibrationEffect.createOneShot(180,VibrationEffect.DEFAULT_AMPLITUDE):VibrationEffect.createWaveform(new long[]{0,120,100,120},-1));
        }catch(Exception ignored){}
        if(!busy()&&!RadioService.receiving&&service.player==null&&!RadioService.localBusy())
            service.signal(ok?ToneGenerator.TONE_PROP_ACK:ToneGenerator.TONE_PROP_NACK,ok?180:420);
        service.backgroundChanged();
        h.postDelayed(()->{if(!disposed)service.backgroundChanged();},8100);
    }

    @Override public void onAccuracyChanged(Sensor s,int a){}
    private void begin(boolean endWords){
        if(!canBegin()){
            String why=!allowed()?"마이크 서비스 또는 연결 확인":RadioService.localBusy()?"화면 송신 처리 중":"다른 무전 수신 중";
            setAttempt("송신 시작 실패: "+why);message(why+" · 다시 시도");return;
        }
        voiceStandby.suspend(900);service.quietForegroundAfterTx();
        txWake=lock("NLS:background-radio",TX_LOCK_LIMIT);
        if(txWake==null){message("백그라운드 송신 준비 실패");return;}
        phase=ACQUIRING;useEndWords=endWords;int g=++generation;String token=UUID.randomUUID().toString();lease=token;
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
        capture=new VoiceCapture(service,h,this,useEndWords);message(useEndWords?"백그라운드 음성 송신 중 · 종료어 또는 3초 무음":"백그라운드 송신 중 · 동일 흔들기 또는 3초 무음으로 종료");capture.start();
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
        if(!disposed&&RadioService.active){voiceStandby.suspend(850);service.quietForegroundAfterTx();service.drain();}
    }
    void shutdown(){disposed=true;cancelParking();voiceStandby.shutdown();stopSensor();cancel();}
    @Override public void message(String text){
        status=text;
        if(!text.startsWith("백그라운드 흔들기 대기")&&!text.equals("백그라운드 흔들기 준비 완료")&&!text.equals("백그라운드 무전 준비 완료")&&!text.equals("백그라운드 음성 대기 준비")&&!text.equals("백그라운드 흔들기 OFF")&&!text.equals("백그라운드 연결 대기"))lastAttempt=text;
        updateDiagnostic();
        if(!disposed)service.backgroundChanged();
    }
}
