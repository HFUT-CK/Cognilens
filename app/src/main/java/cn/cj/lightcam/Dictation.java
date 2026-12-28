package cn.cj.lightcam;

import android.content.res.AssetManager;
import android.media.*;
import com.k2fsa.sherpa.onnx.*;
import java.util.Arrays;
import java.io.IOException;

/** One explicitly opened conversation turn. Owned by the same worker as Voice. */
final class Dictation {
    volatile boolean finish,cancel;
    interface Listener { void state(String text);void done(String words,String error); }
    private AudioRecord open(){
        int size=AudioRecord.getMinBufferSize(16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
        if(size<=0)return null;
        for(int source:new int[]{MediaRecorder.AudioSource.VOICE_RECOGNITION,MediaRecorder.AudioSource.MIC}){
            AudioRecord mic=null;
            try{
                mic=new AudioRecord(source,16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,Math.max(16384,size*2));
                if(mic.getState()==AudioRecord.STATE_INITIALIZED){
                    mic.startRecording();if(mic.getRecordingState()==AudioRecord.RECORDSTATE_RECORDING)return mic;
                }
            }catch(RuntimeException ignored){}
            if(mic!=null)mic.release();
        }
        return null;
    }
    void run(AssetManager assets,Listener listener){
        if(cancel)return;
        AudioRecord mic=null;
        OfflineRecognizer decoder=null;
        OfflineStream stream=null;
        String result="",error="";
        try{
            mic=open();if(mic==null)throw new IOException("无法使用麦克风，请检查权限或改用文字");
            listener.state("正在听，说完停顿或点「说完了」");
            short[] frame=new short[800];
            float[] audio=new float[16000*16];
            int total=0,voiced=0,quiet=0;
            while(!cancel&&!finish&&total<16000*15){
                int count=mic.read(frame,0,frame.length);
                if(count<=0)throw new IOException("收音中断，请重试");
                double energy=0;
                for(int i=0;i<count;i++){
                    audio[total++]=frame[i]/32768f;
                    energy+=frame[i]*(double)frame[i];
                }
                if(Math.sqrt(energy/count)>240){voiced+=count;quiet=0;}else quiet+=count;
                if(voiced>=2400&&quiet>=19200||voiced==0&&total>=16000*7)break;
            }
            mic.stop();mic.release();mic=null;
            if(cancel)return;
            if(total<3200||voiced<800)throw new IOException("没听清，可以再说一次或输入文字");
            listener.state("正在本机转写…");
            OfflineRecognizerConfig cfg=new OfflineRecognizerConfig();
            OfflineModelConfig m=cfg.getModelConfig();m.setNumThreads(2);
            OfflineParaformerModelConfig para=new OfflineParaformerModelConfig();
            para.setModel("speech/model.int8.onnx");m.setParaformer(para);
            m.setTokens("speech/tokens.txt");m.setModelType("paraformer");
            decoder=new OfflineRecognizer(assets,cfg);
            if(cancel)return;
            stream=decoder.createStream();
            stream.acceptWaveform(Arrays.copyOf(audio,total+6400),16000);
            decoder.decode(stream);
            result=Commands.tidy(decoder.getResult(stream).getText());
            if(result.isEmpty())error="没听清，请重试";
        }catch(IOException e){error=e.getMessage();}
        catch(RuntimeException|LinkageError|OutOfMemoryError e){error="本机转写暂不可用，可以输入文字";}
        finally{
            if(mic!=null)mic.release();
            if(stream!=null)stream.release();
            if(decoder!=null)decoder.release();
        }
        if(!cancel)listener.done(result,error);
    }
}
