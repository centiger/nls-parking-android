package kr.nls.parking;

import android.content.*;
import android.os.*;
import android.speech.*;
import java.util.*;

/** Opt-in background radio-call standby. Uses the device's speech provider
 * in short re-armed sessions; no parking commands are dispatched here. */
final class BackgroundVoice {
    private final RadioService service;
    private final BackgroundRadio owner;
    private final Handler h=new Handler(Looper.getMainLooper());
    private final SharedPreferences prefs;
    private SpeechRecognizer sr;
    private int generation, failures, engineOverride;
    private boolean active, listening, local, wasEligible, lastPreferLocal;
    private long holdUntil;
    private Runnable timeout,partialStop;
    private volatile String state="백그라운드 음성 대기 OFF";
    private volatile String last="아직 음성 송신 명령 없음";
    private final Runnable ticker=new Runnable(){public void run(){if(active){tick();h.postDelayed(this,220);}}};

    BackgroundVoice(RadioService service, BackgroundRadio owner){
        this.service=service;this.owner=owner;prefs=service.getSharedPreferences("nls_voice",Context.MODE_PRIVATE);
        lastPreferLocal=prefs.getBoolean("recognition_local",false);
    }
    String status(){return state;}
    String diagnostic(){return state+" · "+last;}
    private void status(String text){
        if(!text.equals(state)){state=text;owner.voiceStatusChanged();}
    }
    private void detail(String text){last=text;owner.voiceStatusChanged();}
    void sync(boolean shouldRun){
        if(!shouldRun){
            active=false;wasEligible=false;h.removeCallbacks(ticker);cancel();
            status(owner.voiceEnabled()?"백그라운드 음성 대기 준비":"백그라운드 음성 대기 OFF");
            return;
        }
        if(!active){
            active=true;wasEligible=false;failures=0;engineOverride=0;
            holdUntil=SystemClock.elapsedRealtime()+350;h.removeCallbacks(ticker);h.post(ticker);
        }
    }
    void suspend(long ms){
        cancel();holdUntil=Math.max(holdUntil,SystemClock.elapsedRealtime()+ms);
        if(active)status("백그라운드 음성 대기 일시정지");
    }
    void shutdown(){active=false;h.removeCallbacks(ticker);cancel();}
    boolean isListening(){return listening;}
    private boolean eligible(){return active&&owner.voiceStandbyAllowed();}
    private boolean localAvailable(){try{return Build.VERSION.SDK_INT>=31&&SpeechRecognizer.isOnDeviceRecognitionAvailable(service);}catch(Exception e){return false;}}
    private boolean defaultAvailable(){try{return SpeechRecognizer.isRecognitionAvailable(service);}catch(Exception e){return false;}}
    private void tick(){
        if(!eligible()){
            if(listening||sr!=null)cancel();
            wasEligible=false;holdUntil=Math.max(holdUntil,SystemClock.elapsedRealtime()+400);
            status("백그라운드 음성 대기 일시정지");return;
        }
        if(!wasEligible){wasEligible=true;holdUntil=Math.max(holdUntil,SystemClock.elapsedRealtime()+350);}
        boolean prefer=prefs.getBoolean("recognition_local",false);
        if(prefer!=lastPreferLocal){lastPreferLocal=prefer;engineOverride=0;failures=0;cancel();}
        if(listening||SystemClock.elapsedRealtime()<holdUntil)return;
        boolean available=defaultAvailable(),localOk=localAvailable();
        if(!available&&!localOk){status("백그라운드 음성 인식 서비스 없음");holdUntil=SystemClock.elapsedRealtime()+10000;return;}
        local=localOk&&(!available||engineOverride==2||(engineOverride==0&&prefer));
        listen(++generation);
    }
    private void listen(int token){
        try{
            sr=local?SpeechRecognizer.createOnDeviceSpeechRecognizer(service):SpeechRecognizer.createSpeechRecognizer(service);
            listening=true;
            sr.setRecognitionListener(new RecognitionListener(){
                boolean current(){return token==generation&&listening;}
                public void onReadyForSpeech(Bundle b){if(current()){status("백그라운드 음성 대기 ON"+(local?" (기기 내)":""));}}
                public void onBeginningOfSpeech(){}
                public void onRmsChanged(float f){}
                public void onBufferReceived(byte[] b){}
                public void onEndOfSpeech(){}
                public void onError(int e){if(current())error(e);}
                public void onResults(Bundle b){
                    if(!current())return;
                    ArrayList<String> results=b==null?null:b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    String selected=BackgroundRadioWords.select(results);
                    boolean dispatch=eligible();cancel();failures=0;
                    holdUntil=SystemClock.elapsedRealtime()+250;
                    if(dispatch&&selected!=null){
                        detail("인식: "+selected+" · 송신 시작 요청");
                        owner.startFromVoice();
                    }else if(dispatch&&results!=null&&!results.isEmpty()&&BackgroundRadioWords.likely(results.get(0))){
                        detail("무전 관련 음성 인식 · 시작 명령으로 판정되지 않음");
                    }
                }
                public void onPartialResults(Bundle b){
                    if(!current())return;
                    if(partialStop!=null){h.removeCallbacks(partialStop);partialStop=null;}
                    // Only stop recognition early for a complete explicit call.
                    // A partial transcript can never itself authorize recording.
                    ArrayList<String> results=b==null?null:b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if(results!=null&&!results.isEmpty()&&BackgroundRadioWords.explicit(results.get(0))){
                        partialStop=()->{if(current()&&eligible()&&sr!=null)try{sr.stopListening();}catch(Exception ignored){}};
                        h.postDelayed(partialStop,650);
                    }
                }
                public void onEvent(int type,Bundle b){}
            });
            Intent intent=new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE,"ko-KR")
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS,7)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,true)
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,local);
            if(Build.VERSION.SDK_INT>=33)intent.putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS,BackgroundRadioWords.hints());
            sr.startListening(intent);
            timeout=()->{if(listening&&token==generation){cancel();holdUntil=SystemClock.elapsedRealtime()+350;}};
            h.postDelayed(timeout,30000);
        }catch(Exception e){error(SpeechRecognizer.ERROR_CLIENT);}
    }
    private void error(int e){
        boolean wasLocal=local;cancel();
        if(!eligible())return;
        long now=SystemClock.elapsedRealtime();
        if(e==SpeechRecognizer.ERROR_NO_MATCH||e==SpeechRecognizer.ERROR_SPEECH_TIMEOUT){
            failures=0;holdUntil=now+180;return;
        }
        failures=Math.min(6,failures+1);
        boolean hard=e==SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS||e==SpeechRecognizer.ERROR_CLIENT||e==SpeechRecognizer.ERROR_AUDIO||e==SpeechRecognizer.ERROR_SERVER||e==SpeechRecognizer.ERROR_NETWORK||e==SpeechRecognizer.ERROR_NETWORK_TIMEOUT||e==SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED||e==SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE;
        if(hard&&engineOverride==0&&(wasLocal||failures>=2)){
            if(wasLocal&&defaultAvailable())engineOverride=1;
            else if(!wasLocal&&localAvailable())engineOverride=2;
            if(engineOverride!=0){failures=0;status("백그라운드 음성 인식 서비스 전환");holdUntil=now+650;return;}
        }
        // Speech providers can refuse listening while the app is hidden.
        // Preserve the independent shake path and show the real error code.
        detail("음성 인식 오류 "+e+(wasLocal?" (기기 내)":" (기본 서비스)"));
        status("백그라운드 음성 인식 재연결 중");
        holdUntil=now+Math.min(15000,700L*(1L<<failures));
    }
    private void cancel(){
        ++generation;listening=false;
        if(timeout!=null){h.removeCallbacks(timeout);timeout=null;}
        if(partialStop!=null){h.removeCallbacks(partialStop);partialStop=null;}
        if(sr!=null){try{sr.cancel();sr.destroy();}catch(Exception ignored){}sr=null;}
    }
}
