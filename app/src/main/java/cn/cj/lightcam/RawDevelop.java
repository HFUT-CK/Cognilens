package cn.cj.lightcam;

import java.io.IOException;
import java.nio.*;
import java.util.*;
import org.opencv.core.*;
import org.opencv.imgcodecs.Imgcodecs;
import org.opencv.imgproc.Imgproc;

/** The linear part of the photo pipeline. CFA phase is represented by the red site
 * of a 2x2 cell: RGGB=0, GRBG=1, GBRG=2, BGGR=3. Mirror the image into RGGB for
 * inference, then undo the reflection when making the final BGR image. */
final class RawDevelop {
    static final class Calibration {
        int cfa,iso,width,height,left,top,white;
        final float[] black=new float[4],gain={1,1,1,1};
        final float[] matrix={1,0,0,0,1,0,0,0,1};
        final double[] shot=new double[4],read=new double[4];
        int gridW,gridH;
        float[] shading;
        int[] bad;
        boolean autoBalance=false;
        double energy;
        int source(int plane){return plane^cfa;}
        float shade(int x,int y,int channel){
            if(shading==null)return 1;
            float u=(float)x*(gridW-1)/(width-1),v=(float)y*(gridH-1)/(height-1);
            int i=(int)u,j=(int)v;
            int a=4*(i+gridW*j)+channel,b=a+(i+1<gridW?4:0),k=j+1<gridH?4*gridW:0;
            float p=u-i,q=v-j;
            return (shading[a]*(1-p)+shading[b]*p)*(1-q)+(shading[a+k]*(1-p)+shading[b+k]*p)*q;
        }
    }
    static Mat pack(ByteBuffer pixels,int rowStride,int pixelStride,Calibration cal)throws IOException{
        int w=cal.width,h=cal.height;
        if(w<32||h<32||((w|h|cal.left|cal.top)&1)!=0||cal.cfa<0||cal.cfa>3||
            pixelStride<2||rowStride<(cal.left+w-1)*pixelStride+2||
            (long)(cal.top+h-1)*rowStride+(long)(cal.left+w-1)*pixelStride+2>pixels.remaining())
            throw new IOException("RAW plane layout");
        ByteBuffer input=pixels.slice().order(ByteOrder.nativeOrder());
        float[] multiplier=new float[4];
        for(int k=0;k<4;k++){
            float range=cal.white-cal.black[k];
            if(!(range>=128&&range<=65535))throw new IOException("RAW level range");
            multiplier[k]=65535f/range;
        }
        Mat out=new Mat(h/2,w/2,CvType.CV_16UC4);
        try{
            short[] row=new short[w*2];
            for(int y=0;y<h;y++){
                int yy=(cal.cfa&2)==0?y:h-1-y;
                int pos=(cal.top+y)*rowStride+cal.left*pixelStride;
                for(int x=0;x<w;x++,pos+=pixelStride){
                    int xx=(cal.cfa&1)==0?x:w-1-x;
                    int k=(yy&1)*2+(xx&1);
                    float v=((input.getShort(pos)&65535)-cal.black[k])*multiplier[k];
                    row[(xx/2)*4+k]=(short)Math.round(Math.min(65535,Math.max(0,v)));
                }
                if((y&1)!=0)out.put(yy/2,0,row);
            }
            if(cal.bad!=null)repair(out,cal);
            return out;
        }catch(RuntimeException|Error e){out.release();throw e;}
    }
    // Defective pixels are replaced from the same colour plane, never from adjacent colours.
    private static void repair(Mat src,Calibration c){
        for(int pos:c.bad){
            if(pos<0)continue;
            int x=pos%c.width,y=pos/c.width;
            if((c.cfa&1)!=0)x=c.width-1-x;
            if((c.cfa&2)!=0)y=c.height-1-y;
            int k=(y&1)*2+(x&1);x/=2;y/=2;
            if(x<1||y<1||x>=src.cols()-1||y>=src.rows()-1)continue;
            double[] row=src.get(y,x);
            double[] neighbors={src.get(y,x-1)[k],src.get(y,x+1)[k],src.get(y-1,x)[k],src.get(y+1,x)[k]};
            Arrays.sort(neighbors);
            row[k]=(neighbors[1]+neighbors[2])*.5;src.put(y,x,row);
        }
    }
    static boolean accumulate(Mat base,Mat candidate,Calibration c,Calibration other,int used){
        if(c.cfa!=other.cfa||!candidate.size().equals(base.size())||c.energy<=0||other.energy<=0||
           Math.abs(c.energy/other.energy-1)>.05)return false;
        Mat ref=Fusion.guide(base),aligned=null;
        try{
            aligned=Fusion.align(ref,candidate);
            if(aligned==null)return false;
            int w=base.cols(),h=base.rows();
            Pmrid.Noise noise=new Pmrid.Noise(c.iso,c.shot,c.read,1);
            short[] a=new short[w*4],b=new short[w*4];
            float[] gate=new float[1024];
            for(int i=0;i<gate.length;i++){
                double var=noise.s[1]*(i+.5)/1024+noise.o[1];
                gate[i]=(float)(1./Math.max(120,Math.sqrt(var)*65535));
            }
            int accepted=0;float ratio=(float)(c.energy/other.energy);
            // Validate global consistency before changing any reference sample.
            for(int y=0;y<h;y+=16){
                base.get(y,0,a);aligned.get(y,0,b);
                for(int j=1;j<a.length;j+=32){
                    int v=a[j]&65535;
                    if((b[j]&65535)>0&&Math.abs(v-(b[j]&65535)*ratio)*gate[v>>>6]<4)accepted++;
                }
            }
            if(accepted<(w/8)*(h/16)*.50)return false;
            for(int y=0;y<h;y++){
                base.get(y,0,a);aligned.get(y,0,b);
                for(int j=0;j<a.length;j+=4){
                    int signal=0;float max=0;
                    for(int k=j;k<j+4;k++){
                        int v=a[k]&65535,u=b[k]&65535;signal|=u;
                        max=Math.max(max,Math.abs(v-u*ratio)*gate[v>>>6]);
                    }
                    if(signal==0||max>=5.8f)continue;
                    float weight=Math.min(1,(5.8f-max)/2.8f)/(used+1);
                    for(int k=j;k<j+4;k++){
                        int v=a[k]&65535;
                        a[k]=(short)Math.min(65535,Math.round(v+weight*((b[k]&65535)*ratio-v)));
                    }
                }
                base.put(y,0,a);
            }
            return true;
        }finally{ref.release();if(aligned!=null)aligned.release();}
    }
    private static void estimateWhite(Mat raw,Calibration c){
        long r=0,g=0,b=0;int n=0;short[] row=new short[4*raw.cols()];
        for(int y=0;y<raw.rows();y+=11){
            raw.get(y,0,row);
            for(int i=0;i<row.length;i+=44){
                int x=row[i]&65535,v=((row[i+1]&65535)+(row[i+2]&65535))/2,z=row[i+3]&65535;
                if(Math.min(x,Math.min(v,z))<400||Math.max(x,Math.max(v,z))>59000)continue;
                r+=x;g+=v;b+=z;n++;
            }
        }
        if(n>32){
            c.gain[0]=Math.min(3.3f,Math.max(.7f,g/(float)r));
            c.gain[3]=Math.min(3.3f,Math.max(.7f,g/(float)b));
        }
    }
    private static Mat mosaic(Mat raw,Calibration c){
        if(c.autoBalance)estimateWhite(raw,c);
        int w=c.width,h=c.height;
        Mat mosaic=new Mat(h,w,CvType.CV_16UC1);
        try{
            short[] in=new short[w*2],out=new short[w*2];
            for(int y=0;y<h;y+=2){
                raw.get(y/2,0,in);
                for(int x=0;x<w;x+=2)for(int k=0;k<4;k++){
                    int i=x+(k&1),j=y+(k>>1);
                    float shading=c.shade((c.cfa&1)==0?i:w-1-i,(c.cfa&2)==0?j:h-1-j,k);
                    float v=(in[2*x+k]&65535)*c.gain[k]*shading*.25f;
                    out[(k>>1)*w+i]=(short)Math.min(65535,Math.round(v));
                }
                mosaic.put(y,0,out);
            }
            return mosaic;
        }catch(RuntimeException|Error e){mosaic.release();throw e;}
    }

