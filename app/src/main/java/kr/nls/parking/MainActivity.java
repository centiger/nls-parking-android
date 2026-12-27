package kr.nls.parking;
import android.app.*;import android.media.MediaRecorder;import android.util.Base64;import com.google.firebase.database.*;import java.io.*;import android.os.*;import android.content.*;import android.content.pm.PackageManager;import android.webkit.*;import androidx.webkit.WebViewAssetLoader;import com.google.firebase.*;import com.google.firebase.auth.*;
public class MainActivity extends Activity implements VoiceCapture.Host {
 VoiceControl voice; volatile VoiceCapture voiceCapture; volatile boolean voiceMode=false, voicePreparing=false, manualPreparing=false; WebView w; PermissionRequest pending; volatile MediaRecorder recorder; java.io.File recording; volatile boolean held, acquiring, sending; int generation; Handler handler=new Handler(Looper.getMainLooper()); DatabaseReference floor; String origin="https://appassets.androidplatform.net";
 public void onCreate(Bundle b){super.onCreate(b);voice=new VoiceControl(this);setVolumeControlStream(android.media.AudioManager.STREAM_MUSIC); if(FirebaseApp.getApps(this).isEmpty())FirebaseApp.initializeApp(this,new FirebaseOptions.Builder().setApiKey("AIzaSyDqVrb-KMOzMv160vuktgL-j4e6pIi6j2E").setApplicationId("1:662746409577:web:139190e40bf175c9acd0f8").setProjectId("donong-park").setDatabaseUrl("https://donong-park-default-rtdb.asia-southeast1.firebasedatabase.app").build());
 w=new WebView(this);setContentView(w);w.getSettings().setJavaScriptEnabled(true);w.getSettings().setDomStorageEnabled(true);w.getSettings().setMediaPlaybackRequiresUserGesture(false);w.getSettings().setAllowFileAccess(false);w.getSettings().setAllowContentAccess(false);
 WebViewAssetLoader loader=new WebViewAssetLoader.Builder().addPathHandler("/assets/",new WebViewAssetLoader.AssetsPathHandler(this)).build();
 w.setWebViewClient(new WebViewClient(){public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest r){return loader.shouldInterceptRequest(r.getUrl());}public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){return !r.getUrl().toString().startsWith(origin+"/assets/");}});
 w.setWebChromeClient(new WebChromeClient(){public void onPermissionRequest(PermissionRequest r){runOnUiThread(()->{if(!origin.equals(r.getOrigin().toString())||!java.util.Arrays.asList(r.getResources()).contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)){r.deny();return;}if(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)r.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE});else{pending=r;requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO},1);}});}public void onPermissionRequestCanceled(PermissionRequest r){if(pending==r)pending=null;}});
 w.addJavascriptInterface(new Bridge(),"NLSNative");w.loadUrl(origin+"/assets/index.html");handler.postDelayed(()->Updater.check(this,false),2500);if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},2);
 }
 public void onRequestPermissionsResult(int r,String[] p,int[] g){super.onRequestPermissionsResult(r,p,g);if(r==3){boolean granted=g.length>0&&g[0]==PackageManager.PERMISSION_GRANTED;voice.permissionResult(granted);RadioService.refreshBackground();message(granted?"마이크 허용 완료 · 음성 대기 시작":"마이크 권한을 설정에서 허용하세요");}if(r==1&&pending!=null){if(g.length>0&&g[0]==PackageManager.PERMISSION_GRANTED)pending.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE});else pending.deny();pending=null;}}
 void reply(boolean ok){if(w!=null)w.evaluateJavascript("window.nativeResult("+ok+")",null);}
 @Override public void message(String text){if(w!=null)w.evaluateJavascript("window.nativeTxStatus("+org.json.JSONObject.quote(text)+")",null);}
 long clock(){return System.currentTimeMillis()+RadioService.serverOffset;}
 void releaseFloor(String token){if(floor==null)return;floor.runTransaction(new Transaction.Handler(){public Transaction.Result doTransaction(MutableData d){if(token.equals(d.child("token").getValue(String.class)))d.setValue(null);return Transaction.success(d);}public void onComplete(DatabaseError e,boolean c,DataSnapshot s){}});}
 String lease; Runnable limit=()->endTalk(true);
 android.media.ToneGenerator tone; boolean closing;
 void beep(int type,int ms){try{if(tone==null)tone=new android.media.ToneGenerator(android.media.AudioManager.STREAM_MUSIC,65);tone.startTone(type,ms);}catch(Exception ignored){}}
 boolean isLocalTransmitting(){return held||acquiring||sending||recorder!=null||voiceCapture!=null||voicePreparing||manualPreparing;}
 boolean isTransmitting(){return isLocalTransmitting()||RadioService.backgroundBusy();}
 boolean voiceTransmission(){return (voiceMode&&isLocalTransmitting()&&!sending)||RadioService.backgroundStoppable();}
 void voiceDiagnostic(String text){if(w!=null)w.evaluateJavascript("window.nativeVoiceDiagnostic&&window.nativeVoiceDiagnostic("+org.json.JSONObject.quote(text)+")",null);}
 void voiceCommand(org.json.JSONArray candidates,boolean automatic,int token){if(w!=null)w.evaluateJavascript("window.nativeVoiceCommand("+candidates.toString()+","+automatic+","+token+")",null);}
 void beginTalk(String id){beginTalk(id,false);}
 void beginTalk(String id,boolean automatic){beginTalk(id,automatic,true);}
 void beginTalk(String id,boolean automatic,boolean useKeywords){
  if(isTransmitting()||!voice.foreground||!RadioService.active||RadioService.receiving||!RadioService.online){if(automatic)message("무전 사용 중 · 잠시 후 다시 시도");return;}
  if(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO},3);return;}
  boolean fromRecognition=voice.commandActive()||voice.dispatching;voice.cancelCommand();voiceMode=automatic;held=true;acquiring=true;int g=++generation;String token=java.util.UUID.randomUUID().toString();lease=token;
  floor=FirebaseDatabase.getInstance().getReference("radio24/floor");message("무전 채널 연결 중");
  floor.runTransaction(new Transaction.Handler(){
   public Transaction.Result doTransaction(MutableData d){Long until=d.child("until").getValue(Long.class);if(until!=null&&until>clock())return Transaction.abort();java.util.Map<String,Object> m=new java.util.HashMap<>();m.put("id",id);m.put("name",RadioService.memberName);m.put("token",token);m.put("until",clock()+(automatic?35000:25000));d.setValue(m);return Transaction.success(d);}
   public void onComplete(DatabaseError e,boolean committed,DataSnapshot snap){acquiring=false;
    if(!committed||e!=null){held=false;voiceMode=false;message("무전 채널 사용 중 또는 연결 실패");return;}
    if(!held||g!=generation||!RadioService.active||!RadioService.online||!voice.foreground||RadioService.receiving){held=false;voiceMode=false;releaseFloor(token);return;}
    if(automatic){voicePreparing=true;message("무전 송신 준비 · 신호음 뒤 말씀하세요");voice.signal(()->{
      if(!held||g!=generation||!RadioService.active||!RadioService.online||!voice.foreground||RadioService.receiving){voicePreparing=false;held=false;voiceMode=false;releaseFloor(token);return;}
      voicePreparing=false;voiceCapture=new VoiceCapture(MainActivity.this,useKeywords);message(useKeywords?"음성 송신 · 종료어 또는 3초 무음":"제스처 송신 · 다시 제스처 또는 3초 무음");voiceCapture.start();handler.postDelayed(limit,20000);
    });return;}
    manualPreparing=true;Runnable recordManual=()->{if(g!=generation){releaseFloor(token);return;}manualPreparing=false;if(!held||!voice.foreground||!RadioService.active||!RadioService.online||RadioService.receiving){held=false;releaseFloor(token);return;}try{recording=File.createTempFile("nls_tx",".m4a",getCacheDir());recorder=new MediaRecorder();recorder.setAudioSource(MediaRecorder.AudioSource.MIC);recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);recorder.setAudioChannels(1);recorder.setAudioSamplingRate(44100);recorder.setAudioEncodingBitRate(48000);recorder.setOutputFile(recording.getAbsolutePath());recorder.prepare();recorder.start();beep(android.media.ToneGenerator.TONE_PROP_ACK,100);message("녹음 중 · 떼면 전송");handler.postDelayed(limit,20000);}catch(Exception ex){endTalk(false);message("마이크 오류: "+ex.getMessage());}};if(fromRecognition)handler.postDelayed(recordManual,200);else recordManual.run();
   }},false);
 }
 @Override public void finishVoice(VoiceCapture c,boolean send){if(c==voiceCapture)endTalk(send);}
 @Override public void voiceCaptureEnded(VoiceCapture c){if(c==voiceCapture){held=false;sending=c.send;handler.removeCallbacks(limit);if(c.send)message("음성 전송 준비 중");}}
 @Override public void voiceRecorded(VoiceCapture c,File f,String error){
  if(c!=voiceCapture){if(f!=null)f.delete();return;}
  voiceCapture=null;held=false;sending=false;voiceMode=false;handler.removeCallbacks(limit);String token=lease;
  if(error!=null||f==null||!c.send||!RadioService.online||!RadioService.active||closing){
   if(f!=null)f.delete();releaseFloor(token);message(error!=null?error:"수신 대기 · 전송할 음성 없음");return;
  }
  sendFile(f,token);
 }
 void endTalk(boolean send){
  held=false;generation++;handler.removeCallbacks(limit);
  if(manualPreparing){manualPreparing=false;releaseFloor(lease);message("수신 대기");return;}
  if(voicePreparing){voicePreparing=false;voiceMode=false;voice.clearCue();releaseFloor(lease);message("수신 대기");return;}
  if(voiceCapture!=null){voiceCapture.finish(send);voiceCapture.closeRecognition();sending=send;message(send?"음성 전송 준비 중":"수신 대기");return;}
  if(recorder==null)return;
  boolean ok=false;try{recorder.stop();ok=true;}catch(Exception ignored){}finally{recorder.release();recorder=null;}File f=recording;recording=null;String token=lease;
  if(!ok||!send||!RadioService.online||!RadioService.active){if(f!=null)f.delete();releaseFloor(token);message("수신 대기");return;}sendFile(f,token);
 }
 void sendFile(File f,String token){
  sending=true;message("음성 전송 중");try{byte[] bytes=new byte[(int)f.length()];try(DataInputStream in=new DataInputStream(new FileInputStream(f))){in.readFully(bytes);}java.util.Map<String,Object> clip=new java.util.HashMap<>();clip.put("from",RadioService.deviceId);clip.put("name",RadioService.memberName);clip.put("at",ServerValue.TIMESTAMP);clip.put("mime","audio/mp4");clip.put("data",Base64.encodeToString(bytes,Base64.NO_WRAP));DatabaseReference out=FirebaseDatabase.getInstance().getReference("radio24/clips").push();out.setValue(clip).addOnCompleteListener(t->{sending=false;releaseFloor(token);if(t.isSuccessful()&&!closing)beep(android.media.ToneGenerator.TONE_PROP_BEEP,100);message(t.isSuccessful()?"수신 대기":"음성 전송 실패");if(t.isSuccessful())handler.postDelayed(()->out.removeValue(),60000);});}catch(Exception ex){sending=false;releaseFloor(token);message("음성 전송 실패");}finally{f.delete();}
 }
 @Override public boolean dispatchKeyEvent(android.view.KeyEvent e){if(voice!=null&&voice.key(e))return true;return super.dispatchKeyEvent(e);}
 @Override protected void onResume(){super.onResume();if(voice!=null)voice.resume();RadioService.activityVisible(this,true);}
 @Override protected void onDestroy(){if(voice!=null)voice.pause();RadioService.activityDestroyed(this);if(voiceCapture!=null){voiceCapture.finish(false);voiceCapture.closeRecognition();}if(tone!=null){tone.release();tone=null;}if(w!=null){w.destroy();w=null;}super.onDestroy();}
 @Override protected void onPause(){if(voice!=null)voice.pause();if(!sending)endTalk(false);RadioService.activityVisible(this,false);super.onPause();}
 class Bridge { @JavascriptInterface public String sender(){return RadioService.sender;} @JavascriptInterface public void updates(){runOnUiThread(()->Updater.check(MainActivity.this,true));}@JavascriptInterface public void talkStart(String id){runOnUiThread(()->beginTalk(id));} @JavascriptInterface public void talkEnd(){runOnUiThread(()->endTalk(true));} @JavascriptInterface public void talkCancel(){runOnUiThread(()->endTalk(false));} @JavascriptInterface public boolean transmitting(){return isTransmitting();}
 @JavascriptInterface public boolean voiceTransmission(){return MainActivity.this.voiceTransmission();}
 @JavascriptInterface public boolean voiceListening(){return voice.commandActive();}
 @JavascriptInterface public String installationId(){return DeviceIdentity.get(MainActivity.this);}
 @JavascriptInterface public boolean recognitionLocal(){return voice.preferLocal;}
 @JavascriptInterface public void setRecognitionLocal(boolean value){runOnUiThread(()->voice.configureRecognition(value));}
 @JavascriptInterface public boolean voiceAuto(){return voice.autoEnabled;}
 @JavascriptInterface public String voiceStatus(){return voice.standbyStatus;}
 @JavascriptInterface public void setVoiceAuto(boolean value){runOnUiThread(()->voice.configureAuto(value));}
 @JavascriptInterface public void voiceReady(boolean value){runOnUiThread(()->voice.setReady(value));}
 @JavascriptInterface public void voiceToggle(){runOnUiThread(()->voice.toggleAuto());}
 @JavascriptInterface public boolean voiceCanDispatch(int token){return voice.canDispatch(token);}
 @JavascriptInterface public void voiceHandled(int token){runOnUiThread(()->voice.handled(token));}
 @JavascriptInterface public boolean backgroundTransmitting(){return RadioService.backgroundBusy();}
 @JavascriptInterface public boolean backgroundVoice(){return getSharedPreferences("nls_voice",MODE_PRIVATE).getBoolean("background_voice",false);}
 @JavascriptInterface public String backgroundVoiceDiagnostic(){return RadioService.backgroundVoiceDiagnostic();}
 @JavascriptInterface public boolean backgroundParking(){return getSharedPreferences("nls_voice",MODE_PRIVATE).getBoolean("background_parking",false);}
 @JavascriptInterface public void setBackgroundModes(boolean shake,boolean speech,boolean parking){runOnUiThread(()->{
     getSharedPreferences("nls_voice",MODE_PRIVATE).edit().putBoolean("background_shake",shake).putBoolean("background_voice",speech).putBoolean("background_parking",parking).apply();
     RadioService.refreshBackground();
     if((shake||speech||parking)&&checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){voice.permissionAsked=false;voice.askPermission();}
 });}
 @JavascriptInterface public boolean backgroundShake(){return getSharedPreferences("nls_voice",MODE_PRIVATE).getBoolean("background_shake",false);}
 @JavascriptInterface public String backgroundShakeDiagnostic(){return RadioService.backgroundDiagnostic();}
 @JavascriptInterface public String backgroundShakeStatus(){return RadioService.backgroundStatus();}
 @JavascriptInterface public void setBackgroundShake(boolean value){runOnUiThread(()->{
     getSharedPreferences("nls_voice",MODE_PRIVATE).edit().putBoolean("background_shake",value).apply();
     RadioService.refreshBackground();
     if(value&&checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){voice.permissionAsked=false;voice.askPermission();}
 });}
 @JavascriptInterface public String shakeMode(){return ShakeDetector.validated(getSharedPreferences("nls_voice",MODE_PRIVATE).getString("shake_mode",ShakeDetector.DEFAULT));}
 @JavascriptInterface public void setShakeMode(String value){runOnUiThread(()->voice.configureShakeMode(value));}
 @JavascriptInterface public String gesture(){return voice.gesture;}
 @JavascriptInterface public void setGesture(String value){runOnUiThread(()->voice.setting(value));}
 @JavascriptInterface public void voiceActivate(){runOnUiThread(()->voice.activate());}
 @JavascriptInterface public void voiceRadio(){runOnUiThread(()->beginTalk(RadioService.deviceId,true));}
 @JavascriptInterface public void voiceStop(){runOnUiThread(()->{if(!RadioService.finishBackground())endTalk(true);});}
 @JavascriptInterface public void feedback(){runOnUiThread(()->voice.feedback());}
 @JavascriptInterface public boolean online(){return RadioService.online;}@JavascriptInterface public boolean needsPassword(){return FirebaseAuth.getInstance().getCurrentUser()==null;} @JavascriptInterface public void connect(String password,String id,String name){runOnUiThread(()->{Runnable start=()->{try{FirebaseDatabase.getInstance().goOnline();Intent i=new Intent(MainActivity.this,RadioService.class).putExtra("id",id).putExtra("name",name);startForegroundService(i);reply(true);}catch(Exception e){reply(false);}};if(FirebaseAuth.getInstance().getCurrentUser()!=null)start.run();else FirebaseAuth.getInstance().signInWithEmailAndPassword("nls@nsl.com",password).addOnCompleteListener(t->{if(t.isSuccessful())start.run();else reply(false);});});} @JavascriptInterface public void stop(){runOnUiThread(()->{if(closing)return;closing=true;voice.pause();endTalk(false);
   com.google.android.gms.tasks.Task<Void> removed=RadioService.shutdown();
   stopService(new Intent(MainActivity.this,RadioService.class));if(tone!=null){tone.release();tone=null;}
   message("무전 종료 · 접속 기록 정리 중");
   final Runnable done=()->{if(isFinishing()||isDestroyed())return;if(w!=null){w.stopLoading();w.loadUrl("about:blank");}FirebaseDatabase.getInstance().goOffline();finishAndRemoveTask();};
   handler.postDelayed(done,1600);if(removed!=null)removed.addOnCompleteListener(t->{handler.removeCallbacks(done);done.run();});else{handler.removeCallbacks(done);done.run();}
 });} @JavascriptInterface public boolean active(){return RadioService.active;} @JavascriptInterface public boolean receiving(){return RadioService.receiving;} }
}