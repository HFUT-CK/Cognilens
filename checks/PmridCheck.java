package cn.cj.lightcam;

import org.opencv.core.*;
import java.util.*;
import java.io.*;
import java.nio.*;
import java.nio.file.*;

public class PmridCheck {
    static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    static final SceneColor.Assets assets=n->new FileInputStream("app/src/main/assets/"+n);
    static void run(Pmrid net,int iso,int w,int h)throws Exception{
        Random rng=new Random(2054+iso);
        Pmrid.Noise noise=new Pmrid.Noise(iso,new double[4],new double[4],1);
        short[] data=new short[w*h*4];float[] truth=new float[data.length];
        double before=0;
        for(int y=0;y<h;y++)for(int x=0;x<w;x++)for(int c=0;c<4;c++){
            int j=(y*w+x)*4+c;
            float v=(float)(.038+.36*x/w+.14*y/h+(x>80&&y>45?.14:0)+(c==0?.028:c==3?-.02:0));
            truth[j]=v;
            double sample=Math.max(0,Math.min(1,v+Math.sqrt(noise.s[c]*v+noise.o[c])*rng.nextGaussian()));
            data[j]=(short)Math.round(65535*sample);
            before+=(sample-v)*(sample-v);
        }
        Mat m=new Mat(h,w,CvType.CV_16UC4);
        m.put(0,0,data);
        long start=System.nanoTime();
        Mat filtered=net.denoise(m,noise,null);filtered.get(0,0,data);
        m.release();filtered.release();
        double after=0,seam=0;int count=0;
        for(int i=0;i<data.length;i++){
            double err=(data[i]&65535)/65535.-truth[i];after+=err*err;
            int x=i/4%w,y=i/4/w;
            if(x%144<5||y%144<5){seam+=err*err;count++;}
        }
        System.out.printf(Locale.ROOT,"ISO %d %dx%d PSNR %.2f => %.2f dB. Seam RMS %.5f, overall %.5f. %d ms%n",
            iso,w*2,h*2,10*Math.log10(data.length/before),10*Math.log10(data.length/after),Math.sqrt(seam/count),
            Math.sqrt(after/data.length),(System.nanoTime()-start)/1000000);
        check(after<before*.8,"denoising");check(seam/count<3*after/data.length,"tile edges");
    }
    public static void main(String[] args)throws Exception{
        nu.pattern.OpenCV.loadLocally();Core.setNumThreads(4);
        Pmrid net=Pmrid.load(assets);
        int n=192*192*4;float[] input=new float[n],out=new float[n];
        for(int i=0;i<n;i++)input[i]=((i*17+3)%113)*.25f+1;
        Mat blob=new Mat(new int[]{1,4,192,192},CvType.CV_32F);
        net.infer(blob,input,out);blob.release();
        FloatBuffer ref=ByteBuffer.wrap(Files.readAllBytes(Paths.get(args[0]))).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer();
        check(ref.remaining()==n,"reference fixture");
        double max=0;
        for(float x:out)max=Math.max(max,Math.abs(x-ref.get()));
        System.out.println("PMRID max absolute error vs PyTorch "+max);
        check(max<.003,"parity");
        for(int iso:new int[]{100,800,1600,6400})run(net,iso,339,275);
        if(args.length>1)run(net,1600,2000,1500);
    }
}
