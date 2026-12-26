package kr.nls.parking;

import android.media.*;
import android.os.*;
import android.speech.*;
import android.content.Intent;
import android.content.Context;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.ArrayBlockingQueue;

/** A single microphone captures PCM both for the transmitted clip and optional
 * speech recognition. Recognition never owns a second microphone intentionally. */
final class VoiceCapture {
    static final int RATE=16000, FRAME=640; // 20ms mono PCM16
    interface Host {
        void finishVoice(VoiceCapture capture,boolean send);
        void voiceCaptureEnded(VoiceCapture capture);
        void voiceRecorded(VoiceCapture capture,File file,String error);
        void message(String text);
    }
    final Context context;
    final Host host;
    final Handler h;
    final boolean useKeywords;
    volatile boolean running=true, send=true;
    volatile boolean pipeActive=false;
    volatile ArrayBlockingQueue<byte[]> frames=new ArrayBlockingQueue<>(32);
    SpeechRecognizer recognizer;
    ParcelFileDescriptor readPipe;
    volatile ParcelFileDescriptor writePipe;
    Runnable terminal, keywordRetry;
    volatile int keywordGeneration; int keywordRestarts; boolean keywordDefault, keywordUsingOnDevice;
    volatile boolean recognizedSpeech, keywordEnded;
    VoiceCapture(MainActivity a,boolean useKeywords){this(a,a.handler,a,useKeywords);}
    VoiceCapture(Context context,Handler h,Host host,boolean useKeywords){this.context=context;this.h=h;this.host=host;this.useKeywords=useKeywords;}

