package kr.nls.parking;
import android.app.*;import android.content.pm.ServiceInfo;import android.content.*;import android.os.*;import android.media.*;import android.util.Base64;import com.google.firebase.database.*;import java.io.*;import java.util.*;
public class RadioService extends Service {
 static volatile RadioService instance; static volatile Runnable beforePlayback; static com.google.android.gms.tasks.Task<Void> shutdown(){return instance!=null?instance.detach():null;} ToneGenerator tone; MediaPlayer cue;
 private static volatile java.lang.ref.WeakReference<MainActivity> activityRef=new java.lang.ref.WeakReference<>(null);
 private static volatile boolean visible;
 private volatile boolean microphoneType;
 private volatile BackgroundRadio background;
 static void activityVisible(MainActivity a,boolean value){
   if(value){activityRef=new java.lang.ref.WeakReference<>(a);visible=true;}
   else if(activityRef.get()==a){visible=false;}else return;
   refreshBackground();
 }
 static void activityDestroyed(MainActivity a){if(activityRef.get()==a){visible=false;activityRef.clear();refreshBackground();}}
 static boolean uiVisible(){return visible&&activityRef.get()!=null;}
 static boolean localBusy(){MainActivity a=activityRef.get();return a!=null&&a.isLocalTransmitting();}
 static void refreshBackground(){RadioService s=instance;if(s!=null&&s.background!=null)s.background.sync(uiVisible());}
 static boolean backgroundBusy(){RadioService s=instance;return s!=null&&s.background!=null&&s.background.busy();}
 static boolean backgroundStoppable(){RadioService s=instance;return s!=null&&s.background!=null&&s.background.stoppable();}
 static boolean finishBackground(){RadioService s=instance;if(s==null||s.background==null||!s.background.stoppable())return false;s.background.finishByGesture();return true;}
 static String backgroundVoiceDiagnostic(){RadioService s=instance;return s!=null&&s.background!=null?s.background.voiceDiagnostic():"무전 연결 후 준비됩니다";}
 static String backgroundDiagnostic(){RadioService s=instance;return s!=null&&s.background!=null?s.background.diagnostic():"무전 연결 후 준비됩니다";}
 boolean screenInteractive(){PowerManager pm=getSystemService(PowerManager.class);return pm==null||pm.isInteractive();}
 static String backgroundStatus(){RadioService s=instance;return s!=null&&s.background!=null?s.background.status():"무전 연결 후 준비됩니다";}
 boolean micReady(){return microphoneType;}
 private Notification notification(){
   PendingIntent open=PendingIntent.getActivity(this,1,new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
   PendingIntent stop=PendingIntent.getService(this,2,new Intent(this,RadioService.class).setAction("stop"),PendingIntent.FLAG_IMMUTABLE);
   Notification.Builder b=new Notification.Builder(this,"radio").setSmallIcon(android.R.drawable.ic_btn_speak_now)
    .setContentTitle(background!=null&&background.busy()?"NLS 무전 송신":"NLS 무전 수신 대기")
    .setContentText(background!=null&&background.enabled()?background.notificationStatus():"다른 앱 사용 중에도 수신 시도 중")
    .setContentIntent(open).setOngoing(true).addAction(android.R.drawable.ic_menu_close_clear_cancel,"무전 종료",stop);
   if(background!=null&&background.stoppable()){
     PendingIntent finish=PendingIntent.getService(this,3,new Intent(this,RadioService.class).setAction("finish_background"),PendingIntent.FLAG_IMMUTABLE);
     b.addAction(android.R.drawable.ic_media_pause,"송신 마침",finish);
   }else if(background!=null&&background.enabled()&&!background.busy()){
     PendingIntent start=PendingIntent.getService(this,4,new Intent(this,RadioService.class).setAction("start_background"),PendingIntent.FLAG_IMMUTABLE);
     b.addAction(android.R.drawable.ic_btn_speak_now,"무전 송신",start);
   }
   return b.build();
 }
 private void startTypedForeground(boolean mic){
   if(Build.VERSION.SDK_INT>=29){
     int type=ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK;
     if(mic&&Build.VERSION.SDK_INT>=30)type|=ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
     startForeground(10,notification(),type);
   }else startForeground(10,notification());
 }
 void prepareMicrophoneType(){
   if(microphoneType||!active||!uiVisible()||checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=android.content.pm.PackageManager.PERMISSION_GRANTED)return;
   try{startTypedForeground(true);microphoneType=true;}catch(Exception e){microphoneType=false;}
 }
 void releaseMicrophoneType(){
   if(!microphoneType)return;
   // No background microphone use when disabled or service is stopped.
   microphoneType=false;
   if(active)try{startTypedForeground(false);}catch(Exception ignored){}
 }
 void quietForegroundAfterTx(){MainActivity a=activityRef.get();if(uiVisible()&&a!=null&&a.voice!=null)a.voice.beforeReceive();}
 void backgroundChanged(){
   if(!active)return;
   try{getSystemService(NotificationManager.class).notify(10,notification());}catch(Exception ignored){}
   MainActivity a=activityRef.get();if(uiVisible()&&a!=null&&background!=null&&background.busy())a.message(background.status());
 }
 public static volatile boolean active=false,receiving=false,online=false; public static volatile long serverOffset=0; public static volatile String deviceId,memberName="",sender=""; String id; PresenceTracker presence; int sessionEpoch; DatabaseReference root,clips,member,info,offsetRef; ChildEventListener listener; ValueEventListener conn,offsetListener; long offset=0,started; MediaPlayer player; File file; Handler h=new Handler(Looper.getMainLooper()); ArrayDeque<DataSnapshot> queue=new ArrayDeque<>();
 public IBinder onBind(Intent i){return null;} long clock(){return System.currentTimeMillis()+offset;}
 public int onStartCommand(Intent i,int flags,int startId){if(i!=null&&"start_background".equals(i.getAction())){if(active&&background!=null)background.startFromNotification();else stopSelf();return START_NOT_STICKY;}if(i!=null&&"finish_background".equals(i.getAction())){if(active)finishBackground();else stopSelf();return START_NOT_STICKY;}if(i==null||"stop".equals(i.getAction())){detach();stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();return START_NOT_STICKY;}String next=i.getStringExtra("id");if(next==null){stopSelf();return START_NOT_STICKY;} if(active&&next.equals(id)){refreshBackground();return START_NOT_STICKY;}detach();instance=this;id=next;deviceId=id;memberName=i.getStringExtra("name");if(memberName==null)memberName="";final int session=++sessionEpoch;
 NotificationManager nm=getSystemService(NotificationManager.class);nm.createNotificationChannel(new NotificationChannel("radio","NLS 무전 대기",NotificationManager.IMPORTANCE_LOW));startTypedForeground(false);active=true;
 FirebaseDatabase db=FirebaseDatabase.getInstance();root=db.getReference("radio24");clips=root.child("clips");background=new BackgroundRadio(this,root);member=root.child("members").child(id);info=db.getReference(".info/connected");offsetRef=db.getReference(".info/serverTimeOffset");started=clock();offsetListener=new ValueEventListener(){public void onDataChange(DataSnapshot s){Long v=s.getValue(Long.class);if(v!=null){offset=v;serverOffset=v;}}public void onCancelled(DatabaseError e){}};offsetRef.addValueEventListener(offsetListener);presence=new PresenceTracker(h,member,DeviceIdentity.get(this),memberName);final PresenceTracker tracker=presence;
 conn=new ValueEventListener(){public void onDataChange(DataSnapshot s){if(!active||session!=sessionEpoch)return;online=Boolean.TRUE.equals(s.getValue(Boolean.class));tracker.connection(online);refreshBackground();}public void onCancelled(DatabaseError e){if(session==sessionEpoch){online=false;tracker.connection(false);refreshBackground();}}};info.addValueEventListener(conn);
 listener=new ChildEventListener(){public void onChildAdded(DataSnapshot s,String prev){if(valid(s)){if(queue.size()<8)queue.add(s);drain();}}public void onChildChanged(DataSnapshot s,String p){}public void onChildRemoved(DataSnapshot s){}public void onChildMoved(DataSnapshot s,String p){}public void onCancelled(DatabaseError e){}};clips.addChildEventListener(listener);refreshBackground();return START_NOT_STICKY;}
 boolean valid(DataSnapshot s){Long at=s.child("at").getValue(Long.class);String from=s.child("from").getValue(String.class),data=s.child("data").getValue(String.class);return at!=null&&at>=started-1000&&clock()-at<=5000&&at-clock()<3000&&!id.equals(from)&&data!=null&&data.length()<2000000;}
 void drain(){if(!active||player!=null||backgroundBusy())return;while(!queue.isEmpty()){DataSnapshot s=queue.remove();if(!valid(s))continue;try{if(background!=null)background.beforeReceive();String mime=s.child("mime").getValue(String.class);file=File.createTempFile("radio",mime!=null&&mime.contains("mp4")?".m4a":".webm",getCacheDir());try(FileOutputStream out=new FileOutputStream(file)){out.write(Base64.decode(s.child("data").getValue(String.class),Base64.DEFAULT));}player=new MediaPlayer();player.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());player.setWakeMode(this,PowerManager.PARTIAL_WAKE_LOCK);player.setDataSource(file.getAbsolutePath());player.setOnPreparedListener(m->{if(valid(s)){receiving=true;Runnable hook=beforePlayback;if(hook!=null)try{hook.run();}catch(Exception ignored){}sender=s.child("name").getValue(String.class);if(sender==null)sender="이름 미등록";playCue(m);}else finish();});player.setOnCompletionListener(m->{if(active&&player==m){signal(ToneGenerator.TONE_PROP_BEEP,110);h.postDelayed(()->{if(player==m)finish();},140);}});player.setOnErrorListener((m,w,e)->{finish();return true;});player.prepareAsync();return;}catch(Exception e){clearPlayer();}}}
 void startVoice(MediaPlayer m){if(active&&player==m){try{m.start();h.postDelayed(timeout,23000);}catch(Exception e){finish();}}}
 void releaseCue(){if(cue!=null){cue.release();cue=null;}}
 void playCue(MediaPlayer m){try{cue=MediaPlayer.create(this,R.raw.radio_signal);if(cue==null){startVoice(m);return;}cue.setWakeMode(this,PowerManager.PARTIAL_WAKE_LOCK);cue.setOnCompletionListener(c->{if(cue==c){releaseCue();startVoice(m);}});cue.setOnErrorListener((c,w,e)->{if(cue==c){releaseCue();startVoice(m);}return true;});cue.start();}catch(Exception e){releaseCue();startVoice(m);}}
 void signal(int type,int ms){try{if(tone==null)tone=new ToneGenerator(AudioManager.STREAM_MUSIC,65);tone.startTone(type,ms);}catch(Exception ignored){}}
 Runnable timeout=()->finish();void clearPlayer(){releaseCue();h.removeCallbacks(timeout);receiving=false;sender="";if(player!=null){player.release();player=null;}if(file!=null){file.delete();file=null;}}void finish(){clearPlayer();if(background!=null)background.afterReceive();drain();}
 com.google.android.gms.tasks.Task<Void> detach(){active=false;online=false;microphoneType=false;if(background!=null){background.shutdown();background=null;}sessionEpoch++;h.removeCallbacksAndMessages(null);if(tone!=null){tone.release();tone=null;}queue.clear();clearPlayer();if(clips!=null&&listener!=null)clips.removeEventListener(listener);if(info!=null&&conn!=null)info.removeEventListener(conn);if(offsetRef!=null&&offsetListener!=null)offsetRef.removeEventListener(offsetListener);PresenceTracker old=presence;presence=null;member=null;return old!=null?old.stop():null;}public void onDestroy(){detach();instance=null;stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy();}
}