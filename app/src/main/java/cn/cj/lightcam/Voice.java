package cn.cj.lightcam;

import android.media.*;
import android.os.*;
import com.k2fsa.sherpa.onnx.*;
import java.util.concurrent.*;

/** Foreground only. All native objects stay on one worker, including teardown. */
final class Voice {
    private final MainActivity host;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private volatile int generation;
    private boolean running;
    boolean failed;
    private volatile int readyId=-1,rate;
    volatile MovieSound sound;
    volatile boolean commandsAllowed=true;
    int audioRate(){return running&&readyId==generation?rate:0;}
    void afterMicReleased(Runnable task){
        if(!worker.isShutdown())worker.execute(()->host.ui.post(task));
    }
    void hint(){
        if(audioRate()>0)host.voiceText(host.recording?"说「停止录像」":"拍照 · 拍视频 · 小光助手");
    }
    Voice(MainActivity owner){host=owner;}
    boolean valid(){
        return host.active && host.hasWindowFocus() && host.voiceEnabled && (host.live||host.recording) &&
            host.allowed(MainActivity.MIC);
    }
    void resume(){
        if(running){hint();return;}
        if(failed||!valid()||worker.isShutdown()||host.recording)return;
        running=true;
        int id=++generation;
        host.voiceText("正在准备离线语音…");
        worker.execute(()->listen(id));
    }
    void pause(){
        ++generation;
        running=false;
        host.voiceLevel(0);
        host.voiceText(!host.voiceEnabled?"语音关闭":!host.allowed(MainActivity.MIC)?"麦克风未授权":failed?"点麦克风重试":"语音待命");
    }
    void dictate(Dictation take,Dictation.Listener callback){
        pause();
        if(!worker.isShutdown())worker.execute(()->take.run(host.getAssets(),callback));
    }
    void close(){pause();worker.shutdown();}
    void message(int id,String msg){
        host.ui.post(()->{if(id==generation&&valid())host.voiceText(msg);});
    }
    void error(int id,String msg){
        host.ui.post(()->{
            if(id!=generation)return;
            failed=true;running=false;
            host.voiceText("点麦克风重试");host.say(msg);
            if(host.recording&&host.sharedSound!=null){host.stop();host.say("收音中断，录像已停止");}
        });
    }
    private AudioRecord microphone(){
        for(int hz:new int[]{48000,16000}){
        int min=AudioRecord.getMinBufferSize(hz,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
        if(min<=0)continue;
        for(int source:new int[]{MediaRecorder.AudioSource.VOICE_RECOGNITION,MediaRecorder.AudioSource.MIC}){
            AudioRecord r=null;
            try{
                r=new AudioRecord(source,hz,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,Math.max(hz,2*min));
                if(r.getState()==AudioRecord.STATE_INITIALIZED){
                    r.startRecording();
                    if(r.getRecordingState()==AudioRecord.RECORDSTATE_RECORDING){rate=hz;return r;}
                }
            }catch(IllegalArgumentException|IllegalStateException ignored){}
            if(r!=null)r.release();
        }
        }
        return null;
    }
    private void listen(int id){
        KeywordSpotter engine=null;
        OnlineStream stream=null;
        AudioRecord mic=null;
        try{
            if(id!=generation)return;
            KeywordSpotterConfig cfg=new KeywordSpotterConfig();
            OnlineModelConfig model=cfg.getModelConfig();
            model.setTransducer(new OnlineTransducerModelConfig("kws/encoder.onnx","kws/decoder.onnx","kws/joiner.onnx"));
            model.setTokens("kws/tokens.txt");model.setNumThreads(2);
            cfg.setKeywordsFile("kws/keywords.txt");
            cfg.setMaxActivePaths(12);cfg.setKeywordsScore(1.25f);cfg.setKeywordsThreshold(.16f);cfg.setNumTrailingBlanks(2);
            engine=new KeywordSpotter(host.getAssets(),cfg);
            stream=engine.createStream("");
            if(id!=generation)return;
            mic=microphone();
            if(mic==null){error(id,"麦克风无法启动，请检查系统麦克风开关，或结束通话和其他录音");return;}
            readyId=id;
            host.ui.post(()->{if(id==generation&&valid())hint();});
            int empty=0;
            long mutedUntil=0;
            int stride=rate/16000;
            short[] pcm=new short[800*stride];
            float[] frame=new float[800];
            int filled=0,tick=0;
            while(id==generation){
                int n=mic.read(pcm,filled,pcm.length-filled);
                if(n<=0){error(id,"麦克风读取中断，点击麦克风重试");break;}
                filled+=n;
                if(filled<pcm.length)continue;
                filled=0;
                MovieSound track=sound;
                if(track!=null)track.put(pcm,SystemClock.elapsedRealtimeNanos());
                if(!commandsAllowed)continue;
                int peak=0;
                for(int i=0,j=0;i<frame.length;i++){
                    int v=pcm[j++];
                    if(stride==3)v=(v+pcm[j++]+pcm[j++])/3;
                    frame[i]=v/32768f;peak=Math.max(peak,Math.abs(v));
                }
                if(++tick%2==0){
                    int nrg=Math.min(100,(int)(Math.sqrt(Math.max(0,peak-30))*1.7));
                    host.ui.post(()->{if(id==generation&&running)host.voiceLevel(nrg);});
                }
                if(peak==0){
                    if(++empty==50)message(id,"无声音输入 · 请检查麦克风开关");
                    if(empty>50)continue;
                }else{
                    if(empty>=50)host.ui.post(()->{if(id==generation&&valid())hint();});
                    empty=0;
                }
                stream.acceptWaveform(frame,16000);
                while(id==generation&&engine.isReady(stream)){
                    engine.decode(stream);
                    String hit=engine.getResult(stream).getKeyword();
                    if(hit==null||hit.isEmpty())continue;
                    engine.reset(stream);
                    long now=SystemClock.elapsedRealtime();
                    if("取消".equals(hit)){mutedUntil=now+1750;continue;}
                    if(now<mutedUntil)continue;
                    mutedUntil=now+850;
                    host.ui.post(()->{
                        if(id!=generation||!commandsAllowed||!valid()||SystemClock.elapsedRealtime()-now>1250)return;
                        host.voiceAction(hit);
                    });
                }
            }
        }catch(SecurityException e){error(id,"无法录音，请在应用权限中开启麦克风");}
        catch(RuntimeException|LinkageError|OutOfMemoryError e){error(id,"离线语音未启动，点麦克风可重试");}
        finally{
            readyId=-1;
            if(mic!=null){
                try{mic.stop();}catch(IllegalStateException ignored){}
                mic.release();
            }
            if(stream!=null)stream.release();
            if(engine!=null)engine.release();
        }
    }
}