    private static int quantile(int[] hist,double q){
        int total=0;for(int n:hist)total+=n;
        int threshold=Math.max(1,(int)(q*total));
        for(int i=0;i<hist.length;i++)if((threshold-=hist[i])<=0)return i;
        return hist.length-1;
    }
    // Match a few brightness anchors, never copy JPEG pixels into the RAW output.
    // Android may rotate its JPEG in hardware, so avoid spatial dependence on the companion.
    static int[] curve(Mat linear,byte[] jpeg){
        int[] src=new int[4096],target=new int[256],table=new int[65536];
        short[] row=new short[linear.cols()*3];
        for(int y=0;y<linear.rows();y+=8){
            linear.get(y,0,row);
            for(int i=0;i<row.length;i+=24)
                src[((row[i]&65535)*19+(row[i+1]&65535)*183+(row[i+2]&65535)*54)>>>12]++;
        }
        if(jpeg!=null){
            MatOfByte encoded=new MatOfByte(jpeg);Mat thumb=null;
            try{
                thumb=Imgcodecs.imdecode(encoded,Imgcodecs.IMREAD_REDUCED_GRAYSCALE_8|Imgcodecs.IMREAD_IGNORE_ORIENTATION);
                byte[] line=new byte[thumb.cols()];
                for(int y=0;y<thumb.rows();y++){
                    thumb.get(y,0,line);for(byte b:line)target[b&255]++;
                }
            }finally{encoded.release();if(thumb!=null)thumb.release();}
        }
        int key=quantile(src,.65)*16+8;
        double expected=jpeg==null?129:Math.max(22,Math.min(223,quantile(target,.65)));
        double mid=Math.pow((expected/255+.055)/1.055,2.4);
        double exposure=Math.max(.85,Math.min(16,mid*16384/key));
        for(int i=0;i<table.length;i++){
            double x=i*exposure/16384.;
            if(x>.65)x=1-.35*Math.exp(-((x-.65)/.35));
            double value=x<.0031308?12.92*x:1.055*Math.pow(x,1./2.4)-.055;
            table[i]=(int)Math.round(255*value);
        }
        if(jpeg==null)return table;
        int[] levels=new int[256];for(int i=0;i<src.length;i++)levels[table[i*16+8]]+=src[i];
        double[] points={.05,.18,.40,.65,.86,.97,.997};
        double[] correction=new double[256],sum=new double[256];
        for(double q:points){
            int x=quantile(levels,q),delta=Math.max(-28,Math.min(28,quantile(target,q)-x));
            for(int j=0;j<256;j++){
                double w=Math.exp(-(j-x)*(j-x)/1500.);
                sum[j]+=w;correction[j]+=delta*w;
            }
        }
        int prev=0;
        for(int i=0;i<table.length;i++){
            int v=table[i];double weight=Math.min(1,Math.min(v/32.,(255-v)/32.));
            table[i]=prev=Math.max(prev,(int)Math.round(v+weight*correction[v]/(sum[v]+.5)));
        }
        return table;
    }
    static Mat render(Mat raw,Calibration c,byte[] reference){
        Mat sensor=mosaic(raw,c),linear=new Mat(),matrix=new Mat(3,3,CvType.CV_32F),out=new Mat();
        try{
            Imgproc.cvtColor(sensor,linear,Imgproc.COLOR_BayerRGGB2BGR_EA);
            sensor.release();
            float[] bgr=new float[9];for(int i=0;i<9;i++)bgr[i]=c.matrix[8-i];
            matrix.put(0,0,bgr);
            Core.transform(linear,linear,matrix);
            int[] gamma=curve(linear,reference);
            out.create(c.height,c.width,CvType.CV_8UC3);
            short[] src=new short[c.width*3];byte[] dst=new byte[src.length];
            for(int y=0;y<c.height;y++){
                linear.get(y,0,src);
                for(int i=0;i<src.length;i++)dst[i]=(byte)gamma[src[i]&65535];
                out.put(y,0,dst);
            }
            if(c.cfa!=0)Core.flip(out,out,c.cfa==1?1:c.cfa==2?0:-1);
            return out;
        }catch(RuntimeException|Error e){out.release();throw e;}
        finally{sensor.release();linear.release();matrix.release();}
    }
}
