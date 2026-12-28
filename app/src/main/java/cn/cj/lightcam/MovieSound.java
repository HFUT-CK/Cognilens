package cn.cj.lightcam;

import android.media.*;
import android.os.SystemClock;
import java.io.*;
import java.nio.*;

/** AudioRecord supplies one PCM stream to both keyword detection and the movie.
 * The temporary PCM file is unlinked on open. Encoding and muxing run on the I/O executor. */
final class MovieSound implements Closeable {
    private final int rate;
    private final File backing;
    private final RandomAccessFile pcm;
    private final byte[] raw=new byte[4800];
    private boolean ended,broken;
    private long startNanos;
    MovieSound(File dir,int sampleRate)throws IOException{
        rate=sampleRate;
        backing=File.createTempFile("lightcam-voice-", ".pcm",dir);
        pcm=new RandomAccessFile(backing,"rw");
        backing.delete();
    }
    synchronized void begin(){startNanos=SystemClock.elapsedRealtimeNanos();}
    synchronized void put(short[] audio,long now){
        if(ended||broken||startNanos==0||now<=startNanos)return;
        int offset=(int)Math.max(0,audio.length-(now-startNanos)*rate/1000000000L);
        int n=0;
        for(int i=offset;i<audio.length;i++){
            raw[n++]=(byte)audio[i];
            raw[n++]=(byte)(audio[i]>>8);
        }
        try{if(n>0)pcm.write(raw,0,n);}catch(IOException e){broken=true;}
    }
    synchronized void finish(){ended=true;}
    public synchronized void close(){
        ended=true;
        try{pcm.close();}catch(IOException ignored){}
        backing.delete();
    }
    private static final class Picture {
        final MediaExtractor input;
        final MediaMuxer output;
        final MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
        final ByteBuffer bytes;
        final int track;
        final long first;
        long written=-1;
        Picture(MediaExtractor in,MediaMuxer mux)throws IOException{
            input=in;output=mux;MediaFormat format=null;
            for(int i=0;i<in.getTrackCount();i++){
                MediaFormat f=in.getTrackFormat(i);
                if(f.getString(MediaFormat.KEY_MIME).startsWith("video/")){format=f;in.selectTrack(i);break;}
            }
            if(format==null||in.getSampleTime()<0)throw new IOException("Missing video");
            first=in.getSampleTime();
            track=mux.addTrack(format);
            int n=format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)?format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE):0;
            bytes=ByteBuffer.allocateDirect(Math.max(4*1024*1024,n));
        }
        void through(long us)throws IOException{
            while(input.getSampleTime()>=0&&input.getSampleTime()-first<=us){
                bytes.clear();
                int n=input.readSampleData(bytes,0);
                if(n<0)throw new IOException("Invalid video");
                int flag=(input.getSampleFlags()&MediaExtractor.SAMPLE_FLAG_SYNC)!=0?MediaCodec.BUFFER_FLAG_KEY_FRAME:0;
                long ts=input.getSampleTime()-first;
                if(ts<=written)throw new IOException("Out of order video");
                info.set(0,n,ts,flag);output.writeSampleData(track,bytes,info);written=ts;
                if(!input.advance())break;
            }
        }
    }
    void combine(File video,File target,int angle)throws IOException{
        if(!ended||broken||pcm.length()<rate/2)throw new IOException("Audio unavailable");
        pcm.seek(0);
        MediaExtractor in=new MediaExtractor();
        MediaMuxer out=null;
        MediaCodec aac=null;
        try{
            in.setDataSource(video.getAbsolutePath());
            out=new MediaMuxer(target.getAbsolutePath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            out.setOrientationHint(angle);
            Picture frames=new Picture(in,out);
            String mime=MediaFormat.MIMETYPE_AUDIO_AAC;
            MediaFormat format=MediaFormat.createAudioFormat(mime,rate,1);
            format.setInteger(MediaFormat.KEY_AAC_PROFILE,MediaCodecInfo.CodecProfileLevel.AACObjectLC);
            format.setInteger(MediaFormat.KEY_BIT_RATE,rate==48000?128000:48000);
            aac=MediaCodec.createEncoderByType(mime);
            aac.configure(format,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);
            aac.start();
            byte[] block=new byte[4096];
            int track=-1;
            long samples=0,first=Long.MIN_VALUE,last=-1;
            boolean end=false;
            long progress=SystemClock.elapsedRealtime();
            MediaCodec.BufferInfo b=new MediaCodec.BufferInfo();
            for(;;){
                if(SystemClock.elapsedRealtime()-progress>8000)throw new IOException("AAC timeout");
                int i=end?-1:aac.dequeueInputBuffer(3000);
                if(i>=0){
                    ByteBuffer buf=aac.getInputBuffer(i);buf.clear();
                    int n=pcm.read(block,0,Math.min(block.length,buf.remaining())&~1);
                    end=n<0;
                    if(!end)buf.put(block,0,n);
                    aac.queueInputBuffer(i,0,Math.max(0,n),samples*1000000L/rate,end?MediaCodec.BUFFER_FLAG_END_OF_STREAM:0);
                    if(!end)samples+=n/2;
                    progress=SystemClock.elapsedRealtime();
                }
                int j=aac.dequeueOutputBuffer(b,i>=0?0:5000);
                if(j==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){
                    track=out.addTrack(aac.getOutputFormat());out.start();
                }else if(j>=0){
                    progress=SystemClock.elapsedRealtime();
                    boolean done=(b.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;
                    if(b.size>0&&(b.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0){
                        if(track<0)throw new IOException("AAC format unavailable");
                        if(first==Long.MIN_VALUE)first=b.presentationTimeUs;
                        b.presentationTimeUs-=first;
                        frames.through(b.presentationTimeUs);
                        out.writeSampleData(track,aac.getOutputBuffer(j),b);
                        last=b.presentationTimeUs;
                    }
                    aac.releaseOutputBuffer(j,false);
                    if(done)break;
                }
            }
            if(last<0)throw new IOException("No AAC packets");
            frames.through(Long.MAX_VALUE);out.stop();
        }finally{
            if(aac!=null)try{aac.release();}catch(RuntimeException ignored){}
            in.release();
            if(out!=null)try{out.release();}catch(RuntimeException ignored){}
        }
    }
}
