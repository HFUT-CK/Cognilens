package cn.cj.lightcam;

import java.io.*;
import java.util.*;
import org.opencv.core.*;
import org.opencv.dnn.*;

/** PMRID (MegEngine, Apache-2.0) running on linear Bayer samples, before demosaicing.
 * Tiled NCHW inference with reflected margins and feathering at the joins. */
final class Pmrid {
    static final int SIDE=192,PLANE=SIDE*SIDE,HALO=24,STRIDE=SIDE-2*HALO,FEATHER=8;
    static final double V=959,ANCHOR=1600;
    static double slope(double iso){return (.0005995267*iso+.00868861)/V;}
    static double offset(double iso){return (7.11772e-7*iso*iso+6.514934e-4*iso+.11492713)/(V*V);}
    static final class Noise {
        final float[] scale=new float[4],bias=new float[4],s=new float[4],o=new float[4];
        boolean estimated;
        // Camera2 represents variance as S*x + O, where black-subtracted x is in [0,1].
        // The affine k-Sigma transform maps this to PMRID's published ISO 1600 anchor.
        Noise(int iso,double[] shot,double[] read,int frames){
            double sa=slope(ANCHOR),oa=offset(ANCHOR);
            int gain=Math.min(12800,Math.max(50,iso));
            for(int c=0;c<4;c++){
                double a=shot[c],b=read[c];
                if(!(a>=1e-6&&a<.05&&b>=0&&b<.002&&b/a<.2)){
                    a=slope(gain);b=offset(gain);estimated=true;
                }
                // Avoid assuming all samples were static in the motion-gated average.
                double effective=1+.62*(frames-1);
                a/=effective;b/=effective;
                s[c]=(float)a;o[c]=(float)b;
                scale[c]=(float)(sa/a*256);
                bias[c]=(float)((b/(a*a)-oa/(sa*sa))*sa*256);
            }
        }
    }
    interface Progress {void step(int complete,int total);}
    private final Net net;
    private static Pmrid instance;
    static synchronized Pmrid load(SceneColor.Assets files)throws IOException{
        if(instance==null)instance=new Pmrid(files);
        return instance;
    }
    private Pmrid(SceneColor.Assets files)throws IOException{
        byte[] data;
        try(InputStream in=files.open("imaging/pmrid.onnx");ByteArrayOutputStream bytes=new ByteArrayOutputStream(4200000)){
            byte[] buf=new byte[65536];int n;
            while((n=in.read(buf))!=-1)bytes.write(buf,0,n);
            data=bytes.toByteArray();
        }
        MatOfByte model=new MatOfByte(data);
        try{net=Dnn.readNetFromONNX(model);}finally{model.release();}
        if(net.empty())throw new IOException("PMRID load");
        net.setPreferableBackend(Dnn.DNN_BACKEND_OPENCV);
        net.setPreferableTarget(Dnn.DNN_TARGET_CPU);
    }
    private static final int[] ORIGIN={0,0,0,0};
    synchronized void infer(Mat blob,float[] input,float[] out){
        blob.put(ORIGIN,input);
        net.setInput(blob);
        Mat y=net.forward();
        try{
            if(y.dims()!=4||y.size(0)!=1||y.size(1)!=4||y.size(2)!=SIDE||y.size(3)!=SIDE)
                throw new IllegalStateException("PMRID shape");
            y.get(ORIGIN,out);
        }finally{y.release();}
    }
    private static int reflect(int p,int len){
        if(len<=1)return 0;
        while(p<0||p>=len)p=p<0?-p:2*len-p-2;
        return p;
    }
    // Input and output are packed 16-bit RGGB planes in normalized linear sensor space.
    Mat denoise(Mat packed,Noise noise,Progress progress)throws IOException{
        int w=packed.cols(),h=packed.rows();
        if(packed.type()!=CvType.CV_16UC4||w<16||h<16)throw new IOException("Invalid raw");
        Mat blob=new Mat(new int[]{1,4,SIDE,SIDE},CvType.CV_32F),dst=new Mat();
        try{
            dst.create(h,w,CvType.CV_16UC4);
            float[] input=new float[4*PLANE],out=new float[4*PLANE];
            short[] line=new short[w*4];
            int[] columns=new int[SIDE];
            int total=((w+STRIDE-1)/STRIDE)*((h+STRIDE-1)/STRIDE),done=0;
            for(int y=0;y<h;y+=STRIDE)for(int x=0;x<w;x+=STRIDE){
                for(int i=0;i<SIDE;i++)columns[i]=4*reflect(x+i-HALO,w);
                for(int j=0;j<SIDE;j++){
                    packed.get(reflect(y+j-HALO,h),0,line);
                    for(int i=0;i<SIDE;i++)for(int c=0;c<4;c++)
                        input[c*PLANE+j*SIDE+i]=(line[columns[i]+c]&65535)*(noise.scale[c]/65535f)+noise.bias[c];
                }
                infer(blob,input,out);
                int x0=Math.max(0,x-FEATHER),end=Math.min(w,x+STRIDE+FEATHER);
                short[] pixels=new short[(end-x0)*4];
                int y0=Math.max(0,y-FEATHER),bottom=Math.min(h,y+STRIDE+FEATHER);
                for(int row=y0;row<bottom;row++){
                    if(x!=0||y!=0)dst.get(row,x0,pixels);
                    float fy=y==0?1:Math.min(1,(row-y+FEATHER+.5f)/(2*FEATHER));
                    for(int col=x0;col<end;col++){
                        float fx=x==0?1:Math.min(1,(col-x+FEATHER+.5f)/(2*FEATHER));
                        int j=(row-y+HALO)*SIDE+col-x+HALO;
                        for(int c=0;c<4;c++){
                            int k=c*PLANE+j,p=4*(col-x0)+c;
                            float v=(input[k]-noise.bias[c])/noise.scale[c];
                            float clean=(out[k]-noise.bias[c])/noise.scale[c];
                            if(!(clean>-4&&clean<5))throw new IOException("PMRID non-finite output");
                            // Limit changes at clipped sites. Avoid replacing reliable fine-scale signal.
                            float confidence=Math.min(1,Math.max(0,(1-v)*32));
                            float value=65535*Math.max(0,Math.min(1,v+(clean-v)*.94f*confidence));
                            float alpha=fx*fy;
                            if(alpha<1)value=value*alpha+(pixels[p]&65535)*(1-alpha);
                            pixels[p]=(short)Math.round(value);
                        }
                    }
                    dst.put(row,x0,pixels);
                }
                if(progress!=null)progress.step(++done,total);
            }
            return dst;
        }catch(IOException|RuntimeException|Error e){dst.release();throw e;}
        finally{blob.release();}
    }
}
