package kr.nls.parking;

import android.content.*;
import android.content.pm.PackageManager;
import android.hardware.*;
import android.media.*;
import android.os.*;
import android.speech.*;
import android.view.KeyEvent;
import java.util.ArrayList;

/** Foreground automatic speech standby, with independent direct-radio gestures. */
final class VoiceControl implements SensorEventListener {
    final MainActivity a; final Handler h; final SensorManager sensors;
    final android.content.SharedPreferences prefs;
    volatile String gesture;
    volatile boolean foreground, listening, starting, autoEnabled, ready, dispatching, sessionReady, permissionPending;
    boolean permissionAsked, usingOnDevice, autoSession;
    volatile boolean preferLocal;
    int engineOverride;
    int failureCount; long holdUntil;
    String lastPartial="";
    volatile String standbyStatus="🎤 음성 대기 준비";
    Runnable dispatchTimeout, partialStop;
    final Runnable receiveHook=()->beforeReceive();
    final Runnable ticker=new Runnable(){public void run(){if(foreground){tick();h.postDelayed(this,160);}}};
    SpeechRecognizer sr; MediaPlayer cue;
    volatile int serial; long firstKeyAt;
    final ShakeDetector shakeDetector=new ShakeDetector();
    Runnable singleVolume, timeout, cueTimeout, availability;
    VoiceControl(MainActivity a){
        this.a=a;h=a.handler;sensors=(SensorManager)a.getSystemService(Context.SENSOR_SERVICE);
        prefs=a.getSharedPreferences("nls_voice",Context.MODE_PRIVATE);
        gesture=prefs.getString("gesture","button");shakeDetector.setMode(prefs.getString("shake_mode",ShakeDetector.DEFAULT));autoEnabled=prefs.getBoolean("auto_enabled",true);preferLocal=prefs.getBoolean("recognition_local",false);
    }
    void setting(String s){
        if(!s.equals("button")&&!s.equals("up")&&!s.equals("down")&&!s.equals("shake"))return;
        gesture=s;prefs.edit().putString("gesture",s).apply();firstKeyAt=0;shakeDetector.reset();
        if(singleVolume!=null){h.removeCallbacks(singleVolume);singleVolume=null;}
        register();
    }
    void configureShakeMode(String value){
        String mode=ShakeDetector.validated(value);
        prefs.edit().putString("shake_mode",mode).apply();
        shakeDetector.setMode(mode);
        RadioService.refreshBackground();
    }
    void resume(){foreground=true;register();RadioService.beforePlayback=receiveHook;h.removeCallbacks(ticker);h.post(ticker);}
    void setReady(boolean value){if(sessionReady==value)return;sessionReady=value;if(!value){if(commandActive()||dispatching)cancelCommand();}else{holdUntil=SystemClock.elapsedRealtime()+250;tick();}}
    void configureAuto(boolean value){autoEnabled=value;prefs.edit().putBoolean("auto_enabled",value).apply();permissionAsked=false;failureCount=0;engineOverride=0;if(!value){if(commandActive()||dispatching)cancelCommand();}else{holdUntil=SystemClock.elapsedRealtime()+150;tick();}}
    void configureRecognition(boolean local){
        if(preferLocal==local)return;
        preferLocal=local;prefs.edit().putBoolean("recognition_local",local).apply();
        engineOverride=0;failureCount=0;
        if(commandActive()||dispatching)cancelCommand();
        holdUntil=SystemClock.elapsedRealtime()+180;tick();
    }
    boolean localAvailable(){return Build.VERSION.SDK_INT>=31&&SpeechRecognizer.isOnDeviceRecognitionAvailable(a);}
    void permissionResult(boolean granted){permissionPending=false;permissionAsked=true;if(granted){holdUntil=SystemClock.elapsedRealtime()+250;tick();}else standbyStatus="마이크 권한 필요";}
    boolean canListen(){return foreground&&sessionReady&&!a.closing&&RadioService.active&&RadioService.online&&!RadioService.receiving&&!a.isTransmitting();}
    boolean permission(){return a.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED;}
    void askPermission(){if(permissionPending||permissionAsked)return;permissionAsked=true;permissionPending=true;try{a.requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO},3);}catch(Exception e){permissionPending=false;}}
    void beforeReceive(){if(commandActive()||dispatching)cancelCommand();holdUntil=SystemClock.elapsedRealtime()+650;}
    void tick(){
        if(!foreground)return;
        if(!canListen()){
            if(commandActive()||dispatching)cancelCommand();
            holdUntil=Math.max(holdUntil,SystemClock.elapsedRealtime()+450);
            standbyStatus=autoEnabled?"음성 대기 일시정지":"음성 대기 OFF";
            return;
        }
        if(!autoEnabled){if(!commandActive()&&!dispatching)standbyStatus="음성 대기 OFF";return;}
        if(!permission()){standbyStatus="마이크 권한 필요";askPermission();return;}
        if(dispatching){standbyStatus="음성 명령 처리 중";return;}
        if(commandActive())return;
        if(SystemClock.elapsedRealtime()<holdUntil)return;
        if(!SpeechRecognizer.isRecognitionAvailable(a)&&!(Build.VERSION.SDK_INT>=31&&SpeechRecognizer.isOnDeviceRecognitionAvailable(a))){standbyStatus="음성인식 서비스 없음";holdUntil=SystemClock.elapsedRealtime()+10000;return;}
        standbyStatus="음성 대기 연결 중";
        listen(++serial,true);
    }
    void pause(){foreground=false;h.removeCallbacks(ticker);if(RadioService.beforePlayback==receiveHook)RadioService.beforePlayback=null;cancelCommand();clearCue();if(sensors!=null)sensors.unregisterListener(this);if(singleVolume!=null){h.removeCallbacks(singleVolume);singleVolume=null;}firstKeyAt=0;}
    void register(){shakeDetector.reset();if(sensors==null)return;sensors.unregisterListener(this);if(foreground&&gesture.equals("shake")){
        Sensor s=sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);if(s!=null)sensors.registerListener(this,s,SensorManager.SENSOR_DELAY_GAME);else a.message("흔들기 센서 없음 · 화면 버튼 사용");
    }}
    boolean key(KeyEvent e){
        if(!foreground||!RadioService.active||!RadioService.online)return false;
        boolean match=(gesture.equals("up")&&e.getKeyCode()==KeyEvent.KEYCODE_VOLUME_UP)||(gesture.equals("down")&&e.getKeyCode()==KeyEvent.KEYCODE_VOLUME_DOWN);
        if(!match)return false;
        if(e.getAction()==KeyEvent.ACTION_UP)return true;
        if(e.getAction()!=KeyEvent.ACTION_DOWN)return false;
        if(e.getRepeatCount()!=0)return true;
        long now=SystemClock.elapsedRealtime();
        if(firstKeyAt!=0&&now-firstKeyAt<=450){firstKeyAt=0;if(singleVolume!=null)h.removeCallbacks(singleVolume);singleVolume=null;activate();return true;}
        firstKeyAt=now;int direction=e.getKeyCode()==KeyEvent.KEYCODE_VOLUME_UP?AudioManager.ADJUST_RAISE:AudioManager.ADJUST_LOWER;
        singleVolume=()->{firstKeyAt=0;singleVolume=null;try{a.getSystemService(AudioManager.class).adjustStreamVolume(AudioManager.STREAM_MUSIC,direction,AudioManager.FLAG_SHOW_UI);}catch(Exception ignored){}};
        h.postDelayed(singleVolume,450);return true;
    }
    public void onSensorChanged(SensorEvent e){
        if(!foreground||!gesture.equals("shake")||!RadioService.active||!RadioService.online)return;
        float[] v=e.values;double g=SensorManager.GRAVITY_EARTH;
        if(shakeDetector.sample(v[0]/g,v[1]/g,v[2]/g,e.timestamp/1_000_000L))activate();
    }
    public void onAccuracyChanged(Sensor s,int accuracy){}
    void vibrate(){try{Vibrator v=(Vibrator)a.getSystemService(Context.VIBRATOR_SERVICE);if(v!=null&&v.hasVibrator())v.vibrate(VibrationEffect.createOneShot(170,VibrationEffect.DEFAULT_AMPLITUDE));}catch(Exception ignored){}}
    void clearCue(){if(cueTimeout!=null){h.removeCallbacks(cueTimeout);cueTimeout=null;}if(cue!=null){try{cue.release();}catch(Exception ignored){}cue=null;}}
    void signal(Runnable next){
        clearCue();vibrate();
        try{
            cue=MediaPlayer.create(a,R.raw.radio_signal);
            if(cue==null){a.beep(ToneGenerator.TONE_PROP_ACK,100);h.postDelayed(next,180);return;}
            final MediaPlayer p=cue;Runnable done=()->{if(cue==p){clearCue();next.run();}};
            p.setOnCompletionListener(m->done.run());p.setOnErrorListener((m,w,e)->{done.run();return true;});
            cueTimeout=done;h.postDelayed(done,2500);p.start();
        }catch(Exception ex){clearCue();a.beep(ToneGenerator.TONE_PROP_ACK,100);h.postDelayed(next,180);}
    }
    // Dedicated button toggles persistent hands-free standby. Gestures directly start or end a radio transmission.
    void toggleAuto(){
        if(a.voiceTransmission()){if(!RadioService.finishBackground())a.endTalk(true);return;}
        if(autoEnabled&&!permission()){permissionAsked=false;askPermission();return;}
        configureAuto(!autoEnabled);
    }
    // Gestures start/stop the radio directly, independent of the speech standby.
    void activate(){
        if(!foreground||!RadioService.active||!RadioService.online||!sessionReady){a.message("앱을 열고 서버에 접속하세요");return;}
        if(a.voiceTransmission()){if(!RadioService.finishBackground())a.endTalk(true);return;}
        if(!canListen()){a.message("무전 사용 중 · 잠시 후 다시 시도");return;}
        if(!permission()){permissionAsked=false;askPermission();return;}
        // The native radio acquires the floor after cancelling any active recognizer.
        // For the direct gesture path, recording does not need a speech recognizer.
        a.beginTalk(RadioService.deviceId,true,false);
    }
    // Recognition uses the platform service; re-arm only after each terminal callback.
    void listen(int token,boolean automatic){
        autoSession=automatic;lastPartial="";
        try{
            usingOnDevice=localAvailable()&&(!SpeechRecognizer.isRecognitionAvailable(a)||engineOverride==2||(engineOverride==0&&preferLocal));
            sr=usingOnDevice?SpeechRecognizer.createOnDeviceSpeechRecognizer(a):SpeechRecognizer.createSpeechRecognizer(a);
            listening=true;ready=false;
            sr.setRecognitionListener(new RecognitionListener(){
                boolean current(){return token==serial&&listening;}
                public void onReadyForSpeech(Bundle b){if(current()){ready=true;standbyStatus=automatic?"음성 대기 ON":"음성 명령 듣는 중";}}
                public void onBeginningOfSpeech(){if(current())ready=true;}
                public void onRmsChanged(float r){}public void onBufferReceived(byte[] b){}public void onEndOfSpeech(){if(current()){ready=false;standbyStatus="음성 인식 중";}}
                public void onError(int e){if(current())recognitionError(e,automatic);}
                public void onResults(Bundle b){if(current())deliver(b,automatic);}
                public void onPartialResults(Bundle b){
                    if(!current()||!automatic)return;
                    // Stop listening promptly once a standalone primary radio phrase is stable.
                    // The final transcript, not a partial result, authorizes the actual transmission.
                    if(partialStop!=null){h.removeCallbacks(partialStop);partialStop=null;}
                    String best=best(b);
                    if(!best.isEmpty())lastPartial=best;
                    if(VoiceKeywords.startWord(best)){partialStop=()->{if(current()&&canListen()&&sr!=null){try{sr.stopListening();}catch(Exception ignored){}}};h.postDelayed(partialStop,420);}
                }
                public void onEvent(int t,Bundle b){}
            });
            Intent i=new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE,"ko-KR")
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS,7)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,automatic)
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,usingOnDevice);
            if(Build.VERSION.SDK_INT>=33)i.putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS,VoiceBias.commandWords());
            sr.startListening(i);
            timeout=()->{if(token==serial&&listening){if(canListen()&&!lastPartial.isEmpty())a.voiceDiagnostic(lastPartial);cancelCommand();holdUntil=SystemClock.elapsedRealtime()+350;standbyStatus=autoEnabled?"음성 대기 재연결":"음성 명령 시간 초과";}};
            h.postDelayed(timeout,automatic?30000:12000);
        }catch(Exception ex){recognitionError(SpeechRecognizer.ERROR_CLIENT,automatic);}
    }
    static String best(Bundle b){if(b==null)return "";ArrayList<String> list=b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);return list==null||list.isEmpty()||list.get(0)==null?"":list.get(0).trim();}
    void recognitionError(int e,boolean automatic){
        boolean onDevice=usingOnDevice;
        if((e==SpeechRecognizer.ERROR_NO_MATCH||e==SpeechRecognizer.ERROR_SPEECH_TIMEOUT)&&canListen()&&!lastPartial.isEmpty())a.voiceDiagnostic(lastPartial);
        cancelCommand();
        boolean silence=e==SpeechRecognizer.ERROR_NO_MATCH||e==SpeechRecognizer.ERROR_SPEECH_TIMEOUT;
        if(silence){failureCount=0;holdUntil=SystemClock.elapsedRealtime()+150;standbyStatus=automatic?"음성 대기 연결 중":"음성을 인식하지 못했습니다";return;}
        if(e==SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS){permissionAsked=true;standbyStatus="마이크 권한 필요";holdUntil=SystemClock.elapsedRealtime()+10000;return;}
        // A provider may not have a Korean model or may be temporarily unavailable.
        failureCount=Math.min(6,failureCount+1);
        boolean hard=e==SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED||e==SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE||e==SpeechRecognizer.ERROR_CLIENT||e==SpeechRecognizer.ERROR_SERVER||e==SpeechRecognizer.ERROR_NETWORK||e==SpeechRecognizer.ERROR_NETWORK_TIMEOUT;
        if(engineOverride==0&&hard&&(onDevice||failureCount>=2)){
            if(onDevice&&SpeechRecognizer.isRecognitionAvailable(a)){engineOverride=1;}
            else if(!onDevice&&localAvailable()){engineOverride=2;}
            if(engineOverride!=0){failureCount=0;standbyStatus="한국어 인식 서비스 전환";holdUntil=SystemClock.elapsedRealtime()+500;return;}
        }
        holdUntil=SystemClock.elapsedRealtime()+Math.min(15000,500L*(1L<<failureCount));
        standbyStatus=automatic?"음성 인식 재연결":"음성 인식 실패 · 다시 시도";
        if(!automatic)a.message(standbyStatus);
    }
    void deliver(Bundle b,boolean automatic){
        org.json.JSONArray candidates=new org.json.JSONArray();
        if(b!=null){
            ArrayList<String> results=b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            float[] scores=b.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES);
            if(results!=null)for(int k=0;k<Math.min(7,results.size());k++){
                String text=results.get(k);if(text==null||text.trim().isEmpty())continue;
                try{org.json.JSONObject entry=new org.json.JSONObject();entry.put("text",text.trim());
                    if(scores!=null&&k<scores.length&&scores[k]>=0&&scores[k]<=1)entry.put("confidence",scores[k]);
                    candidates.put(entry);
                }catch(org.json.JSONException ignored){}
            }
        }
        cancelCommand();failureCount=0;
        holdUntil=SystemClock.elapsedRealtime()+350;
        if(candidates.length()==0||!canListen()){if(canListen()&&!lastPartial.isEmpty())a.voiceDiagnostic(lastPartial);return;}
        // Main thread serial protects against queued stale commands and audio-loop echoes.
        final int token=serial;
        dispatching=true;standbyStatus="음성 명령 처리 중";
        dispatchTimeout=()->{if(dispatching&&token==serial){dispatching=false;holdUntil=SystemClock.elapsedRealtime()+300;}};
        h.postDelayed(dispatchTimeout,16000);
        h.postDelayed(()->{
            if(token!=serial||!dispatching||!canListen()||(automatic&&!autoEnabled)){handled(token);return;}
            a.voiceCommand(candidates,automatic,token);
        },240);
    }
    boolean canDispatch(int token){return token==serial&&dispatching&&canListen();}
    void handled(int token){
        if(token!=serial)return;
        dispatching=false;
        if(dispatchTimeout!=null){h.removeCallbacks(dispatchTimeout);dispatchTimeout=null;}
        holdUntil=Math.max(holdUntil,SystemClock.elapsedRealtime()+250);
    }
    void feedback(){
        if(!canListen()){vibrate();return;}
        // No repeated cue during automatic standby; only after a recognized action.
        holdUntil=SystemClock.elapsedRealtime()+3000;
        signal(()->{holdUntil=SystemClock.elapsedRealtime()+300;});
    }
    void cancelCommand(){
        ++serial;starting=false;listening=false;ready=false;dispatching=false;
        if(timeout!=null){h.removeCallbacks(timeout);timeout=null;}
        if(partialStop!=null){h.removeCallbacks(partialStop);partialStop=null;}
        if(dispatchTimeout!=null){h.removeCallbacks(dispatchTimeout);dispatchTimeout=null;}
        if(availability!=null){h.removeCallbacks(availability);availability=null;}
        if(sr!=null){try{sr.cancel();sr.destroy();}catch(Exception ignored){}sr=null;}
        clearCue();
    }
    boolean commandActive(){return starting||listening;}
}
