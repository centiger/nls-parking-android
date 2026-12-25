package kr.nls.parking;

import android.content.*;
import android.content.pm.PackageManager;
import android.hardware.*;
import android.media.*;
import android.os.*;
import android.speech.*;
import android.view.KeyEvent;
import java.util.ArrayList;

/** Foreground, opt-in gesture and single-utterance recognition. */
final class VoiceControl implements SensorEventListener {
    final MainActivity a; final Handler h; final SensorManager sensors;
    final android.content.SharedPreferences prefs;
    volatile String gesture;
    volatile boolean foreground, listening, starting;
    SpeechRecognizer sr; MediaPlayer cue;
    int serial; long firstKeyAt,lastShake,firstShake;int shakeHits;
    Runnable singleVolume, timeout, cueTimeout, availability;
    VoiceControl(MainActivity a){
        this.a=a;h=a.handler;sensors=(SensorManager)a.getSystemService(Context.SENSOR_SERVICE);
        prefs=a.getSharedPreferences("nls_voice",Context.MODE_PRIVATE);
        gesture=prefs.getString("gesture","button");
    }
    void setting(String s){
        if(!s.equals("button")&&!s.equals("up")&&!s.equals("down")&&!s.equals("shake"))return;
        gesture=s;prefs.edit().putString("gesture",s).apply();firstKeyAt=0;shakeHits=0;
        if(singleVolume!=null){h.removeCallbacks(singleVolume);singleVolume=null;}
        register();
    }
    void resume(){foreground=true;register();}
    void pause(){foreground=false;cancelCommand();clearCue();if(sensors!=null)sensors.unregisterListener(this);if(singleVolume!=null){h.removeCallbacks(singleVolume);singleVolume=null;}firstKeyAt=0;}
    void register(){if(sensors==null)return;sensors.unregisterListener(this);if(foreground&&gesture.equals("shake")){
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
        float[] v=e.values;double g=Math.sqrt(v[0]*v[0]+v[1]*v[1]+v[2]*v[2])/SensorManager.GRAVITY_EARTH;
        long now=SystemClock.elapsedRealtime();
        if(g<2.6||now-lastShake<170)return;
        lastShake=now;if(now-firstShake>950){firstShake=now;shakeHits=0;}
        if(++shakeHits>=2){shakeHits=0;firstShake=now+1700;lastShake=now+1700;activate();}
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
    void activate(){
        if(!foreground||!RadioService.active||!RadioService.online){a.message("앱을 열고 서버에 접속하세요");return;}
        if(a.voiceTransmission()){a.endTalk(true);return;}
        if(starting||listening){cancelCommand();a.message("음성 명령 취소");return;}
        if(a.isTransmitting()||RadioService.receiving){a.message("무전 사용 중 · 잠시 후 다시 시도");return;}
        if(a.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            a.requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO},3);return;
        }
        if(!SpeechRecognizer.isRecognitionAvailable(a)){a.message("음성 인식 서비스 없음 · Google 음성 인식 사용 설정 확인");return;}
        int token=++serial;starting=true;a.message("음성 명령 준비 중");
        signal(()->{if(token==serial&&foreground&&RadioService.active&&!RadioService.receiving){starting=false;listen(token);}else cancelCommand();});
    }
    void listen(int token){
        try{
            sr=SpeechRecognizer.createSpeechRecognizer(a);listening=true;a.message("음성 명령 듣는 중 · 말씀하세요");
            sr.setRecognitionListener(new RecognitionListener(){
                boolean current(){return token==serial&&listening;}
                public void onReadyForSpeech(Bundle b){if(current())a.message("음성 명령 듣는 중 · 말씀하세요");}
                public void onBeginningOfSpeech(){}public void onRmsChanged(float r){}public void onBufferReceived(byte[] b){}public void onEndOfSpeech(){}
                public void onError(int e){if(!current())return;cancelCommand();a.message(e==SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS?"음성 인식 마이크 권한을 확인하세요":"명령을 인식하지 못했습니다 · 다시 시도");}
                public void onResults(Bundle b){if(!current())return;
                    ArrayList<String> list=b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    String best=list==null||list.isEmpty()?"":list.get(0);cancelCommand();
                    if(!foreground||RadioService.receiving)return;
                    if(best.trim().isEmpty()){a.message("음성 명령 없음");return;}
                    a.message("인식: "+best);h.postDelayed(()->{if(foreground&&RadioService.active&&RadioService.online&&!RadioService.receiving&&token+1==serial)a.voiceCommand(best);},250);
                }
                public void onPartialResults(Bundle b){}public void onEvent(int t,Bundle b){}
            });
            Intent i=new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_LANGUAGE,"ko-KR").putExtra(RecognizerIntent.EXTRA_MAX_RESULTS,3).putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,true);
            sr.startListening(i);
            timeout=()->{if(token==serial){cancelCommand();a.message("음성 명령 시간 초과");}};h.postDelayed(timeout,12000);
            availability=new Runnable(){public void run(){if(token!=serial||!listening)return;if(!foreground||!RadioService.active||!RadioService.online||RadioService.receiving){cancelCommand();a.message("무전 수신 또는 연결 상태 변경으로 명령 취소");}else h.postDelayed(this,150);}};h.postDelayed(availability,150);
        }catch(Exception ex){cancelCommand();a.message("음성 인식 시작 실패");}
    }
    void cancelCommand(){
        ++serial;starting=false;listening=false;
        if(timeout!=null){h.removeCallbacks(timeout);timeout=null;}
        if(availability!=null){h.removeCallbacks(availability);availability=null;}
        if(sr!=null){try{sr.cancel();sr.destroy();}catch(Exception ignored){}sr=null;}
        clearCue();
    }
    boolean commandActive(){return starting||listening;}
}