    void start(){
        new Thread(this::capture,"nls-voice-capture").start();
    }
    void finish(boolean send){
        if(!send)this.send=false;
        running=false;
    }
    void closeRecognition(){
        ++keywordGeneration;if(keywordRetry!=null){h.removeCallbacks(keywordRetry);keywordRetry=null;}
        if(terminal!=null){h.removeCallbacks(terminal);terminal=null;}
        pipeActive=false;
        frames.clear();
        if(recognizer!=null){try{recognizer.cancel();recognizer.destroy();}catch(Exception ignored){}recognizer=null;}
        if(readPipe!=null){try{readPipe.close();}catch(Exception ignored){}readPipe=null;}
        ParcelFileDescriptor p=writePipe;writePipe=null;if(p!=null){try{p.close();}catch(Exception ignored){}}
    }
    // Match a terminal expression regardless of spacing or punctuation.
    static boolean endWord(String s){return RadioEndWords.isEndWord(s);}
    void finishFromKeyword(){
        if(!running)return;
        keywordEnded=true;
        host.finishVoice(this,true);
    }
    void result(Bundle b,boolean stable){
        if(!running||b==null)return;
        ArrayList<String> r=b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        String best=r==null||r.isEmpty()||r.get(0)==null?"":r.get(0);
        if(!best.trim().isEmpty())recognizedSpeech=true;
        if(terminal!=null){h.removeCallbacks(terminal);terminal=null;}
        if(endWord(best)){
            if(stable){finishFromKeyword();}
            else{terminal=()->{if(running)finishFromKeyword();};h.postDelayed(terminal,650);}
        }
    }
    void rearmKeyword(boolean fallback){
        closeRecognition();
        if(!running||keywordRestarts>=3)return;
        if(fallback)keywordDefault=true;
        keywordRestarts++;
        keywordRetry=()->{if(running)startKeywordRecognizer();};
        h.postDelayed(keywordRetry,260);
    }
    void startKeywordRecognizer(){
        if(!running)return;
        final int epoch=++keywordGeneration;
        try{
            if(!SpeechRecognizer.isRecognitionAvailable(context)&&!SpeechRecognizer.isOnDeviceRecognitionAvailable(context))return;
            ParcelFileDescriptor[] p=ParcelFileDescriptor.createPipe();readPipe=p[0];writePipe=p[1];
            keywordUsingOnDevice=!keywordDefault&&SpeechRecognizer.isOnDeviceRecognitionAvailable(context);recognizer=keywordUsingOnDevice?SpeechRecognizer.createOnDeviceSpeechRecognizer(context):SpeechRecognizer.createSpeechRecognizer(context);
            recognizer.setRecognitionListener(new RecognitionListener(){
                public void onReadyForSpeech(Bundle b){} public void onBeginningOfSpeech(){} public void onRmsChanged(float f){} public void onBufferReceived(byte[] b){} public void onEndOfSpeech(){}
                boolean current(){return running&&epoch==keywordGeneration;}
                public void onError(int e){if(!current())return;
                    if(keywordUsingOnDevice&&(e==SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED||e==SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE||e==SpeechRecognizer.ERROR_CLIENT)){rearmKeyword(true);return;}
                    if(e==SpeechRecognizer.ERROR_NO_MATCH||e==SpeechRecognizer.ERROR_SPEECH_TIMEOUT){rearmKeyword(false);return;}
                    closeRecognition();host.message("종료어 인식 제한 · 3초 무음으로 종료");
                }
                public void onResults(Bundle b){if(!current())return;result(b,true);if(running&&epoch==keywordGeneration)rearmKeyword(false);}
                public void onPartialResults(Bundle b){if(current())result(b,false);}
                public void onEvent(int t,Bundle b){}
                public void onSegmentResults(Bundle b){if(current())result(b,true);}
                public void onEndOfSegmentedSession(){if(current())rearmKeyword(false);}
            });
            Intent i=new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE,"ko-KR")
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,true)
                .putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS,VoiceBias.endWords())
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,true)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE,readPipe)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT,1)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING,AudioFormat.ENCODING_PCM_16BIT)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE,RATE)
                .putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION,RecognizerIntent.EXTRA_AUDIO_SOURCE);
            final ArrayBlockingQueue<byte[]> queue=new ArrayBlockingQueue<>(32);frames=queue;pipeActive=true;recognizer.startListening(i);
            final ParcelFileDescriptor out=writePipe;
            new Thread(()->{try(OutputStream stream=new ParcelFileDescriptor.AutoCloseOutputStream(out)){
                while(epoch==keywordGeneration&&(pipeActive||!queue.isEmpty())){byte[] f=queue.poll(100,java.util.concurrent.TimeUnit.MILLISECONDS);if(f!=null&&epoch==keywordGeneration)stream.write(f);}
            }catch(Exception ignored){}},"nls-recognition-pipe").start();
        }catch(Exception e){closeRecognition();}
    }
    void capture(){
        File result=null;String error=null;AudioRecord mic=null;
        ByteArrayOutputStream pcm=new ByteArrayOutputStream();
        long start=SystemClock.elapsedRealtime(),lastVoice=start,bgSilencedSince=0;boolean spoke=false;
        double noise=100;double[] levels=new double[50];int framesSeen=0;int voicedFrames=0,lastVoiceSize=0;
        try{
            int min=AudioRecord.getMinBufferSize(RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
            if(min<=0)throw new IOException("녹음 설정 오류");
            mic=new AudioRecord(MediaRecorder.AudioSource.MIC,RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,Math.max(min*2,FRAME*8));
            if(mic.getState()!=AudioRecord.STATE_INITIALIZED)throw new IOException("마이크 초기화 실패");
            if(running){mic.startRecording();if(useKeywords&&Build.VERSION.SDK_INT>=33)h.post(()->{if(running)startKeywordRecognizer();});}
            byte[] buf=new byte[FRAME];
            while(running){
                int n=mic.read(buf,0,buf.length);if(n<0)throw new IOException("마이크 읽기 실패");if(n==0)continue;
                long now=SystemClock.elapsedRealtime();pcm.write(buf,0,n);
                // A phone call or another recorder may have priority over the
                // background microphone. Report it instead of silently sending.
                if(context instanceof RadioService&&Build.VERSION.SDK_INT>=29&&now-start>600&&!pipeActive){
                    AudioRecordingConfiguration config=mic.getActiveRecordingConfiguration();
                    if(config!=null&&config.isClientSilenced()){
                        if(bgSilencedSince==0)bgSilencedSince=now;
                        else if(now-bgSilencedSince>900)throw new IOException("다른 앱이 마이크를 사용 중이거나 백그라운드 마이크가 차단되었습니다");
                    }else bgSilencedSince=0;
                }
                // If the device's recognition provider grabs the microphone instead of
                // consuming the pipe, stop recognition; recording and silence timeout remain.
                if(Build.VERSION.SDK_INT>=29&&pipeActive){
                    AudioRecordingConfiguration c=mic.getActiveRecordingConfiguration();
                    if(c!=null&&c.isClientSilenced()){pipeActive=false;h.post(()->{closeRecognition();host.message("종료어 인식 제한 · 3초 무음으로 종료");});}
                }
                if(pipeActive&&!frames.offer(Arrays.copyOf(buf,n))){pipeActive=false;h.post(()->{closeRecognition();host.message("종료어 인식 제한 · 3초 무음으로 종료");});}
                double sum=0;for(int k=0;k+1<n;k+=2){short v=(short)((buf[k]&255)|(buf[k+1]<<8));sum+=(double)v*v;}
                double rms=Math.sqrt(sum/Math.max(1,n/2));
                levels[framesSeen++%levels.length]=rms;
                if(framesSeen>=levels.length&&framesSeen%10==0){double[] sorted=levels.clone();Arrays.sort(sorted);noise=Math.max(30,Math.min(3000,sorted[10]));}
                double threshold=Math.max(280,noise*2.2+80);
                if(rms>threshold){if(++voicedFrames>=2){spoke=true;lastVoice=now;lastVoiceSize=pcm.size();}}
                else{voicedFrames=0;if(framesSeen<levels.length)noise=Math.max(30,Math.min(1800,noise*.98+rms*.02));}
                if(now-lastVoice>=3000||now-start>=19500){running=false;break;}
            }
        }catch(Exception e){error="음성 녹음 실패: "+e.getMessage();send=false;}
        finally{if(mic!=null){try{mic.stop();}catch(Exception ignored){}mic.release();}h.post(()->{closeRecognition();host.voiceCaptureEnded(this);});}
        if(send&&(spoke||recognizedSpeech)&&pcm.size()>=RATE/5*2){
            try{
                byte[] all=pcm.toByteArray();
                int trim=keywordEnded||(recognizedSpeech&&lastVoiceSize<RATE/5*2)?all.length:Math.min(all.length,lastVoiceSize+RATE*2/3);
                result=encode(Arrays.copyOf(all,trim-(trim%2)));
            }catch(Exception e){error="음성 변환 실패: "+e.getMessage();if(result!=null)result.delete();result=null;}
        }
        if(!send&&result!=null){result.delete();result=null;}
        final File f=result;final String e=error;
        h.post(()->host.voiceRecorded(this,f,e));
    }
    // Keep the same AAC / MP4 wire format used by Android 1.4–1.6.
    File encode(byte[] pcm)throws Exception{
        File out=File.createTempFile("nls_voice",".m4a",context.getCacheDir());
        MediaCodec codec=null;MediaMuxer mux=null;boolean started=false,success=false;
        try{
            MediaFormat fmt=MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC,RATE,1);
            fmt.setInteger(MediaFormat.KEY_AAC_PROFILE,MediaCodecInfo.CodecProfileLevel.AACObjectLC);
            fmt.setInteger(MediaFormat.KEY_BIT_RATE,32000);fmt.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE,4096);
            codec=MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);codec.configure(fmt,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);codec.start();
            mux=new MediaMuxer(out.getAbsolutePath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();int pos=0,track=-1;boolean eos=false,done=false;
            long deadline=SystemClock.elapsedRealtime()+8000;
            while(!done&&SystemClock.elapsedRealtime()<deadline){
                if(!eos){int ix=codec.dequeueInputBuffer(10000);if(ix>=0){ByteBuffer b=codec.getInputBuffer(ix);b.clear();int n=Math.min(Math.min(4096,b.remaining()),pcm.length-pos)&~1;long pts=pos*1000000L/(RATE*2L);if(n>0){b.put(pcm,pos,n);codec.queueInputBuffer(ix,0,n,pts,0);pos+=n;}else{codec.queueInputBuffer(ix,0,0,pts,MediaCodec.BUFFER_FLAG_END_OF_STREAM);eos=true;}}}
                int ix=codec.dequeueOutputBuffer(info,10000);
                if(ix==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){track=mux.addTrack(codec.getOutputFormat());mux.start();started=true;}
                else if(ix>=0){ByteBuffer b=codec.getOutputBuffer(ix);if(info.size>0&&(info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0&&started){b.position(info.offset);b.limit(info.offset+info.size);mux.writeSampleData(track,b,info);}done=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;codec.releaseOutputBuffer(ix,false);}
            }
            if(!done||!started)throw new IOException("AAC 변환 시간 초과");
            mux.stop();started=false;success=true;return out;
        }finally{if(codec!=null){try{codec.stop();}catch(Exception ignored){}codec.release();}if(mux!=null){if(started)try{mux.stop();}catch(Exception ignored){}mux.release();}if(!success)out.delete();}
    }
}
